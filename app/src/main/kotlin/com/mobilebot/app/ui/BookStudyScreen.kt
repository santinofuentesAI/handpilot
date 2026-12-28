package com.mobilebot.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
    var showOptionsDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var bookPendingFolderAssign by remember { mutableStateOf<IndexedBook?>(null) }
    var pendingDeleteBook by remember { mutableStateOf<IndexedBook?>(null) }
    var viewerState by remember { mutableStateOf<Pair<IndexedBook, Int>?>(null) }

    var studyTab by remember { mutableIntStateOf(0) }
    var customBookTitle by remember { mutableStateOf("") }
    var questionText by remember { mutableStateOf("") }
    var topicText by remember { mutableStateOf("") }
    val chosenQuizAnswers = remember(quiz) { mutableStateMapOf<Int, Int>() }

    val visibleBooks = remember(books, activeFolderFilter, bookFolderMap) {
        if (activeFolderFilter == null) books
        else books.filter { bookFolderMap[it.id] == activeFolderFilter }
    }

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
        if (uris.isNotEmpty()) vm.importMultipleBookUris(uris)
    }

    val folderTreePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) vm.importVaultFolderTree(treeUri)
    }

    val imageToPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.createPdfFromImageUris(
                uris = uris,
                title = activeFolderFilter ?: "Escaneo",
                targetFolder = activeFolderFilter,
            )
        }
    }

    // --- Dialogs ---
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
            message = "¿Eliminar '${book.title}' de tu biblioteca?",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteRagBook(book.id) },
            onDismiss = { pendingDeleteBook = null },
        )
    }

    if (showCreateFolderDialog) {
        Dialog(onDismissRequest = { showCreateFolderDialog = false }) {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                Text("Nueva carpeta", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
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
                                val clean = newFolderName.trim()
                                vm.createBookFolder(clean)
                                activeFolderFilter = clean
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
        Dialog(onDismissRequest = { bookPendingFolderAssign = null }) {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                Text("Mover a carpeta", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                Text(
                    targetBook.title,
                    fontSize = 13.sp,
                    color = MbColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MbPillChip(
                        text = "Sin carpeta",
                        selected = bookFolderMap[targetBook.id] == null,
                        onClick = {
                            vm.assignBookToFolder(targetBook.id, null)
                            bookPendingFolderAssign = null
                        },
                    )
                    bookFolders.forEach { folder ->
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbSecondaryButton(
                        text = "Cerrar",
                        onClick = { bookPendingFolderAssign = null },
                        modifier = Modifier.weight(1f),
                    )
                    MbPrimaryButton(
                        text = "+ Carpeta",
                        onClick = {
                            bookPendingFolderAssign = null
                            showCreateFolderDialog = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (showOptionsDialog) {
        Dialog(onDismissRequest = { showOptionsDialog = false }) {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Opciones de biblioteca", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MbColors.Surface)
                            .mbClickable { showOptionsDialog = false },
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cerrar", tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MbSecondaryButton(
                        text = "Fotos → PDF",
                        onClick = {
                            showOptionsDialog = false
                            imageToPdfPicker.launch(arrayOf("image/*"))
                        },
                    )
                    MbSecondaryButton(
                        text = "Varios archivos",
                        onClick = {
                            showOptionsDialog = false
                            multiDocumentPicker.launch(arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*"))
                        },
                    )
                    MbSecondaryButton(
                        text = "Importar carpeta",
                        onClick = {
                            showOptionsDialog = false
                            folderTreePicker.launch(null)
                        },
                    )
                    MbSecondaryButton(
                        text = "Sincronizar",
                        onClick = {
                            showOptionsDialog = false
                            vm.syncWorkspaceToVault()
                        },
                    )
                }
                HorizontalDivider(color = MbColors.BorderSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Usar documentos en el chat", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                        Text("Responde citando tus archivos automáticamente", fontSize = 11.5.sp, color = MbColors.TextMuted)
                    }
                    Switch(checked = autoVaultRag, onCheckedChange = { vm.setAutoVaultRagEnabled(it) })
                }
                MbTextField(
                    value = customBookTitle,
                    onValueChange = { customBookTitle = it },
                    placeholder = "Título al subir (opcional)",
                )
                if (selectedBookIds.isNotEmpty()) {
                    MbSecondaryButton(
                        text = "Quitar filtro (${selectedBookIds.size} activos)",
                        onClick = {
                            vm.clearBookSelection()
                            showOptionsDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    // --- Main layout: fixed header + clean scrollable body ---
    Column(modifier = Modifier.fillMaxSize().background(MbColors.Bg)) {
        // Fixed Header (never clips under status bar)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MbColors.Bg)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(
                    "Biblioteca",
                    fontSize = 24.sp,
                    letterSpacing = (-0.5).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MbColors.TextPrimary,
                )
                val subtitle = when {
                    books.isEmpty() -> "Tus archivos 100% privados"
                    autoVaultRag && selectedBookIds.isNotEmpty() -> "${books.size} archivo(s) · ${selectedBookIds.size} filtrados en chat"
                    autoVaultRag -> "${books.size} archivo(s) · Citas activas en chat"
                    else -> "${books.size} archivo(s) offline"
                }
                Text(subtitle, fontSize = 12.5.sp, color = MbColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MbColors.Surface)
                        .border(0.75.dp, MbColors.Border, CircleShape)
                        .mbClickable { showOptionsDialog = true },
                ) {
                    Icon(Icons.Rounded.MoreHoriz, contentDescription = "Opciones", tint = MbColors.TextPrimary, modifier = Modifier.size(19.dp))
                }
                if (books.isNotEmpty()) {
                    MbPrimaryButton(
                        text = "Subir",
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            documentPicker.launch(arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*"))
                        },
                    )
                }
            }
        }
        HorizontalDivider(color = MbColors.BorderSubtle, thickness = 0.5.dp)

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { Spacer(Modifier.height(2.dp)) }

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
                            Text("Escuchando resumen", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MbColors.Success)
                            Text(podcastTitle.orEmpty(), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        MbPillChip(text = "Detener", selected = true, onClick = { vm.stopBookPodcast() })
                    }
                }
            }

            // Status toast inline
            ingestStatus?.let { msg ->
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MbColors.Success.copy(alpha = 0.10f))
                            .border(0.5.dp, MbColors.Success.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(msg, fontSize = 12.sp, color = MbColors.Success)
                    }
                }
            }

            // Empty Library State
            if (books.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(62.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(MbColors.Surface)
                                .border(0.75.dp, MbColors.Border, RoundedCornerShape(20.dp)),
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(28.dp))
                        }
                        Text("Agrega tu primer PDF", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        Text(
                            "Sube PDFs, libros o apuntes. Organízalos en carpetas y pregúntales sin internet.",
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            color = MbColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        MbPrimaryButton(
                            text = "Subir PDF o libro",
                            leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(17.dp)) },
                            onClick = {
                                documentPicker.launch(arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*"))
                            },
                            modifier = Modifier.fillMaxWidth(0.78f),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Text(
                                "Fotos → PDF",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = MbColors.TextSecondary,
                                modifier = Modifier.mbClickable { imageToPdfPicker.launch(arrayOf("image/*")) }.padding(vertical = 6.dp),
                            )
                            Text(
                                "Probar guía demo",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = MbColors.Success,
                                modifier = Modifier.mbClickable { vm.loadSampleStudyGuide() }.padding(vertical = 6.dp),
                            )
                        }
                    }
                }
            } else {
                // Google Drive–style Folder Grid (root view) OR Breadcrumb bar (inside folder)
                item {
                    if (activeFolderFilter == null) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Carpetas", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextSecondary)
                                Text(
                                    "+ Nueva",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MbColors.Success,
                                    modifier = Modifier.mbClickable { showCreateFolderDialog = true }.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                            if (bookFolders.isNotEmpty()) {
                                bookFolders.chunked(2).forEach { pair ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        pair.forEach { folder ->
                                            val count = books.count { bookFolderMap[it.id] == folder }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(MbColors.Surface)
                                                    .border(0.75.dp, MbColors.BorderSubtle, RoundedCornerShape(14.dp))
                                                    .mbClickable(pressedScale = 0.97f) { activeFolderFilter = folder }
                                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.FolderOpen,
                                                    contentDescription = null,
                                                    tint = MbColors.Success,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                                Column(Modifier.weight(1f)) {
                                                    Text(folder, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("$count archivo(s)", fontSize = 11.sp, color = MbColors.TextMuted)
                                                }
                                            }
                                        }
                                        if (pair.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            Text(
                                "Archivos (${visibleBooks.size})",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextSecondary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MbColors.SurfaceElevated)
                                .border(0.75.dp, MbColors.Border, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                "← Carpetas / $activeFolderFilter",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).mbClickable { activeFolderFilter = null },
                            )
                            Text(
                                "Fotos → PDF",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.Success,
                                modifier = Modifier.mbClickable { imageToPdfPicker.launch(arrayOf("image/*")) }.padding(start = 8.dp),
                            )
                        }
                    }
                }

                // Documents List (or clear empty folder state)
                if (visibleBooks.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MbColors.Surface)
                                .border(0.75.dp, MbColors.BorderSubtle, RoundedCornerShape(16.dp))
                                .padding(vertical = 28.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MbColors.TextMuted, modifier = Modifier.size(28.dp))
                            Text(
                                "Carpeta \"$activeFolderFilter\" vacía",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            Text(
                                "Toca \"Carpeta\" en cualquiera de tus documentos para moverlo aquí.",
                                fontSize = 12.5.sp,
                                color = MbColors.TextMuted,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(2.dp))
                            MbSecondaryButton(text = "Ver todos (${books.size})", onClick = { activeFolderFilter = null })
                        }
                    }
                } else {
                    items(visibleBooks, key = { it.id }) { book ->
                        val checked = book.id in selectedBookIds
                        val assignedFolder = bookFolderMap[book.id]
                        val isThisPlaying = podcastPlaying && podcastTitle == book.title

                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MbColors.Surface)
                                .border(
                                    width = if (checked) 1.dp else 0.75.dp,
                                    color = if (checked) MbColors.Success.copy(alpha = 0.55f) else MbColors.BorderSubtle,
                                    shape = RoundedCornerShape(16.dp),
                                )
                                .padding(14.dp),
                        ) {
                            // Top row: icon + title/meta + delete
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth().mbClickable { viewerState = book to 0 },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(MbColors.SurfaceElevated),
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(19.dp))
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        book.title,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MbColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        buildString {
                                            append("${book.totalPages} págs · ${book.format}")
                                            if (assignedFolder != null) append(" · $assignedFolder")
                                        },
                                        fontSize = 12.sp,
                                        color = MbColors.TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(MbColors.SurfaceElevated)
                                        .mbClickable { pendingDeleteBook = book },
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Eliminar", tint = MbColors.TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }

                            // Clean wrapping action row (never truncates!)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MbPillChip(
                                    text = "Leer",
                                    selected = true,
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(14.dp)) },
                                    onClick = { viewerState = book to 0 },
                                )
                                MbPillChip(
                                    text = assignedFolder ?: "Carpeta",
                                    selected = assignedFolder != null,
                                    leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null, tint = if (assignedFolder != null) MbColors.PureBlack else MbColors.TextSecondary, modifier = Modifier.size(14.dp)) },
                                    onClick = { bookPendingFolderAssign = book },
                                )
                                MbPillChip(
                                    text = if (checked) "En filtro ✓" else "Filtrar",
                                    selected = checked,
                                    onClick = { vm.toggleBookSelection(book.id) },
                                )
                                MbPillChip(
                                    text = if (isThisPlaying) "Detener" else "Escuchar",
                                    selected = isThisPlaying,
                                    onClick = { if (isThisPlaying) vm.stopBookPodcast() else vm.playBookPodcast(book) },
                                )
                            }
                        }
                    }
                }

                // Study section (cleanly separated from file management)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Text("Estudiar", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        MbSegmentedToggle(
                            options = listOf("Preguntar", "Tarjetas", "Quiz"),
                            selectedIndex = studyTab,
                            onSelect = { studyTab = it },
                        )
                    }
                }

                when (studyTab) {
                    0 -> {
                        item {
                            MbCard {
                                MbTextField(
                                    value = questionText,
                                    onValueChange = { questionText = it },
                                    placeholder = "Pregunta algo sobre tus documentos...",
                                    singleLine = false,
                                    minLines = 2,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    MbPillChip(
                                        text = "Resumen",
                                        enabled = !isBusy,
                                        leadingIcon = { Icon(Icons.Rounded.Summarize, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp)) },
                                        onClick = { vm.askQuickBookPreset("summary") },
                                    )
                                    MbPillChip(
                                        text = "5 puntos clave",
                                        enabled = !isBusy,
                                        onClick = { vm.askQuickBookPreset("keypoints") },
                                    )
                                    MbPillChip(
                                        text = "Exportar PDF",
                                        enabled = !isBusy,
                                        leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp)) },
                                        onClick = { vm.exportBookStudyToPdf() },
                                    )
                                }
                                if (isBusy) {
                                    BusyActionBar(label = "Buscando en tus documentos...", onCancel = { vm.cancelActiveTurn() })
                                } else {
                                    MbPrimaryButton(
                                        text = "Buscar con citas",
                                        enabled = questionText.isNotBlank(),
                                        onClick = { vm.askBooksQuestion(questionText) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                        answer?.let { ans ->
                            item {
                                MbCard(containerColor = MbColors.SurfaceElevated) {
                                    Text(ans.question, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                                    Text(ans.answerText, fontSize = 14.5.sp, lineHeight = 22.sp, color = MbColors.TextPrimary)
                                    if (ans.citations.isNotEmpty()) {
                                        Text("Fuentes · toca para abrir la página", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextSecondary)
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
                                                        Text("Abrir →", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                                                    }
                                                }
                                                Text("\"${cit.excerpt}\"", style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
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
                                MbTextField(
                                    value = topicText,
                                    onValueChange = { topicText = it },
                                    placeholder = "Tema específico (opcional)",
                                )
                                if (isBusy) {
                                    BusyActionBar(label = "Creando tarjetas...", onCancel = { vm.cancelActiveTurn() })
                                } else {
                                    MbPrimaryButton(
                                        text = "Crear tarjetas de estudio",
                                        leadingIcon = { Icon(Icons.Rounded.Flip, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                                        onClick = { vm.generateStudyFlashcards(topicText) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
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
                                MbTextField(
                                    value = topicText,
                                    onValueChange = { topicText = it },
                                    placeholder = "Tema para el quiz (opcional)",
                                )
                                if (isBusy) {
                                    BusyActionBar(label = "Generando quiz...", onCancel = { vm.cancelActiveTurn() })
                                } else {
                                    MbPrimaryButton(
                                        text = "Generar quiz",
                                        leadingIcon = { Icon(Icons.Rounded.Quiz, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                                        onClick = { vm.generateStudyQuiz(topicText) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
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
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun BusyActionBar(label: String, onCancel: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MbColors.SurfaceSoft)
            .border(0.75.dp, MbColors.BorderSubtle, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MbColors.Success)
            Text(label, fontSize = 13.sp, color = MbColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        MbSecondaryButton(
            text = "Cancelar",
            leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp)) },
            onClick = onCancel,
        )
    }
}
