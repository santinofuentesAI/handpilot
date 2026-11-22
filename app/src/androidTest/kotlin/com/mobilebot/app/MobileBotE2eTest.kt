package com.mobilebot.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mobilebot.app.data.MobileBotSqliteStores
import com.mobilebot.app.media.AndroidPdfSlideExporter
import com.mobilebot.ecosystem.McpServerConfig
import com.mobilebot.ecosystem.OAuthProvider
import com.mobilebot.ecosystem.RoutineSpec
import com.mobilebot.ecosystem.RoutineTriggerType
import com.mobilebot.ecosystem.SlideDeckExporter
import com.mobilebot.ecosystem.SlidePage
import com.mobilebot.agent.ImageGenerationEvent
import com.mobilebot.agent.ImageGenerationRequest
import com.mobilebot.runtime.CompatibilityStatus
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ResilientModelDownloader
import com.mobilebot.sandbox.ShellTier
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MobileBotE2eTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun targetApp(): MobileBotApplication =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MobileBotApplication

    @Test
    fun e2e_nativeJni_deviceProfiler_and_avatarAssetsLoaded() {
        val app = targetApp()
        val c = app.container

        val profile = c.profiler.snapshotProfile()
        assertTrue("RAM total debe detectarse (>1000 MB)", profile.memory.totalRamMb > 1000)
        assertTrue("Catálogo local de modelos debe tener entradas", ModelCatalog.defaultModels.isNotEmpty())

        // Verify 3 honest bundled utility packs are installed & FLUID, plus real HuggingFace diffusion models exist
        val starters = ModelCatalog.defaultModels.filter { it.isBundledStarter }
        assertEquals(3, starters.size)
        for (st in starters) {
            assertTrue("${st.id} debe estar preinstalado", ResilientModelDownloader.isInstalled(c.modelsDir, st))
            assertEquals(CompatibilityStatus.FLUID, ModelCatalog.evaluateCompatibility(st, profile))
        }
        val realDiffusionModels = ModelCatalog.defaultModels.filter { it.modality == com.mobilebot.runtime.ModelModality.IMAGE_DIFFUSION }
        assertTrue("Debe incluir modelos reales de difusión GGUF ligeros", realDiffusionModels.size >= 4)
        assertTrue(realDiffusionModels.none { it.isBundledStarter || it.id == "starter-sketch-256" })

        // Honest error behavior when a real diffusion GGUF weight file is not downloaded yet
        runBlocking {
            var failedErr: Throwable? = null
            c.imageGenerator.generate(
                ImageGenerationRequest(
                    prompt = "gato cyberpunk espacio",
                    width = 384,
                    height = 384,
                    steps = 4,
                    preferredModelId = ModelCatalog.recommendedDiffusionModel(profile.constraints.tier).id,
                )
            ).collect { ev ->
                if (ev is ImageGenerationEvent.Failed) failedErr = ev.error
            }
            assertNotNull("Debe fallar honestamente cuando el modelo GGUF real no está descargado", failedErr)
        }

        // Verify C++20 JNI library (libmobilebot_engines.so) executes real VAD + WAV write
        val pcm = ShortArray(1600) { idx -> (kotlin.math.sin(idx * 0.15) * 9000.0).toInt().toShort() }
        val vad = c.nativeBridge.analyzeVadFrame(pcm, threshold = 0.02f)
        assertTrue("RMS VAD JNI debe ser positivo para onda sinusoidal", vad.rms > 0.05f)
        assertTrue("Speech flag JNI debe activarse", vad.speechDetected)

        val wavFile = File(app.cacheDir, "e2e_vad_test.wav")
        assertTrue("JNI debe escribir archivo WAV válido", c.nativeBridge.writeWavPcm16(wavFile, pcm, 16000))
        assertTrue("Archivo WAV debe empezar por RIFF", wavFile.readBytes().copyOfRange(0, 4).decodeToString() == "RIFF")
        wavFile.delete()

        // Verify avatar recipes (25 silhouettes + states + 9 expressions)
        assertEquals(25, c.avatarConfig.shapeNames.size)
        assertEquals(53, c.avatarConfig.bundle.states.size)
        assertTrue(c.avatarConfig.expressions.size >= 9)
    }

    @Test
    fun e2e_localPdfAndEpubBookRag_ingestsQueriesFlashcardsQuizAndPersistsSqliteV2() {
        runBlocking {
            val app = targetApp()
            val ctx: Context = app.applicationContext
            val c = app.container
            PDFBoxResourceLoader.init(ctx)

            val pdfFile = File(app.cacheDir, "e2e_gemma_study_${UUID.randomUUID()}.pdf")
            PDDocument().use { doc ->
                listOf(
                    "Chapter 1 Overview: Gemma 3 1B quantized to Q4_K_M uses mmap to run smoothly on 4 GB phones.",
                    "Chapter 2 Diffusion: Stable Diffusion Q4_0 swaps out the text SLM and enables VAE tiling.",
                ).forEach { line ->
                    val page = PDPage()
                    doc.addPage(page)
                    PDPageContentStream(doc, page).use { cs ->
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA, 12f)
                        cs.newLineAtOffset(50f, 700f)
                        cs.showText(line)
                        cs.endText()
                    }
                }
                doc.save(pdfFile)
            }

            val ingested = c.bookRag.ingestBook(
                file = pdfFile,
                scopeId = "global",
                titleOverride = "E2E Study Gemma Manual",
            )
            try {
                assertEquals("PDF", ingested.format)
                assertEquals(2, ingested.totalPages)
                assertTrue("Debe generar al menos 2 chunks", ingested.chunkCount >= 2)

                // Verify fresh SQLite v2 instance reads back book + 384-dim BLOB embeddings
                val freshDb = MobileBotSqliteStores(ctx)
                val persistedBook = freshDb.loadBooks().firstOrNull { it.id == ingested.id }
                assertNotNull("Libro debe persistirse en SQLite rag_books", persistedBook)
                val persistedChunks = freshDb.loadChunks().filter { it.bookId == ingested.id }
                assertTrue("Chunks + embeddings deben persistirse en SQLite rag_chunks", persistedChunks.isNotEmpty())
                assertEquals(384, persistedChunks.first().embedding?.size)

                // Verify RAG question returns grounded answer & page citation [p. 2]
                val answer = c.bookRag.askBooks(
                    question = "How does Stable Diffusion run with VAE tiling?",
                    bookIds = setOf(ingested.id),
                )
                assertTrue("Debe incluir citas de páginas reales", answer.citations.isNotEmpty())
                assertEquals("p. 2", answer.citations.first().pageLabel)
                assertTrue("Respuesta local debe contener VAE tiling", answer.answerText.contains("VAE tiling"))

                // Verify Flashcards & MCQ Quiz generation from local PDF
                val cards = c.bookRag.generateFlashcards(ingested.id, count = 2)
                assertEquals(2, cards.size)
                val quiz = c.bookRag.generateQuiz(ingested.id, count = 2)
                assertEquals(2, quiz.size)
            } finally {
                c.memoryEngine.removeBook(ingested.id)
                pdfFile.delete()
            }

            val afterDeleteDb = MobileBotSqliteStores(ctx)
            assertNull("Libro borrado debe eliminarse de SQLite", afterDeleteDb.loadBooks().firstOrNull { it.id == ingested.id })
        }
    }

    @Test
    fun e2e_keystoreOAuthVault_routineManager_and_mcpSqliteV2RoundTrip() {
        val app = targetApp()
        val c = app.container

        // OAuth 2.0 PKCE S256 + AndroidKeyStore AES-GCM secret round-trip
        val authUrl = c.oauthVault.buildAuthorizeUrl(OAuthProvider.GITHUB, "e2e-client-id")
        assertTrue(authUrl.contains("code_challenge_method=S256"))
        c.oauthVault.saveManualToken(OAuthProvider.GITHUB, "ghp_e2e_secret_12345")
        assertEquals("ghp_e2e_secret_12345", c.oauthVault.getAccessToken(OAuthProvider.GITHUB))
        c.oauthVault.revoke(OAuthProvider.GITHUB)
        assertNull(c.oauthVault.getAccessToken(OAuthProvider.GITHUB))

        // Routines persistence round-trip
        val routineId = "e2e_routine_${UUID.randomUUID()}"
        c.routineManager.addOrUpdate(
            RoutineSpec(
                id = routineId,
                name = "E2E Alerta Banco",
                prompt = "Resume alerta bancaria",
                triggerType = RoutineTriggerType.NOTIFICATION_KEYWORD,
                triggerKeyword = "transferencia",
            )
        )
        val matched = c.routineManager.matchingNotificationRoutines("Nueva transferencia recibida por 500")
        assertTrue(matched.any { it.id == routineId })
        val reloadedRoutines = MobileBotSqliteStores(app.applicationContext).loadRoutines()
        assertTrue(reloadedRoutines.any { it.id == routineId })
        c.routineManager.remove(routineId)

        // MCP servers SQLite v2 round-trip
        val prevServers = c.mcpServersFlow.value
        val testSrv = McpServerConfig(name = "E2E Local MCP", url = "http://127.0.0.1:9999/mcp")
        c.saveMcpServers(prevServers + testSrv)
        assertTrue(MobileBotSqliteStores(app.applicationContext).loadServers().any { it.id == testSrv.id })
        c.saveMcpServers(prevServers)
    }

    @Test
    fun e2e_workspaceSnapshotsDiffRollback_shellRhinoJs_and_pptxPdfExport() {
        runBlocking {
            val c = targetApp().container
            val relPath = "e2e/nota_test_${System.currentTimeMillis()}.txt"

            c.workspace.writeText(relPath, "linea_1\nlinea_2\n")
            c.workspace.writeText(relPath, "linea_1\nlinea_modificada\n")
            val diff = c.workspace.diffAgainstLatestSnapshot(relPath)
            assertTrue("Diff debe mostrar cambio ($diff)", diff.contains("-L2: linea_2") && diff.contains("+L2: linea_modificada"))
            c.workspace.rollbackToSnapshot(relPath)
            assertEquals("linea_1\nlinea_2\n", c.workspace.readText(relPath))

            val jsOut = c.shellEngine.execute("js: 20 + 22", tier = ShellTier.BUILTIN)
            assertEquals(0, jsOut.exitCode)
            assertTrue(jsOut.stdout.contains("42"))

            val pipeOut = c.shellEngine.execute("ls e2e | wc -l", tier = ShellTier.BUILTIN)
            assertEquals(0, pipeOut.exitCode)

            val slides = listOf(SlidePage("E2E Deck", listOf("RAG PDF local", "Exportación dual")))
            val pptxFile = File(c.workspaceDir, "slides/e2e_deck.pptx")
            val pdfFile = File(c.workspaceDir, "slides/e2e_deck.pdf")
            SlideDeckExporter.exportPptx(pptxFile, "E2E Deck", slides)
            AndroidPdfSlideExporter.exportPdf(pdfFile, "E2E Deck", slides)

            assertTrue("PPTX ZIP debe iniciar con PK", pptxFile.readBytes().copyOfRange(0, 2).decodeToString() == "PK")
            assertTrue("PDF nativo Android debe iniciar con %PDF", pdfFile.readBytes().copyOfRange(0, 4).decodeToString() == "%PDF")

            c.workspace.delete(relPath)
            pptxFile.delete()
            pdfFile.delete()
        }
    }

    @Test
    fun e2e_ui_navigatesAllFiveBottomTabsAndSubScreensWithoutCrash() {
        // Set autoAdvance = false BEFORE launching MainActivity so continuous 60fps ProceduralAvatar
        // Choreographer ticks never starve Espresso's mainClock idleness check.
        composeRule.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.mainClock.advanceTimeBy(400)

            // 1. Chat Tab (Grok Bot Landing + Drawer + Crear Bot Guiado)
            composeRule.onAllNodesWithText("GrokLite", substring = true)[0].assertIsDisplayed()
            composeRule.onNodeWithText("Pregunta lo que quieras...").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Crear Bot").performClick()
            composeRule.mainClock.advanceTimeBy(250)
            composeRule.onAllNodesWithText("Crea tu Propio Bot", substring = true)[0].assertIsDisplayed()
            composeRule.onNodeWithText("Cancelar").performClick()
            composeRule.mainClock.advanceTimeBy(200)

            // 2. Libros Tab (Simple + Opciones Avanzadas)
            composeRule.onNodeWithText("Libros").performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onNodeWithText("Estudio Local de Libros y PDFs").assertIsDisplayed()
            composeRule.onNodeWithText("Tarjetas").performClick()
            composeRule.mainClock.advanceTimeBy(200)
            composeRule.onNodeWithText("Crear Tarjetas de Estudio").assertIsDisplayed()
            composeRule.onNodeWithText("Quiz").performClick()
            composeRule.mainClock.advanceTimeBy(200)
            composeRule.onNodeWithText("Generar Quiz").assertIsDisplayed()
            composeRule.onNodeWithText("Opciones Avanzadas de Estudio").performClick()
            composeRule.mainClock.advanceTimeBy(200)
            composeRule.onNodeWithText("Título personalizado antes de subir").assertIsDisplayed()

            // 3. Crear Tab (Real GGUF Diffusion Models + Opciones Avanzadas)
            composeRule.onNodeWithText("Crear").performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onNodeWithText("Generador de Imágenes IA Real (C++20 / API)").assertIsDisplayed()
            composeRule.onAllNodesWithText("BK-SDM-Tiny", substring = true)[0].assertIsDisplayed()
            composeRule.onNodeWithText("Opciones Avanzadas (Modelos GGUF, Seed, img2img)").performScrollTo().performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onAllNodesWithText("Negative prompt")[0].assertExists()

            // 4. Utilidades Tab (Presentaciones -> Archivos -> Avanzado Dev)
            composeRule.onNodeWithText("Utilidades").performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onNodeWithText("Exportar .pptx").assertIsDisplayed()
            composeRule.onNodeWithText("Exportar .pdf").assertIsDisplayed()
            composeRule.onNodeWithText("Archivos").performClick()
            composeRule.mainClock.advanceTimeBy(200)
            composeRule.onNodeWithText("Mis Archivos", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("Avanzado").performClick()
            composeRule.mainClock.advanceTimeBy(200)
            composeRule.onNodeWithText("Terminal Sandbox / JS").assertIsDisplayed()

            // 5. Ajustes Tab -> Mis Bots (Personalizar + Duplicar + Plantillas) -> Modelos -> Avanzado
            composeRule.onNodeWithText("Ajustes").performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onNodeWithText("Mis Agentes IA").assertIsDisplayed()
            composeRule.onNodeWithText("Colores y Avatar").assertIsDisplayed()
            composeRule.onNodeWithText("Duplicar").assertIsDisplayed()

            composeRule.onNodeWithText("Colores y Avatar").performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onNodeWithText("Estudio Personal", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("Personalización RGB por Capa").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Volver").performClick()
            composeRule.mainClock.advanceTimeBy(200)

            composeRule.onNodeWithText("Modelos").performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onNodeWithText("Utilidades Integradas y Listas").assertIsDisplayed()
            composeRule.onAllNodesWithText("Activo ✓")[0].assertIsDisplayed()

            composeRule.onNodeWithText("Avanzado").performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onNodeWithText("Automejora & Seguridad").assertIsDisplayed()
            composeRule.onNodeWithText("Rutinas, MCP & Android").performClick()
            composeRule.mainClock.advanceTimeBy(300)
            composeRule.onNodeWithText("Automatizaciones WorkManager", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("MCP").performClick()
            composeRule.mainClock.advanceTimeBy(200)
            composeRule.onNodeWithText("Añadir MCP").assertIsDisplayed()
        }
    }
}
