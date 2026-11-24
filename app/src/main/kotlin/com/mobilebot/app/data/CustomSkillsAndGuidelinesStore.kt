package com.mobilebot.app.data

import com.mobilebot.ecosystem.SkillManager
import com.mobilebot.sandbox.WorkspaceManager
import com.mobilebot.security.PromptGuard
import com.mobilebot.selfimprove.SkillSelfPatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class UserGuideline(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val ruleText: String,
    val scopeBotId: String = "ALL", // "ALL" or specific botId
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class UserSkillEntry(
    val name: String,
    val description: String,
    val bodyMarkdown: String,
    val rawMarkdown: String,
    val isBuiltIn: Boolean,
    val enabled: Boolean,
    val riskScore: Int,
    val warnings: List<String> = emptyList(),
)

/**
 * Local-first persistent store for user-created Guidelines (permanent instructions) and
 * open-standard `SKILL.md` Skills stored under `workspace/skills/`, with mandatory
 * cybersecurity validation (`PromptGuard` + `SkillManager.validateSkillSafety`).
 */
class CustomSkillsAndGuidelinesStore(
    private val db: MobileBotSqliteStores,
    private val workspace: WorkspaceManager,
    private val skillPatcher: SkillSelfPatcher,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _guidelines = MutableStateFlow<List<UserGuideline>>(loadGuidelines())
    val guidelines: StateFlow<List<UserGuideline>> = _guidelines.asStateFlow()

    private val _skills = MutableStateFlow<List<UserSkillEntry>>(emptyList())
    val skills: StateFlow<List<UserSkillEntry>> = _skills.asStateFlow()

    init {
        reloadSkills()
    }

    // ---- Guidelines ----

    private fun loadGuidelines(): List<UserGuideline> {
        val raw = db.getSetting(KEY_GUIDELINES, "")
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<UserGuideline>>(raw) }.getOrDefault(emptyList())
    }

    private fun persistGuidelines(list: List<UserGuideline>) {
        _guidelines.value = list
        db.setSetting(KEY_GUIDELINES, json.encodeToString(list))
    }

    fun saveGuideline(
        title: String,
        ruleText: String,
        scopeBotId: String = "ALL",
        existingId: String? = null,
    ): Result<UserGuideline> {
        val cleanTitle = title.trim()
        val cleanRule = ruleText.trim()
        if (cleanTitle.isBlank() || cleanRule.isBlank()) {
            return Result.failure(IllegalArgumentException("Escribe un título y una regla clara."))
        }
        val combined = "$cleanTitle\n$cleanRule"
        val risk = PromptGuard.detectInjectionRisk(combined)
        if (risk.isHighRisk || risk.matchedSignals.isNotEmpty()) {
            return Result.failure(
                SecurityException("Bloqueado por seguridad: se detectaron señales peligrosas (${risk.matchedSignals.joinToString()}).")
            )
        }
        if (risk.hasLeakedSecrets) {
            return Result.failure(
                SecurityException("Por privacidad, no guardes contraseñas ni claves privadas en tus guidelines (${risk.leakedSecretTypes.joinToString()}).")
            )
        }

        val current = _guidelines.value
        val item = if (existingId != null && current.any { it.id == existingId }) {
            current.first { it.id == existingId }.copy(
                title = cleanTitle,
                ruleText = cleanRule,
                scopeBotId = scopeBotId,
            )
        } else {
            UserGuideline(
                title = cleanTitle,
                ruleText = cleanRule,
                scopeBotId = scopeBotId,
                enabled = true,
            )
        }
        val updated = if (existingId != null && current.any { it.id == existingId }) {
            current.map { if (it.id == existingId) item else it }
        } else {
            listOf(item) + current
        }
        persistGuidelines(updated)
        return Result.success(item)
    }

    fun toggleGuideline(id: String, enabled: Boolean) {
        persistGuidelines(_guidelines.value.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun deleteGuideline(id: String) {
        persistGuidelines(_guidelines.value.filterNot { it.id == id })
    }

    // ---- Custom & Built-in Skills ----

    private fun loadDisabledSkills(): Set<String> {
        val raw = db.getSetting(KEY_DISABLED_SKILLS, "")
        if (raw.isBlank()) return emptySet()
        return runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet())
    }

    private fun saveDisabledSkills(set: Set<String>) {
        db.setSetting(KEY_DISABLED_SKILLS, json.encodeToString(set.toList()))
    }

    fun reloadSkills() {
        val disabled = loadDisabledSkills()
        val byName = LinkedHashMap<String, UserSkillEntry>()

        // 1. Load custom skills persisted in workspace/skills/*.md first so they appear at the top
        val customFiles = runCatching {
            workspace.list(recursive = true)
                .filter { !it.isDirectory && it.relativePath.startsWith("skills/") && it.relativePath.endsWith(".md") }
        }.getOrDefault(emptyList())

        for (entry in customFiles) {
            val raw = runCatching { workspace.readText(entry.relativePath) }.getOrNull().orEmpty()
            if (raw.isBlank()) continue
            val parsed = SkillManager.parseSkillMarkdown(raw)
            val safety = SkillManager.validateSkillSafety(parsed)
            skillPatcher.registerInitial(parsed.name, parsed.rawMarkdown)
            byName[parsed.name] = UserSkillEntry(
                name = parsed.name,
                description = parsed.description.ifBlank { "Skill personalizada" },
                bodyMarkdown = parsed.bodyMarkdown,
                rawMarkdown = parsed.rawMarkdown,
                isBuiltIn = false,
                enabled = safety.isSafe && parsed.name !in disabled,
                riskScore = safety.riskScore,
                warnings = safety.warnings,
            )
        }

        // 2. Append verified built-in starter skills (unless overridden by a custom skill of the same name)
        for (builtIn in SkillManager.builtInStarterSkills) {
            if (builtIn.name in byName) continue
            val safety = SkillManager.validateSkillSafety(builtIn)
            skillPatcher.registerInitial(builtIn.name, builtIn.rawMarkdown)
            byName[builtIn.name] = UserSkillEntry(
                name = builtIn.name,
                description = builtIn.description,
                bodyMarkdown = builtIn.bodyMarkdown,
                rawMarkdown = builtIn.rawMarkdown,
                isBuiltIn = true,
                enabled = builtIn.name !in disabled,
                riskScore = safety.riskScore,
                warnings = safety.warnings,
            )
        }

        _skills.value = byName.values.toList()
    }

    fun saveCustomSkill(
        name: String,
        description: String,
        instructions: String,
    ): Result<UserSkillEntry> {
        if (name.trim().isBlank()) {
            return Result.failure(IllegalArgumentException("Escribe un nombre para tu skill."))
        }
        if (instructions.trim().isBlank()) {
            return Result.failure(IllegalArgumentException("Describe los pasos o instrucciones que debe seguir la skill."))
        }
        val parsed = SkillManager.buildSkillMarkdown(name, description, instructions)
        val safety = SkillManager.validateSkillSafety(parsed)
        if (!safety.isSafe) {
            return Result.failure(
                SecurityException("Skill bloqueada por seguridad: ${safety.warnings.joinToString("; ")}")
            )
        }
        val secretCheck = PromptGuard.detectLeakedSecrets(parsed.rawMarkdown)
        if (secretCheck.isNotEmpty()) {
            return Result.failure(
                SecurityException("Por privacidad, no incluyas claves o contraseñas dentro de una skill (${secretCheck.joinToString()}).")
            )
        }
        val relPath = "skills/${parsed.name}.md"
        workspace.writeText(relPath, parsed.rawMarkdown)
        skillPatcher.registerInitial(parsed.name, parsed.rawMarkdown)
        val disabled = loadDisabledSkills() - parsed.name
        saveDisabledSkills(disabled)
        reloadSkills()
        val saved = _skills.value.firstOrNull { it.name == parsed.name }
            ?: UserSkillEntry(
                name = parsed.name,
                description = parsed.description,
                bodyMarkdown = parsed.bodyMarkdown,
                rawMarkdown = parsed.rawMarkdown,
                isBuiltIn = false,
                enabled = true,
                riskScore = safety.riskScore,
                warnings = safety.warnings,
            )
        return Result.success(saved)
    }

    fun toggleSkill(name: String, enabled: Boolean) {
        val next = if (enabled) loadDisabledSkills() - name else loadDisabledSkills() + name
        saveDisabledSkills(next)
        reloadSkills()
    }

    fun deleteCustomSkill(name: String) {
        val relPath = "skills/${SkillManager.sanitizeSkillName(name)}.md"
        runCatching { workspace.delete(relPath) }
        saveDisabledSkills(loadDisabledSkills() - name)
        reloadSkills()
    }

    /**
     * Builds a compact, bounded prompt block injecting the user's active custom Guidelines
     * and relevant active Skills into every bot turn (chat & local voice call).
     */
    fun buildActivePromptContext(botId: String, userPrompt: String): String {
        val activeGuidelines = _guidelines.value
            .filter { it.enabled && (it.scopeBotId == "ALL" || it.scopeBotId == botId) }
            .take(8)

        val lowerPrompt = userPrompt.lowercase()
        val enabledSkills = _skills.value.filter { it.enabled }
        val matchedSkills = enabledSkills
            .sortedByDescending { skill ->
                val nameHit = if (skill.name.lowercase() in lowerPrompt || skill.name.replace("-", " ") in lowerPrompt) 10 else 0
                val customBonus = if (!skill.isBuiltIn) 3 else 0
                nameHit + customBonus
            }
            .take(4)

        if (activeGuidelines.isEmpty() && matchedSkills.isEmpty()) return ""

        return buildString {
            if (activeGuidelines.isNotEmpty()) {
                appendLine("[Directrices personalizadas del usuario (Guidelines)]")
                var chars = 0
                for (g in activeGuidelines) {
                    val line = "- ${g.title}: ${g.ruleText}"
                    if (chars + line.length > 900) break
                    appendLine(line)
                    chars += line.length
                }
            }
            if (matchedSkills.isNotEmpty()) {
                appendLine("\n[Skills activas del usuario]")
                var chars = 0
                for (s in matchedSkills) {
                    val isExplicitlyRequested = s.name.lowercase() in lowerPrompt || s.name.replace("-", " ") in lowerPrompt
                    val block = if (isExplicitlyRequested) {
                        "- Skill '${s.name}' (${s.description}):\n${s.bodyMarkdown.take(360)}"
                    } else {
                        "- ${s.name}: ${s.description}"
                    }
                    if (chars + block.length > 950) break
                    appendLine(block)
                    chars += block.length
                }
            }
        }.trim()
    }

    companion object {
        private const val KEY_GUIDELINES = "custom_guidelines_json"
        private const val KEY_DISABLED_SKILLS = "disabled_skills_json"
    }
}
