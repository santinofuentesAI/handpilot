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
    val webSources: List<WebSourceLink> = emptyList(),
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
        if (isPureGeneralOrChatPrompt(userPrompt)) return emptyList()
        if (eligible.size <= maxTools) return eligible

        val queryTokens = tokenize(userPrompt)
        val lowerPrompt = userPrompt.lowercase().trim()
        val scored = eligible
            .map { tool ->
                val haystack = buildString {
                    append(tool.spec.name.replace('_', ' ')).append(' ')
                    append(tool.spec.description).append(' ')
                    append(tool.spec.keywords.joinToString(" "))
                }
                val docTokens = tokenize(haystack)
                val overlap = queryTokens.count { q -> docTokens.any { d -> d == q || (q.length >= 4 && d.startsWith(q)) || (d.length >= 4 && q.startsWith(d)) } }
                val exactNameBoost = if (tool.spec.name.lowercase() in lowerPrompt) 4 else 0
                val calcBoost = if (tool.spec.name == "code_calc" && looksLikeComputeOrVerify(userPrompt)) 6 else 0
                val shellBoost = if (tool.spec.name == "shell_exec" && (lowerPrompt == "ls" || lowerPrompt == "pwd" || lowerPrompt.startsWith("ls ") || lowerPrompt.startsWith("cat "))) 6 else 0
                val imgBoost = if (tool.spec.name == "generate_image" && looksLikeImageGen(userPrompt)) 7 else 0
                val reminderBoost = if (tool.spec.name == "create_reminder" && looksLikeReminder(userPrompt)) 8 else 0
                val urlSafetyBoost = if (tool.spec.name == "check_url_safety" && looksLikeUrlSafetyCheck(userPrompt)) 8 else 0
                val slidesBoost = if (tool.spec.name == "export_slides_pdf" && looksLikeSlidesRequest(userPrompt)) 8 else 0
                val pdfDocBoost = if (tool.spec.name == "create_pdf_document" && ("pdf" in lowerPrompt || "informe" in lowerPrompt || "reporte" in lowerPrompt) && !looksLikeSlidesRequest(userPrompt)) 9 else 0
                val deviceStatusBoost = if (tool.spec.name == "device_system_status" && (Regex("\\b(?:ram|bater[ií]a|almacenamiento)\\b").containsMatchIn(lowerPrompt) || "espacio libre" in lowerPrompt || "estado del" in lowerPrompt || "memoria del" in lowerPrompt || "celular" in lowerPrompt || "teléfono" in lowerPrompt || "telefono" in lowerPrompt)) 9 else 0
                val deviceFilesBoost = if (tool.spec.name == "device_files_inspect" && ("descargas" in lowerPrompt || "downloads" in lowerPrompt || "documentos" in lowerPrompt || "archivos del" in lowerPrompt || "revisa mis archivos" in lowerPrompt || "qué archivos" in lowerPrompt || "que archivos" in lowerPrompt)) 9 else 0
                val deviceActionBoost = if (tool.spec.name == "device_safe_file_action" && ("limpia" in lowerPrompt || "respaldo" in lowerPrompt || "backup" in lowerPrompt || "borra" in lowerPrompt || "elimina" in lowerPrompt || "crea archivo" in lowerPrompt || "organiza" in lowerPrompt)) 8 else 0
                val companionBriefBoost = if (tool.spec.name == "companion_daily_briefing" && ("resumen del día" in lowerPrompt || "resumen del dia" in lowerPrompt || "briefing" in lowerPrompt || "qué tengo pendiente" in lowerPrompt || "que tengo pendiente" in lowerPrompt)) 9 else 0
                val focusBoost = if (tool.spec.name == "start_focus_session" && ("enfoque" in lowerPrompt || "pomodoro" in lowerPrompt)) 9 else 0
                val habitBoost = if (tool.spec.name == "habit_streak_tracker" && ("hábito" in lowerPrompt || "habito" in lowerPrompt || "racha" in lowerPrompt || "diario" in lowerPrompt)) 9 else 0
                val flashBoost = if (tool.spec.name == "create_study_flashcards" && ("flashcard" in lowerPrompt || "tarjetas" in lowerPrompt || "quiz" in lowerPrompt || "repaso" in lowerPrompt)) 9 else 0
                val workspaceBoost = if (tool.spec.name.startsWith("workspace_") && looksLikeWorkspaceNote(userPrompt)) 5 else 0
                val calendarBoost = if (tool.spec.name == "read_calendar_events" && looksLikeCalendarRequest(userPrompt)) 8 else 0
                val notifBoost = if (tool.spec.name == "read_recent_notifications" && looksLikeNotificationsRequest(userPrompt)) 8 else 0
                val memoryBoost = if (tool.spec.name in setOf("save_personal_memory", "recall_personal_memory", "forget_personal_memory") && looksLikePersonalMemoryRequest(userPrompt)) 8 else 0
                val calAddBoost = if (tool.spec.name == "add_calendar_event" && looksLikeCalendarAddRequest(userPrompt)) 8 else 0
                val replyBoost = if (tool.spec.name == "reply_notification" && looksLikeReplyNotificationRequest(userPrompt) && !Regex("\\d{6,}").containsMatchIn(lowerPrompt)) 8 else 0
                val webSearchBoost = if (tool.spec.name == "web_search" && looksLikeWebSearchRequest(userPrompt)) 9 else 0
                val webFetchBoost = if (tool.spec.name == "web_fetch" && looksLikeWebFetchRequest(userPrompt)) 9 else 0
                val whatsappBoost = if (tool.spec.name == "send_whatsapp_message" && ("whatsapp" in lowerPrompt || "manda un mensaje" in lowerPrompt || "mándale un mensaje" in lowerPrompt || "envía un mensaje" in lowerPrompt || "envia un mensaje" in lowerPrompt)) 9 else 0
                val emailBoost = if (tool.spec.name == "compose_email_draft" && ("correo" in lowerPrompt || "email" in lowerPrompt || "gmail" in lowerPrompt)) 8 else 0
                val mapsBoost = if (tool.spec.name == "open_maps_route" && ("mapa" in lowerPrompt || "maps" in lowerPrompt || "cómo llego" in lowerPrompt || "como llego" in lowerPrompt || "ruta a" in lowerPrompt)) 9 else 0
                val dialBoost = if (tool.spec.name == "dial_phone_number" && ("llama a " in lowerPrompt || "llama al " in lowerPrompt || "llamar a " in lowerPrompt || "llamar al " in lowerPrompt || "marca al " in lowerPrompt || "marca a " in lowerPrompt)) 9 else 0
                val stellarBalBoost = if (tool.spec.name == "stellar_wallet_balance" && ("stellar" in lowerPrompt || "usdc" in lowerPrompt || "xlm" in lowerPrompt || "wallet" in lowerPrompt || "billetera" in lowerPrompt)) 8 else 0
                val stellarPayBoost = if (tool.spec.name == "stellar_prepare_usdc_payment" && ("usdc" in lowerPrompt || "stellar" in lowerPrompt) && ("envía" in lowerPrompt || "envia" in lowerPrompt || "paga" in lowerPrompt || "transfer" in lowerPrompt)) 9 else 0
                val totalScore = overlap + exactNameBoost + calcBoost + shellBoost + imgBoost + reminderBoost + urlSafetyBoost + slidesBoost + pdfDocBoost + deviceStatusBoost + deviceFilesBoost + deviceActionBoost + companionBriefBoost + focusBoost + habitBoost + flashBoost + workspaceBoost + calendarBoost + notifBoost + memoryBoost + calAddBoost + replyBoost + webSearchBoost + webFetchBoost + whatsappBoost + emailBoost + mapsBoost + dialBoost + stellarBalBoost + stellarPayBoost
                tool to totalScore
            }
            .filter { it.second >= 2 }
            .sortedByDescending { it.second }
            .take(maxTools)
            .map { it.first }
        return scored
    }

    private fun isPureGeneralOrChatPrompt(prompt: String): Boolean {
        val lower = prompt.lowercase().trim()
        if (lower.isBlank()) return true
        val toolActionCues = listOf(
            "pdf", "libro", "epub", "apunte", "archivo", "carpeta", "nota", "workspace",
            "calendario", "agenda", "evento", "cita", "recordatorio", "recuérdame", "recuerdame", "alarma",
            "notificacion", "notificación", "whatsapp", "telegram", "respóndele", "respondele",
            "manda un mensaje", "envía un mensaje", "envia un mensaje", "correo", "email", "gmail",
            "mapa", "maps", "cómo llego", "como llego", "ruta a", "llama a ", "llama al ", "llamar a ", "llamar al ", "marca al ", "marca a ",
            "stellar", "usdc", "xlm", "wallet", "billetera", "friendbot",
            "imagen", "dibuja", "ilustra", "logo", "presentación", "presentacion", "diapositiva",
            "recuerda que", "guarda que", "anota que", "qué recuerdas", "que recuerdas",
            "qué sabes de mí", "que sabes de mi", "olvida ", "memoria",
            "http://", "https://", "www.", "busca ", "buscar ", "búscame", "buscame",
            "en internet", "en la web", "noticias", "noticia", "actualidad", "precio de", "precio del",
            "cuánto cuesta", "cuanto cuesta", "a cuánto está", "a cuanto esta", "tipo de cambio",
            "cotización", "cotizacion", "clima", "tiempo en", "último", "ultimo", "última", "ultima",
            "últimas", "ultimas", "reciente", "quién ganó", "quien gano", "investiga", "fuentes",
            "página web", "pagina web", "sitio web", "wikipedia", "google", "deepsearch",
            "js:", "json", "shell", "terminal", "ls ", "pwd", "cat ",
            "calcula", "porcentaje", "descuento", "propina", "iva", "dividir", "repartir",
            "préstamo", "prestamo", "cuota", "imc", "primo", "promedio", "media", "mediana",
            "contraseña", "contrasena", "password", "aleatorio", "dado", "moneda", "ocr",
            "ram", "almacenamiento", "espacio", "batería", "bateria", "teléfono", "telefono", "celular", "dispositivo",
            "descargas", "downloads", "documentos", "respaldo", "backup", "limpia", "limpiar", "informe", "reporte",
            "briefing", "resumen del día", "resumen del dia", "enfoque", "pomodoro", "hábito", "habito", "racha", "flashcard", "quiz",
        )
        if (toolActionCues.any { it in lower }) return false
        if (Regex("[0-9]+\\s*[+\\-*/^%()]").containsMatchIn(lower)) return false
        if (looksLikeComputeOrVerify(prompt)) return false
        val generalPrefixes = listOf(
            "qué es ", "que es ", "quién es ", "quien es ", "quién fue ", "quien fue ",
            "dónde está ", "donde esta ", "dónde queda ", "donde queda ",
            "explícame ", "explicame ", "cuéntame ", "cuentame ", "háblame ", "hablame ",
            "por qué ", "por que ", "cómo funciona ", "como funciona ", "define ",
            "hola", "buenos días", "buenos dias", "buenas tardes", "buenas noches", "cómo estás", "como estas",
        )
        return generalPrefixes.any { lower.startsWith(it) || it in lower }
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

    /**
     * Extracts a clean web-search query when the user explicitly asks to look up
     * current/external info online, ensuring tiny 0.6B–1.7B models reliably run [web_search]
     * in sandbox and ground their reply on verified sources.
     */
    fun extractDirectWebSearchQuery(userPrompt: String): String? {
        val trimmed = userPrompt.trim()
        if (trimmed.length < 6 || trimmed.length > 260) return null
        val lower = trimmed.lowercase()
        if (listOf("pdf", "archivo", "carpeta", "workspace", "imagen", "dibuja", "verifica si este enlace").any { it in lower }) {
            return null
        }
        val explicitPrefixes = listOf(
            Regex("^(?:por favor\\s+)?(?:busca|búscame|buscame|investiga|consulta)\\s+(?:en\\s+(?:internet|la\\s+web|google|wikipedia)\\s+)?(?:sobre\\s+|acerca\\s+de\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:por favor\\s+)?(?:qué|que)\\s+(?:noticias|pas[oó])\\s+(?:hay\\s+)?(?:hoy\\s+)?(?:sobre\\s+|de\\s+|con\\s+)?(.+)$", RegexOption.IGNORE_CASE),
        )
        for (rx in explicitPrefixes) {
            val m = rx.find(trimmed) ?: continue
            val q = m.groupValues.getOrNull(1)?.trim().orEmpty()
            if (q.length >= 2) return q
        }
        val currentCues = listOf(
            "en internet", "en la web", "últimas noticias", "ultimas noticias", "noticias de", "noticias sobre",
            "precio actual", "precio del", "a cuánto está", "a cuanto esta", "dólar hoy", "dolar hoy", "tipo de cambio",
            "clima hoy", "clima de", "clima en", "última versión", "ultima version", "quién ganó", "quien gano",
            "última final", "ultima final", "presidente actual", "quién es el presidente", "quien es el presidente",
            "primer ministro actual", "papa actual", "anfitriones oficiales", "anfitriones del",
            "capital oficial de", "capital constitucional de", "cuántos corazones tiene", "cuantos corazones tiene",
        )
        if (currentCues.any { it in lower }) return trimmed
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
            "recuerda que", "guarda que", "anota que", "guarda en mi memoria", "anota en mi memoria",
            "qué recuerdas", "que recuerdas", "qué sabes de mí", "que sabes de mi",
            "mis recuerdos", "busca en mi memoria",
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

    private fun looksLikeWebSearchRequest(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val cues = listOf(
            "busca ", "buscar ", "búscame", "buscame", "en internet", "en la web",
            "noticias", "noticia", "actualidad", "precio de", "precio del", "cuánto cuesta", "cuanto cuesta",
            "a cuánto está", "a cuanto esta", "tipo de cambio", "cotización", "cotizacion",
            "clima", "tiempo en", "último", "ultimo", "última", "ultima", "últimas", "ultimas",
            "reciente", "quién ganó", "quien gano", "investiga", "fuentes", "wikipedia", "google", "hoy en",
        )
        return cues.any { it in lower }
    }

    private fun looksLikeWebFetchRequest(prompt: String): Boolean {
        val lower = prompt.lowercase()
        return ("https://" in lower || "http://" in lower || "www." in lower) &&
            listOf("lee", "abre", "resume", "extrae", "consulta", "página", "pagina", "sitio", "url").any { it in lower }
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
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()

    companion object {
        private val STOP_WORDS = setOf(
            "que", "qué", "como", "cómo", "para", "por", "con", "sin", "sobre",
            "los", "las", "una", "uno", "unos", "unas", "del", "este", "esta",
            "esto", "eso", "esa", "quien", "quién", "donde", "dónde", "cual", "cuál",
            "cuando", "cuándo", "porque", "porqué", "son", "era", "fue", "hay",
            "hola", "dime", "puedes", "quiero", "sabes", "tiene", "tienen",
            "the", "and", "for", "with", "what", "how", "who", "where", "when",
        )
    }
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
