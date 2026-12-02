package com.mobilebot.agent

enum class IntentRoute {
    DOCUMENT_RAG,
    SANDBOX_COMPUTE,
    ROUTINE_SCHEDULE,
    FILE_WORKSPACE,
    MEDIA_VISION,
    GENERAL_CHAT,
}

data class ExtractedEntities(
    val relativeDateOffsetsDays: List<Int> = emptyList(),
    val normalizedTimes24h: List<String> = emptyList(),
    val percentages: List<String> = emptyList(),
    val numbers: List<String> = emptyList(),
    val filePaths: List<String> = emptyList(),
)

data class RoutingPlan(
    val route: IntentRoute,
    val confidence: Double,
    val narrowedToolNames: List<String>,
    val entities: ExtractedEntities,
    val groundingHintBlock: String,
)

/**
 * Deterministic pre-LLM router and entity extractor.
 * Parses dates, 24h times, percentages, numbers, and paths before invoking small 0.6B-1.7B
 * on-device models, narrowing the tool menu to top candidates to cut latency and hallucinations.
 */
class PreLlmIntentRouter {

    private val time12hRegex = Regex("""\b(1[0-2]|0?[1-9])(?::([0-5]\d))?\s*(am|pm)\b""", RegexOption.IGNORE_CASE)
    private val time24hRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b(?!\s*(?:am|pm)\b)""", RegexOption.IGNORE_CASE)
    private val percentRegex = Regex("""\b\d+(?:\.\d+)?%""")
    private val numberRegex = Regex("""\b\d+(?:[.,]\d+)?\b""")
    private val pathRegex = Regex("""(?:[\w.-]+/)+[\w.-]+|\b[\w.-]+\.(?:pdf|epub|md|txt|kt|js|json|csv)\b""", RegexOption.IGNORE_CASE)

    fun route(prompt: String, availableTools: List<AgentTool> = emptyList()): RoutingPlan {
        val lower = prompt.lowercase()
        val entities = extractEntities(prompt)

        val scores = linkedMapOf(
            IntentRoute.DOCUMENT_RAG to score(lower, DOC_KEYWORDS) + if (entities.filePaths.any { it.endsWith(".pdf", true) || it.endsWith(".epub", true) }) 2 else 0,
            IntentRoute.SANDBOX_COMPUTE to score(lower, COMPUTE_KEYWORDS) + if (entities.percentages.isNotEmpty() || ARITHMETIC_OP_RE.containsMatchIn(lower)) 2 else 0,
            IntentRoute.ROUTINE_SCHEDULE to score(lower, SCHEDULE_KEYWORDS) + if (entities.relativeDateOffsetsDays.isNotEmpty() || entities.normalizedTimes24h.isNotEmpty()) 2 else 0,
            IntentRoute.FILE_WORKSPACE to score(lower, FILE_KEYWORDS) + if (entities.filePaths.isNotEmpty()) 1 else 0,
            IntentRoute.MEDIA_VISION to score(lower, MEDIA_KEYWORDS),
        )

        val best = scores.maxByOrNull { it.value }
        val route = if (best != null && best.value > 0) best.key else IntentRoute.GENERAL_CHAT
        val total = scores.values.sum().coerceAtLeast(1)
        val confidence = if (route == IntentRoute.GENERAL_CHAT) 0.5 else (best!!.value.toDouble() / total).coerceIn(0.5, 0.99)

        val preferredHints = ROUTE_TOOL_HINTS[route].orEmpty()
        val narrowed = if (availableTools.isEmpty()) {
            preferredHints.take(3)
        } else {
            val matched = availableTools
                .map { it.spec.name }
                .filter { name -> preferredHints.any { hint -> name.contains(hint, ignoreCase = true) } }
            if (matched.isNotEmpty()) matched.take(3) else availableTools.take(3).map { it.spec.name }
        }

        val hintBlock = buildGroundingHint(route, entities, narrowed)
        return RoutingPlan(
            route = route,
            confidence = confidence,
            narrowedToolNames = narrowed,
            entities = entities,
            groundingHintBlock = hintBlock,
        )
    }

    fun extractEntities(prompt: String): ExtractedEntities {
        val lower = prompt.lowercase()

        val offsets = mutableListOf<Int>()
        if (TODAY_RE.containsMatchIn(lower)) offsets.add(0)
        if (DAY_AFTER_TOMORROW_RE.containsMatchIn(lower)) {
            offsets.add(2)
        } else if (TOMORROW_RE.containsMatchIn(lower)) {
            offsets.add(1)
        }

        val times = linkedSetOf<String>()
        time12hRegex.findAll(prompt).forEach { m ->
            var hour = m.groupValues[1].toInt()
            val min = m.groupValues[2].ifEmpty { "00" }
            val ampm = m.groupValues[3].lowercase()
            if (ampm == "pm" && hour != 12) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
            times.add("%02d:%s".format(hour, min))
        }
        time24hRegex.findAll(prompt).forEach { m ->
            if (!times.any { it == m.value }) {
                val hour = m.groupValues[1].toInt()
                times.add("%02d:%s".format(hour, m.groupValues[2]))
            }
        }

        val percentages = percentRegex.findAll(prompt).map { it.value }.distinct().toList()
        val numbers = numberRegex.findAll(prompt).map { it.value }.distinct().take(8).toList()
        val paths = pathRegex.findAll(prompt).map { it.value }.distinct().toList()

        return ExtractedEntities(
            relativeDateOffsetsDays = offsets.distinct(),
            normalizedTimes24h = times.toList(),
            percentages = percentages,
            numbers = numbers,
            filePaths = paths,
        )
    }

    private fun score(lower: String, keywords: List<String>): Int =
        keywords.count { kw -> lower.contains(kw) }

    private fun buildGroundingHint(
        route: IntentRoute,
        entities: ExtractedEntities,
        narrowedTools: List<String>,
    ): String {
        val parts = mutableListOf("route=${route.name}")
        if (narrowedTools.isNotEmpty()) parts.add("tools=${narrowedTools.joinToString(",")}")
        if (entities.relativeDateOffsetsDays.isNotEmpty()) parts.add("dateOffsetsDays=${entities.relativeDateOffsetsDays.joinToString(",")}")
        if (entities.normalizedTimes24h.isNotEmpty()) parts.add("times24h=${entities.normalizedTimes24h.joinToString(",")}")
        if (entities.percentages.isNotEmpty()) parts.add("pct=${entities.percentages.joinToString(",")}")
        if (entities.filePaths.isNotEmpty()) parts.add("paths=${entities.filePaths.joinToString(",")}")
        return "<grounding_hints ${parts.joinToString(" ")} />"
    }

    companion object {
        private val TODAY_RE = Regex("""\b(hoy|today)\b""")
        private val TOMORROW_RE = Regex("""\b(ma[nñ]ana|tomorrow)\b""")
        private val DAY_AFTER_TOMORROW_RE = Regex("""\b(pasado\s+ma[nñ]ana|day\s+after\s+tomorrow)\b""")
        private val ARITHMETIC_OP_RE = Regex("""\d\s*[+\-*/×÷]\s*\d""")

        private val DOC_KEYWORDS = listOf("pdf", "epub", "libro", "book", "resum", "summary", "cita", "cite", "flashcard", "tarjeta", "quiz", "rag")
        private val COMPUTE_KEYWORDS = listOf("calcul", "cuánto", "cuanto", "porcentaje", "percent", "javascript", "eval", "ecuación", "math", "impuesto", "tax")
        private val SCHEDULE_KEYWORDS = listOf("agenda", "recordatorio", "reminder", "rutina", "routine", "alarma", "schedule", "calendario", "calendar", "mañana", "tomorrow")
        private val FILE_KEYWORDS = listOf("archivo", "file", "nota", "note", "workspace", "diff", "rollback", "guarda", "save", "lee", "read")
        private val MEDIA_KEYWORDS = listOf("imagen", "image", "dibuja", "draw", "genera", "generate", "foto", "photo", "ocr", "escanea", "scan")

        private val ROUTE_TOOL_HINTS = mapOf(
            IntentRoute.DOCUMENT_RAG to listOf("rag", "book", "pdf", "quiz", "flashcard", "summary"),
            IntentRoute.SANDBOX_COMPUTE to listOf("js", "calc", "sandbox", "eval", "shell"),
            IntentRoute.ROUTINE_SCHEDULE to listOf("routine", "reminder", "schedule", "calendar"),
            IntentRoute.FILE_WORKSPACE to listOf("file", "workspace", "note", "read", "write"),
            IntentRoute.MEDIA_VISION to listOf("image", "sd", "vision", "ocr", "draw"),
            IntentRoute.GENERAL_CHAT to emptyList(),
        )
    }
}
