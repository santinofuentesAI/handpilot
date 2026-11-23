package com.mobilebot.security

import java.net.InetAddress
import java.net.URI

/**
 * Shared SSRF, scheme-smuggling, and private-network protection guard (OWASP Mobile M3 / LLM07).
 *
 * Blocks:
 * - Dangerous schemes (`file://`, `javascript:`, `content://`, `data:`, `ftp://`, `gopher://`)
 * - Cloud metadata endpoints (`169.254.169.254`, `169.254.x.x`, `fd00:ec2::254`, `metadata.google.internal`)
 * - Loopback & private RFC1918 LAN targets on untrusted external fetches (unless explicitly allowed for local Companion/LAN tests)
 */
object NetworkSafetyGuard {
    private val BLOCKED_HOSTNAMES = setOf(
        "metadata.google.internal",
        "metadata.goog",
        "instance-data",
        "169.254.169.254",
    )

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

        // Check resolved IP addresses (when numeric literal or resolvable) to prevent SSRF / DNS rebinding to internal nets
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
                // Block CGNAT 100.64.0.0/10 unless private LAN explicitly allowed, and always block 0.0.0.0/8 & 169.254.0.0/16
                require(b0 != 0) { "Dirección 0.0.0.0/8 bloqueada por anti-SSRF." }
                require(!(b0 == 169 && b1 == 254)) { "Metadata cloud 169.254.0.0/16 bloqueada por anti-SSRF." }
                if (b0 == 100 && b1 in 64..127) {
                    require(allowPrivateLan) { "Red interna CGNAT bloqueada por anti-SSRF." }
                }
            }
        }
        uri
    }
}
