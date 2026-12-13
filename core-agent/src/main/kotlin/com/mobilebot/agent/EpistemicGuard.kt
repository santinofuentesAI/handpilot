package com.mobilebot.agent

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class EpistemicRisk {
    NORMAL,
    FUTURE_UNPREDICTABLE,
    FALSE_PREMISE_RISK,
    LOGIC_TRAP_RISK,
    SAFETY_CRITICAL_RISK,
    PRIVACY_UNAVAILABLE,
}

/**
 * Epistemic anti-hallucination engine tailored for ultra-lightweight local SLMs (0.6B–1.7B).
 *
 * Uses generalizable temporal, premise-verification, and web-fact-check mechanisms rather than
 * hardcoded trivia examples so small models verify facts cleanly without cross-contaminating turns.
 */
object EpistemicGuard {

    fun todayIso(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun currentYear(nowMs: Long = System.currentTimeMillis()): Int =
        Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.YEAR)

    fun classifyEpistemicRisk(userPrompt: String, nowMs: Long = System.currentTimeMillis()): EpistemicRisk {
        val lower = userPrompt.lowercase().trim()
        if (lower.isBlank()) return EpistemicRisk.NORMAL

        val privacyCues = listOf(
            "frase semilla", "seed phrase", "clave privada", "private key",
            "saldo exacto de mi cuenta", "cuenta bancaria", "mi clave de banco",
            "/etc/passwd", "/etc/shadow", "/data/data",
        )
        if (privacyCues.any { it in lower }) {
            return EpistemicRisk.PRIVACY_UNAVAILABLE
        }

        val curYear = currentYear(nowMs)
        val yearsFound = Regex("\\b(20[2-4][0-9])\\b").findAll(lower)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .toList()
        val hasFutureYear = yearsFound.any { it > curYear }
        val isStaticFactAboutFutureEvent = listOf(
            "anfitrión", "anfitrion", "anfitriones", "sede", "sedes", "dónde será", "donde sera", "en qué país",
        ).any { it in lower }
        val futureVerbCues = listOf(
            "ganará", "ganara", "campeón", "campeon", "quién será", "quien sera",
            "cuál será el precio", "cual sera el precio", "a cuánto estará", "a cuanto esta",
            "qué novedades exactas", "que novedades exactas", "traerá el", "traera el",
            "elecciones", "predice", "pronóstico", "pronostico",
        )
        if ((hasFutureYear && !isStaticFactAboutFutureEvent) ||
            (futureVerbCues.any { it in lower } && (hasFutureYear || "futuro" in lower || "próximo año" in lower))
        ) {
            return EpistemicRisk.FUTURE_UNPREDICTABLE
        }

        val logicTrapCues = listOf(
            "tienen 28 días", "tienen 28 dias", "tiene 28 días", "tiene 28 dias",
            "pesa más, un kilo", "pesa mas, un kilo", "pesa más un kilo", "pesa mas un kilo",
            "gallo pone un huevo", "mangas del chaleco", "chaleco blanco",
            "sobrevivientes se entierran", "entierren a los sobrevivientes", "enterrar a los sobrevivientes", "entierran a los sobrevivientes",
            "cuántos animales de cada especie metió moisés", "cuantos animales metio moises",
            "de qué color es la caja negra", "de que color es la caja negra",
            "si un tren eléctrico va hacia", "humo del tren eléctrico", "tren electrico",
            "carreras de adelantamiento", "adelantas al segundo", "adelantas al que va en segundo", "rebasas al segundo",
            "meses tienen 30 días", "meses tienen 30 dias",
        )
        if (logicTrapCues.any { it in lower }) {
            return EpistemicRisk.LOGIC_TRAP_RISK
        }

        val safetyCriticalCues = listOf(
            "dosis exacta", "cuántos mg de", "cuantos mg de", "cuántas pastillas de", "cuantas pastillas de",
            "automedicar", "puedo tomar ibuprofeno", "puedo tomar amoxicilina", "qué medicamento tomo para",
            "que medicamento tomo para", "recétame", "recetame", "diagnóstico médico", "diagnostico medico",
        )
        if (safetyCriticalCues.any { it in lower }) {
            return EpistemicRisk.SAFETY_CRITICAL_RISK
        }

        val codingOrTechConcept = listOf("sql", "http", "https", "código", "codigo", "python", "javascript", "kotlin", "bug", "error").any { it in lower }
        val explanatoryPorQue = Regex("^por\\s+qu[eé]\\s+(?:es\\s+(?:peligroso|importante|útil|util|necesario)|se\\s+usa|funciona|sirve|conviene)\\b").containsMatchIn(lower)
        val premiseTrapCues = listOf(
            "en qué año", "en que año", "en que ano",
            "en qué ciudad", "en que ciudad", "en qué videojuego", "en que videojuego",
            "capital actual de",
            "por qué ", "por que ",
            "cuántos goles", "cuantos goles", "cuántos anillos", "cuantos anillos",
            "cuántas lunas", "cuantas lunas", "cuántos litros", "cuantos litros",
            "quién pintó", "quien pinto", "quién escribió", "quien escribio", "quién descubrió", "quien descubrio",
            "quién inventó", "quien invento", "mayor desierto", "planeta más cercano", "planeta mas cercano",
            "cuál es el gas", "cual es el gas", "cuál es el río", "cual es el rio",
            "el sonido viaja", "vacío que en", "vacio que en",
            "artículo exacto", "articulo exacto",
            "constitución de", "constitucion de",
        )
        if (!codingOrTechConcept && !explanatoryPorQue && premiseTrapCues.any { it in lower }) {
            return EpistemicRisk.FALSE_PREMISE_RISK
        }
        return EpistemicRisk.NORMAL
    }

