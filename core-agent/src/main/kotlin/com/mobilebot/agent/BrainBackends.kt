package com.mobilebot.agent

import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.HeavySlotType
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelSlotOrchestrator
import com.mobilebot.runtime.NativeModelHandle
import com.mobilebot.selfimprove.ModelCalibrator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
enum class BrainMode {
    LOCAL_ONLY,
    API_ONLY,
    HYBRID_SMART,
}

@Serializable
enum class ApiProviderKind {
    OPENAI_COMPATIBLE,
    ANTHROPIC,
    GOOGLE_GEMINI,
    OLLAMA_LAN,
}

@Serializable
data class BotBrainConfig(
    val mode: BrainMode = BrainMode.HYBRID_SMART,
    val localModelId: String = "qwen3-0.6b-q4km",
    val apiProvider: ApiProviderKind = ApiProviderKind.OPENAI_COMPATIBLE,
    val apiBaseUrl: String = "https://api.openai.com/v1",
    val apiModel: String = "gpt-4o-mini",
    val apiKey: String = "",
    val temperature: Double = 0.35,
    val maxTokens: Int = 1024,
    val criticalCouncilMode: Boolean = false,
)

@Serializable
data class ChatTurnMessage(
    val role: String, // "system" | "user" | "assistant" | "tool"
    val content: String,
    val imagePaths: List<String> = emptyList(),
)

data class LlmRequest(
    val messages: List<ChatTurnMessage>,
    val tools: List<AgentToolSpec>,
    val gbnfGrammar: String? = null,
    val temperature: Double = 0.35,
    val maxTokens: Int = 1024,
    val taskCategory: String = "general",
    val enableThinking: Boolean = false,
) {
    val hasImages: Boolean get() = messages.any { it.imagePaths.isNotEmpty() }
}

sealed interface LlmStreamEvent {
    data class TokenDelta(val text: String) : LlmStreamEvent
    data class Completed(
        val fullText: String,
        val parsedToolCall: ParsedToolCall? = null,
        val tokensPerSec: Double = 0.0,
        val usedBackend: String,
    ) : LlmStreamEvent
    data class Failed(val error: Throwable) : LlmStreamEvent
}

@Serializable
data class ParsedToolCall(
    val name: String,
    val arguments: JsonObject,
)

interface LocalLlamaBridge : NativeModelHandle {
    fun generateTokens(
        prompt: String,
        gbnfGrammar: String?,
        maxTokens: Int,
        temperature: Float,
        onToken: (String) -> Unit,
    ): String
}

interface LocalVisionBridge : NativeModelHandle {
    fun describeImage(
        prompt: String,
        imagePath: String,
        maxTokens: Int,
        temperature: Float,
    ): String
}

interface LlmBackend {
    val backendName: String
    fun streamCompletion(request: LlmRequest, config: BotBrainConfig): Flow<LlmStreamEvent>
}

object ToolCallParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val TAG_REGEX = Regex("<tool_call>\\s*(\\{.*?\\})\\s*</tool_call>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val FENCED_JSON_REGEX = Regex("```(?:json)?\\s*(\\{.*?\\})\\s*```", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    fun extract(text: String): ParsedToolCall? {
        // 1. Exact <tool_call>{...}</tool_call>
        TAG_REGEX.find(text)?.let { m ->
            parsePayload(m.groupValues[1])?.let { return it }
        }
        // 2. Unclosed <tool_call>{... (common when small 0.6B-1.7B GGUF models omit the closing tag)
        val openIdx = text.indexOf("<tool_call>", ignoreCase = true)
        if (openIdx >= 0) {
            extractBalancedJsonObject(text, openIdx + "<tool_call>".length)?.let { rawObj ->
                parsePayload(rawObj)?.let { return it }
            }
        }
        // 3. Fenced ```json {"name":..., "arguments":...} ``` emitted by small models
        FENCED_JSON_REGEX.find(text)?.let { m ->
            parsePayload(m.groupValues[1])?.let { return it }
        }
        // 4. Bare JSON tool payload when the entire reply is a single JSON object with "name"
        val trimmed = text.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}") && "\"name\"" in trimmed) {
            parsePayload(trimmed)?.let { return it }
        }
        return null
    }

    private fun parsePayload(rawJson: String): ParsedToolCall? = runCatching {
        val obj = json.parseToJsonElement(rawJson.trim()).jsonObject
        val name = obj["name"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val argsElem = obj["arguments"] ?: obj["args"] ?: obj["parameters"]
        val args = when (argsElem) {
            is JsonObject -> argsElem
            is JsonPrimitive -> runCatching { json.parseToJsonElement(argsElem.content).jsonObject }.getOrDefault(JsonObject(emptyMap()))
            else -> JsonObject(emptyMap())
        }
        ParsedToolCall(name, args)
    }.getOrNull()

    private fun extractBalancedJsonObject(text: String, startOffset: Int): String? {
        val braceStart = text.indexOf('{', startOffset)
        if (braceStart < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in braceStart until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return text.substring(braceStart, i + 1)
                    }
                }
            }
        }
        return null
    }
}

/**
 * Runs local `llama.cpp` inference inside [ModelSlotOrchestrator] with GBNF grammar enforcement.
 */
