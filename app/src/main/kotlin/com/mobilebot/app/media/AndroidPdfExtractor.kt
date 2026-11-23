package com.mobilebot.app.media

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.OpenableColumns
import com.mobilebot.ecosystem.BookPage
import com.mobilebot.ecosystem.PdfPageExtractor
import com.mobilebot.ecosystem.SlidePage
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream

/**
 * Full-offline Android PDF page-by-page text extractor powered by `pdfbox-android`
 * plus native Android [PdfDocument] slide/notes exporter.
 */
class AndroidPdfExtractor(context: Context) : PdfPageExtractor {
    private val appCtx = context.applicationContext

    @Volatile
    private var initialized = false

    private fun ensureInit() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    PDFBoxResourceLoader.init(appCtx)
                    initialized = true
                }
            }
        }
    }

    override fun extractPages(file: File): List<BookPage> {
        ensureInit()
        if (!file.isFile || file.length() <= 0L) return emptyList()
        return PDDocument.load(file).use { doc ->
            val stripper = PDFTextStripper()
            val total = doc.numberOfPages.coerceAtMost(MAX_PDF_PAGES)
            val pages = ArrayList<BookPage>(total)
            for (pageNum in 1..total) {
                stripper.startPage = pageNum
                stripper.endPage = pageNum
                val text = stripper.getText(doc).trim()
                if (text.isNotEmpty()) {
                    pages += BookPage(pageLabel = "p. $pageNum", text = text)
                }
            }
            pages
        }
    }

    companion object {
        private const val MAX_IMPORT_BYTES = 80L * 1024L * 1024L // 80 MB ceiling against DoS
        private const val MAX_PDF_PAGES = 1200

        fun copyPickedDocumentToLibrary(context: Context, uri: Uri, libraryDir: File): File? {
            if (!libraryDir.exists()) libraryDir.mkdirs()
            val displayName = queryDisplayName(context, uri) ?: "libro_${System.currentTimeMillis()}.pdf"
            val sanitized = displayName
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .trimStart('.')
                .take(120)
                .ifBlank { "libro_${System.currentTimeMillis()}.pdf" }
            val libCanon = libraryDir.canonicalFile
            val dest = File(libCanon, sanitized).canonicalFile
            require(dest.path.startsWith(libCanon.path + File.separator)) {
                "Ruta de documento inválida fuera de la biblioteca local."
            }
            var copiedBytes = 0L
            val buf = ByteArray(32 * 1024)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { out ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        copiedBytes += read
                        if (copiedBytes > MAX_IMPORT_BYTES) {
                            dest.delete()
                            error("Documento demasiado grande (máximo seguro: 80 MB).")
                        }
                        out.write(buf, 0, read)
                    }
                }
            } ?: return null
            return dest
        }

        private fun queryDisplayName(context: Context, uri: Uri): String? {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
            return uri.lastPathSegment?.substringAfterLast('/')
        }
    }
}

object AndroidPdfSlideExporter {
    fun exportPdf(outputFile: File, deckTitle: String, slides: List<SlidePage>): File {
        outputFile.parentFile?.mkdirs()
        val pdf = PdfDocument()
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(25, 32, 56)
            textSize = 22f
            isFakeBoldText = true
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(55, 62, 82)
            textSize = 14f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 10f
        }

        val pageWidth = 842
        val pageHeight = 595
        try {
            slides.forEachIndexed { idx, slide ->
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, idx + 1).create()
                val page = pdf.startPage(pageInfo)
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                canvas.drawText(slide.title, 48f, 76f, titlePaint)
                var y = 128f
                for (bullet in slide.bullets) {
                    val wrapped = bullet.chunked(88)
                    wrapped.forEachIndexed { wIdx, chunk ->
                        val prefix = if (wIdx == 0) "• " else "  "
                        canvas.drawText("$prefix$chunk", 56f, y, bodyPaint)
                        y += 24f
                    }
                    y += 8f
                }
                canvas.drawText("$deckTitle · Página ${idx + 1}/${slides.size}", 48f, pageHeight - 28f, footerPaint)
                pdf.finishPage(page)
            }
            FileOutputStream(outputFile).use { out ->
                pdf.writeTo(out)
            }
        } finally {
            pdf.close()
        }
        return outputFile
    }
}
