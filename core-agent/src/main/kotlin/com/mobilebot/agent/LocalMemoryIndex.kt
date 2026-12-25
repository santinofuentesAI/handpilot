package com.mobilebot.agent

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.Normalizer
import kotlin.math.ln

/**
 * Crash-proof, offline-first local BM25 search index for user notes, workspace files,
 * and document pages.
 *
 * Avoids Android ROM SQLite FTS5 incompatibilities (`no such module: fts5`) by persisting
 * normalized chunks atomically to JSON and scoring with standard BM25 in Kotlin.
 */
@Serializable
data class MemoryChunk(
    val sourceName: String,
    val pageNumber: Int,
    val text: String,
)

@Serializable
data class MemorySearchHit(
    val sourceName: String,
    val pageNumber: Int,
    val snippet: String,
    val score: Double,
) {
    fun formatCitation(): String = "[$sourceName · pág. $pageNumber]"
}

class LocalMemoryIndex(
    private val storeFile: File? = null,
    private val maxChunks: Int = 2500,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val chunks = mutableListOf<MemoryChunk>()

    init {
        loadSafely()
    }

    @Synchronized
    fun indexDocument(sourceName: String, pages: List<Pair<Int, String>>) {
        val cleanSource = sourceName.trim().ifBlank { "documento" }
        chunks.removeAll { it.sourceName.equals(cleanSource, ignoreCase = true) }
        for ((pageNum, rawText) in pages) {
            val cleaned = rawText.replace(Regex("""\s+"""), " ").trim()
            if (cleaned.length < 4) continue
            // Split long pages into overlapping ~420-char windows for sharp snippets
            var start = 0
            while (start < cleaned.length) {
                val end = (start + 420).coerceAtMost(cleaned.length)
                chunks += MemoryChunk(
                    sourceName = cleanSource,
                    pageNumber = pageNum.coerceAtLeast(1),
                    text = cleaned.substring(start, end).trim(),
                )
                if (end >= cleaned.length) break
                start += 340
            }
        }
        while (chunks.size > maxChunks) {
            chunks.removeAt(0)
        }
        saveAtomically()
    }

    @Synchronized
    fun indexSingleText(sourceName: String, text: String, pageNumber: Int = 1) {
        indexDocument(sourceName, listOf(pageNumber to text))
    }

    @Synchronized
    fun search(query: String, limit: Int = 5): List<MemorySearchHit> {
        val queryTokens = tokenize(query)
        if (queryTokens.isEmpty() || chunks.isEmpty()) return emptyList()

        val tokenizedDocs = chunks.map { tokenize(it.text) }
        val docCount = tokenizedDocs.size.toDouble()
        val avgLen = tokenizedDocs.sumOf { it.size }.toDouble().div(docCount).coerceAtLeast(1.0)
        val k1 = 1.5
        val b = 0.75

        val df = mutableMapOf<String, Int>()
        for (q in queryTokens) {
            df[q] = tokenizedDocs.count { q in it }
        }

        val scored = mutableListOf<MemorySearchHit>()
        for (i in chunks.indices) {
            val docTokens = tokenizedDocs[i]
            if (docTokens.isEmpty()) continue
            val dl = docTokens.size.toDouble()
            var score = 0.0
            for (q in queryTokens) {
                val tf = docTokens.count { it == q }.toDouble()
                if (tf <= 0.0) continue
                val n = (df[q] ?: 0).toDouble()
                val idf = ln(((docCount - n + 0.5) / (n + 0.5)) + 1.0)
                val denom = tf + k1 * (1.0 - b + b * (dl / avgLen))
                score += idf * ((tf * (k1 + 1.0)) / denom)
            }
            if (score > 0.0) {
                val ch = chunks[i]
                scored += MemorySearchHit(
                    sourceName = ch.sourceName,
                    pageNumber = ch.pageNumber,
                    snippet = buildSnippet(ch.text, queryTokens),
                    score = score,
                )
            }
        }
        return scored.sortedByDescending { it.score }.take(limit.coerceIn(1, 20))
    }

    @Synchronized
    fun formatSearchSummary(query: String, limit: Int = 4): String {
        val hits = search(query, limit)
        if (hits.isEmpty()) {
            return "No encontré coincidencias locales para \"$query\"."
        }
        return buildString {
            appendLine("Resultados en tu memoria local para \"$query\":")
            hits.forEach { hit ->
                appendLine("• ${hit.formatCitation()} ${hit.snippet}")
            }
        }.trim()
    }

    @Synchronized
    fun documentCount(): Int = chunks.map { it.sourceName }.toSet().size

    private fun buildSnippet(text: String, queryTokens: Set<String>): String {
        if (text.length <= 180) return text
        val normText = normalize(text)
        val firstMatch = queryTokens
            .mapNotNull { t -> normText.indexOf(t).takeIf { it >= 0 } }
            .minOrNull() ?: 0
        val start = (firstMatch - 45).coerceAtLeast(0)
        val end = (start + 180).coerceAtMost(text.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        return "$prefix${text.substring(start, end).trim()}$suffix"
    }

    private fun tokenize(input: String): Set<String> {
        val normalized = normalize(input)
        return normalized
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 2 && it !in STOPWORDS }
            .toSet()
    }

    private fun normalize(input: String): String =
        Normalizer.normalize(input.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")

    private fun loadSafely() {
        val file = storeFile ?: return
        if (!file.isFile || file.length() == 0L) return
        runCatching {
            val loaded = json.decodeFromString<List<MemoryChunk>>(file.readText(Charsets.UTF_8))
            chunks.clear()
            chunks.addAll(loaded.takeLast(maxChunks))
        }.onFailure {
            // Corrupt index file: ignore and rebuild cleanly rather than crashing on startup
            runCatching { file.delete() }
        }
    }

    private fun saveAtomically() {
        val file = storeFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(chunks), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        private val STOPWORDS = setOf(
            "de", "la", "el", "en", "y", "a", "los", "las", "un", "una", "que",
            "por", "con", "para", "mi", "tu", "su", "al", "del", "es", "no", "si",
        )
    }
}
