package com.mobilebot.security

import java.net.InetAddress
import java.net.URI

data class UrlSafetyVerdict(
    val isSafe: Boolean,
    val level: String, // "SAFE" | "WARNING" | "BLOCKED"
    val summary: String,
    val details: List<String> = emptyList(),
)

/**
 * Shared SSRF, scheme-smuggling, obfuscated-IP, IDN homograph, and private-network protection guard
 * (OWASP Mobile M3 / LLM07).
 */
object NetworkSafetyGuard {
    private val BLOCKED_HOSTNAMES = setOf(
        "metadata.google.internal",
        "metadata.goog",
        "instance-data",
        "169.254.169.254",
    )

    // Obfuscated integer/hex/octal IPv4 hosts like http://2130706433 or http://0x7f000001
    private val OBFUSCATED_NUMERIC_HOST = Regex("^(?:0x[0-9a-f]+|\\d{7,10}|0[0-7]{2,}\\..+)$", RegexOption.IGNORE_CASE)

    fun validateUrl(
        rawUrl: String,
        allowHttp: Boolean = false,
        allowPrivateLan: Boolean = false,
        allowLoopback: Boolean = false,
    ): Result<URI> = runCatching {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty() && '\u0000' !in trimmed && '\n' !in trimmed && '\r' !in trimmed) {
            "URL inválida o con caracteres de control."
        }
        val uri = URI.create(trimmed)
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase()?.trimEnd('.').orEmpty()

        require(host.isNotEmpty()) { "La URL debe incluir un host válido." }
        require(uri.userInfo == null) { "URL rechazada por seguridad: no se permiten credenciales embebidas (user@host)." }
        require(!OBFUSCATED_NUMERIC_HOST.matches(host)) {
            "Host numérico ofuscado bloqueado por seguridad anti-SSRF: $host"
        }

        val isLoopbackHost = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
        require(host !in BLOCKED_HOSTNAMES) { "Host bloqueado por política anti-SSRF: $host" }

        when (scheme) {
            "https" -> Unit
            "http" -> {
                require(allowHttp || (allowLoopback && isLoopbackHost)) {
                    "Solo se permite HTTPS para conexiones externas (bloqueado HTTP en claro: $host)."
                }
            }
            else -> error("Esquema de URL bloqueado por seguridad: $scheme")
        }

        // Check resolved IP addresses (when numeric literal or resolvable) to prevent SSRF / DNS rebinding
        val addresses = runCatching { InetAddress.getAllByName(host).toList() }.getOrElse { emptyList() }
        for (addr in addresses) {
            require(!addr.isLinkLocalAddress && !addr.isMulticastAddress && !addr.isAnyLocalAddress) {
                "Dirección interna/link-local bloqueada por anti-SSRF: $host"
            }
            if (addr.isLoopbackAddress) {
                require(allowLoopback) { "Acceso a loopback (127.0.0.1/::1) bloqueado por anti-SSRF." }
            }
            if (addr.isSiteLocalAddress) {
                require(allowPrivateLan) { "Acceso a red privada LAN ($host) bloqueado por anti-SSRF." }
            }
            val bytes = addr.address
            if (bytes.size == 4) {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                require(b0 != 0) { "Dirección 0.0.0.0/8 bloqueada por anti-SSRF." }
                require(!(b0 == 169 && b1 == 254)) { "Metadata cloud 169.254.0.0/16 bloqueada por anti-SSRF." }
                if (b0 == 100 && b1 in 64..127) {
                    require(allowPrivateLan) { "Red interna CGNAT bloqueada por anti-SSRF." }
                }
            } else if (bytes.size == 16) {
                val first = bytes[0].toInt() and 0xFF
                // Block IPv6 Unique Local fc00::/7
                if ((first and 0xFE) == 0xFC) {
                    require(allowPrivateLan) { "Red privada IPv6 (fc00::/7) bloqueada por anti-SSRF." }
                }
            }
        }
        uri
    }

    /**
     * Friendly link safety checker for everyday users (checks HTTPS, SSRF, user@host phishing,
     * punycode homograph domains `xn--`, and dangerous schemes).
     */
    fun auditUrlForUser(rawUrl: String): UrlSafetyVerdict {
        val clean = rawUrl.trim()
        if (clean.isBlank()) {
            return UrlSafetyVerdict(false, "WARNING", "Pega un enlace para analizarlo.")
        }
        val validation = validateUrl(clean, allowHttp = false, allowPrivateLan = false, allowLoopback = false)
        val uri = validation.getOrElse { err ->
            return UrlSafetyVerdict(
                isSafe = false,
                level = "BLOCKED",
                summary = "Enlace bloqueado por seguridad",
                details = listOf(err.message ?: "Formato o destino peligroso."),
            )
        }
        val host = uri.host?.lowercase().orEmpty()
        val warnings = mutableListOf<String>()
        if (host.contains("xn--")) {
            warnings += "Dominio Punycode (xn--): podría imitar visualmente a otro sitio real (phishing homográfico)."
        }
        if (host.count { it == '.' } >= 4) {
            warnings += "Tiene demasiados subdominios (${host.count { it == '.' } + 1} niveles), técnica común en enlaces de phishing."
        }
        if (uri.query?.let { PromptGuard.detectLeakedSecrets("?$it").isNotEmpty() } == true) {
            warnings += "El enlace incluye posibles tokens o claves sensibles en la URL."
        }
        return if (warnings.isEmpty()) {
            UrlSafetyVerdict(
                isSafe = true,
                level = "SAFE",
                summary = "Enlace HTTPS seguro ($host)",
                details = listOf("Conexión cifrada HTTPS, sin SSRF, sin credenciales ocultas ni trucos de dominio."),
            )
        } else {
            UrlSafetyVerdict(
                isSafe = false,
                level = "WARNING",
                summary = "Precaución con $host",
                details = warnings,
            )
        }
    }
}
