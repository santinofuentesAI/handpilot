package com.mobilebot.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.util.zip.ZipFile

/**
 * Native Android PDF page renderer (`android.graphics.pdf.PdfRenderer`) + text page loader
 * for EPUB / TXT / Markdown so users can visually browse and search any document right inside MobileBot.
 */
object AndroidPdfPageRenderer {

    fun isPdf(file: File): Boolean = file.extension.equals("pdf", ignoreCase = true)

    fun getPdfPageCount(file: File): Int {
        if (!file.isFile || !isPdf(file)) return 0
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount }
            }
        }.getOrDefault(0)
    }

    fun renderPdfPage(file: File, pageIndex: Int, maxWidthPx: Int = 1080): Bitmap? {
        if (!file.isFile || !isPdf(file)) return null
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    val safeIdx = pageIndex.coerceIn(0, renderer.pageCount - 1)
                    renderer.openPage(safeIdx).use { page ->
                        val scale = (maxWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()).coerceIn(0.6f, 2.0f)
                        val w = (page.width * scale).toInt().coerceIn(240, 1080)
                        val h = (page.height * scale).toInt().coerceIn(240, 1600)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }.getOrNull()
    }

    fun loadTextDocumentPages(file: File, charsPerPage: Int = 1800): List<String> {
        if (!file.isFile) return listOf("El archivo ya no existe en el almacenamiento local.")
        val raw = runCatching {
            if (file.extension.equals("epub", ignoreCase = true)) {
                extractEpubPlainText(file)
            } else {
                // Bounded streaming read (max 600 KB) so gigantic text files never OOM 4 GB phones
                file.bufferedReader().use { reader ->
                    val buf = CharArray(8192)
                    val sb = StringBuilder()
                    var total = 0
                    while (total < 600_000) {
                        val n = reader.read(buf, 0, minOf(buf.size, 600_000 - total))
                        if (n <= 0) break
                        sb.append(buf, 0, n)
                        total += n
                    }
                    sb.toString()
                }
            }
        }.getOrElse { "No se pudo leer el documento: ${it.message}" }.trim()
        if (raw.isEmpty()) return listOf("(Documento vacío)")
        val pages = mutableListOf<String>()
        var offset = 0
        while (offset < raw.length && pages.size < 400) {
            var end = (offset + charsPerPage).coerceAtMost(raw.length)
            if (end < raw.length) {
                val breakIdx = raw.lastIndexOf('\n', end)
                if (breakIdx > offset + charsPerPage / 2) end = breakIdx
            }
            pages += raw.substring(offset, end).trim()
            offset = end
        }
        return pages.ifEmpty { listOf(raw) }
    }

    fun parseZeroBasedPageIndex(pageLabel: String): Int {
        val num = Regex("\\d+").find(pageLabel)?.value?.toIntOrNull() ?: 1
        return (num - 1).coerceAtLeast(0)
    }

    private fun extractEpubPlainText(file: File): String = buildString {
        ZipFile(file).use { zip ->
            val htmlEntries = zip.entries().asSequence()
                .filter { !it.isDirectory && (it.name.endsWith(".xhtml", true) || it.name.endsWith(".html", true) || it.name.endsWith(".htm", true)) }
                .sortedBy { it.name }
                .take(80)
            for (entry in htmlEntries) {
                val html = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                val plain = html
                    .replace(Regex("(?s)<style.*?</style>"), " ")
                    .replace(Regex("(?s)<script.*?</script>"), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace("&nbsp;", " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (plain.isNotEmpty()) {
                    appendLine(plain)
                    appendLine()
                }
            }
        }
    }
}
