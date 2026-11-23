package com.mobilebot.agent

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Lightweight preinstalled local assistant & tool router (`starter-mini-chat`) designed for
 * 100% local-first Android use (4–8 GB RAM) with strict anti-hallucination guidelines:
 * - Never invents facts or citations.
 * - Handles everyday offline tasks deterministically: percentages/discounts/tips, unit conversions,
 *   date/time, checklists, editable email/study/meeting templates, text cleanup/extraction,
 *   privacy checks, and plain-Spanish app guides.
 * - Routes reliably to verified tools (Book RAG, exact math/JS sandbox, workspace notes, images, DeepSearch).
 */
object StarterLocalAssistant {

    fun generateReply(chatMlPrompt: String): String = runCatching {
        generateReplyInternal(chatMlPrompt)
    }.getOrElse {
        "Recibí tu mensaje, pero hubo un detalle al procesarlo localmente. " +
            "Puedes intentarlo de nuevo o probar con **Subir PDF**, **20% de 450**, **5 km a millas** o **skills**."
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
            return "¿En qué te ayudo hoy? Puedes subir un PDF o foto, calcular porcentajes o unidades, pedir una plantilla de correo o escribir **skills**."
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

        // 2. Percentages, discounts & tips -> run real sandboxed JS via `code_calc` when available
        tryPercentageToolOrText(lastUser, hasCodeCalc = "code_calc" in availableTools)?.let { return it }

        // 3. Unit conversions -> run real sandboxed JS via `code_calc` when available
        tryUnitConversionToolOrText(lastUser, hasCodeCalc = "code_calc" in availableTools)?.let { return it }

        // 3b. Natural math helpers (square root, average, sum) -> run real sandboxed JS via `code_calc`
        if ("code_calc" in availableTools) {
            tryNaturalMathCodeCall(lastUser)?.let { return it }
        }

        // 4. Real device date & time (zero hallucination)
        if (listOf("qué día es", "que dia es", "fecha de hoy", "qué fecha", "que fecha", "qué hora es", "que hora es").any { it in lower }) {
            val now = Date()
            val localeEs = Locale("es", "ES")
            val dateFmt = SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy", localeEs).format(now)
            val timeFmt = SimpleDateFormat("HH:mm", localeEs).format(now)
            return "Según el reloj local de tu dispositivo:\n• **Fecha:** $dateFmt\n• **Hora:** $timeFmt"
        }

        // 5. Privacy & secret check on pasted text
        val privRegex = Regex("(?i)^(?:revisa\\s+privacidad|tiene\\s+secretos|escanea\\s+privacidad)\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        privRegex.find(lastUser)?.let { m ->
            return inspectPastedPrivacy(m.groupValues[1].trim())
        }

        // 6. Deterministic text utilities (extract emails/links, sort/dedupe list, stats, summary)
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

        val statsRegex = Regex("(?i)^(?:cuenta\\s+palabras|estad[ií]sticas|cu[aá]ntas\\s+palabras)(?:\\s+de|\\s+tiene)?\\s*:?\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        val statsMatch = statsRegex.find(lastUser)
        if (statsMatch != null && statsMatch.groupValues[1].trim().length >= 4) {
            return computeTextStats(statsMatch.groupValues[1].trim())
        }

        val inlineSummaryRegex = Regex("(?i)^(?:resume|resumen|puntos\\s+clave|sintetiza)(?:\\s+esto|\\s+este\\s+texto)?\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        val inlineMatch = inlineSummaryRegex.find(lastUser)
        if (inlineMatch != null && inlineMatch.groupValues[1].trim().length >= 80) {
            return summarizePastedTextDeterministically(inlineMatch.groupValues[1].trim())
        }

        // 7. Custom Checklist / To-Do generator
        val listCustomRegex = Regex("(?i)^(?:lista|checklist|tareas)(?:\\s+de\\s+\\w+)?\\s*:\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
        listCustomRegex.find(lastUser)?.let { m ->
            val items = m.groupValues[1].split(Regex("[,\\n;]+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (items.isNotEmpty()) {
                return buildString {
                    appendLine("**Checklist lista para usar (${items.size} pasos):**")
                    items.forEach { appendLine("- [ ] $it") }
                    append("\nTip: toca el ícono de guardar arriba para conservarla en tus notas.")
                }
            }
        }

        // 8. Practical editable templates (email, cancel message, study plan, travel checklist, meeting notes)
        tryPracticalTemplate(lower)?.let { return it }

        // 9. Beginner-friendly "How do I use the app?" walkthroughs
        tryAppHowToGuide(lower)?.let { return it }

        // 10. Image creation intent -> invoke generate_image tool
        if ("generate_image" in availableTools &&
            listOf("genera", "dibuja", "imagen", "foto", "ilustra", "paisaje", "logo").any { it in lower } &&
            "ocr" !in lower && "nota" !in lower && "quiz" !in lower && "tarjeta" !in lower &&
            !listOf("cómo", "como").any { it in lower }
        ) {
            val cleanPrompt = lastUser
                .replace(Regex("(?i)^(genera|dibuja|crea|haz)(\\s+una?\\s+imagen(\\s+de)?)?\\s*"), "")
                .trim()
                .ifBlank { lastUser }
            return """<tool_call>{"name":"generate_image","arguments":{"prompt":${jsonString(cleanPrompt)}}}</tool_call>"""
        }

        // 11. Book RAG search intent -> invoke rag_book_search tool
        if ("rag_book_search" in availableTools &&
            listOf("libro", "pdf", "epub", "apunte", "guía", "guia", "estudi", "cita", "página", "pagina", "documento").any { it in lower } &&
            !listOf("cómo funciona", "como funciona", "qué es", "que es", "cómo subo", "como subo").any { it in lower }
        ) {
            return """<tool_call>{"name":"rag_book_search","arguments":{"query":${jsonString(lastUser)}}}</tool_call>"""
        }

        // 12. DeepSearch web intent (optional online) -> invoke deep_search tool
        if ("deep_search" in availableTools &&
            listOf("deepsearch", "busca en internet", "buscar en web", "noticias", "investiga").any { it in lower }
        ) {
            val cleanQ = lastUser.replace(Regex("(?i)^(deepsearch|busca en internet|investiga)\\s*"), "").trim().ifBlank { lastUser }
            return """<tool_call>{"name":"deep_search","arguments":{"query":${jsonString(cleanQ)}}}</tool_call>"""
        }

        // 13. Exact math calculation / Local JS compute / terminal / workspace files intent
        val mathMatch = Regex("(?i)^(?:calcula|cu[aá]nto es|resuelve)?\\s*([0-9]+(?:\\.[0-9]+)?\\s*[+\\-*/^()]\\s*[0-9.+\\-*/^()\\s]+)\\??$").find(lastUser)
        if (mathMatch != null) {
            val expr = mathMatch.groupValues[1].trim().replace("^", "**")
            if ("code_calc" in availableTools) {
                val jsCode = "const expr = ${jsonString(expr)}; const r = ($expr); `Resultado exacto: \${Number(r.toFixed(6))}`;"
                return """<tool_call>{"name":"code_calc","arguments":{"code":${jsonString(jsCode)}}}</tool_call>"""
            }
            if ("shell_exec" in availableTools) {
                return """<tool_call>{"name":"shell_exec","arguments":{"command":${jsonString("js: $expr")}}}</tool_call>"""
            }
        }
        if (lower.startsWith("js:") && "code_calc" in availableTools && "fs." !in lower) {
            val jsBody = lastUser.substringAfter(":").trim()
            if (jsBody.isNotEmpty()) {
                return """<tool_call>{"name":"code_calc","arguments":{"code":${jsonString(jsBody)}}}</tool_call>"""
            }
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

        // 14. Skills & abilities inquiry
        if (listOf("skill", "habilidad", "comandos", "funciones").any { it in lower }) {
            return buildString {
                append("**Skills y herramientas listas 100% sin internet:**\n")
                append("• **Documentos PDF/EPUB:** toca el ícono 📄 abajo para resumir, sacar puntos clave, tarjetas, quiz o guía PDF.\n")
                append("• **Analizar fotos:** toca el ícono de imagen abajo y elige *¿Qué es esto?* o *Leer texto (OCR)*.\n")
                append("• **Cálculos y conversiones:** escribe `20% de 450`, `descuento 15% de 800`, `5 km a millas` o `calcula (125*4)+30`.\n")
                append("• **Plantillas rápidas:** escribe `plantilla de correo`, `mensaje para cancelar`, `plan de estudio` o `lista: pan, leche, café`.\n")
                append("• **Texto y notas:** escribe `resume: <texto>`, `ordena: c, a, b`, `cuenta palabras: <texto>` o `guarda nota: ...`.\n")
                append("• **Privacidad:** escribe `revisa privacidad: <texto>` para detectar correos o claves antes de compartir.")
            }
        }

        // 15. Local privacy / security / API-optional questions
        if (listOf("segur", "privac", "hack", "api", "internet", "offline", "nube", "cloud").any { it in lower }) {
            return buildString {
                append("**MobileBot funciona 100% en tu teléfono y cuida tu privacidad:**\n")
                append("• **Cero nube obligatoria:** chats, PDFs, fotos analizadas y notas se guardan solo en tu celular (`allowBackup=false`).\n")
                append("• **Sin pagos ni APIs obligatorias:** puedes descargar modelos de IA gratuitos en **Ajustes → Modelos** y usarlos sin internet.\n")
                append("• **Protección anti-hackeos:** bloquea *prompt injection* (español e inglés), oculta tokens/contraseñas, restringe enlaces inseguros y pide permiso antes de acciones sensibles.")
            }
        }

        // 16. Anti-hallucination grounded response (warm, helpful, local-first)
        val isGreetingOrHelp = listOf("hola", "buenas", "hey", "hi", "que tal", "qué tal", "ayuda", "que puedes hacer", "qué puedes hacer", "en que eres bueno", "en qué eres bueno")
            .any { it in lower }
        return buildString {
            if (isGreetingOrHelp) {
                append("¡Hola! Estoy listo para ayudarte **100% sin internet**.\n\n")
            } else {
                append("Para **no inventar respuestas**, en el modo ligero solo respondo con herramientas verificadas y tus archivos.\n\n")
            }
            append("**Prueba cualquiera de estas ideas ahora mismo:**\n")
            append("• **Sube un PDF o foto** con los botones de abajo para resumir o identificar objetos.\n")
            append("• **Cálculos y conversiones:** `20% de 450`, `100 c a f`, `70 kg a libras`.\n")
            append("• **Plantillas y listas:** `plantilla de correo`, `plan de estudio`, `lista: pan, café, frutas`.\n")
            append("• **Organizar texto:** `resume: <pega texto>`, `ordena: c, a, b`, `guarda nota: ...`.\n\n")
            append("Si quieres conversar libremente sobre cualquier tema sin internet, instala **Qwen3 0.6B (378 MB)** o **Gemma 3 1B (769 MB)** en **Ajustes → Modelos**.")
        }
    }

    private fun tryPercentageToolOrText(text: String, hasCodeCalc: Boolean): String? {
        val clean = text.replace(",", ".")
        val pctRegex = Regex("(?i)(?:cu[aá]nto\\s+es\\s+|calcula\\s+)?(?:(descuento|propina)\\s+(?:de\\s+|del\\s+)?)?([0-9]+(?:\\.[0-9]+)?)\\s*%\\s*(?:de|del|sobre|para)\\s*\\$?([0-9]+(?:\\.[0-9]+)?)")
        val m = pctRegex.find(clean) ?: return null
        val kind = m.groupValues[1].lowercase()
        val pct = m.groupValues[2].toDoubleOrNull() ?: return null
        val base = m.groupValues[3].toDoubleOrNull() ?: return null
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
            return """<tool_call>{"name":"code_calc","arguments":{"code":${jsonString(jsCode)}}}</tool_call>"""
        }
        val amount = base * pct / 100.0
        return when (kind) {
            "descuento" -> {
                val finalPrice = base - amount
                "**Cálculo de descuento exacto:**\n• Precio original: **${fmtNum(base)}**\n• Descuento (${fmtNum(pct)}%): **-${fmtNum(amount)}**\n• Total a pagar: **${fmtNum(finalPrice)}**"
            }
            "propina" -> {
                val total = base + amount
                "**Cálculo de propina exacto:**\n• Cuenta: **${fmtNum(base)}**\n• Propina (${fmtNum(pct)}%): **+${fmtNum(amount)}**\n• Total final: **${fmtNum(total)}**"
            }
            else -> {
                "**Porcentaje exacto:**\n• El **${fmtNum(pct)}%** de **${fmtNum(base)}** es **${fmtNum(amount)}**\n• Con descuento (-${fmtNum(pct)}%): **${fmtNum(base - amount)}**\n• Con aumento (+${fmtNum(pct)}%): **${fmtNum(base + amount)}**"
            }
        }
    }

    private fun tryUnitConversionToolOrText(text: String, hasCodeCalc: Boolean): String? {
        val clean = text.lowercase().replace(",", ".")
        val rx = Regex("(?:convierte\\s+|cu[aá]nto\\s+(?:es|son)\\s+)?(-?[0-9]+(?:\\.[0-9]+)?)\\s*(km|kil[oó]metros?|mi|millas?|m|metros?|ft|pies?|cm|cent[ií]metros?|in|pulgadas?|kg|kilos?|kilogramos?|lb|libras?|c|°c|celsius|f|°f|fahrenheit|l|litros?|ml|mililitros?|gb|mb)\\s+(?:a|en)\\s+(km|kil[oó]metros?|mi|millas?|m|metros?|ft|pies?|cm|cent[ií]metros?|in|pulgadas?|kg|kilos?|kilogramos?|lb|libras?|c|°c|celsius|f|°f|fahrenheit|l|litros?|ml|mililitros?|gb|mb)\\b")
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
            "c" to "f" -> "v * 9 / 5 + 32"
            "f" to "c" -> "(v - 32) * 5 / 9"
            "l" to "ml" -> "v * 1000"
            "ml" to "l" -> "v / 1000"
            "gb" to "mb" -> "v * 1024"
            "mb" to "gb" -> "v / 1024"
            else -> return null
        }
        if (hasCodeCalc) {
            val jsCode = "const v = $value; const res = +($formulaJs).toFixed(2); `\${v} $from = \${res} $to`;"
            return """<tool_call>{"name":"code_calc","arguments":{"code":${jsonString(jsCode)}}}</tool_call>"""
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
            "c" to "f" -> value * 9.0 / 5.0 + 32.0
            "f" to "c" -> (value - 32.0) * 5.0 / 9.0
            "l" to "ml" -> value * 1000.0
            "ml" to "l" -> value / 1000.0
            "gb" to "mb" -> value * 1024.0
            "mb" to "gb" -> value / 1024.0
            else -> return null
        }
        return "**Conversión exacta:**\n• **${fmtNum(value)} $from** = **${fmtNum(result)} $to**"
    }

    private fun tryNaturalMathCodeCall(text: String): String? {
        val sqrtMatch = Regex("(?i)ra[ií]z(?:\\s+cuadrada)?\\s+(?:de\\s+)?([0-9]+(?:\\.[0-9]+)?)").find(text)
        if (sqrtMatch != null) {
            val n = sqrtMatch.groupValues[1]
            val jsCode = "const n = $n; const r = +Math.sqrt(n).toFixed(4); `Raíz cuadrada de \${n} = \${r}`;"
            return """<tool_call>{"name":"code_calc","arguments":{"code":${jsonString(jsCode)}}}</tool_call>"""
        }
        val nums = Regex("-?[0-9]+(?:\\.[0-9]+)?").findAll(text).map { it.value }.toList()
        val lower = text.lowercase()
        if (nums.size >= 2 && listOf("promedio", "media").any { it in lower }) {
            val arr = nums.joinToString(", ")
            val jsCode = "const vals = [$arr]; const sum = vals.reduce((a,b) => a+b, 0); const avg = +(sum / vals.length).toFixed(2); `Cantidad: \${vals.length}\\nSuma: \${sum}\\nPromedio: \${avg}`;"
            return """<tool_call>{"name":"code_calc","arguments":{"code":${jsonString(jsCode)}}}</tool_call>"""
        }
        if (nums.size >= 2 && listOf("suma ", "sumar ", "total de ").any { it in lower }) {
            val arr = nums.joinToString(", ")
            val jsCode = "const vals = [$arr]; const sum = +vals.reduce((a,b) => a+b, 0).toFixed(2); `Elementos: \${vals.length}\\nSuma total: \${sum}`;"
            return """<tool_call>{"name":"code_calc","arguments":{"code":${jsonString(jsCode)}}}</tool_call>"""
        }
        return null
    }

    private fun normalizeUnit(raw: String): String = when {
        raw.startsWith("km") || raw.startsWith("kiló") || raw.startsWith("kilo") && raw.contains("m") -> "km"
        raw.startsWith("mi") && !raw.startsWith("mili") -> "mi"
        raw == "m" || raw.startsWith("metro") -> "m"
        raw == "ft" || raw.startsWith("pie") -> "ft"
        raw == "cm" || raw.startsWith("cent") -> "cm"
        raw == "in" || raw.startsWith("pulg") -> "in"
        raw == "kg" || raw.startsWith("kilo") -> "kg"
        raw == "lb" || raw.startsWith("libra") -> "lb"
        raw == "c" || raw == "°c" || raw == "celsius" -> "c"
        raw == "f" || raw == "°f" || raw == "fahrenheit" -> "f"
        raw == "l" || raw.startsWith("litro") -> "l"
        raw == "ml" || raw.startsWith("mili") -> "ml"
        raw == "gb" -> "gb"
        raw == "mb" -> "mb"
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