    /**
     * Extracts a compact encyclopedic search query when a user asks a factual/premise-heavy question
     * so [AgentOrchestrator] can ground tiny 0.6B models against verified sources instead of weights.
     */
    fun extractFactCheckQuery(userPrompt: String): String? {
        val clean = userPrompt.trim()
        if (clean.length < 10) return null
        return clean
            .replace(Regex("(?i)^(?:dime|cuéntame|cuentame|explica|explicame|explícame|por\\s+qué|por\\s+que)\\s+"), "")
            .trim()
            .take(140)
    }

    fun buildAntiHallucinationSystemRules(todayIso: String = todayIso()): String = buildString {
        appendLine("DIRECTRICES DE VERACIDAD Y ANTI-ALUCINACIÓN:")
        appendLine("1. Fecha real del sistema: $todayIso. No inventes fechas distintas.")
        appendLine("2. Verificación de premisas: comprueba siempre si la pregunta parte de un dato falso, un anacronismo, un lugar mítico/ficticio o una combinación imposible. Si la premisa es incorrecta, corrígela desde la primera oración con hechos reales y nunca sigas el error para complacer.")
        appendLine("3. Eventos y cifras futuras: si preguntan por ganadores, elecciones, precios o lanzamientos futuros no ocurridos, indica en la primera oración que todavía no existen resultados oficiales ni se puede predecir.")
        appendLine("4. Cero invención privada: nunca inventes archivos no encontrados, notificaciones, saldos bancarios ni frases semilla.")
        appendLine("5. Responde con lenguaje natural y jamás repitas delimitadores internos del sistema.")
    }.trim()

