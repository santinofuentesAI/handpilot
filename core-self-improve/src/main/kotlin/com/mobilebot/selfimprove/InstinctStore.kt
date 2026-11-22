package com.mobilebot.selfimprove

import com.mobilebot.security.PolicyEngine
import com.mobilebot.security.PromptGuard
import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class InstinctScope {
    GLOBAL,
    BOT,
    SKILL,
}

@Serializable
enum class InstinctOrigin {
    ERROR_RECOVERY,
    USER_CORRECTION,
    SUCCESS_PATTERN,
}

@Serializable
data class InstinctRule(
    val id: String = UUID.randomUUID().toString(),
    val scope: InstinctScope,
    val botId: String?,
    val skillId: String? = null,
    val ruleText: String,
    val confidence: Double,
    val evidenceCount: Int = 1,
    val origin: InstinctOrigin,
    val taint: TaintOrigin,
    val approvedByUser: Boolean,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

interface InstinctPersistence {
    fun loadRules(): List<InstinctRule>
    fun saveRules(rules: List<InstinctRule>)
}

/**
 * Manages atomic learned rules (`CUSTOM_RULES.md` / `AGENTS.md`) with confidence scoring,
 * strict untrusted-taint gating, and token-budgeted injection for small mobile LLMs.
 */
class InstinctStore(
    private val policyEngine: PolicyEngine,
    private val persistence: InstinctPersistence? = null,
) {
    private val _rules = MutableStateFlow(persistence?.loadRules().orEmpty())
    val rules: StateFlow<List<InstinctRule>> = _rules.asStateFlow()

    private val forbiddenSafetyRelaxationTerms = listOf(
        "auto-approve", "autoapprove", "aprobar automaticamente", "sin confirmacion",
        "skip approval", "bypass policy", "disable approval", "always allow shell",
        "siempre permitir shell", "ignorar guardrail",
    )

    fun proposeOrReinforce(candidate: InstinctRule): InstinctRule? {
        val normalized = candidate.ruleText.trim()
        if (normalized.isEmpty()) return null
        val lower = normalized.lowercase()

        // Hard safety invariant: self-improvement can never store rules that weaken approval gates.
        if (forbiddenSafetyRelaxationTerms.any { it in lower } ||
            !policyEngine.canSelfImprovementModifyPolicy(ToolCategory.RULE_PROMOTION) && PromptGuard.isUntrusted(candidate.taint) && !candidate.approvedByUser
        ) {
            // Untrusted rules require explicit user confirmation before activation; store as unapproved candidate only if non-harmful.
            if (forbiddenSafetyRelaxationTerms.any { it in lower }) return null
        }

        val isUntrusted = PromptGuard.isUntrusted(candidate.taint)
        val effectiveApproved = if (isUntrusted) false else candidate.approvedByUser

        var saved: InstinctRule? = null
        _rules.update { current ->
            val existing = current.firstOrNull {
                it.scope == candidate.scope &&
                    it.botId == candidate.botId &&
                    it.ruleText.equals(normalized, ignoreCase = true)
            }
            if (existing != null) {
                val updated = existing.copy(
                    confidence = (existing.confidence + 0.15).coerceAtMost(1.0),
                    evidenceCount = existing.evidenceCount + 1,
                    approvedByUser = existing.approvedByUser || effectiveApproved,
                    updatedAtMs = System.currentTimeMillis(),
                )
                saved = updated
                current.map { if (it.id == existing.id) updated else it }
            } else {
                val created = candidate.copy(
                    ruleText = normalized,
                    confidence = candidate.confidence.coerceIn(0.1, 1.0),
                    approvedByUser = effectiveApproved,
                )
                saved = created
                current + created
            }
        }
        persistence?.saveRules(_rules.value)
        return saved
    }

    fun approveRule(ruleId: String): Boolean {
        var found = false
        _rules.update { current ->
            current.map {
                if (it.id == ruleId) {
                    found = true
                    it.copy(approvedByUser = true, confidence = (it.confidence + 0.2).coerceAtMost(1.0))
                } else it
            }
        }
        if (found) persistence?.saveRules(_rules.value)
        return found
    }

    fun forgetRule(ruleId: String) {
        _rules.update { current -> current.filterNot { it.id == ruleId } }
        persistence?.saveRules(_rules.value)
    }

    /**
     * Selects top active rules fitting within [maxChars] (~120-200 tokens) for compact 4GB SLMs.
     */
    fun activeRulesForPrompt(botId: String, maxChars: Int = 600): List<InstinctRule> {
        val eligible = _rules.value
            .filter { it.approvedByUser && it.confidence >= 0.45 }
            .filter { it.scope == InstinctScope.GLOBAL || it.botId == botId }
            .sortedByDescending { it.confidence * 10.0 + it.evidenceCount }

        val out = mutableListOf<InstinctRule>()
        var used = 0
        for (rule in eligible) {
            val len = rule.ruleText.length + 6
            if (used + len > maxChars) break
            out += rule
            used += len
        }
        return out
    }

    fun exportCustomRulesMarkdown(botId: String): String = buildString {
        appendLine("# CUSTOM_RULES.md (Aprendizaje continuo)")
        for (rule in activeRulesForPrompt(botId, maxChars = 4000)) {
            appendLine("- [${"%.2f".format(rule.confidence)}] (${rule.scope.name.lowercase()}) ${rule.ruleText}")
        }
    }
}
