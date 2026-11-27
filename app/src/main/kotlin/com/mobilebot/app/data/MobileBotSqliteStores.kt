package com.mobilebot.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.mobilebot.agent.AgentExecutionStep
import com.mobilebot.agent.ChatMessagePersistence
import com.mobilebot.agent.MessageCardType
import com.mobilebot.agent.ThreadMessage
import com.mobilebot.ecosystem.IndexedBook
import com.mobilebot.ecosystem.McpServerConfig
import com.mobilebot.ecosystem.McpServerPersistence
import com.mobilebot.ecosystem.MemoryDocumentChunk
import com.mobilebot.ecosystem.MemoryPersistence
import com.mobilebot.ecosystem.PersonalMemoryFact
import com.mobilebot.ecosystem.PersonalMemoryPersistence
import com.mobilebot.ecosystem.RoutinePersistence
import com.mobilebot.ecosystem.RoutineSpec
import com.mobilebot.security.AuditEntry
import com.mobilebot.security.AuditPersistence
import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import com.mobilebot.selfimprove.FailureEntry
import com.mobilebot.selfimprove.FailureJournalPersistence
import com.mobilebot.selfimprove.FailureKind
import com.mobilebot.selfimprove.InstinctOrigin
import com.mobilebot.selfimprove.InstinctPersistence
import com.mobilebot.selfimprove.InstinctRule
import com.mobilebot.selfimprove.InstinctScope
import com.mobilebot.selfimprove.LessonLearned
import com.mobilebot.selfimprove.ReflectionLessonPersistence
import com.mobilebot.selfimprove.SkillHistoryPersistence
import com.mobilebot.selfimprove.SkillVersion
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Durable SQLite backing store (`mobilebot_core.db`) persisting audit logs, failure journal,
 * learned instincts, reflection lessons, versioned skill history, companion settings, chat messages,
 * local Book RAG vectors/chunks, routines, and MCP servers.
 */
