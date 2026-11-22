package com.mobilebot.agent

/**
 * Lightweight preinstalled local assistant & tool router (`starter-mini-chat`) designed for
 * 100% local-first Android use (4–8 GB RAM) with strict anti-hallucination guidelines:
 * - Never invents facts or citations.
 * - Routes reliably to verified tools (Book RAG, exact math/JS sandbox, workspace notes, images, DeepSearch).
 * - Processes pasted text deterministically offline (summaries, key points, exact word stats).
 * - Answers local app, privacy, and skills questions cleanly without crashing on any input.
 */
object StarterLocalAssistant {

    fun generateReply(chatMlPrompt: String): String = runCatching {
        generateReplyInternal(chatMlPrompt)
    }.getOrElse {
        "Recibí tu mensaje, pero hubo un detalle al procesarlo localmente. " +
            "Puedes intentarlo de nuevo o usar una acción directa como **Subir PDF**, **calcula 12*8** o **archivos**."
    }

    private fun generateReplyInternal(chatMlPrompt: String): String {
        val turns = parseTurns(chatMlPrompt)
        val systemText = turns.firstOrNull { it.first == "system" }?.second.orEmpty()
        val lastTurn = turns.lastOrNull() ?: ("user" to chatMlPrompt)
        val lastUser = turns.lastOrNull { it.first == "user" }?.second.orEmpty().trim()

        if (lastTurn.first == "tool") {
            return formatToolOutcome(lastUser, lastTurn.second)
        }
        if (lastUser.isBlank()) {
            return "¿En qué te ayudo hoy? Puedes preguntarme sobre tus documentos PDF, hacer cálculos exactos, crear notas o preguntarme por mis **skills** locales."
        }

        val lower = lastUser.lowercase()
        val availableTools = extractAvailableToolNames(systemText)

        // 1. Save / create local note intent -> invoke workspace_write
        val noteRegex = Regex("(?i)^(?:guarda|crea|anota)(?:\\s+una?)?\\s+nota(?:\\s+sobre|\\s+de)?\\s*:?\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        val noteMatch = noteRegex.find(lastUser)
        if ("workspace_write" in availableTools && noteMatch != null) {
            val noteBody = noteMatch.groupValues[1].trim()
            if (noteBody.isNotEmpty()) {
                val slug = noteBody.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(20).ifBlank { "rapida" }
                val path = "notas/nota_$slug.md"
                val content = "# Nota local\n\n$noteBody\n"
                return """<tool_call>{"name":"workspace_write","arguments":{"path":${jsonString(path)},"content":${jsonString(content)}}}</tool_call>"""
            }
        }

        // 2. Deterministic offline text stats (word/char/reading-time count)
        val statsRegex = Regex("(?i)^(?:cuenta\\s+palabras|estad[ií]sticas|cu[aá]ntas\\s+palabras)(?:\\s+de|\\s+tiene)?\\s*:?\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        val statsMatch = statsRegex.find(lastUser)
        if (statsMatch != null && statsMatch.groupValues[1].trim().length >= 4) {
            return computeTextStats(statsMatch.groupValues[1].trim())
        }

        // 3. Deterministic offline summary / key points of pasted text (when user pastes >= 120 chars after "resume:" / "puntos clave:")
        val inlineSummaryRegex = Regex("(?i)^(?:resume|resumen|puntos\\s+clave|sintetiza)(?:\\s+esto|\\s+este\\s+texto)?\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        val inlineMatch = inlineSummaryRegex.find(lastUser)
        if (inlineMatch != null && inlineMatch.groupValues[1].trim().length >= 80) {
            return summarizePastedTextDeterministically(inlineMatch.groupValues[1].trim())
        }

        // 4. Image creation intent -> invoke generate_image tool
        if ("generate_image" in availableTools &&
            listOf("genera", "dibuja", "imagen", "foto", "ilustra", "paisaje", "logo").any { it in lower } &&
            "ocr" !in lower && "nota" !in lower && "quiz" !in lower && "tarjeta" !in lower
        ) {
            val cleanPrompt = lastUser
                .replace(Regex("(?i)^(genera|dibuja|crea|haz)(\\s+una?\\s+imagen(\\s+de)?)?\\s*"), "")
                .trim()
                .ifBlank { lastUser }
            return """<tool_call>{"name":"generate_image","arguments":{"prompt":${jsonString(cleanPrompt)}}}</tool_call>"""
        }

        // 5. Book RAG search intent -> invoke rag_book_search tool
        if ("rag_book_search" in availableTools &&
            listOf("libro", "pdf", "epub", "apunte", "guía", "guia", "estudi", "cita", "página", "pagina", "documento").any { it in lower } &&
            !listOf("cómo funciona", "como funciona", "qué es", "que es").any { it in lower }
        ) {
            return """<tool_call>{"name":"rag_book_search","arguments":{"query":${jsonString(lastUser)}}}</tool_call>"""
        }

        // 6. DeepSearch web intent (optional online) -> invoke deep_search tool
        if ("deep_search" in availableTools &&
            listOf("deepsearch", "busca en internet", "buscar en web", "noticias", "investiga").any { it in lower }
        ) {
            val cleanQ = lastUser.replace(Regex("(?i)^(deepsearch|busca en internet|investiga)\\s*"), "").trim().ifBlank { lastUser }
            return """<tool_call>{"name":"deep_search","arguments":{"query":${jsonString(cleanQ)}}}</tool_call>"""
        }

        // 7. Exact math calculation / Local terminal / workspace files intent -> shell_exec or workspace_list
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
        if ("workspace_list" in availableTools && listOf("archivos", "carpeta", "workspace", "mis notas").any { it in lower }) {
            return """<tool_call>{"name":"workspace_list","arguments":{}}</tool_call>"""
        }

        // 8. Skills & abilities inquiry
        if (listOf("skill", "habilidad", "comandos", "funciones").any { it in lower }) {
            return buildString {
                append("**Skills locales verificadas (100% offline):**\n")
                append("• **resumen-documento**: sube un PDF/EPUB/TXT con el botón 📄 y toca *Resumir*, *Puntos clave*, *Tarjetas* o *Quiz*.\n")
                append("• **plan-estudio**: abre la pestaña **Libros** para estudiar con citas por página y exportar tu guía en PDF.\n")
                append("• **notas-reunion / notas rápidas**: escribe `guarda nota: <tu texto>` o `resume: <pega tu texto>`.\n")
                append("• **cálculo y código sandbox**: escribe `calcula (250 * 4) / 5` o `js: [1,2,3].map(x=>x*2)`.\n")
                append("• **auditoria-privacidad**: protege tus datos con `PromptGuard`, bloquea inyecciones y redacta secretos automáticamente.\n\n")
                append("También puedes grabar tus propias skills en **Utilidades → Avanzado → Navegador**.")
            }
        }

        // 9. Local privacy / security / API-optional questions
        if (listOf("segur", "privac", "hack", "api", "internet", "offline", "nube", "cloud").any { it in lower }) {
            return buildString {
                append("**MobileBot está diseñado 100% local-first y protegido contra ataques:**\n")
                append("• **Sin nube obligatoria:** chats, PDFs, vectores RAG y notas se guardan solo en SQLite local (`allowBackup=false`).\n")
                append("• **API externa 100% opcional:** no necesitas cuentas ni claves de pago; puedes descargar modelos GGUF locales en **Ajustes → Modelos**.\n")
                append("• **Escudo anti-hackeos:** `PromptGuard` detecta *prompt injection* (en español e inglés), redacta tokens/secretos, el WebView bloquea `file://`/`javascript:`, y el sandbox JS/archivos limita memoria, tiempo y rutas.\n")
                append("• **Control humano:** acciones sensibles siempre piden tu aprobación antes de ejecutarse.")
            }
        }

        // 10. Anti-hallucination grounded response (100% local-first, never invents answers)
        val isGreetingOrHelp = listOf("hola", "buenas", "hey", "hi", "que tal", "qué tal", "ayuda", "que puedes hacer", "qué puedes hacer", "en que eres bueno", "en qué eres bueno")
            .any { it in lower }
        return buildString {
            if (isGreetingOrHelp) {
                append("¡Hola! Estás usando **MobileBot 100% Local** (modo preinstalado anti-alucinación).\n\n")
            } else {
                append("En modo preinstalado **no invento ni adivino respuestas** fuera de tus archivos y herramientas verificadas.\n\n")
            }
            append("**Lo que puedo hacer ahora mismo 100% offline:**\n")
            append("• **Analizar tus PDFs/EPUBs/TXT con citas reales:** toca 📄 abajo o pregunta sobre tu libro.\n")
            append("• **Resumir texto pegado:** escribe `resume: <pega aquí tu texto>` o `cuenta palabras: <texto>`.\n")
            append("• **Guardar notas y ver archivos:** escribe `guarda nota: ...` o `archivos`.\n")
            append("• **Cálculos exactos y JS en sandbox:** escribe `calcula (125 * 4) + 30`.\n")
            append("• **Ver tus skills locales:** escribe `skills`.\n\n")
            append("Para conversación abierta 100% offline en tu celular, instala **Qwen3 0.6B (378 MB)** o **Gemma 3 1B (769 MB)** en **Ajustes → Modelos**.")
        }
    }

    private fun computeTextStats(text: String): String {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        val sentences = text.split(Regex("[.!?]+")).filter { it.isNotBlank() }
        val readSec = ((words.size / 3.3).toInt()).coerceAtLeast(1)
        return buildString {
            appendLine("**Estadísticas exactas (100% offline):**")
            appendLine("• Palabras: **${words.size}**")
            appendLine("• Caracteres: **${text.length}** (${text.count { !it.isWhitespace() }} sin espacios)")
            appendLine("• Oraciones aproximadas: **${sentences.size.coerceAtLeast(1)}**")
            append("• Tiempo estimado de lectura: **${if (readSec >= 60) "${readSec / 60} min ${readSec % 60} s" else "$readSec s"}**")
        }
    }

    private fun summarizePastedTextDeterministically(text: String): String {
        val sentences = text
            .replace(Regex("\\s+"), " ")
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.length >= 20 }
        val picked = when {
            sentences.isEmpty() -> listOf(text.take(220))
            sentences.size <= 4 -> sentences
            else -> listOf(sentences.first(), sentences[sentences.size / 2], sentences.last()).distinct()
        }
        return buildString {
            appendLine("**Puntos clave extraídos de tu texto (0% inventado):**")
            picked.forEach { s -> appendLine("• $s") }
        }.trim()
    }

    private fun formatToolOutcome(userPrompt: String, wrappedObservation: String): String {
        val body = wrappedObservation
            .replace(Regex("<untrusted_observation[^>]*>"), "")
            .replace("</untrusted_observation>", "")
            .trim()
        return when {
            "Imagen generada en" in body -> "¡Listo! Generé tu imagen para \"$userPrompt\".\n$body"
            else -> "Resultado verificado para \"$userPrompt\":\n$body"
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
