package com.mobilebot.runtime

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class TrimMemoryLevel {
    RUNNING_LOW,
    RUNNING_CRITICAL,
    UI_HIDDEN,
    BACKGROUND,
}

interface NativeModelHandle {
    val modelId: String
    val slotType: HeavySlotType
    val estimatedRamMb: Long
    suspend fun saveSnapshotIfSupported(): Boolean
    suspend fun unload()
}

interface NativeModelLoader {
    suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle
}

sealed interface SlotEvent {
    data class Unloaded(val modelId: String, val slotType: HeavySlotType, val reason: String) : SlotEvent
    data class Loaded(val modelId: String, val slotType: HeavySlotType, val durationMs: Long) : SlotEvent
    data class SnapshotSaved(val modelId: String) : SlotEvent
    data class ThermalThrottled(val status: ThermalStatus, val threads: Int) : SlotEvent
}

data class ActiveSlotState(
    val slotType: HeavySlotType = HeavySlotType.NONE,
    val modelId: String? = null,
    val estimatedRamMb: Long = 0L,
    val compatibility: CompatibilityStatus? = null,
)

class InsufficientMemoryException(message: String) : RuntimeException(message)
class ThermalGuardException(message: String) : RuntimeException(message)

/**
 * Coordinates heavy native AI engines under a strict Single-Heavy-Slot policy
 * on low-to-mid-range phones so LLM, Diffusion, VLM, and Speech never collide in RAM.
 */
class ModelSlotOrchestrator(
    private val profiler: DeviceProfiler,
    private val loader: NativeModelLoader,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val mutex = Mutex()
    private var activeHandle: NativeModelHandle? = null

    private val _activeSlot = MutableStateFlow(ActiveSlotState())
    val activeSlot: StateFlow<ActiveSlotState> = _activeSlot.asStateFlow()

    private val _events = MutableSharedFlow<SlotEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<SlotEvent> = _events.asSharedFlow()

    private val _thermalState = MutableStateFlow(ThermalStatus.NONE)
    val currentThermalState: StateFlow<ThermalStatus> = _thermalState.asStateFlow()

    /**
     * Executes [block] while guaranteeing [modelSpec] is loaded in its required slot,
     * saving state and unloading any conflicting heavy model beforehand.
     */
    suspend fun <T> withSlot(
        requiredSlot: HeavySlotType,
        modelSpec: LocalModelSpec,
        isBackgroundRoutine: Boolean = false,
        block: suspend (NativeModelHandle) -> T,
    ): Result<T> = mutex.withLock {
        val profile = profiler.snapshotProfile()
        _thermalState.value = profile.thermal

        if (profile.thermal == ThermalStatus.CRITICAL ||
            (isBackgroundRoutine && profile.thermal >= ThermalStatus.SEVERE)
        ) {
            return Result.failure(
                ThermalGuardException("Ejecución pausada por temperatura (${profile.thermal}).")
            )
        }

        if (profile.thermal >= ThermalStatus.MODERATE) {
            _events.tryEmit(SlotEvent.ThermalThrottled(profile.thermal, profile.constraints.inferenceThreads))
        }

        val compat = ModelCatalog.evaluateCompatibility(modelSpec, profile)
        if (compat == CompatibilityStatus.BLOCKED_OOM_RISK) {
            return Result.failure(
                InsufficientMemoryException(
                    "Modelo ${modelSpec.displayName} requiere ~${modelSpec.estimatedPeakRamMb} MB; " +
                        "presupuesto seguro en este dispositivo: ${profile.constraints.maxModelRamMb} MB."
                )
            )
        }

        val current = activeHandle
        val needsReload = current == null || current.modelId != modelSpec.id || current.slotType != requiredSlot

        if (needsReload && current != null) {
            val shouldEvict = shouldEvictCurrent(current, requiredSlot, modelSpec, profile)
            if (shouldEvict) {
                if (current.saveSnapshotIfSupported()) {
                    _events.tryEmit(SlotEvent.SnapshotSaved(current.modelId))
                }
                current.unload()
                _events.tryEmit(
                    SlotEvent.Unloaded(
                        modelId = current.modelId,
                        slotType = current.slotType,
                        reason = "swap_for_${modelSpec.id}",
                    )
                )
                activeHandle = null
                _activeSlot.value = ActiveSlotState()
            }
        }

        val handle = if (!needsReload && current != null) {
            current
        } else {
            val start = clockMs()
            val loaded = runCatching { loader.load(modelSpec, profile.constraints) }
                .getOrElse { return Result.failure(it) }
            activeHandle = loaded
            _activeSlot.value = ActiveSlotState(
                slotType = requiredSlot,
                modelId = modelSpec.id,
                estimatedRamMb = modelSpec.estimatedPeakRamMb,
                compatibility = compat,
            )
            _events.tryEmit(SlotEvent.Loaded(modelSpec.id, requiredSlot, clockMs() - start))
            loaded
        }

        return try {
            val result = block(handle)
            // Immediately free heavy diffusion/VLM slots on 4-6 GB devices right after generation finishes.
            if (requiredSlot == HeavySlotType.IMAGE_DIFFUSION &&
                profile.constraints.tier != DeviceTier.TIER_PERFORMANCE
            ) {
                unloadLocked("post_diffusion_reclaim")
            }
            Result.success(result)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun unloadCurrent(reason: String = "explicit_unload") {
        mutex.withLock {
            unloadLocked(reason)
        }
    }

    suspend fun emergencyTrim(level: TrimMemoryLevel) {
        if (level == TrimMemoryLevel.RUNNING_CRITICAL || level == TrimMemoryLevel.BACKGROUND) {
            mutex.withLock {
                unloadLocked("os_trim_${level.name.lowercase()}")
            }
        }
    }

    private suspend fun unloadLocked(reason: String) {
        val current = activeHandle ?: return
        if (current.saveSnapshotIfSupported()) {
            _events.tryEmit(SlotEvent.SnapshotSaved(current.modelId))
        }
        current.unload()
        _events.tryEmit(SlotEvent.Unloaded(current.modelId, current.slotType, reason))
        activeHandle = null
        _activeSlot.value = ActiveSlotState()
    }

    private fun shouldEvictCurrent(
        current: NativeModelHandle,
        incomingSlot: HeavySlotType,
        incomingSpec: LocalModelSpec,
        profile: DeviceProfile,
    ): Boolean {
        if (incomingSlot == HeavySlotType.IMAGE_DIFFUSION || current.slotType == HeavySlotType.IMAGE_DIFFUSION) {
            return true
        }
        if (profile.constraints.tier == DeviceTier.TIER_ULTRA_LITE ||
            profile.constraints.tier == DeviceTier.TIER_BALANCED
        ) {
            return true
        }
        val combinedMb = current.estimatedRamMb + incomingSpec.estimatedPeakRamMb
        return combinedMb > profile.constraints.maxModelRamMb
    }
}
