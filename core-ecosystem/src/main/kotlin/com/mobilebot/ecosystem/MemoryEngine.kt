package com.mobilebot.ecosystem

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.ln
import kotlin.math.sqrt

@Serializable
data class IndexedBook(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val filePath: String,
    val format: String, // "PDF" | "EPUB" | "TXT" | "MD"
    val totalPages: Int,
    val chunkCount: Int,
    val scopeId: String = "global",
    val addedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class MemoryDocumentChunk(
    val id: String = UUID.randomUUID().toString(),
    val scopeId: String, // "global" or botId
    val sourcePath: String,
    val text: String,
    val embedding: FloatArray? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val bookId: String? = null,
    val pageLabel: String = "",
    val chunkIndex: Int = 0,
) {
    override fun equals(other: Any?): Boolean = (this === other) || (other is MemoryDocumentChunk && id == other.id)
    override fun hashCode(): Int = id.hashCode()
}

data class RetrievedChunk(
    val chunk: MemoryDocumentChunk,
    val combinedScore: Double,
    val lexicalScore: Double,
    val vectorScore: Double,
) {
    val citationLabel: String
        get() {
            val fileLabel = chunk.sourcePath.substringAfterLast('/')
            return if (chunk.pageLabel.isNotBlank()) "[$fileLabel · ${chunk.pageLabel}]" else "[$fileLabel]"
        }
}

fun interface LocalTextEmbedder {
    suspend fun embed(text: String): FloatArray
}

interface MemoryPersistence {
    fun loadChunks(): List<MemoryDocumentChunk>
    fun appendChunks(chunks: List<MemoryDocumentChunk>)
    fun deleteChunksByBookId(bookId: String)
    fun loadBooks(): List<IndexedBook>
    fun saveBook(book: IndexedBook)
    fun deleteBook(bookId: String)
}

/**
 * Deterministic 100% offline 384-dim feature-hashing embedder (char trigrams + word tokens + bigrams)
 * providing semantic similarity matching on 4 GB phones even before ONNX embedders are downloaded.
 */
class LocalHashTextEmbedder(private val dims: Int = 384) : LocalTextEmbedder {
    override suspend fun embed(text: String): FloatArray {
        val vec = FloatArray(dims)
        val normalized = text.lowercase().replace(Regex("[^a-z0-9áéíóúüñ\\s]"), " ")
        val tokens = normalized.split(Regex("\\s+")).filter { it.length >= 2 }

        for (i in tokens.indices) {
            val tok = tokens[i]
            addHashed(vec, tok, 1.5f)
            if (tok.length >= 4) {
                for (c in 0..(tok.length - 3)) {
                    addHashed(vec, "#${tok.substring(c, c + 3)}", 0.65f)
                }
            }
            if (i + 1 < tokens.size) {
                addHashed(vec, "$tok|${tokens[i + 1]}", 1.1f)
            }
        }
        var sumSq = 0f
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq)
        if (norm > 1e-6f) {
            for (i in vec.indices) vec[i] /= norm
        }
        return vec
    }

    private fun addHashed(vec: FloatArray, feature: String, weight: Float) {
        val h = feature.hashCode()
        val idx = (h and 0x7FFFFFFF) % dims
        val sign = if ((h ushr 31) == 0) 1f else -1f
        vec[idx] += sign * weight
    }
}

/**
 * Hybrid lexical (BM25-inspired TF + IDF) + dense cosine vector memory engine backing persistent
 * `MEMORY.md` facts and full local PDF/EPUB/Markdown Book RAG with page citations.
 */
