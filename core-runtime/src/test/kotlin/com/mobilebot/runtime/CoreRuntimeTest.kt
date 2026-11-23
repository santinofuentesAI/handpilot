package com.mobilebot.runtime

import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.io.path.createTempDirectory

private class FakeHardwareProbe(
    var memory: MemorySnapshot,
    var cpu: CpuCapabilities = CpuCapabilities(8, hasArmDotProd = true, hasArmI8mm = false, hasFp16 = true, hasVulkan = true),
    var thermal: ThermalStatus = ThermalStatus.NONE,
    var battery: Int = 80,
    var charging: Boolean = false,
) : HardwareProbe {
    override fun readMemorySnapshot() = memory
    override fun readCpuCapabilities() = cpu
    override fun readThermalStatus() = thermal
    override fun readBatteryPercent() = battery
    override fun isCharging() = charging
}

private class RecordingModelLoader : NativeModelLoader {
    val events = mutableListOf<String>()
    val liveHandles = mutableSetOf<String>()
    var maxConcurrentHeavyCount = 0

    override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle {
        events += "load:${spec.id}"
        liveHandles += spec.id
        if (liveHandles.size > maxConcurrentHeavyCount) {
            maxConcurrentHeavyCount = liveHandles.size
        }
        return object : NativeModelHandle {
            override val modelId: String = spec.id
            override val slotType: HeavySlotType = spec.slotType
            override val estimatedRamMb: Long = spec.estimatedPeakRamMb

            override suspend fun saveSnapshotIfSupported(): Boolean {
                val saves = spec.slotType == HeavySlotType.TEXT_LLM
                if (saves) events += "snapshot:${spec.id}"
                return saves
            }

            override suspend fun unload() {
                events += "unload:${spec.id}"
                liveHandles.remove(spec.id)
            }
        }
    }
}

class CoreRuntimeTest {

    @Test
    fun `parses linux proc meminfo and cpuinfo accurately for 4GB low-end phone`() {
        val meminfo = """
            MemTotal:        3962880 kB
            MemFree:          245760 kB
            MemAvailable:    1945600 kB
        """.trimIndent()
        val cpuinfo = """
            processor	: 0
            Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32 asimddp
            processor	: 7
            Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32 asimddp
        """.trimIndent()

        val mem = DeviceProfiler.parseProcMemInfo(meminfo)
        val cpu = DeviceProfiler.parseProcCpuInfo(cpuinfo, hasVulkan = false)
        assertEquals(3870L, mem.totalRamMb)
        assertEquals(1900L, mem.availableRamMb)
        assertEquals(8, cpu.coreCount)
        assertTrue(cpu.hasArmDotProd)
        assertFalse(cpu.hasVulkan)

        val profile = DeviceProfiler(FakeHardwareProbe(mem, cpu)).snapshotProfile()
        assertEquals(DeviceTier.TIER_ULTRA_LITE, profile.constraints.tier)
        assertEquals(2048, profile.constraints.defaultContextTokens)
        assertEquals(384, profile.constraints.maxImageResolution)
        assertFalse(profile.constraints.allowCoResidentAudioAndLlm)
        assertEquals(96, profile.constraints.avatarRaySamples)
    }

    @Test
    fun `blocks oversized models on 4GB phone to prevent LMKD OOM kill`() {
        val probe = FakeHardwareProbe(MemorySnapshot(totalRamMb = 4096L, availableRamMb = 2100L))
        val profile = DeviceProfiler(probe).snapshotProfile()

        val qwen06 = ModelCatalog.defaultModels.first { it.id == "qwen3-0.6b-q4km" }
        val gemmaE2b = ModelCatalog.defaultModels.first { it.id == "gemma-3n-e2b-q4km" }
        val bkTiny = ModelCatalog.defaultModels.first { it.id == "bk-sdm-tiny-q40" }
        val sd15 = ModelCatalog.defaultModels.first { it.id == "sd15-q40" }

        assertEquals(CompatibilityStatus.FLUID, ModelCatalog.evaluateCompatibility(qwen06, profile))
        assertEquals(CompatibilityStatus.SWAP_REQUIRED, ModelCatalog.evaluateCompatibility(bkTiny, profile))
        assertEquals(CompatibilityStatus.BLOCKED_OOM_RISK, ModelCatalog.evaluateCompatibility(gemmaE2b, profile))
        assertEquals(CompatibilityStatus.SWAP_REQUIRED, ModelCatalog.evaluateCompatibility(sd15, profile))
        assertTrue(ModelCatalog.defaultModels.none { it.id == "starter-sketch-256" })
    }

