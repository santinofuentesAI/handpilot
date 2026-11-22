package com.mobilebot.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.sp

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
        modifier = Modifier.fillMaxSize().background(MbColors.Bg).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Editorial Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Libros y PDFs",
                        fontSize = 22.sp,
                        letterSpacing = (-0.5).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    MbBadge("Offline RAG", MbColors.Success)
                }
                Text(
                    "Sube PDF, EPUB, TXT o Markdown y consulta con citas exactas por página.",
                    fontSize = 13.sp,
                    color = MbColors.TextSecondary,
                )
            }
        }

        // Upload & Library Action Card
        item {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbPrimaryButton(
                        text = "Subir PDF / Libro",
                        leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(17.dp)) },
                        onClick = {
                            documentPicker.launch(
                                arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*")
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (books.isEmpty()) {
                        MbSecondaryButton(
                            text = "Guía Demo",
                            onClick = { vm.loadSampleStudyGuide() },
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.mbClickable { showAdvanced = !showAdvanced }.padding(vertical = 2.dp),
                ) {
                    Text(
                        if (showAdvanced) "Ocultar opciones" else "Título personalizado y filtros",
                        fontSize = 12.5.sp,
                        color = MbColors.TextSecondary,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MbColors.TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }

                if (showAdvanced) {
                    MbTextField(
                        value = customBookTitle,
                        onValueChange = { customBookTitle = it },
                        placeholder = "Título personalizado antes de subir (opcional)",
                    )
                    if (selectedBookIds.isNotEmpty()) {
                        MbSecondaryButton(
                            text = "Consultar todos (${books.size})",
                            onClick = { vm.clearBookSelection() },
                        )
                    }
                }

                ingestStatus?.let {
                    Text(it, fontSize = 12.5.sp, color = MbColors.Success)
                }
            }
        }

        if (books.isNotEmpty()) {
            item {
                MbCard {
                    MbSectionHeader(
                        title = "Tu biblioteca (${books.size})",
                        subtitle = "Toca un documento para filtrar o ejecuta una acción rápida.",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        books.forEach { book ->
                            val checked = book.id in selectedBookIds
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MbPillChip(
                                    text = "${book.title} · ${book.totalPages}p",
                                    selected = checked,
                                    onClick = { vm.toggleBookSelection(book.id) },
                                )
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = "Eliminar libro",
                                    tint = MbColors.TextMuted,
                                    modifier = Modifier.size(18.dp).mbClickable { vm.deleteRagBook(book.id) },
                                )
                            }
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            MbPillChip(
                                text = "Resumen ejecutivo",
                                enabled = !isBusy,
                                leadingIcon = { Icon(Icons.Rounded.Summarize, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                                onClick = {
                                    studyTab = 0
                                    vm.askQuickBookPreset("summary")
                                },
                            )
                        }
                        item {
                            MbPillChip(
                                text = "5 puntos clave",
                                enabled = !isBusy,
                                onClick = {
                                    studyTab = 0
                                    vm.askQuickBookPreset("keypoints")
                                },
                            )
                        }
                        item {
                            MbPillChip(
                                text = "Exportar PDF",
                                enabled = !isBusy,
                                leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                                onClick = { vm.exportBookStudyToPdf() },
                            )
                        }
                    }
                }
            }
        }

        item {
            MbSegmentedToggle(
                options = listOf("Preguntar", "Tarjetas", "Quiz"),
                selectedIndex = studyTab,
                onSelect = { studyTab = it },
            )
        }

        when (studyTab) {
            0 -> {
                item {
                    MbCard {
                        MbTextField(
                            value = questionText,
                            onValueChange = { questionText = it },
                            placeholder = "¿Qué quieres consultar en tus documentos?",
                            singleLine = false,
                            minLines = 2,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MbPrimaryButton(
                                text = "Buscar con citas",
                                enabled = !isBusy && books.isNotEmpty(),
                                onClick = { vm.askBooksQuestion(questionText) },
                            )
                            if (isBusy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MbColors.PureWhite)
                        }
                    }
                }
                answer?.let { ans ->
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            Text(ans.question, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                            Text(ans.answerText, fontSize = 14.5.sp, lineHeight = 22.sp, color = MbColors.TextPrimary)
                            if (ans.citations.isNotEmpty()) {
                                Text("Fuentes verificadas", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextSecondary)
                                ans.citations.forEach { cit ->
                                    MbBadge("${cit.bookTitle} · ${cit.pageLabel.ifBlank { "sec." }}", MbColors.Success)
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
                            MbTextField(
                                value = topicText,
                                onValueChange = { topicText = it },
                                placeholder = "Filtrar por tema específico (opcional)",
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MbPrimaryButton(
                                text = "Crear tarjetas de estudio",
                                enabled = !isBusy && books.isNotEmpty(),
                                leadingIcon = { Icon(Icons.Rounded.Flip, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                                onClick = { vm.generateStudyFlashcards(topicText) },
                            )
                            if (isBusy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MbColors.PureWhite)
                        }
                    }
                }
                items(flashcards) { card ->
                    var flipped by remember(card) { mutableStateOf(false) }
                    MbCard(
                        containerColor = if (flipped) MbColors.SurfaceSoft else MbColors.SurfaceElevated,
                        borderColor = if (flipped) MbColors.Success.copy(alpha = 0.45f) else MbColors.Border,
                        modifier = Modifier.mbClickable(pressedScale = 0.98f) { flipped = !flipped },
                    ) {
                        Text(
                            if (flipped) "Respuesta · toca para volver" else "Pregunta · toca para voltear",
                            fontSize = 11.5.sp,
                            color = if (flipped) MbColors.Success else MbColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(if (flipped) card.back else card.front, fontSize = 15.sp, lineHeight = 22.sp, color = MbColors.TextPrimary)
                        Text("Fuente: [${card.citation}]", fontSize = 11.5.sp, color = MbColors.TextMuted)
                    }
                }
            }

            2 -> {
                item {
                    MbCard {
                        if (showAdvanced) {
                            MbTextField(
                                value = topicText,
                                onValueChange = { topicText = it },
                                placeholder = "Filtrar tema para quiz (opcional)",
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MbPrimaryButton(
                                text = "Generar quiz",
                                enabled = !isBusy && books.isNotEmpty(),
                                leadingIcon = { Icon(Icons.Rounded.Quiz, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                                onClick = { vm.generateStudyQuiz(topicText) },
                            )
                            if (isBusy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MbColors.PureWhite)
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
                        Text("P${qIdx + 1}. ${q.question}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        order.forEach { origIdx ->
                            val selected = pickedOrigIdx == origIdx
                            MbPillChip(
                                text = (if (selected) "✓ " else "") + q.options[origIdx],
                                selected = selected,
                                onClick = { chosenQuizAnswers[qIdx] = origIdx },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (pickedOrigIdx != null) {
                            val ok = pickedOrigIdx == q.correctIndex
                            Text(
                                if (ok) "Correcto · [${q.citation}]"
                                else "Revisa [${q.citation}]: ${q.explanation.take(150)}",
                                fontSize = 12.5.sp,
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
