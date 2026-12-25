package com.mobilebot.runtime

import kotlinx.serialization.Serializable

/**
 * Hardware classification tiers for low-end to flagship mobile devices.
 */
@Serializable
enum class DeviceTier {
    /** <= 4.5 GB physical RAM. Strict single heavy model in memory. */
    TIER_ULTRA_LITE,

    /** 4.5 - 7.0 GB physical RAM. Balanced SLMs & 512px diffusion via slot swap. */
    TIER_BALANCED,

    /** > 7.0 GB physical RAM. Larger models and optional lightweight co-residency. */
    TIER_PERFORMANCE,
}

@Serializable
enum class ThermalStatus {
    NONE,
    LIGHT,
    MODERATE,
    SEVERE,
    CRITICAL,
}

@Serializable
data class CpuCapabilities(
    val coreCount: Int,
    val hasArmDotProd: Boolean,
    val hasArmI8mm: Boolean,
    val hasFp16: Boolean,
    val hasVulkan: Boolean,
)

@Serializable
data class MemorySnapshot(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val lowMemoryThresholdMb: Long = 350L,
)

@Serializable
enum class PerformanceProfile(
    val label: String,
    val summary: String,
    val maxContextTokens: Int,
    val maxOutputTokens: Int,
    val factualTemperature: Float,
    val creativeTemperature: Float,
) {
    SAVING(
        label = "Ahorro",
        summary = "Más rápido y menos RAM para gama baja.",
        maxContextTokens = 1536,
        maxOutputTokens = 320,
        factualTemperature = 0.08f,
        creativeTemperature = 0.32f,
    ),
    BALANCED(
        label = "Equilibrado",
        summary = "Buena velocidad con memoria y fidelidad estables.",
        maxContextTokens = 2048,
        maxOutputTokens = 512,
        factualTemperature = 0.12f,
        creativeTemperature = 0.38f,
    ),
    QUALITY(
        label = "Calidad",
        summary = "Más contexto y respuestas largas en equipos potentes.",
        maxContextTokens = 3072,
        maxOutputTokens = 768,
        factualTemperature = 0.15f,
        creativeTemperature = 0.45f,
    ),
}

@Serializable
data class RuntimeConstraints(
    val tier: DeviceTier,
    val maxModelRamMb: Long,
    val defaultContextTokens: Int,
    val maxImageResolution: Int,
    val inferenceThreads: Int,
    val allowCoResidentAudioAndLlm: Boolean,
    val avatarMaxFps: Int,
    val avatarRaySamples: Int,
    val allowAvatarHalo: Boolean,
) {
    fun applyProfile(profile: PerformanceProfile): RuntimeConstraints {
        val ctx = profile.maxContextTokens.coerceAtMost(
            when (tier) {
                DeviceTier.TIER_ULTRA_LITE -> 2048
                DeviceTier.TIER_BALANCED -> 3072
                DeviceTier.TIER_PERFORMANCE -> 4096
            },
        )
        val threads = when (profile) {
            PerformanceProfile.SAVING -> inferenceThreads.coerceAtMost(3).coerceAtLeast(2)
            PerformanceProfile.BALANCED -> inferenceThreads
            PerformanceProfile.QUALITY -> inferenceThreads.coerceAtLeast(2).coerceAtMost(4)
        }
        return copy(defaultContextTokens = ctx, inferenceThreads = threads)
    }
}

@Serializable
data class DeviceProfile(
    val memory: MemorySnapshot,
    val cpu: CpuCapabilities,
    val thermal: ThermalStatus,
    val constraints: RuntimeConstraints,
)

/**
 * Platform probe abstraction so hardware telemetry can be read from Android /proc or mocked in tests.
 */
interface HardwareProbe {
    fun readMemorySnapshot(): MemorySnapshot
    fun readCpuCapabilities(): CpuCapabilities
    fun readThermalStatus(): ThermalStatus
    fun readBatteryPercent(): Int
    fun isCharging(): Boolean
}

/**
 * Classifies a phone's physical RAM, CPU instruction flags, and thermal headroom
 * into safe runtime budgets to avoid Android LMKD OOM kills.
 */
class DeviceProfiler(private val probe: HardwareProbe) {

    fun snapshotProfile(): DeviceProfile {
        val memory = probe.readMemorySnapshot()
        val cpu = probe.readCpuCapabilities()
        val thermal = probe.readThermalStatus()
        val tier = classifyTier(memory.totalRamMb)
        val constraints = computeConstraints(tier, memory, cpu, thermal)
        return DeviceProfile(
            memory = memory,
            cpu = cpu,
            thermal = thermal,
            constraints = constraints,
        )
    }

