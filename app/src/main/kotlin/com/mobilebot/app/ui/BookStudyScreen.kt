package com.mobilebot.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.app.media.AndroidPdfPageRenderer
import com.mobilebot.ecosystem.IndexedBook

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
    val autoVaultRag by vm.autoVaultRagEnabled.collectAsState()
    val podcastTitle by vm.podcastTitle.collectAsState()
    val podcastPlaying by vm.podcastPlaying.collectAsState()
    val bookFolders by vm.bookFolders.collectAsState()
    val bookFolderMap by vm.bookFolderMap.collectAsState()

    var activeFolderFilter by remember { mutableStateOf<String?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var bookPendingFolderAssign by remember { mutableStateOf<IndexedBook?>(null) }

    val imageToPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val label = activeFolderFilter ?: "Escaneo"
            vm.createPdfFromImageUris(uris, title = label)
        }
    }

    val visibleBooks = remember(books, activeFolderFilter, bookFolderMap) {
        if (activeFolderFilter == null) books
        else books.filter { bookFolderMap[it.id] == activeFolderFilter }
    }

    var studyTab by remember { mutableIntStateOf(0) }
    var showAdvanced by remember { mutableStateOf(false) }
    var customBookTitle by remember { mutableStateOf("") }
    var questionText by remember { mutableStateOf("") }
    var topicText by remember { mutableStateOf("") }
    var viewerState by remember { mutableStateOf<Pair<IndexedBook, Int>?>(null) }
    var pendingDeleteBook by remember { mutableStateOf<IndexedBook?>(null) }
    val chosenQuizAnswers = remember(quiz) { mutableStateMapOf<Int, Int>() }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            vm.importLocalBookUri(uri, customTitle = customBookTitle)
            customBookTitle = ""
        }
    }

    val multiDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.importMultipleBookUris(uris)
        }
    }

    val folderTreePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            vm.importVaultFolderTree(treeUri)
        }
    }

    viewerState?.let { (book, pageIdx) ->
        PdfViewerDialog(
            book = book,
            initialPageZeroBased = pageIdx,
            onSearchInBook = { q -> vm.searchInsideBook(book.id, q) },
            onDismiss = { viewerState = null },
        )
    }

    pendingDeleteBook?.let { book ->
        MbConfirmDialog(
            title = "Quitar documento",
            message = "¿Eliminar '${book.title}' de tu biblioteca? Podrás volver a subirlo cuando quieras.",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteRagBook(book.id) },
            onDismiss = { pendingDeleteBook = null },
        )
    }

    if (showCreateFolderDialog) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showCreateFolderDialog = false }) {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                Text("Nueva carpeta", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                MbTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    placeholder = "Ej. Universidad, Trabajo, Contratos...",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbSecondaryButton(
                        text = "Cancelar",
                        onClick = { showCreateFolderDialog = false },
                        modifier = Modifier.weight(1f),
                    )
                    MbPrimaryButton(
                        text = "Crear",
                        onClick = {
                            if (newFolderName.isNotBlank()) {
                                vm.createBookFolder(newFolderName)
                                activeFolderFilter = newFolderName.trim()
                                newFolderName = ""
                            }
                            showCreateFolderDialog = false
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    bookPendingFolderAssign?.let { targetBook ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { bookPendingFolderAssign = null }) {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                Text("Mover a carpeta", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                Text(targetBook.title, fontSize = 12.5.sp, color = MbColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        MbPillChip(
                            text = "Sin carpeta",
                            selected = bookFolderMap[targetBook.id] == null,
                            onClick = {
                                vm.assignBookToFolder(targetBook.id, null)
                                bookPendingFolderAssign = null
                            },
                        )
                    }
                    items(bookFolders) { folder ->
                        MbPillChip(
                            text = folder,
                            selected = bookFolderMap[targetBook.id] == folder,
                            onClick = {
                                vm.assignBookToFolder(targetBook.id, folder)
                                bookPendingFolderAssign = null
                            },
                        )
                    }
                }
                MbSecondaryButton(
                    text = "+ Nueva carpeta",
                    onClick = {
                        bookPendingFolderAssign = null
                        showCreateFolderDialog = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MbColors.Bg).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Clean Minimal Header
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Biblioteca",
                        fontSize = 24.sp,
                        letterSpacing = (-0.5).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        if (books.isEmpty()) "Documentos 100% privados en tu celular" else "${books.size} documento(s) listo(s) offline",
                        fontSize = 12.5.sp,
                        color = MbColors.TextMuted,
                    )
                }
                if (books.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MbSecondaryButton(
                            text = "Fotos→PDF",
                            onClick = { imageToPdfPicker.launch(arrayOf("image/*")) },
                        )
                        MbSecondaryButton(
                            text = "+ Subir",
                            onClick = {
                                documentPicker.launch(
                                    arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*")
                                )
                            },
                        )
                    }
                } else {
                    MbBadge("100% Offline", MbColors.Success)
                }
            }
        }

        // Active audio summary mini-player
        if (podcastPlaying && podcastTitle != null) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MbColors.Success.copy(alpha = 0.12f))
                        .border(0.75.dp, MbColors.Success.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            "Reproduciendo resumen",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.Success,
                        )
                        Text(
                            podcastTitle.orEmpty(),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MbColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    MbPillChip(
                        text = "Detener",
                        selected = true,
                        onClick = { vm.stopBookPodcast() },
                    )
                }
            }
        }

        // Compact overview strip when documents exist
        if (books.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MbColors.Surface)
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("${books.size}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                            Text("Documentos", fontSize = 11.sp, color = MbColors.TextMuted)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MbColors.Surface)
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("${selectedBookIds.size}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                            Text("Activos", fontSize = 11.sp, color = MbColors.TextMuted)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (autoVaultRag) MbColors.Success.copy(alpha = 0.12f) else MbColors.Surface)
                            .border(
                                0.75.dp,
                                if (autoVaultRag) MbColors.Success.copy(alpha = 0.4f) else MbColors.Border,
                                RoundedCornerShape(12.dp),
                            )
                            .mbClickable(pressedScale = 0.96f) { vm.setAutoVaultRagEnabled(!autoVaultRag) }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                if (autoVaultRag) "Citas ON" else "Citas OFF",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (autoVaultRag) MbColors.Success else MbColors.TextSecondary,
                            )
                            Text("Auto en chat", fontSize = 11.sp, color = MbColors.TextMuted)
                        }
                    }
                }
            }
        }

        // Clean Folder / Collections strip (filter books & RAG by folder)
        if (books.isNotEmpty() || bookFolders.isNotEmpty()) {
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    item {
                        MbPillChip(
                            text = "Todas (${books.size})",
                            selected = activeFolderFilter == null,
                            onClick = { activeFolderFilter = null },
                        )
                    }
                    items(bookFolders) { folder ->
                        val count = books.count { bookFolderMap[it.id] == folder }
                        MbPillChip(
                            text = "$folder ($count)",
                            selected = activeFolderFilter == folder,
                            onClick = {
                                activeFolderFilter = if (activeFolderFilter == folder) null else folder
                            },
                        )
                    }
                    item {
                        MbPillChip(
                            text = "+ Carpeta",
                            selected = false,
                            onClick = { showCreateFolderDialog = true },
                        )
                    }
                }
            }
        }

        // First-time calm empty state OR compact controls when documents exist
        if (books.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MbColors.Surface)
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(18.dp)),
                    ) {
                        Icon(
                            Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            tint = MbColors.TextPrimary,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Text(
                        "Sube tu primer documento",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.3).sp,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        "PDF, EPUB o apuntes. Léelos aquí mismo, busca por página y pregúntale a tu asistente con citas exactas.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MbColors.TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    // 3 clear capability pills so first-time users immediately see the value
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        listOf("Citas exactas", "Flashcards", "Quiz offline").forEach { tag ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MbColors.Surface)
                                    .border(0.5.dp, MbColors.Border, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(tag, fontSize = 11.5.sp, color = MbColors.TextSecondary)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    MbPrimaryButton(
                        text = "Subir PDF o libro",
                        leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(17.dp)) },
                        onClick = {
                            documentPicker.launch(
                                arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*")
                            )
                        },
                        modifier = Modifier.fillMaxWidth(0.78f),
                    )
                    Text(
                        "Probar con guía demo",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MbColors.TextSecondary,
                        modifier = Modifier
                            .mbClickable { vm.loadSampleStudyGuide() }
                            .padding(vertical = 6.dp, horizontal = 12.dp),
                    )
                }
            }
        }

        // Progressive disclosure for vault/batch/sync options (keeps first impression ultra clean)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .mbClickable { showAdvanced = !showAdvanced }
                        .padding(vertical = 6.dp),
                ) {
                    Text(
                        if (showAdvanced) "Ocultar opciones de biblioteca" else "Más opciones (lotes, carpeta, citas en chat)",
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
                    MbCard(containerColor = MbColors.Surface) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            MbSecondaryButton(
                                text = "Varios archivos",
                                onClick = {
                                    multiDocumentPicker.launch(
                                        arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*")
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                            MbSecondaryButton(
                                text = "Carpeta",
                                onClick = { folderTreePicker.launch(null) },
                                modifier = Modifier.weight(1f),
                            )
                            MbSecondaryButton(
                                text = "Sincronizar",
                                onClick = { vm.syncWorkspaceToVault() },
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Auto-citar documentos en el chat",
                                fontSize = 12.5.sp,
                                color = MbColors.TextSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            androidx.compose.material3.Switch(
                                checked = autoVaultRag,
                                onCheckedChange = { vm.setAutoVaultRagEnabled(it) },
                            )
                        }
                        MbTextField(
                            value = customBookTitle,
                            onValueChange = { customBookTitle = it },
                            placeholder = "Título personalizado antes de subir (opcional)",
                        )
                        if (selectedBookIds.isNotEmpty()) {
                            MbSecondaryButton(
                                text = "Buscar en todos (${books.size})",
                                onClick = { vm.clearBookSelection() },
                            )
                        }
                    }
                }

                ingestStatus?.let {
                    Text(it, fontSize = 12.5.sp, color = MbColors.Success, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }

        if (books.isNotEmpty()) {
            item {
                MbCard {
                    MbSectionHeader(
                        title = "Tu biblioteca (${books.size})",
                        subtitle = "Abre un documento para leerlo y buscar en sus páginas, o fíltalo para tus preguntas.",
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        visibleBooks.forEach { book ->
                            val checked = book.id in selectedBookIds
                            val assignedFolder = bookFolderMap[book.id]
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MbColors.SurfaceSoft)
                                    .border(
                                        width = if (checked) 1.dp else 0.5.dp,
                                        color = if (checked) MbColors.PureWhite.copy(alpha = 0.45f) else MbColors.BorderSubtle,
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            book.title,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MbColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (assignedFolder != null) "${book.totalPages} págs · ${book.format} · $assignedFolder"
                                            else "${book.totalPages} págs · ${book.format}",
                                            fontSize = 11.5.sp,
                                            color = MbColors.TextMuted,
                                        )
                                    }
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MbColors.Surface)
                                            .mbClickable { pendingDeleteBook = book },
                                    ) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = "Eliminar libro",
                                            tint = MbColors.TextMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    MbPrimaryButton(
                                        text = "Ver / Buscar",
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.Search,
                                                contentDescription = null,
                                                tint = MbColors.PureBlack,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        },
                                        onClick = { viewerState = book to 0 },
                                    )
                                    MbPillChip(
                                        text = if (checked) "Filtrado ✓" else "Filtrar",
                                        selected = checked,
                                        onClick = { vm.toggleBookSelection(book.id) },
                                    )
                                    val isThisPlaying = podcastPlaying && podcastTitle == book.title
                                    MbPillChip(
                                        text = assignedFolder ?: "Carpeta",
                                        selected = assignedFolder != null,
                                        onClick = { bookPendingFolderAssign = book },
                                    )
                                    MbPillChip(
                                        text = if (isThisPlaying) "Detener" else "Escuchar",
                                        selected = isThisPlaying,
                                        onClick = {
                                            if (isThisPlaying) vm.stopBookPodcast()
                                            else vm.playBookPodcast(book)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            MbPillChip(
                                text = "Resumen",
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
                            placeholder = "Pregunta algo sobre tus PDFs o busca un concepto...",
                            singleLine = false,
                            minLines = 2,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MbPrimaryButton(
                                text = "Buscar con citas",
                                enabled = !isBusy && books.isNotEmpty(),
                                onClick = { vm.askBooksQuestion(questionText) },
                            )
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MbColors.PureWhite)
                                MbSecondaryButton(
                                    text = "Cancelar",
                                    leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                                    onClick = { vm.cancelActiveTurn() },
                                )
                            }
                        }
                    }
                }
                answer?.let { ans ->
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            Text(ans.question, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                            Text(ans.answerText, fontSize = 14.5.sp, lineHeight = 22.sp, color = MbColors.TextPrimary)
                            if (ans.citations.isNotEmpty()) {
                                Text(
                                    "Fuentes encontradas · toca cualquiera para abrir esa página",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MbColors.TextSecondary,
                                )
                                ans.citations.forEach { cit ->
                                    val matchingBook = books.firstOrNull {
                                        it.title.equals(cit.bookTitle, ignoreCase = true) ||
                                            it.filePath.endsWith(cit.bookTitle, ignoreCase = true)
                                    } ?: books.firstOrNull()
                                    val pageIdx = AndroidPdfPageRenderer.parseZeroBasedPageIndex(cit.pageLabel)
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MbColors.SurfaceSoft)
                                            .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(12.dp))
                                            .mbClickable(enabled = matchingBook != null, pressedScale = 0.98f) {
                                                matchingBook?.let { viewerState = it to pageIdx }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            MbBadge("${cit.bookTitle} · ${cit.pageLabel.ifBlank { "p. 1" }}", MbColors.Success)
                                            if (matchingBook != null) {
                                                Text(
                                                    "Abrir →",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MbColors.TextPrimary,
                                                )
                                            }
                                        }
                                        Text(
                                            "\"${cit.excerpt}\"",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MbColors.TextSecondary,
                                        )
                                    }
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
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MbColors.PureWhite)
                                MbSecondaryButton(
                                    text = "Cancelar",
                                    leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                                    onClick = { vm.cancelActiveTurn() },
                                )
                            }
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
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MbColors.PureWhite)
                                MbSecondaryButton(
                                    text = "Cancelar",
                                    leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                                    onClick = { vm.cancelActiveTurn() },
                                )
                            }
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
