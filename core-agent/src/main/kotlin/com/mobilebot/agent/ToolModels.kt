package com.mobilebot.agent

import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class ToolExecutionResult(
    val toolName: String,
    val success: Boolean,
    val output: String,
    val taint: TaintOrigin = TaintOrigin.BOT_INTERNAL,
    val artifactsProduced: List<String> = emptyList(),
)

data class AgentToolSpec(
    val name: String,
    val description: String,
    val category: ToolCategory,
    val parametersSchema: JsonObject,
    val keywords: List<String> = emptyList(),
    val taintOutput: TaintOrigin = TaintOrigin.BOT_INTERNAL,
)

interface AgentTool {
    val spec: AgentToolSpec
    suspend fun execute(args: JsonObject): ToolExecutionResult
}

/**
 * Selects only the top-K relevant tools for the current prompt so tiny 0.6B-1.7B SLMs
 * never waste context window tokens or suffer tool-selection confusion.
 */
class ToolFilter {
    fun selectTopTools(
        userPrompt: String,
        allTools: List<AgentTool>,
        allowedToolNames: Set<String>?,
        maxTools: Int = 5,
    ): List<AgentTool> {
        val eligible = if (allowedToolNames == null) allTools else allTools.filter { it.spec.name in allowedToolNames }
        if (eligible.size <= maxTools) return eligible

        val queryTokens = tokenize(userPrompt)
        val scored = eligible
            .map { tool ->
                val haystack = buildString {
                    append(tool.spec.name.replace('_', ' ')).append(' ')
                    append(tool.spec.description).append(' ')
                    append(tool.spec.keywords.joinToString(" "))
                }
                val docTokens = tokenize(haystack)
                val overlap = queryTokens.count { q -> docTokens.any { d -> d.startsWith(q) || q.startsWith(d) } }
                val exactNameBoost = if (tool.spec.name.lowercase() in userPrompt.lowercase()) 4 else 0
                val calcBoost = if (tool.spec.name == "code_calc" && looksLikeComputeOrVerify(userPrompt)) 6 else 0
                val imgBoost = if (tool.spec.name == "generate_image" && looksLikeImageGen(userPrompt)) 7 else 0
                val reminderBoost = if (tool.spec.name == "create_reminder" && looksLikeReminder(userPrompt)) 8 else 0
                val urlSafetyBoost = if (tool.spec.name == "check_url_safety" && looksLikeUrlSafetyCheck(userPrompt)) 8 else 0
                val slidesBoost = if (tool.spec.name == "export_slides_pdf" && looksLikeSlidesRequest(userPrompt)) 8 else 0
                val workspaceBoost = if (tool.spec.name.startsWith("workspace_") && looksLikeWorkspaceNote(userPrompt)) 5 else 0
                val calendarBoost = if (tool.spec.name == "read_calendar_events" && looksLikeCalendarRequest(userPrompt)) 8 else 0
                val notifBoost = if (tool.spec.name == "read_recent_notifications" && looksLikeNotificationsRequest(userPrompt)) 8 else 0
                val memoryBoost = if (tool.spec.name in setOf("save_personal_memory", "recall_personal_memory", "forget_personal_memory") && looksLikePersonalMemoryRequest(userPrompt)) 8 else 0
                val calAddBoost = if (tool.spec.name == "add_calendar_event" && looksLikeCalendarAddRequest(userPrompt)) 8 else 0
                val replyBoost = if (tool.spec.name == "reply_notification" && looksLikeReplyNotificationRequest(userPrompt)) 8 else 0
                tool to (overlap + exactNameBoost + calcBoost + imgBoost + reminderBoost + urlSafetyBoost + slidesBoost + workspaceBoost + calendarBoost + notifBoost + memoryBoost + calAddBoost + replyBoost)
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(maxTools)
            .map { it.first }
        return scored
    }

    /**
     * Extracts the subject when the user explicitly asks to generate/draw an image so
     * [AgentOrchestrator] can jump straight into diffusion without wasting 10–30s loading the LLM first.
     */
    fun extractDirectImagePrompt(userPrompt: String): String? {
        val trimmed = userPrompt.trim()
        if (trimmed.length < 6 || trimmed.length > 260) return null
        val lower = trimmed.lowercase()
        if (listOf("ocr", "analiza", "qué hay", "que hay", "describe", "explica", "cómo ", "como ").any { it in lower }) {
            return null
        }
        val explicitPrefixes = listOf(
            Regex("^(?:por favor\\s+)?(?:genera|crea|hazme|haz)\\s+(?:una\\s+)?imagen\\s+(?:de\\s+|sobre\\s+|con\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:por favor\\s+)?(?:dibuja|dibújame|dibujame|ilustra)\\s+(?:un\\s+|una\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:por favor\\s+)?(?:diseña|disena)\\s+(?:un\\s+)?logo\\s+(?:de\\s+|para\\s+)?(.+)$", RegexOption.IGNORE_CASE),
        )
        for (rx in explicitPrefixes) {
            val m = rx.find(trimmed) ?: continue
            val subject = m.groupValues.getOrNull(1)?.trim().orEmpty()
            if (subject.length >= 2) {
                return if ("logo" in lower) "logo minimalista de $subject" else subject
            }
        }
        return null
    }

    private fun looksLikeComputeOrVerify(prompt: String): Boolean {
        val lower = prompt.lowercase()
        if (Regex("[0-9]+\\s*[+\\-*/^%()]").containsMatchIn(prompt)) return true
        if (Regex("\\b\\d+(?:[.,]\\d+)?\\s*(?:km|m|cm|mm|mi|millas|kg|g|lb|lbs|oz|l|ml|c|f|°c|°f|horas?|min(?:utos?)?|seg(?:undos?)?|tb|gb|mb|kb)\\s+(?:a|en|to)\\s+", RegexOption.IGNORE_CASE).containsMatchIn(prompt)) return true
        if (lower.startsWith("js:") || "json" in lower) return true
        val cues = listOf(
            "calcula", "cuanto", "cuánto", "porcentaje", "descuento", "propina", "iva",
            "dividir", "repartir", "entre", "regla de 3", "cuestan", "préstamo", "prestamo",
            "cuota", "ahorro", "imc", "primo", "verifica", "convierte", "promedio", "media",
            "mediana", "suma", "raíz", "raiz", "por ", "elevado", "edad", "nac",
            "contraseña", "contrasena", "password", "pin ", "aleatorio", "dado", "moneda",
            "margen", "ganancia", "interés compuesto", "interes compuesto", "días faltan",
            "dias faltan", "días entre", "dias entre", "qué fecha será", "que fecha sera",
            "menos ", "más ", "mas ",
        )
        return cues.any { it in lower }
    }

    private fun looksLikeReminder(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf("recuérdame", "recuerdame", "recordatorio", "alarma", "avísame", "avisame", "programa un aviso")
        return cues.any { it in lower }
    }

    private fun looksLikeUrlSafetyCheck(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val hasUrl = "http://" in lower || "https://" in lower || "www." in lower
        val cues = listOf("seguro", "segura", "revisa", "phishing", "enlace", "link", "url", "peligroso", "confiable", "audita")
        return hasUrl && cues.any { it in lower }
    }

    private fun looksLikeSlidesRequest(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf("presentación", "presentacion", "diapositivas", "slides", "crea un pdf", "genera un pdf", "hazme un pdf")
        return cues.any { it in lower }
    }

    private fun looksLikeWorkspaceNote(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf("nota", "notas", "archivo", "archivos", "carpeta", "workspace", "guarda ", "anota ", "lee ")
        return cues.any { it in lower }
    }

    private fun looksLikeCalendarRequest(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf("calendario", "agenda", "eventos", "citas", "reuniones de hoy", "qué tengo hoy", "que tengo hoy", "próximos eventos", "proximos eventos")
        return cues.any { it in lower }
    }

    private fun looksLikeNotificationsRequest(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf("notificaciones", "notificación", "notificacion", "mensajes recientes", "whatsapp", "telegram", "qué me escribieron", "que me escribieron")
        return cues.any { it in lower }
    }

    private fun looksLikePersonalMemoryRequest(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf(
            "recuerda que", "guarda en mi memoria", "anota en mi memoria",
            "qué recuerdas", "que recuerdas", "mis recuerdos", "busca en mi memoria",
            "olvida que", "olvida lo de", "borra de mi memoria", "cuándo vence", "cuando vence",
        )
        return cues.any { it in lower }
    }

    private fun looksLikeCalendarAddRequest(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf("agrega al calendario", "añade al calendario", "agenda una cita", "agenda una reunión", "crea un evento", "pon en mi calendario", "agregar evento")
        return cues.any { it in lower }
    }

    private fun looksLikeReplyNotificationRequest(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf("respóndele a", "respondele a", "contéstale a", "contestale a", "dile a ", "manda mensaje a")
        return cues.any { it in lower }
    }

    private fun looksLikeImageGen(prompt: String): Boolean {
        val lower = prompt.lowercase()
        if ("ocr" in lower || "analiza" in lower || "qué hay" in lower || "que hay" in lower) return false
        val cues = listOf(
            "genera una imagen", "genera imagen", "crea una imagen", "crea imagen",
            "haz una imagen", "hazme una imagen", "dibuja", "ilustra", "diseña un logo",
            "logo de", "retrato de", "paisaje de", "imagen de",
        )
        return cues.any { it in lower }
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9áéíóúñ]+"))
            .filter { it.length >= 2 }
            .toSet()
}

/**
 * Compiles filtered [AgentToolSpec] definitions into a `llama.cpp` GBNF grammar
 * that guarantees syntactically valid `<tool_call>{"name":...,"arguments":{...}}</tool_call>`
 * or plain text output on small quantized SLMs.
 */
object GbnfSchemaGenerator {
    fun generateToolOrTextGrammar(tools: List<AgentToolSpec>): String {
        if (tools.isEmpty()) {
            return """
                root ::= text-reply
                text-reply ::= [^\x00]+
            """.trimIndent()
        }

        return buildString {
            appendLine("root ::= tool-call | text-reply")
            appendLine("""text-reply ::= [^<] [^\x00]*""")
            append("tool-call ::= \"<tool_call>\" ws (")
            append(tools.indices.joinToString(" | ") { "call-$it" })
            appendLine(") ws \"</tool_call>\"")

            tools.forEachIndexed { idx, tool ->
                val argsRule = emitObjectRule("args-$idx", tool.parametersSchema)
                appendLine("call-$idx ::= \"{\" ws \"\\\"name\\\"\" ws \":\" ws \"\\\"${escapeLiteral(tool.name)}\\\"\" ws \",\" ws \"\\\"arguments\\\"\" ws \":\" ws args-$idx ws \"}\"")
                appendLine(argsRule)
            }

            appendLine(
                """
                ws ::= [ \t\n\r]*
                string ::= "\"" ([^"\\] | "\\" (["\\/bfnrt] | "u" [0-9a-fA-F]{4}))* "\""
                number ::= "-"? ([0-9] | [1-9] [0-9]*) ("." [0-9]+)? ([eE] [+-]? [0-9]+)?
                integer ::= "-"? ([0-9] | [1-9] [0-9]*)
                boolean ::= "true" | "false"
                null ::= "null"
                """.trimIndent()
            )
        }
    }

