package com.mobilebot.ecosystem

import com.mobilebot.security.PromptGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class PersonalMemoryFact(
    val id: String = UUID.randomUUID().toString(),
    val fact: String,
    val tags: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
)

interface PersonalMemoryPersistence {
    fun loadMemories(): List<PersonalMemoryFact>
    fun saveMemory(item: PersonalMemoryFact)
    fun deleteMemory(id: String)
}

/**
 * Encrypted local personal memory store ("Recuerda que..." / "Olvida lo de...").
 * Blocks secrets or prompt-injection payloads from being memorized and provides real deletion.
 */
class PersonalMemoryStore(
    private val persistence: PersonalMemoryPersistence? = null,
) {
    private val lock = Any()
    private val _memories = MutableStateFlow(persistence?.loadMemories().orEmpty())
    val memories: StateFlow<List<PersonalMemoryFact>> = _memories.asStateFlow()

    fun remember(rawFact: String): Result<PersonalMemoryFact> {
        val clean = rawFact.trim()
        if (clean.length < 3) {
            return Result.failure(IllegalArgumentException("Escribe un dato concreto para recordar."))
        }
        val risk = PromptGuard.detectInjectionRisk(clean)
        if (risk.isHighRisk || risk.matchedSignals.isNotEmpty()) {
            return Result.failure(SecurityException("Bloqueado por seguridad en memoria personal."))
        }
        if (risk.hasLeakedSecrets) {
            return Result.failure(
                SecurityException("Por privacidad, no guardes contraseñas, tarjetas ni claves en la memoria del chat (${risk.leakedSecretTypes.joinToString()}).")
            )
        }

        val tokens = tokenize(clean)
        synchronized(lock) {
            val existing = _memories.value.firstOrNull { it.fact.equals(clean, ignoreCase = true) }
            if (existing != null) return Result.success(existing)

            val factItem = PersonalMemoryFact(
                fact = clean.take(400),
                tags = tokens.take(6),
            )
            persistence?.saveMemory(factItem)
            _memories.value = (listOf(factItem) + _memories.value).take(250)
            return Result.success(factItem)
        }
    }

    fun recall(query: String, limit: Int = 5): List<PersonalMemoryFact> {
        val all = _memories.value
        if (all.isEmpty()) return emptyList()
        val cleanQ = query.trim().lowercase()
        if (cleanQ.isBlank() || cleanQ in setOf("todo", "todos", "mis recuerdos", "memoria")) {
            return all.take(limit)
        }
        val qTokens = tokenize(cleanQ)
        if (qTokens.isEmpty()) return all.take(limit)
        return all
            .map { item ->
                val fTokens = tokenize(item.fact)
                val overlap = qTokens.count { q -> fTokens.any { f -> f.startsWith(q) || q.startsWith(f) } }
                val exactPhrase = if (cleanQ in item.fact.lowercase()) 3 else 0
                item to (overlap + exactPhrase)
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    fun forgetById(id: String): Boolean {
        synchronized(lock) {
            val target = _memories.value.firstOrNull { it.id == id } ?: return false
            persistence?.deleteMemory(target.id)
            _memories.value = _memories.value.filterNot { it.id == target.id }
            return true
        }
    }

    fun forgetMatching(query: String): List<PersonalMemoryFact> {
        val qTokens = tokenize(query)
        if (qTokens.isEmpty()) return emptyList()
        synchronized(lock) {
            val matches = _memories.value.filter { item ->
                val fTokens = tokenize(item.fact)
                qTokens.any { q -> fTokens.any { f -> f.startsWith(q) || q.startsWith(f) } }
            }
            if (matches.isEmpty()) return emptyList()
            val matchIds = matches.map { it.id }.toSet()
            matches.forEach { persistence?.deleteMemory(it.id) }
            _memories.value = _memories.value.filterNot { it.id in matchIds }
            return matches
        }
    }

    fun buildPromptContext(userPrompt: String, maxChars: Int = 380): String {
        val hits = recall(userPrompt, limit = 4)
        if (hits.isEmpty()) return ""
        return buildString {
            appendLine("[Memoria personal del usuario]")
            var chars = 0
            for (h in hits) {
                val line = "- ${h.fact}"
                if (chars + line.length > maxChars) break
                appendLine(line)
                chars += line.length
            }
        }.trim()
    }

    private fun tokenize(text: String): List<String> {
        val stopWords = setOf("de", "la", "el", "los", "las", "un", "una", "mi", "mis", "tu", "en", "para", "con", "que", "por", "del", "sobre")
        return text.lowercase()
            .split(Regex("[^a-z0-9áéíóúüñ]+"))
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()
    }
}
