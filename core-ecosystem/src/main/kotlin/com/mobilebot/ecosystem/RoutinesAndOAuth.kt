package com.mobilebot.ecosystem

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

@Serializable
enum class RoutineTriggerType {
    PERIODIC_WORKMANAGER,
    EXACT_ALARM,
    NOTIFICATION_KEYWORD,
}

@Serializable
data class RoutineSpec(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val botId: String = "mobile_bot",
    val prompt: String,
    val intervalMinutes: Long = 360L,
    val triggerType: RoutineTriggerType = RoutineTriggerType.PERIODIC_WORKMANAGER,
    val triggerKeyword: String = "",
    val exactTriggerAtMs: Long? = null,
    val enabled: Boolean = true,
    val lastRunAtMs: Long? = null,
    val lastOutcome: String = "Sin ejecutar aún",
)

interface RoutinePersistence {
    fun loadRoutines(): List<RoutineSpec>
    fun saveRoutines(routines: List<RoutineSpec>)
}

class RoutineManager(
    private val persistence: RoutinePersistence? = null,
) {
    private val _routines = MutableStateFlow(persistence?.loadRoutines().orEmpty())
    val routines: StateFlow<List<RoutineSpec>> = _routines.asStateFlow()

    fun addOrUpdate(spec: RoutineSpec) {
        _routines.update { list ->
            val exists = list.any { it.id == spec.id }
            if (exists) list.map { if (it.id == spec.id) spec else it } else list + spec
        }
        persistence?.saveRoutines(_routines.value)
    }

    fun toggleEnabled(id: String, enabled: Boolean) {
        _routines.update { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
        persistence?.saveRoutines(_routines.value)
    }

    fun recordExecution(id: String, summary: String) {
        _routines.update { list ->
            list.map {
                if (it.id == id) it.copy(lastRunAtMs = System.currentTimeMillis(), lastOutcome = summary.take(240)) else it
            }
        }
        persistence?.saveRoutines(_routines.value)
    }

    fun remove(id: String) {
        _routines.update { list -> list.filterNot { it.id == id } }
        persistence?.saveRoutines(_routines.value)
    }

    fun matchingNotificationRoutines(notificationText: String): List<RoutineSpec> {
        val lower = notificationText.lowercase()
        return _routines.value.filter {
            it.enabled &&
                it.triggerType == RoutineTriggerType.NOTIFICATION_KEYWORD &&
                it.triggerKeyword.isNotBlank() &&
                it.triggerKeyword.lowercase() in lower
        }
    }
}

@Serializable
enum class OAuthProvider(
    val displayName: String,
    val authEndpoint: String,
    val tokenEndpoint: String,
    val defaultScopes: String,
) {
    GOOGLE_WORKSPACE(
        "Google Workspace (Gmail / Drive / Calendar)",
        "https://accounts.google.com/o/oauth2/v2/auth",
        "https://oauth2.googleapis.com/token",
        "https://www.googleapis.com/auth/gmail.readonly https://www.googleapis.com/auth/calendar.readonly",
    ),
    GITHUB(
        "GitHub",
        "https://github.com/login/oauth/authorize",
        "https://github.com/login/oauth/access_token",
        "repo read:user",
    ),
    NOTION(
        "Notion",
        "https://api.notion.com/v1/oauth/authorize",
        "https://api.notion.com/v1/oauth/token",
        "",
    ),
}

@Serializable
data class OAuthTokenRecord(
    val provider: OAuthProvider,
    val clientId: String,
    val accessToken: String,
    val refreshToken: String = "",
    val expiresAtMs: Long = 0L,
)

interface OAuthSecretStore {
    fun saveSecret(key: String, value: String)
    fun readSecret(key: String): String?
    fun deleteSecret(key: String)
}

/**
 * OAuth 2.0 PKCE client (RFC 7636 S256) backed by hardware-encrypted secret storage.
 */
class OAuthVault(
    private val secretStore: OAuthSecretStore,
    private val http: OkHttpClient = OkHttpClient(),
) {
    private val rng = SecureRandom()

    fun generatePkceChallenge(): Pair<String, String> {
        val raw = ByteArray(32)
        rng.nextBytes(raw)
        val verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        return verifier to challenge
    }

    fun buildAuthorizeUrl(
        provider: OAuthProvider,
        clientId: String,
        redirectUri: String = "mobilebot://oauth/callback",
    ): String {
        val (verifier, challenge) = generatePkceChallenge()
        secretStore.saveSecret("pkce_${provider.name}_verifier", verifier)
        secretStore.saveSecret("oauth_${provider.name}_client_id", clientId)
        val encRedirect = URLEncoder.encode(redirectUri, "UTF-8")
        val encScopes = URLEncoder.encode(provider.defaultScopes, "UTF-8")
        return "${provider.authEndpoint}?response_type=code&client_id=${URLEncoder.encode(clientId, "UTF-8")}" +
            "&redirect_uri=$encRedirect&scope=$encScopes&code_challenge=$challenge&code_challenge_method=S256"
    }

    fun exchangeCode(
        provider: OAuthProvider,
        clientId: String,
        authCode: String,
        redirectUri: String = "mobilebot://oauth/callback",
    ): Result<OAuthTokenRecord> = runCatching {
        val verifier = secretStore.readSecret("pkce_${provider.name}_verifier").orEmpty()
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", authCode.trim())
            .add("client_id", clientId.trim())
            .add("redirect_uri", redirectUri)
            .apply { if (verifier.isNotBlank()) add("code_verifier", verifier) }
            .build()
        val req = Request.Builder()
            .url(provider.tokenEndpoint)
            .header("Accept", "application/json")
            .post(form)
            .build()
        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            check(resp.isSuccessful) { "OAuth HTTP ${resp.code}: $raw" }
            val access = Regex("\"access_token\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.get(1)
                ?: error("Respuesta OAuth sin access_token")
            val refresh = Regex("\"refresh_token\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.get(1).orEmpty()
            val expiresSec = Regex("\"expires_in\"\\s*:\\s*(\\d+)").find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 3600L
            val rec = OAuthTokenRecord(provider, clientId, access, refresh, System.currentTimeMillis() + expiresSec * 1000L)
            secretStore.saveSecret("oauth_${provider.name}_access", access)
            if (refresh.isNotBlank()) secretStore.saveSecret("oauth_${provider.name}_refresh", refresh)
            secretStore.saveSecret("oauth_${provider.name}_client_id", clientId)
            rec
        }
    }

    fun saveManualToken(provider: OAuthProvider, token: String) {
        secretStore.saveSecret("oauth_${provider.name}_access", token.trim())
    }

    fun getAccessToken(provider: OAuthProvider): String? =
        secretStore.readSecret("oauth_${provider.name}_access")?.takeIf { it.isNotBlank() }

    fun revoke(provider: OAuthProvider) {
        secretStore.deleteSecret("oauth_${provider.name}_access")
        secretStore.deleteSecret("oauth_${provider.name}_refresh")
        secretStore.deleteSecret("pkce_${provider.name}_verifier")
    }
}
