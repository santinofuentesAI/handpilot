package com.mobilebot.ecosystem

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class LanChatMessage(
    val role: String,
    val content: String,
)

@Serializable
data class LanStationStatus(
    val running: Boolean = false,
    val bindIp: String = "127.0.0.1",
    val port: Int = 8080,
    val authToken: String = "",
    val modelId: String = "handpilot-local",
    val restrictToLan: Boolean = true,
    val requestsServed: Int = 0,
    val blockedNonLanRequests: Int = 0,
    val lastClientIp: String = "",
    val statusText: String = "Estación Neural LAN detenida.",
    val recentLogs: List<String> = emptyList(),
) {
    val baseUrlV1: String get() = "http://$bindIp:$port/v1"
}

/**
 * Pure-JVM **Estación Neural LAN** — embedded OpenAI-compatible HTTP/1.1 API server
 * (`/health`, `/v1/models`, `/v1/chat/completions` with both JSON and SSE streaming)
 * protected by Bearer authentication and strict LAN-only IP filtering.
 */
class LanNeuralStationServer(
    private val inferenceHandler: suspend (
        modelId: String,
        messages: List<LanChatMessage>,
        temperature: Double,
        maxTokens: Int,
    ) -> String,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _status = MutableStateFlow(LanStationStatus(authToken = generateToken()))
    val status: StateFlow<LanStationStatus> = _status.asStateFlow()

    @Volatile
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var executor: ExecutorService? = null
    private val servedCounter = AtomicInteger(0)
    private val blockedCounter = AtomicInteger(0)

    fun start(
        port: Int = 8080,
        modelId: String = "handpilot-local",
        bindIpHint: String? = null,
        restrictToLan: Boolean = true,
        tokenOverride: String? = null,
    ): Result<LanStationStatus> = runCatching {
        stop()
        val token = tokenOverride?.takeIf { it.isNotBlank() } ?: _status.value.authToken.ifBlank { generateToken() }
        val ss = ServerSocket(port.coerceIn(0, 65535), 32, InetAddress.getByName("0.0.0.0"))
        val actualPort = ss.localPort
        val displayIp = bindIpHint?.takeIf { it.isNotBlank() } ?: detectLocalLanIp()
        val pool = Executors.newFixedThreadPool(4)
        serverSocket = ss
        executor = pool

        val initial = LanStationStatus(
            running = true,
            bindIp = displayIp,
            port = actualPort,
            authToken = token,
            modelId = modelId,
            restrictToLan = restrictToLan,
            requestsServed = servedCounter.get(),
            blockedNonLanRequests = blockedCounter.get(),
            statusText = "Activo en http://$displayIp:$actualPort/v1",
            recentLogs = listOf("Servidor OpenAI LAN iniciado en puerto $actualPort."),
        )
        _status.value = initial

        acceptThread = Thread({
            while (!ss.isClosed) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                pool.execute { handleClient(client) }
            }
        }, "handpilot-lan-server").apply {
            isDaemon = true
            start()
        }
        initial
    }.onFailure { err ->
        _status.value = _status.value.copy(
            running = false,
            statusText = "Error iniciando servidor LAN: ${err.message}",
        )
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { acceptThread?.interrupt() }
        acceptThread = null
        runCatching { executor?.shutdownNow() }
        executor = null
        _status.value = _status.value.copy(
            running = false,
            statusText = "Estación Neural LAN detenida.",
        )
    }

    fun regenerateToken(): String {
        val next = generateToken()
        _status.value = _status.value.copy(authToken = next)
        return next
    }

    fun updateActiveModel(modelId: String) {
        _status.value = _status.value.copy(modelId = modelId)
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 45_000
            val remoteIp = s.inetAddress.hostAddress ?: "unknown"
            val st = _status.value
            if (st.restrictToLan && !isPrivateOrLoopbackAddress(s.inetAddress)) {
                val b = blockedCounter.incrementAndGet()
                appendLog("BLOQUEADO IP externa: $remoteIp", blocked = b, clientIp = remoteIp)
                writeHttpResponse(
                    out = BufferedOutputStream(s.getOutputStream()),
                    statusCode = 403,
                    statusLabel = "Forbidden",
                    contentType = "application/json",
                    body = """{"error":{"message":"Acceso permitido únicamente desde red local (LAN/localhost).","type":"lan_only_policy"}}""",
                )
                return
            }

            val input = BufferedInputStream(s.getInputStream())
            val output = BufferedOutputStream(s.getOutputStream())
            val req = readHttpRequest(input) ?: return

            if (req.method.equals("OPTIONS", ignoreCase = true)) {
                writeHttpResponse(output, 204, "No Content", "text/plain", "")
                return
            }

            if (req.path == "/health" && req.method.equals("GET", ignoreCase = true)) {
                val payload = buildJsonObject {
                    put("status", "ok")
                    put("service", "HandPilot Estación Neural LAN")
                    put("model", st.modelId)
                    put("requests_served", servedCounter.get())
                }.toString()
                writeHttpResponse(output, 200, "OK", "application/json", payload)
                return
            }

            // Require Bearer auth on all /v1/* endpoints
            val authHeader = req.headers["authorization"].orEmpty().trim()
            val expectedHeader = "Bearer ${st.authToken}"
            val authOk = constantTimeEquals(authHeader, expectedHeader)
            if (!authOk) {
                appendLog("401 Unauthorized desde $remoteIp (${req.path})", clientIp = remoteIp)
                writeHttpResponse(
                    output,
                    401,
                    "Unauthorized",
                    "application/json",
                    """{"error":{"message":"Token Bearer inválido o faltante.","type":"invalid_api_key"}}""",
                )
                return
            }

            if (req.path == "/v1/models" && req.method.equals("GET", ignoreCase = true)) {
                val nowSec = System.currentTimeMillis() / 1000L
                val payload = buildJsonObject {
                    put("object", "list")
                    put(
                        "data",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("id", st.modelId)
                                    put("object", "model")
                                    put("created", nowSec)
                                    put("owned_by", "handpilot-ondevice")
                                },
                            )
                        },
                    )
                }.toString()
                writeHttpResponse(output, 200, "OK", "application/json", payload)
                return
            }

            if (req.path == "/v1/chat/completions" && req.method.equals("POST", ignoreCase = true)) {
                val parsedObj = runCatching { json.parseToJsonElement(req.body).jsonObject }.getOrNull()
                if (parsedObj == null) {
                    writeHttpResponse(
                        output,
                        400,
                        "Bad Request",
                        "application/json",
                        """{"error":{"message":"JSON inválido en /v1/chat/completions.","type":"invalid_request_error"}}""",
                    )
                    return
                }
                val reqModel = parsedObj["model"]?.jsonPrimitive?.content ?: st.modelId
                val temp = parsedObj["temperature"]?.jsonPrimitive?.doubleOrNull ?: 0.3
                val maxTokens = parsedObj["max_tokens"]?.jsonPrimitive?.intOrNull ?: 512
                val stream = parsedObj["stream"]?.jsonPrimitive?.content?.equals("true", ignoreCase = true) == true
                val msgs = parsedObj["messages"]?.jsonArray?.mapNotNull { el ->
                    val o = el.jsonObject
                    val role = o["role"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val content = o["content"]?.jsonPrimitive?.content ?: ""
                    LanChatMessage(role, content)
                }.orEmpty()
                if (msgs.isEmpty()) {
                    writeHttpResponse(
                        output,
                        400,
                        "Bad Request",
                        "application/json",
                        """{"error":{"message":"El arreglo 'messages' no puede estar vacío.","type":"invalid_request_error"}}""",
                    )
                    return
                }

                val completionText = runCatching {
                    runBlocking {
                        inferenceHandler(reqModel, msgs, temp, maxTokens)
                    }
                }.getOrElse { err ->
                    writeHttpResponse(
                        output,
                        500,
                        "Internal Server Error",
                        "application/json",
                        buildJsonObject {
                            put(
                                "error",
                                buildJsonObject {
                                    put("message", err.message ?: "Error interno de inferencia")
                                    put("type", "server_error")
                                },
                            )
                        }.toString(),
                    )
                    return
                }

                val count = servedCounter.incrementAndGet()
                appendLog("200 POST /v1/chat/completions ($remoteIp · ${completionText.length} chars)", served = count, clientIp = remoteIp)

                val completionId = "chatcmpl-hp-${System.currentTimeMillis()}"
                val created = System.currentTimeMillis() / 1000L
                val promptApproxTokens = (msgs.sumOf { it.content.length } / 4).coerceAtLeast(1)
                val compApproxTokens = (completionText.length / 4).coerceAtLeast(1)

                if (stream) {
                    writeSseCompletion(output, completionId, created, st.modelId, completionText)
                } else {
                    val body = buildJsonObject {
                        put("id", completionId)
                        put("object", "chat.completion")
                        put("created", created)
                        put("model", st.modelId)
                        put(
                            "choices",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("index", 0)
                                        put(
                                            "message",
                                            buildJsonObject {
                                                put("role", "assistant")
                                                put("content", completionText)
                                            },
                                        )
                                        put("finish_reason", "stop")
                                    },
                                )
                            },
                        )
                        put(
                            "usage",
                            buildJsonObject {
                                put("prompt_tokens", promptApproxTokens)
                                put("completion_tokens", compApproxTokens)
                                put("total_tokens", promptApproxTokens + compApproxTokens)
                            },
                        )
                    }.toString()
                    writeHttpResponse(output, 200, "OK", "application/json", body)
                }
                return
            }

            writeHttpResponse(
                output,
                404,
                "Not Found",
                "application/json",
                """{"error":{"message":"Endpoint no soportado. Usa GET /v1/models o POST /v1/chat/completions.","type":"not_found"}}""",
            )
        }
    }

    private fun appendLog(entry: String, served: Int? = null, blocked: Int? = null, clientIp: String? = null) {
        val cur = _status.value
        _status.value = cur.copy(
            requestsServed = served ?: cur.requestsServed,
            blockedNonLanRequests = blocked ?: cur.blockedNonLanRequests,
            lastClientIp = clientIp ?: cur.lastClientIp,
            recentLogs = (listOf(entry) + cur.recentLogs).take(12),
        )
    }

    private data class RawHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private fun readHttpRequest(input: BufferedInputStream): RawHttpRequest? {
        val headerBuf = ByteArrayOutputStream()
        var b0 = 0
        var b1 = 0
        var b2 = 0
        var b3 = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            headerBuf.write(b)
            if (headerBuf.size() > 65_536) return null
            b0 = b1
            b1 = b2
            b2 = b3
            b3 = b
            if ((b0 == '\r'.code && b1 == '\n'.code && b2 == '\r'.code && b3 == '\n'.code) ||
                (b2 == '\n'.code && b3 == '\n'.code)
            ) {
                break
            }
        }
        val rawHeader = headerBuf.toString(StandardCharsets.UTF_8.name())
        val lines = rawHeader.split("\r\n", "\n").filter { it.isNotBlank() }
        if (lines.isEmpty()) return null
        val firstParts = lines.first().split(' ')
        if (firstParts.size < 2) return null
        val method = firstParts[0].trim()
        val path = firstParts[1].substringBefore('?').trim()
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        val contentLength = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, 1_048_576)
        val bodyBytes = ByteArray(contentLength)
        var readTotal = 0
        while (readTotal < contentLength) {
            val r = input.read(bodyBytes, readTotal, contentLength - readTotal)
            if (r <= 0) break
            readTotal += r
        }
        val body = String(bodyBytes, 0, readTotal, StandardCharsets.UTF_8)
        return RawHttpRequest(method, path, headers, body)
    }

    private fun writeHttpResponse(
        out: BufferedOutputStream,
        statusCode: Int,
        statusLabel: String,
        contentType: String,
        body: String,
    ) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $statusCode $statusLabel\r\n")
            append("Content-Type: $contentType; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Authorization, Content-Type\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.UTF_8)
        out.write(header)
        if (bodyBytes.isNotEmpty()) out.write(bodyBytes)
        out.flush()
    }

    private fun writeSseCompletion(
        out: BufferedOutputStream,
        id: String,
        created: Long,
        model: String,
        fullText: String,
    ) {
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/event-stream; charset=utf-8\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.UTF_8)
        out.write(header)
        val chunkPayload = buildJsonObject {
            put("id", id)
            put("object", "chat.completion.chunk")
            put("created", created)
            put("model", model)
            put(
                "choices",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("index", 0)
                            put(
                                "delta",
                                buildJsonObject {
                                    put("role", "assistant")
                                    put("content", fullText)
                                },
                            )
                            put("finish_reason", "stop")
                        },
                    )
                },
            )
        }.toString()
        out.write("data: $chunkPayload\n\ndata: [DONE]\n\n".toByteArray(StandardCharsets.UTF_8))
        out.flush()
    }

    companion object {
        private val rng = SecureRandom()

        fun generateToken(): String {
            val bytes = ByteArray(16)
            rng.nextBytes(bytes)
            return "hp_lan_" + bytes.joinToString("") { "%02x".format(it) }
        }

        fun constantTimeEquals(a: String, b: String): Boolean {
            val ba = a.toByteArray(StandardCharsets.UTF_8)
            val bb = b.toByteArray(StandardCharsets.UTF_8)
            return MessageDigest.isEqual(ba, bb)
        }

        fun isPrivateOrLoopbackAddress(addr: InetAddress): Boolean {
            if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress) return true
            val bytes = addr.address
            if (bytes.size == 4) {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                if (b0 == 127 || b0 == 10) return true
                if (b0 == 192 && b1 == 168) return true
                if (b0 == 172 && b1 in 16..31) return true
            }
            return false
        }

        fun detectLocalLanIp(): String {
            return runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .firstOrNull { !it.isLoopbackAddress && it.address.size == 4 && isPrivateOrLoopbackAddress(it) }
                    ?.hostAddress
            }.getOrNull() ?: "127.0.0.1"
        }

        fun testLoopback(
            port: Int,
            token: String,
            prompt: String = "Di hola en una frase breve",
            modelId: String = "handpilot-local",
        ): Result<String> = runCatching {
            val url = java.net.URI("http://127.0.0.1:$port/v1/chat/completions").toURL()
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
            }
            val body = Json.encodeToString(
                JsonObject(
                    mapOf(
                        "model" to JsonPrimitive(modelId),
                        "messages" to JsonArray(
                            listOf(
                                JsonObject(
                                    mapOf(
                                        "role" to JsonPrimitive("user"),
                                        "content" to JsonPrimitive(prompt),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            )
            conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.readText().orEmpty()
            require(code in 200..299) { "HTTP $code: $resp" }
            val obj = Json.parseToJsonElement(resp).jsonObject
            obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
                ?: resp
        }
    }
}
