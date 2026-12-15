package com.mobilebot.ecosystem

import kotlinx.serialization.Serializable

/**
 * HandPilot **Llaves de Sesión Programables** + **Simulador de Transacciones** (Soroban / Code Witness UX).
 *
 * Allows issuing scoped, time-bounded, spend-capped temporary session keys for autonomous agents
 * (e.g., "max 5 USDC for 24h only for HTTP 402 tolls") with 1-tap revocation and pre-sign plain-Spanish
 * transaction simulation before Gate G0–G5 & biometrics execute.
 */
@Serializable
data class SessionKeyPolicy(
    val id: String,
    val label: String,
    val agentScope: String, // "ALL" | "HTTP_402" | "VERIFIED_PAYMENT"
    val maxTotalStroops: Long,
    val spentStroops: Long = 0L,
    val maxSingleTxStroops: Long,
    val allowedDestinations: Set<String> = emptySet(),
    val expiresAtMs: Long,
    val revoked: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
) {
    val remainingStroops: Long get() = (maxTotalStroops - spentStroops).coerceAtLeast(0L)
    val remainingUsdcFormatted: String get() = CodeWitnessPaymentGate.formatStroopsAsUsdc(remainingStroops)
    val maxTotalUsdcFormatted: String get() = CodeWitnessPaymentGate.formatStroopsAsUsdc(maxTotalStroops)

    fun isActiveAt(nowMs: Long = System.currentTimeMillis()): Boolean =
        !revoked && nowMs < expiresAtMs && remainingStroops > 0L
}

@Serializable
data class TxSimulationSummary(
    val humanReadableEs: String,
    val operationType: String,
    val amountUsdcFormatted: String,
    val destinationShort: String,
    val sessionKeyLabel: String?,
    val remainingBudgetUsdcFormatted: String?,
    val passesSessionPolicy: Boolean,
    val securityWarnings: List<String>,
    val estimatedFeeStroops: Long = 100L,
)

object SorobanSessionKeyEngine {

    fun createSessionKey(
        label: String,
        agentScope: String = "HTTP_402",
        maxTotalUsdc: Double,
        maxSingleTxUsdc: Double,
        ttlHours: Int = 24,
        allowedDestinations: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis(),
    ): SessionKeyPolicy {
        val totalStroops = CodeWitnessPaymentGate.usdcToStroops(maxTotalUsdc).coerceAtLeast(1L)
        val singleStroops = CodeWitnessPaymentGate.usdcToStroops(maxSingleTxUsdc).coerceIn(1L, totalStroops)
        val safeTtl = ttlHours.coerceIn(1, 720)
        return SessionKeyPolicy(
            id = "sk_${Rfc6962MerkleTree.sha256Hex("$label|$nowMs|$totalStroops").take(10)}",
            label = label.trim().ifBlank { "Sesión Agente" },
            agentScope = agentScope,
            maxTotalStroops = totalStroops,
            spentStroops = 0L,
            maxSingleTxStroops = singleStroops,
            allowedDestinations = allowedDestinations.map { it.trim() }.filter { it.isNotBlank() }.toSet(),
            expiresAtMs = nowMs + safeTtl * 3_600_000L,
            revoked = false,
            createdAtMs = nowMs,
        )
    }

