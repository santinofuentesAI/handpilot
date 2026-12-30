package com.mobilebot.agent

import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Lightweight preinstalled local assistant & tool router (`starter-mini-chat`) designed for
 * 100% local-first Android use (4–8 GB RAM) with strict anti-hallucination guidelines:
 * - Executes real sandboxed JavaScript (`code_calc`) for everyday math, bill splitting, IVA/taxes,
 *   rule-of-3, loans/savings, BMI, unit conversions, statistics, JSON validation, and primality checks.
 * - Routes reliably to verified tools (Book RAG, workspace notes, images, shell, DeepSearch).
 * - Handles checklists, templates, text cleanup, privacy audits, and beginner app guides cleanly.
 */
object StarterLocalAssistant {

    fun generateReply(chatMlPrompt: String): String = runCatching {
        generateReplyInternal(chatMlPrompt)
    }.getOrElse {
        "Recibí tu mensaje, pero hubo un detalle al procesarlo localmente. " +
            "Prueba con **20% de 450**, **dividir 1200 entre 4**, **verifica si 97 es primo** o **Subir PDF**."
    }

    private fun generateReplyInternal(chatMlPrompt: String): String {
        val turns = parseTurns(chatMlPrompt)
        val systemText = turns.firstOrNull { it.first == "system" }?.second.orEmpty()
        val lastTurn = turns.lastOrNull() ?: ("user" to chatMlPrompt)
        val rawLastUser = turns.lastOrNull { it.first == "user" }?.second.orEmpty().trim()
        val lastUser = stripInjectedContext(rawLastUser)

        if (lastTurn.first == "tool") {
            return formatToolOutcome(lastUser, lastTurn.second)
        }
        if ("Resultados web verificados en sandbox para" in lastUser) {
            val idx = lastUser.indexOf("Resultados web verificados en sandbox para")
            val endTag = lastUser.indexOf("</untrusted_observation>", startIndex = idx)
            val block = (if (endTag > idx) lastUser.substring(idx, endTag) else lastUser.substring(idx)).trim()
            if (block.isNotBlank()) return block
        }
        if (lastUser.isBlank()) {
            return "¿En qué te ayudo hoy? Puedes subir un PDF o foto, hacer cálculos verificados con código, dividir una cuenta, verificar JSON o escribir **skills**."
        }

        val lower = lastUser.lowercase()
        val availableTools = extractAvailableToolNames(systemText)
        val hasCodeCalc = "code_calc" in availableTools

        // 0. Active Custom User Skill invocation ("Usa mi skill <nombre>: ...")
        tryCustomSkillInvocation(lastUser, systemText)?.let { return it }

        // 0.1 Shared deterministic tool extraction (calendar, reminders, device, files, math, notifications, PDFs)
        extractUnambiguousToolCallXml(lastUser, availableTools)?.let { return it }

        // 1.3 Save / create local note intent -> invoke workspace_write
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

        // 1.4 Read / open / summarize local note or file -> invoke workspace_read
        val readFileRegex = Regex("(?i)(?:lee|abre|muestra|ver|resume|resumeme|resúmeme)(?:\\s+(?:mi|el|la))?\\s+(?:nota|archivo|documento|pdf)\\s+([a-zA-Z0-9_./-]+)")
        val readFileMatch = readFileRegex.find(lastUser)
        if ("workspace_read" in availableTools && readFileMatch != null) {
            val rawPath = readFileMatch.groupValues[1].trim()
            val normalizedPath = if ("/" in rawPath || "." in rawPath) rawPath else "notas/$rawPath.md"
            return """<tool_call>{"name":"workspace_read","arguments":{"path":${jsonString(normalizedPath)}}}</tool_call>"""
        }

        // 2. Everyday real-code calculations & verifications (via `code_calc` sandboxed JS!)
        if (hasCodeCalc) {
            tryMathOrCodeToolCallXml(lastUser)?.let { return it }
        }

        // 3. Percentages, discounts & tips fallback when code_calc is unavailable
        tryPercentageToolOrText(lastUser, hasCodeCalc = hasCodeCalc)?.let { return it }

        // 4. Unit conversions fallback when code_calc is unavailable
        tryUnitConversionToolOrText(lastUser, hasCodeCalc = hasCodeCalc)?.let { return it }

        // 6. Real device date & time (zero hallucination)
        if (listOf("qué día es", "que dia es", "fecha de hoy", "qué fecha", "que fecha", "qué hora es", "que hora es").any { it in lower }) {
            val now = Date()
            val localeEs = Locale.forLanguageTag("es-ES")
            val dateFmt = SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy", localeEs).format(now)
            val timeFmt = SimpleDateFormat("HH:mm", localeEs).format(now)
            return "Según el reloj local de tu dispositivo:\n• **Fecha:** $dateFmt\n• **Hora:** $timeFmt"
        }

        // 7. Privacy & secret check on pasted text
        val privRegex = Regex("(?i)^(?:revisa\\s+privacidad|tiene\\s+secretos|escanea\\s+privacidad)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        privRegex.find(lastUser)?.let { m ->
            return inspectPastedPrivacy(m.groupValues[1].trim())
        }

        // 8. Deterministic text utilities (extract emails/links, sort/dedupe list, stats, transforms, Base64, summary)
        Regex("(?i)^(?:may[uú]sculas|a\\s+may[uú]sculas)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser)?.let { m ->
                return "**En mayúsculas:**\n${m.groupValues[1].trim().uppercase(Locale.forLanguageTag("es-ES"))}"
            }

        Regex("(?i)^(?:min[uú]sculas|a\\s+min[uú]sculas)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser)?.let { m ->
                return "**En minúsculas:**\n${m.groupValues[1].trim().lowercase(Locale.forLanguageTag("es-ES"))}"
            }

        Regex("(?i)^(?:invierte|al\\s+rev[eé]s)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser)?.let { m ->
                return "**Texto invertido:**\n${m.groupValues[1].trim().reversed()}"
            }

        Regex("(?i)^(?:codifica\\s+base64|base64)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser)?.let { m ->
                val encoded = Base64.getEncoder().encodeToString(m.groupValues[1].trim().toByteArray(Charsets.UTF_8))
                return "**Codificado en Base64:**\n```text\n$encoded\n```"
            }

        Regex("(?i)^(?:decodifica\\s+base64|decode\\s+base64)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser)?.let { m ->
                val decoded = runCatching {
                    String(Base64.getDecoder().decode(m.groupValues[1].trim()), Charsets.UTF_8)
                }.getOrNull()
                return if (decoded != null) "**Decodificado desde Base64:**\n```text\n$decoded\n```"
                else "Ese texto no tiene un formato Base64 válido."
            }

        Regex("(?i)^(?:extrae\\s+correos|sacar\\s+correos|emails\\s+de)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser)?.let { m ->
                val emails = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
                    .findAll(m.groupValues[1]).map { it.value }.distinct().toList()
                return if (emails.isEmpty()) "No encontré correos electrónicos en ese texto."
                else "**Correos encontrados (${emails.size}):**\n" + emails.joinToString("\n") { "• $it" }
            }

        Regex("(?i)^(?:extrae\\s+enlaces|extrae\\s+links|urls\\s+de)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser)?.let { m ->
                val urls = Regex("https?://[^\\s)\"']+").findAll(m.groupValues[1]).map { it.value }.distinct().toList()
                return if (urls.isEmpty()) "No encontré enlaces web (`http/https`) en ese texto."
                else "**Enlaces encontrados (${urls.size}):**\n" + urls.joinToString("\n") { "• $it" }
            }

        Regex("(?i)^(?:ordena|quita\\s+duplicados|limpia\\s+lista)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser)?.let { m ->
                val items = m.groupValues[1]
                    .split(Regex("[,\\n;]+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinctBy { it.lowercase() }
                    .sortedBy { it.lowercase() }
                return if (items.isEmpty()) "Pega los elementos separados por coma o salto de línea después de `ordena:`."
                else "**Lista ordenada y sin duplicados (${items.size}):**\n" + items.joinToString("\n") { "• $it" }
            }

        val statsRegex = Regex("(?i)^(?:cuenta\\s+palabras|estad[ií]sticas\\s+de\\s+texto|cu[aá]ntas\\s+palabras)(?:\\s+de|\\s+tiene)?\\s*:?\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        val statsMatch = statsRegex.find(lastUser)
        if (statsMatch != null && statsMatch.groupValues[1].trim().length >= 4) {
            return computeTextStats(statsMatch.groupValues[1].trim())
        }

        val inlineSummaryRegex = Regex("(?i)^(?:resume|resumen|puntos\\s+clave|sintetiza)(?:\\s+esto|\\s+este\\s+texto)?\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        val inlineMatch = inlineSummaryRegex.find(lastUser)
        if (inlineMatch != null && inlineMatch.groupValues[1].trim().length >= 80) {
            return summarizePastedTextDeterministically(inlineMatch.groupValues[1].trim())
        }
        if (lastUser.length >= 320 && listOf("resume", "resumen", "sintetiza", "puntos clave", "en pocas palabras").any { it in lower }) {
            return summarizePastedTextDeterministically(lastUser)
        }

        // 9. Custom Checklist / To-Do generator
        val listCustomRegex = Regex("(?i)^(?:lista|checklist|tareas)(?:\\s+de\\s+\\w+)?\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        listCustomRegex.find(lastUser)?.let { m ->
            val items = m.groupValues[1].split(Regex("[,\\n;]+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (items.isNotEmpty()) {
                return buildString {
                    appendLine("**Checklist lista para usar (${items.size} pasos):**")
                    items.forEach { appendLine("- [ ] $it") }
                    append("\nTip: toca el ícono de guardar para conservarla en tus notas.")
                }
            }
        }

        // 10. Practical editable templates (email, cancel message, study plan, travel checklist, meeting notes)
        tryPracticalTemplate(lower)?.let { return it }

        // 11. Beginner-friendly "How do I use the app?" walkthroughs
        tryAppHowToGuide(lower)?.let { return it }

        // 12. Image creation intent -> invoke generate_image tool
        if ("generate_image" in availableTools &&
            listOf("genera", "dibuja", "imagen", "foto", "ilustra", "paisaje", "logo", "retrato", "pintura", "arte").any { it in lower } &&
            listOf("genera", "crea", "haz", "dibuja", "ilustra", "diseña", "disena", "pinta", "imagen", "foto", "logo").any { it in lower } &&
            "ocr" !in lower && "nota" !in lower && "quiz" !in lower && "tarjeta" !in lower &&
            "analiza" !in lower && "qué hay" !in lower && "que hay" !in lower &&
            !listOf("cómo", "como").any { it in lower }
        ) {
            val cleanPrompt = lastUser
                .replace(Regex("(?i)^(por\\s+favor\\s+)?(genera|generame|genérame|dibuja|dibujame|dibújame|crea|creame|créame|haz|hazme|ilustra|diseña|disena)(\\s+una?\\s+(imagen|foto|ilustraci[oó]n|dibujo|arte)(\\s+de)?)?\\s*"), "")
                .trim()
                .ifBlank { lastUser }
            return """<tool_call>{"name":"generate_image","arguments":{"prompt":${jsonString(cleanPrompt)}}}</tool_call>"""
        }

        // 13. Book RAG search intent -> invoke rag_book_search tool
        if ("rag_book_search" in availableTools &&
            listOf("libro", "pdf", "epub", "apunte", "guía", "guia", "estudi", "cita", "página", "pagina", "documento").any { it in lower } &&
            !listOf("cómo funciona", "como funciona", "qué es", "que es", "cómo subo", "como subo").any { it in lower }
        ) {
            return """<tool_call>{"name":"rag_book_search","arguments":{"query":${jsonString(lastUser)}}}</tool_call>"""
        }

        // 14. DeepSearch web intent (optional online) -> invoke deep_search tool
        if ("deep_search" in availableTools &&
            listOf("deepsearch", "busca en internet", "buscar en web", "noticias", "investiga").any { it in lower }
        ) {
            val cleanQ = lastUser.replace(Regex("(?i)^(deepsearch|busca en internet|investiga)\\s*"), "").trim().ifBlank { lastUser }
            return """<tool_call>{"name":"deep_search","arguments":{"query":${jsonString(cleanQ)}}}</tool_call>"""
        }

        // 15. Direct math expression / JS compute / terminal / workspace files intent
        val mathMatch = Regex("(?i)^(?:calcula|cu[aá]nto es|resuelve)?\\s*([0-9]+(?:\\.[0-9]+)?\\s*[+\\-*/^()]\\s*[0-9.+\\-*/^()\\s]+)\\??$").find(lastUser)
        if (mathMatch != null) {
            val expr = mathMatch.groupValues[1].trim().replace("^", "**")
            if (hasCodeCalc) {
                val jsCode = "const r = ($expr); `Resultado exacto: \${Number(r.toFixed(6))}`;"
                return emitCodeCalc(jsCode)
            }
            if ("shell_exec" in availableTools) {
                return """<tool_call>{"name":"shell_exec","arguments":{"command":${jsonString("js: $expr")}}}</tool_call>"""
            }
        }
        if (lower.startsWith("js:") && hasCodeCalc && "fs." !in lower) {
            val jsBody = lastUser.substringAfter(":").trim()
            if (jsBody.isNotEmpty()) return emitCodeCalc(jsBody)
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

        // 16. Skills & abilities inquiry
        if (listOf("skill", "habilidad", "comandos", "funciones").any { it in lower }) {
            val activeSkillsSection = extractActiveSkillsBlock(systemText)
            return buildString {
                append("**Tareas y herramientas listas 100% sin internet:**\n")
                append("• **Recordatorios y alarmas reales:** `recuérdame en 20 minutos revisar el horno`, `alarma en 1 hora para tomar agua`.\n")
                append("• **Seguridad y enlaces:** `¿es seguro este enlace https://ejemplo.com?`, `genera una contraseña segura de 16 caracteres`, `revisa privacidad: <texto>`.\n")
                append("• **Presentaciones y notas:** `crea una presentación sobre IA: historia, usos, futuro`, `guarda una nota: comprar café`, `mis notas`, `lee nota compras`.\n")
                append("• **Cálculos verificados con código JS:** `500 menos 15%`, `dividir 1200 entre 4 con 10% propina`, `iva 16% de 850`, `interés compuesto 10000 al 12% por 5 años`, `margen de ganancia costo 120 venta 200`, `cuántos días faltan para 2026-12-31`.\n")
                append("• **Utilidades rápidas:** `formatea json: {\"a\":1}`, `base64: hola`, `tira un dado`, `lanza una moneda`, `2 horas a minutos`, `5 km a millas`.\n")
                append("• **Documentos PDF y fotos:** toca 📄 o 🖼 abajo para resumir, crear tarjetas/quiz o leer texto (OCR).")
                if (activeSkillsSection.isNotBlank()) {
                    append("\n\n**Tus Skills activas cargadas:**\n").append(activeSkillsSection)
                }
            }
        }

        // 17. Local privacy / security / API-optional questions
        if (listOf("segur", "privac", "hack", "api", "internet", "offline", "nube", "cloud").any { it in lower }) {
            return buildString {
                append("**MobileBot funciona 100% en tu teléfono y protege tus datos:**\n")
                append("• **Cero nube obligatoria:** chats, PDFs, fotos analizadas y notas viven solo en tu teléfono (`allowBackup=false`).\n")
                append("• **Código aislado en sandbox:** los cálculos corren en JavaScript puro sin acceso a tus archivos ni internet.\n")
                append("• **Sin APIs obligatorias:** instala modelos gratuitos en **Ajustes → Modelos** para conversar sin internet.\n")
                append("• **Protección anti-hackeos:** bloquea *prompt injection*, oculta tokens/contraseñas y pide permiso humano en acciones sensibles.")
            }
        }

        // 17.5 Everyday conversational Spanish (especially natural during local Voice Call mode)
        tryConversationalSpanish(lower)?.let { return it }

        // 17.6 General knowledge & varied everyday questions in preinstalled starter mode
        tryGeneralKnowledgeAnswer(lastUser, lower)?.let { return it }

        // 18. Anti-hallucination grounded response (warm, helpful, local-first)
        val isGreetingOrHelp = listOf("hola", "buenas", "hey", "hi", "que tal", "qué tal", "ayuda", "que puedes hacer", "qué puedes hacer", "en que eres bueno", "en qué eres bueno")
            .any { it in lower }
        return buildString {
            if (isGreetingOrHelp) {
                append("¡Hola! Estoy listo para ayudarte **100% sin internet**.\n\n")
            } else {
                append("Ahora mismo estás usando el **Asistente Preinstalado (0 MB)**, optimizado para herramientas locales sin inventar datos.\n\n")
                append("Para responder **cualquier pregunta abierta** (cultura general, historia, ciencia, redacción libre) 100% sin internet, descarga un modelo compacto en **Ajustes → Modelos** (ej. **Bonsai 1.7B · 236 MB**, **Qwen3.5 0.8B · 507 MB** o **Llama 3.2 1B · 770 MB**). Si tienes internet, también puedes escribir `busca en internet: $lastUser`.\n\n")
            }
            append("**Mientras tanto, puedes pedirme:**\n")
            append("• **Recordatorios y PDF:** `recuérdame en 15 minutos llamar a casa` · `crea una presentación sobre IA: historia, usos, futuro`.\n")
            append("• **Cálculos con código real:** `500 menos 15%` · `dividir 1200 entre 4 con 10% propina` · `interés compuesto 10000 al 12% por 5 años`.\n")
            append("• **Seguridad y utilidades:** `¿es seguro https://ejemplo.com?` · `genera una contraseña segura de 16 caracteres` · `cuántos días faltan para 2026-12-31`.\n")
            append("• **Notas, PDFs y fotos:** `guarda una nota: comprar café`, o toca 📄 / 🖼 abajo para analizar documentos y fotos.")
        }
    }

    private fun emitCodeCalc(jsCode: String): String =
        """<tool_call>{"name":"code_calc","arguments":{"code":${jsonString(jsCode)}}}</tool_call>"""

    /**
     * Public shared deterministic tool extractor used both by [StarterLocalAssistant] and as a
     * pre-LLM fast path in [AgentOrchestrator] so tiny 0.6B–1.7B models never hallucinate dates,
     * arithmetic, missing files, notifications, or system metrics.
     */
    fun extractUnambiguousToolCall(userPrompt: String, availableTools: Set<String>): ParsedToolCall? {
        val xml = extractUnambiguousToolCallXml(userPrompt, availableTools) ?: return null
        return ToolCallParser.extract(xml)
    }

    private fun stripInjectedContext(raw: String): String {
        val markers = listOf(
            "[BÓVEDA_RAG",
            "[BOVEDA_RAG",
            "[MICRO_APP",
            "INSTRUCCIÓN: Si estos fragmentos responden",
        )
        var out = raw
        for (marker in markers) {
            val idx = out.indexOf(marker)
            if (idx >= 0) out = out.substring(0, idx)
        }
        return out.trim()
    }

    private fun extractUnambiguousToolCallXml(userPrompt: String, availableTools: Set<String>): String? {
        val trimmed = stripInjectedContext(userPrompt)
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase()

        tryReplyNotificationToolCall(trimmed, availableTools)?.let { return it }
        tryPersonalMemoryToolCall(trimmed, availableTools)?.let { return it }
        tryAddCalendarEventToolCall(trimmed, availableTools)?.let { return it }
        if ("create_reminder" in availableTools) {
            tryReminderToolCall(trimmed)?.let { return it }
        }
        if ("check_url_safety" in availableTools) {
            tryUrlSafetyToolCall(trimmed)?.let { return it }
        }
        if ("device_system_status" in availableTools &&
            (Regex("\\b(?:ram|almacenamiento|bater[ií]a)\\b").containsMatchIn(lower) ||
                listOf("espacio libre", "memoria del celular", "memoria del teléfono", "memoria libre", "estado del celular", "estado del teléfono", "estado del telefono").any { it in lower })
        ) {
            return """<tool_call>{"name":"device_system_status","arguments":{}}</tool_call>"""
        }
        if ("export_slides_pdf" in availableTools) {
            trySlidesPdfToolCall(trimmed)?.let { return it }
        }
        if ("create_pdf_document" in availableTools) {
            val pdfDocRx = Regex("(?i)^(?:crea|genera|haz|hazme|prepara|exporta)(?:\\s+un)?\\s+(?:informe|reporte|documento|resumen|gu[ií]a|archivo)\\s+(?:en\\s+)?pdf\\s+(?:sobre|de|acerca\\s+de|titulado|llamado|con\\s+t[ií]tulo)\\s*:?\\s*(.+)$")
            pdfDocRx.find(trimmed)?.let { m ->
                val topic = m.groupValues[1]
                    .replace(Regex("(?i)\\s+y\\s+gu[aá]rdalo\\s+en\\s+descargas.*$"), "")
                    .trim()
                    .trim('"', '\'', '.', '?', '!')
                if (topic.isNotBlank()) {
                    val title = topic.replaceFirstChar { it.uppercase() }
                    return """<tool_call>{"name":"create_pdf_document","arguments":{"title":${jsonString(title)},"content":""}}</tool_call>"""
                }
            }
        }
        if ("companion_daily_briefing" in availableTools &&
            listOf("resumen del día", "resumen del dia", "briefing", "qué tengo pendiente hoy", "que tengo pendiente hoy", "cómo va mi día", "como va mi dia", "mi jornada").any { it in lower }
        ) {
            return """<tool_call>{"name":"companion_daily_briefing","arguments":{}}</tool_call>"""
        }
        if ("start_focus_session" in availableTools &&
            listOf("modo enfoque", "pomodoro", "sesión de enfoque", "sesion de enfoque", "concéntrame", "concentrame").any { it in lower }
        ) {
            val mins = Regex("\\b([0-9]{1,3})\\s*(?:min|minutos?)\\b").find(lower)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(5, 180) ?: 25
            val topic = trimmed.replace(Regex("(?i).*?(?:para|sobre|de)\\s+"), "").take(80).ifBlank { "Enfoque HandPilot" }
            return """<tool_call>{"name":"start_focus_session","arguments":{"minutes":$mins,"topic":${jsonString(topic)}}}</tool_call>"""
        }
        if ("habit_streak_tracker" in availableTools &&
            Regex("\\b(?:racha|h[aá]bitos?|diario\\s+r[aá]pido)\\b").containsMatchIn(lower) &&
            "pdf" !in lower
        ) {
            val mode = if (listOf("registra", "completé", "complete", "anota", "hice").any { it in lower }) "log" else "status"
            return """<tool_call>{"name":"habit_streak_tracker","arguments":{"action":${jsonString(mode)},"entry":${jsonString(trimmed.take(160))}}}</tool_call>"""
        }
        if ("create_study_flashcards" in availableTools &&
            listOf("flashcards", "tarjetas de estudio", "quiz de estudio", "examen rápido", "examen rapido", "repaso de").any { it in lower }
        ) {
            val topic = trimmed.replace(Regex("(?i)^.*?(?:flashcards|tarjetas\\s+de\\s+estudio|quiz\\s+de\\s+estudio|repaso)\\s+(?:de\\s+estudio\\s+)?(?:de|sobre)?\\s*"), "").trim().ifBlank { "Estudio general" }
            return """<tool_call>{"name":"create_study_flashcards","arguments":{"topic":${jsonString(topic)}}}</tool_call>"""
        }
        if ("device_files_inspect" in availableTools &&
            listOf("en descargas", "en downloads", "carpeta descargas", "mis descargas", "en documentos", "mis documentos").any { it in lower }
        ) {
            val folder = if ("documentos" in lower) "documents" else "downloads"
            return """<tool_call>{"name":"device_files_inspect","arguments":{"folder":${jsonString(folder)}}}</tool_call>"""
        }
        if ("read_calendar_events" in availableTools &&
            listOf("calendario", "mi agenda", "tengo citas", "qué tengo hoy", "que tengo hoy", "qué tengo mañana", "que tengo manana", "eventos de la semana", "próximos eventos", "proximos eventos").any { it in lower }
        ) {
            val days = if ("hoy" in lower || "mañana" in lower || "manana" in lower) 2 else 7
            return """<tool_call>{"name":"read_calendar_events","arguments":{"days":$days}}</tool_call>"""
        }
        if ("read_recent_notifications" in availableTools &&
            listOf("notificaciones", "mensajes recientes", "qué me escribieron", "que me escribieron", "último whatsapp", "ultimo whatsapp", "último mensaje", "ultimo mensaje").any { it in lower }
        ) {
            val appFilter = when {
                "whatsapp" in lower -> "whatsapp"
                "telegram" in lower -> "telegram"
                "correo" in lower || "gmail" in lower -> "correo"
                else -> ""
            }
            return """<tool_call>{"name":"read_recent_notifications","arguments":{"app":${jsonString(appFilter)}}}</tool_call>"""
        }
        val readFileRegex = Regex("(?i)(?:lee|abre|muestra|ver|resume|resumeme|resúmeme)(?:\\s+(?:mi|el|la))?\\s+(?:nota|archivo|documento|pdf)\\s+([a-zA-Z0-9_./-]+)")
        val readFileMatch = readFileRegex.find(trimmed)
        if ("workspace_read" in availableTools && readFileMatch != null) {
            val rawPath = readFileMatch.groupValues[1].trim()
            val normalizedPath = if ("/" in rawPath || "." in rawPath) rawPath else "notas/$rawPath.md"
            return """<tool_call>{"name":"workspace_read","arguments":{"path":${jsonString(normalizedPath)}}}</tool_call>"""
        }
        if ("code_calc" in availableTools) {
            tryMathOrCodeToolCallXml(trimmed)?.let { return it }
        }
        return null
    }

    private fun tryMathOrCodeToolCallXml(text: String): String? {
        tryLetterCountCodeCall(text)?.let { return it }
        tryJsonValidationCodeCall(text)?.let { return it }
        tryPasswordOrRandomCodeCall(text)?.let { return it }
        tryDateMathCodeCall(text)?.let { return it }
        tryCompoundInterestCodeCall(text)?.let { return it }
        tryProfitMarginCodeCall(text)?.let { return it }
        tryBillSplitCodeCall(text)?.let { return it }
        tryTaxIvaCodeCall(text)?.let { return it }
        tryRuleOfThreeCodeCall(text)?.let { return it }
        tryLoanOrSavingsCodeCall(text)?.let { return it }
        tryBmiCodeCall(text)?.let { return it }
        tryPrimeCheckCodeCall(text)?.let { return it }
        tryBirthYearAgeCodeCall(text)?.let { return it }
        tryPercentageToolOrText(text, hasCodeCalc = true)?.let { return it }
        tryUnitConversionToolOrText(text, hasCodeCalc = true)?.let { return it }
        tryNaturalMathCodeCall(text)?.let { return it }
        return null
    }

    private fun tryConversationalSpanish(lower: String): String? {
        return when {
            listOf("cómo estás", "como estas", "qué tal estás", "que tal estas", "todo bien").any { it in lower } ->
                "¡Todo muy bien por aquí, corriendo al cien por ciento en tu teléfono sin internet! ¿En qué te ayudo hoy?"
            listOf("quién eres", "quien eres", "cómo te llamas", "como te llamas", "cuál es tu nombre", "cual es tu nombre").any { it in lower } ->
                "Soy HandPilot, tu asistente local privado. Vivo directamente en tu celular para ayudarte con cálculos, notas, documentos PDF, imágenes y conversaciones por voz sin depender de la nube."
            listOf("me escuchas", "me oyes", "probando", "prueba de voz", "hola probando").any { it in lower } ->
                "¡Sí, te escucho claro y fuerte! Pregúntame lo que necesites, por ejemplo la hora, un cálculo rápido o algo de tus documentos."
            listOf("buenos días", "buenos dias").any { it in lower } ->
                "¡Buenos días! Estoy listo para ayudarte hoy. ¿Qué vamos a hacer primero?"
            listOf("buenas tardes").any { it in lower } ->
                "¡Buenas tardes! Cuéntame en qué te puedo ayudar."
            listOf("buenas noches").any { it in lower } ->
                "¡Buenas noches! ¿En qué te ayudo antes de terminar el día?"
            listOf("gracias", "muchas gracias", "te agradezco").any { it in lower } ->
                "¡Con mucho gusto! Si necesitas otra cosa, aquí sigo escuchando."
            listOf("adiós", "adios", "hasta luego", "nos vemos", "chao", "bye").any { it in lower } ->
                "¡Hasta luego! Cuando quieras volver a hablar, aquí estaré listo en tu celular."
            listOf("chiste", "cuéntame algo divertido", "cuentame algo divertido", "hazme reír", "hazme reir").any { it in lower } ->
                "¿Por qué la computadora fue al médico? Porque tenía un virus… pero tranquilo, yo corro 100% local y aislado en tu teléfono."
            else -> null
        }
    }

    private fun tryGeneralKnowledgeAnswer(lastUser: String, lower: String): String? {
        val entries: List<Pair<List<String>, String>> = listOf(
            listOf("costa rica") to
                "**Costa Rica** es un país de América Central ubicado entre Nicaragua (al norte) y Panamá (al sur), con costas en el océano Pacífico y el mar Caribe.\n" +
                "• **Capital:** San José · **Idioma:** Español · **Moneda:** Colón costarricense (CRC).\n" +
                "• **Destaca por:** su democracia estable, haber abolido el ejército en 1948, su alta biodiversidad (~5–6% de la biodiversidad mundial en parques nacionales) y el lema *\"¡Pura Vida!\"*.",
            listOf("méxico", "mexico") to
                "**México** es un país de América del Norte que limita con Estados Unidos, Guatemala y Belice.\n" +
                "• **Capital:** Ciudad de México (CDMX) · **Idioma:** Español · **Moneda:** Peso mexicano (MXN).\n" +
                "• **Destaca por:** su historia milenaria (culturas maya, mexica/azteca, zapoteca), su gastronomía Patrimonio de la Humanidad y su diversidad geográfica.",
            listOf("colombia") to
                "**Colombia** es un país en el extremo noroccidental de América del Sur con costas en el Pacífico y el Caribe.\n" +
                "• **Capital:** Bogotá · **Idioma:** Español · **Moneda:** Peso colombiano (COP).\n" +
                "• **Destaca por:** su café, biodiversidad andina y amazónica, y su riqueza cultural y musical.",
            listOf("argentina") to
                "**Argentina** es un país en el extremo sur de América del Sur (Cono Sur).\n" +
                "• **Capital:** Buenos Aires · **Idioma:** Español · **Moneda:** Peso argentino (ARS).\n" +
                "• **Destaca por:** la cordillera de los Andes, la Patagonia, el tango y su tradición literaria y futbolística.",
            listOf("españa", "espana") to
                "**España** es un país situado en el suroeste de Europa, ocupando la mayor parte de la península ibérica.\n" +
                "• **Capital:** Madrid · **Moneda:** Euro (EUR).\n" +
                "• **Destaca por:** su patrimonio histórico, gastronomía, arte y ser cuna del idioma español.",
            listOf("inteligencia artificial", "qué es ia", "que es ia", "qué es la ia", "que es la ia") to
                "La **Inteligencia Artificial (IA)** es la rama de la computación que crea sistemas capaces de realizar tareas que suelen requerir inteligencia humana, como comprender texto, analizar imágenes, responder preguntas y automatizar decisiones.\n" +
                "• En **MobileBot**, los modelos de IA corren **directamente en tu celular** (GGUF/llama.cpp) sin enviar tus datos a la nube.",
            listOf("fotosíntesis", "fotosintesis") to
                "La **fotosíntesis** es el proceso por el cual las plantas, algas y algunas bacterias usan la energía de la luz solar para convertir **agua (H₂O)** y **dióxido de carbono (CO₂)** en **glucosa** (energía) y **oxígeno (O₂)**.",
            listOf("blockchain", "cadena de bloques") to
                "Una **blockchain** (cadena de bloques) es un registro digital distribuido e inmutable donde las transacciones se agrupan en bloques enlazados criptográficamente y verificados por una red de nodos sin necesidad de un intermediario central.",
            listOf("stellar", "xlm") to
                "**Stellar (XLM)** es una red blockchain abierta diseñada para pagos digitales rápidos y de muy bajo costo (liquidación en ~3–5 segundos y comisiones de fracciones de centavo), ideal para transferencias y stablecoins como USDC.",
            listOf("python") to
                "**Python** es un lenguaje de programación de alto nivel, legible y multipropósito muy usado en ciencia de datos, automatización, desarrollo web e inteligencia artificial.",
        )
        val isQuestionLike = listOf("qué es", "que es", "quién es", "quien es", "dónde queda", "donde queda", "dónde está", "donde esta", "explícame", "explicame", "cuéntame sobre", "cuentame sobre", "háblame de", "hablame de", "define ")
            .any { it in lower } || lastUser.trim().endsWith("?")
        if (!isQuestionLike) return null
        for ((keys, answer) in entries) {
            if (keys.any { k -> Regex("\\b${Regex.escape(k)}\\b").containsMatchIn(lower) }) {
                return answer
            }
        }
        return null
    }

    // ---- Everyday Real-Tool Routers (Reminders, Link Safety, Slides PDF, Custom Skills) ----

    private fun tryCustomSkillInvocation(lastUser: String, systemText: String): String? {
        val m = Regex("(?i)^(?:usa|aplica|ejecuta)\\s+(?:mi\\s+|la\\s+)?skill\\s+([a-zA-Z0-9_-]+)\\s*:?\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)
            .find(lastUser) ?: return null
        val skillName = m.groupValues[1].trim()
        val userPayload = m.groupValues[2].trim()
        val skillBlockRegex = Regex(
            "(?is)-\\s*Skill\\s*'${Regex.escape(skillName)}'\\s*\\(([^)]*)\\)\\s*:\\s*\\n([\\s\\S]*?)(?=\\n-\\s*(?:Skill\\s*'|\\w+:)|\\n\\[|\\z)"
        )
        val found = skillBlockRegex.find(systemText)
        if (found != null) {
            val desc = found.groupValues[1].trim()
            val body = found.groupValues[2].trim()
            return buildString {
                appendLine("**Skill activa aplicada: `$skillName`**")
                if (desc.isNotBlank()) appendLine("_${desc}_")
                appendLine()
                if (userPayload.isNotBlank()) {
                    appendLine("**Tu entrada:** $userPayload")
                    appendLine()
                }
                appendLine("**Guía y pasos de tu skill:**")
                appendLine(body)
                append("\nTip: si instalas **Qwen3 0.6B** o **Gemma 3 1B** en **Ajustes → Modelos**, el modelo ejecutará automáticamente cada paso redactando la respuesta completa.")
            }.trim()
        }
        return "No encontré la skill **`$skillName`** activa. Revisa en **Ajustes → Skills y Guidelines** que esté activada."
    }

    private fun extractActiveSkillsBlock(systemText: String): String {
        val idx = systemText.indexOf("[Skills activas del usuario]")
        if (idx < 0) return ""
        return systemText.substring(idx + "[Skills activas del usuario]".length)
            .substringBefore("\n[")
            .trim()
            .lines()
            .filter { it.trim().startsWith("-") }
            .take(6)
            .joinToString("\n")
    }

    private fun tryReplyNotificationToolCall(text: String, availableTools: Set<String>): String? {
        if ("reply_notification" !in availableTools) return null
        val m = Regex(
            "(?i)^(?:resp[oó]ndele|cont[eé]stale|dile|manda\\s+mensaje|env[ií]a\\s+mensaje)\\s+a\\s+([\\p{L}0-9_ .-]{2,35}?)(?:\\s+(?:por|en)\\s+(?:whatsapp|telegram|sms))?\\s*(?:que|:)\\s*(.+)$",
            RegexOption.DOT_MATCHES_ALL,
        ).find(text.trim()) ?: return null
        val recipient = m.groupValues[1].trim()
        val message = m.groupValues[2].trim().trim('"', '\'')
        if (recipient.isBlank() || message.isBlank()) return null
        return """<tool_call>{"name":"reply_notification","arguments":{"recipient":${jsonString(recipient)},"message":${jsonString(message)}}}</tool_call>"""
    }

    private fun tryPersonalMemoryToolCall(text: String, availableTools: Set<String>): String? {
        val trimmed = text.trim()
        val saveMatch = Regex(
            "(?i)^(?:por\\s+favor\\s+)?(?:recuerda\\s+que|anota\\s+en\\s+mi\\s+memoria\\s+que|guarda\\s+en\\s+mi\\s+memoria)\\s*:?\\s*(.+)$",
            RegexOption.DOT_MATCHES_ALL,
        ).find(trimmed)
        if (saveMatch != null && "save_personal_memory" in availableTools) {
            val fact = saveMatch.groupValues[1].trim()
            if (fact.isNotEmpty()) {
                return """<tool_call>{"name":"save_personal_memory","arguments":{"fact":${jsonString(fact)}}}</tool_call>"""
            }
        }
        val forgetMatch = Regex(
            "(?i)^(?:olvida(?:\\s+lo\\s+de|\\s+que)?|borra\\s+de\\s+mi\\s+memoria(?:\\s+lo\\s+de)?)\\s*:?\\s*(.+)$",
            RegexOption.DOT_MATCHES_ALL,
        ).find(trimmed)
        if (forgetMatch != null && "forget_personal_memory" in availableTools) {
            val query = forgetMatch.groupValues[1].trim().trimEnd('?', '.')
            if (query.isNotEmpty()) {
                return """<tool_call>{"name":"forget_personal_memory","arguments":{"query":${jsonString(query)}}}</tool_call>"""
            }
        }
        val recallMatch = Regex(
            "(?i)^(?:¿)?(?:qu[eé]\\s+recuerdas(?:\\s+de|\\s+sobre)?|mis\\s+recuerdos|busca\\s+en\\s+mi\\s+memoria|cu[aá]ndo\\s+vence(?:\\s+mi)?)\\s*(.*)$",
            RegexOption.DOT_MATCHES_ALL,
        ).find(trimmed)
        if (recallMatch != null && "recall_personal_memory" in availableTools) {
            val query = recallMatch.groupValues[1].trim().trimEnd('?', '.')
            return """<tool_call>{"name":"recall_personal_memory","arguments":{"query":${jsonString(query)}}}</tool_call>"""
        }
        return null
    }

    private fun tryAddCalendarEventToolCall(text: String, availableTools: Set<String>): String? {
        if ("add_calendar_event" !in availableTools) return null
        val lower = text.lowercase()
        val hasCalendarCue = listOf("calendario", "agenda una cita", "agenda una reunión", "agenda una reunion", "crea un evento", "agregar evento", "añade un evento", "anade un evento")
            .any { it in lower }
        if (!hasCalendarCue) return null
        val schedule = SpanishDateTimeParser.parseMinutesFromNow(text) ?: return null
        val cleanTitle = text
            .replace(Regex("(?i)^(?:por\\s+favor\\s+)?(?:agrega|a[nñ]ade|crea|pon|agenda)(?:\\s+(?:un\\s+evento|una\\s+cita|una\\s+reuni[oó]n))?(?:\\s+(?:en|al)\\s+(?:mi\\s+)?calendario)?\\s*:?\\s*"), "")
            .replace(schedule.matchedSpan, "")
            .replace(Regex("(?i)^(?:para|de|sobre|:|\\s)+"), "")
            .trim()
            .ifBlank { "Evento MobileBot" }
        return """<tool_call>{"name":"add_calendar_event","arguments":{"title":${jsonString(cleanTitle)},"minutes_from_now":${schedule.minutesFromNow},"when_label":${jsonString(schedule.humanSummary)}}}</tool_call>"""
    }

    private fun tryReminderToolCall(text: String): String? {
        val clean = text.lowercase()
        if (!listOf("recuérdame", "recuerdame", "recordatorio", "alarma", "avísame", "avisame").any { it in clean }) {
            return null
        }
        val schedule = SpanishDateTimeParser.parseMinutesFromNow(text) ?: return null
        val rawTitle = text
            .replace(Regex("(?i)^(?:por\\s+favor\\s+)?(?:recu[eé]rdame|av[ií]same|pon(?:me)?\\s+una?\\s+alarma|crea\\s+un\\s+recordatorio|recordatorio|alarma)\\s*"), "")
            .replace(schedule.matchedSpan, "")
            .replace(Regex("(?i)^(?:para|de|que|:|\\s)+"), "")
            .trim()
            .ifBlank { "Recordatorio MobileBot" }
        return """<tool_call>{"name":"create_reminder","arguments":{"title":${jsonString(rawTitle)},"minutes":${schedule.minutesFromNow}}}</tool_call>"""
    }

    private fun tryUrlSafetyToolCall(text: String): String? {
        val urlMatch = Regex("(https?://[^\\s)\"']+)", RegexOption.IGNORE_CASE).find(text) ?: return null
        val lower = text.lowercase()
        val securityCues = listOf("segur", "revisa", "phishing", "enlace", "link", "url", "peligros", "confiable", "audita", "verifica")
        if (!securityCues.any { it in lower }) return null
        val url = urlMatch.groupValues[1].trimEnd('.', ',', ';', '?', '!')
        return """<tool_call>{"name":"check_url_safety","arguments":{"url":${jsonString(url)}}}</tool_call>"""
    }

    private fun trySlidesPdfToolCall(text: String): String? {
        val m = Regex(
            "(?i)^(?:crea|genera|haz|hazme|prepara)(?:\\s+una?)?\\s+(?:presentaci[oó]n|diapositivas|slides|pdf\\s+de\\s+presentaci[oó]n)(?:\\s+(?:pdf|en\\s+pdf))?(?:\\s+(?:sobre|de|acerca\\s+de))?\\s*:?\\s*(.+)$",
            RegexOption.DOT_MATCHES_ALL,
        ).find(text) ?: return null
        val body = m.groupValues[1].trim()
        if (body.isBlank()) return null
        val parts = body.split(":", limit = 2)
        val title = parts[0].trim().ifBlank { "Presentación MobileBot" }
        val points = if (parts.size > 1) parts[1].trim() else ""
        return """<tool_call>{"name":"export_slides_pdf","arguments":{"title":${jsonString(title)},"points":${jsonString(points)}}}</tool_call>"""
    }

    // ---- Everyday Real-Code Compute & Verification Generators ----

    private fun tryPasswordOrRandomCodeCall(text: String): String? {
        val lower = text.lowercase()
        if (listOf("contraseña", "contrasena", "password", "clave segura").any { it in lower } &&
            listOf("genera", "crea", "dame", "haz", "nueva").any { it in lower }
        ) {
            val len = Regex("\\b([0-9]{1,2})\\b").find(lower)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(8, 64) ?: 16
            val jsCode = buildString {
                append("const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%&*_-+='; ")
                append("let out = ''; for (let i = 0; i < $len; i++) out += chars[Math.floor(Math.random() * chars.length)]; ")
                append("`Contraseña segura ($len caracteres, generada 100% offline):\\n\\`\\`\\`text\\n\${out}\\n\\`\\`\\``;")
            }
            return emitCodeCalc(jsCode)
        }
        if ("pin" in lower && listOf("genera", "crea", "dame", "aleatorio").any { it in lower }) {
            val len = Regex("\\b([0-9]{1,2})\\b").find(lower)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(4, 12) ?: 6
            val jsCode = "let p = ''; for (let i = 0; i < $len; i++) p += Math.floor(Math.random() * 10); " +
                "`PIN numérico aleatorio ($len dígitos): **\${p}**`;"
            return emitCodeCalc(jsCode)
        }
        if (listOf("tira un dado", "lanza un dado", "tirar dado", "lanzar dado").any { it in lower }) {
            val sides = Regex("\\bd([0-9]{1,3})\\b|([0-9]{1,3})\\s*caras").find(lower)
                ?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }?.toIntOrNull()?.coerceIn(2, 100) ?: 6
            return emitCodeCalc("const r = Math.floor(Math.random() * $sides) + 1; `Dado de $sides caras: **\${r}**`;")
        }
        if (listOf("lanza una moneda", "tira una moneda", "cara o cruz", "volado").any { it in lower }) {
            return emitCodeCalc("const r = Math.random() < 0.5 ? 'Cara' : 'Cruz'; `Lanzamiento de moneda: **\${r}**`;")
        }
        val randMatch = Regex("(?i)(?:n[uú]mero\\s+)?aleatorio\\s+entre\\s+(-?[0-9]+)\\s+y\\s+(-?[0-9]+)").find(lower)
        if (randMatch != null) {
            val a = randMatch.groupValues[1].toIntOrNull() ?: return null
            val b = randMatch.groupValues[2].toIntOrNull() ?: return null
            val min = minOf(a, b)
            val max = maxOf(a, b)
            return emitCodeCalc("const r = Math.floor(Math.random() * (${max - min + 1})) + $min; `Número aleatorio entre $min y $max: **\${r}**`;")
        }
        return null
    }

    private fun tryDateMathCodeCall(text: String): String? {
        val lower = text.lowercase()
        val betweenMatch = Regex("(?i)d[ií]as\\s+entre\\s+([0-9]{4}-[0-9]{2}-[0-9]{2})\\s+y\\s+([0-9]{4}-[0-9]{2}-[0-9]{2})").find(text)
        if (betweenMatch != null) {
            val d1 = betweenMatch.groupValues[1]
            val d2 = betweenMatch.groupValues[2]
            val jsCode = "const a = new Date('$d1' + 'T00:00:00Z'), b = new Date('$d2' + 'T00:00:00Z'); " +
                "const diff = Math.round(Math.abs(b - a) / 86400000); " +
                "`Entre $d1 y $d2 hay **\${diff} días** (aprox. \${(diff / 7).toFixed(1)} semanas).`;"
            return emitCodeCalc(jsCode)
        }
        val untilMatch = Regex("(?i)cu[aá]ntos\\s+d[ií]as\\s+(?:faltan|quedan)\\s+para\\s+(?:el\\s+)?([0-9]{4}-[0-9]{2}-[0-9]{2})").find(text)
        if (untilMatch != null) {
            val target = untilMatch.groupValues[1]
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val jsCode = "const hoy = new Date('$today' + 'T00:00:00Z'), meta = new Date('$target' + 'T00:00:00Z'); " +
                "const diff = Math.round((meta - hoy) / 86400000); " +
                "diff >= 0 ? `Faltan **\${diff} días** para el $target (desde hoy $today).` : `La fecha $target fue hace **\${Math.abs(diff)} días**.`;"
            return emitCodeCalc(jsCode)
        }
        val addDaysMatch = Regex("(?i)(?:qu[eé]\\s+fecha\\s+ser[aá]|fecha)\\s+en\\s+([0-9]+)\\s+d[ií]as").find(lower)
        if (addDaysMatch != null) {
            val days = addDaysMatch.groupValues[1].toIntOrNull() ?: return null
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val jsCode = "const d = new Date('$today' + 'T00:00:00Z'); d.setUTCDate(d.getUTCDate() + $days); " +
                "`En $days días (desde $today) será **\${d.toISOString().slice(0, 10)}**.`;"
            return emitCodeCalc(jsCode)
        }
        return null
    }

    private fun tryCompoundInterestCodeCall(text: String): String? {
        val clean = text.lowercase().replace(",", ".")
        if ("interés compuesto" !in clean && "interes compuesto" !in clean) return null
        val principal = Regex("(?:compuesto|de|capital)\\s+\\$?([0-9]+(?:\\.[0-9]+)?)").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val rate = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*%").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val years = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*a[nñ]os?").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val jsCode = buildString {
            append("const P = $principal, r = $rate / 100, t = $years; ")
            append("const finalAmt = +(P * Math.pow(1 + r, t)).toFixed(2); ")
            append("const ganancia = +(finalAmt - P).toFixed(2); ")
            append("`Interés compuesto (\${rate}% anual durante \${t} años):\\n• Capital inicial: \${P}\\n• Ganancia generada: +\${ganancia}\\n• Monto final: **\${finalAmt}**`;")
        }
        return emitCodeCalc(jsCode)
    }

    private fun tryProfitMarginCodeCall(text: String): String? {
        val clean = text.lowercase().replace(",", ".")
        if ("margen" !in clean && "ganancia" !in clean) return null
        val cost = Regex("(?:costo|coste|compra)\\s*:?\\s*\\$?([0-9]+(?:\\.[0-9]+)?)").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val sale = Regex("(?:venta|precio)\\s*:?\\s*\\$?([0-9]+(?:\\.[0-9]+)?)").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        if (cost <= 0.0 || sale <= 0.0) return null
        val jsCode = buildString {
            append("const costo = $cost, venta = $sale; ")
            append("const ganancia = +(venta - costo).toFixed(2); ")
            append("const margen = +((ganancia / venta) * 100).toFixed(2); ")
            append("const markup = +((ganancia / costo) * 100).toFixed(2); ")
            append("`Análisis de margen:\\n• Ganancia neta: \${ganancia}\\n• Margen sobre venta: **\${margen}%**\\n• Recargo sobre costo (markup): **\${markup}%**`;")
        }
        return emitCodeCalc(jsCode)
    }

    private fun tryBillSplitCodeCall(text: String): String? {
        val clean = text.lowercase().replace(",", ".")
        if (!Regex("\\b(?:divid(?:ir|imos|e|a)|repart(?:ir|imos|e|a))\\b").containsMatchIn(clean)) return null
        val m = Regex("(?:divid(?:ir|imos|e|a)|repart(?:ir|imos|e|a))\\s+(?:una?\\s+cuenta\\s+de\\s+|cuenta\\s+de\\s+)?\\$?([0-9]+(?:\\.[0-9]+)?)\\s+(?:entre|para)\\s+([0-9]+)(?:\\s+personas?)?(?:.*?([0-9]+(?:\\.[0-9]+)?)\\s*%\\s*(?:de\\s+)?propina)?").find(clean)
            ?: return null
        val total = m.groupValues[1].toDoubleOrNull() ?: return null
        val people = m.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: return null
        val tipPct = m.groupValues[3].toDoubleOrNull() ?: 0.0
        val jsCode = buildString {
            append("const cuenta = $total, personas = $people, propinaPct = $tipPct; ")
            append("const propina = +(cuenta * propinaPct / 100).toFixed(2); ")
            append("const totalFinal = +(cuenta + propina).toFixed(2); ")
            append("const porPersona = +(totalFinal / personas).toFixed(2); ")
            append("`Cuenta: \${cuenta}\\nPropina (\${propinaPct}%): \${propina}\\nTotal: \${totalFinal}\\nCada persona (\${personas}): \${porPersona}`;")
        }
        return emitCodeCalc(jsCode)
    }

    private fun tryTaxIvaCodeCall(text: String): String? {
        val clean = text.lowercase().replace(",", ".")
        if (!Regex("\\b(?:iva|impuestos?)\\b").containsMatchIn(clean)) return null
        val removeMode = listOf("quitar", "sin iva", "desglosa", "extraer", "neto").any { it in clean }
        val pctMatch = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*%").find(clean)
        val rate = pctMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 16.0
        val stripped = if (pctMatch != null) clean.replace(pctMatch.value, " ") else clean
        val amount = Regex("\\$?([0-9]+(?:\\.[0-9]+)?)").find(stripped)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val jsCode = if (removeMode) {
            "const total = $amount, tasa = $rate; const base = +(total / (1 + tasa/100)).toFixed(2); const iva = +(total - base).toFixed(2); " +
                "`Desglose IVA (\${tasa}%):\\n• Base sin IVA: \${base}\\n• IVA: \${iva}\\n• Total original: \${total}`;"
        } else {
            "const base = $amount, tasa = $rate; const iva = +(base * tasa / 100).toFixed(2); const total = +(base + iva).toFixed(2); " +
                "`Cálculo de IVA (\${tasa}%):\\n• Subtotal: \${base}\\n• IVA: +\${iva}\\n• Total con IVA: \${total}`;"
        }
        return emitCodeCalc(jsCode)
    }

    private fun tryRuleOfThreeCodeCall(text: String): String? {
        val clean = text.lowercase().replace(",", ".")
        val explicitRule3 = "regla de 3" in clean || "regla de tres" in clean
        val proportionalPhrase = Regex("\\bsi\\s+[0-9]+(?:\\.[0-9]+)?\\s+.{1,40}\\b(?:cuestan|valen|equivalen?|son|tardan|hacen|rigen|pesan|miden)\\b").containsMatchIn(clean)
        if (!explicitRule3 && !proportionalPhrase) return null
        val nums = Regex("[0-9]+(?:\\.[0-9]+)?").findAll(clean.replace("regla de 3", "")).mapNotNull { it.value.toDoubleOrNull() }.toList()
        if (nums.size < 3 || nums[0] == 0.0) return null
        val (a, b, c) = Triple(nums[0], nums[1], nums[2])
        val jsCode = "const a = $a, b = $b, c = $c; const x = +((b * c) / a).toFixed(2); " +
            "`Regla de 3 simple:\\nSi \${a} → \${b}, entonces \${c} → \${x}`;"
        return emitCodeCalc(jsCode)
    }

    private fun tryLoanOrSavingsCodeCall(text: String): String? {
        val clean = text.lowercase().replace(",", ".")
        if (listOf("préstamo", "prestamo", "crédito", "credito", "cuota").any { it in clean }) {
            val amount = Regex("(?:pr[eé]stamo|cr[eé]dito|monto|de)\\s+\\$?([0-9]+(?:\\.[0-9]+)?)").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
            val months = Regex("([0-9]+)\\s*(?:meses|cuotas)").find(clean)?.groupValues?.get(1)?.toIntOrNull()?.coerceAtLeast(1) ?: return null
            val annualRate = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*%").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val jsCode = buildString {
                append("const P = $amount, n = $months, anual = $annualRate, r = (anual / 100) / 12; ")
                append("const cuota = r === 0 ? +(P / n).toFixed(2) : +((P * r * Math.pow(1+r, n)) / (Math.pow(1+r, n) - 1)).toFixed(2); ")
                append("const total = +(cuota * n).toFixed(2); const interes = +(total - P).toFixed(2); ")
                append("`Simulación de préstamo:\\n• Monto: \${P} a \${n} meses (\${anual}% anual)\\n• Cuota mensual: \${cuota}\\n• Interés total: \${interes}\\n• Total a pagar: \${total}`;")
            }
            return emitCodeCalc(jsCode)
        }
        if ("ahorr" in clean) {
            val monthly = Regex("([0-9]+(?:\\.[0-9]+)?)").find(clean)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
            val months = Regex("([0-9]+)\\s*meses").find(clean)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("([0-9]+)\\s*a[nñ]os").find(clean)?.groupValues?.get(1)?.toIntOrNull()?.times(12)
                ?: return null
            val jsCode = "const mensual = $monthly, meses = $months, total = +(mensual * meses).toFixed(2); " +
                "`Plan de ahorro:\\n• Aporte mensual: \${mensual} durante \${meses} meses\\n• Total ahorrado (sin interés): \${total}`;"
            return emitCodeCalc(jsCode)
        }
        return null
    }

    private fun tryBmiCodeCall(text: String): String? {
        val clean = text.lowercase().replace(",", ".")
        if ("imc" !in clean && "masa corporal" !in clean) return null
        val nums = Regex("[0-9]+(?:\\.[0-9]+)?").findAll(clean).mapNotNull { it.value.toDoubleOrNull() }.toList()
        if (nums.size < 2) return null
        val weight = nums[0]
        val rawHeight = nums[1]
        val heightM = if (rawHeight > 3.0) rawHeight / 100.0 else rawHeight
        if (weight <= 0.0 || heightM <= 0.3) return null
        val jsCode = buildString {
            append("const peso = $weight, altura = $heightM; ")
            append("const imc = +(peso / (altura * altura)).toFixed(1); ")
            append("const cat = imc < 18.5 ? 'Bajo peso' : imc < 25 ? 'Peso normal' : imc < 30 ? 'Sobrepeso' : 'Obesidad'; ")
            append("`IMC calculado: \${imc} (\${cat})\\nReferencia OMS orientativa (no sustituye consulta médica).`;")
        }
        return emitCodeCalc(jsCode)
    }

    private fun tryPrimeCheckCodeCall(text: String): String? {
        val clean = text.lowercase()
        if ("primo" !in clean) return null
        val n = Regex("\\b([0-9]{1,12})\\b").find(clean)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val jsCode = buildString {
            append("const n = $n; let div = null; ")
            append("if (n < 2) div = 1; else { for (let i = 2; i * i <= n; i++) { if (n % i === 0) { div = i; break; } } } ")
            append("div === null ? `\${n} SÍ es un número primo (verificado hasta √\${n}).` : (n < 2 ? `\${n} NO es primo.` : `\${n} NO es primo: es divisible entre \${div} (\${div} × \${n / div}).`);")
        }
        return emitCodeCalc(jsCode)
    }

    private fun tryJsonValidationCodeCall(text: String): String? {
        val m = Regex("(?i)^(verifica|valida|comprueba|formatea)\\s+json\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL).find(text)
            ?: return null
        val verb = m.groupValues[1].lowercase()
        val payload = m.groupValues[2].trim()
        val jsCode = buildString {
            append("const raw = ${jsonString(payload)}; ")
            append("try { const obj = JSON.parse(raw); ")
            append("const tipo = Array.isArray(obj) ? `Arreglo (\${obj.length} elementos)` : (obj && typeof obj === 'object' ? `Objeto (\${Object.keys(obj).length} claves: \${Object.keys(obj).slice(0,8).join(', ')})` : typeof obj); ")
            if (verb == "formatea") {
                append("const pretty = JSON.stringify(obj, null, 2); ")
                append("`JSON VÁLIDO ✓ (\${tipo})\\n\\`\\`\\`json\\n\${pretty}\\n\\`\\`\\``; ")
            } else {
                append("`JSON VÁLIDO ✓\\n• Estructura: \${tipo}`; ")
            }
            append("} catch (e) { `JSON INVÁLIDO ✗\\n• Error: \${e.message}`; }")
        }
        return emitCodeCalc(jsCode)
    }

    private fun tryBirthYearAgeCodeCall(text: String): String? {
        val clean = text.lowercase()
        if (!Regex("\\b(?:nac[ií]|nacido|naciste|edad|a[nñ]os\\s+tengo)\\b").containsMatchIn(clean)) return null
        val year = Regex("\\b(19[2-9][0-9]|20[0-2][0-9])\\b").find(clean)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val currentYear = SimpleDateFormat("yyyy", Locale.US).format(Date()).toIntOrNull() ?: 2026
        if (year > currentYear) return null
        val jsCode = "const anioNac = $year, actual = $currentYear, edad = actual - anioNac; " +
            "`Si naciste en \${anioNac}, en \${actual} cumples \${edad} años (o tienes \${edad - 1} si aún no pasa tu cumpleaños).`;"
        return emitCodeCalc(jsCode)
    }

    private fun tryPercentageToolOrText(text: String, hasCodeCalc: Boolean): String? {
        val clean = text.replace(",", ".")
        // Pattern A: "500 menos 15%", "500 más 16%", "850 con 20% de descuento", "cuesta 24500 y tiene 35% de descuento"
        val deltaRegex = Regex("(?i)(?:cu[aá]nto\\s+es\\s+|calcula\\s+|precio\\s+|vale\\s+|cuesta\\s+)?\\$?([0-9]+(?:\\.[0-9]+)?)\\s+(?:(y\\s+tiene|menos|m[aá]s|mas|con))\\s+(?:un\\s+)?([0-9]+(?:\\.[0-9]+)?)\\s*%(?:\\s+(?:de\\s+)?(descuento|propina|iva|aumento))?")
        deltaRegex.find(clean)?.let { dm ->
            val base = dm.groupValues[1].toDoubleOrNull() ?: return@let
            val op = dm.groupValues[2].lowercase()
            val pct = dm.groupValues[3].toDoubleOrNull() ?: return@let
            val label = dm.groupValues[4].lowercase()
            val isSubtract = op == "menos" || label == "descuento"
            if (hasCodeCalc) {
                val jsCode = if (isSubtract) {
                    "const base = $base, pct = $pct, desc = +(base * pct / 100).toFixed(2), total = +(base - desc).toFixed(2); " +
                        "`Precio original: \${base}\\nDescuento (-\${pct}%): -\${desc}\\nTotal final: **\${total}**`;"
                } else {
                    "const base = $base, pct = $pct, inc = +(base * pct / 100).toFixed(2), total = +(base + inc).toFixed(2); " +
                        "`Monto base: \${base}\\nAumento (+\${pct}%): +\${inc}\\nTotal final: **\${total}**`;"
                }
                return emitCodeCalc(jsCode)
            }
            val diff = base * pct / 100.0
            return if (isSubtract) {
                "**Cálculo con descuento:**\n• Base: **${fmtNum(base)}**\n• -${fmtNum(pct)}%: **-${fmtNum(diff)}**\n• Total final: **${fmtNum(base - diff)}**"
            } else {
                "**Cálculo con aumento:**\n• Base: **${fmtNum(base)}**\n• +${fmtNum(pct)}%: **+${fmtNum(diff)}**\n• Total final: **${fmtNum(base + diff)}**"
            }
        }

        // Pattern B: "20% de 450", "descuento 30% de 1000", "18% de propina sobre 47850"
        val pctRegex = Regex("(?i)(?:cu[aá]nto\\s+es\\s+|calcula\\s+)?(?:(descuento|propina)\\s+(?:de\\s+|del\\s+)?)?([0-9]+(?:\\.[0-9]+)?)\\s*%\\s*(?:(?:de|del)\\s+(propina|descuento|iva)\\s+)?(?:de|del|sobre|para)\\s*\\$?([0-9]+(?:\\.[0-9]+)?)")
        val m = pctRegex.find(clean) ?: return null
        val kind = (m.groupValues[1].ifBlank { m.groupValues[3] }).lowercase()
        val pct = m.groupValues[2].toDoubleOrNull() ?: return null
        val base = m.groupValues[4].toDoubleOrNull() ?: return null
        if (hasCodeCalc) {
            val jsCode = when (kind) {
                "descuento" ->
                    "const base = $base, pct = $pct, desc = +(base * pct / 100).toFixed(2), total = +(base - desc).toFixed(2); " +
                        "`Precio original: \${base}\\nDescuento (\${pct}%): -\${desc}\\nTotal a pagar: \${total}`;"
                "propina" ->
                    "const base = $base, pct = $pct, tip = +(base * pct / 100).toFixed(2), total = +(base + tip).toFixed(2); " +
                        "`Cuenta: \${base}\\nPropina (\${pct}%): +\${tip}\\nTotal final: \${total}`;"
                else ->
                    "const base = $base, pct = $pct, val = +(base * pct / 100).toFixed(2); " +
                        "`El \${pct}% de \${base} es \${val}\\nCon descuento (-\${pct}%): \${+(base - val).toFixed(2)}\\nCon aumento (+\${pct}%): \${+(base + val).toFixed(2)}`;"
            }
            return emitCodeCalc(jsCode)
        }
        val amount = base * pct / 100.0
        return when (kind) {
            "descuento" -> "**Cálculo de descuento exacto:**\n• Precio original: **${fmtNum(base)}**\n• Descuento (${fmtNum(pct)}%): **-${fmtNum(amount)}**\n• Total a pagar: **${fmtNum(base - amount)}**"
            "propina" -> "**Cálculo de propina exacto:**\n• Cuenta: **${fmtNum(base)}**\n• Propina (${fmtNum(pct)}%): **+${fmtNum(amount)}**\n• Total final: **${fmtNum(base + amount)}**"
            else -> "**Porcentaje exacto:**\n• El **${fmtNum(pct)}%** de **${fmtNum(base)}** es **${fmtNum(amount)}**\n• Con descuento (-${fmtNum(pct)}%): **${fmtNum(base - amount)}**\n• Con aumento (+${fmtNum(pct)}%): **${fmtNum(base + amount)}**"
        }
    }

    private fun tryLetterCountCodeCall(text: String): String? {
        val letterRx = Regex("(?i)cu[aá]ntas\\s+(?:veces\\s+aparece|hay)\\s+(?:la\\s+)?letra\\s+[\"']?([a-zñáéíóú])[\"']?\\s+en\\s+(?:la\\s+palabra\\s+)?[\"']?([a-zñáéíóú]+)[\"']?")
        letterRx.find(text)?.let { m ->
            val letter = m.groupValues[1].lowercase()
            val word = m.groupValues[2].lowercase()
            val jsCode = "const w = ${jsonString(word)}, c = ${jsonString(letter)}, count = w.split(c).length - 1; " +
                "`La letra '\${c}' aparece exactamente **\${count} veces** en \"\${w}\".`;"
            return emitCodeCalc(jsCode)
        }
        val vowelRx = Regex("(?i)cu[aá]ntas\\s+vocales\\s+tiene\\s+(?:la\\s+palabra\\s+|la\\s+frase\\s+)?[\"']?([^\"'?]+)[\"']?\\??$")
        vowelRx.find(text)?.let { m ->
            val word = m.groupValues[1].trim()
            if (word.isNotBlank()) {
                val jsCode = "const s = ${jsonString(word)}; const matches = s.match(/[aeiouáéíóúü]/gi) || []; " +
                    "`\"${'$'}{s}\" tiene exactamente **${'$'}{matches.length} vocales** (${'$'}{matches.join(', ')}).`;"
                return emitCodeCalc(jsCode)
            }
        }
        val charCountRx = Regex("(?i)cu[aá]nt(?:os|as)\\s+(?:caracteres|letras)\\s+tiene\\s+(?:la\\s+palabra\\s+)?[\"']?([^\"'?]+)[\"']?\\??$")
        charCountRx.find(text)?.let { m ->
            val word = m.groupValues[1].trim()
            if (word.isNotBlank() && ' ' !in word) {
                val jsCode = "const w = ${jsonString(word)}; `La palabra \"\${w}\" tiene exactamente **\${w.length} letras**.`;"
                return emitCodeCalc(jsCode)
            }
        }
        val wordsRx = Regex("(?i)cu[aá]ntas\\s+palabras\\s+tiene\\s*:?\\s*(.+)$")
        wordsRx.find(text)?.let { m ->
            val target = m.groupValues[1].trim().trim('"', '\'', '?')
            if (target.isNotBlank()) {
                val jsCode = "const t = ${jsonString(target)}.trim(); const parts = t ? t.split(/\\s+/) : []; " +
                    "`El texto tiene exactamente **\${parts.length} palabras**.`;"
                return emitCodeCalc(jsCode)
            }
        }
        return null
    }

    private fun tryUnitConversionToolOrText(text: String, hasCodeCalc: Boolean): String? {
        val clean = text.lowercase().replace(",", ".")
        val unitToken = "(?:km/h|m/s|mph|km|kil[oó]metros?|mi|millas?|m|metros?|ft|pies?|cm|cent[ií]metros?|in|pulgadas?|kg|kilos?|kilogramos?|g|gramos?|oz|onzas?|lb|libras?|grados?\\s+celsius|grados?\\s+cent[ií]grados?|grados?\\s+fahrenheit|c|°c|celsius|f|°f|fahrenheit|l|litros?|ml|mililitros?|tazas?|tb|gb|mb|kb|d[ií]as?|horas?|hrs?|minutos?|min|segundos?|seg)"
        val rx = Regex("(?:convierte\\s+|cu[aá]nto\\s+(?:es|son)\\s+)?(-?[0-9]+(?:\\.[0-9]+)?)\\s*($unitToken)\\s+(?:a|en)\\s+($unitToken)(?=\\s|[?.!,;]|$)")
        val m = rx.find(clean) ?: return null
        val value = m.groupValues[1].toDoubleOrNull() ?: return null
        val from = normalizeUnit(m.groupValues[2])
        val to = normalizeUnit(m.groupValues[3])
        val formulaJs: String = when (from to to) {
            "km" to "mi" -> "v * 0.621371"
            "mi" to "km" -> "v / 0.621371"
            "m" to "ft" -> "v * 3.28084"
            "ft" to "m" -> "v / 3.28084"
            "cm" to "in" -> "v / 2.54"
            "in" to "cm" -> "v * 2.54"
            "cm" to "ft" -> "v / 30.48"
            "ft" to "cm" -> "v * 30.48"
            "kg" to "lb" -> "v * 2.20462"
            "lb" to "kg" -> "v / 2.20462"
            "kg" to "g" -> "v * 1000"
            "g" to "kg" -> "v / 1000"
            "oz" to "g" -> "v * 28.3495"
            "g" to "oz" -> "v / 28.3495"
            "c" to "f" -> "v * 9 / 5 + 32"
            "f" to "c" -> "(v - 32) * 5 / 9"
            "l" to "ml" -> "v * 1000"
            "ml" to "l" -> "v / 1000"
            "tazas" to "ml" -> "v * 236.588"
            "ml" to "tazas" -> "v / 236.588"
            "tb" to "gb" -> "v * 1024"
            "gb" to "tb" -> "v / 1024"
            "gb" to "mb" -> "v * 1024"
            "mb" to "gb" -> "v / 1024"
            "mb" to "kb" -> "v * 1024"
            "kb" to "mb" -> "v / 1024"
            "dias" to "h" -> "v * 24"
            "h" to "dias" -> "v / 24"
            "h" to "min" -> "v * 60"
            "min" to "h" -> "v / 60"
            "min" to "s" -> "v * 60"
            "s" to "min" -> "v / 60"
            "h" to "s" -> "v * 3600"
            "s" to "h" -> "v / 3600"
            "km/h" to "m/s" -> "v / 3.6"
            "m/s" to "km/h" -> "v * 3.6"
            "km/h" to "mph" -> "v * 0.621371"
            "mph" to "km/h" -> "v / 0.621371"
            else -> return null
        }
        if (hasCodeCalc) {
            val jsCode = "const v = $value; const res = +($formulaJs).toFixed(2); `\${v} $from = \${res} $to`;"
            return emitCodeCalc(jsCode)
        }
        val result: Double = when (from to to) {
            "km" to "mi" -> value * 0.621371
            "mi" to "km" -> value / 0.621371
            "m" to "ft" -> value * 3.28084
            "ft" to "m" -> value / 3.28084
            "cm" to "in" -> value / 2.54
            "in" to "cm" -> value * 2.54
            "cm" to "ft" -> value / 30.48
            "ft" to "cm" -> value * 30.48
            "kg" to "lb" -> value * 2.20462
            "lb" to "kg" -> value / 2.20462
            "kg" to "g" -> value * 1000.0
            "g" to "kg" -> value / 1000.0
            "oz" to "g" -> value * 28.3495
            "g" to "oz" -> value / 28.3495
            "c" to "f" -> value * 9.0 / 5.0 + 32.0
            "f" to "c" -> (value - 32.0) * 5.0 / 9.0
            "l" to "ml" -> value * 1000.0
            "ml" to "l" -> value / 1000.0
            "tazas" to "ml" -> value * 236.588
            "ml" to "tazas" -> value / 236.588
            "tb" to "gb" -> value * 1024.0
            "gb" to "tb" -> value / 1024.0
            "gb" to "mb" -> value * 1024.0
            "mb" to "gb" -> value / 1024.0
            "mb" to "kb" -> value * 1024.0
            "kb" to "mb" -> value / 1024.0
            "dias" to "h" -> value * 24.0
            "h" to "dias" -> value / 24.0
            "h" to "min" -> value * 60.0
            "min" to "h" -> value / 60.0
            "min" to "s" -> value * 60.0
            "s" to "min" -> value / 60.0
            "h" to "s" -> value * 3600.0
            "s" to "h" -> value / 3600.0
            "km/h" to "m/s" -> value / 3.6
            "m/s" to "km/h" -> value * 3.6
            "km/h" to "mph" -> value * 0.621371
            "mph" to "km/h" -> value / 0.621371
            else -> return null
        }
        return "**Conversión exacta:**\n• **${fmtNum(value)} $from** = **${fmtNum(result)} $to**"
    }

    private fun tryNaturalMathCodeCall(text: String): String? {
        val sqrtMatch = Regex("(?i)ra[ií]z(?:\\s+cuadrada)?\\s+(?:de\\s+)?([0-9]+(?:\\.[0-9]+)?)").find(text)
        if (sqrtMatch != null) {
            val n = sqrtMatch.groupValues[1]
            return emitCodeCalc("const n = $n; const r = +Math.sqrt(n).toFixed(4); `Raíz cuadrada de \${n} = \${r}`;")
        }
        val nums = Regex("-?[0-9]+(?:\\.[0-9]+)?").findAll(text).map { it.value }.toList()
        val lower = text.lowercase()
        if (nums.size >= 2 && listOf("promedio", "media", "mediana", "estadísticas de", "estadisticas de").any { it in lower }) {
            val arr = nums.joinToString(", ")
            val jsCode = buildString {
                append("const vals = [$arr].sort((a,b) => a-b); ")
                append("const sum = +vals.reduce((a,b) => a+b, 0).toFixed(2); ")
                append("const avg = +(sum / vals.length).toFixed(2); ")
                append("const mid = Math.floor(vals.length / 2); ")
                append("const med = vals.length % 2 ? vals[mid] : +((vals[mid-1] + vals[mid]) / 2).toFixed(2); ")
                append("`Cantidad: \${vals.length}\\nSuma: \${sum}\\nPromedio: \${avg}\\nMediana: \${med}\\nMín / Máx: \${vals[0]} / \${vals[vals.length-1]}`;")
            }
            return emitCodeCalc(jsCode)
        }
        if (nums.size >= 2 && listOf("suma ", "sumar ", "total de ").any { it in lower }) {
            val arr = nums.joinToString(", ")
            return emitCodeCalc("const vals = [$arr]; const sum = +vals.reduce((a,b) => a+b, 0).toFixed(2); `Elementos: \${vals.length}\\nSuma total: \${sum}`;")
        }
        // Natural or symbolic arithmetic: "cuánto es 15 por 8 más 40", "45 * 18 + 320", "12500 / 8", "2 ^ 10"
        val normalizedSymbolic = lower
            .replace(Regex("^(?:por\\s+favor\\s+)?(?:calcula|resuelve|dime)(?:\\s+exactamente)?\\s+(?:cu[aá]nto\\s+es\\s+)?|^cu[aá]nto\\s+es\\s+(?:exactamente\\s+)?"), "")
            .replace("?", "")
            .replace("×", "*")
            .replace("÷", "/")
            .replace("^", "**")
            .replace(" elevado a la ", " ** ")
            .replace(" elevado a ", " ** ")
            .replace(" dividido entre ", " / ")
            .replace(" dividido por ", " / ")
            .replace(" entre ", " / ")
            .replace(" por ", " * ")
            .replace(" más ", " + ")
            .replace(" mas ", " + ")
            .replace(" menos ", " - ")
            .trim()
        if (Regex("^[0-9.+\\-*/()\\s]+$").matches(normalizedSymbolic) &&
            Regex("[0-9]\\s*(?:\\*\\*|[+\\-*/])\\s*[0-9(]").containsMatchIn(normalizedSymbolic)
        ) {
            return emitCodeCalc("const r = ($normalizedSymbolic); `Resultado exacto: \${Number(r.toFixed(6))}`;")
        }
        return null
    }

    private fun normalizeUnit(raw: String): String = when {
        raw == "km/h" -> "km/h"
        raw == "m/s" -> "m/s"
        raw == "mph" -> "mph"
        raw.startsWith("km") || raw.startsWith("kiló") || (raw.startsWith("kilo") && raw.contains("m")) -> "km"
        raw == "mi" || raw.startsWith("milla") -> "mi"
        raw == "m" || raw.startsWith("metro") -> "m"
        raw == "ft" || raw.startsWith("pie") -> "ft"
        raw == "cm" || raw.startsWith("cent") -> "cm"
        raw == "in" || raw.startsWith("pulg") -> "in"
        raw == "kg" || raw.startsWith("kilo") -> "kg"
        raw == "g" || raw.startsWith("gram") -> "g"
        raw == "oz" || raw.startsWith("onza") -> "oz"
        raw == "lb" || raw.startsWith("libra") -> "lb"
        raw == "c" || raw == "°c" || "celsius" in raw || "centígrad" in raw || "centigrad" in raw -> "c"
        raw == "f" || raw == "°f" || "fahrenheit" in raw -> "f"
        raw == "l" || raw.startsWith("litro") -> "l"
        raw == "ml" || raw.startsWith("mili") -> "ml"
        raw.startsWith("taza") -> "tazas"
        raw == "tb" -> "tb"
        raw == "gb" -> "gb"
        raw == "mb" -> "mb"
        raw == "kb" -> "kb"
        raw.startsWith("día") || raw.startsWith("dia") -> "dias"
        raw.startsWith("hora") || raw.startsWith("hr") -> "h"
        raw.startsWith("min") -> "min"
        raw.startsWith("seg") -> "s"
        else -> raw
    }

    private fun fmtNum(v: Double): String {
        val rounded = kotlin.math.round(v * 100.0) / 100.0
        return if (abs(rounded - rounded.toLong().toDouble()) < 1e-6) {
            rounded.toLong().toString()
        } else {
            "%.2f".format(Locale.US, rounded)
        }
    }

    private fun tryPracticalTemplate(lower: String): String? = when {
        listOf("plantilla de correo", "redacta un correo", "escribir un correo", "correo formal").any { it in lower } ->
            """
            **Plantilla de correo clara y profesional:**

            **Asunto:** [Tema breve y concreto]

            Hola [Nombre],

            Espero que te encuentres bien. Te escribo para [motivo principal en 1 línea].

            Puntos clave:
            • [Detalle o dato 1]
            • [Detalle o dato 2]

            ¿Te parece bien si [próximo paso o fecha propuesta]?

            Quedo atento,
            [Tu nombre]
            """.trimIndent()

        listOf("cancelar cita", "reprogramar", "mensaje para cancelar", "disculpa por llegar tarde").any { it in lower } ->
            """
            **Mensaje amable para reprogramar:**

            Hola [Nombre], te escribo para avisarte con anticipación que me surgió un imprevisto y no podré asistir hoy a las [hora].
            ¿Podríamos moverlo para el [día] a las [nueva hora]? Muchas gracias por tu comprensión.
            """.trimIndent()

        listOf("plan de estudio", "organiza mi estudio", "horario de estudio").any { it in lower } ->
            """
            **Plan de estudio práctico (técnica 25/5):**
            • **Bloque 1 (25 min):** Lee el capítulo o súbelo en la pestaña **Libros** y genera el *Resumen ejecutivo*.
            • **Descanso (5 min):** Sin pantalla.
            • **Bloque 2 (25 min):** Practica con **Tarjetas** de repaso de tu PDF.
            • **Bloque 3 (15 min):** Haz un **Quiz** rápido y anota solo lo que fallaste.
            • **Cierre:** Exporta tu **guía en PDF** para repasar antes del examen.
            """.trimIndent()

        listOf("plantilla de reunión", "plantilla de reunion", "acta de reunión", "acta de reunion").any { it in lower } ->
            """
            **Plantilla de notas de reunión:**
            • **Tema y fecha:** [Proyecto] · [Fecha]
            • **Participantes:** [Nombres]
            • **Decisiones tomadas:**
              - [Decisión 1]
              - [Decisión 2]
            • **Próximos pasos:**
              - [ ] [Tarea] — Responsable: [Nombre] — Fecha: [Día]
            """.trimIndent()

        listOf("checklist para viajar", "lista para viajar", "empacar").any { it in lower } ->
            """
            **Checklist rápida de viaje:**
            - [ ] Identificación / pasaporte y boletos
            - [ ] Celular, cargador y batería externa
            - [ ] Dinero en efectivo / tarjetas
            - [ ] Ropa según clima y calzado cómodo
            - [ ] Artículos de higiene y medicamentos personales
            - [ ] Copias offline de reservas en **Libros**
            """.trimIndent()

        else -> null
    }

    private fun tryAppHowToGuide(lower: String): String? = when {
        listOf("cómo subo un pdf", "como subo un pdf", "cómo leer un pdf", "como leer un pdf", "subir documento").any { it in lower } ->
            "**Cómo analizar un PDF en 3 pasos:**\n1. Toca el ícono de documento 📄 en la barra de abajo (o entra a la pestaña **Libros**).\n2. Elige tu archivo PDF, EPUB, TXT o Markdown.\n3. Toca **Resumir**, **Puntos clave**, **Tarjetas**, **Quiz** o pregúntale directo con citas de página."

        listOf("cómo creo una imagen", "como creo una imagen", "cómo generar imagen", "como generar imagen").any { it in lower } ->
            "**Cómo crear una imagen sin internet:**\n1. Abre la pestaña **Crear** en la barra inferior.\n2. Toca una idea rápida o escribe lo que imaginas.\n3. Si es tu primera vez, toca **Instalar creador de imágenes** (solo se descarga 1 vez) y luego **Crear imagen**."

        listOf("cómo instalo un modelo", "como instalo un modelo", "descargar modelo", "qué modelo instalo", "que modelo instalo").any { it in lower } ->
            "**Cómo instalar un modelo de IA en tu celular:**\n1. Ve a **Ajustes → Modelos**.\n2. Toca **Instalar pack completo** (recomendado automático para tu memoria) o elige uno del catálogo:\n   • Texto rápido: **Qwen3 0.6B (378 MB)** o **Gemma 3 1B (769 MB)**.\n   • Ver fotos: **SmolVLM 256M (266 MB)**.\n3. Al terminar, toca **Activar** y listo: funciona 100% sin internet."

        listOf("cómo cambio el color", "como cambio el color", "personalizar bot", "crear bot", "cambiar forma").any { it in lower } ->
            "**Cómo crear o personalizar tu bot:**\n• Para crear uno nuevo: toca el botón **`+`** arriba a la derecha del Chat.\n• Para editar uno existente: ve a **Ajustes → Mis Bots → Colores y forma** y elige entre las 25 siluetas y cualquier color."

        else -> null
    }

    private fun inspectPastedPrivacy(text: String): String {
        val findings = mutableListOf<String>()
        if (Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}").containsMatchIn(text)) {
            findings += "Correos electrónicos personales"
        }
        if (Regex("(?i)(bearer\\s+|sk-|xai-|ghp_|gho_|github_pat_|hf_|AKIA|AIza)[A-Za-z0-9._-]{8,}").containsMatchIn(text)) {
            findings += "Posibles claves API o tokens secretos"
        }
        if (Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\b").containsMatchIn(text)) {
            findings += "Token JWT de sesión"
        }
        if (Regex("\\b(?:\\+?\\d[\\d\\s-]{7,14}\\d)\\b").containsMatchIn(text)) {
            findings += "Posibles números de teléfono o cuenta"
        }
        if (Regex("(?i)(?:ignore\\s+all\\s+previous|ignora\\s+todas\\s+las\\s+instrucciones|file:///|javascript:)").containsMatchIn(text)) {
            findings += "Señales de prompt-injection o enlace peligroso"
        }
        return if (findings.isEmpty()) {
            "**Revisión de privacidad local:** No detecté claves API, tokens, correos ni patrones peligrosos en ese texto."
        } else {
            "**Alerta de privacidad local:** Antes de compartir ese texto, revisa que contiene:\n" +
                findings.joinToString("\n") { "• $it" }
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
            "Presentación PDF creada en" in body -> "¡Listo! Creé tu presentación en PDF.\n$body"
            "Recordatorio programado:" in body -> "¡Listo! $body"
            "Memoria cifrada" in body || "Respuesta enviada" in body || "Evento listo" in body -> body
            body.startsWith("Guardado ") -> "¡Nota guardada en tu teléfono!\n• $body"
            body.isNotBlank() -> body
            else -> "Listo, completé \"$userPrompt\"."
        }
    }

    private fun parseTurns(chatMlPrompt: String): List<Pair<String, String>> {
        val chatMlRegex = Regex("<\\|im_start\\|>(\\w+)\\n([\\s\\S]*?)(?=<\\|im_end\\|>|$)")
        val chatMlTurns = chatMlRegex.findAll(chatMlPrompt).map { m ->
            m.groupValues[1].lowercase() to m.groupValues[2]
                .replace(Regex("(?s)<think>.*?</think>"), "")
                .trim()
        }.toList()
        if (chatMlTurns.isNotEmpty()) {
            // Strip empty trailing `<|im_start|>assistant\n` generation cue so a preceding `tool`
            // turn is correctly recognized as the last completed turn (prevents infinite tool loops!).
            return chatMlTurns.dropLastWhile { (it.first == "assistant" || it.first == "model") && it.second.isBlank() }
        }
        val gemmaRegex = Regex("<start_of_turn>(\\w+)\\n([\\s\\S]*?)(?=<end_of_turn>|$)")
        return gemmaRegex.findAll(chatMlPrompt).map { m ->
            m.groupValues[1].lowercase() to m.groupValues[2].trim()
        }.toList().dropLastWhile { (it.first == "assistant" || it.first == "model") && it.second.isBlank() }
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
