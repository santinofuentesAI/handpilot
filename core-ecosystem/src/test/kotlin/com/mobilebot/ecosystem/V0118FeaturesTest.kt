package com.mobilebot.ecosystem

import com.mobilebot.security.NetworkSafetyGuard
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class V0118FeaturesTest {

    @AfterEach
    fun tearDown() {
        NetworkSafetyGuard.resetRadarForTesting()
    }

    @Test
    fun `Estacion Neural LAN serves OpenAI models, completions, SSE stream, and rejects bad Bearer tokens`() {
        val server = LanNeuralStationServer { model, msgs, _, _ ->
            "Eco LAN ($model): ${msgs.last().content}"
        }
        try {
            val started = server.start(port = 0, modelId = "qwen3-0.6b-q4km", bindIpHint = "127.0.0.1").getOrThrow()
            assertTrue(started.running)
            assertTrue(started.port > 0)

            val client = OkHttpClient()
            // 1. Health without auth works
            val healthResp = client.newCall(Request.Builder().url("http://127.0.0.1:${started.port}/health").get().build()).execute()
            assertEquals(200, healthResp.code)
            assertTrue(healthResp.body!!.string().contains("HandPilot"))

            // 2. Unauthorized request fails cleanly with 401
            val unauthResp = client.newCall(Request.Builder().url("http://127.0.0.1:${started.port}/v1/models").get().build()).execute()
            assertEquals(401, unauthResp.code)

            // 3. Authorized /v1/models lists model
            val modelsResp = client.newCall(
                Request.Builder()
                    .url("http://127.0.0.1:${started.port}/v1/models")
                    .header("Authorization", "Bearer ${started.authToken}")
                    .get()
                    .build(),
            ).execute()
            assertEquals(200, modelsResp.code)
            assertTrue(modelsResp.body!!.string().contains("qwen3-0.6b-q4km"))

            // 4. Non-streaming completion via testLoopback
            val loopbackReply = LanNeuralStationServer.testLoopback(
                port = started.port,
                token = started.authToken,
                prompt = "Hola desde VS Code",
                modelId = "qwen3-0.6b-q4km",
            ).getOrThrow()
            assertEquals("Eco LAN (qwen3-0.6b-q4km): Hola desde VS Code", loopbackReply)

            // 5. SSE Streaming chat completion
            val sseReq = Request.Builder()
                .url("http://127.0.0.1:${started.port}/v1/chat/completions")
                .header("Authorization", "Bearer ${started.authToken}")
                .post("""{"model":"qwen3-0.6b-q4km","stream":true,"messages":[{"role":"user","content":"Stream test"}]}""".toRequestBody("application/json".toMediaType()))
                .build()
            val sseResp = client.newCall(sseReq).execute()
            assertEquals(200, sseResp.code)
            val sseBody = sseResp.body!!.string()
            assertTrue(sseBody.contains("chat.completion.chunk"))
            assertTrue(sseBody.contains("Eco LAN (qwen3-0.6b-q4km): Stream test"))
            assertTrue(sseBody.contains("data: [DONE]"))
            assertEquals(2, server.status.value.requestsServed)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `Boveda RAG Multi-Documento deduplicates unchanged files and injects cited context in chat`() = runTest {
        val dir = Files.createTempDirectory("hp_vault_test").toFile()
        try {
            File(dir, "arquitectura.md").writeText(
                "# Arquitectura HandPilot\nCode Witness utiliza 6 compuertas criptográficas G0 a G5 y árbol Merkle RFC 6962."
            )
            val sub = File(dir, "finanzas").apply { mkdirs() }
            File(sub, "reglas.txt").writeText(
                "Regla de tesorería: el límite máximo diario de peaje HTTP 402 en testnet es 15 USDC."
            )

            val mem = MemoryEngine()
            val rag = BookRagEngine(mem)
            val hashes = mutableMapOf<String, String>()

            val firstSync = DocumentVaultIndexer.indexDirectoryRecursive(dir, rag, mem, knownHashes = hashes)
            assertEquals(2, firstSync.indexedFiles)
            assertEquals(0, firstSync.skippedUnchangedFiles)
            assertEquals(2, mem.books.value.size)

            // Second sync skips unchanged files
            val secondSync = DocumentVaultIndexer.indexDirectoryRecursive(dir, rag, mem, knownHashes = hashes)
            assertEquals(0, secondSync.indexedFiles)
            assertEquals(2, secondSync.skippedUnchangedFiles)

            // Auto-RAG query injects relevant grounded chunk + citations
            val injection = DocumentVaultIndexer.buildAutoChatVaultContext(
                memoryEngine = mem,
                query = "Cuantas compuertas criptograficas usa Code Witness y cual es el limite HTTP 402?",
            )
            assertNotNull(injection)
            assertTrue(injection!!.systemBlock.contains("[BÓVEDA_RAG"))
            assertTrue(injection.citations.isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `Soroban Session Keys and Pre-Sign Simulator enforce caps, scopes, destinations, and revocation`() {
        val destAllowed = StellarAddressCodec.generateKeypair().publicKey
        val destUnknown = StellarAddressCodec.generateKeypair().publicKey
        val now = 1_700_000_000_000L

        val key = SorobanSessionKeyEngine.createSessionKey(
            label = "Agente Clima 402",
            agentScope = "HTTP_402",
            maxTotalUsdc = 5.0,
            maxSingleTxUsdc = 2.0,
            ttlHours = 24,
            allowedDestinations = setOf(destAllowed),
            nowMs = now,
        )

        val simOk = SorobanSessionKeyEngine.simulateTransaction(
            destinationPublicKey = destAllowed,
            amountUsdc = 1.5,
            evidenceSummary = "API Pronóstico #12",
            scope = "HTTP_402",
            sessionKey = key,
            nowMs = now,
        )
        assertTrue(simOk.passesSessionPolicy)
        assertEquals("3.50", simOk.remainingBudgetUsdcFormatted)
        assertTrue(simOk.humanReadableEs.contains("Agente Clima 402"))

        // Consuming 1.5 USDC leaves 3.5 USDC
        val afterFirst = SorobanSessionKeyEngine.consumeBudget(
            key = key,
            amountStroops = CodeWitnessPaymentGate.usdcToStroops(1.5),
            destinationPublicKey = destAllowed,
            scope = "HTTP_402",
            nowMs = now,
        ).getOrThrow()
        assertEquals("3.50", afterFirst.remainingUsdcFormatted)

        // Wrong destination must be rejected
        val badDest = SorobanSessionKeyEngine.consumeBudget(
            key = afterFirst,
            amountStroops = CodeWitnessPaymentGate.usdcToStroops(1.0),
            destinationPublicKey = destUnknown,
            scope = "HTTP_402",
            nowMs = now,
        )
        assertTrue(badDest.isFailure)

        // Revoked key must be rejected
        val revoked = afterFirst.copy(revoked = true)
        assertFalse(revoked.isActiveAt(now))
        val afterRevoke = SorobanSessionKeyEngine.consumeBudget(
            key = revoked,
            amountStroops = CodeWitnessPaymentGate.usdcToStroops(0.5),
            destinationPublicKey = destAllowed,
            scope = "HTTP_402",
            nowMs = now,
        )
        assertTrue(afterRevoke.isFailure)
    }

    @Test
    fun `Modo Reunion Offline extracts decisions, calendar-ready action items, and full Markdown minutes`() {
        val segments = listOf(
            MeetingTranscriptSegment("00:12", "Acordamos usar Stellar Testnet con Code Witness G0-G5 para la demo."),
            MeetingTranscriptSegment("01:05", "Hay que enviar la presentación ejecutiva el viernes antes de las 5pm."),
            MeetingTranscriptSegment("02:30", "Pendiente revisar el consumo de RAM en dispositivos de 4 GB mañana."),
        )
        val report = MeetingMinutesEngine.extractStructuredMinutes(
            title = "Sincronización HandPilot",
            segments = segments,
            durationSec = 185L,
        )
        assertEquals(3, report.segmentCount)
        assertTrue(report.decisions.any { "Stellar Testnet" in it })
        assertTrue(report.actionItems.size >= 2)
        assertTrue(report.actionItems.any { it.whenHint.equals("Viernes", ignoreCase = true) })
        assertTrue(report.markdownReport.contains("# Sincronización HandPilot"))
        assertTrue(report.markdownReport.contains("03:05"))
    }

    @Test
    fun `Copiloto de Pantalla detects phishing URLs, Stellar addresses, and generates grounded prompts`() {
        val validDest = StellarAddressCodec.generateKeypair().publicKey
        val screenText = """
            URGENTE: Tu cuenta suspendida. Verifica tu contraseña en http://192.168.1.50/login ahora.
            También puedes pagar 4.25 USDC a $validDest para liberar tu envío.
        """.trimIndent()

        val analysis = ScreenCopilotAnalyzer.analyzeScreenText("com.whatsapp", screenText)
        assertTrue(analysis.isHighPhishingRisk)
        assertTrue(analysis.riskFlags.size >= 2)
        assertEquals(listOf(validDest), analysis.stellarAddresses)
        assertEquals(4.25, analysis.detectedUsdcAmount ?: 0.0, 0.001)

        val auditPrompt = ScreenCopilotAnalyzer.buildPromptForAction(analysis, ScreenCopilotAction.PHISHING_AUDIT)
        assertTrue(auditPrompt.contains("AUDITORÍA DE SEGURIDAD"))
        assertTrue(auditPrompt.contains("ESTAFA PROBABLE"))
    }
}
