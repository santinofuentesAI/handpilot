package com.mobilebot.security

data class BiometricChallenge(
    val requestId: String,
    val toolName: String,
    val category: ToolCategory,
    val boundArgHash: String,
    val previewSummary: String,
)

enum class BiometricGateStatus {
    APPROVED,
    DENIED_MISSING_BIOMETRIC,
    DENIED_ARG_MISMATCH,
    DENIED_BY_USER,
}

/**
 * Binds Android BiometricPrompt confirmation directly to [ApprovalRequest.argsSha256]
 * so high-risk actions cannot suffer TOCTOU argument swapping between preview and fingerprint tap.
 */
class BiometricApprovalGate(
    private val approvalBroker: ApprovalBroker,
) {
    private val biometricRequiredCategories = setOf(
        ToolCategory.EXTERNAL_SEND,
        ToolCategory.OAUTH_WRITE,
        ToolCategory.FILE_DELETE,
        ToolCategory.SHELL_EXEC,
        ToolCategory.A11Y_INTERACT,
    )

    fun requiresBiometric(category: ToolCategory): Boolean = category in biometricRequiredCategories

    fun createChallenge(request: ApprovalRequest): BiometricChallenge = BiometricChallenge(
        requestId = request.id,
        toolName = request.toolName,
        category = request.category,
        boundArgHash = request.argsSha256(),
        previewSummary = PromptGuard.sanitizeForAudit(request.summary),
    )

    fun submitDecision(
        challenge: BiometricChallenge,
        resolution: ApprovalResolution,
        biometricSucceeded: Boolean,
        presentedArgHash: String = challenge.boundArgHash,
    ): BiometricGateStatus {
        val wantsAllow = resolution == ApprovalResolution.APPROVED_ONCE ||
            resolution == ApprovalResolution.APPROVED_REMEMBER_BOT

        if (!wantsAllow) {
            approvalBroker.resolve(
                requestId = challenge.requestId,
                resolution = resolution,
                biometricVerified = false,
                expectedArgHash = challenge.boundArgHash,
            )
            return BiometricGateStatus.DENIED_BY_USER
        }

        if (presentedArgHash != challenge.boundArgHash) {
            approvalBroker.resolve(
                requestId = challenge.requestId,
                resolution = ApprovalResolution.DENIED,
                biometricVerified = false,
                expectedArgHash = challenge.boundArgHash,
            )
            return BiometricGateStatus.DENIED_ARG_MISMATCH
        }

        if (requiresBiometric(challenge.category) && !biometricSucceeded) {
            approvalBroker.resolve(
                requestId = challenge.requestId,
                resolution = ApprovalResolution.DENIED,
                biometricVerified = false,
                expectedArgHash = challenge.boundArgHash,
            )
            return BiometricGateStatus.DENIED_MISSING_BIOMETRIC
        }

        val resolved = approvalBroker.resolve(
            requestId = challenge.requestId,
            resolution = resolution,
            biometricVerified = biometricSucceeded,
            expectedArgHash = challenge.boundArgHash,
        )
        return if (resolved) BiometricGateStatus.APPROVED else BiometricGateStatus.DENIED_ARG_MISMATCH
    }
}
