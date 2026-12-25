package com.mobilebot.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import java.io.File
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
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.runtime.mutableStateOf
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
import com.mobilebot.app.ui.BlockchainModeScreen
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
    private val mainVm: MobileBotViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
        )
        super.onCreate(savedInstanceState)
        handleIncomingShareIntent(intent)
        handleShortcutIntent(intent)
        setContent {
            val vm = mainVm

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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_ASSIST, ACTION_QUICK_ASSIST -> mainVm.triggerSystemShortcut(ACTION_QUICK_ASSIST)
            ACTION_SCREEN_COPILOT -> mainVm.triggerSystemShortcut(ACTION_SCREEN_COPILOT)
            ACTION_OPEN_BLOCKCHAIN -> mainVm.triggerSystemShortcut(ACTION_OPEN_BLOCKCHAIN)
        }
    }

    companion object {
        const val ACTION_QUICK_ASSIST = "com.mobilebot.app.ACTION_QUICK_ASSIST"
        const val ACTION_SCREEN_COPILOT = "com.mobilebot.app.ACTION_SCREEN_COPILOT"
        const val ACTION_OPEN_BLOCKCHAIN = "com.mobilebot.app.ACTION_OPEN_BLOCKCHAIN"
    }

    override fun onStop() {
        super.onStop()
        // Never keep reading chat replies aloud in background when not in an active Voice Call
        if (!mainVm.voiceCallState.value.isActive) {
            mainVm.stopSpeaking()
        }
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mime = intent.type.orEmpty()
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
        val sharedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (sharedUri != null) {
            runCatching {
                val ext = when {
                    mime == "application/pdf" -> "pdf"
                    mime.contains("png") -> "png"
                    mime.contains("webp") -> "webp"
                    mime.startsWith("image/") -> "jpg"
                    else -> "bin"
                }
                val dir = File(cacheDir, "shared_inbound").apply { mkdirs() }
                val dest = File(dir, "share_${System.currentTimeMillis()}.$ext")
                contentResolver.openInputStream(sharedUri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                if (dest.isFile && dest.length() > 0L) {
                    mainVm.handleIncomingShare(text = sharedText, file = dest, mimeType = mime)
                }
            }
        } else if (!sharedText.isNullOrBlank()) {
            mainVm.handleIncomingShare(text = sharedText, file = null, mimeType = mime)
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
    var isBlockchainMode by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var initialSettingsSection by remember { mutableIntStateOf(0) }
    var initialMoreSection by remember { mutableIntStateOf(0) }
    val pendingShortcut by vm.pendingSystemShortcut.collectAsState()
    val pendingChainPrefill by vm.pendingBlockchainPrefill.collectAsState()
    val haptics = LocalHapticFeedback.current

    androidx.compose.runtime.LaunchedEffect(pendingShortcut, pendingChainPrefill) {
        when (pendingShortcut) {
            MainActivity.ACTION_OPEN_BLOCKCHAIN -> {
                isBlockchainMode = true
                vm.consumeSystemShortcut()
            }
            MainActivity.ACTION_SCREEN_COPILOT -> {
                isBlockchainMode = false
                selectedTab = 0
                vm.captureScreenForCopilot()
                vm.consumeSystemShortcut()
            }
            MainActivity.ACTION_QUICK_ASSIST -> {
                isBlockchainMode = false
                selectedTab = 0
                if (vm.voiceController.hasMicPermission()) {
                    vm.voiceController.triggerAndroidOfflineSttFallback(autoSendToChat = true)
                }
                vm.consumeSystemShortcut()
            }
        }
        if (pendingChainPrefill != null) {
            isBlockchainMode = true
        }
    }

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
    if (isBlockchainMode) {
        BlockchainModeScreen(
            vm = vm,
            onExit = { isBlockchainMode = false },
        )
        return
    }
    val tabs = remember {
        listOf(
            DockTab("Chat", Icons.Rounded.Forum, Icons.Outlined.Forum),
            DockTab("Biblioteca", Icons.Rounded.LibraryBooks, Icons.Outlined.LibraryBooks),
            DockTab("Estudio", Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq),
            DockTab("Ajustes", Icons.Rounded.Settings, Icons.Outlined.Settings),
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
                        .height(62.dp)
                        .padding(horizontal = 12.dp),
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
                                .mbClickable(pressedScale = 0.94f) {
                                    if (selectedTab != idx) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedTab = idx
                                    }
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .width(48.dp)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (active) MbColors.SurfaceElevated else Color.Transparent),
                            ) {
                                Icon(
                                    imageVector = if (active) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label,
                                    tint = if (active) MbColors.PureWhite else MbColors.TextMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tab.label,
                                fontSize = 12.5.sp,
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
                        onOpenBlockchainMode = { isBlockchainMode = true },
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