class LocalSlotLlmBackend(
    private val orchestrator: ModelSlotOrchestrator,
    private val catalog: List<LocalModelSpec> = ModelCatalog.defaultModels,
    private val ocrExtractor: OcrExtractor? = null,
    private val catalogProvider: (() -> List<LocalModelSpec>)? = null,
) : LlmBackend {
    override val backendName: String = "local_llama_cpp"

    private fun sanitizeOcrText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.lines()
            .map { it.trim() }
            .filter { line ->
                if (line.length < 3) return@filter false
                val alnum = line.count { it.isLetterOrDigit() }
                val ratio = alnum.toFloat() / line.length.toFloat()
                if (ratio < 0.58f) return@filter false
                val tokens = line.split(Regex("\\s+")).filter { it.isNotBlank() }
                val singleLetterCount = tokens.count { it.length == 1 && !it[0].isDigit() }
                if (tokens.size >= 4 && singleLetterCount.toFloat() / tokens.size.toFloat() >= 0.5f) {
                    return@filter false
                }
                true
            }
            .joinToString("\n")
            .trim()
    }

    override fun streamCompletion(request: LlmRequest, config: BotBrainConfig): Flow<LlmStreamEvent> = channelFlow {
        val activeCatalog = catalogProvider?.invoke() ?: catalog
        val lastImageMsg = request.messages.lastOrNull { it.imagePaths.isNotEmpty() }
        val activeImagePath = lastImageMsg?.imagePaths?.lastOrNull()

        if (activeImagePath != null) {
            val vlmSpec = activeCatalog.firstOrNull { it.slotType == HeavySlotType.VISION_VLM }
                ?: ModelCatalog.recommendedVisionModel()
            val started = System.nanoTime()
            val rawOcr = ocrExtractor?.extractText(File(activeImagePath))?.getOrNull().orEmpty()
            val ocrText = sanitizeOcrText(rawOcr)
            val combinedPrompt = buildString {
                append(request.messages.lastOrNull()?.content.orEmpty())
                if (ocrText.isNotBlank()) {
                    append("\n[Texto OCR detectado en la imagen]:\n").append(ocrText.take(1800))
                }
            }
            val result = orchestrator.withSlot(HeavySlotType.VISION_VLM, vlmSpec) { handle ->
                val vlm = handle as? LocalVisionBridge
                    ?: error("Loaded handle ${handle.modelId} does not implement LocalVisionBridge")
                vlm.describeImage(
                    prompt = combinedPrompt,
                    imagePath = activeImagePath,
                    maxTokens = request.maxTokens,
                    temperature = config.temperature.toFloat(),
                )
            }
            result.fold(
                onSuccess = { fullText ->
                    val elapsedSec = ((System.nanoTime() - started) / 1_000_000_000.0).coerceAtLeast(0.01)
                    send(LlmStreamEvent.TokenDelta(fullText))
                    send(
                        LlmStreamEvent.Completed(
                            fullText = fullText,
                            parsedToolCall = ToolCallParser.extract(fullText),
                            tokensPerSec = (fullText.length / 4.0) / elapsedSec,
                            usedBackend = "local_smolvlm:${vlmSpec.id}",
                        )
                    )
                },
                onFailure = { err -> send(LlmStreamEvent.Failed(err)) },
            )
            return@channelFlow
        }

        val spec = activeCatalog.firstOrNull { it.id == config.localModelId }
            ?: ModelCatalog.recommendedTextModel(com.mobilebot.runtime.DeviceTier.TIER_ULTRA_LITE)
        val isTinySlm = listOf("0.6b", "0.8b", "350m", "500m", "1b").any { it in spec.id.lowercase() }
        val effectiveTemp = if (isTinySlm && config.temperature <= 0.45) {
            val lastUserMsg = request.messages.lastOrNull()?.content.orEmpty()
            when {
                request.tools.isNotEmpty() || "HECHOS VERIFICADOS" in lastUserMsg || "[" in lastUserMsg -> 0.05f
                request.enableThinking -> 0.06f
                else -> 0.08f
            }
        } else {
            config.temperature.toFloat()
        }

        val prompt = buildPromptForModel(spec.id, request.messages, request.tools, request.enableThinking)
        val started = System.nanoTime()
        var tokenCount = 0
        var streamedAny = false

        val result = orchestrator.withSlot(HeavySlotType.TEXT_LLM, spec) { handle ->
            val llama = handle as? LocalLlamaBridge
                ?: error("Loaded handle ${handle.modelId} does not implement LocalLlamaBridge")
            llama.generateTokens(
                prompt = prompt,
                gbnfGrammar = request.gbnfGrammar,
                maxTokens = request.maxTokens.coerceIn(128, 1024),
                temperature = effectiveTemp,
            ) { token ->
                tokenCount++
                if (token.isNotEmpty()) {
                    streamedAny = true
                    trySend(LlmStreamEvent.TokenDelta(token))
                }
            }
        }

        result.fold(
            onSuccess = { fullText ->
                val elapsedSec = ((System.nanoTime() - started) / 1_000_000_000.0).coerceAtLeast(0.01)
                if (!streamedAny && fullText.isNotEmpty()) {
                    send(LlmStreamEvent.TokenDelta(fullText))
                }
                send(
                    LlmStreamEvent.Completed(
                        fullText = fullText,
                        parsedToolCall = ToolCallParser.extract(fullText),
                        tokensPerSec = tokenCount / elapsedSec,
                        usedBackend = "$backendName:${spec.id}",
                    )
                )
            },
            onFailure = { err -> send(LlmStreamEvent.Failed(err)) },
        )
    }.flowOn(Dispatchers.Default)

    private fun buildPromptForModel(
        modelId: String,
        messages: List<ChatTurnMessage>,
        tools: List<AgentToolSpec>,
        enableThinking: Boolean = false,
    ): String {
        val lower = modelId.lowercase()
        if (lower.startsWith("gemma")) {
            return buildGemmaPrompt(messages, tools)
        }
        if (lower.startsWith("llama-3")) {
            return buildLlama3Prompt(messages, tools)
        }
        val chatMl = buildChatMlPrompt(messages, tools)
        // Enable native <think>...</think> reasoning when requested for tool-free deep thinking turns;
        // otherwise skip empty reasoning chains on Qwen3/Qwen3.5/Bonsai so GBNF tool calls & web synthesis stay fast.
        return if (lower.startsWith("qwen3") || "bonsai" in lower) {
            if (enableThinking && tools.isEmpty()) chatMl else "${chatMl}<think>\n\n</think>\n"
        } else {
            chatMl
        }
    }

    private fun buildLlama3Prompt(messages: List<ChatTurnMessage>, tools: List<AgentToolSpec>): String = buildString {
        append("<|begin_of_text|>")
        for (msg in messages) {
            append("<|start_header_id|>").append(msg.role).append("<|end_header_id|>\n\n")
            if (msg.role == "system" && tools.isNotEmpty()) {
                append(msg.content).append("\n\nHerramientas (<tool_call>{\"name\":...,\"arguments\":{...}}</tool_call>):\n")
                for (t in tools) {
                    append(formatCompactToolLine(t)).append('\n')
                }
            } else {
                append(msg.content)
            }
            append("<|eot_id|>")
        }
        append("<|start_header_id|>assistant<|end_header_id|>\n\n")
    }

    private fun formatCompactToolLine(t: AgentToolSpec): String {
        val props = t.parametersSchema["properties"] as? JsonObject
        val argList = props?.keys?.take(6)?.joinToString(", ").orEmpty()
        return if (argList.isNotEmpty()) {
            "- ${t.name}: ${t.description} (args: $argList)"
        } else {
            "- ${t.name}: ${t.description}"
        }
    }

    private fun buildGemmaPrompt(messages: List<ChatTurnMessage>, tools: List<AgentToolSpec>): String = buildString {
        val systemText = buildString {
            messages.filter { it.role == "system" }.forEach { appendLine(it.content) }
            if (tools.isNotEmpty()) {
                appendLine("\nHerramientas (<tool_call>{\"name\":...,\"arguments\":{...}}</tool_call>):")
                for (t in tools) {
                    appendLine(formatCompactToolLine(t))
                }
            }
        }.trim()
        var injectedSystem = false
        for (msg in messages) {
            if (msg.role == "system") continue
            val role = if (msg.role == "assistant") "model" else "user"
            append("<start_of_turn>").append(role).append('\n')
            if (!injectedSystem && role == "user" && systemText.isNotEmpty()) {
                append(systemText).append("\n\n")
                injectedSystem = true
            }
            append(msg.content).append("<end_of_turn>\n")
        }
        append("<start_of_turn>model\n")
    }

    private fun buildChatMlPrompt(messages: List<ChatTurnMessage>, tools: List<AgentToolSpec>): String = buildString {
        for (msg in messages) {
            append("<|im_start|>").append(msg.role).append('\n')
            if (msg.role == "system" && tools.isNotEmpty()) {
                append(msg.content).append("\n\nHerramientas (<tool_call>{\"name\":...,\"arguments\":{...}}</tool_call>):\n")
                for (t in tools) {
                    append(formatCompactToolLine(t)).append('\n')
                }
            } else {
                append(msg.content)
            }
            append("<|im_end|>\n")
        }
        append("<|im_start|>assistant\n")
    }
}

