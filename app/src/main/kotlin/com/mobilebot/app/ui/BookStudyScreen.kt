package com.mobilebot.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookStudyScreen(vm: MobileBotViewModel) {
    val books by vm.ragBooks.collectAsState()
    val selectedBookIds by vm.selectedBookIds.collectAsState()
    val ingestStatus by vm.bookIngestStatus.collectAsState()
    val answer by vm.bookStudyAnswer.collectAsState()
    val flashcards by vm.studyFlashcards.collectAsState()
    val quiz by vm.studyQuiz.collectAsState()
    val isBusy by vm.isBusy.collectAsState()

    var studyTab by remember { mutableIntStateOf(0) }
    var showAdvanced by remember { mutableStateOf(false) }
    var customBookTitle by remember { mutableStateOf("") }
    var questionText by remember { mutableStateOf("") }
    var topicText by remember { mutableStateOf("") }
    val chosenQuizAnswers = remember(quiz) { mutableStateMapOf<Int, Int>() }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            vm.importLocalBookUri(uri, customTitle = customBookTitle)
            customBookTitle = ""
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = MbColors.Info.copy(alpha = 0.35f),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.AutoStories, contentDescription = null, tint = MbColors.Info)
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Estudio Local de Libros y Documentos",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MbColors.TextPrimary,
                        )
                        Text(
                            "PDF, EPUB, TXT o Markdown · Citas por página 100% offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = MbColors.TextSecondary,
                        )
                    }
                    MbBadge(text = "RAG 0% humo", color = MbColors.Success)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            documentPicker.launch(
                                arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*")
                            )
                        },
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Subir Libro / PDF")
                    }
                    if (books.isEmpty()) {
                        OutlinedButton(onClick = { vm.loadSampleStudyGuide() }) {
                            Text("Probar Guía Demo")
                        }
                    }
                }

                TextButton(onClick = { showAdvanced = !showAdvanced }) {
                    Icon(if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAdvanced) "Ocultar Opciones Avanzadas" else "Opciones Avanzadas de Estudio")
                }

                if (showAdvanced) {
                    OutlinedTextField(
                        value = customBookTitle,
                        onValueChange = { customBookTitle = it },
                        label = { Text("Título personalizado antes de subir") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (selectedBookIds.isNotEmpty()) {
                        OutlinedButton(onClick = { vm.clearBookSelection() }) {
                            Text("Quitar filtro y consultar todos (${books.size})")
                        }
                    }
                    Text(
                        "Motor: embeddings locales 384D + BM25 IDF persistidos en SQLite v2.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MbColors.TextMuted,
                    )
                }

                ingestStatus?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MbColors.Success)
                }
            }
        }

        if (books.isNotEmpty()) {
            item {
                MbCard {
                    MbSectionHeader(
                        title = "Tus Documentos (${books.size})",
                        subtitle = "Toca uno para filtrar, o usa las acciones rápidas en 1 toque.",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        books.forEach { book ->
                            val checked = book.id in selectedBookIds
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(
                                    selected = checked,
                                    onClick = { vm.toggleBookSelection(book.id) },
                                    label = { Text("${book.title} (${book.format} · ${book.totalPages}p)") },
                                )
                                IconButton(onClick = { vm.deleteRagBook(book.id) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "Eliminar libro", tint = MbColors.Danger)
                                }
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AssistChip(
                            enabled = !isBusy,
                            onClick = {
                                studyTab = 0
                                vm.askQuickBookPreset("summary")
                            },
                            leadingIcon = { Icon(Icons.Default.Summarize, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Resumen ejecutivo") },
                        )
                        AssistChip(
                            enabled = !isBusy,
                            onClick = {
                                studyTab = 0
                                vm.askQuickBookPreset("keypoints")
                            },
                            label = { Text("5 Puntos clave") },
                        )
                        AssistChip(
                            enabled = !isBusy,
                            onClick = { vm.exportBookStudyToPdf() },
                            leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp), tint = MbColors.Warning) },
                            label = { Text("Exportar guía PDF") },
                        )
                    }
                }
            }
        }

        item {
            MbSegmentedToggle(
                options = listOf("Preguntar", "Tarjetas", "Quiz"),
                selectedIndex = studyTab,
                onSelect = { studyTab = it },
                accentColor = MbColors.Info,
            )
        }

        when (studyTab) {
            0 -> {
                item {
                    MbCard {
                        OutlinedTextField(
                            value = questionText,
                            onValueChange = { questionText = it },
                            label = { Text("¿Qué quieres consultar en tus documentos?") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !isBusy && books.isNotEmpty(),
                                onClick = { vm.askBooksQuestion(questionText) },
                            ) {
                                Text("Buscar Respuesta con Citas")
                            }
                            if (isBusy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
                answer?.let { ans ->
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            Text(ans.question, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MbColors.TextPrimary)
                            Text(ans.answerText, style = MaterialTheme.typography.bodyMedium, color = MbColors.TextPrimary)
                            if (ans.citations.isNotEmpty()) {
                                Text("Fuentes verificadas:", style = MaterialTheme.typography.labelLarge, color = MbColors.Info)
                                ans.citations.forEach { cit ->
                                    AssistChip(
                                        onClick = {},
                                        label = { Text("${cit.bookTitle} · ${cit.pageLabel.ifBlank { "sec." }}") },
                                    )
                                    Text("\"${cit.excerpt}\"", style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                item {
                    MbCard {
                        if (showAdvanced) {
                            OutlinedTextField(
                                value = topicText,
                                onValueChange = { topicText = it },
                                label = { Text("Filtrar por tema específico (opcional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !isBusy && books.isNotEmpty(),
                                onClick = { vm.generateStudyFlashcards(topicText) },
                            ) {
                                Icon(Icons.Default.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Crear Tarjetas de Estudio")
                            }
                            if (isBusy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
                items(flashcards) { card ->
                    var flipped by remember(card) { mutableStateOf(false) }
                    MbCard(
                        containerColor = if (flipped) MbColors.Success.copy(alpha = 0.14f) else MbColors.SurfaceElevated,
                        borderColor = if (flipped) MbColors.Success.copy(alpha = 0.45f) else MbColors.Border,
                        modifier = Modifier.clickable { flipped = !flipped },
                    ) {
                        Text(
                            if (flipped) "RESPUESTA · Toca para volver" else "PREGUNTA · Toca para voltear",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (flipped) MbColors.Success else MbColors.Info,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(if (flipped) card.back else card.front, style = MaterialTheme.typography.bodyMedium, color = MbColors.TextPrimary)
                        Text("Fuente: [${card.citation}]", style = MaterialTheme.typography.labelSmall, color = MbColors.TextSecondary)
                    }
                }
            }

            2 -> {
                item {
                    MbCard {
                        if (showAdvanced) {
                            OutlinedTextField(
                                value = topicText,
                                onValueChange = { topicText = it },
                                label = { Text("Filtrar tema para Quiz (opcional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !isBusy && books.isNotEmpty(),
                                onClick = { vm.generateStudyQuiz(topicText) },
                            ) {
                                Icon(Icons.Default.Quiz, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Generar Quiz")
                            }
                            if (isBusy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
                items(quiz.indices.toList()) { qIdx ->
                    val q = quiz[qIdx]
                    val order = remember(q) {
                        val list = q.options.indices.toMutableList()
                        val shift = (q.question.hashCode().and(0x7FFF)) % list.size.coerceAtLeast(1)
                        list.drop(shift) + list.take(shift)
                    }
                    val pickedOrigIdx = chosenQuizAnswers[qIdx]

                    MbCard(containerColor = MbColors.SurfaceElevated) {
                        Text("P${qIdx + 1}. ${q.question}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        order.forEach { origIdx ->
                            val selected = pickedOrigIdx == origIdx
                            OutlinedButton(
                                onClick = { chosenQuizAnswers[qIdx] = origIdx },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text((if (selected) "✓ " else "") + q.options[origIdx], style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (pickedOrigIdx != null) {
                            val ok = pickedOrigIdx == q.correctIndex
                            Text(
                                if (ok) "¡Correcto! Fuente: [${q.citation}]"
                                else "Revisa [${q.citation}]: ${q.explanation.take(150)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) MbColors.Success else MbColors.Warning,
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
