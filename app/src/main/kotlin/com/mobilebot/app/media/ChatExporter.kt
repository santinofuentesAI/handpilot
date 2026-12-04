package com.mobilebot.app.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.mobilebot.agent.ThreadMessage
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zero-dependency, memory-safe conversation exporter (Markdown + native Android PdfDocument).
 * Streams one A4 page at a time and always closes [PdfDocument] in `finally` to prevent leaks on 4 GB phones.
 */
object ChatExporter {

    private fun safeSlug(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(28).ifBlank { "chat" }

    private fun formatTimestamp(ms: Long): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("es-ES")).format(Date(ms))

    fun exportToMarkdown(
        botName: String,
        threadTitle: String,
        messages: List<ThreadMessage>,
        exportsDir: File,
    ): File {
        if (!exportsDir.exists()) exportsDir.mkdirs()
        val file = File(exportsDir, "chat_${safeSlug(botName)}_${System.currentTimeMillis()}.md")
        val content = buildString {
            appendLine("# $threadTitle")
            appendLine()
            appendLine("- **Bot:** $botName")
            appendLine("- **Exportado:** ${formatTimestamp(System.currentTimeMillis())}")
            appendLine("- **Mensajes:** ${messages.size}")
            appendLine()
            appendLine("---")
            appendLine()
            for (msg in messages) {
                val author = if (msg.isUser) "Tú" else msg.senderName
                appendLine("### $author (${formatTimestamp(msg.timestampMs)})")
                appendLine()
                appendLine(msg.content.trim())
                appendLine()
            }
        }
        file.writeText(content)
        return file
    }

