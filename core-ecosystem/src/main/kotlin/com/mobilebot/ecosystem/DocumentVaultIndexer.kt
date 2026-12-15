package com.mobilebot.ecosystem

import java.io.File

data class VaultBatchSyncSummary(
    val indexedFiles: Int,
    val skippedUnchangedFiles: Int,
    val failedFiles: Int,
    val details: List<String>,
)

data class VaultContextInjection(
    val systemBlock: String,
    val citations: List<BookCitation>,
)

/**
 * HandPilot **Bóveda RAG Multi-Documento** — Recursive multi-file vault indexer with
 * SHA-256 content deduplication and automatic cited chat-context injection built on top
 * of [MemoryEngine] and [BookRagEngine].
 */
object DocumentVaultIndexer {
    val SUPPORTED_EXTENSIONS = setOf("pdf", "epub", "md", "txt", "csv", "json", "kt", "py", "html", "htm")

    fun sha256FileHex(file: File): String = runCatching {
        Rfc6962MerkleTree.toHex(Rfc6962MerkleTree.sha256(file.readBytes()))
    }.getOrDefault("")

    suspend fun indexDirectoryRecursive(
        rootDir: File,
        bookRag: BookRagEngine,
        memoryEngine: MemoryEngine,
        scopeId: String = "global",
        knownHashes: MutableMap<String, String> = mutableMapOf(),
        maxFiles: Int = 80,
    ): VaultBatchSyncSummary {
        if (!rootDir.exists() || !rootDir.isDirectory) {
            return VaultBatchSyncSummary(0, 0, 0, listOf("Carpeta no accesible: ${rootDir.name}"))
        }
        val candidates = rootDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in SUPPORTED_EXTENSIONS && it.length() in 1L..25_000_000L }
            .take(maxFiles)
            .toList()

        var indexed = 0
        var skipped = 0
        var failed = 0
        val details = mutableListOf<String>()

        val existingTitles = memoryEngine.books.value.associateBy { it.title }
        for (file in candidates) {
            val hash = sha256FileHex(file)
            val key = file.absolutePath
            if (hash.isNotBlank() && knownHashes[key] == hash && existingTitles.containsKey(file.nameWithoutExtension)) {
                skipped++
                continue
            }
            val res = runCatching { bookRag.ingestBook(file = file, scopeId = scopeId) }
            res.fold(
                onSuccess = { book ->
                    if (hash.isNotBlank()) knownHashes[key] = hash
                    indexed++
                    details += "✓ ${book.title} (${book.chunkCount} fragmentos)"
                },
                onFailure = { err ->
                    failed++
                    details += "✗ ${file.name}: ${err.message}"
                },
            )
        }
        return VaultBatchSyncSummary(indexed, skipped, failed, details)
    }

    /**
     * Queries all indexed Vault documents and returns a grounded `[BÓVEDA_RAG]` block + verified
     * citations only when strong relevant matches exist.
     */
    suspend fun buildAutoChatVaultContext(
        memoryEngine: MemoryEngine,
        query: String,
        scopeId: String = "global",
        selectedBookIds: Set<String> = emptySet(),
        topK: Int = 3,
        minScore: Double = 0.08,
        maxChars: Int = 1400,
    ): VaultContextInjection? {
        val clean = query.trim()
        if (clean.length < 4 || memoryEngine.chunks.value.isEmpty()) return null
        val hits = memoryEngine.searchWithScores(
            query = clean,
            scopeId = scopeId,
            bookIds = selectedBookIds,
            topK = topK,
        ).filter { it.combinedScore >= minScore }
        if (hits.isEmpty()) return null

        val citations = hits.map { hit ->
            BookCitation(
                bookTitle = hit.chunk.sourcePath.substringAfterLast('/'),
                pageLabel = hit.chunk.pageLabel,
                excerpt = hit.chunk.text.take(200),
                score = hit.combinedScore,
            )
        }
        val block = buildString {
            appendLine("[BÓVEDA_RAG · Fragmentos locales verificados]")
            var used = 0
            for (hit in hits) {
                val entry = "- ${hit.citationLabel}: ${hit.chunk.text.replace('\n', ' ').trim().take(360)}"
                if (used + entry.length > maxChars) break
                appendLine(entry)
                used += entry.length
            }
            append("INSTRUCCIÓN: Si estos fragmentos responden la consulta, úsalos y cita el archivo y página exactos entre corchetes.")
        }.trim()

        return VaultContextInjection(systemBlock = block, citations = citations)
    }
}
