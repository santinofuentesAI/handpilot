package com.mobilebot.app.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File

/**
 * Clean Noir Craft confirmation dialog for destructive everyday actions
 * (deleting AI models, generated images, bots, or clearing chat history).
 */
@Composable
fun MbConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "Eliminar",
    cancelText: String = "Cancelar",
    isDestructive: Boolean = true,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MbColors.SurfaceElevated,
            border = BorderStroke(0.75.dp, MbColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MbColors.TextPrimary,
                )
                Text(
                    message,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MbColors.TextSecondary,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MbSecondaryButton(
                        text = cancelText,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    if (isDestructive) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MbColors.Danger)
                                .mbClickable(pressedScale = 0.96f) {
                                    onConfirm()
                                    onDismiss()
                                },
                        ) {
                            Text(
                                confirmText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.PureWhite,
                            )
                        }
                    } else {
                        MbPrimaryButton(
                            text = confirmText,
                            onClick = {
                                onConfirm()
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full-screen OLED image preview modal with 1-tap Save to Gallery, Send to Chat, and Delete.
 */
@Composable
fun MbImagePreviewDialog(
    file: File,
    onDismiss: () -> Unit,
    onSaveToGallery: (() -> Unit)? = null,
    onSendToChat: (() -> Unit)? = null,
    onScanToPdf: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    var askDelete by remember { mutableStateOf(false) }
    var savedFeedback by remember { mutableStateOf(false) }
    val bmp = rememberAsyncImageBitmap(file)
    val sizeKb = remember(file.absolutePath, file.length()) {
        (file.length() / 1024L).coerceAtLeast(1L)
    }

    if (askDelete && onDelete != null) {
        MbConfirmDialog(
            title = "Eliminar imagen",
            message = "¿Quieres eliminar '${file.name}' de tu dispositivo? Esta acción no se puede deshacer.",
            confirmText = "Eliminar",
            onConfirm = {
                onDelete()
                onDismiss()
            },
            onDismiss = { askDelete = false },
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF5000000))
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar with file info + close
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        file.name,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "$sizeKb KB · Local",
                        fontSize = 12.sp,
                        color = MbColors.TextSecondary,
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MbColors.SurfaceElevated)
                        .border(0.75.dp, MbColors.Border, CircleShape)
                        .mbClickable(pressedScale = 0.92f, onClick = onDismiss),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cerrar vista previa", tint = MbColors.TextPrimary, modifier = Modifier.size(19.dp))
                }
            }

            // Full-frame centered image preview
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = file.name,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(18.dp)),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Text("No se pudo previsualizar esta imagen.", color = MbColors.TextSecondary, fontSize = 14.sp)
                }
            }

            // Clean bottom action bar
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (onSaveToGallery != null) {
                    MbPrimaryButton(
                        text = if (savedFeedback) "Guardada ✓" else "Descargar",
                        leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            onSaveToGallery()
                            savedFeedback = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (onSendToChat != null) {
                    MbSecondaryButton(
                        text = "Al chat",
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                        onClick = {
                            onSendToChat()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (onScanToPdf != null) {
                    MbSecondaryButton(
                        text = "OCR→PDF",
                        leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                        onClick = {
                            onScanToPdf()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (onDelete != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF221114))
                            .border(0.75.dp, MbColors.Danger.copy(alpha = 0.45f), CircleShape)
                            .mbClickable(pressedScale = 0.92f) { askDelete = true },
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Eliminar imagen", tint = MbColors.Danger, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}
