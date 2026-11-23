package com.mobilebot.ecosystem

import com.mobilebot.agent.AgentTool
import com.mobilebot.agent.AgentToolSpec
import com.mobilebot.agent.ToolExecutionResult
import com.mobilebot.security.NetworkSafetyGuard
import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Serializable
data class SearchSource(
    val title: String,
    val url: String,
    val snippet: String,
)

@Serializable
data class DeepSearchReport(
    val query: String,
    val subQueries: List<String>,
    val sources: List<SearchSource>,
    val synthesizedMarkdown: String,
)

/**
 * Sequential mobile DeepSearch engine: splits query into sub-queries, fetches lightweight HTML
 * (SearXNG / DuckDuckGo Lite / direct pages), strips boilerplate tags, and ingests into [MemoryEngine].
 */
class DeepSearchEngine(
    private val memoryEngine: MemoryEngine,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val searchEndpoint: String = "https://html.duckduckgo.com/html/",
) {
    suspend fun searchSequential(query: String, botId: String, maxPages: Int = 3): DeepSearchReport = withContext(Dispatchers.IO) {
        val subQueries = listOf(query, "$query resumen datos clave")
        val collected = mutableListOf<SearchSource>()

        for (sq in subQueries) {
            if (collected.size >= maxPages) break
            val encoded = URLEncoder.encode(sq, "UTF-8")
            val req = Request.Builder()
                .url("$searchEndpoint?q=$encoded")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) MobileBot/1.0")
                .build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string().orEmpty()
                    val links = parseSimpleHtmlResults(html, maxPages - collected.size)
                    for (lnk in links) {
                        if (collected.size >= maxPages) break
                        val pageText = fetchReadablePage(lnk.url)
                        collected += if (pageText.length > 80) lnk.copy(snippet = pageText.take(800)) else lnk
                    }
                }
            }
        }

        for (src in collected) {
            memoryEngine.ingestText(botId, src.url, "${src.title}\n${src.snippet}")
        }

        val summary = buildString {
            appendLine("## DeepSearch: $query")
            if (collected.isEmpty()) {
                appendLine("No se encontraron fuentes accesibles en red.")
            } else {
                collected.forEachIndexed { idx, s ->
                    appendLine("${idx + 1}. **${s.title}** ([fuente](${s.url}))")
                    appendLine("   ${s.snippet}")
                }
            }
        }
        DeepSearchReport(query, subQueries, collected, summary)
    }

    private fun parseSimpleHtmlResults(html: String, limit: Int): List<SearchSource> {
        val anchorRegex = Regex("<a[^>]+href=\"(https?://[^\"]+)\"[^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val stripTags = Regex("<[^>]+>")
        return anchorRegex.findAll(html)
            .map { m ->
                val url = m.groupValues[1]
                val title = m.groupValues[2].replace(stripTags, " ").replace(Regex("\\s+"), " ").trim()
                SearchSource(title = title.ifBlank { url }, url = url, snippet = title)
            }
            .filter { it.title.length >= 6 && !it.url.contains("duckduckgo.com") }
            .take(limit)
            .toList()
    }

    private fun fetchReadablePage(url: String): String = runCatching {
        // Anti-SSRF: block private LAN, loopback, cloud metadata 169.254.169.254, and non-HTTPS links
        val allowLoopback = searchEndpoint.contains("localhost") || searchEndpoint.contains("127.0.0.1")
        NetworkSafetyGuard.validateUrl(
            rawUrl = url,
            allowHttp = allowLoopback,
            allowPrivateLan = false,
            allowLoopback = allowLoopback,
        ).getOrThrow()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) MobileBot/1.0")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use ""
            val ct = resp.header("Content-Type").orEmpty()
            if ("text/html" !in ct && "text/plain" !in ct && ct.isNotBlank()) return@use ""
            // Bounded read (max 256 KB) to prevent OOM DoS from giant web responses on 4 GB phones
            val body = readBoundedUtf8(resp.body?.byteStream(), maxBytes = 256 * 1024)
            BookRagEngine.stripHtmlTags(body)
        }
    }.getOrDefault("")

    private fun readBoundedUtf8(stream: java.io.InputStream?, maxBytes: Int): String {
        if (stream == null) return ""
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toString(Charsets.UTF_8.name())
    }
}

@Serializable
data class McpServerConfig(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val bearerToken: String = "",
    val enabled: Boolean = true,
)

interface McpServerPersistence {
    fun loadServers(): List<McpServerConfig>
    fun saveServers(servers: List<McpServerConfig>)
}

/**
 * Model Context Protocol (MCP) Streamable-HTTP JSON-RPC 2.0 Client that exposes remote/LAN
 * MCP server tools directly to `AgentOrchestrator` and `GbnfSchemaGenerator`.
 */
