package com.mobilebot.agent

/**
 * Lightweight preinstalled local assistant & tool router (`starter-mini-chat`) that keeps Chat,
 * image generation, Book RAG queries, OCR, and workspace commands functional immediately on
 * fresh install before multi-hundred MB `.gguf` neural models or remote API keys are configured.
 */
object StarterLocalAssistant {

    fun generateReply(chatMlPrompt: String): String {
        val turns = parseTurns(chatMlPrompt)
        val systemText = turns.firstOrNull { it.first == "system" }?.second.orEmpty()
        val lastTurn = turns.lastOrNull() ?: ("user" to chatMlPrompt)
        val lastUser = turns.lastOrNull { it.first == "user" }?.second.orEmpty().trim()

        if (lastTurn.first == "tool") {
            return formatToolOutcome(lastUser, lastTurn.second)
        }

        val lower = lastUser.lowercase()
        val availableTools = extractAvailableToolNames(systemText)

        // 1. Image creation intent -> invoke generate_image tool
        if ("generate_image" in availableTools &&
            listOf("genera", "dibuja", "imagen", "foto", "crea un", "crea una", "ilustra", "paisaje", "logo").any { it in lower } &&
            "ocr" !in lower
        ) {
            val cleanPrompt = lastUser
                .replace(Regex("(?i)^(genera|dibuja|crea|haz)(\\s+una?\\s+imagen(\\s+de)?)?\\s*"), "")
                .trim()
                .ifBlank { lastUser }
            return """<tool_call>{"name":"generate_image","arguments":{"prompt":${jsonString(cleanPrompt)}}}</tool_call>"""
        }

        // 2. Book RAG search intent -> invoke rag_book_search tool
        if ("rag_book_search" in availableTools &&
            listOf("libro", "pdf", "epub", "apunte", "guía", "guia", "estudi", "cita", "página", "pagina").any { it in lower }
        ) {
            return """<tool_call>{"name":"rag_book_search","arguments":{"query":${jsonString(lastUser)}}}</tool_call>"""
        }

        // 3. DeepSearch web intent -> invoke deep_search tool
        if ("deep_search" in availableTools &&
            listOf("deepsearch", "busca en internet", "buscar en web", "noticias", "investiga").any { it in lower }
        ) {
            val cleanQ = lastUser.replace(Regex("(?i)^(deepsearch|busca en internet|investiga)\\s*"), "").trim().ifBlank { lastUser }
            return """<tool_call>{"name":"deep_search","arguments":{"query":${jsonString(cleanQ)}}}</tool_call>"""
        }

        // 4. Math calculation / Local terminal / workspace files intent -> invoke shell_exec or workspace_list
        val mathMatch = Regex("(?i)^(?:calcula|cu[aá]nto es|resuelve)?\\s*([0-9]+(?:\\.[0-9]+)?\\s*[+\\-*/^()]\\s*[0-9.+\\-*/^()\\s]+)\\??$").find(lastUser)
        if ("shell_exec" in availableTools && mathMatch != null) {
            val expr = mathMatch.groupValues[1].trim().replace("^", "**")
            return """<tool_call>{"name":"shell_exec","arguments":{"command":${jsonString("js: $expr")}}}</tool_call>"""
        }
        if ("shell_exec" in availableTools &&
            (lower.startsWith("ls") || lower.startsWith("pwd") || lower.startsWith("cat ") || lower.startsWith("js:") || "@coder ls" in lower)
        ) {
            val cmd = when {
                "@coder " in lower -> lastUser.substringAfter("@Coder ", "").substringAfter("@coder ", "ls").trim()
                else -> lastUser
            }.ifBlank { "ls" }
            return """<tool_call>{"name":"shell_exec","arguments":{"command":${jsonString(cmd)}}}</tool_call>"""
        }
        if ("workspace_list" in availableTools && listOf("archivos", "carpeta", "workspace").any { it in lower }) {
            return """<tool_call>{"name":"workspace_list","arguments":{}}</tool_call>"""
        }

        // 5. Anti-hallucination grounded response explaining exact verified capabilities
        val isGreetingOrHelp = listOf("hola", "buenas", "hey", "hi", "que tal", "qué tal", "ayuda", "que puedes hacer", "qué puedes hacer", "en que eres bueno", "en qué eres bueno")
            .any { it in lower }
        return buildString {
            if (isGreetingOrHelp) {
                append("¡Hola! Estás usando el **Asistente Preinstalado Anti-Alucinación (0% datos inventados)**.\n\n")
            } else {
                append("Para **no alucinar ni inventar datos**, en modo preinstalado solo respondo con herramientas verificadas.\n\n")
            }
            append("**Tareas en las que soy 100% fiable ahora mismo:**\n")
            append("• **Libros y PDFs con citas reales**: escribe \"busca en mi libro sobre ...\" o abre la pestaña **Libros**\n")
            append("• **Cálculos exactos y código JS**: escribe \"calcula (125 * 4) + 30\" o \"js: Math.sqrt(144)\"\n")
            append("• **Archivos y terminal local**: escribe \"archivos\" o \"ls\"\n")
            append("• **Búsqueda web verificada**: escribe \"deepsearch noticias ia\"\n")
            append("• **Imágenes IA reales**: descarga **BK-SDM-Tiny (654 MB)** o **SDXS-512 (651 MB)** en **Ajustes → Modelos** (o usa API Remota)\n\n")
            append("Si quieres conversación abierta en español sin inventar citas, descarga **Gemma 3 1B (769 MB)** o **Qwen3 0.6B (378 MB)** en **Ajustes → Modelos**.")
        }
    }

    private fun formatToolOutcome(userPrompt: String, wrappedObservation: String): String {
        val body = wrappedObservation
            .replace(Regex("<untrusted_observation[^>]*>"), "")
            .replace("</untrusted_observation>", "")
            .trim()
        return when {
            "Imagen generada en" in body -> {
                "¡Listo! Generé tu imagen para \"$userPrompt\".\n$body"
            }
            else -> "Resultado para \"$userPrompt\":\n$body"
        }
    }

    private fun parseTurns(chatMlPrompt: String): List<Pair<String, String>> {
        val regex = Regex("<\\|im_start\\|>(\\w+)\\n([\\s\\S]*?)(?=<\\|im_end\\|>|$)")
        return regex.findAll(chatMlPrompt).map { m ->
            m.groupValues[1].lowercase() to m.groupValues[2].trim()
        }.toList()
    }

    private fun extractAvailableToolNames(systemText: String): Set<String> {
        val toolRegex = Regex("^- ([a-zA-Z0-9_]+):", RegexOption.MULTILINE)
        return toolRegex.findAll(systemText).map { it.groupValues[1] }.toSet()
    }

    private fun jsonString(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        return "\"$escaped\""
    }
}
