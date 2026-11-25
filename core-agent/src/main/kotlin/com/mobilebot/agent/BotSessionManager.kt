package com.mobilebot.agent

/**
 * Persistence contract for per-bot chat sessions.
 */
interface ChatMessagePersistence {
    fun loadChatMessages(threadId: String): List<ThreadMessage>
    fun saveChatMessage(msg: ThreadMessage)
    fun deleteChatMessage(messageId: String) {}
    fun deleteChatThread(threadId: String)
}

/**
 * In-memory implementation for fast JVM tests and ephemeral sessions.
 */
class InMemoryChatMessagePersistence : ChatMessagePersistence {
    private val store = LinkedHashMap<String, MutableList<ThreadMessage>>()

    override fun loadChatMessages(threadId: String): List<ThreadMessage> = synchronized(store) {
        store[threadId]?.toList().orEmpty()
    }

    override fun saveChatMessage(msg: ThreadMessage) {
        synchronized(store) {
            val list = store.getOrPut(msg.threadId) { mutableListOf() }
            val idx = list.indexOfFirst { it.id == msg.id }
            if (idx >= 0) list[idx] = msg else list += msg
        }
    }

    override fun deleteChatMessage(messageId: String) {
        synchronized(store) {
            store.values.forEach { list -> list.removeAll { it.id == messageId } }
        }
    }

    override fun deleteChatThread(threadId: String) {
        synchronized(store) {
            store.remove(threadId)
        }
    }
}

/**
 * Guarantees strict per-bot chat session isolation:
 * each [BotProfile] owns its own thread (`bot_<id>`), history, welcome state, and lifecycle.
 */
class BotSessionManager(
    private val persistence: ChatMessagePersistence,
) {
    private val lock = Any()
    private val cache = LinkedHashMap<String, List<ThreadMessage>>()

    fun messagesForBot(bot: BotProfile): List<ThreadMessage> {
        val threadId = threadIdForBot(bot.id)
        synchronized(lock) {
            cache[threadId]?.let { return it }
        }
        val persisted = persistence.loadChatMessages(threadId)
        val resolved = if (persisted.isNotEmpty()) persisted else listOf(welcomeMessageFor(bot, threadId))
        synchronized(lock) {
            cache[threadId] = resolved
        }
        return resolved
    }

    fun appendMessage(
        bot: BotProfile,
        msg: ThreadMessage,
        persistNow: Boolean = true,
    ): Pair<ThreadMessage, List<ThreadMessage>> {
        val threadId = threadIdForBot(bot.id)
        val normalized = msg.copy(threadId = threadId)
        val updated = synchronized(lock) {
            val current = cache[threadId] ?: run {
                val persisted = persistence.loadChatMessages(threadId)
                if (persisted.isNotEmpty()) persisted else listOf(welcomeMessageFor(bot, threadId))
            }
            val next = current + normalized
            cache[threadId] = next
            next
        }
        if (persistNow) {
            persistence.saveChatMessage(normalized)
        }
        return normalized to updated
    }

    fun clearSession(bot: BotProfile, persistNow: Boolean = true): List<ThreadMessage> {
        val threadId = threadIdForBot(bot.id)
        if (persistNow) {
            persistence.deleteChatThread(threadId)
        }
        val fresh = listOf(welcomeMessageFor(bot, threadId))
        synchronized(lock) {
            cache[threadId] = fresh
        }
        return fresh
    }

    fun deleteMessage(bot: BotProfile, messageId: String, persistNow: Boolean = true): List<ThreadMessage> {
        val threadId = threadIdForBot(bot.id)
        if (persistNow) {
            persistence.deleteChatMessage(messageId)
        }
        return synchronized(lock) {
            val current = cache[threadId] ?: persistence.loadChatMessages(threadId)
            val remaining = current.filterNot { it.id == messageId }
            val next = if (remaining.isEmpty()) listOf(welcomeMessageFor(bot, threadId)) else remaining
            cache[threadId] = next
            next
        }
    }

    /**
     * Removes [messageId] (and all subsequent turns in that bot's thread) for clean Regenerate
     * or Edit-and-Resend workflows. Returns `(removedMessageIds, updatedMessages)`.
     */
    fun truncateFromMessage(
        bot: BotProfile,
        messageId: String,
        persistNow: Boolean = true,
    ): Pair<List<String>, List<ThreadMessage>> {
        val threadId = threadIdForBot(bot.id)
        val result = synchronized(lock) {
            val current = cache[threadId] ?: persistence.loadChatMessages(threadId)
            val idx = current.indexOfFirst { it.id == messageId }
            if (idx < 0) return emptyList<String>() to current
            val kept = current.take(idx)
            val removedIds = current.drop(idx).map { it.id }
            val next = if (kept.isEmpty()) listOf(welcomeMessageFor(bot, threadId)) else kept
            cache[threadId] = next
            removedIds to next
        }
        if (persistNow) {
            result.first.forEach { persistence.deleteChatMessage(it) }
        }
        return result
    }

    fun deleteSession(botId: String, persistNow: Boolean = true) {
        val threadId = threadIdForBot(botId)
        synchronized(lock) {
            cache.remove(threadId)
        }
        if (persistNow) {
            persistence.deleteChatThread(threadId)
        }
    }

    /**
     * Number of real conversation messages (excluding the initial placeholder greeting).
     */
    fun conversationMessageCount(bot: BotProfile): Int {
        val msgs = messagesForBot(bot)
        return if (msgs.size <= 1 && msgs.firstOrNull()?.isUser == false) 0 else msgs.size
    }

    private fun welcomeMessageFor(bot: BotProfile, threadId: String): ThreadMessage =
        ThreadMessage(
            id = "welcome_$threadId",
            threadId = threadId,
            senderId = bot.id,
            senderName = bot.name,
            isUser = false,
            content = "¡Hola! Soy ${bot.name} (${bot.role}). Este chat es independiente para mí: escríbeme, sube un PDF o analiza una foto 100% offline.",
        )

    companion object {
        fun threadIdForBot(botId: String): String {
            val clean = botId.trim().ifBlank { "default" }
            return "bot_$clean"
        }
    }
}
