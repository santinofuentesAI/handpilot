package com.mobilebot.agent

import com.mobilebot.runtime.CpuCapabilities
import com.mobilebot.runtime.DeviceProfile
import com.mobilebot.runtime.DeviceTier
import com.mobilebot.runtime.MemorySnapshot
import com.mobilebot.runtime.RuntimeConstraints
import com.mobilebot.runtime.ThermalStatus
import com.mobilebot.security.NetworkSafetyGuard
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OnDeviceBenchmarkLabTest {

    @AfterEach
    fun tearDown() {
        NetworkSafetyGuard.resetRadarForTesting()
    }

    @Test
    fun `Banco de Pruebas Neural passes all 8 deterministic checks and assigns Grade S on flagship profile`() {
        val profile = DeviceProfile(
            memory = MemorySnapshot(totalRamMb = 8192L, availableRamMb = 4200L),
            cpu = CpuCapabilities(
                coreCount = 8,
                hasArmDotProd = true,
                hasArmI8mm = true,
                hasFp16 = true,
                hasVulkan = true,
            ),
            thermal = ThermalStatus.NONE,
            constraints = RuntimeConstraints(
                tier = DeviceTier.TIER_PERFORMANCE,
                maxModelRamMb = 3600L,
                defaultContextTokens = 4096,
                maxImageResolution = 768,
                inferenceThreads = 6,
                allowCoResidentAudioAndLlm = true,
                avatarMaxFps = 60,
                avatarRaySamples = 24,
                allowAvatarHalo = true,
            ),
        )

        val report = OnDeviceBenchmarkLab.runDiagnostic(
            profile = profile,
            lastTokensPerSec = 18.4,
            batteryPercent = 82,
            lastTtftMs = 420.0,
            cachedPrefixTokens = 212,
        )

        assertEquals(10, report.totalCount)
        assertEquals(10, report.passedCount, "Failed checks: ${report.checks.filter { !it.passed }}")
        assertEquals("S", report.grade)
        val text = report.toShareableText()
        assertTrue(text.contains("BANCO DE PRUEBAS NEURAL"))
        assertTrue(text.contains("Calificación: S"))
        assertTrue(text.contains("10/10"))
        assertTrue(text.contains("TTFT: 420ms"))
        assertTrue(text.contains("KV cache: 212 tok"))
    }
}