    private fun emitObjectRule(ruleName: String, schema: JsonObject): String {
        val props = schema["properties"] as? JsonObject ?: JsonObject(emptyMap())
        if (props.isEmpty()) {
            return "$ruleName ::= \"{\" ws \"}\""
        }
        val required = (schema["required"] as? JsonArray)?.map { it.jsonPrimitive.content }?.toSet() ?: props.keys
        val sb = StringBuilder()
        val propRules = mutableListOf<String>()

        val entries = props.entries.toList()
        entries.forEachIndexed { idx, (propName, propElem) ->
            val propObj = propElem.jsonObject
            val valRuleName = "$ruleName-p$idx"
            val valTypeRule = jsonSchemaTypeRule(propObj)
            sb.appendLine("$valRuleName ::= \"\\\"${escapeLiteral(propName)}\\\"\" ws \":\" ws $valTypeRule")
            propRules += valRuleName
        }

        sb.append("$ruleName ::= \"{\" ws ")
        propRules.forEachIndexed { idx, pRule ->
            val key = entries[idx].key
            val isReq = key in required
            if (idx > 0) sb.append(" (\",\" ws ") else if (!isReq) sb.append("(")
            sb.append(pRule)
            if (idx > 0 || !isReq) sb.append(if (isReq) ")" else ")?")
            sb.append(" ")
        }
        sb.append("ws \"}\"")
        return sb.toString()
    }

    private fun jsonSchemaTypeRule(prop: JsonObject): String {
        val enumVals = prop["enum"] as? JsonArray
        if (enumVals != null && enumVals.isNotEmpty()) {
            return "(" + enumVals.joinToString(" | ") { "\"\\\"${escapeLiteral(it.jsonPrimitive.content)}\\\"\"" } + ")"
        }
        return when (prop["type"]?.jsonPrimitive?.content) {
            "integer" -> "integer"
            "number" -> "number"
            "boolean" -> "boolean"
            "array" -> {
                val items = prop["items"] as? JsonObject
                val itemRule = if (items != null) jsonSchemaTypeRule(items) else "string"
                "\"[\" ws ($itemRule (ws \",\" ws $itemRule)*)? ws \"]\""
            }
            else -> "string"
        }
    }

    private fun escapeLiteral(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"")
}