    @Test
    fun `enforces single-heavy-slot swap and saves LLM snapshot before image diffusion`() = runTest {
        val probe = FakeHardwareProbe(MemorySnapshot(totalRamMb = 4096L, availableRamMb = 2100L))
        val loader = RecordingModelLoader()
        val orchestrator = ModelSlotOrchestrator(DeviceProfiler(probe), loader)

        val llm = ModelCatalog.defaultModels.first { it.id == "qwen3-0.6b-q4km" }
        val diffusion = ModelCatalog.defaultModels.first { it.id == "sd15-q40" }

        val chatResult = orchestrator.withSlot(HeavySlotType.TEXT_LLM, llm) { handle ->
            "ok:${handle.modelId}"
        }
        assertEquals("ok:qwen3-0.6b-q4km", chatResult.getOrThrow())

        val imgResult = orchestrator.withSlot(HeavySlotType.IMAGE_DIFFUSION, diffusion) { handle ->
            "img:${handle.modelId}"
        }
        assertEquals("img:sd15-q40", imgResult.getOrThrow())
        assertEquals(1, loader.maxConcurrentHeavyCount)
        assertEquals(
            listOf(
                "load:qwen3-0.6b-q4km",
                "snapshot:qwen3-0.6b-q4km",
                "unload:qwen3-0.6b-q4km",
                "load:sd15-q40",
                "unload:sd15-q40",
            ),
            loader.events,
        )
        assertEquals(HeavySlotType.NONE, orchestrator.activeSlot.value.slotType)
    }

    @Test
    fun `pauses background routines on severe thermal pressure and releases on critical trim`() = runTest {
        val probe = FakeHardwareProbe(
            memory = MemorySnapshot(totalRamMb = 6144L, availableRamMb = 3400L),
            thermal = ThermalStatus.SEVERE,
        )
        val loader = RecordingModelLoader()
        val orchestrator = ModelSlotOrchestrator(DeviceProfiler(probe), loader)
        val llm = ModelCatalog.defaultModels.first { it.id == "qwen3-1.7b-q4km" }

        val bgResult = orchestrator.withSlot(HeavySlotType.TEXT_LLM, llm, isBackgroundRoutine = true) { "bg" }
        assertTrue(bgResult.isFailure)
        assertTrue(bgResult.exceptionOrNull() is ThermalGuardException)

        probe.thermal = ThermalStatus.NONE
        assertTrue(orchestrator.withSlot(HeavySlotType.TEXT_LLM, llm) { "ok" }.isSuccess)
        assertEquals(HeavySlotType.TEXT_LLM, orchestrator.activeSlot.value.slotType)

        orchestrator.emergencyTrim(TrimMemoryLevel.RUNNING_CRITICAL)
        assertEquals(HeavySlotType.NONE, orchestrator.activeSlot.value.slotType)
        assertTrue("unload:qwen3-1.7b-q4km" in loader.events)
    }

    @Test
    fun `extracts tar bz2 ONNX bundles safely and rejects zip slip traversal`() {
        val dir = createTempDirectory("runtime_dl_test").toFile()
        try {
            val archive = File(dir, "moonshine.tar.bz2")
            BZip2CompressorOutputStream(archive.outputStream().buffered()).use { bz ->
                TarArchiveOutputStream(bz).use { tos ->
                    val payload = "onnx-model-bytes".toByteArray()
                    val entry = TarArchiveEntry("moonshine/encoder.onnx").apply { size = payload.size.toLong() }
                    tos.putArchiveEntry(entry)
                    tos.write(payload)
                    tos.closeArchiveEntry()
                }
            }
            val dest = File(dir, "moonshine-tiny-int8").apply { mkdirs() }
            val count = ResilientModelDownloader.extractArchiveSafely(archive, "tar.bz2", dest)
            assertEquals(1, count)
            assertTrue(File(dest, "moonshine/encoder.onnx").isFile)
            File(dest, ".ready").writeText("ok")
            val spec = ModelCatalog.defaultModels.first { it.id == "moonshine-tiny-int8" }
            assertNotNull(ResilientModelDownloader.resolveInstalledPath(dir, spec))

            val evilZip = File(dir, "evil.zip")
            ZipArchiveOutputStream(evilZip).use { zos ->
                zos.putArchiveEntry(ZipArchiveEntry("../../escape.txt"))
                zos.write("bad".toByteArray())
                zos.closeArchiveEntry()
            }
            assertThrows(IllegalArgumentException::class.java) {
                ResilientModelDownloader.extractArchiveSafely(evilZip, "zip", File(dir, "out").apply { mkdirs() })
            }

            // Zip-Bomb protection: archive expanding beyond maxTotalUncompressedBytes must be rejected
            val bombZip = File(dir, "bomb.zip")
            ZipArchiveOutputStream(bombZip).use { zos ->
                zos.putArchiveEntry(ZipArchiveEntry("huge.bin"))
                zos.write(ByteArray(4096) { 'A'.code.toByte() })
                zos.closeArchiveEntry()
            }
            assertThrows(IllegalArgumentException::class.java) {
                ResilientModelDownloader.extractArchiveSafely(
                    bombZip,
                    "zip",
                    File(dir, "bomb_out").apply { mkdirs() },
                    maxTotalUncompressedBytes = 1024L,
                )
            }

            // HTTP downgrade & cloud metadata SSRF download URLs must be rejected
            assertThrows(IllegalArgumentException::class.java) {
                ResilientModelDownloader.validateDownloadUrl("http://evil.example.com/model.gguf")
            }
            assertThrows(IllegalArgumentException::class.java) {
                ResilientModelDownloader.validateDownloadUrl("http://169.254.169.254/latest/meta-data")
            }
            ResilientModelDownloader.validateDownloadUrl("https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF/resolve/main/SmolVLM-256M-Instruct-Q8_0.gguf")
        } finally {
            dir.deleteRecursively()
        }
    }
}