/**
 * Unified HTTP API client supporting OpenAI-compatible (OpenRouter/Ollama LAN),
 * Anthropic Messages, and Google Gemini endpoints.
 */
class HttpApiLlmBackend(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build(),
) : LlmBackend {
    override val backendName: String = "remote_api"
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    override fun streamCompletion(request: LlmRequest, config: BotBrainConfig): Flow<LlmStreamEvent> = flow {
        if (config.apiKey.isBlank() && config.apiProvider != ApiProviderKind.OLLAMA_LAN) {
            emit(LlmStreamEvent.Failed(IllegalStateException("Falta API key para ${config.apiProvider}")))
            return@flow
        }

        val started = System.nanoTime()
        val reply = runCatching {
            when (config.apiProvider) {
                ApiProviderKind.OPENAI_COMPATIBLE,
                ApiProviderKind.OLLAMA_LAN -> callOpenAiCompatible(request, config)
                ApiProviderKind.ANTHROPIC -> callAnthropic(request, config)
                ApiProviderKind.GOOGLE_GEMINI -> callGemini(request, config)
            }
        }

        reply.fold(
            onSuccess = { (text, parsedTool) ->
                val sec = ((System.nanoTime() - started) / 1_000_000_000.0).coerceAtLeast(0.01)
                emit(LlmStreamEvent.TokenDelta(text))
                emit(
                    LlmStreamEvent.Completed(
                        fullText = text,
                        parsedToolCall = parsedTool ?: ToolCallParser.extract(text),
                        tokensPerSec = (text.length / 4.0) / sec,
                        usedBackend = "${config.apiProvider.name}:${config.apiModel}",
                    )
                )
            },
            onFailure = { emit(LlmStreamEvent.Failed(it)) },
        )
    }.flowOn(Dispatchers.IO)

    private fun callOpenAiCompatible(request: LlmRequest, config: BotBrainConfig): Pair<String, ParsedToolCall?> {
        val baseUrl = config.apiBaseUrl.trimEnd('/')
        val bodyObj = buildJsonObject {
            put("model", config.apiModel)
            put("temperature", config.temperature)
            put("max_tokens", config.maxTokens)
            put("messages", buildJsonArray {
                for (m in request.messages) {
                    add(buildJsonObject {
                        put("role", if (m.role == "tool") "user" else m.role)
                        val encoded = m.imagePaths.mapNotNull { ImagePayloadEncoder.encodeForMultimodalApi(File(it)) }
                        if (encoded.isEmpty()) {
                            put("content", m.content)
                        } else {
                            put("content", buildJsonArray {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", m.content)
                                })
                                for (img in encoded) {
                                    add(buildJsonObject {
                                        put("type", "image_url")
                                        put("image_url", buildJsonObject {
                                            put("url", "data:${img.mimeType};base64,${img.base64Data}")
                                        })
                                    })
                                }
                            })
                        }
                    })
                }
            })
            if (request.tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    for (t in request.tools) {
                        add(buildJsonObject {
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", t.name)
                                put("description", t.description)
                                put("parameters", t.parametersSchema)
                            })
                        })
                    }
                })
            }
        }

        val reqBuilder = Request.Builder()
            .url("$baseUrl/chat/completions")
            .post(bodyObj.toString().toRequestBody(jsonMedia))
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.apiKey}")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            check(resp.isSuccessful) { "API HTTP ${resp.code}: $raw" }
            val root = json.parseToJsonElement(raw).jsonObject
            val msg = root["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject
            val content = msg["content"]?.let { if (it is JsonPrimitive) it.content else "" }.orEmpty()
            val toolCalls = msg["tool_calls"] as? JsonArray
            val parsedTool = toolCalls?.firstOrNull()?.jsonObject?.let { tc ->
                val fn = tc["function"]!!.jsonObject
                val name = fn["name"]!!.jsonPrimitive.content
                val argStr = fn["arguments"]!!.jsonPrimitive.content
                val argsObj = json.parseToJsonElement(argStr).jsonObject
                ParsedToolCall(name, argsObj)
            }
            return content to parsedTool
        }
    }

    private fun callAnthropic(request: LlmRequest, config: BotBrainConfig): Pair<String, ParsedToolCall?> {
        val baseUrl = config.apiBaseUrl.trimEnd('/')
        val systemText = request.messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        val nonSystem = request.messages.filter { it.role != "system" }
        val bodyObj = buildJsonObject {
            put("model", config.apiModel)
            put("max_tokens", config.maxTokens)
            if (systemText.isNotBlank()) put("system", systemText)
            put("messages", buildJsonArray {
                for (m in nonSystem) {
                    add(buildJsonObject {
                        put("role", if (m.role == "assistant") "assistant" else "user")
                        val encoded = m.imagePaths.mapNotNull { ImagePayloadEncoder.encodeForMultimodalApi(File(it)) }
                        if (encoded.isEmpty()) {
                            put("content", m.content)
                        } else {
                            put("content", buildJsonArray {
                                for (img in encoded) {
                                    add(buildJsonObject {
                                        put("type", "image")
                                        put("source", buildJsonObject {
                                            put("type", "base64")
                                            put("media_type", img.mimeType)
                                            put("data", img.base64Data)
                                        })
                                    })
                                }
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", m.content)
                                })
                            })
                        }
                    })
                }
            })
            if (request.tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    for (t in request.tools) {
                        add(buildJsonObject {
                            put("name", t.name)
                            put("description", t.description)
                            put("input_schema", t.parametersSchema)
                        })
                    }
                })
            }
        }
        val req = Request.Builder()
            .url("$baseUrl/messages")
            .header("x-api-key", config.apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(bodyObj.toString().toRequestBody(jsonMedia))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            check(resp.isSuccessful) { "Anthropic HTTP ${resp.code}: $raw" }
            val root = json.parseToJsonElement(raw).jsonObject
            val blocks = root["content"]!!.jsonArray
            var text = ""
            var parsedTool: ParsedToolCall? = null
            for (b in blocks) {
                val obj = b.jsonObject
                when (obj["type"]?.jsonPrimitive?.content) {
                    "text" -> text += obj["text"]?.jsonPrimitive?.content.orEmpty()
                    "tool_use" -> if (parsedTool == null) {
                        parsedTool = ParsedToolCall(
                            name = obj["name"]!!.jsonPrimitive.content,
                            arguments = obj["input"]?.jsonObject ?: JsonObject(emptyMap()),
                        )
                    }
                }
            }
            return text to parsedTool
        }
    }

    private fun callGemini(request: LlmRequest, config: BotBrainConfig): Pair<String, ParsedToolCall?> {
        val baseUrl = config.apiBaseUrl.trimEnd('/')
        val bodyObj = buildJsonObject {
            put("contents", buildJsonArray {
                for (m in request.messages.filter { it.role != "system" }) {
                    add(buildJsonObject {
                        put("role", if (m.role == "assistant") "model" else "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", m.content) })
                            for (p in m.imagePaths) {
                                ImagePayloadEncoder.encodeForMultimodalApi(File(p))?.let { img ->
                                    add(buildJsonObject {
                                        put("inlineData", buildJsonObject {
                                            put("mimeType", img.mimeType)
                                            put("data", img.base64Data)
                                        })
                                    })
                                }
                            }
                        })
                    })
                }
            })
        }
        val req = Request.Builder()
            .url("$baseUrl/models/${config.apiModel}:generateContent?key=${config.apiKey}")
            .post(bodyObj.toString().toRequestBody(jsonMedia))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            check(resp.isSuccessful) { "Gemini HTTP ${resp.code}: $raw" }
            val root = json.parseToJsonElement(raw).jsonObject
            val text = root["candidates"]!!.jsonArray[0].jsonObject["content"]!!.jsonObject["parts"]!!.jsonArray[0]
                .jsonObject["text"]?.jsonPrimitive?.content.orEmpty()
            return text to null
        }
    }
}

/**
 * Selects local on-device vs remote API execution dynamically based on [BotBrainConfig],
 * device RAM constraints, and [ModelCalibrator] self-improvement reliability metrics.
 */
class HybridBrainRouter(
    private val localBackend: LlmBackend,
    private val apiBackend: LlmBackend,
    private val profiler: DeviceProfiler,
    private val calibrator: ModelCalibrator,
) {
    fun chooseBackend(config: BotBrainConfig, taskCategory: String, promptCharCount: Int): LlmBackend {
        val profile = profiler.snapshotProfile()
        return when (config.mode) {
            BrainMode.LOCAL_ONLY -> localBackend
            BrainMode.API_ONLY -> apiBackend
            BrainMode.HYBRID_SMART -> {
                val hasApi = config.apiKey.isNotBlank() || config.apiProvider == ApiProviderKind.OLLAMA_LAN
                if (!hasApi) return localBackend
                val maxLocalChars = profile.constraints.defaultContextTokens * 3
                val escalated = calibrator.shouldEscalate(config.localModelId, taskCategory)
                if (escalated || promptCharCount > maxLocalChars) apiBackend else localBackend
            }
        }
    }
}
