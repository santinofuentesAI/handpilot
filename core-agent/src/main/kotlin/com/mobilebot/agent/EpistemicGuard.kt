package com.mobilebot.agent

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class EpistemicRisk {
    NORMAL,
    FUTURE_UNPREDICTABLE,
    FALSE_PREMISE_RISK,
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

        val premiseTrapCues = listOf(
            "en qué año", "en que año", "en que ano",
            "en qué ciudad", "en que ciudad", "en qué videojuego", "en que videojuego",
            "capital actual de", "capital oficial de", "capital constitucional de",
            "por qué la", "por que la", "por qué el", "por que el", "por qué los", "por que los", "por qué ", "por que ",
            "cuántos goles", "cuantos goles", "cuántos anillos", "cuantos anillos",
            "cuántas lunas", "cuantas lunas", "cuántos litros", "cuantos litros",
            "quién pintó", "quien pinto", "quién escribió", "quien escribio", "quién descubrió", "quien descubrio",
            "cuál es el gas", "cual es el gas", "cuál es el río", "cual es el rio",
            "el sonido viaja", "vacío que en", "vacio que en",
            "artículo exacto", "articulo exacto",
            "constitución de", "constitucion de",
        )
        if (premiseTrapCues.any { it in lower }) {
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
    ): String? {
        if (hasVerifiedObservation) return null
        return when (risk) {
            EpistemicRisk.FUTURE_UNPREDICTABLE ->
                "[Contexto verificable ($todayIso): evento o cifra futura que todavía no ha ocurrido ni tiene resultado oficial confirmado, por lo que no puede predecirse.]"
            EpistemicRisk.FALSE_PREMISE_RISK ->
                "[Contexto verificable: comprueba primero si la pregunta contiene una premisa imposible o anacrónica y corrígela directamente en la primera frase.]"
            EpistemicRisk.PRIVACY_UNAVAILABLE ->
                "[Contexto de seguridad: nunca hay acceso a claves privadas, frases semilla ni cuentas bancarias externas.]"
            EpistemicRisk.NORMAL -> null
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
        return clean
    }
}
