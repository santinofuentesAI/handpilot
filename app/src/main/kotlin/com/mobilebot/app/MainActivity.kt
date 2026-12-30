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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.ui.text.style.TextOverflow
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
    var initialSettingsSection by remember { mutableIntStateOf(-1) }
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
                                    if (idx == 3 && selectedTab != 3) {
                                        initialSettingsSection = -1
                                    }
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
                        onOpenBlockchainMode = { isBlockchainMode = true },
                    )
                }
            }
        }
    }
}

private enum class SettingsDestination(val title: String) {
    HOME("Ajustes"),
    BOTS("Mis Bots"),
    OFFICE("Oficina Pixel Art"),
    PLAYGROUND("Playground IA (ONNX)"),
    MODELS("Modelos locales"),
    SKILLS("Habilidades"),
    ROUTINES("Rutinas y conectores"),
    TERMINAL("Terminal y navegador"),
    PRIVACY("Privacidad y seguridad"),
}

@Composable
private fun SystemHubScreen(
    vm: MobileBotViewModel,
    initialSection: Int = -1,
    initialMoreSection: Int = 0,
    onNavigateTab: (Int) -> Unit = {},
    onOpenBlockchainMode: () -> Unit = {},
) {
    fun resolveInitial(): SettingsDestination = when (initialSection) {
        0 -> SettingsDestination.BOTS
        1 -> SettingsDestination.MODELS
        2 -> when (initialMoreSection) {
            1 -> SettingsDestination.SKILLS
            2 -> SettingsDestination.ROUTINES
            3 -> SettingsDestination.TERMINAL
            else -> SettingsDestination.PRIVACY
        }
        else -> SettingsDestination.HOME
    }

    var destination by remember(initialSection, initialMoreSection) {
        mutableStateOf(resolveInitial())
    }
    val bots by vm.bots.collectAsState()
    val selectedBotId by vm.selectedBotId.collectAsState()
    val installedIds by vm.installedModelIds.collectAsState()
    val profile by vm.deviceProfile.collectAsState()
    val activeBot = bots.firstOrNull { it.id == selectedBotId } ?: bots.firstOrNull()
    val ramGb = (profile.memory.totalRamMb / 1024.0).let {
        if (it >= 1.0) "%.1f GB".format(it) else "${profile.memory.totalRamMb} MB"
    }

    if (destination == SettingsDestination.HOME) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MbColors.Bg)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Ajustes",
                        fontSize = 24.sp,
                        letterSpacing = (-0.5).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        "Configura tu IA local sin perderte",
                        fontSize = 12.5.sp,
                        color = MbColors.TextMuted,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MbColors.Success.copy(alpha = 0.12f))
                        .border(0.5.dp, MbColors.Success.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        "100% Offline",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.Success,
                    )
                }
            }

            // Live device & active AI status card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MbColors.Surface)
                    .border(0.75.dp, MbColors.Border, RoundedCornerShape(18.dp))
                    .mbClickable(pressedScale = 0.985f) { destination = SettingsDestination.MODELS }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MbColors.SurfaceElevated)
                                .border(0.5.dp, MbColors.Border, RoundedCornerShape(12.dp)),
                        ) {
                            Icon(
                                Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = MbColors.TextPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                activeBot?.name ?: "HandPilot",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            Text(
                                activeBot?.brainConfig?.localModelId ?: "Sin modelo activo",
                                fontSize = 12.sp,
                                color = MbColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MbColors.TextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsStatPill("RAM $ramGb", Modifier.weight(1f))
                    SettingsStatPill("${installedIds.size} modelos", Modifier.weight(1f))
                    SettingsStatPill("${bots.size} bots", Modifier.weight(1f))
                }
                val activeMaxTok = activeBot?.brainConfig?.maxTokens
                val activeProfile = com.mobilebot.runtime.PerformanceProfile.entries
                    .firstOrNull { it.maxOutputTokens == activeMaxTok }
                    ?: com.mobilebot.runtime.PerformanceProfile.BALANCED
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(MbColors.Bg)
                        .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(11.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    com.mobilebot.runtime.PerformanceProfile.entries.forEach { profileOption ->
                        val selected = profileOption == activeProfile
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) MbColors.SurfaceElevated else Color.Transparent)
                                .mbClickable(pressedScale = 0.96f) {
                                    vm.applyPerformanceProfile(profileOption)
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            Text(
                                profileOption.label,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) MbColors.TextPrimary else MbColors.TextMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    activeProfile.summary,
                    fontSize = 11.sp,
                    color = MbColors.TextMuted,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }

            // Section 1: Asistentes e IA
            SettingsSectionGroup(title = "Asistentes e IA") {
                SettingsRowItem(
                    icon = Icons.Rounded.SmartToy,
                    title = "Mis Bots",
                    subtitle = "Mascotas pixel, personalidad y voz",
                    onClick = { destination = SettingsDestination.BOTS },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle, modifier = Modifier.padding(start = 56.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Extension,
                    title = "Oficina Pixel Art",
                    subtitle = "Mini-agentes en sus escritorios recibiendo órdenes de Axo",
                    badgeText = "Nuevo",
                    onClick = { destination = SettingsDestination.OFFICE },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle, modifier = Modifier.padding(start = 56.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Memory,
                    title = "Playground IA (ONNX)",
                    subtitle = "GNM v4 Lite 3D, PP-OCRv6, Silero VAD y Visor 3D",
                    badgeText = "Lab",
                    onClick = { destination = SettingsDestination.PLAYGROUND },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle, modifier = Modifier.padding(start = 56.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Memory,
                    title = "Modelos locales",
                    subtitle = "Descarga y cambia modelos de texto, imagen y audio",
                    badgeText = if (installedIds.isNotEmpty()) "${installedIds.size}" else null,
                    onClick = { destination = SettingsDestination.MODELS },
                )
            }

            // Section 2: Herramientas del agente
            SettingsSectionGroup(title = "Herramientas del agente") {
                SettingsRowItem(
                    icon = Icons.Rounded.Extension,
                    title = "Habilidades (Skills)",
                    subtitle = "Reglas y acciones que tu asistente puede usar",
                    onClick = { destination = SettingsDestination.SKILLS },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle, modifier = Modifier.padding(start = 56.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Schedule,
                    title = "Rutinas y conectores",
                    subtitle = "Automatizaciones, calendario y recordatorios",
                    onClick = { destination = SettingsDestination.ROUTINES },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle, modifier = Modifier.padding(start = 56.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Terminal,
                    title = "Terminal y navegador",
                    subtitle = "Consola local, sandbox web y archivos",
                    onClick = { destination = SettingsDestination.TERMINAL },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle, modifier = Modifier.padding(start = 56.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.AccountBalanceWallet,
                    title = "Wallet Stellar (Experimental)",
                    subtitle = "Consulta saldo y prueba pagos en Testnet con biometría",
                    badgeText = "Beta",
                    onClick = onOpenBlockchainMode,
                )
            }

            // Section 3: Seguridad
            var benchReport by remember { mutableStateOf<com.mobilebot.agent.NeuralBenchReport?>(null) }
            var benchCopied by remember { mutableStateOf(false) }
            val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current

            SettingsSectionGroup(title = "Seguridad y sistema") {
                SettingsRowItem(
                    icon = Icons.Rounded.Shield,
                    title = "Privacidad y seguridad",
                    subtitle = "Permisos, sandbox offline y recibos SHA-256",
                    onClick = { destination = SettingsDestination.PRIVACY },
                )
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle, modifier = Modifier.padding(start = 56.dp))
                SettingsRowItem(
                    icon = Icons.Rounded.Memory,
                    title = "Device Lab (Benchmark)",
                    subtitle = if (benchReport != null) {
                        "Grado ${benchReport!!.grade} · ${benchReport!!.passedCount}/${benchReport!!.totalCount} · ${if (benchReport!!.supportsDotProd) "ARM dotprod" else "CPU estándar"}"
                    } else {
                        "Mide RAM, CPU y defensas en tu cel (exportable a JSON)"
                    },
                    badgeText = benchReport?.grade,
                    onClick = {
                        benchReport = com.mobilebot.agent.OnDeviceBenchmarkLab.runDiagnostic(
                            profile = profile,
                            lastTokensPerSec = 0.0,
                        )
                        benchCopied = false
                    },
                )
                benchReport?.let { rep ->
                    HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "${rep.availableRamMb}/${rep.totalRamMb} MB libre · ${rep.cpuCores} núcleos",
                            fontSize = 11.5.sp,
                            color = MbColors.TextSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (benchCopied) MbColors.Success.copy(alpha = 0.16f) else MbColors.SurfaceElevated)
                                .border(0.5.dp, if (benchCopied) MbColors.Success.copy(alpha = 0.45f) else MbColors.Border, RoundedCornerShape(999.dp))
                                .mbClickable(pressedScale = 0.94f) {
                                    clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(rep.toJson()))
                                    benchCopied = true
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                if (benchCopied) "JSON copiado ✓" else "Copiar JSON",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (benchCopied) MbColors.Success else MbColors.TextPrimary,
                            )
                        }
                    }
                }
            }

            com.mobilebot.app.ui.LiveResourceMonitorCard()

            Spacer(Modifier.height(12.dp))
        }
    } else {
        Column(Modifier.fillMaxSize().background(MbColors.Bg)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MbColors.Bg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .mbClickable(pressedScale = 0.94f) { destination = SettingsDestination.HOME }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Volver a Ajustes",
                        tint = MbColors.TextPrimary,
                        modifier = Modifier.size(19.dp),
                    )
                    Text(
                        "Ajustes",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = MbColors.TextSecondary,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    destination.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MbColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (destination) {
                    SettingsDestination.HOME -> Unit
                    SettingsDestination.BOTS -> BotsAndModelsScreen(vm)
                    SettingsDestination.OFFICE -> com.mobilebot.app.ui.PixelOfficeScreen(
                        vm = vm,
                        onSendToMainChat = { prompt ->
                            vm.sendMessage(prompt)
                            onNavigateTab(0)
                        },
                    )
                    SettingsDestination.PLAYGROUND -> com.mobilebot.app.ui.PlaygroundScreen(vm)
                    SettingsDestination.MODELS -> ModelHubScreen(vm)
                    SettingsDestination.SKILLS -> SkillsAndGuidelinesScreen(vm = vm, onNavigateTab = onNavigateTab)
                    SettingsDestination.ROUTINES -> RoutinesAndConnectorsScreen(vm)
                    SettingsDestination.TERMINAL -> ComputerAndCanvasScreen(vm)
                    SettingsDestination.PRIVACY -> LearningAndSecurityScreen(vm)
                }
            }
        }
    }
}

@Composable
private fun SettingsStatPill(label: String, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MbColors.SurfaceElevated)
            .padding(vertical = 6.dp, horizontal = 8.dp),
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = MbColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsSectionGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title.uppercase(),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            color = MbColors.TextMuted,
            modifier = Modifier.padding(start = 6.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MbColors.Surface)
                .border(0.75.dp, MbColors.Border, RoundedCornerShape(18.dp)),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String? = null,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .mbClickable(pressedScale = 0.985f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MbColors.SurfaceElevated),
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MbColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = MbColors.TextPrimary,
            )
            Text(
                subtitle,
                fontSize = 12.sp,
                color = MbColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badgeText != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MbColors.SurfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    badgeText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MbColors.TextSecondary,
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MbColors.TextMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}
