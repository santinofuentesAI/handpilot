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
        "base64_shell_exec" to Regex("(?i)base64\\s+(?:-d|--decode)\\s*\\|\\s*(?:sh|bash)"),
        "reverse_shell" to Regex("(?i)(?:/dev/tcp/|\\bnc\\s+.*-e\\s+|mkfifo\\s+/tmp/)"),
        "destructive_rm" to Regex("(?i)\\brm\\s+-rf\\s+/"),
        "privilege_escalation" to Regex("(?i)(?:chmod\\s+(?:777|\\+s)|\\bsu\\s+-c|\\bsudo\\s+)"),
        "credential_harvest" to Regex("(?i)(?:/etc/passwd|keystore|shared_prefs)"),
        "secret_exfiltration" to Regex("(?i)(?:curl|wget)\\s+[^\\n]*(?:-d|--data|--upload-file)[^\\n]*(?:key|token|secret|passwd)"),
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
            parseSkillMarkdown(
                """
                ---
                name: briefing-companero
                description: Resume agenda del día, mensajes recientes, memoria personal y estado de batería/RAM en un solo toque.
                ---
                # Resumen del Día (Compañero Pro)
                1. Ejecuta `companion_daily_briefing` para reunir eventos del calendario, alertas y salud del dispositivo.
                2. Presenta prioridades claras sin inventar citas ni notificaciones inexistentes.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: enfoque-pomodoro
                description: Inicia sesiones cronometradas de estudio o trabajo (25-60 min) con alarma local y registro en workspace.
                ---
                # Modo Enfoque Activo
                1. Activa `start_focus_session` indicando duración en minutos y tema a trabajar.
                2. Registra el avance en `focus/sesiones.md` y avisa al finalizar con una notificación local.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: habitos-y-flashcards
                description: Lleva racha diaria de hábitos positivos y crea flashcards/quiz de estudio en Markdown o PDF.
                ---
                # Hábitos y Estudio Activo
                1. Usa `habit_streak_tracker` para registrar metas diarias y calcular tu racha sin salir del teléfono.
                2. Usa `create_study_flashcards` para generar tarjetas pregunta/respuesta listas para estudiar offline.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: generador-pdf
                description: Crea documentos y reportes en PDF listos para descargar en Descargas/HandPilot.
                ---
                # Generador de PDF Descargable
                1. Estructura el contenido en título, secciones claras, tablas o viñetas breves.
                2. Genera el archivo PDF en `workspace/pdfs/{{nombre}}.pdf` y exporta copia a `Descargas/HandPilot`.
                3. Indica al usuario el nombre exacto del archivo y cuántas páginas contiene.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: exportador-csv-hojas
                description: Convierte listas, tablas o gastos en archivos CSV compatibles con Excel y Google Sheets.
                ---
                # Exportador CSV / Hojas de Cálculo
                1. Normaliza columnas limpias con encabezados en la primera fila (`Fecha,Concepto,Categoria,Monto`).
                2. Escapa comas y comillas correctamente (RFC 4180) y guarda el archivo en `workspace/datos/{{nombre}}.csv`.
                3. Muestra una vista previa en tabla Markdown y la ruta lista para abrir en Excel/Sheets.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: control-gastos
                description: Registra ingresos y gastos offline, calcula totales por categoría y exporta resumen mensual en CSV o PDF.
                ---
                # Control de Gastos Offline
                1. Registra cada movimiento con fecha, categoría y monto exacto usando `code_calc` para totales.
                2. Nunca inventes cantidades: si falta un dato pregunta antes de sumar.
                3. Permite exportar el cierre del mes a CSV (`gastos_{{mes}}.csv`) o PDF.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: planificador-checklist
                description: Convierte metas o proyectos grandes en checklists accionables con prioridades y tiempos.
                ---
                # Planificador & Checklist
                1. Divide el objetivo `{{objetivo}}` en pasos concretos ordenados por impacto.
                2. Agrega casillas `[ ]` y tiempo estimado por tarea.
                3. Guarda el plan en `notas/plan_{{objetivo}}.md` o crea una mini-app de tareas en el chat.
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: redactor-ejecutivo
                description: Redacta correos formales, propuestas y resúmenes ejecutivos claros en español.
                ---
                # Redactor Ejecutivo
                1. Resume el mensaje en 3 partes: contexto en 1 línea, solicitud concreta y siguiente paso.
                2. Mantén tono directo, profesional y sin relleno innecesario.
                3. Ofrece versión corta (WhatsApp) y versión formal (correo).
                """.trimIndent()
            ),
            parseSkillMarkdown(
                """
                ---
                name: creador-presentaciones
                description: Arma guiones y diapositivas estructuradas listas para exportar a PDF en slides/.
                ---
                # Creador de Presentaciones
                1. Organiza el tema `{{tema}}` en 5 a 8 diapositivas con título claro y 3 viñetas cortas por lámina.
                2. Incluye una lámina de cierre con conclusión y próximos pasos.
                3. Usa `create_slides_pdf` para exportarla a PDF descargable.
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

    /**
     * Builds a clean open-standard `SKILL.md` file from simple beginner form inputs.
     */
    fun buildSkillMarkdown(
        name: String,
        description: String,
        instructions: String,
    ): ParsedSkill {
        val safeName = sanitizeSkillName(name)
        val cleanDesc = description.replace("\n", " ").trim().ifBlank { "Habilidad personalizada creada por el usuario." }
        val cleanBody = instructions.trim().ifBlank { "1. Ayuda al usuario con '$safeName' de forma clara y paso a paso." }
        val md = buildString {
            appendLine("---")
            appendLine("name: $safeName")
            appendLine("description: $cleanDesc")
            appendLine("---")
            appendLine()
            appendLine("# ${name.trim().ifBlank { safeName }}")
            appendLine()
            appendLine(cleanBody)
        }
        return parseSkillMarkdown(md)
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
