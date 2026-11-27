package com.mobilebot.security

import kotlinx.serialization.Serializable

@Serializable
enum class ToolCategory {
    SAFE_READ,
    WORKSPACE_WRITE,
    SHELL_EXEC,
    WEB_NAVIGATE,
    EXTERNAL_SEND,
    OAUTH_WRITE,
    A11Y_INTERACT,
    FILE_DELETE,
    RULE_PROMOTION,
}

@Serializable
enum class PermissionDecision {
    ALLOW,
    ASK_APPROVAL,
    DENY,
}

@Serializable
data class BotPolicyConfig(
    val botId: String,
    val toolOverrides: Map<String, PermissionDecision> = emptyMap(),
    val categoryOverrides: Map<ToolCategory, PermissionDecision> = emptyMap(),
)

/**
 * Enforces per-bot permissions and strict immutable safety boundaries that
 * self-improvement or untrusted prompt observations can never weaken.
 */
class PolicyEngine {
    private val highRiskCategories = setOf(
        ToolCategory.SHELL_EXEC,
        ToolCategory.EXTERNAL_SEND,
        ToolCategory.OAUTH_WRITE,
        ToolCategory.A11Y_INTERACT,
        ToolCategory.FILE_DELETE,
    )

    private val neverRememberCategories = setOf(
        ToolCategory.RULE_PROMOTION,
        ToolCategory.EXTERNAL_SEND,
        ToolCategory.OAUTH_WRITE,
        ToolCategory.FILE_DELETE,
    )

    private val defaultPolicies = mapOf(
        ToolCategory.SAFE_READ to PermissionDecision.ALLOW,
        ToolCategory.WORKSPACE_WRITE to PermissionDecision.ALLOW,
        ToolCategory.WEB_NAVIGATE to PermissionDecision.ALLOW,
        ToolCategory.SHELL_EXEC to PermissionDecision.ASK_APPROVAL,
        ToolCategory.EXTERNAL_SEND to PermissionDecision.ASK_APPROVAL,
        ToolCategory.OAUTH_WRITE to PermissionDecision.ASK_APPROVAL,
        ToolCategory.A11Y_INTERACT to PermissionDecision.ASK_APPROVAL,
        ToolCategory.FILE_DELETE to PermissionDecision.ASK_APPROVAL,
        ToolCategory.RULE_PROMOTION to PermissionDecision.ASK_APPROVAL,
    )

    fun evaluate(
        toolName: String,
        category: ToolCategory,
        policy: BotPolicyConfig,
        taint: TaintOrigin = TaintOrigin.TRUSTED_USER,
    ): PermissionDecision {
        // Hard invariant: untrusted external content cannot trigger silent high-risk ops, workspace writes, or silent rule promotion.
        if (PromptGuard.isUntrusted(taint)) {
            if (category == ToolCategory.RULE_PROMOTION ||
                category == ToolCategory.WORKSPACE_WRITE ||
                category in highRiskCategories
            ) {
                return PermissionDecision.ASK_APPROVAL
            }
        }

        val override = policy.toolOverrides[toolName] ?: policy.categoryOverrides[category]
        return override ?: defaultPolicies.getValue(category)
    }

    fun isHighRisk(category: ToolCategory): Boolean =
        category in highRiskCategories || category == ToolCategory.RULE_PROMOTION

    /**
     * Prevents autonomous self-improvement routines from silently relaxing high-risk approval gates.
     */
    fun canSelfImprovementModifyPolicy(category: ToolCategory): Boolean =
        category !in highRiskCategories && category != ToolCategory.RULE_PROMOTION

    /**
     * Only trusted turns for non-irreversible categories can remember a one-click allow rule.
     * `EXTERNAL_SEND`, `OAUTH_WRITE`, `FILE_DELETE`, and `RULE_PROMOTION` always ask every time.
     */
    fun canRememberApproval(category: ToolCategory, taint: TaintOrigin): Boolean =
        !PromptGuard.isUntrusted(taint) && category !in neverRememberCategories

    /**
     * Remembers a user-approved tool rule only for trusted turns (`!PromptGuard.isUntrusted(taint)`)
     * and only when the category is eligible for remembering.
     */
    fun rememberToolApproval(
        policy: BotPolicyConfig,
        toolName: String,
        category: ToolCategory,
        taint: TaintOrigin,
    ): BotPolicyConfig {
        if (!canRememberApproval(category, taint)) {
            return policy
        }
        return policy.copy(
            toolOverrides = policy.toolOverrides + (toolName to PermissionDecision.ALLOW),
        )
    }

    fun revokeToolOverride(policy: BotPolicyConfig, toolName: String): BotPolicyConfig =
        policy.copy(toolOverrides = policy.toolOverrides - toolName)
}