    fun simulateTransaction(
        destinationPublicKey: String,
        amountUsdc: Double,
        evidenceSummary: String,
        scope: String = "VERIFIED_PAYMENT",
        highValueThresholdUsdc: Double = 10.0,
        humanCoApproved: Boolean = false,
        sessionKey: SessionKeyPolicy? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): TxSimulationSummary {
        val stroops = CodeWitnessPaymentGate.usdcToStroops(amountUsdc)
        val amtFormatted = CodeWitnessPaymentGate.formatStroopsAsUsdc(stroops)
        val cleanDest = destinationPublicKey.trim()
        val destShort = if (cleanDest.length >= 12) "${cleanDest.take(6)}…${cleanDest.takeLast(4)}" else cleanDest.ifBlank { "(sin destino)" }

        val warnings = mutableListOf<String>()
        if (!StellarAddressCodec.isValidPublicKey(cleanDest)) {
            warnings += "Destino inválido: no cumple formato StrKey Stellar G... (CRC-16)."
        }
        if (evidenceSummary.trim().length < 3) {
            warnings += "Falta evidencia/factura adjunta (requerida por compuerta G3)."
        }
        if (amountUsdc >= highValueThresholdUsdc && !humanCoApproved) {
            warnings += "Monto alto (>= ${"%.2f".format(highValueThresholdUsdc)} USDC): requiere co-aprobación humana 2/2 (G1)."
        }

        var passesSession = true
        var remainingAfter: String? = null
        if (sessionKey != null) {
            val check = checkSessionPolicy(sessionKey, stroops, cleanDest, scope, nowMs)
            if (check.isFailure) {
                passesSession = false
                warnings += check.exceptionOrNull()?.message ?: "Bloqueado por Llave de Sesión."
            } else {
                val rem = (sessionKey.remainingStroops - stroops).coerceAtLeast(0L)
                remainingAfter = CodeWitnessPaymentGate.formatStroopsAsUsdc(rem)
                if (rem < sessionKey.maxTotalStroops / 10L) {
                    warnings += "Aviso: tras esta operación quedará menos del 10% del presupuesto de la sesión."
                }
            }
        }

        val opLabel = when (scope) {
            "HTTP_402" -> "Peaje HTTP 402 (Stellar Testnet USDC + MEMO_HASH)"
            else -> "Transferencia USDC Verificada (SEP-0007 + Code Witness)"
        }
        val summary = buildString {
            append("Simulación: enviarás $amtFormatted USDC a $destShort bajo '$opLabel'. ")
            if (sessionKey != null) {
                append(if (passesSession) "Cubierto por llave de sesión '${sessionKey.label}' (saldo restante proyectado: $remainingAfter USDC). " else "La llave de sesión '${sessionKey.label}' rechaza esta operación. ")
            }
            append("Fee estimado en Stellar: 0.00001 XLM (100 stroops).")
        }

        return TxSimulationSummary(
            humanReadableEs = summary,
            operationType = opLabel,
            amountUsdcFormatted = amtFormatted,
            destinationShort = destShort,
            sessionKeyLabel = sessionKey?.label,
            remainingBudgetUsdcFormatted = remainingAfter,
            passesSessionPolicy = passesSession,
            securityWarnings = warnings,
        )
    }

    fun checkSessionPolicy(
        key: SessionKeyPolicy,
        amountStroops: Long,
        destinationPublicKey: String,
        scope: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<Unit> = runCatching {
        require(!key.revoked) { "Llave de sesión '${key.label}' revocada por el usuario." }
        require(nowMs < key.expiresAtMs) { "Llave de sesión '${key.label}' expirada." }
        require(key.agentScope == "ALL" || key.agentScope == scope) {
            "Llave de sesión '${key.label}' limitada al alcance '${key.agentScope}' (recibido '$scope')."
        }
        require(amountStroops in 1L..key.maxSingleTxStroops) {
            "Monto supera tope por transacción de la sesión (${CodeWitnessPaymentGate.formatStroopsAsUsdc(key.maxSingleTxStroops)} USDC)."
        }
        require(key.spentStroops + amountStroops <= key.maxTotalStroops) {
            "Presupuesto de sesión agotado (restante: ${key.remainingUsdcFormatted} USDC)."
        }
        if (key.allowedDestinations.isNotEmpty()) {
            require(destinationPublicKey.trim() in key.allowedDestinations) {
                "Destino no incluido en la lista blanca de esta llave de sesión."
            }
        }
    }

    fun consumeBudget(
        key: SessionKeyPolicy,
        amountStroops: Long,
        destinationPublicKey: String,
        scope: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<SessionKeyPolicy> = checkSessionPolicy(key, amountStroops, destinationPublicKey, scope, nowMs).map {
        key.copy(spentStroops = key.spentStroops + amountStroops)
    }
}
