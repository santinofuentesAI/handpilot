package com.mobilebot.selfimprove

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

@Serializable
data class SkillVersion(
    val version: Int,
    val markdownContent: String,
    val reason: String,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
) {
    val successRate: Double
        get() {
            val total = successCount + failureCount
            return if (total == 0) 1.0 else successCount.toDouble() / total.toDouble()
        }
}

@Serializable
data class SkillPatchResult(
    val skillId: String,
    val activeVersion: Int,
    val rolledBack: Boolean = false,
)

interface SkillHistoryPersistence {
    fun loadHistory(): Map<String, List<SkillVersion>>
    fun saveSkillVersions(skillId: String, versions: List<SkillVersion>)
}

/**
 * Maintains versioned `SKILL.md` definitions with automatic and manual 1-tap rollback
 * if a self-patched skill regresses in success rate.
 */
class SkillSelfPatcher(
    private val persistence: SkillHistoryPersistence? = null,
) {
    private val _history = MutableStateFlow(persistence?.loadHistory().orEmpty())
    val history: StateFlow<Map<String, List<SkillVersion>>> = _history.asStateFlow()

    fun registerInitial(skillId: String, markdownContent: String) {
        var changed = false
        _history.update { current ->
            if (skillId in current) current
            else {
                changed = true
                current + (skillId to listOf(SkillVersion(1, markdownContent, "initial")))
            }
        }
        if (changed) persistence?.saveSkillVersions(skillId, _history.value[skillId].orEmpty())
    }

    fun currentSkill(skillId: String): SkillVersion? = _history.value[skillId]?.lastOrNull()

    fun applySelfPatch(skillId: String, patchedMarkdown: String, reason: String): SkillVersion {
        var created: SkillVersion? = null
        _history.update { current ->
            val list = current[skillId].orEmpty()
            val nextVersion = (list.lastOrNull()?.version ?: 0) + 1
            val entry = SkillVersion(nextVersion, patchedMarkdown, reason)
            created = entry
            current + (skillId to (list + entry).takeLast(20))
        }
        persistence?.saveSkillVersions(skillId, _history.value[skillId].orEmpty())
        return created!!
    }

    fun recordOutcome(skillId: String, success: Boolean): SkillPatchResult {
        var rolledBack = false
        var activeVer = 1
        _history.update { current ->
            val list = current[skillId].orEmpty()
            val last = list.lastOrNull() ?: return@update current
            val updatedLast = if (success) {
                last.copy(successCount = last.successCount + 1)
            } else {
                last.copy(failureCount = last.failureCount + 1)
            }
            val updatedList = list.dropLast(1) + updatedLast
            val total = updatedLast.successCount + updatedLast.failureCount
            // Auto-rollback self-patched skill if after >= 3 executions its success rate falls below 40%.
            if (updatedList.size >= 2 && total >= 3 && updatedLast.successRate < 0.40) {
                rolledBack = true
                val revertedList = updatedList.dropLast(1)
                activeVer = revertedList.last().version
                current + (skillId to revertedList)
            } else {
                activeVer = updatedLast.version
                current + (skillId to updatedList)
            }
        }
        persistence?.saveSkillVersions(skillId, _history.value[skillId].orEmpty())
        return SkillPatchResult(skillId, activeVer, rolledBack)
    }

    fun rollback(skillId: String): SkillVersion? {
        var active: SkillVersion? = null
        _history.update { current ->
            val list = current[skillId].orEmpty()
            if (list.size <= 1) {
                active = list.lastOrNull()
                return@update current
            }
            val popped = list.dropLast(1)
            active = popped.last()
            current + (skillId to popped)
        }
        persistence?.saveSkillVersions(skillId, _history.value[skillId].orEmpty())
        return active
    }
}