class McpHttpClient(
    private val serverUrl: String,
    private val authBearer: String? = null,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private var nextId = 1

    suspend fun listAsAgentTools(): List<AgentTool> = withContext(Dispatchers.IO) {
        val resp = rpc("tools/list", buildJsonObject {})
        val toolsArray = resp["result"]?.jsonObject?.get("tools")?.jsonArray ?: return@withContext emptyList()
        toolsArray.mapNotNull { elem ->
            val obj = elem.jsonObject
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val desc = obj["description"]?.jsonPrimitive?.content.orEmpty()
            val schema = obj["inputSchema"]?.jsonObject ?: buildJsonObject { put("type", "object"); putJsonObject("properties") {} }
            object : AgentTool {
                override val spec = AgentToolSpec(
                    name = "mcp_$name",
                    description = desc,
                    category = ToolCategory.EXTERNAL_SEND,
                    parametersSchema = schema,
                    keywords = listOf(name, "mcp"),
                    taintOutput = TaintOrigin.UNTRUSTED_MCP,
                )

                override suspend fun execute(args: JsonObject): ToolExecutionResult = withContext(Dispatchers.IO) {
                    runCatching {
                        val callResp = rpc("tools/call", buildJsonObject {
                            put("name", name)
                            put("arguments", args)
                        })
                        val content = callResp["result"]?.jsonObject?.get("content")?.toString() ?: callResp.toString()
                        ToolExecutionResult(spec.name, true, content, taint = TaintOrigin.UNTRUSTED_MCP)
                    }.getOrElse { err ->
                        ToolExecutionResult(spec.name, false, "MCP error: ${err.message}", taint = TaintOrigin.UNTRUSTED_MCP)
                    }
                }
            }
        }
    }

    private fun rpc(method: String, params: JsonObject): JsonObject {
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", nextId++)
            put("method", method)
            put("params", params)
        }.toString()

        val req = Request.Builder()
            .url(serverUrl)
            .header("Accept", "application/json, text/event-stream")
            .apply { if (!authBearer.isNullOrBlank()) header("Authorization", "Bearer $authBearer") }
            .post(payload.toRequestBody(jsonMedia))
            .build()

        http.newCall(req).execute().use { r ->
            val raw = r.body?.string().orEmpty()
            check(r.isSuccessful) { "MCP HTTP ${r.code}: $raw" }
            val payloadJson = if (raw.trimStart().startsWith("{")) {
                raw
            } else {
                // Support Streamable-HTTP text/event-stream `data: {...}` frames
                raw.lineSequence()
                    .filter { it.startsWith("data:") }
                    .map { it.removePrefix("data:").trim() }
                    .lastOrNull { it.startsWith("{") }
                    ?: error("Respuesta MCP SSE sin payload JSON")
            }
            return json.parseToJsonElement(payloadJson).jsonObject
        }
    }
}

@Serializable
data class SlidePage(
    val title: String,
    val bullets: List<String>,
)

/**
 * Zero-dependency OpenXML `.pptx` Slide Deck builder (Grok Bot 0.68 parity on low-RAM Android).
 */
object SlideDeckExporter {

    fun exportPptx(outputFile: File, deckTitle: String, slides: List<SlidePage>): File {
        outputFile.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(outputFile)).use { zip ->
            writeZipEntry(zip, "[Content_Types].xml", contentTypesXml(slides.size))
            writeZipEntry(zip, "_rels/.rels", rootRelsXml())
            writeZipEntry(zip, "ppt/presentation.xml", presentationXml(slides.size))
            writeZipEntry(zip, "ppt/_rels/presentation.xml.rels", presentationRelsXml(slides.size))
            slides.forEachIndexed { idx, slide ->
                val num = idx + 1
                writeZipEntry(zip, "ppt/slides/slide$num.xml", slideXml(slide))
                writeZipEntry(zip, "ppt/slides/_rels/slide$num.xml.rels", slideRelsXml())
            }
            writeZipEntry(zip, "docProps/core.xml", "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>${esc(deckTitle)}</dc:title></cp:coreProperties>")
        }
        return outputFile
    }

    private fun writeZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun contentTypesXml(slideCount: Int) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
        for (i in 1..slideCount) {
            append("""<Override PartName="/ppt/slides/slide$i.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
        }
        append("""</Types>""")
    }

    private fun rootRelsXml() =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/></Relationships>"""

    private fun presentationXml(slideCount: Int) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        append("""<p:sldIdLst>""")
        for (i in 1..slideCount) {
            append("""<p:sldId id="${255 + i}" r:id="rId$i"/>""")
        }
        append("""</p:sldIdLst><p:sldSz cx="9144000" cy="6858000" type="screen4x3"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""")
    }

    private fun presentationRelsXml(slideCount: Int) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..slideCount) {
            append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$i.xml"/>""")
        }
        append("""</Relationships>""")
    }

    private fun slideRelsXml() =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"/>"""

    private fun slideXml(slide: SlidePage) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">""")
        append("""<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>""")
        append("""<p:sp><p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr/><p:txBody><a:bodyPr/><a:lstStyle/>""")
        append("""<a:p><a:r><a:t>${esc(slide.title)}</a:t></a:r></a:p></p:txBody></p:sp>""")
        append("""<p:sp><p:nvSpPr><p:cNvPr id="3" name="Body"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr/><p:txBody><a:bodyPr/><a:lstStyle/>""")
        for (b in slide.bullets) {
            append("""<a:p><a:r><a:t>• ${esc(b)}</a:t></a:r></a:p>""")
        }
        append("""</p:txBody></p:sp></p:spTree></p:cSld></p:sld>""")
    }

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
