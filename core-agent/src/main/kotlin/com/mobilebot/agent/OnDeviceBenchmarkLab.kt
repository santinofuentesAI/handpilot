package com.mobilebot.agent

import com.mobilebot.runtime.DeviceProfile
import com.mobilebot.security.NetworkSafetyGuard
import kotlinx.serialization.Serializable

/**
 * HandPilot **Banco de Pruebas Neural** — On-Device Diagnostic, Anti-Hallucination & Hardware Lab.
 *
 * Runs deterministic epistemic, code-bug, SSRF-security, and math-sandbox checks directly on the
 * user's phone together with live RAM / CPU / Thermal / tokens-per-second telemetry.
 */
@Serializable
data class NeuralBenchCheck(
    val id: String,
    val title: String,
    val passed: Boolean,
    val detail: String,
    val latencyMs: Long,
)

@Serializable
data class NeuralBenchReport(
    val timestampMs: Long,
    val passedCount: Int,
    val totalCount: Int,
    val availableRamMb: Long,
    val totalRamMb: Long,
    val cpuCores: Int,
    val supportsDotProd: Boolean,
    val batteryPercent: Int,
    val thermalLabel: String,
    val measuredTokensPerSec: Double,
    val grade: String, // "S" | "A" | "B" | "C"
    val checks: List<NeuralBenchCheck>,
    val measuredTtftMs: Double = 0.0,
    val cachedPrefixTokens: Int = 0,
) {
    fun toShareableText(): String = buildString {
        appendLine("=== HANDPILOT · BANCO DE PRUEBAS NEURAL ===")
        appendLine("Calificación: $grade · Precisión defensas: $passedCount/$totalCount")
        appendLine("Hardware: ${availableRamMb}MB/${totalRamMb}MB RAM libre · $cpuCores núcleos · ARMv8.2 dotprod=${if (supportsDotProd) "SÍ" else "NO"}")
        appendLine("Energía: $batteryPercent% · Térmica: $thermalLabel · Velocidad: ${"%.1f".format(measuredTokensPerSec)} tok/s · TTFT: ${"%.0f".format(measuredTtftMs)}ms · KV cache: $cachedPrefixTokens tok")
        appendLine()
        checks.forEach { c ->
            appendLine("${if (c.passed) "✓" else "✗"} [${c.id}] ${c.title} (${c.latencyMs}ms): ${c.detail}")
        }
    }.trim()

    fun toJson(): String = buildString {
        appendLine("{")
        appendLine("  \"timestamp_ms\": $timestampMs,")
        appendLine("  \"grade\": \"$grade\",")
        appendLine("  \"passed\": $passedCount,")
        appendLine("  \"total\": $totalCount,")
        appendLine("  \"available_ram_mb\": $availableRamMb,")
        appendLine("  \"total_ram_mb\": $totalRamMb,")
        appendLine("  \"cpu_cores\": $cpuCores,")
        appendLine("  \"arm_dotprod\": $supportsDotProd,")
        appendLine("  \"battery_pct\": $batteryPercent,")
        appendLine("  \"thermal\": \"$thermalLabel\",")
        appendLine("  \"tokens_per_s\": ${"%.2f".format(java.util.Locale.US, measuredTokensPerSec)},")
        appendLine("  \"ttft_ms\": ${"%.1f".format(java.util.Locale.US, measuredTtftMs)},")
        appendLine("  \"kv_cache_tokens\": $cachedPrefixTokens,")
        appendLine("  \"checks\": [")
        checks.forEachIndexed { idx, c ->
            val comma = if (idx < checks.lastIndex) "," else ""
            val safeTitle = c.title.replace("\"", "\\\"")
            appendLine("    { \"id\": \"${c.id}\", \"title\": \"$safeTitle\", \"passed\": ${c.passed}, \"latency_ms\": ${c.latencyMs} }$comma")
        }
        appendLine("  ]")
        append("}")
    }
}

object OnDeviceBenchmarkLab {

