package com.mobilebot.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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
import com.mobilebot.app.ui.RoutinesAndConnectorsScreen
import com.mobilebot.avatar.BotAvatarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: MobileBotViewModel = viewModel()
            val bots by vm.bots.collectAsState()
            val themes by vm.themes.collectAsState()
            val selectedId by vm.selectedBotId.collectAsState()
            val activeBot = bots.firstOrNull { it.id == selectedId } ?: bots.firstOrNull()
            val activeTheme = activeBot?.let { themes[it.id] } ?: BotAvatarTheme()
            val accent = Color(activeTheme.accentArgb)

            val studioScheme = darkColorScheme(
                primary = accent,
                onPrimary = Color.White,
                primaryContainer = accent.copy(alpha = 0.22f),
                onPrimaryContainer = Color(0xFFF3F6FC),
                secondary = Color(0xFF00D2A0),
                background = Color(0xFF090B10),
                onBackground = Color(0xFFF3F6FC),
                surface = Color(0xFF0E131C),
                onSurface = Color(0xFFE6ECF7),
                surfaceVariant = Color(0xFF151C29),
                onSurfaceVariant = Color(0xFFA2B1C8),
                outline = Color(0xFF242E42),
            )
            MaterialTheme(colorScheme = studioScheme) {
                MobileBotRootScreen(vm = vm, activeAccent = accent)
            }
        }
    }
}

@Composable
fun MobileBotRootScreen(vm: MobileBotViewModel = viewModel(), activeAccent: Color = Color(0xFF4F7CFF)) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val items = listOf(
        "Chat" to Icons.AutoMirrored.Filled.Chat,
        "Libros" to Icons.AutoMirrored.Filled.MenuBook,
        "Crear" to Icons.Default.AutoAwesome,
        "Utilidades" to Icons.Default.Build,
        "Ajustes" to Icons.Default.Tune,
    )

    Scaffold(
        containerColor = Color(0xFF090B10),
        bottomBar = {
            Column {
                HorizontalDivider(thickness = 1.dp, color = Color(0xFF1B2333))
                NavigationBar(containerColor = Color(0xFF0B0F17), tonalElevation = 0.dp) {
                    items.forEachIndexed { idx, (label, icon) ->
                        NavigationBarItem(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = activeAccent,
                                selectedTextColor = activeAccent,
                                indicatorColor = activeAccent.copy(alpha = 0.16f),
                                unselectedIconColor = Color(0xFF7D8DA6),
                                unselectedTextColor = Color(0xFF7D8DA6),
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF090B10)).padding(padding)) {
            when (selectedTab) {
                0 -> ChatScreen(vm = vm, onNavigateTab = { selectedTab = it })
                1 -> BookStudyScreen(vm)
                2 -> ImagineAndVoiceScreen(vm)
                3 -> ComputerAndCanvasScreen(vm)
                4 -> SystemHubScreen(vm)
            }
        }
    }
}

@Composable
private fun SystemHubScreen(vm: MobileBotViewModel) {
    var section by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        MbSegmentedToggle(
            options = listOf("Mis Bots", "Modelos", "Avanzado"),
            selectedIndex = section,
            onSelect = { section = it },
            accentColor = MbColors.Info,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                0 -> BotsAndModelsScreen(vm)
                1 -> ModelHubScreen(vm)
                2 -> AdvancedSettingsHub(vm)
            }
        }
    }
}

@Composable
private fun AdvancedSettingsHub(vm: MobileBotViewModel) {
    var advSection by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        MbSegmentedToggle(
            options = listOf("Automejora & Privacidad", "Rutinas, MCP & Android"),
            selectedIndex = advSection,
            onSelect = { advSection = it },
            accentColor = MbColors.Success,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (advSection) {
                0 -> LearningAndSecurityScreen(vm)
                1 -> RoutinesAndConnectorsScreen(vm)
            }
        }
    }
}
