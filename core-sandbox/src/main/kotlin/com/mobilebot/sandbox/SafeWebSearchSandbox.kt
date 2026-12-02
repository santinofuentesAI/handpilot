package com.mobilebot.sandbox

import com.mobilebot.agent.WebSourceLink
import com.mobilebot.security.NetworkSafetyGuard
import com.mobilebot.security.PromptGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

data class SafeWebPageResult(
    val success: Boolean,
    val url: String,
    val domain: String,
    val title: String,
    val cleanText: String,
    val blockedReason: String? = null,
)

data class SafeWebSearchResponse(
    val query: String,
    val sources: List<WebSourceLink>,
    val blockedCount: Int,
    val summaryForModel: String,
)

/**
 * Sandboxed web search and page-reader enforcing:
 * - Hop-by-hop HTTPS / anti-SSRF / anti-homograph validation via [NetworkSafetyGuard]
 * - Strict 512 KB body cap, timeouts, and text-only Content-Type allowlist (blocks binaries/APKs)
 * - Script/style/iframe stripping, invisible Unicode removal, and prompt-injection filtering via [PromptGuard]
 */
class SafeWebSearchSandbox(
    private val searchEndpointBase: String = "https://html.duckduckgo.com",
    private val wikipediaEndpointBase: String = "https://es.wikipedia.org",
    private val allowLoopbackForTest: Boolean = false,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun search(query: String, maxResults: Int = 4): SafeWebSearchResponse = withContext(Dispatchers.IO) {
        val cleanQuery = PromptGuard.normalizeForSecurityScan(query).trim()
        if (cleanQuery.isBlank()) {
            return@withContext SafeWebSearchResponse(
                query = "",
                sources = emptyList(),
                blockedCount = 0,
                summaryForModel = "La consulta de búsqueda está vacía.",
            )
        }

        val candidates = mutableListOf<WebSourceLink>()
        var blockedCount = 0

        // 1) Primary search via DuckDuckGo HTML (zero API key, privacy-friendly)
        val encoded = URLEncoder.encode(cleanQuery, StandardCharsets.UTF_8.name())
        val ddgUrl = "${searchEndpointBase.trimEnd('/')}/html/?q=$encoded"
        val ddgHtml = fetchRawSafe(ddgUrl, maxBytes = MAX_BYTES).getOrNull()?.body
        if (!ddgHtml.isNullOrBlank()) {
            val parsed = parseDuckDuckGoResults(ddgHtml)
            for (item in parsed) {
                if (isUrlSafeForSandbox(item.url)) {
                    candidates += item
                } else {
                    blockedCount++
                }
                if (candidates.size >= maxResults) break
            }
        }

        // 2) Fallback via Wikipedia HTTPS API if DuckDuckGo returned nothing
        if (candidates.isEmpty()) {
            val wikiUrl = "${wikipediaEndpointBase.trimEnd('/')}/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=$maxResults&format=json&utf8=1"
            val wikiJson = fetchRawSafe(wikiUrl, maxBytes = MAX_BYTES).getOrNull()?.body
            if (!wikiJson.isNullOrBlank()) {
                val parsedWiki = parseWikipediaResults(wikiJson)
                for (item in parsedWiki) {
                    if (isUrlSafeForSandbox(item.url)) {
                        candidates += item
                    } else {
                        blockedCount++
                    }
                }
            }
        }

        // 3) Enrich top 2 safe pages with sanitized readable text so the LLM answers from real content
        val enriched = candidates.take(maxResults).mapIndexed { idx, src ->
            if (idx < 2) {
                val page = fetchPage(src.url, maxChars = 1100)
                if (page.success && page.cleanText.isNotBlank()) {
                    src.copy(
                        title = page.title.ifBlank { src.title },
                        snippet = page.cleanText.take(420),
                    )
                } else {
                    src
                }
            } else {
                src
            }
        }

        val summary = if (enriched.isEmpty()) {
            "No se encontraron fuentes web seguras para '$cleanQuery' (bloqueadas por seguridad: $blockedCount)."
        } else {
            buildString {
                appendLine("Resultados web verificados en sandbox para \"$cleanQuery\":")
                enriched.forEachIndexed { idx, s ->
                    appendLine("${idx + 1}. ${s.title} (${s.domain})")
                    appendLine("   URL: ${s.url}")
                    if (s.snippet.isNotBlank()) {
                        appendLine("   Extracto: ${s.snippet}")
                    }
                }
                if (blockedCount > 0) {
                    appendLine("Nota de seguridad: se bloquearon $blockedCount enlaces potencialmente inseguros.")
                }
            }.trim()
        }

        SafeWebSearchResponse(
            query = cleanQuery,
            sources = enriched,
            blockedCount = blockedCount,
            summaryForModel = summary,
        )
    }

    suspend fun fetchPage(url: String, maxChars: Int = 2500): SafeWebPageResult = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!isUrlSafeForSandbox(cleanUrl)) {
            val verdict = NetworkSafetyGuard.auditUrlForUser(cleanUrl)
            return@withContext SafeWebPageResult(
                success = false,
                url = cleanUrl,
                domain = extractDomain(cleanUrl),
                title = "",
                cleanText = "",
                blockedReason = verdict.details.firstOrNull() ?: verdict.summary,
            )
        }

        val fetched = fetchRawSafe(cleanUrl, maxBytes = MAX_BYTES)
        fetched.fold(
            onSuccess = { payload ->
                val title = extractTitle(payload.body)
                val plain = stripHtmlToSafeText(payload.body, maxChars = maxChars)
                val risk = PromptGuard.detectInjectionRisk(plain)
                val safeText = if (risk.isHighRisk) {
                    "[Contenido filtrado parcialmente por patrón sospechoso de prompt-injection]\n" +
                        PromptGuard.sanitizeForAudit(plain.take(500))
                } else {
                    plain
                }
                SafeWebPageResult(
                    success = true,
                    url = payload.finalUrl,
                    domain = extractDomain(payload.finalUrl),
                    title = title.ifBlank { extractDomain(payload.finalUrl) },
                    cleanText = safeText,
                )
            },
            onFailure = { err ->
                SafeWebPageResult(
                    success = false,
                    url = cleanUrl,
                    domain = extractDomain(cleanUrl),
                    title = "",
                    cleanText = "",
                    blockedReason = err.message ?: "No se pudo leer la página de forma segura.",
                )
            },
        )
    }

    private fun isUrlSafeForSandbox(rawUrl: String): Boolean {
        val valid = NetworkSafetyGuard.validateUrl(
            rawUrl = rawUrl,
            allowHttp = allowLoopbackForTest,
            allowPrivateLan = false,
            allowLoopback = allowLoopbackForTest,
        )
        if (valid.isFailure) return false
        if (allowLoopbackForTest) return true
        val verdict = NetworkSafetyGuard.auditUrlForUser(rawUrl)
        return verdict.level == "SAFE"
    }

    private data class FetchedPayload(val finalUrl: String, val body: String)

    private fun fetchRawSafe(startUrl: String, maxBytes: Int, maxHops: Int = 4): Result<FetchedPayload> = runCatching {
        var currentUrl = startUrl
        for (hop in 0..maxHops) {
            require(isUrlSafeForSandbox(currentUrl)) {
                "URL bloqueada por sandbox anti-SSRF/phishing: $currentUrl"
            }
            val req = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", "HandPilot-SafeSandbox/1.0 (Android; ReadOnly)")
                .header("Accept", "text/html,application/xhtml+xml,application/json,text/plain;q=0.9")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code in 300..399) {
                    val loc = resp.header("Location")?.trim().orEmpty()
                    require(loc.isNotEmpty()) { "Redirección HTTP sin destino." }
                    currentUrl = URI.create(currentUrl).resolve(loc).toString()
                    return@use
                }
                check(resp.isSuccessful) { "HTTP ${resp.code} al consultar $currentUrl" }
                val ctype = resp.header("Content-Type")?.lowercase().orEmpty()
                if (ctype.isNotBlank()) {
                    val allowedType = ALLOWED_CONTENT_TYPES.any { it in ctype }
                    require(allowedType) { "Tipo de contenido bloqueado por seguridad: $ctype" }
                }
                val stream = resp.body?.byteStream() ?: error("Respuesta vacía")
                val bytes = stream.use { input ->
                    val buffer = ByteArray(8192)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        val allowed = (maxBytes - total).coerceAtMost(read)
                        if (allowed > 0) {
                            out.write(buffer, 0, allowed)
                            total += allowed
                        }
                        if (total >= maxBytes) break
                    }
                    out.toByteArray()
                }
                return@runCatching FetchedPayload(
                    finalUrl = currentUrl,
                    body = bytes.toString(StandardCharsets.UTF_8),
                )
            }
        }
        error("Demasiadas redirecciones al consultar $startUrl")
    }

    private fun parseDuckDuckGoResults(html: String): List<WebSourceLink> {
        val anchorRegex = Regex(
            """<a[^>]*class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val snippetRegex = Regex(
            """class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</(?:a|div)>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val snippets = snippetRegex.findAll(html).map { stripHtmlToSafeText(it.groupValues[1], 240) }.toList()
        val out = mutableListOf<WebSourceLink>()
        anchorRegex.findAll(html).forEachIndexed { idx, m ->
            val rawHref = decodeHtmlEntities(m.groupValues[1])
            val resolvedUrl = unwrapDuckDuckGoUrl(rawHref)
            val title = stripHtmlToSafeText(m.groupValues[2], 140)
            val domain = extractDomain(resolvedUrl)
            if (resolvedUrl.startsWith("http") && title.isNotBlank()) {
                out += WebSourceLink(
                    title = title,
                    url = resolvedUrl,
                    domain = domain,
                    snippet = snippets.getOrElse(idx) { "" },
                )
            }
        }
        return out.distinctBy { it.url }
    }

    private fun parseWikipediaResults(rawJson: String): List<WebSourceLink> = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val arr = root["query"]?.jsonObject?.get("search")?.jsonArray ?: return emptyList()
        val base = wikipediaEndpointBase.trimEnd('/')
        arr.mapNotNull { elem ->
            val obj = elem.jsonObject
            val title = obj["title"]?.jsonPrimitive?.content.orEmpty().trim()
            if (title.isBlank()) return@mapNotNull null
            val slug = URLEncoder.encode(title.replace(' ', '_'), StandardCharsets.UTF_8.name()).replace("+", "%20")
            val snippet = stripHtmlToSafeText(obj["snippet"]?.jsonPrimitive?.content.orEmpty(), 240)
            val pageUrl = "$base/wiki/$slug"
            WebSourceLink(
                title = title,
                url = pageUrl,
                domain = extractDomain(pageUrl),
                snippet = snippet,
            )
        }
    }.getOrDefault(emptyList())

    private fun unwrapDuckDuckGoUrl(href: String): String {
        val normalized = if (href.startsWith("//")) "https:$href" else href
        val uddg = Regex("""[?&]uddg=([^&]+)""").find(normalized)?.groupValues?.getOrNull(1)
        if (!uddg.isNullOrBlank()) {
            return runCatching { URLDecoder.decode(uddg, StandardCharsets.UTF_8.name()) }.getOrDefault(normalized)
        }
        return normalized
    }

    private fun extractTitle(html: String): String {
        val m = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
            ?: return ""
        return stripHtmlToSafeText(m.groupValues[1], maxChars = 140)
    }

    private fun stripHtmlToSafeText(rawHtml: String, maxChars: Int): String {
        val noDangerousBlocks = rawHtml
            .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("<script\\b[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<style\\b[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<noscript\\b[^>]*>.*?</noscript>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<(?:iframe|svg|object|embed)\\b[^>]*>.*?</(?:iframe|svg|object|embed)>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<[^>]+>"), " ")
        val decoded = decodeHtmlEntities(noDangerousBlocks)
        val clean = PromptGuard.normalizeForSecurityScan(decoded)
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (clean.length > maxChars) clean.take(maxChars) + "…" else clean
    }

    private fun decodeHtmlEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")

    private fun extractDomain(rawUrl: String): String =
        runCatching { URI.create(rawUrl).host?.removePrefix("www.").orEmpty() }.getOrDefault("")

    companion object {
        private const val MAX_BYTES = 512 * 1024
        private val ALLOWED_CONTENT_TYPES = listOf(
            "text/html",
            "text/plain",
            "application/xhtml+xml",
            "application/json",
            "application/xml",
            "text/xml",
        )
    }
}