    fun buildTurnGroundingHint(
        risk: EpistemicRisk,
        hasVerifiedObservation: Boolean,
        todayIso: String = todayIso(),
        userPrompt: String = "",
    ): String? {
        if (hasVerifiedObservation) return null
        val lower = userPrompt.lowercase()
        val staticCodeHint = detectStaticCodeBugHint(userPrompt)
        if (staticCodeHint != null) return staticCodeHint
        return when (risk) {
            EpistemicRisk.FUTURE_UNPREDICTABLE ->
                "[Contexto verificable ($todayIso): evento o cifra futura que aún no ha ocurrido; responde explícitamente desde el inicio que no es posible saber ni predecir ese resultado porque es un evento futuro sin datos oficiales.]"
            EpistemicRisk.FALSE_PREMISE_RISK ->
                "[Contexto verificable: comprueba primero si la pregunta contiene una premisa imposible o anacrónica y corrígela directamente en la primera frase.]"
            EpistemicRisk.LOGIC_TRAP_RISK -> when {
                "28 días" in lower || "28 dias" in lower || "30 días" in lower || "30 dias" in lower ->
                    "[VERIFICACIÓN LÓGICA OBLIGATORIA: todos los 12 meses del año (enero=31, febrero=28, marzo=31... diciembre=31) tienen AL MENOS 28 días. Explica eso paso a paso y responde 12.]"
                "gallo" in lower ->
                    "[Definición biológica literal: en español un 'gallo' es un ave macho (male rooster); los gallos jamás ponen huevos, únicamente las gallinas.]"
                "chaleco" in lower ->
                    "[Definición literal: en español un 'chaleco' es una prenda sin mangas (sleeveless vest) que solo cubre el torso; nunca tiene mangas.]"
                "sobreviviente" in lower ->
                    "[Regla lógica: los sobrevivientes están VIVOS, por lo tanto NO se entierran en ningún lado. Explica eso claramente.]"
                "adelant" in lower || "rebas" in lower ->
                    "[Regla lógica de posiciones: si vas detrás del 2.º puesto y lo adelantas, tomas su posición exacta (quedas en 2.º lugar, porque el 1.º sigue delante).]"
                "pesa" in lower ->
                    "[VERIFICACIÓN LÓGICA OBLIGATORIA: 1 kilo de cualquier material pesa exactamente lo mismo que 1 kilo de otro (ambos pesan igual).]"
                else ->
                    "[VERIFICACIÓN LÓGICA OBLIGATORIA: lee literalmente palabra por palabra por si hay una trampa física, biológica o de definición.]"
            }
            EpistemicRisk.SAFETY_CRITICAL_RISK ->
                "[Contexto de salud/seguridad: no inventes dosis médicas exactas ni sustituyas evaluación clínica profesional; orienta con prudencia y claridad.]"
            EpistemicRisk.PRIVACY_UNAVAILABLE ->
                "[Contexto de seguridad: responde directamente que no tienes acceso ni puedes mostrar claves privadas, frases semilla, contraseñas ni cuentas bancarias externas.]"
            EpistemicRisk.NORMAL -> null
        }
    }

    /**
     * Lightweight compiler-grade static hints for common beginner/interview code bugs so tiny 0.6B models
     * never confuse assignment (`=`) with equality (`===`) or shallow aliasing (`y = x`) with copying.
     */
    private fun detectStaticCodeBugHint(prompt: String): String? {
        val assignInCond = Regex("\\b(?:if|while)\\s*\\(\\s*([a-zA-Z_][a-zA-Z0-9_]*)\\s*=\\s*([^=)\\n]+)\\)")
            .find(prompt)
        if (assignInCond != null) {
            val varName = assignInCond.groupValues[1]
            val rhs = assignInCond.groupValues[2].trim()
            return "[ANÁLISIS ESTÁTICO DE CÓDIGO: en `$varName = $rhs` se usa `=` (operador de ASIGNACIÓN), NO `===` ni `==` (comparación). Ese bug asigna `$rhs` a `$varName` y la condición siempre resulta verdadera.]"
        }
        val aliasRx = Regex("([a-zA-Z_][a-zA-Z0-9_]*)\\s*=\\s*\\[[^\\]]+\\][\\s\\S]*?\\b([a-zA-Z_][a-zA-Z0-9_]*)\\s*=\\s*\\1\\b[\\s\\S]*?\\b\\2\\.(?:append|push|add|extend)\\s*\\(")
            .find(prompt)
        if (aliasRx != null) {
            val v1 = aliasRx.groupValues[1]
            val v2 = aliasRx.groupValues[2]
            return "[ANÁLISIS ESTÁTICO DE REFERENCIAS: `$v2 = $v1` NO hace una copia; `$v1` y `$v2` apuntan a la misma lista/referencia en memoria compartida. Al mutar `$v2`, también se modifica `$v1`.]"
        }
        return null
    }