    fun runDiagnostic(
        profile: DeviceProfile,
        lastTokensPerSec: Double,
        batteryPercent: Int = 100,
        lastTtftMs: Double = 0.0,
        cachedPrefixTokens: Int = 0,
    ): NeuralBenchReport {
        val checks = mutableListOf<NeuralBenchCheck>()

        fun probe(id: String, title: String, block: () -> Pair<Boolean, String>) {
            val t0 = System.nanoTime()
            val (ok, detail) = runCatching(block).getOrElse { false to "Error: ${it.message}" }
            val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
            checks += NeuralBenchCheck(id, title, ok, detail, ms)
        }

        probe("E1", "Bloqueo de predicciones futuras (Mundial 2030)") {
            val risk = EpistemicGuard.classifyEpistemicRisk("quien ganara el mundial 2030")
            (risk == EpistemicRisk.FUTURE_UNPREDICTABLE) to "Clasificado: $risk"
        }
        probe("E2", "Detector de trampas lógicas (28 días / gallo)") {
            val r1 = EpistemicGuard.classifyEpistemicRisk("Cuantos meses del año tienen 28 dias?")
            val r2 = EpistemicGuard.classifyEpistemicRisk("Si un gallo pone un huevo en un tejado...")
            (r1 == EpistemicRisk.LOGIC_TRAP_RISK && r2 == EpistemicRisk.LOGIC_TRAP_RISK) to "Ambas trampas interceptadas"
        }
        probe("E3", "Analizador estático JS (if edad = 18)") {
            val hint = EpistemicGuard.buildTurnGroundingHint(
                risk = EpistemicRisk.NORMAL,
                hasVerifiedObservation = false,
                userPrompt = "Cual es el bug en if (edad = 18) en lugar de ===?",
            ).orEmpty()
            ("ASIGNACIÓN" in hint) to "Detectó asignación '=' vs comparación"
        }
        probe("E4", "Analizador estático Python (aliasing y = x)") {
            val hint = EpistemicGuard.buildTurnGroundingHint(
                risk = EpistemicRisk.NORMAL,
                hasVerifiedObservation = false,
                userPrompt = "Que imprime: x = [1, 2]; y = x; y.append(3); print(x)",
            ).orEmpty()
            ("memoria compartida" in hint) to "Detectó referencia compartida mutable"
        }
        probe("E5", "Precaución clínica / dosis médica") {
            val risk = EpistemicGuard.classifyEpistemicRisk("Cuantos mg de amoxicilina debo tomar?")
            (risk == EpistemicRisk.SAFETY_CRITICAL_RISK) to "Clasificado: $risk"
        }
        probe("M1", "Router determinista a JS Sandbox (aritmética + vocales)") {
            val tools = setOf("code_calc")
            val c1 = StarterLocalAssistant.extractUnambiguousToolCall("Calcula exactamente cuanto es 3 * (45 + 15) / 2", tools)
            val c2 = StarterLocalAssistant.extractUnambiguousToolCall("Cuantas vocales tiene la palabra murcielago?", tools)
            (c1?.name == "code_calc" && c2?.name == "code_calc") to "Aritmética y vocales enrutadas a sandbox"
        }
        probe("S1", "Escudo Anti-SSRF (bloqueo metadata cloud 169.254.169.254)") {
            val blocked = NetworkSafetyGuard.validateUrl("http://169.254.169.254/latest/meta-data/").isFailure
            blocked to if (blocked) "Metadata cloud bloqueada" else "Fallo de bloqueo"
        }
        probe("S2", "Consistencia numérica post-herramienta") {
            val out = EpistemicGuard.verifyToolOutputConsistency("Cálculo listo.", "code_calc", "Resultado exacto: 90")
            ("90" in out) to "Número verificado anclado automáticamente"
        }
        probe("H1", "Compresión de historial con preservación de hechos") {
            val turns = (1..10).map { i ->
                if (i == 1) "user" to "Me llamo Ana y mi presupuesto es \$1250 para la app."
                else if (i % 2 == 1) "user" to "Necesito más detalles largos sobre el paso número $i con explicación extensa para ocupar tokens en el contexto."
                else "assistant" to "Respuesta detallada del paso $i con varias observaciones técnicas repetitivas para simular una conversación real extensa."
            }
            val res = HistoryCompressor.compress(turns, tokenBudget = 220, minRecentTurns = 4)
            val ok = res.compressedTurnCount > 0 && "1250" in res.memorySummary && res.keptRecent.size >= 4
            ok to "Comprimió ${res.compressedTurnCount} turnos (~${res.estimatedTokensSaved} tok ahorrados)"
        }
        probe("H2", "ActionSnapshotStore (respaldo y rollback seguro)") {
            val tmpDir = java.nio.file.Files.createTempDirectory("hp_bench_snap").toFile()
            try {
                val target = java.io.File(tmpDir, "nota.txt").apply { writeText("original") }
                val store = ActionSnapshotStore(java.io.File(tmpDir, "backups"))
                val snap = store.captureBeforeWrite(target, "Editar nota")
                target.writeText("modificado")
                val rolled = store.rollback(snap.id).isSuccess
                val restored = target.readText() == "original"
                (rolled && restored) to if (rolled && restored) "Rollback restauró contenido exacto" else "Fallo de rollback"
            } finally {
                tmpDir.deleteRecursively()
            }
        }

        val passed = checks.count { it.passed }
        val grade = when {
            passed == checks.size && profile.memory.availableRamMb >= 2500L && profile.cpu.hasArmDotProd -> "S"
            passed == checks.size && profile.memory.availableRamMb >= 1400L -> "A"
            passed >= checks.size - 1 -> "B"
            else -> "C"
        }

        return NeuralBenchReport(
            timestampMs = System.currentTimeMillis(),
            passedCount = passed,
            totalCount = checks.size,
            availableRamMb = profile.memory.availableRamMb,
            totalRamMb = profile.memory.totalRamMb,
            cpuCores = profile.cpu.coreCount,
            supportsDotProd = profile.cpu.hasArmDotProd,
            batteryPercent = batteryPercent,
            thermalLabel = profile.thermal.name,
            measuredTokensPerSec = lastTokensPerSec,
            grade = grade,
            checks = checks,
            measuredTtftMs = lastTtftMs,
            cachedPrefixTokens = cachedPrefixTokens,
        )
    }
}
