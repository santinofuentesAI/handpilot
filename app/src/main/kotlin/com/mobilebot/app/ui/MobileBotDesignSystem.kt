package com.mobilebot.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.app.media.BitmapCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * MobileBot "Noir Craft" Design System — minimalist OLED dark craft with crisp typography.
 *
 * Principles:
 * - True pitch-black OLED canvas (#000000), zero muddy navy-blue card soup.
 * - Monochrome graphite surfaces with ultra-fine hairline borders (0.75dp).
 * - High-contrast stark white primary CTAs (#FFFFFF / #000000) for unmistakable hierarchy.
 * - One vivid focal point (the live Procedural Bot Avatar); everything else stays calm.
 * - Tactile ease-out press feedback (0.97 scale, 130ms) on every interactive control.
 */
object MbColors {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF0C0C0E)
    val SurfaceElevated = Color(0xFF141418)
    val SurfaceSoft = Color(0xFF1C1C21)
    val Border = Color(0xFF232329)
    val BorderSubtle = Color(0xFF19191E)

    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFF8E8E93)
    val TextMuted = Color(0xFF5A5A60)

    val PureWhite = Color(0xFFFFFFFF)
    val PureBlack = Color(0xFF000000)

    // Restrained semantic accents (used sparingly for status dots & progress only)
    val Success = Color(0xFF30D158)
    val Warning = Color(0xFFFF9F0A)
    val Danger = Color(0xFFFF453A)
    val Info = Color(0xFFE5E5EA)
}

private val EaseOutSnappy = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

/**
 * Tactile press-scale modifier following design-engineering spring/ease-out discipline.
 */
fun Modifier.mbClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = tween(durationMillis = 130, easing = EaseOutSnappy),
        label = "mbPressScale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (enabled) 1f else 0.42f
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

@Composable
fun MbCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MbColors.Surface,
    borderColor: Color = MbColors.Border,
    cornerRadius: Dp = 24.dp,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun MbSectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    letterSpacing = (-0.25).sp,
                ),
                fontWeight = FontWeight.SemiBold,
                color = MbColors.TextPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
                    color = MbColors.TextSecondary,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun MbBadge(
    text: String,
    color: Color = MbColors.TextSecondary,
    modifier: Modifier = Modifier,
) {
    val isNeutral = color == MbColors.Info || color == MbColors.TextSecondary || color == Color(0xFF94A3B8)
    val bg = if (isNeutral) MbColors.SurfaceSoft else color.copy(alpha = 0.13f)
    val stroke = if (isNeutral) MbColors.Border else color.copy(alpha = 0.28f)
    val fg = if (isNeutral) MbColors.TextSecondary else color
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(0.75.dp, stroke),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
        )
    }
}

/**
 * Stark white-on-black primary pill button with tactile press feedback.
 */
@Composable
fun MbPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .defaultMinSize(minHeight = 50.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (enabled) MbColors.PureWhite else MbColors.SurfaceSoft)
            .mbClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.5.sp),
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) MbColors.PureBlack else MbColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Subtle graphite secondary pill button with crisp 0.75dp hairline border.
 */
@Composable
fun MbSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(MbColors.SurfaceElevated)
            .border(0.75.dp, MbColors.Border, RoundedCornerShape(999.dp))
            .mbClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp),
            fontWeight = FontWeight.Medium,
            color = MbColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Sleek monochrome selectable pill replacing clunky Material FilterChip / AssistChip.
 */
@Composable
fun MbPillChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val bg = if (selected) MbColors.PureWhite else MbColors.SurfaceElevated
    val border = if (selected) MbColors.PureWhite else MbColors.Border
    val fg = if (selected) MbColors.PureBlack else MbColors.TextPrimary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(0.75.dp, border, RoundedCornerShape(999.dp))
            .mbClickable(enabled = enabled, pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 9.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Minimalist graphite rounded text field replacing bulky Material OutlinedTextField chrome.
 */
@Composable
fun MbTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MbColors.SurfaceElevated)
            .border(0.75.dp, MbColors.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                color = MbColors.TextMuted,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            textStyle = TextStyle(
                color = MbColors.TextPrimary,
                fontSize = 16.sp,
                lineHeight = 23.sp,
            ),
            cursorBrush = SolidColor(MbColors.PureWhite),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Crisp monochrome segmented bar (stark white active thumb on pitch-dark track).
 */
@Composable
fun MbSegmentedToggle(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    accentColor: Color = MbColors.PureWhite,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MbColors.Surface)
            .border(0.75.dp, MbColors.Border, RoundedCornerShape(16.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) MbColors.PureWhite else Color.Transparent)
                    .mbClickable(pressedScale = 0.98f) { onSelect(idx) }
                    .padding(vertical = 10.dp, horizontal = 8.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp),
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MbColors.PureBlack else MbColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Decodes local image files off the UI main thread so Compose lists, chat bubbles,
 * and preview modals remain jank-free on 4–8 GB devices.
 */
@Composable
fun rememberAsyncImageBitmap(file: File?): ImageBitmap? {
    val path = file?.absolutePath
    val modified = file?.lastModified() ?: 0L
    var bitmap by remember(path, modified) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path, modified) {
        bitmap = if (file == null || !file.isFile) {
            null
        } else {
            withContext(Dispatchers.IO) {
                BitmapCodec.loadBitmap(file)?.asImageBitmap()
            }
        }
    }
    return bitmap
}