    companion object {
        fun classifyTier(totalRamMb: Long): DeviceTier = when {
            totalRamMb <= 4608L -> DeviceTier.TIER_ULTRA_LITE
            totalRamMb <= 7168L -> DeviceTier.TIER_BALANCED
            else -> DeviceTier.TIER_PERFORMANCE
        }

        fun computeConstraints(
            tier: DeviceTier,
            memory: MemorySnapshot,
            cpu: CpuCapabilities,
            thermal: ThermalStatus,
        ): RuntimeConstraints {
            val safeThreadCap = (cpu.coreCount / 2).coerceIn(2, 4)
            val thermalReducedThreads = when (thermal) {
                ThermalStatus.NONE, ThermalStatus.LIGHT -> safeThreadCap
                ThermalStatus.MODERATE -> (safeThreadCap - 1).coerceAtLeast(2)
                ThermalStatus.SEVERE, ThermalStatus.CRITICAL -> 2
            }

            // Leave OS + Compose UI headroom (~1.6 GB on 4GB phones, scaled up on larger phones).
            val osHeadroomMb = when (tier) {
                DeviceTier.TIER_ULTRA_LITE -> 1500L
                DeviceTier.TIER_BALANCED -> 2000L
                DeviceTier.TIER_PERFORMANCE -> 2600L
            }
            val availableBudgetMb = (memory.totalRamMb - osHeadroomMb)
                .coerceAtLeast(900L)
                .coerceAtMost((memory.availableRamMb - memory.lowMemoryThresholdMb).coerceAtLeast(900L))

            val avatarFps = when {
                thermal >= ThermalStatus.MODERATE -> 20
                else -> 30
            }

            return when (tier) {
                DeviceTier.TIER_ULTRA_LITE -> RuntimeConstraints(
                    tier = tier,
                    maxModelRamMb = availableBudgetMb.coerceAtMost(1850L),
                    defaultContextTokens = 2048,
                    maxImageResolution = 384,
                    inferenceThreads = thermalReducedThreads,
                    allowCoResidentAudioAndLlm = false,
                    avatarMaxFps = avatarFps,
                    avatarRaySamples = 96,
                    allowAvatarHalo = false,
                )
                DeviceTier.TIER_BALANCED -> RuntimeConstraints(
                    tier = tier,
                    maxModelRamMb = availableBudgetMb.coerceAtMost(3200L),
                    defaultContextTokens = 2048,
                    maxImageResolution = 512,
                    inferenceThreads = thermalReducedThreads,
                    allowCoResidentAudioAndLlm = false,
                    avatarMaxFps = avatarFps,
                    avatarRaySamples = 112,
                    allowAvatarHalo = true,
                )
                DeviceTier.TIER_PERFORMANCE -> RuntimeConstraints(
                    tier = tier,
                    maxModelRamMb = availableBudgetMb.coerceAtMost(5200L),
                    // 3072 keeps KV-cache footprint low and prompt prefill snappy on 8 GB mid/low-end SoCs.
                    defaultContextTokens = 3072,
                    maxImageResolution = 512,
                    // Cap at 4 threads on mobile big.LITTLE SoCs so ggml stays on performance cores
                    // instead of thrashing small efficiency cores (2x-3x faster on budget 8 GB phones).
                    inferenceThreads = (cpu.coreCount / 2).coerceIn(2, 4).let {
                        if (thermal >= ThermalStatus.SEVERE) 2 else it
                    },
                    allowCoResidentAudioAndLlm = false,
                    avatarMaxFps = avatarFps,
                    avatarRaySamples = 128,
                    allowAvatarHalo = true,
                )
            }
        }

        /**
         * Parses Linux `/proc/meminfo` contents into a [MemorySnapshot].
         */
        fun parseProcMemInfo(procMemInfoText: String): MemorySnapshot {
            var memTotalKb = 0L
            var memAvailableKb = 0L
            var memFreeKb = 0L

            for (line in procMemInfoText.lineSequence()) {
                when {
                    line.startsWith("MemTotal:") -> memTotalKb = extractKb(line)
                    line.startsWith("MemAvailable:") -> memAvailableKb = extractKb(line)
                    line.startsWith("MemFree:") -> memFreeKb = extractKb(line)
                }
            }
            val effectiveAvailableKb = if (memAvailableKb > 0L) memAvailableKb else memFreeKb
            return MemorySnapshot(
                totalRamMb = memTotalKb / 1024L,
                availableRamMb = effectiveAvailableKb / 1024L,
            )
        }

        /**
         * Parses Linux `/proc/cpuinfo` contents into [CpuCapabilities].
         */
        fun parseProcCpuInfo(procCpuInfoText: String, hasVulkan: Boolean): CpuCapabilities {
            var maxProcessorIdx = -1
            var featuresLine = ""
            for (line in procCpuInfoText.lineSequence()) {
                if (line.startsWith("processor")) {
                    val idx = line.substringAfter(':').trim().toIntOrNull()
                    if (idx != null && idx > maxProcessorIdx) maxProcessorIdx = idx
                } else if (line.startsWith("Features") && featuresLine.isEmpty()) {
                    featuresLine = line.substringAfter(':').lowercase()
                }
            }
            val tokens = featuresLine.split(' ').filter { it.isNotBlank() }.toSet()
            return CpuCapabilities(
                coreCount = (maxProcessorIdx + 1).coerceAtLeast(1),
                hasArmDotProd = "asimddp" in tokens,
                hasArmI8mm = "i8mm" in tokens,
                hasFp16 = "fphp" in tokens || "asimdhp" in tokens,
                hasVulkan = hasVulkan,
            )
        }

        private fun extractKb(line: String): Long {
            val digits = line.substringAfter(':').trim().substringBefore(' ')
            return digits.toLongOrNull() ?: 0L
        }
    }
}