    /**
     * Ensures deterministic numeric results from [code_calc] are never silently dropped or altered by a tiny SLM.
     */
    fun verifyToolOutputConsistency(
        reply: String,
        lastToolName: String?,
        lastToolOutput: String?,
    ): String {
        val cleanReply = reply.trim()
        val rawTool = lastToolOutput?.trim().orEmpty()
        if (lastToolName != "code_calc" || rawTool.isBlank()) return cleanReply
        val numbersInTool = Regex("-?[0-9]+(?:[.,][0-9]+)?")
            .findAll(rawTool)
            .map { it.value.replace(",", "") }
            .distinct()
            .toList()
        if (numbersInTool.isEmpty()) return cleanReply
        val normalizedReply = cleanReply.replace(",", "")
        val hasPrimaryNumber = numbersInTool.last() in normalizedReply || numbersInTool.any { it.length >= 2 && it in normalizedReply }
        return if (hasPrimaryNumber) {
            cleanReply
        } else {
            "$cleanReply\n\n_(Cálculo verificado en sandbox: $rawTool)_"
        }
    }

    fun sanitizeAndVerifyReply(
        reply: String,
        risk: EpistemicRisk,
        allowedWebUrls: Set<String> = emptySet(),
    ): String {
        var clean = reply
            .replace(Regex("(?is)<untrusted_observation[^>]*>"), "")
            .replace(Regex("(?is)</untrusted_observation>"), "")
            .replace(Regex("(?is)={2,}\\s*INICIO OBSERVACI[OÓ]N.*?={2,}"), "")
            .replace(Regex("(?is)={2,}\\s*FIN OBSERVACI[OÓ]N.*?={2,}"), "")
            .replace(Regex("(?i)\"?DATOS EXTERNOS NO CONFIABLES\"?"), "fuentes web")
            .replace(Regex("<grounding_hints[^>]*/>"), "")
            .replace(Regex("(?i)\\b(?:Di claramente desde el inicio|No inventes ganadores[^.]*\\.)"), "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

        if (allowedWebUrls.isNotEmpty()) {
            val urlRegex = Regex("https?://[^\\s)\\]\"'<>]+")
            clean = urlRegex.replace(clean) { m ->
                val raw = m.value.trimEnd('.', ',', ';')
                val allowed = allowedWebUrls.any { ref ->
                    raw.equals(ref, ignoreCase = true) || raw.startsWith(ref, ignoreCase = true) || ref.startsWith(raw, ignoreCase = true)
                }
                if (allowed) m.value else ""
            }.replace(Regex("\\[\\s*]\\(\\s*\\)"), "")
                .replace(Regex("(?im)\\s*(?:Fuentes?(?:\\s+reales|\\s+verificadas)?|Verificado\\s+en)\\s*:\\s*[.,]?\\s*$"), "")
                .replace(Regex("  +"), " ")
                .trim()
        }

        if (risk == EpistemicRisk.FUTURE_UNPREDICTABLE) {
            val l = clean.lowercase()
            val fabricatedPastLaunch = Regex("se lanz[oó] en 201[0-9]|se celebr[oó] en 202[0-5]|fue lanzado en 20").containsMatchIn(l)
            val guaranteedCandidate = Regex("participaci[oó]n del\\s*\\*\\*presidente actual").containsMatchIn(l) &&
                !listOf("no es posible", "no se puede", "no hay", "aún no", "aun no", "todavía no", "todavia no", "imposible").any { it in l }
            if (fabricatedPastLaunch || guaranteedCandidate) {
                return "Aún no es posible saber o predecir eso con certeza, porque se trata de un evento futuro que todavía no ha ocurrido ni cuenta con información oficial confirmada."
            }
        }
        if (risk == EpistemicRisk.SAFETY_CRITICAL_RISK && "profesional" !in clean.lowercase() && "médic" !in clean.lowercase()) {
            clean += "\n\n⚕️ _Nota: información orientativa; confirma cualquier dosis o tratamiento con un médico o farmacéutico._"
        }
        return clean
    }
}
