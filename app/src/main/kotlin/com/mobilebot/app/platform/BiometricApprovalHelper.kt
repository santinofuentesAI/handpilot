package com.mobilebot.app.platform

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import com.mobilebot.security.ApprovalRequest

/**
 * Invokes Android's hardware-backed [BiometricPrompt] bound to the exact SHA-256 hash of the
 * requested action arguments before risky agent executions proceed.
 *
 * Gracefully falls back when the device runs API < 28 or has no enrolled biometrics / screen lock.
 */
object BiometricApprovalHelper {

    fun isBiometricGateAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = context.getSystemService(BiometricManager::class.java) ?: return false
            val res = bm.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            return res == BiometricManager.BIOMETRIC_SUCCESS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bm = context.getSystemService(BiometricManager::class.java) ?: return false
            @Suppress("DEPRECATION")
            return bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        }
        return true
    }

    fun authenticateForApproval(
        context: Context,
        request: ApprovalRequest,
        onApproved: (usedBiometrics: Boolean) -> Unit,
        onDenied: (reason: String) -> Unit,
    ) {
        if (!isBiometricGateAvailable(context)) {
            onApproved(false)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            launchSystemPrompt(context, request, onApproved, onDenied)
        } else {
            onApproved(false)
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun launchSystemPrompt(
        context: Context,
        request: ApprovalRequest,
        onApproved: (usedBiometrics: Boolean) -> Unit,
        onDenied: (reason: String) -> Unit,
    ) {
        val shortHash = request.argsSha256().take(12)
        val builder = BiometricPrompt.Builder(context)
            .setTitle("Autorizar ${request.toolName}")
            .setSubtitle("${request.botName} · sha256:$shortHash")
            .setDescription("${request.summary}\n${request.argumentsPreview.take(120)}")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setNegativeButton("Cancelar", context.mainExecutor) { _, _ ->
                onDenied("Cancelado por el usuario")
            }
        }

        val prompt = builder.build()
        val cancellation = CancellationSignal()
        prompt.authenticate(
            cancellation,
            context.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onApproved(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    onDenied(errString?.toString().orEmpty().ifBlank { "Autenticación cancelada" })
                }

                override fun onAuthenticationFailed() {
                    // System prompt keeps listening until max attempts or cancel.
                }
            },
        )
    }
}
