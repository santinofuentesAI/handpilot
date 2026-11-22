package com.mobilebot.ecosystem

import com.mobilebot.sandbox.RecordedUiAction
import kotlinx.serialization.Serializable

@Serializable
data class ParsedSkill(
    val name: String,
    val description: String,
    val bodyMarkdown: String,
    val rawMarkdown: String,
    val variables: List<String> = emptyList(),
)

/**
 * Parses open-standard `SKILL.md` / `AGENTS.md` files and compiles
 * `Teach a Task` browser/UI recordings into parameterized skills.
 */
object SkillManager {
    private val FRONTMATTER_REGEX = Regex("^---\\s*\\n(.*?)\\n---\\s*\\n(.*)$", setOf(RegexOption.DOT_MATCHES_ALL))
    private val VAR_REGEX = Regex("\\{\\{([a-zA-Z0-9_]+)\\}\\}")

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
                "name" -> if (v.isNotEmpty()) name = v
                "description" -> desc = v
            }
        }
        val vars = VAR_REGEX.findAll(body).map { it.groupValues[1] }.distinct().toList()
        return ParsedSkill(name, desc, body, trimmed, vars)
    }

    fun compileTeachRecording(skillName: String, goalDescription: String, actions: List<RecordedUiAction>): ParsedSkill {
        val md = buildString {
            appendLine("---")
            appendLine("name: $skillName")
            appendLine("description: $goalDescription")
            appendLine("---")
            appendLine()
            appendLine("# $skillName")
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