    fun exportToPdf(
        botName: String,
        threadTitle: String,
        messages: List<ThreadMessage>,
        exportsDir: File,
    ): File {
        if (!exportsDir.exists()) exportsDir.mkdirs()
        val file = File(exportsDir, "chat_${safeSlug(botName)}_${System.currentTimeMillis()}.pdf")

        val pageWidth = 595 // A4 points
        val pageHeight = 842
        val marginX = 42f
        val maxTextWidth = pageWidth - marginX * 2f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9.5f
            typeface = Typeface.SANS_SERIF
        }
        val rolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(25, 25, 35)
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(40, 40, 48)
            textSize = 10.5f
            typeface = Typeface.SANS_SERIF
        }
        val dividerPaint = Paint().apply {
            color = Color.LTGRAY
            strokeWidth = 0.8f
        }

        val doc = PdfDocument()
        try {
            var pageNumber = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            var canvas = page.canvas
            var y = 48f

            fun startNewPage() {
                canvas.drawText("MobileBot · Página $pageNumber", marginX, pageHeight - 22f, metaPaint)
                doc.finishPage(page)
                pageNumber++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                canvas = page.canvas
                y = 48f
            }

            fun ensureSpace(neededHeight: Float) {
                if (y + neededHeight > pageHeight - 44f) {
                    startNewPage()
                }
            }

            // Document Header
            canvas.drawText(threadTitle.take(64), marginX, y, titlePaint)
            y += 18f
            canvas.drawText(
                "Conversación con $botName · Exportado el ${formatTimestamp(System.currentTimeMillis())} · 100% local",
                marginX,
                y,
                metaPaint,
            )
            y += 12f
            canvas.drawLine(marginX, y, pageWidth - marginX, y, dividerPaint)
            y += 18f

            for (msg in messages) {
                val author = if (msg.isUser) "Tú" else msg.senderName
                ensureSpace(34f)
                canvas.drawText("$author · ${formatTimestamp(msg.timestampMs)}", marginX, y, rolePaint)
                y += 15f

                val cleanBody = msg.content.replace("\r\n", "\n")
                for (paragraph in cleanBody.split('\n')) {
                    val wrappedLines = wrapText(paragraph, bodyPaint, maxTextWidth)
                    for (line in wrappedLines) {
                        ensureSpace(15f)
                        canvas.drawText(line, marginX, y, bodyPaint)
                        y += 14.5f
                    }
                }
                y += 10f
                if (y < pageHeight - 50f) {
                    canvas.drawLine(marginX, y, pageWidth - marginX, y, dividerPaint)
                    y += 14f
                }
            }

            canvas.drawText("MobileBot · Página $pageNumber", marginX, pageHeight - 22f, metaPaint)
            doc.finishPage(page)

            FileOutputStream(file).use { out ->
                doc.writeTo(out)
            }
        } finally {
            doc.close()
        }
        return file
    }

    private fun wrapText(paragraph: String, paint: Paint, maxWidth: Float): List<String> {
        if (paragraph.isBlank()) return listOf("")
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in paragraph.split(Regex("\\s+"))) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) {
                    lines += current.toString()
                    current = StringBuilder()
                }
                if (paint.measureText(word) <= maxWidth) {
                    current.append(word)
                } else {
                    // Hard-split very long unbroken strings (e.g. URLs/code tokens)
                    var chunk = StringBuilder()
                    for (ch in word) {
                        if (paint.measureText(chunk.toString() + ch) > maxWidth && chunk.isNotEmpty()) {
                            lines += chunk.toString()
                            chunk = StringBuilder()
                        }
                        chunk.append(ch)
                    }
                    if (chunk.isNotEmpty()) current.append(chunk)
                }
            }
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines
    }

    /**
     * Generates a clean, multi-page A4 PDF from any title and text/markdown content.
     */
    fun exportDocumentToPdf(
        title: String,
        markdownContent: String,
        outFile: File,
    ): File {
        outFile.parentFile?.mkdirs()
        val pageWidth = 595
        val pageHeight = 842
        val marginX = 44f
        val maxTextWidth = pageWidth - marginX * 2f

        val doc = PdfDocument()
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 19f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(20, 20, 24)
            textSize = 13.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9.5f
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 30, 34)
            textSize = 11f
        }
        val dividerPaint = Paint().apply {
            color = Color.LTGRAY
            strokeWidth = 0.8f
        }

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var y = 48f

        fun newPage() {
            canvas.drawText("HandPilot · Página $pageNumber", marginX, pageHeight - 22f, metaPaint)
            doc.finishPage(page)
            pageNumber += 1
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            y = 48f
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - 40f) newPage()
        }

        try {
            for (tLine in wrapText(title.ifBlank { "Documento HandPilot" }, titlePaint, maxTextWidth)) {
                ensureSpace(24f)
                canvas.drawText(tLine, marginX, y, titlePaint)
                y += 22f
            }
            canvas.drawText(
                "Generado con HandPilot · ${formatTimestamp(System.currentTimeMillis())}",
                marginX,
                y,
                metaPaint,
            )
            y += 12f
            canvas.drawLine(marginX, y, pageWidth - marginX, y, dividerPaint)
            y += 18f

            val cleanBody = markdownContent.replace("\r\n", "\n").trim()
            for (rawParagraph in cleanBody.split('\n')) {
                val trimmed = rawParagraph.trimEnd()
                val isHeading = trimmed.startsWith("#")
                val displayText = if (isHeading) {
                    trimmed.trimStart('#').trim()
                } else {
                    trimmed.replace("**", "")
                }
                val paint = if (isHeading) headingPaint else bodyPaint
                val lineStep = if (isHeading) 17.5f else 15f
                if (isHeading) y += 4f
                for (line in wrapText(displayText, paint, maxTextWidth)) {
                    ensureSpace(lineStep + 2f)
                    canvas.drawText(line, marginX, y, paint)
                    y += lineStep
                }
                if (isHeading) y += 2f
            }

            canvas.drawText("HandPilot · Página $pageNumber", marginX, pageHeight - 22f, metaPaint)
            doc.finishPage(page)

            FileOutputStream(outFile).use { out ->
                doc.writeTo(out)
            }
        } finally {
            doc.close()
        }
        return outFile
    }

    /**
     * Copies a generated PDF into Android's public Downloads/HandPilot folder via MediaStore (API 29+)
     * or Environment.DIRECTORY_DOWNLOADS fallback (API < 29).
     */
    fun savePdfToDownloads(context: Context, sourcePdf: File): Result<String> = runCatching {
        require(sourcePdf.exists() && sourcePdf.length() > 0L) {
            "El PDF no existe o está vacío."
        }
        val fileName = if (sourcePdf.name.endsWith(".pdf", ignoreCase = true)) {
            sourcePdf.name
        } else {
            "${sourcePdf.nameWithoutExtension}.pdf"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/HandPilot")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("No se pudo crear el archivo en Descargas.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourcePdf.inputStream().use { input -> input.copyTo(out) }
                } ?: error("No se pudo abrir el flujo de escritura en Descargas.")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "HandPilot",
            )
            if (!downloadsDir.exists()) downloadsDir.mkdirs()
            val dest = File(downloadsDir, fileName)
            sourcePdf.copyTo(dest, overwrite = true)
        }
        "Descargas/HandPilot/$fileName"
    }
}
