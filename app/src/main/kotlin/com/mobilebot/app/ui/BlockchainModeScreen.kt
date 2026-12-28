package com.mobilebot.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.ecosystem.CodeWitnessPaymentGate
import com.mobilebot.ecosystem.ExpenseLedgerParser
import com.mobilebot.ecosystem.Rfc6962MerkleTree
import com.mobilebot.ecosystem.StellarAddressCodec

/**
 * Calm matte-dark wallet palette (Stellar Testnet + Code Witness).
 * Aligned with Noir Craft: neutral graphite surfaces, hairline borders, one restrained accent.
 */
private object ChainColors {
    val Bg = Color(0xFF0A0B0D)
    val Surface = Color(0xFF111317)
    val SurfaceElevated = Color(0xFF171A20)
    val Border = Color(0xFF22262E)
    val BorderStrong = Color(0xFF313744)
    val NeonMint = Color(0xFF34D399) // Restrained emerald semantic accent (verified/active states)
    val AccentWhite = Color(0xFFF3F4F6)
    val Amber = Color(0xFFF59E0B)
    val Crimson = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF3F4F6)
    val TextMuted = Color(0xFF8B929E)
}

private data class ChainNavTab(
    val label: String,
    val icon: ImageVector,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlockchainModeScreen(
    vm: MobileBotViewModel,
    onExit: () -> Unit,
) {
    BackHandler(onBack = onExit)

    val st by vm.stellarWalletState.collectAsState()
    val pendingPrefill by vm.pendingBlockchainPrefill.collectAsState()
    var activeTab by remember { mutableIntStateOf(0) }
    var localToast by remember { mutableStateOf<String?>(null) }

    // Shared payment form state across Wallet / OCR Split / Payments tabs
    var sendDestInput by remember { mutableStateOf("") }
    var sendAmtInput by remember { mutableStateOf("6.00") }
    var sendEvidenceInput by remember { mutableStateOf("Factura #104 · Servicio consultoría") }
    var sendEscrowInput by remember { mutableStateOf("") }
    var sendCoApproved by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(pendingPrefill) {
        val pre = vm.consumeBlockchainPrefill()
        if (pre != null) {
            if (pre.first.isNotBlank()) sendDestInput = pre.first
            sendAmtInput = String.format(java.util.Locale.US, "%.2f", pre.second)
            sendEvidenceInput = pre.third
            activeTab = 2
            localToast = "Cobro precargado desde Copiloto de Pantalla."
        }
    }

    val navTabs = remember {
        listOf(
            ChainNavTab("Wallet", Icons.Rounded.AccountBalanceWallet),
            ChainNavTab("Asistente", Icons.Rounded.SmartToy),
            ChainNavTab("Pagos", Icons.Rounded.Payments),
            ChainNavTab("Auditoría", Icons.Rounded.VerifiedUser),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChainColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Calm wallet header with neutral Exit button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .background(ChainColors.Bg)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (st.publicKey.isNotBlank()) ChainColors.NeonMint else ChainColors.TextMuted),
                )
                Column {
                    Text(
                        "Stellar Wallet",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ChainColors.TextPrimary,
                        letterSpacing = (-0.3).sp,
                    )
                    Text(
                        "Testnet · Code Witness",
                        fontSize = 12.sp,
                        color = ChainColors.TextMuted,
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = ChainColors.SurfaceElevated,
                border = BorderStroke(0.75.dp, ChainColors.BorderStrong),
                modifier = Modifier.mbClickable(pressedScale = 0.95f, onClick = onExit),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ExitToApp,
                        contentDescription = "Salir de Wallet",
                        tint = ChainColors.TextPrimary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        "Salir",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = ChainColors.TextPrimary,
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.75.dp, color = ChainColors.Border)

        // Subtle inline status banner
        (localToast ?: st.statusMessage)?.let { msg ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ChainColors.Surface)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(
                    msg,
                    fontSize = 12.5.sp,
                    color = ChainColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Cerrar aviso",
                    tint = ChainColors.TextMuted,
                    modifier = Modifier
                        .size(16.dp)
                        .mbClickable { localToast = null },
                )
            }
            HorizontalDivider(thickness = 0.75.dp, color = ChainColors.Border)
        }

        // Main Blockchain Workspace Body
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Crossfade(
                targetState = activeTab,
                animationSpec = tween(150),
                label = "blockchain_tab_crossfade",
            ) { idx ->
                when (idx) {
                    0 -> ChainWalletTab(
                        vm = vm,
                        st = st,
                        onNotify = { localToast = it },
                        onGoToPayments = { activeTab = 2 },
                    )
                    1 -> ChainAgentChatTab(
                        vm = vm,
                        st = st,
                        onGoToPayments = { activeTab = 2 },
                    )
                    2 -> ChainPaymentsG0G5Tab(
                        vm = vm,
                        st = st,
                        sendDestInput = sendDestInput,
                        onSendDestChange = { sendDestInput = it },
                        sendAmtInput = sendAmtInput,
                        onSendAmtChange = { sendAmtInput = it },
                        sendEvidenceInput = sendEvidenceInput,
                        onSendEvidenceChange = { sendEvidenceInput = it },
                        sendEscrowInput = sendEscrowInput,
                        onSendEscrowChange = { sendEscrowInput = it },
                        sendCoApproved = sendCoApproved,
                        onSendCoApprovedChange = { sendCoApproved = it },
                        onNotify = { localToast = it },
                    )
                    3 -> ChainAuditorTab(
                        vm = vm,
                        st = st,
                        onNotify = { localToast = it },
                    )
                }
            }
        }

        // Calm Bottom Navigation Bar (no glowing green boxes)
        HorizontalDivider(thickness = 0.75.dp, color = ChainColors.Border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ChainColors.Bg)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navTabs.forEachIndexed { idx, tab ->
                val active = activeTab == idx
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) ChainColors.SurfaceElevated else Color.Transparent)
                        .mbClickable(pressedScale = 0.95f) { activeTab = idx }
                        .padding(vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (active) ChainColors.AccentWhite else ChainColors.TextMuted,
                        modifier = Modifier.size(19.dp),
                    )
                    Text(
                        tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) ChainColors.AccentWhite else ChainColors.TextMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChainCard(
    borderColor: Color = ChainColors.Border,
    containerColor: Color = ChainColors.Surface,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun ChainBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(0.75.dp, color.copy(alpha = 0.30f)),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun ChainPrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    accent: Color = ChainColors.AccentWhite,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (enabled) accent else ChainColors.Border,
        modifier = modifier.mbClickable(enabled = enabled, pressedScale = 0.97f, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = text,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) ChainColors.Bg else ChainColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChainGhostButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    borderColor: Color = ChainColors.BorderStrong,
    textColor: Color = ChainColors.TextPrimary,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = ChainColors.SurfaceElevated,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier.mbClickable(enabled = enabled, pressedScale = 0.97f, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Text(
                text = text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) textColor else ChainColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChainTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ChainColors.Bg)
            .border(1.dp, ChainColors.BorderStrong, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (value.isEmpty()) {
            Text(
                placeholder,
                fontSize = 12.5.sp,
                fontFamily = FontFamily.Monospace,
                color = ChainColors.TextMuted,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(
                color = ChainColors.TextPrimary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
            ),
            cursorBrush = SolidColor(ChainColors.NeonMint),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ============================================================================
// TAB 1: AFFILIATED STELLAR WALLET
// ============================================================================
@Composable
private fun WalletConnectOptionRow(
    title: String,
    subtitle: String,
    badge: String?,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ChainColors.SurfaceElevated)
            .border(0.75.dp, ChainColors.Border, RoundedCornerShape(14.dp))
            .mbClickable(pressedScale = 0.97f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ChainColors.Bg)
                .border(0.5.dp, ChainColors.Border, RoundedCornerShape(10.dp)),
        ) {
            Icon(
                Icons.Rounded.AccountBalanceWallet,
                contentDescription = null,
                tint = ChainColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ChainColors.TextPrimary,
                )
                if (badge != null) {
                    ChainBadge(badge, ChainColors.NeonMint)
                }
            }
            Text(
                subtitle,
                fontSize = 12.sp,
                color = ChainColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChainWalletTab(
    vm: MobileBotViewModel,
    st: StellarWalletUiState,
    onNotify: (String) -> Unit,
    onGoToPayments: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var showImport by remember { mutableStateOf(false) }
    var importPub by remember { mutableStateOf("") }
    var importSec by remember { mutableStateOf("") }
    var receiveAmt by remember { mutableStateOf("5.00") }
    var receiveMemo by remember { mutableStateOf("Cobro Stellar") }
    var receiveUri by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    if (confirmDelete) {
        MbConfirmDialog(
            title = "Desvincular Wallet Stellar",
            message = "¿Eliminar esta cuenta Testnet y su semilla de AndroidKeyStore?",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteStellarTestnetWallet() },
            onDismiss = { confirmDelete = false },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ChainCard(
                containerColor = ChainColors.Surface,
                borderColor = ChainColors.Border,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Cuenta no-custodial",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = ChainColors.TextMuted,
                    )
                    ChainBadge(
                        text = if (st.hasSecretInKeystore) "Keystore protegido" else if (st.publicKey.isNotBlank()) "Solo lectura" else "Sin vincular",
                        color = if (st.hasSecretInKeystore) ChainColors.NeonMint else ChainColors.Amber,
                    )
                }

                if (st.publicKey.isBlank()) {
                    val ctx = LocalContext.current
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Wallet Stellar · Experimental",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.4).sp,
                                color = ChainColors.TextPrimary,
                            )
                            Text(
                                "Esta función está en fase de prueba: sirve para consultar saldo, revisar gastos y probar pagos en Stellar Testnet (dinero ficticio) con confirmación biométrica. Ningún pago se envía sin tu aprobación.",
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = ChainColors.TextMuted,
                            )
                        }

                        // 1-tap external wallet connectors (SEP-7 / deep links)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            WalletConnectOptionRow(
                                title = "LOBSTR Wallet",
                                subtitle = "Inicia sesión o firma pagos con LOBSTR",
                                badge = "Popular",
                                onClick = {
                                    val opened = runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://lobstr.co/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        true
                                    }.getOrDefault(false)
                                    showImport = true
                                    onNotify(if (opened) "Abriendo LOBSTR · Pega tu dirección G... para vincularla" else "Pega tu dirección G... de LOBSTR aquí abajo")
                                },
                            )
                            WalletConnectOptionRow(
                                title = "Cavos",
                                subtitle = "Wallet inteligente con passkey / inicio rápido",
                                badge = "Rápida",
                                onClick = {
                                    val opened = runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://cavos.xyz/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        true
                                    }.getOrDefault(false)
                                    showImport = true
                                    onNotify(if (opened) "Abriendo Cavos · Pega tu dirección G... al volver" else "Pega tu dirección G... de Cavos aquí abajo")
                                },
                            )
                            WalletConnectOptionRow(
                                title = "Otra wallet (SEP-7 / Freighter)",
                                subtitle = "Conecta cualquier dirección pública Stellar G...",
                                badge = null,
                                onClick = { showImport = !showImport },
                            )
                        }

                        ChainPrimaryButton(
                            text = "Crear wallet gratis (Testnet)",
                            onClick = { vm.createStellarTestnetWallet() },
                            enabled = !st.isLoading,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (showImport) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ChainColors.Bg)
                                    .border(0.75.dp, ChainColors.Border, RoundedCornerShape(14.dp))
                                    .padding(12.dp),
                            ) {
                                Text(
                                    "Vincular cuenta existente",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ChainColors.TextPrimary,
                                )
                                ChainTextField(value = importPub, onValueChange = { importPub = it }, placeholder = "Dirección pública G... (56 chars)")
                                ChainTextField(value = importSec, onValueChange = { importSec = it }, placeholder = "Clave secreta S... (opcional, solo si vas a firmar aquí)")
                                ChainPrimaryButton(
                                    text = "Vincular billetera",
                                    onClick = {
                                        vm.importStellarTestnetKeys(importPub, importSec)
                                        showImport = false
                                    },
                                )
                            }
                        }
                    }
                } else {
                    // Calm fintech balance hierarchy with tabular figures
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Saldo disponible · Testnet", fontSize = 12.sp, color = ChainColors.TextMuted)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                "${st.usdcBalance} USDC",
                                style = TextStyle(
                                    fontSize = 30.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.8).sp,
                                    fontFeatureSettings = "tnum",
                                    color = ChainColors.TextPrimary,
                                ),
                            )
                            Text(
                                "${st.xlmBalance} XLM gas",
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum",
                                    color = ChainColors.TextMuted,
                                ),
                            )
                        }
                    }

                    Text(
                        st.publicKey,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = ChainColors.TextMuted,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ChainBadge(
                            text = if (st.existsOnTestnet) "HORIZON ACTIVA" else "SIN FONDEAR",
                            color = if (st.existsOnTestnet) ChainColors.NeonMint else ChainColors.Amber,
                        )
                        ChainBadge(
                            text = if (st.hasUsdcTrustline) "TRUSTLINE USDC ✓" else "SIN TRUSTLINE USDC",
                            color = if (st.hasUsdcTrustline) ChainColors.NeonMint else ChainColors.Amber,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ChainPrimaryButton(
                            text = "+10k XLM Friendbot",
                            onClick = { vm.fundStellarTestnetFaucet() },
                            enabled = !st.isLoading,
                            modifier = Modifier.weight(1f),
                        )
                        ChainGhostButton(
                            text = "Actualizar",
                            onClick = { vm.refreshStellarTestnetBalances() },
                            enabled = !st.isLoading,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ChainGhostButton(
                            text = "Copiar G...",
                            onClick = {
                                clipboard.setText(AnnotatedString(st.publicKey))
                                onNotify("Dirección pública Stellar copiada.")
                            },
                            modifier = Modifier.weight(1f),
                        )
                        ChainGhostButton(
                            text = "Ir a Pagos G0–G5",
                            onClick = onGoToPayments,
                            borderColor = ChainColors.NeonMint.copy(alpha = 0.5f),
                            textColor = ChainColors.NeonMint,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    ChainGhostButton(
                        text = "Desvincular wallet del dispositivo",
                        onClick = { confirmDelete = true },
                        borderColor = ChainColors.Crimson.copy(alpha = 0.45f),
                        textColor = ChainColors.Crimson,
                    )
                }
            }
        }

        if (st.publicKey.isNotBlank()) {
            // Cobrar SEP-0007
            item {
                ChainCard {
                    Text("RECIBIR / COBRAR USDC (SEP-0007)", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = ChainColors.TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChainTextField(value = receiveAmt, onValueChange = { receiveAmt = it }, placeholder = "Monto USDC", modifier = Modifier.weight(1f))
                        ChainTextField(value = receiveMemo, onValueChange = { receiveMemo = it }, placeholder = "Concepto", modifier = Modifier.weight(1f))
                    }
                    ChainPrimaryButton(
                        text = "Generar y Copiar Enlace de Cobro SEP-7",
                        onClick = {
                            val amt = receiveAmt.replace(',', '.').toDoubleOrNull()
                            if (amt == null) {
                                onNotify("Monto USDC inválido.")
                            } else {
                                vm.buildStellarReceiveUri(amt, receiveMemo).fold(
                                    onSuccess = { uri ->
                                        receiveUri = uri
                                        clipboard.setText(AnnotatedString(uri))
                                        onNotify("Enlace de cobro SEP-0007 copiado.")
                                    },
                                    onFailure = { err -> onNotify(err.message ?: "Error generando cobro.") },
                                )
                            }
                        },
                    )
                    receiveUri?.let { u ->
                        Text(u, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = ChainColors.TextMuted)
                    }
                }
            }

            // Recent Horizon Ledger Movements
            item {
                ChainCard {
                    Text("HISTORIAL ON-CHAIN (HORIZON TESTNET)", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = ChainColors.TextPrimary)
                    if (st.recentPayments.isEmpty()) {
                        Text(
                            "Sin movimientos aún. Fondea con Friendbot o pulsa Actualizar.",
                            fontSize = 12.sp,
                            color = ChainColors.TextMuted,
                        )
                    } else {
                        st.recentPayments.forEach { p ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "${p.amount} ${p.assetCode}",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = ChainColors.NeonMint,
                                )
                                Text(
                                    "${p.type} · ${p.createdAt.take(10)}",
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = ChainColors.TextMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// TAB 2: AUTONOMOUS BLOCKCHAIN PAYMENT AGENT (CODE WITNESS TERMINAL)
// ============================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChainAgentChatTab(
    vm: MobileBotViewModel,
    st: StellarWalletUiState,
    onGoToPayments: () -> Unit,
) {
    val messages by vm.messages.collectAsState()
    val busy by vm.isBusy.collectAsState()
    val liveStreaming by vm.liveStreamingText.collectAsState()
    var promptInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, liveStreaming) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Security Banner
        ChainCard(
            containerColor = ChainColors.SurfaceElevated,
            borderColor = ChainColors.Amber.copy(alpha = 0.45f),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = ChainColors.Amber, modifier = Modifier.size(18.dp))
                Text(
                    "AGENTE DE PAGOS · LA IA RAZONA, G0–G5 AUTORIZA",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = ChainColors.Amber,
                )
            }
            Text(
                "El agente puede consultar tu saldo Testnet, auditar SKILL.md (G0) y proponer pagos SEP-0007 verificados por G0–G5. Nunca tiene acceso a tu semilla S...",
                fontSize = 12.sp,
                color = ChainColors.TextMuted,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val quickPrompts = listOf(
                    "Ver saldo" to "Consulta mi saldo actual de XLM y USDC en Stellar Testnet",
                    "Auditar G0" to "Audita la integridad de mi política financiera Code Witness G0",
                    "Explicar G0–G5" to "Explícame brevemente cómo protegen las 6 compuertas G0-G5 de Code Witness un pago USDC en Stellar",
                )
                quickPrompts.forEach { (label, fullPrompt) ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = ChainColors.Bg,
                        border = BorderStroke(1.dp, ChainColors.NeonMint.copy(alpha = 0.45f)),
                        modifier = Modifier.mbClickable(enabled = !busy) { vm.sendMessage(fullPrompt) },
                    ) {
                        Text(
                            label,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ChainColors.NeonMint,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ChainColors.Amber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ChainColors.Amber.copy(alpha = 0.55f)),
                    modifier = Modifier.mbClickable { onGoToPayments() },
                ) {
                    Text(
                        "Formulario G0–G5 →",
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = ChainColors.Amber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }

        // Terminal Conversation Stream
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            items(messages.takeLast(14), key = { it.id }) { msg ->
                val isUser = msg.isUser
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isUser) ChainColors.NeonMint.copy(alpha = 0.12f) else ChainColors.Surface,
                    border = BorderStroke(
                        1.dp,
                        if (isUser) ChainColors.NeonMint.copy(alpha = 0.45f) else ChainColors.Border,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (isUser) "TÚ // COMANDO" else "AGENT // CODE WITNESS",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = if (isUser) ChainColors.NeonMint else ChainColors.Amber,
                        )
                        Text(
                            msg.content,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = ChainColors.TextPrimary,
                        )
                    }
                }
            }
            if (busy) {
                item {
                    ChainCard(borderColor = ChainColors.NeonMint.copy(alpha = 0.4f)) {
                        Text(
                            liveStreaming.ifBlank { "Evaluando propuesta y herramientas Stellar..." },
                            fontSize = 12.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ChainColors.NeonMint,
                        )
                    }
                }
            }
        }

        // Terminal Prompt Input
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ChainColors.Surface)
                    .border(1.dp, ChainColors.BorderStrong, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 11.dp),
            ) {
                if (promptInput.isEmpty()) {
                    Text(
                        "Ej: Envía 3 USDC a G... por factura hosting",
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = ChainColors.TextMuted,
                    )
                }
                BasicTextField(
                    value = promptInput,
                    onValueChange = { promptInput = it },
                    textStyle = TextStyle(color = ChainColors.TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(ChainColors.NeonMint),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (!busy && promptInput.isNotBlank()) {
                            val toSend = promptInput
                            promptInput = ""
                            vm.sendMessage(toSend)
                        }
                    }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Surface(
                shape = CircleShape,
                color = if (!busy && promptInput.isNotBlank()) ChainColors.NeonMint else ChainColors.Border,
                modifier = Modifier
                    .size(44.dp)
                    .mbClickable(enabled = !busy && promptInput.isNotBlank()) {
                        val toSend = promptInput
                        promptInput = ""
                        vm.sendMessage(toSend)
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Enviar comando",
                        tint = ChainColors.Bg,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

// ============================================================================
// TAB 3: CODE WITNESS G0-G5 VERIFIED PAYMENTS + OCR SPLIT
// ============================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChainPaymentsG0G5Tab(
    vm: MobileBotViewModel,
    st: StellarWalletUiState,
    sendDestInput: String,
    onSendDestChange: (String) -> Unit,
    sendAmtInput: String,
    onSendAmtChange: (String) -> Unit,
    sendEvidenceInput: String,
    onSendEvidenceChange: (String) -> Unit,
    sendEscrowInput: String,
    onSendEscrowChange: (String) -> Unit,
    sendCoApproved: Boolean,
    onSendCoApprovedChange: (Boolean) -> Unit,
    onNotify: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val expenses by vm.expenseLedger.collectAsState()
    var splitPeople by remember { mutableStateOf("2") }

    val parsedAmt = sendAmtInput.replace(',', '.').toDoubleOrNull() ?: 0.0
    val stroopsPreview = CodeWitnessPaymentGate.usdcToStroops(parsedAmt)
    val destValid = sendDestInput.isNotBlank() && StellarAddressCodec.isValidPublicKey(sendDestInput)
    val needs2of2 = parsedAmt >= st.highValueThresholdUsdc
    val evidenceHashPreview = remember(sendEvidenceInput) {
        if (sendEvidenceInput.isBlank()) "" else Rfc6962MerkleTree.sha256Hex(sendEvidenceInput.trim())
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Human 4-step payment status + collapsible technical G0–G5 proof
        item {
            var showTechnicalGates by remember { mutableStateOf(false) }
            val lastGates = st.lastWitnessReceipt?.gates.orEmpty().associateBy { it.gateId }
            val stepReady = st.policyIntegrityOk && destValid && parsedAmt > 0.0
            val stepVerified = lastGates.values.isNotEmpty() && lastGates.values.all { it.passed }
            val stepSigned = st.lastWitnessReceipt != null

            ChainCard(containerColor = ChainColors.Surface, borderColor = ChainColors.Border) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Estado del pago",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ChainColors.TextPrimary,
                    )
                    Text(
                        if (showTechnicalGates) "Ocultar prueba" else "Ver prueba técnica",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = ChainColors.TextMuted,
                        modifier = Modifier.mbClickable { showTechnicalGates = !showTechnicalGates },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "Preparado" to stepReady,
                        "Verificado" to stepVerified,
                        "Firmado" to stepSigned,
                        "Confirmado" to (stepSigned && stepVerified),
                    ).forEach { (stepLabel, done) ->
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (done) ChainColors.NeonMint else ChainColors.BorderStrong),
                            )
                            Text(
                                stepLabel,
                                fontSize = 10.5.sp,
                                fontWeight = if (done) FontWeight.Medium else FontWeight.Normal,
                                color = if (done) ChainColors.TextPrimary else ChainColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (showTechnicalGates) {
                    HorizontalDivider(thickness = 0.75.dp, color = ChainColors.Border)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "G0" to "SKILL",
                            "G1" to "STROOPS",
                            "G2" to "STRKEY",
                            "G3" to "EVIDENCIA",
                            "G4" to "LOCK",
                            "G5" to "MERKLE",
                        ).forEach { (id, label) ->
                            val g = lastGates[id]
                            val color = when {
                                g == null -> if (id == "G0" && st.policyIntegrityOk) ChainColors.NeonMint else ChainColors.TextMuted
                                g.passed -> ChainColors.NeonMint
                                else -> ChainColors.Crimson
                            }
                            val symbol = when {
                                g == null -> if (id == "G0" && st.policyIntegrityOk) "✓" else "·"
                                g.passed -> "✓"
                                else -> "✗"
                            }
                            ChainBadge(text = "$id $label $symbol", color = color)
                        }
                    }
                }
            }
        }

        // Verified Payment Form (clear simulation summary before sending)
        item {
            ChainCard(borderColor = ChainColors.Border) {
                Text("Enviar USDC", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ChainColors.TextPrimary)
                Text(
                    "Red Testnet · comisión estimada ~0.00001 XLM",
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontFeatureSettings = "tnum",
                        color = ChainColors.TextMuted,
                    ),
                )

                ChainTextField(value = sendDestInput, onValueChange = onSendDestChange, placeholder = "Destino Stellar G... (56 chars)")
                if (sendDestInput.isNotBlank()) {
                    Text(
                        if (destValid) "✓ Dirección válida (CRC-16)" else "✗ Dirección G... inválida",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (destValid) ChainColors.NeonMint else ChainColors.Crimson,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChainTextField(value = sendAmtInput, onValueChange = onSendAmtChange, placeholder = "USDC (ej. 6.00)", modifier = Modifier.weight(1f))
                    ChainTextField(value = sendEscrowInput, onValueChange = onSendEscrowChange, placeholder = "Escrow C... (opc.)", modifier = Modifier.weight(1f))
                }
                Text(
                    "Aritmética exacta: $stroopsPreview stroops (límite máx: ${"%.2f".format(st.maxUsdcPerTx)} USDC)",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = ChainColors.TextMuted,
                )

                ChainTextField(value = sendEvidenceInput, onValueChange = onSendEvidenceChange, placeholder = "Factura / recibo OCR (obligatorio G3)")
                if (evidenceHashPreview.isNotBlank()) {
                    Text(
                        "SHA-256 evidencia (G3): ${evidenceHashPreview.take(24)}…",
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = ChainColors.TextMuted,
                    )
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (needs2of2 && !sendCoApproved) ChainColors.Amber.copy(alpha = 0.12f) else ChainColors.Bg)
                        .border(1.dp, if (needs2of2) ChainColors.Amber.copy(alpha = 0.5f) else ChainColors.Border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Co-aprobación humana 2/2 (G1)",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = if (needs2of2) ChainColors.Amber else ChainColors.TextPrimary,
                        )
                        Text(
                            "Obligatoria desde ${"%.2f".format(st.highValueThresholdUsdc)} USDC",
                            fontSize = 11.sp,
                            color = ChainColors.TextMuted,
                        )
                    }
                    Switch(
                        checked = sendCoApproved,
                        onCheckedChange = onSendCoApprovedChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ChainColors.Bg,
                            checkedTrackColor = ChainColors.NeonMint,
                        ),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ChainGhostButton(
                        text = "Simular Pre-Firma",
                        onClick = {
                            vm.simulatePaymentDraft(
                                destination = sendDestInput,
                                amountUsdc = parsedAmt.coerceAtLeast(0.0),
                                evidenceText = sendEvidenceInput,
                                humanCoApproved = sendCoApproved,
                                scope = "VERIFIED_PAYMENT",
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ChainPrimaryButton(
                        text = "Evaluar G0–G5",
                        onClick = {
                            if (parsedAmt <= 0.0) {
                                onNotify("Ingresa un monto USDC mayor a 0.")
                            } else {
                                vm.prepareCodeWitnessPayment(
                                    destination = sendDestInput,
                                    amountUsdc = parsedAmt,
                                    evidenceText = sendEvidenceInput,
                                    humanCoApproved = sendCoApproved,
                                    escrowContractId = sendEscrowInput,
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Live Soroban Pre-Sign Human-Readable Simulation Result
                val simSummary by vm.lastTxSimulation.collectAsState()
                simSummary?.let { sim ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ChainColors.Bg,
                        border = BorderStroke(
                            1.dp,
                            if (sim.securityWarnings.isEmpty() && sim.passesSessionPolicy) ChainColors.NeonMint.copy(alpha = 0.45f) else ChainColors.Amber.copy(alpha = 0.55f),
                        ),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "SIMULACIÓN PRE-FIRMA",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = ChainColors.NeonMint,
                            )
                            Text(sim.humanReadableEs, fontSize = 11.5.sp, color = ChainColors.TextPrimary)
                            sim.securityWarnings.forEach { w ->
                                Text("⚠ $w", fontSize = 11.sp, color = ChainColors.Amber)
                            }
                        }
                    }
                }

                // Receipt Breakdown
                st.lastWitnessReceipt?.let { rec ->
                    HorizontalDivider(thickness = 1.dp, color = ChainColors.Border)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            if (rec.approved) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (rec.approved) ChainColors.NeonMint else ChainColors.Crimson,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            if (rec.approved) "AUTORIZADO G0–G5 ✓ (${rec.amountUsdcFormatted} USDC)" else "BLOQUEADO EN ${rec.blockedByGate} ✗",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = if (rec.approved) ChainColors.NeonMint else ChainColors.Crimson,
                        )
                    }
                    rec.gates.forEach { g ->
                        Text(
                            "• ${g.gateId} ${if (g.passed) "✓" else "✗"} ${g.detail}",
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = if (g.passed) ChainColors.TextMuted else ChainColors.Crimson,
                        )
                    }
                    if (rec.merkleRootHex.isNotBlank()) {
                        Text(
                            "MERKLE ROOT (MEMO_HASH):\n${rec.merkleRootHex}",
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ChainColors.NeonMint,
                        )
                    }
                    rec.sep7VerifiedUri?.let { uri ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            ChainGhostButton(
                                text = "Copiar SEP-7",
                                onClick = {
                                    clipboard.setText(AnnotatedString(uri))
                                    onNotify("SEP-0007 con MEMO_HASH copiado.")
                                },
                                modifier = Modifier.weight(1f),
                            )
                            ChainPrimaryButton(
                                text = "Abrir Wallet",
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
                                    }.onFailure {
                                        onNotify("Instala Freighter/Lobstr/xBull o copia el SEP-7.")
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        // HandPilot v0.1.18: Llaves de Sesión Programables (Soroban Smart-Wallet Scoped Budgets)
        item {
            val sessionKeys by vm.sessionKeys.collectAsState()
            val activeSessionId by vm.activeSessionKeyId.collectAsState()
            var skLabel by remember { mutableStateOf("Sesión Agente 24h") }
            var skTotal by remember { mutableStateOf("5.00") }
            var skMaxTx by remember { mutableStateOf("2.00") }
            var skScope by remember { mutableStateOf("HTTP_402") }

            ChainCard(
                containerColor = ChainColors.SurfaceElevated,
                borderColor = ChainColors.NeonMint.copy(alpha = 0.45f),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "LLAVES DE SESIÓN PROGRAMABLES",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = ChainColors.NeonMint,
                    )
                    ChainBadge(text = "${sessionKeys.count { it.isActiveAt() }} activas", color = ChainColors.NeonMint)
                }
                Text(
                    "Otorga presupuestos temporales al agente (ej. máx 5 USDC/24h solo para HTTP 402) con revocación en 1 toque.",
                    fontSize = 12.sp,
                    color = ChainColors.TextMuted,
                )
                ChainTextField(value = skLabel, onValueChange = { skLabel = it }, placeholder = "Nombre de sesión")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChainTextField(value = skTotal, onValueChange = { skTotal = it }, placeholder = "Tope Total USDC", modifier = Modifier.weight(1f))
                    ChainTextField(value = skMaxTx, onValueChange = { skMaxTx = it }, placeholder = "Máx/Tx USDC", modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("HTTP_402" to "Solo 402", "VERIFIED_PAYMENT" to "Solo Pagos", "ALL" to "Todos").forEach { (sc, lbl) ->
                        val sel = skScope == sc
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (sel) ChainColors.NeonMint.copy(alpha = 0.2f) else ChainColors.Bg,
                            border = BorderStroke(1.dp, if (sel) ChainColors.NeonMint else ChainColors.Border),
                            modifier = Modifier.mbClickable { skScope = sc },
                        ) {
                            Text(
                                lbl,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (sel) ChainColors.NeonMint else ChainColors.TextMuted,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                ChainPrimaryButton(
                    text = "Crear Llave de Sesión (24h)",
                    onClick = {
                        val tot = skTotal.replace(',', '.').toDoubleOrNull() ?: 5.0
                        val single = skMaxTx.replace(',', '.').toDoubleOrNull() ?: 2.0
                        vm.createSessionKey(
                            label = skLabel,
                            agentScope = skScope,
                            maxTotalUsdc = tot,
                            maxSingleTxUsdc = single,
                            ttlHours = 24,
                        )
                    },
                )
                sessionKeys.take(4).forEach { key ->
                    val activeNow = key.isActiveAt()
                    val selected = key.id == activeSessionId
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ChainColors.Bg,
                        border = BorderStroke(
                            1.dp,
                            if (selected) ChainColors.NeonMint else if (activeNow) ChainColors.BorderStrong else ChainColors.Crimson.copy(alpha = 0.4f),
                        ),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${key.label} [${key.agentScope}]",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (activeNow) ChainColors.TextPrimary else ChainColors.Crimson,
                                )
                                Text(
                                    if (key.revoked) "REVOCADA" else "Saldo: ${key.remainingUsdcFormatted} / ${key.maxTotalUsdcFormatted} USDC",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = ChainColors.TextMuted,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (activeNow) {
                                    ChainGhostButton(
                                        text = if (selected) "Activa ✓" else "Usar",
                                        onClick = { vm.selectSessionKey(if (selected) null else key.id) },
                                    )
                                    ChainGhostButton(
                                        text = "Revocar",
                                        onClick = { vm.revokeSessionKey(key.id) },
                                        borderColor = ChainColors.Crimson.copy(alpha = 0.6f),
                                        textColor = ChainColors.Crimson,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // HandPilot v0.1.17: Peaje Autónomo 402 (HTTP 402 Payment-Required -> Code Witness G0–G5)
        item {
            var toll402Input by remember { mutableStateOf("") }
            ChainCard(
                containerColor = ChainColors.SurfaceElevated,
                borderColor = ChainColors.NeonMint.copy(alpha = 0.45f),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "PEAJE AUTÓNOMO 402 (HTTP 402 → G0–G5)",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = ChainColors.NeonMint,
                    )
                    ChainBadge(text = "MERKLE + G0–G5", color = ChainColors.NeonMint)
                }
                Text(
                    "Pega un reto HTTP 402 (JSON o header X-Payment-Required). HandPilot sella el recurso + factura en G3 y lo somete a las 6 compuertas Code Witness.",
                    fontSize = 12.sp,
                    color = ChainColors.TextMuted,
                )
                ChainTextField(
                    value = toll402Input,
                    onValueChange = { toll402Input = it },
                    placeholder = """{"resource":"https://api...","destination":"G...","amount_usdc":0.50,"invoice_id":"inv_1"}""",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ChainGhostButton(
                        text = "Simular Reto 402",
                        onClick = {
                            val sampleDest = st.publicKey.ifBlank {
                                com.mobilebot.ecosystem.StellarAddressCodec.generateKeypair().publicKey
                            }
                            toll402Input = com.mobilebot.ecosystem.AutonomousToll402Engine.buildSampleChallengeJson(sampleDest)
                            onNotify("Reto HTTP 402 de prueba cargado.")
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ChainPrimaryButton(
                        text = "Evaluar 402 (G0–G5)",
                        onClick = {
                            if (toll402Input.isBlank()) {
                                onNotify("Pega o simula un reto HTTP 402 primero.")
                            } else {
                                vm.evaluateToll402Challenge(toll402Input, humanCoApproved = sendCoApproved)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // OCR Receipt Expense Split -> Direct to Code Witness Payment
        item {
            ChainCard {
                val totalSpent = expenses.sumOf { it.amount }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("SPLIT DE GASTOS OCR → USDC", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = ChainColors.TextPrimary)
                    ChainBadge(text = "${expenses.size} recibos", color = ChainColors.Amber)
                }
                Text(
                    "Acumulado OCR: ${"%.2f".format(totalSpent)} USD/USDC",
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = ChainColors.NeonMint,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChainTextField(value = splitPeople, onValueChange = { splitPeople = it }, placeholder = "Personas (2)", modifier = Modifier.weight(1f))
                    ChainGhostButton(
                        text = "Cargar Split",
                        onClick = {
                            val n = splitPeople.toIntOrNull()?.coerceAtLeast(1) ?: 2
                            val stroops = ExpenseLedgerParser.splitAmountStroopsPerPerson(if (totalSpent > 0.0) totalSpent else 10.0, n)
                            val formatted = CodeWitnessPaymentGate.formatStroopsAsUsdc(stroops)
                            onSendAmtChange(formatted)
                            onSendEvidenceChange("Split OCR entre $n personas (${expenses.size} recibos)")
                            onNotify("Cargado $formatted USDC por persona en formulario G0–G5.")
                        },
                        borderColor = ChainColors.Amber.copy(alpha = 0.55f),
                        textColor = ChainColors.Amber,
                        modifier = Modifier.weight(1f),
                    )
                }
                ChainGhostButton(
                    text = "Exportar Libro Contable OCR a PDF (Descargas)",
                    onClick = { vm.exportExpenseLedgerToPdf { onNotify(it) } },
                )
            }
        }
    }
}

// ============================================================================
// TAB 4: ENFORCED SKILL.MD (G0) + HORIZON AUDITOR + TRUSTLESS WORK ESCROW
// ============================================================================
@Composable
private fun ChainAuditorTab(
    vm: MobileBotViewModel,
    st: StellarWalletUiState,
    onNotify: (String) -> Unit,
) {
    var maxLimitInput by remember(st.maxUsdcPerTx) { mutableStateOf(st.maxUsdcPerTx.toInt().toString()) }
    var thresholdInput by remember(st.highValueThresholdUsdc) { mutableStateOf(st.highValueThresholdUsdc.toInt().toString()) }
    var txHashInput by remember { mutableStateOf("") }
    var escrowContractInput by remember { mutableStateOf("") }
    var escrowApiKeyInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // G0 Signed Financial Policy
        item {
            ChainCard(
                containerColor = ChainColors.SurfaceElevated,
                borderColor = if (st.policyIntegrityOk) ChainColors.NeonMint.copy(alpha = 0.45f) else ChainColors.Crimson,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("COMPUERTA G0 · SKILL.MD SELLADO", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = ChainColors.TextPrimary)
                    ChainBadge(
                        text = if (st.policyIntegrityOk) "ÍNTEGRA ✓" else "ALTERADA ✗",
                        color = if (st.policyIntegrityOk) ChainColors.NeonMint else ChainColors.Crimson,
                    )
                }
                Text(
                    "SHA-256: ${st.policySha256}",
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = ChainColors.TextMuted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChainTextField(value = maxLimitInput, onValueChange = { maxLimitInput = it }, placeholder = "Máx USDC", modifier = Modifier.weight(1f))
                    ChainTextField(value = thresholdInput, onValueChange = { thresholdInput = it }, placeholder = "Umbral 2/2", modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ChainPrimaryButton(
                        text = "Sellar SKILL.md",
                        onClick = {
                            val maxV = maxLimitInput.replace(',', '.').toDoubleOrNull() ?: st.maxUsdcPerTx
                            val thV = thresholdInput.replace(',', '.').toDoubleOrNull() ?: st.highValueThresholdUsdc
                            vm.signAndSealCodeWitnessPolicy(maxV, thV)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    ChainGhostButton(
                        text = "Probar Ataque G0",
                        onClick = { vm.simulateCodeWitnessTamperingTest() },
                        borderColor = ChainColors.Crimson.copy(alpha = 0.6f),
                        textColor = ChainColors.Crimson,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Independent Horizon MEMO_HASH Auditor
        item {
            ChainCard {
                Text("AUDITOR INDEPENDIENTE HORIZON TESTNET", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = ChainColors.NeonMint)
                Text(
                    "Verifica directamente en Stellar Horizon Testnet si el MEMO_HASH de una transacción coincide con la raíz Merkle RFC 6962.",
                    fontSize = 12.sp,
                    color = ChainColors.TextMuted,
                )
                ChainTextField(value = txHashInput, onValueChange = { txHashInput = it }, placeholder = "txHash Stellar Testnet (64 hex)")
                ChainPrimaryButton(
                    text = "Auditar MEMO_HASH en Horizon",
                    onClick = {
                        vm.verifyTransactionOnHorizon(
                            txHash = txHashInput,
                            expectedMerkleRootHex = st.lastWitnessReceipt?.merkleRootHex.orEmpty(),
                        )
                    },
                    enabled = !st.isLoading,
                )
                st.horizonAuditResult?.let { res ->
                    Text(res, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = ChainColors.NeonMint)
                }
            }
        }

        // Trustless Work Core API v2 Escrow Inspector
        item {
            ChainCard {
                Text("TRUSTLESS WORK CORE API v2 (SOROBAN)", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = ChainColors.Amber)
                ChainTextField(value = escrowContractInput, onValueChange = { escrowContractInput = it }, placeholder = "Contract ID Soroban (C...)")
                ChainTextField(value = escrowApiKeyInput, onValueChange = { escrowApiKeyInput = it }, placeholder = "x-api-key (opcional)")
                ChainGhostButton(
                    text = "Consultar Escrow Multi-Release",
                    onClick = { vm.inspectTrustlessWorkEscrow(escrowContractInput, escrowApiKeyInput) },
                    enabled = !st.isLoading,
                    borderColor = ChainColors.Amber.copy(alpha = 0.55f),
                    textColor = ChainColors.Amber,
                )
                st.escrowInspectResult?.let { res ->
                    Text(res, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = ChainColors.TextPrimary)
                }
            }
        }

        // Immutable Witness Receipt Log
        item {
            ChainCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("REGISTRO DE RECIBOS CODE WITNESS", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = ChainColors.TextPrimary)
                    ChainBadge(text = "${st.witnessAuditHistory.size} regs", color = ChainColors.TextMuted)
                }
                if (st.witnessAuditHistory.isEmpty()) {
                    Text("Aún no se han evaluado pagos G0–G5.", fontSize = 12.sp, color = ChainColors.TextMuted)
                } else {
                    st.witnessAuditHistory.take(8).forEach { rec ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ChainColors.Bg)
                                .border(0.75.dp, ChainColors.Border, RoundedCornerShape(8.dp))
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "${rec.amountUsdcFormatted} USDC → ${rec.destination.take(6)}…${rec.destination.takeLast(4)}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = ChainColors.TextPrimary,
                                )
                                Text(
                                    if (rec.approved) "G0–G5 ✓" else "BLOCK ${rec.blockedByGate}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (rec.approved) ChainColors.NeonMint else ChainColors.Crimson,
                                )
                            }
                            if (rec.merkleRootHex.isNotBlank()) {
                                Text(
                                    "merkle: ${rec.merkleRootHex.take(28)}…",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = ChainColors.TextMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
