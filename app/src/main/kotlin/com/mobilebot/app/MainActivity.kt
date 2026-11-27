package com.mobilebot.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mobilebot.app.ui.BookStudyScreen
import com.mobilebot.app.ui.BotsAndModelsScreen
import com.mobilebot.app.ui.ChatScreen
import com.mobilebot.app.ui.ComputerAndCanvasScreen
import com.mobilebot.app.ui.ImagineAndVoiceScreen
import com.mobilebot.app.ui.LearningAndSecurityScreen
import com.mobilebot.app.ui.MbColors
import com.mobilebot.app.ui.MbSegmentedToggle
import com.mobilebot.app.ui.MobileBotViewModel
import com.mobilebot.app.ui.ModelHubScreen
import com.mobilebot.app.ui.OnboardingScreen
import com.mobilebot.app.ui.RoutinesAndConnectorsScreen
import com.mobilebot.app.ui.SkillsAndGuidelinesScreen
import com.mobilebot.app.ui.mbClickable

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
        )
        super.onCreate(savedInstanceState)
        setContent {
            val vm: MobileBotViewModel = viewModel()

            // True monochrome OLED Noir Craft scheme — zero muddy navy-blue Material chrome
            val noirScheme = darkColorScheme(
                primary = MbColors.PureWhite,
                onPrimary = MbColors.PureBlack,
                primaryContainer = MbColors.SurfaceSoft,
                onPrimaryContainer = MbColors.TextPrimary,
                secondary = MbColors.Success,
                onSecondary = MbColors.PureBlack,
                background = MbColors.Bg,
                onBackground = MbColors.TextPrimary,
                surface = MbColors.Surface,
                onSurface = MbColors.TextPrimary,
                surfaceVariant = MbColors.SurfaceElevated,
                onSurfaceVariant = MbColors.TextSecondary,
                outline = MbColors.Border,
                outlineVariant = MbColors.BorderSubtle,
            )
            MaterialTheme(colorScheme = noirScheme) {
                MobileBotRootScreen(vm = vm)
            }
        }
    }
}

private data class DockTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

@Composable
fun MobileBotRootScreen(vm: MobileBotViewModel = viewModel()) {
    val showOnboarding by vm.showOnboarding.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var initialSettingsSection by remember { mutableIntStateOf(0) }
    var initialMoreSection by remember { mutableIntStateOf(0) }
    val haptics = LocalHapticFeedback.current

    if (showOnboarding) {
        OnboardingScreen(
            avatarConfig = vm.c.avatarConfig,
            onFinish = { vm.completeOnboarding() },
            onFinishToModels = {
                vm.completeOnboarding()
                initialSettingsSection = 1
                selectedTab = 3
            },
        )
        return
    }
    val tabs = remember {
        listOf(
            DockTab("Chat", Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline),
            DockTab("Libros", Icons.AutoMirrored.Rounded.MenuBook, Icons.AutoMirrored.Outlined.MenuBook),
            DockTab("Crear", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
            DockTab("Ajustes", Icons.Rounded.Tune, Icons.Outlined.Tune),
        )
    }

    Scaffold(
        containerColor = MbColors.Bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MbColors.Bg)
                    .navigationBarsPadding(),
            ) {
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        val active = selectedTab == idx
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { contentDescription = tab.label }
                                .mbClickable(pressedScale = 0.93f) {
                                    if (selectedTab != idx) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedTab = idx
                                    }
                                }
                                .padding(vertical = 5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (active) MbColors.PureWhite else Color.Transparent),
                            )
                            Spacer(Modifier.height(5.dp))
                            Icon(
                                imageVector = if (active) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label,
                                tint = if (active) MbColors.PureWhite else MbColors.TextMuted,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) MbColors.PureWhite else MbColors.TextMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MbColors.Bg)
                .statusBarsPadding()
                .padding(padding)
                .imePadding(),
        ) {
            Crossfade(
                targetState = selectedTab,
                animationSpec = tween(durationMillis = 160),
                label = "main_tab_crossfade",
            ) { tabIdx ->
                when (tabIdx) {
                    0 -> ChatScreen(
                        vm = vm,
                        onNavigateTab = { selectedTab = it },
                        onOpenModels = {
                            initialSettingsSection = 1
                            selectedTab = 3
                        },
                        onOpenSkills = {
                            initialSettingsSection = 2
                            initialMoreSection = 1
                            selectedTab = 3
                        },
                    )
                    1 -> BookStudyScreen(vm)
                    2 -> ImagineAndVoiceScreen(vm = vm, onNavigateTab = { selectedTab = it })
                    3 -> SystemHubScreen(
                        vm = vm,
                        initialSection = initialSettingsSection,
                        initialMoreSection = initialMoreSection,
                        onNavigateTab = { selectedTab = it },
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemHubScreen(
    vm: MobileBotViewModel,
    initialSection: Int = 0,
    initialMoreSection: Int = 0,
    onNavigateTab: (Int) -> Unit = {},
) {
    var section by remember(initialSection) { mutableIntStateOf(initialSection) }
    Column(Modifier.fillMaxSize().background(MbColors.Bg)) {
        MbSegmentedToggle(
            options = listOf("Mis Bots", "Modelos", "Más"),
            selectedIndex = section,
            onSelect = { section = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                0 -> BotsAndModelsScreen(vm)
                1 -> ModelHubScreen(vm)
                2 -> AdvancedSettingsHub(
                    vm = vm,
                    initialMoreSection = initialMoreSection,
                    onNavigateTab = onNavigateTab,
                )
            }
        }
    }
}

@Composable
private fun AdvancedSettingsHub(
    vm: MobileBotViewModel,
    initialMoreSection: Int = 0,
    onNavigateTab: (Int) -> Unit = {},
) {
    var advSection by remember(initialMoreSection) { mutableIntStateOf(initialMoreSection) }
    Column(Modifier.fillMaxSize().background(MbColors.Bg)) {
        MbSegmentedToggle(
            options = listOf("Privacidad", "Skills", "Rutinas", "Terminal"),
            selectedIndex = advSection,
            onSelect = { advSection = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (advSection) {
                0 -> LearningAndSecurityScreen(vm)
                1 -> SkillsAndGuidelinesScreen(vm = vm, onNavigateTab = onNavigateTab)
                2 -> RoutinesAndConnectorsScreen(vm)
                3 -> ComputerAndCanvasScreen(vm)
            }
        }
    }
}
