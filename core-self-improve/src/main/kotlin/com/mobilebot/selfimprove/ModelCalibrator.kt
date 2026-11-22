package com.mobilebot.selfimprove

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

@Serializable
data class CalibrationStats(
    val modelId: String,
    val taskCategory: String,
    val totalRuns: Int = 0,
    val firstTrySuccesses: Int = 0,
    val retries: Int = 0,
    val avgTokensPerSec: Double = 0.0,
) {
    val successRate: Double
        get() = if (totalRuns == 0) 1.0 else firstTrySuccesses.toDouble() / totalRuns.toDouble()
}

@Serializable
data class LessonLearned(
    val id: String,
    val taskCategory: String,
    val toolName: String?,
    val symptom: String,
    val rootCause: String,
    val fix: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

/**
 * Tracks real on-device model reliability per task category so the HybridBrainRouter
 * automatically escalates categories where an ultra-small SLM consistently struggles.
 */
class ModelCalibrator {
    private val _stats = MutableStateFlow<Map<Pair<String, String>, CalibrationStats>>(emptyMap())
    val stats: StateFlow<Map<Pair<String, String>, CalibrationStats>> = _stats.asStateFlow()

    fun recordRun(
        modelId: String,
        taskCategory: String,
        succeededFirstTry: Boolean,
        retriesUsed: Int,
        tokensPerSec: Double,
    ) {
        val key = modelId to taskCategory
        _stats.update { current ->
            val prev = current[key] ?: CalibrationStats(modelId, taskCategory)
            val newTotal = prev.totalRuns + 1
            val newSuccesses = prev.firstTrySuccesses + if (succeededFirstTry) 1 else 0
            val newAvgTps = ((prev.avgTokensPerSec * prev.totalRuns) + tokensPerSec) / newTotal
            current + (key to prev.copy(
                totalRuns = newTotal,
                firstTrySuccesses = newSuccesses,
                retries = prev.retries + retriesUsed,
                avgTokensPerSec = newAvgTps,
            ))
        }
    }

    fun shouldEscalate(modelId: String, taskCategory: String, minRuns: Int = 4, minSuccessRate: Double = 0.55): Boolean {
        val stat = _stats.value[modelId to taskCategory] ?: return false
        return stat.totalRuns >= minRuns && stat.successRate < minSuccessRate
    }
}

fun interface ReflectionSummarizer {
    suspend fun distillLessons(entries: List<FailureEntry>): List<DistilledInsight>
}

@Serializable
data class DistilledInsight(
    val taskCategory: String,
    val toolName: String?,
    val symptom: String,
    val rootCause: String,
    val fix: String,
    val candidateRule: String?,
    val botId: String,
    val isUntrustedOrigin: Boolean,
)

interface ReflectionLessonPersistence {
    fun loadLessons(): List<LessonLearned>
    fun saveLessons(lessons: List<LessonLearned>)
}

/**
 * Runs during device charging/idle windows to compress raw failures into compact
 * lessons (`symptom -> rootCause -> fix`) and high-signal rules without touching chat RAM.
 */
class IdleReflectionEngine(
    private val journal: FailureJournal,
    private val instinctStore: InstinctStore,
    private val persistence: ReflectionLessonPersistence? = null,
    private val summarizer: ReflectionSummarizer,
) {
    private val _lessons = MutableStateFlow(persistence?.loadLessons()?.takeLast(300).orEmpty())
    val lessons: StateFlow<List<LessonLearned>> = _lessons.asStateFlow()

    suspend fun runBatch(): Int {
        val pending = journal.pendingForReflection()
        if (pending.isEmpty()) return 0

        val insights = summarizer.distillLessons(pending)
        val newLessons = mutableListOf<LessonLearned>()
        for ((idx, insight) in insights.withIndex()) {
            newLessons += LessonLearned(
                id = "lesson-${System.currentTimeMillis()}-$idx",
                taskCategory = insight.taskCategory,
                toolName = insight.toolName,
                symptom = insight.symptom,
                rootCause = insight.rootCause,
                fix = insight.fix,
            )
            insight.candidateRule?.takeIf { it.isNotBlank() }?.let { ruleText ->
                instinctStore.proposeOrReinforce(
                    InstinctRule(
                        scope = InstinctScope.BOT,
                        botId = insight.botId,
                        ruleText = ruleText,
                        confidence = 0.55,
                        origin = InstinctOrigin.ERROR_RECOVERY,
                        taint = if (insight.isUntrustedOrigin) com.mobilebot.security.TaintOrigin.UNTRUSTED_WEB else com.mobilebot.security.TaintOrigin.TRUSTED_USER,
                        approvedByUser = !insight.isUntrustedOrigin,
                    )
                )
            }
        }
        _lessons.update { (it + newLessons).takeLast(300) }
        persistence?.saveLessons(_lessons.value)
        journal.markReflected(pending.map { it.id }.toSet())
        return newLessons.size
    }

    fun relevantLessons(query: String, toolName: String? = null, limit: Int = 3): List<LessonLearned> {
        val terms = query.lowercase().split(Regex("\\W+")).filter { it.length > 2 }.toSet()
        return _lessons.value
            .map { lesson ->
                val text = "${lesson.taskCategory} ${lesson.symptom} ${lesson.fix}".lowercase()
                var score = terms.count { it in text }.toDouble()
                if (toolName != null && lesson.toolName == toolName) score += 2.5
                lesson to score
            }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }
}
