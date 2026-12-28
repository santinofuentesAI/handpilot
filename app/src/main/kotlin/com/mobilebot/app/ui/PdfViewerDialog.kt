package com.mobilebot.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mobilebot.app.media.AndroidPdfPageRenderer
import com.mobilebot.ecosystem.BookCitation
import com.mobilebot.ecosystem.IndexedBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full-screen in-app PDF & Document Viewer with an integrated offline search engine:
 * - Renders real PDF pages via Android PdfRenderer (or clean paginated text for EPUB/TXT/MD).
 * - Live search bar queries the book's local vector/BM25 index and jumps directly to any matching page.
 */
@Composable
fun PdfViewerDialog(
    book: IndexedBook,
    initialPageZeroBased: Int = 0,
    onSearchInBook: suspend (query: String) -> List<BookCitation>,
    onDismiss: () -> Unit,
) {
    val file = remember(book.filePath) { File(book.filePath) }
    val isPdf = remember(file.absolutePath) { AndroidPdfPageRenderer.isPdf(file) }

    var totalPages by remember(book.id) { mutableIntStateOf(book.totalPages.coerceAtLeast(1)) }
    var currentPage by remember(book.id, initialPageZeroBased) { mutableIntStateOf(initialPageZeroBased.coerceAtLeast(0)) }
    var renderedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var textPages by remember(book.id) { mutableStateOf<List<String>>(emptyList()) }
    var isLoadingPage by remember { mutableStateOf(true) }

    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<BookCitation>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    // Load page count or text pages once
    LaunchedEffect(book.id) {
        withContext(Dispatchers.IO) {
            if (isPdf) {
                val count = AndroidPdfPageRenderer.getPdfPageCount(file)
                if (count > 0) totalPages = count
            } else {
                val pages = AndroidPdfPageRenderer.loadTextDocumentPages(file)
                textPages = pages
                totalPages = pages.size.coerceAtLeast(1)
            }
        }
    }

    // Render current PDF page asynchronously
    LaunchedEffect(book.id, currentPage, isPdf, textPages.size) {
        if (isPdf) {
            isLoadingPage = true
            val bmp = withContext(Dispatchers.IO) {
                AndroidPdfPageRenderer.renderPdfPage(file, currentPage)
            }
            renderedBitmap = bmp
            isLoadingPage = false
        } else {
            isLoadingPage = false
        }
    }

    // Live debounced search inside the opened document
    LaunchedEffect(searchQuery, book.id) {
        val clean = searchQuery.trim()
        if (clean.length < 2) {
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        searchResults = withContext(Dispatchers.Default) {
            onSearchInBook(clean)
        }
        isSearching = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MbColors.Bg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top bar: Title + Page badge + Close
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        book.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${book.format} · Página ${currentPage + 1} de $totalPages",
                        fontSize = 12.sp,
                        color = MbColors.TextSecondary,
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MbColors.SurfaceElevated)
                        .border(0.75.dp, MbColors.Border, CircleShape)
                        .mbClickable(pressedScale = 0.92f, onClick = onDismiss),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cerrar documento", tint = MbColors.TextPrimary, modifier = Modifier.size(18.dp))
                }
            }

            // Integrated Search Engine inside the PDF viewer
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(Modifier.weight(1f)) {
                    MbTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "Buscar palabra o tema dentro de este documento...",
                        singleLine = true,
                    )
                }
                if (searchQuery.isNotBlank()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MbColors.SurfaceSoft)
                            .mbClickable { searchQuery = "" },
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Limpiar búsqueda", tint = MbColors.TextSecondary, modifier = Modifier.size(16.dp))
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MbColors.SurfaceSoft),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = MbColors.TextMuted, modifier = Modifier.size(17.dp))
                    }
                }
            }

            // Live search hits panel (tap any result to jump straight to that exact page!)
            if (searchQuery.trim().length >= 2) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MbColors.SurfaceElevated,
                    border = BorderStroke(0.75.dp, MbColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (isSearching) "Buscando..." else "Coincidencias (${searchResults.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextSecondary,
                            )
                            Text("Toca para ir a la página", fontSize = 11.sp, color = MbColors.TextMuted)
                        }
                        if (!isSearching && searchResults.isEmpty()) {
                            Text("No encontré esa frase en este documento.", fontSize = 12.5.sp, color = MbColors.TextMuted)
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().height(if (searchResults.size <= 2) 115.dp else 165.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(searchResults) { hit ->
                                    val targetIdx = AndroidPdfPageRenderer.parseZeroBasedPageIndex(hit.pageLabel)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MbColors.Surface)
                                            .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(10.dp))
                                            .mbClickable(pressedScale = 0.98f) {
                                                currentPage = targetIdx.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
                                                searchQuery = ""
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                    ) {
                                        MbBadge(hit.pageLabel.ifBlank { "p. ${targetIdx + 1}" }, MbColors.Success)
                                        Text(
                                            hit.excerpt,
                                            fontSize = 12.sp,
                                            color = MbColors.TextPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Document Page Viewport
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isPdf) Color(0xFF101014) else MbColors.SurfaceElevated)
                    .border(0.75.dp, MbColors.Border, RoundedCornerShape(18.dp)),
            ) {
                when {
                    isLoadingPage -> {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp, color = MbColors.PureWhite)
                    }
                    isPdf && renderedBitmap != null -> {
                        Image(
                            bitmap = renderedBitmap!!.asImageBitmap(),
                            contentDescription = "Página ${currentPage + 1}",
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    isPdf -> {
                        Text(
                            "No se pudo renderizar esta página del PDF.",
                            color = MbColors.TextSecondary,
                            fontSize = 13.5.sp,
                        )
                    }
                    else -> {
                        val pageText = textPages.getOrElse(currentPage) { "" }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                        ) {
                            Text(
                                pageText,
                                fontSize = 14.5.sp,
                                lineHeight = 23.sp,
                                color = MbColors.TextPrimary,
                            )
                        }
                    }
                }
            }

            // Clean Bottom Page Controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                MbSecondaryButton(
                    text = "Anterior",
                    enabled = currentPage > 0,
                    leadingIcon = { Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(18.dp)) },
                    onClick = { if (currentPage > 0) currentPage -= 1 },
                )
                Text(
                    "${currentPage + 1} / $totalPages",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MbColors.TextPrimary,
                )
                MbSecondaryButton(
                    text = "Siguiente",
                    enabled = currentPage < totalPages - 1,
                    leadingIcon = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(18.dp)) },
                    onClick = { if (currentPage < totalPages - 1) currentPage += 1 },
                )
            }
        }
    }
}