class MemoryEngine(
    private val embedder: LocalTextEmbedder? = LocalHashTextEmbedder(),
    private val persistence: MemoryPersistence? = null,
) {
    private val _chunks = MutableStateFlow(persistence?.loadChunks().orEmpty())
    val chunks: StateFlow<List<MemoryDocumentChunk>> = _chunks.asStateFlow()

    private val _books = MutableStateFlow(persistence?.loadBooks().orEmpty())
    val books: StateFlow<List<IndexedBook>> = _books.asStateFlow()

    suspend fun ingestText(
        scopeId: String,
        sourcePath: String,
        rawText: String,
        chunkChars: Int = 550,
        overlapChars: Int = 90,
    ): Int {
        val clean = rawText.trim()
        if (clean.isEmpty()) return 0
        val parts = chunkWithOverlap(clean, chunkChars, overlapChars)
        val built = parts.mapIndexed { idx, part ->
            MemoryDocumentChunk(
                scopeId = scopeId,
                sourcePath = sourcePath,
                text = part,
                embedding = embedder?.embed(part),
                chunkIndex = idx,
            )
        }
        persistence?.appendChunks(built)
        _chunks.update { current -> (current + built).takeLast(12000) }
        return built.size
    }

    suspend fun ingestBookPages(
        book: IndexedBook,
        pages: List<Pair<String, String>>, // (pageLabel, text)
        chunkChars: Int = 550,
        overlapChars: Int = 90,
        onPageProgress: ((Int, Int) -> Unit)? = null,
    ): IndexedBook {
        val built = ArrayList<MemoryDocumentChunk>()
        var globalIdx = 0
        pages.forEachIndexed { pIdx, (pageLabel, rawText) ->
            onPageProgress?.invoke(pIdx + 1, pages.size)
            val clean = rawText.trim()
            if (clean.isEmpty()) return@forEachIndexed
            val parts = chunkWithOverlap(clean, chunkChars, overlapChars)
            for (part in parts) {
                built += MemoryDocumentChunk(
                    scopeId = book.scopeId,
                    sourcePath = book.title,
                    text = part,
                    embedding = embedder?.embed(part),
                    bookId = book.id,
                    pageLabel = pageLabel,
                    chunkIndex = globalIdx++,
                )
            }
        }
        val finalizedBook = book.copy(totalPages = pages.size, chunkCount = built.size)
        persistence?.saveBook(finalizedBook)
        if (built.isNotEmpty()) persistence?.appendChunks(built)
        _books.update { current -> current.filterNot { it.id == finalizedBook.id } + finalizedBook }
        _chunks.update { current -> (current + built).takeLast(20000) }
        return finalizedBook
    }

    fun removeBook(bookId: String) {
        persistence?.deleteChunksByBookId(bookId)
        persistence?.deleteBook(bookId)
        _books.update { list -> list.filterNot { it.id == bookId } }
        _chunks.update { list -> list.filterNot { it.bookId == bookId } }
    }

    suspend fun search(query: String, scopeId: String, topK: Int = 4): List<MemoryDocumentChunk> =
        searchWithScores(query, scopeId, bookIds = emptySet(), topK = topK).map { it.chunk }

    suspend fun searchWithScores(
        query: String,
        scopeId: String,
        bookIds: Set<String> = emptySet(),
        topK: Int = 5,
    ): List<RetrievedChunk> {
        val queryVec = embedder?.embed(query)
        val qTerms = tokenize(query)
        val candidates = _chunks.value.filter { ch ->
            val scopeOk = ch.scopeId == "global" || ch.scopeId == scopeId
            val bookOk = bookIds.isEmpty() || (ch.bookId != null && ch.bookId in bookIds)
            scopeOk && bookOk
        }
        if (candidates.isEmpty()) return emptyList()

        // Approximate corpus IDF for discriminating rare book terms from filler words
        val docFreq = HashMap<String, Int>()
        val tokenizedDocs = candidates.map { ch ->
            val terms = tokenize(ch.text)
            for (t in terms) docFreq[t] = (docFreq[t] ?: 0) + 1
            ch to terms
        }
        val nDocs = candidates.size.toDouble()

        return tokenizedDocs
            .map { (chunk, dTerms) ->
                val lexScore = idfWeightedLexical(qTerms, dTerms, docFreq, nDocs)
                val vecScore = if (queryVec != null && chunk.embedding != null) {
                    cosine(queryVec, chunk.embedding).toDouble().coerceAtLeast(0.0)
                } else {
                    0.0
                }
                val combined = lexScore * 0.55 + vecScore * 0.45
                RetrievedChunk(chunk, combined, lexScore, vecScore)
            }
            .filter { it.combinedScore > 0.04 }
            .sortedByDescending { it.combinedScore }
            .take(topK)
    }

    fun chunksForBook(bookId: String): List<MemoryDocumentChunk> =
        _chunks.value.filter { it.bookId == bookId }.sortedBy { it.chunkIndex }

    fun exportMemoryMarkdown(scopeId: String): String = buildString {
        appendLine("# MEMORY.md ($scopeId)")
        _chunks.value.filter { it.scopeId == scopeId }.takeLast(120).forEach { c ->
            val label = if (c.pageLabel.isNotBlank()) "${c.sourcePath} ${c.pageLabel}" else c.sourcePath
            appendLine("- [$label] ${c.text.replace('\n', ' ').take(240)}")
        }
    }

    private fun chunkWithOverlap(text: String, maxChars: Int, overlapChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val out = mutableListOf<String>()
        val paragraphs = text.split(Regex("\\n\\s*\\n"))
        val buf = StringBuilder()

        for (para in paragraphs) {
            val cleanP = para.trim()
            if (cleanP.isEmpty()) continue
            if (buf.isNotEmpty() && buf.length + cleanP.length + 2 > maxChars) {
                val flushed = buf.toString().trim()
                out += flushed
                val tail = if (overlapChars > 0 && flushed.length > overlapChars) {
                    flushed.takeLast(overlapChars).substringAfter(' ', "")
                } else ""
                buf.clear()
                if (tail.isNotBlank()) buf.append(tail).append(' ')
            }
            if (cleanP.length > maxChars) {
                var pos = 0
                val step = (maxChars - overlapChars).coerceAtLeast(100)
                while (pos < cleanP.length) {
                    val end = minOf(cleanP.length, pos + maxChars)
                    out += cleanP.substring(pos, end).trim()
                    if (end >= cleanP.length) break
                    pos += step
                }
            } else {
                if (buf.isNotEmpty()) buf.append("\n\n")
                buf.append(cleanP)
            }
        }
        if (buf.isNotBlank()) out += buf.toString().trim()
        return out
    }

    private val stopWords = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "al", "en", "es", "son",
        "por", "para", "con", "sin", "que", "qué", "como", "cómo", "cual", "cuál", "quien", "quién",
        "donde", "dónde", "cuando", "cuándo", "porque", "pero", "mas", "más", "menos", "muy", "tan",
        "se", "su", "sus", "mi", "mis", "tu", "tus", "me", "te", "le", "les", "nos", "lo", "le",
        "ya", "no", "si", "sí", "ni", "ha", "han", "hay", "fue", "ser", "esta", "está", "este",
        "esto", "eso", "esa", "ese", "todo", "toda", "todos", "todas", "otro", "otra", "sobre",
        "entre", "hasta", "desde", "the", "and", "for", "are", "but", "not", "you", "all", "can",
        "was", "one", "our", "out", "with", "that", "this", "from", "have", "what", "who", "how",
        "why", "when", "where", "which", "your", "their", "they", "them", "its", "into", "about",
    )

    private fun tokenize(s: String): Set<String> {
        val raw = s.lowercase().split(Regex("[^a-z0-9áéíóúüñ]+")).filter { it.length >= 2 }
        return raw.filter { it !in stopWords }.toSet()
    }

    private fun idfWeightedLexical(
        q: Set<String>,
        d: Set<String>,
        docFreq: Map<String, Int>,
        nDocs: Double,
    ): Double {
        if (q.isEmpty() || d.isEmpty()) return 0.0
        var matchedWeight = 0.0
        var totalWeight = 0.0
        for (term in q) {
            val idf = ln(1.0 + (nDocs / ((docFreq[term] ?: 0) + 1.0)))
            totalWeight += idf
            if (term in d) matchedWeight += idf
        }
        return if (totalWeight <= 0.0) 0.0 else matchedWeight / totalWeight
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0f
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in 0 until n) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom == 0f) 0f else dot / denom
    }
}
