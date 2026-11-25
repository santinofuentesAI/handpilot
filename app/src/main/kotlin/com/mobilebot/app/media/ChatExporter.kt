package com.mobilebot.app.media

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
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
}
