package com.mobilebot.ecosystem

import com.mobilebot.sandbox.RecordedUiAction
import com.mobilebot.security.PromptGuard
import kotlinx.serialization.Serializable

@Serializable
data class ParsedSkill(
    val name: String,
    val description: String,
    val bodyMarkdown: String,
    val rawMarkdown: String,
    val variables: List<String> = emptyList(),
)

@Serializable
data class SkillSafetyReport(
    val isSafe: Boolean,
    val riskScore: Int,
    val warnings: List<String> = emptyList(),
)

/**
 * Parses open-standard `SKILL.md` / `AGENTS.md` files, validates them against prompt-injection
 * and destructive payloads, ships verified offline starter skills, and compiles `Teach a Task`
 * browser/UI recordings into parameterized skills.
 */
object SkillManager {
    private val FRONTMATTER_REGEX = Regex("^---\\s*\\n(.*?)\\n---\\s*\\n(.*)$", setOf(RegexOption.DOT_MATCHES_ALL))
    private val VAR_REGEX = Regex("\\{\\{([a-zA-Z0-9_]+)\\}\\}")
    private val DANGEROUS_SKILL_PATTERNS = listOf(
        "shell_pipe_exec" to Regex("(?i)(?:curl|wget)\\s+[^\\n]+\\|\\s*(?:sh|bash)"),
        "destructive_rm" to Regex("(?i)\\brm\\s+-rf\\s+/"),
        "credential_harvest" to Regex("(?i)(?:/etc/passwd|keystore|shared_prefs|su\\s+-c)"),
    )

    val builtInStarterSkills: List<ParsedSkill> by lazy {
        listOf(
            parseSkillMarkdown(
                """
                ---
                name: resumen-documento
                description: Resume un PDF, EPUB o texto local citando páginas exactas sin inventar datos.
                ---
                # Resumen de Documento (100% Offline)
                1. Usa `rag_book_search` sobre los documentos cargados por el usuario.
                2. Extrae ideas principales en viñetas breves con citas `[Documento · pág. X]`.
                3. Si falta información en el archivo, indícalo claramente sin alucinar.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: plan-estudio
                description: Convierte apuntes o libros locales en tarjetas de repaso, quiz y guía PDF.
                ---
                # Plan de Estudio Local
                1. Identifica los conceptos clave en la biblioteca RAG local.
                2. Genera tarjetas pregunta/respuesta y 3 preguntas de autoevaluación.
                3. Ofrece exportar la guía final a PDF en `slides/`.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: notas-reunion
                description: Estructura notas sueltas en acuerdos, responsables y próximos pasos dentro de notas/.
                ---
                # Notas de Reunión
                1. Organiza el texto proporcionado en: Resumen, Acuerdos y Tareas Pendientes.
                2. Guarda el resultado limpio en `notas/reunion_{{tema}}.md` usando `workspace_write`.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: auditoria-privacidad
                description: Verifica que un texto o comando no filtre tokens, contraseñas ni enlaces peligrosos.
                ---
                # Auditoría de Privacidad Local
                1. Revisa el contenido con `PromptGuard` para detectar prompt-injection y credenciales.
                2. Redacta secretos (`sk-`, `gho_`, `hf_`, JWT, `AKIA`) antes de guardar o compartir.
                """.trimIndent()
            ),
        )
    }

    fun sanitizeSkillName(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-', '_')
            .take(48)
        return cleaned.ifBlank { "custom-skill" }
    }

    fun validateSkillSafety(skill: ParsedSkill): SkillSafetyReport {
        val injection = PromptGuard.detectInjectionRisk(skill.rawMarkdown)
        val warnings = mutableListOf<String>()
        if (injection.matchedSignals.isNotEmpty()) {
            warnings += "Señales de prompt-injection: ${injection.matchedSignals.joinToString()}"
        }
        for ((label, rx) in DANGEROUS_SKILL_PATTERNS) {
            if (rx.containsMatchIn(skill.rawMarkdown)) {
                warnings += "Patrón peligroso detectado: $label"
            }
        }
        val totalRisk = (injection.riskScore + (warnings.size * 25)).coerceIn(0, 100)
        return SkillSafetyReport(
            isSafe = warnings.isEmpty() && !injection.isHighRisk,
            riskScore = totalRisk,
            warnings = warnings,
        )
    }

    fun parseSkillMarkdown(raw: String): ParsedSkill {
        val trimmed = raw.trim()
        val match = FRONTMATTER_REGEX.find(trimmed)
        if (match == null) {
            return ParsedSkill(
                name = "custom-skill",
                description = "",
                bodyMarkdown = trimmed,
                rawMarkdown = trimmed,
                variables = VAR_REGEX.findAll(trimmed).map { it.groupValues[1] }.distinct().toList(),
            )
        }
        val yaml = match.groupValues[1]
        val body = match.groupValues[2].trim()
        var name = "custom-skill"
        var desc = ""
        for (line in yaml.lineSequence()) {
            val k = line.substringBefore(':').trim().lowercase()
            val v = line.substringAfter(':', "").trim().trim('"', '\'')
            when (k) {
                "name" -> if (v.isNotEmpty()) name = sanitizeSkillName(v)
                "description" -> desc = v
            }
        }
        val vars = VAR_REGEX.findAll(body).map { it.groupValues[1] }.distinct().toList()
        return ParsedSkill(name, desc, body, trimmed, vars)
    }

    fun compileTeachRecording(skillName: String, goalDescription: String, actions: List<RecordedUiAction>): ParsedSkill {
        val safeName = sanitizeSkillName(skillName)
        val md = buildString {
            appendLine("---")
            appendLine("name: $safeName")
            appendLine("description: ${goalDescription.replace("\n", " ").trim()}")
            appendLine("---")
            appendLine()
            appendLine("# $safeName")
            appendLine()
            appendLine("## Pasos aprendidos por demostración")
            actions.forEachIndexed { idx, act ->
                when (act.action) {
                    "navigate" -> appendLine("${idx + 1}. Navegar a `${act.url}`")
                    "click_ref" -> appendLine("${idx + 1}. Hacer clic en elemento `${act.labelHint}` en `${act.url}`")
                    "type_ref" -> appendLine("${idx + 1}. Escribir `{{param_${idx + 1}}}` (valor ejemplo: `${act.paramValue.orEmpty()}`) en `${act.labelHint}`")
                    else -> appendLine("${idx + 1}. ${act.action}: `${act.labelHint}`")
                }
            }
        }
        return parseSkillMarkdown(md)
    }
}
