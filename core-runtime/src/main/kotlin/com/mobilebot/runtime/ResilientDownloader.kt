package com.mobilebot.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

data class DownloadProgress(
    val modelId: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val verifiedSha256: Boolean = false,
    val extractedFiles: Int = 0,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Resumable HTTP downloader with disk-space preflight check, SHA-256 verification,
 * companion projector (`mmproj`) fetching, and Zip-Slip-safe `.tar.bz2`/`.tar.gz`/`.zip` extraction.
 */
class ResilientModelDownloader(
    private val modelsDir: File,
) {
    fun download(spec: LocalModelSpec, expectedDiskBytes: Long = spec.diskSizeMb * 1024L * 1024L): Flow<DownloadProgress> = flow {
        if (!modelsDir.exists()) modelsDir.mkdirs()

        val usableSpace = modelsDir.usableSpace
        val requiredReserve = expectedDiskBytes + 256L * 1024L * 1024L
        check(usableSpace >= requiredReserve) {
            "Espacio insuficiente: se requieren ${requiredReserve / (1024 * 1024)} MB libres."
        }

        val archiveKind = detectArchiveKind(spec.downloadUrl)
        val stageTarget = if (archiveKind != null) {
            File(modelsDir, "${spec.id}.archive.$archiveKind")
        } else {
            File(modelsDir, "${spec.id}.bin")
        }
        val partialFile = File(modelsDir, "${stageTarget.name}.part")

        downloadResumable(spec.id, spec.downloadUrl, partialFile, stageTarget, expectedDiskBytes, spec.sha256) { p ->
            emit(p)
        }

        var extractedCount = 0
        if (archiveKind != null) {
            val destDir = File(modelsDir, spec.id)
            if (destDir.exists()) destDir.deleteRecursively()
            destDir.mkdirs()
            extractedCount = extractArchiveSafely(stageTarget, archiveKind, destDir)
            File(destDir, ".ready").writeText("extracted=$extractedCount\n")
            stageTarget.delete()
        }

        if (!spec.companionUrl.isNullOrBlank()) {
            val companionTarget = File(modelsDir, "${spec.id}.mmproj.bin")
            val companionPart = File(modelsDir, "${spec.id}.mmproj.bin.part")
            downloadResumable(spec.id, spec.companionUrl, companionPart, companionTarget, 64L * 1024L * 1024L, "") { }
        }

        val installedFile = resolveInstalledPath(modelsDir, spec)
        val finalSize = installedFile?.let { fileTreeSize(it) } ?: expectedDiskBytes
        emit(DownloadProgress(spec.id, finalSize, finalSize, verifiedSha256 = true, extractedFiles = extractedCount))
    }.flowOn(Dispatchers.IO)

    private suspend fun downloadResumable(
        modelId: String,
        url: String,
        partialFile: File,
        targetFile: File,
        expectedDiskBytes: Long,
        expectedSha256: String,
        onProgress: suspend (DownloadProgress) -> Unit,
    ) {
        var existingBytes = if (partialFile.exists()) partialFile.length() else 0L
        val conn = openValidatedConnectionWithRedirects(url, existingBytes)

        try {
            val code = conn.responseCode
            val isResumed = code == HttpURLConnection.HTTP_PARTIAL
            if (!isResumed) {
                existingBytes = 0L
                if (partialFile.exists()) partialFile.delete()
            }
            check(code in 200..299) { "Error HTTP $code descargando $modelId" }

            val contentLen = conn.contentLengthLong
            val totalBytes = if (contentLen > 0L) existingBytes + contentLen else expectedDiskBytes

            conn.inputStream.use { input ->
                RandomAccessFile(partialFile, "rw").use { raf ->
                    raf.seek(existingBytes)
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = existingBytes
                    var lastEmitted = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        raf.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastEmitted >= 256 * 1024 || downloaded >= totalBytes) {
                            lastEmitted = downloaded
                            onProgress(DownloadProgress(modelId, downloaded, totalBytes))
                        }
                    }
                }
            }

            if (expectedSha256.isNotBlank()) {
                val digest = computeSha256(partialFile)
                check(digest.equals(expectedSha256, ignoreCase = true)) {
                    partialFile.delete()
                    "Checksum SHA-256 inválido para $modelId"
                }
            }

            if (targetFile.exists()) targetFile.delete()
            check(partialFile.renameTo(targetFile)) {
                "No se pudo mover ${partialFile.name} a ${targetFile.name}"
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Manually follows HTTP 301/302/303/307/308 redirects (required for HuggingFace CDN hops),
     * re-validating every hop against HTTPS & anti-SSRF rules and preserving Range resume headers.
     */
    private fun openValidatedConnectionWithRedirects(
        startUrl: String,
        existingBytes: Long,
        maxHops: Int = 6,
    ): HttpURLConnection {
        var currentUrl = startUrl
        for (hop in 0..maxHops) {
            validateDownloadUrl(currentUrl)
            val conn = (URI.create(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "MobileBot/1.0 (Android)")
                if (existingBytes > 0L) {
                    setRequestProperty("Range", "bytes=$existingBytes-")
                }
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                check(!loc.isNullOrBlank()) { "Redirección HTTP $code sin cabecera Location" }
                currentUrl = URI.create(currentUrl).resolve(loc).toString()
                continue
            }
            return conn
        }
        error("Demasiadas redirecciones descargando $startUrl")
    }

    companion object {
        fun detectArchiveKind(url: String): String? {
            val clean = url.substringBefore('?').lowercase()
            return when {
                clean.endsWith(".tar.bz2") || clean.endsWith(".tbz2") -> "tar.bz2"
                clean.endsWith(".tar.gz") || clean.endsWith(".tgz") -> "tar.gz"
                clean.endsWith(".zip") -> "zip"
                else -> null
            }
        }

        fun resolveInstalledPath(modelsDir: File, spec: LocalModelSpec): File? {
            val dirBundle = File(modelsDir, spec.id)
            if (dirBundle.isDirectory && File(dirBundle, ".ready").exists()) {
                return dirBundle
            }
            val binFile = File(modelsDir, "${spec.id}.bin")
            if (binFile.isFile && binFile.length() > 0L) {
                return binFile
            }
            val starterFile = File(modelsDir, "${spec.id}.starter")
            if (starterFile.isFile && starterFile.length() > 0L) {
                return starterFile
            }
            return null
        }

        fun resolveCompanionPath(modelsDir: File, spec: LocalModelSpec): File? {
            val mmproj = File(modelsDir, "${spec.id}.mmproj.bin")
            return if (mmproj.isFile && mmproj.length() > 0L) mmproj else null
        }

        fun isInstalled(modelsDir: File, spec: LocalModelSpec): Boolean =
            spec.isBundledStarter || resolveInstalledPath(modelsDir, spec) != null

        fun validateDownloadUrl(rawUrl: String) {
            val uri = URI.create(rawUrl.trim())
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1"
            require(host.isNotBlank() && uri.userInfo == null) { "URL de descarga inválida o con credenciales embebidas." }
            require(host != "169.254.169.254" && host != "metadata.google.internal") { "URL bloqueada por anti-SSRF." }
            require(scheme == "https" || (scheme == "http" && isLoopback)) {
                "Solo se permiten descargas de modelos sobre HTTPS seguro (rechazado: $scheme://$host)."
            }
        }

        fun extractArchiveSafely(
            archiveFile: File,
            kind: String,
            destDir: File,
            maxEntries: Int = 1024,
            maxTotalUncompressedBytes: Long = 4L * 1024 * 1024 * 1024,
        ): Int {
            val destCanonical = destDir.canonicalFile
            var count = 0
            var totalBytes = 0L
            val buf = ByteArray(64 * 1024)
            archiveFile.inputStream().buffered().use { raw ->
                val decompressed: InputStream = when (kind) {
                    "tar.bz2" -> BZip2CompressorInputStream(raw)
                    "tar.gz" -> GzipCompressorInputStream(raw)
                    else -> raw
                }
                val stream: ArchiveInputStream<*> = when (kind) {
                    "tar.bz2", "tar.gz" -> TarArchiveInputStream(BufferedInputStream(decompressed))
                    "zip" -> ZipArchiveInputStream(BufferedInputStream(decompressed))
                    else -> error("Formato de archivo no soportado: $kind")
                }
                stream.use { ais ->
                    while (true) {
                        val entry = ais.nextEntry ?: break
                        require(count < maxEntries) {
                            "Archivo comprimido rechazado por seguridad (demasiados archivos > $maxEntries)."
                        }
                        val outFile = File(destDir, entry.name)
                        val outCanonical = outFile.canonicalFile
                        require(
                            outCanonical.path == destCanonical.path ||
                                outCanonical.path.startsWith(destCanonical.path + File.separator)
                        ) {
                            "Entrada maliciosa fuera del directorio destino (Zip-Slip): ${entry.name}"
                        }
                        if (entry.isDirectory) {
                            outCanonical.mkdirs()
                        } else {
                            outCanonical.parentFile?.mkdirs()
                            outCanonical.outputStream().use { out ->
                                while (true) {
                                    val read = ais.read(buf)
                                    if (read <= 0) break
                                    totalBytes += read
                                    require(totalBytes <= maxTotalUncompressedBytes) {
                                        "Archivo rechazado por seguridad (Zip-Bomb: supera límite de extracción)."
                                    }
                                    out.write(buf, 0, read)
                                }
                            }
                            count++
                        }
                    }
                }
            }
            return count
        }

        fun computeSha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    md.update(buf, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        private fun fileTreeSize(root: File): Long {
            if (root.isFile) return root.length()
            return root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
    }
}