class MobileBotSqliteStores(
    context: Context,
    private val atRestCipher: com.mobilebot.app.security.AndroidKeystoreOAuthStore =
        com.mobilebot.app.security.AndroidKeystoreOAuthStore(context),
) :
    SQLiteOpenHelper(context.applicationContext, "mobilebot_core.db", null, 5),
    AuditPersistence,
    FailureJournalPersistence,
    InstinctPersistence,
    ReflectionLessonPersistence,
    SkillHistoryPersistence,
    MemoryPersistence,
    RoutinePersistence,
    McpServerPersistence,
    PersonalMemoryPersistence,
    ChatMessagePersistence {

    private val json = Json { ignoreUnknownKeys = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE audit_log (
                id TEXT PRIMARY KEY,
                timestamp_ms INTEGER NOT NULL,
                bot_id TEXT NOT NULL,
                tool_name TEXT NOT NULL,
                category TEXT NOT NULL,
                args_sanitized TEXT NOT NULL,
                taint TEXT NOT NULL,
                decision TEXT NOT NULL,
                outcome TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                approval_arg_hash TEXT NOT NULL DEFAULT '',
                prev_hash TEXT NOT NULL DEFAULT '',
                entry_hash TEXT NOT NULL DEFAULT '',
                biometric_verified INTEGER NOT NULL DEFAULT 0,
                entry_mac TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE failure_journal (
                id TEXT PRIMARY KEY,
                bot_id TEXT NOT NULL,
                model_id TEXT NOT NULL,
                task_category TEXT NOT NULL,
                tool_name TEXT,
                kind TEXT NOT NULL,
                symptom TEXT NOT NULL,
                correction_or_fix TEXT,
                taint TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                reflected INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE learned_instincts (
                id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE reflection_lessons (
                id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE skill_history (
                skill_id TEXT PRIMARY KEY,
                versions_json TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE chat_messages (
                id TEXT PRIMARY KEY,
                thread_id TEXT NOT NULL,
                sender_id TEXT NOT NULL,
                sender_name TEXT NOT NULL,
                is_user INTEGER NOT NULL,
                content TEXT NOT NULL,
                card_type TEXT NOT NULL,
                attachments_json TEXT NOT NULL,
                execution_steps_json TEXT NOT NULL DEFAULT '[]',
                timestamp_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_messages_thread ON chat_messages(thread_id, timestamp_ms)")
        db.execSQL(
            """
            CREATE TABLE kv_settings (
                k TEXT PRIMARY KEY,
                v TEXT NOT NULL
            )
            """.trimIndent()
        )
        ensurePhase4Schema(db)
        ensurePhase5Schema(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            ensurePhase4Schema(db)
        }
        if (oldVersion < 3) {
            runCatching {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN execution_steps_json TEXT NOT NULL DEFAULT '[]'")
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_messages_thread ON chat_messages(thread_id, timestamp_ms)")
        }
        if (oldVersion < 4) {
            runCatching { db.execSQL("ALTER TABLE audit_log ADD COLUMN approval_arg_hash TEXT NOT NULL DEFAULT ''") }
            runCatching { db.execSQL("ALTER TABLE audit_log ADD COLUMN prev_hash TEXT NOT NULL DEFAULT ''") }
            runCatching { db.execSQL("ALTER TABLE audit_log ADD COLUMN entry_hash TEXT NOT NULL DEFAULT ''") }
        }
        if (oldVersion < 5) {
            runCatching { db.execSQL("ALTER TABLE audit_log ADD COLUMN biometric_verified INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE audit_log ADD COLUMN entry_mac TEXT NOT NULL DEFAULT ''") }
            ensurePhase5Schema(db)
        }
    }

    private fun ensurePhase5Schema(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS personal_memories (
                id TEXT PRIMARY KEY,
                fact_encrypted TEXT NOT NULL,
                tags_json TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun ensurePhase4Schema(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS rag_books (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                file_path TEXT NOT NULL,
                format TEXT NOT NULL,
                total_pages INTEGER NOT NULL,
                chunk_count INTEGER NOT NULL,
                scope_id TEXT NOT NULL,
                added_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS rag_chunks (
                id TEXT PRIMARY KEY,
                scope_id TEXT NOT NULL,
                source_path TEXT NOT NULL,
                text TEXT NOT NULL,
                embedding_blob BLOB,
                created_at_ms INTEGER NOT NULL,
                book_id TEXT,
                page_label TEXT NOT NULL DEFAULT '',
                chunk_index INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_rag_chunks_book ON rag_chunks(book_id)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS routines (
                id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS mcp_servers (
                id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    // ---- AuditPersistence ----

    override fun loadEntries(): List<AuditEntry> {
        val list = mutableListOf<AuditEntry>()
        readableDatabase.rawQuery(
            "SELECT id, timestamp_ms, bot_id, tool_name, category, args_sanitized, taint, decision, outcome, duration_ms, approval_arg_hash, prev_hash, entry_hash, biometric_verified, entry_mac FROM audit_log ORDER BY timestamp_ms ASC LIMIT 1000",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                runCatching {
                    list += AuditEntry(
                        id = c.getString(0),
                        timestampMs = c.getLong(1),
                        botId = c.getString(2),
                        toolName = c.getString(3),
                        category = ToolCategory.valueOf(c.getString(4)),
                        argumentsSanitized = atRestCipher.decryptAtRest(c.getString(5)),
                        taint = TaintOrigin.valueOf(c.getString(6)),
                        decision = c.getString(7),
                        outcome = c.getString(8),
                        durationMs = c.getLong(9),
                        approvalArgHash = c.getString(10).orEmpty(),
                        prevHash = c.getString(11).orEmpty(),
                        entryHash = c.getString(12).orEmpty(),
                        biometricVerified = c.getInt(13) != 0,
                        entryMac = c.getString(14).orEmpty(),
                    )
                }
            }
        }
        return list
    }

    override fun saveEntry(entry: AuditEntry) {
        val cv = ContentValues().apply {
            put("id", entry.id)
            put("timestamp_ms", entry.timestampMs)
            put("bot_id", entry.botId)
            put("tool_name", entry.toolName)
            put("category", entry.category.name)
            put("args_sanitized", atRestCipher.encryptAtRest(entry.argumentsSanitized))
            put("taint", entry.taint.name)
            put("decision", entry.decision)
            put("outcome", entry.outcome)
            put("duration_ms", entry.durationMs)
            put("approval_arg_hash", entry.approvalArgHash)
            put("prev_hash", entry.prevHash)
            put("entry_hash", entry.entryHash)
            put("biometric_verified", if (entry.biometricVerified) 1 else 0)
            put("entry_mac", entry.entryMac)
        }
        writableDatabase.insertWithOnConflict("audit_log", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---- FailureJournalPersistence ----

    override fun loadFailures(): List<FailureEntry> {
        val list = mutableListOf<FailureEntry>()
        readableDatabase.rawQuery(
            "SELECT id, bot_id, model_id, task_category, tool_name, kind, symptom, correction_or_fix, taint, timestamp_ms, reflected FROM failure_journal ORDER BY timestamp_ms ASC LIMIT 500",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                runCatching {
                    list += FailureEntry(
                        id = c.getString(0),
                        botId = c.getString(1),
                        modelId = c.getString(2),
                        taskCategory = c.getString(3),
                        toolName = c.getString(4),
                        kind = FailureKind.valueOf(c.getString(5)),
                        symptom = c.getString(6),
                        correctionOrFix = c.getString(7),
                        taint = TaintOrigin.valueOf(c.getString(8)),
                        timestampMs = c.getLong(9),
                        reflected = c.getInt(10) != 0,
                    )
                }
            }
        }
        return list
    }

    override fun appendFailure(entry: FailureEntry) {
        val cv = ContentValues().apply {
            put("id", entry.id)
            put("bot_id", entry.botId)
            put("model_id", entry.modelId)
            put("task_category", entry.taskCategory)
            put("tool_name", entry.toolName)
            put("kind", entry.kind.name)
            put("symptom", entry.symptom)
            put("correction_or_fix", entry.correctionOrFix)
            put("taint", entry.taint.name)
            put("timestamp_ms", entry.timestampMs)
            put("reflected", if (entry.reflected) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("failure_journal", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun markReflected(ids: Set<String>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply { put("reflected", 1) }
            for (id in ids) {
                db.update("failure_journal", cv, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- InstinctPersistence ----

    override fun loadRules(): List<InstinctRule> {
        val out = mutableListOf<InstinctRule>()
        readableDatabase.rawQuery("SELECT payload_json FROM learned_instincts ORDER BY updated_at_ms ASC", null).use { c ->
            while (c.moveToNext()) {
                runCatching { out += json.decodeFromString<InstinctRule>(c.getString(0)) }
            }
        }
        return out
    }

    override fun saveRules(rules: List<InstinctRule>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("learned_instincts", null, null)
            for (r in rules) {
                val cv = ContentValues().apply {
                    put("id", r.id)
                    put("payload_json", json.encodeToString(r))
                    put("updated_at_ms", r.updatedAtMs)
                }
                db.insert("learned_instincts", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- ReflectionLessonPersistence ----

    override fun loadLessons(): List<LessonLearned> {
        val out = mutableListOf<LessonLearned>()
        readableDatabase.rawQuery("SELECT payload_json FROM reflection_lessons ORDER BY created_at_ms ASC LIMIT 300", null).use { c ->
            while (c.moveToNext()) {
                runCatching { out += json.decodeFromString<LessonLearned>(c.getString(0)) }
            }
        }
        return out
    }

    override fun saveLessons(lessons: List<LessonLearned>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("reflection_lessons", null, null)
            for (l in lessons) {
                val cv = ContentValues().apply {
                    put("id", l.id)
                    put("payload_json", json.encodeToString(l))
                    put("created_at_ms", l.createdAtMs)
                }
                db.insert("reflection_lessons", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- MemoryPersistence (Local Book RAG + Vector Chunks) ----

    override fun loadChunks(): List<MemoryDocumentChunk> {
        val out = mutableListOf<MemoryDocumentChunk>()
        readableDatabase.rawQuery(
            "SELECT id, scope_id, source_path, text, embedding_blob, created_at_ms, book_id, page_label, chunk_index FROM rag_chunks ORDER BY created_at_ms ASC LIMIT 12000",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                runCatching {
                    val blob = if (c.isNull(4)) null else c.getBlob(4)
                    val bookId = if (c.isNull(6)) null else c.getString(6)
                    out += MemoryDocumentChunk(
                        id = c.getString(0),
                        scopeId = c.getString(1),
                        sourcePath = c.getString(2),
                        text = c.getString(3),
                        embedding = decodeFloatArray(blob),
                        createdAtMs = c.getLong(5),
                        bookId = bookId,
                        pageLabel = c.getString(7).orEmpty(),
                        chunkIndex = c.getInt(8),
                    )
                }
            }
        }
        return out
    }

    override fun appendChunks(chunks: List<MemoryDocumentChunk>) {
        if (chunks.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (ch in chunks) {
                val cv = ContentValues().apply {
                    put("id", ch.id)
                    put("scope_id", ch.scopeId)
                    put("source_path", ch.sourcePath)
                    put("text", ch.text)
                    val blob = encodeFloatArray(ch.embedding)
                    if (blob != null) put("embedding_blob", blob) else putNull("embedding_blob")
                    put("created_at_ms", ch.createdAtMs)
                    if (ch.bookId != null) put("book_id", ch.bookId) else putNull("book_id")
                    put("page_label", ch.pageLabel)
                    put("chunk_index", ch.chunkIndex)
                }
                db.insertWithOnConflict("rag_chunks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun deleteChunksByBookId(bookId: String) {
        writableDatabase.delete("rag_chunks", "book_id = ?", arrayOf(bookId))
    }

    override fun loadBooks(): List<IndexedBook> {
        val out = mutableListOf<IndexedBook>()
        readableDatabase.rawQuery(
            "SELECT id, title, file_path, format, total_pages, chunk_count, scope_id, added_at_ms FROM rag_books ORDER BY added_at_ms DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                out += IndexedBook(
                    id = c.getString(0),
                    title = c.getString(1),
                    filePath = c.getString(2),
                    format = c.getString(3),
                    totalPages = c.getInt(4),
                    chunkCount = c.getInt(5),
                    scopeId = c.getString(6),
                    addedAtMs = c.getLong(7),
                )
            }
        }
        return out
    }

    override fun saveBook(book: IndexedBook) {
        val cv = ContentValues().apply {
            put("id", book.id)
            put("title", book.title)
            put("file_path", book.filePath)
            put("format", book.format)
            put("total_pages", book.totalPages)
            put("chunk_count", book.chunkCount)
            put("scope_id", book.scopeId)
            put("added_at_ms", book.addedAtMs)
        }
        writableDatabase.insertWithOnConflict("rag_books", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun deleteBook(bookId: String) {
        writableDatabase.delete("rag_books", "id = ?", arrayOf(bookId))
    }

    // ---- RoutinePersistence ----

    override fun loadRoutines(): List<RoutineSpec> {
        val out = mutableListOf<RoutineSpec>()
        readableDatabase.rawQuery("SELECT payload_json FROM routines ORDER BY updated_at_ms DESC", null).use { c ->
            while (c.moveToNext()) {
                runCatching { out += json.decodeFromString<RoutineSpec>(c.getString(0)) }
            }
        }
        return out
    }

    override fun saveRoutines(routines: List<RoutineSpec>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("routines", null, null)
            val now = System.currentTimeMillis()
            for (r in routines) {
                val cv = ContentValues().apply {
                    put("id", r.id)
                    put("payload_json", json.encodeToString(r))
                    put("updated_at_ms", r.lastRunAtMs ?: now)
                }
                db.insert("routines", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- McpServerPersistence ----

    override fun loadServers(): List<McpServerConfig> {
        val out = mutableListOf<McpServerConfig>()
        readableDatabase.rawQuery("SELECT payload_json FROM mcp_servers", null).use { c ->
            while (c.moveToNext()) {
                runCatching { out += json.decodeFromString<McpServerConfig>(c.getString(0)) }
            }
        }
        return out
    }

    override fun saveServers(servers: List<McpServerConfig>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("mcp_servers", null, null)
            for (s in servers) {
                val cv = ContentValues().apply {
                    put("id", s.id)
                    put("payload_json", json.encodeToString(s))
                }
                db.insert("mcp_servers", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun encodeFloatArray(vec: FloatArray?): ByteArray? {
        if (vec == null || vec.isEmpty()) return null
        val buf = ByteBuffer.allocate(vec.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in vec) buf.putFloat(v)
        return buf.array()
    }

    private fun decodeFloatArray(bytes: ByteArray?): FloatArray? {
        if (bytes == null || bytes.size < 4 || bytes.size % 4 != 0) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(bytes.size / 4)
        for (i in out.indices) out[i] = buf.float
        return out
    }

    // ---- SkillHistoryPersistence ----

    override fun loadHistory(): Map<String, List<SkillVersion>> {
        val out = LinkedHashMap<String, List<SkillVersion>>()
        readableDatabase.rawQuery("SELECT skill_id, versions_json FROM skill_history", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                runCatching {
                    out[id] = json.decodeFromString<List<SkillVersion>>(c.getString(1))
                }
            }
        }
        return out
    }

    override fun saveSkillVersions(skillId: String, versions: List<SkillVersion>) {
        val cv = ContentValues().apply {
            put("skill_id", skillId)
            put("versions_json", json.encodeToString(versions))
        }
        writableDatabase.insertWithOnConflict("skill_history", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---- Chat & Companion Settings ----

    override fun loadChatMessages(threadId: String): List<ThreadMessage> {
        val out = mutableListOf<ThreadMessage>()
        readableDatabase.rawQuery(
            "SELECT id, thread_id, sender_id, sender_name, is_user, content, card_type, attachments_json, execution_steps_json, timestamp_ms FROM chat_messages WHERE thread_id = ? ORDER BY timestamp_ms ASC LIMIT 400",
            arrayOf(threadId),
        ).use { c ->
            while (c.moveToNext()) {
                runCatching {
                    val stepsJson = c.getString(8).orEmpty().ifBlank { "[]" }
                    out += ThreadMessage(
                        id = c.getString(0),
                        threadId = c.getString(1),
                        senderId = c.getString(2),
                        senderName = c.getString(3),
                        isUser = c.getInt(4) != 0,
                        content = atRestCipher.decryptAtRest(c.getString(5)),
                        cardType = MessageCardType.valueOf(c.getString(6)),
                        attachmentPaths = json.decodeFromString<List<String>>(c.getString(7)),
                        executionSteps = runCatching {
                            json.decodeFromString<List<AgentExecutionStep>>(stepsJson)
                        }.getOrDefault(emptyList()),
                        timestampMs = c.getLong(9),
                    )
                }
            }
        }
        return out
    }

    override fun saveChatMessage(msg: ThreadMessage) {
        val cv = ContentValues().apply {
            put("id", msg.id)
            put("thread_id", msg.threadId)
            put("sender_id", msg.senderId)
            put("sender_name", msg.senderName)
            put("is_user", if (msg.isUser) 1 else 0)
            put("content", atRestCipher.encryptAtRest(msg.content))
            put("card_type", msg.cardType.name)
            put("attachments_json", json.encodeToString(msg.attachmentPaths))
            put("execution_steps_json", json.encodeToString(msg.executionSteps))
            put("timestamp_ms", msg.timestampMs)
        }
        writableDatabase.insertWithOnConflict("chat_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun deleteChatMessage(messageId: String) {
        writableDatabase.delete("chat_messages", "id = ?", arrayOf(messageId))
    }

    override fun deleteChatThread(threadId: String) {
        writableDatabase.delete("chat_messages", "thread_id = ?", arrayOf(threadId))
    }

    fun getSetting(key: String, defaultValue: String = ""): String {
        readableDatabase.rawQuery("SELECT v FROM kv_settings WHERE k = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return defaultValue
    }

    fun setSetting(key: String, value: String) {
        val cv = ContentValues().apply {
            put("k", key)
            put("v", value)
        }
        writableDatabase.insertWithOnConflict("kv_settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---- PersonalMemoryPersistence ----

    override fun loadMemories(): List<PersonalMemoryFact> {
        val out = mutableListOf<PersonalMemoryFact>()
        readableDatabase.rawQuery(
            "SELECT id, fact_encrypted, tags_json, created_at_ms FROM personal_memories ORDER BY created_at_ms DESC LIMIT 250",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                runCatching {
                    val decrypted = atRestCipher.decryptAtRest(c.getString(1))
                    val tags = runCatching { json.decodeFromString<List<String>>(c.getString(2)) }.getOrDefault(emptyList())
                    out += PersonalMemoryFact(
                        id = c.getString(0),
                        fact = decrypted,
                        tags = tags,
                        createdAtMs = c.getLong(3),
                    )
                }
            }
        }
        return out
    }

    override fun saveMemory(item: PersonalMemoryFact) {
        val cv = ContentValues().apply {
            put("id", item.id)
            put("fact_encrypted", atRestCipher.encryptAtRest(item.fact))
            put("tags_json", json.encodeToString(item.tags))
            put("created_at_ms", item.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("personal_memories", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun deleteMemory(id: String) {
        writableDatabase.delete("personal_memories", "id = ?", arrayOf(id))
    }
}
