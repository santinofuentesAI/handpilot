package com.mobilebot.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.avatar.AvatarConfig
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.GlowPresets

private data class OnboardingSlide(
    val title: String,
    val subtitle: String,
    val avatarState: String,
    val theme: BotAvatarTheme,
    val bullets: List<Pair<ImageVector, String>>,
)

/**
 * First-launch animated onboarding featuring the live Procedural MobileBot avatar
 * explaining in plain, beginner-friendly language what the app is and how it works offline.
 */
@Composable
fun OnboardingScreen(
    avatarConfig: AvatarConfig,
    onFinish: () -> Unit,
    onFinishToModels: () -> Unit,
) {
    val slides = remember {
        listOf(
            OnboardingSlide(
                title = "Hola, soy MobileBot",
                subtitle = "Tu asistente de IA privado que funciona directamente en tu celular, sin internet y sin suscripciones.",
                avatarState = "happy",
                theme = BotAvatarTheme(
                    shapeName = "sphere",
                    glow = GlowPresets.BOT_BLUE,
                    accentArgb = 0xFF4F7CFF.toInt(),
                ),
                bullets = listOf(
                    Icons.Rounded.Lock to "Tus chats, PDFs y fotos nunca salen de tu teléfono.",
                    Icons.Rounded.AutoAwesome to "Funciona desde el primer segundo, sin cuentas ni claves API.",
                ),
            ),
            OnboardingSlide(
                title = "Lee PDFs, escucha y calcula",
                subtitle = "Sube libros o documentos para verlos aquí mismo, buscar páginas exactas, dictar con tu voz o hacer cálculos verificados.",
                avatarState = "searching",
                theme = BotAvatarTheme(
                    shapeName = "hex",
                    glow = GlowPresets.CODER_EMERALD,
                    accentArgb = 0xFF00B894.toInt(),
                ),
                bullets = listOf(
                    Icons.Rounded.Description to "Abre PDFs y EPUBs, busca dentro de ellos y salta a la página exacta.",
                    Icons.Rounded.Mic to "Transcripción de voz en vivo para copiar, editar o enviar al chat.",
                ),
            ),
            OnboardingSlide(
                title = "Elige tu propio ritmo",
                subtitle = "Cada bot tiene su propio chat independiente. Cuando quieras IA aún más potente offline, instala un kit ligero o personalizado.",
                avatarState = "coding",
                theme = BotAvatarTheme(
                    shapeName = "squircle",
                    glow = GlowPresets.DESIGN_AMETHYST,
                    accentArgb = 0xFF9B59B6.toInt(),
                ),
                bullets = listOf(
                    Icons.Rounded.AutoAwesome to "Kit Ultra Ligero (378 MB), Recomendado o Personalizado a tu medida.",
                    Icons.Rounded.Check to "Crea tus propios bots con colores, forma y personalidad única.",
                ),
            ),
        )
    }

    var page by remember { mutableIntStateOf(0) }
    val slide = slides[page]
    val isLast = page == slides.lastIndex

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MbColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Top Skip bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MbBadge("100% En tu celular", MbColors.Success)
            Text(
                "Saltar",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MbColors.TextSecondary,
                modifier = Modifier
                    .mbClickable(pressedScale = 0.94f) { onFinish() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }

        // Animated Live Avatar + Slide Content
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            ProceduralAvatar(
                config = avatarConfig,
                state = slide.avatarState,
                theme = slide.theme,
                seed = page * 17 + 1,
                size = 168.dp,
                maxFps = 45,
                raySamples = 128,
                includeHalo = true,
            )

            Spacer(Modifier.height(28.dp))

            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(240)) { dir * it / 4 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(180)) { -dir * it / 4 } + fadeOut(tween(150)))
                },
                label = "onboarding_slide_content",
            ) { idx ->
                val cur = slides[idx]
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        cur.title,
                        fontSize = 27.sp,
                        letterSpacing = (-0.6).sp,
                        fontWeight = FontWeight.Bold,
                        color = MbColors.PureWhite,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        cur.subtitle,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        color = MbColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        cur.bullets.forEach { (icon, text) ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MbColors.SurfaceElevated,
                                border = BorderStroke(0.75.dp, MbColors.Border),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                ) {
                                    Icon(icon, contentDescription = null, tint = MbColors.PureWhite, modifier = Modifier.size(19.dp))
                                    Text(
                                        text,
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                        color = MbColors.TextPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Animated progress indicator + Action buttons
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                slides.indices.forEach { idx ->
                    val w by animateDpAsState(
                        targetValue = if (idx == page) 24.dp else 7.dp,
                        animationSpec = tween(220),
                        label = "dot_width",
                    )
                    Box(
                        modifier = Modifier
                            .width(w)
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (idx == page) MbColors.PureWhite else MbColors.SurfaceSoft)
                            .mbClickable { page = idx },
                    )
                }
            }

            if (isLast) {
                MbPrimaryButton(
                    text = "Empezar a usar MobileBot",
                    leadingIcon = { Icon(Icons.Rounded.Check, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(18.dp)) },
                    onClick = onFinish,
                    modifier = Modifier.fillMaxWidth(),
                )
                MbSecondaryButton(
                    text = "Ver kits de modelos offline (desde 378 MB)",
                    onClick = onFinishToModels,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                MbPrimaryButton(
                    text = "Siguiente",
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(18.dp)) },
                    onClick = { page += 1 },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
