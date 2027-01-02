package com.example.looma.feature.agent.data.memory

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.storage.checkpointWalBestEffort
import com.google.adk.kt.events.Event
import com.google.adk.kt.memory.MemoryEntry
import com.google.adk.kt.memory.MemoryService
import com.google.adk.kt.memory.SearchMemoryResponse
import com.google.adk.kt.sessions.Session
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.Role
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.sqrt
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalTime::class)
class SqliteMemoryService internal constructor(
    private val databasePath: String,
    private val embeddingRuntime: EmbeddingRuntime?,
    private val maxResults: Int,
    private val ioDispatcher: CoroutineDispatcher,
    private val driver: SQLiteDriver,
) : MemoryService, AutoCloseable {
    constructor(
        databasePath: String,
        embeddingRuntime: EmbeddingRuntime? = null,
        maxResults: Int = DEFAULT_MAX_RESULTS,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(
        databasePath = databasePath,
        embeddingRuntime = embeddingRuntime,
        maxResults = maxResults,
        ioDispatcher = ioDispatcher,
        driver = BundledSQLiteDriver(),
    )
    private val mutex = Mutex()
    private var connection: SQLiteConnection? = null
    private var closed = false

    override suspend fun addSessionToMemory(session: Session) {
        addEventsToMemory(
            appName = session.key.appName,
            userId = session.key.userId,
            events = session.events,
            sessionId = session.key.id,
            customMetadata = emptyMap(),
        )
    }

    override suspend fun addEventsToMemory(
        appName: String,
        userId: String,
        events: List<Event>,
        sessionId: String?,
        customMetadata: Map<String, Any?>?,
    ) {
        val entries = events.mapNotNull { event ->
            if (event.partial) return@mapNotNull null
            val content = event.content ?: return@mapNotNull null
            val text = content.parts
                .filter { it.thought != true }
                .mapNotNull { it.text }
                .joinToString("\n")
                .trim()
            if (text.isEmpty()) return@mapNotNull null
            val metadata = buildMap<String, Any> {
                customMetadata?.forEach { (k, v) -> if (v != null) put(k, v) }
                if (!sessionId.isNullOrBlank()) put(META_SESSION_ID, sessionId)
            }
            MemoryEntry(
                content = Content(role = content.role ?: Role.USER, parts = listOf(Part(text = text))),
                id = event.id.ifBlank { UUID.randomUUID().toString() },
                author = event.author,
                timestamp = event.timestamp.toString(),
                customMetadata = metadata,
            )
        }
        if (entries.isEmpty()) return
        addMemory(appName = appName, userId = userId, memories = entries, customMetadata = customMetadata)
    }

    override suspend fun addMemory(
        appName: String,
        userId: String,
        memories: List<MemoryEntry>,
        customMetadata: Map<String, Any?>?,
    ) = withContext(ioDispatcher) {
        if (memories.isEmpty()) return@withContext
        val prepared = memories.mapNotNull { entry ->
            val text = entry.content.parts
                .filter { it.thought != true }
                .mapNotNull { it.text }
                .joinToString("\n")
                .trim()
            if (text.isEmpty()) return@mapNotNull null
            val embedding = tryEmbedDocument(text)
            val entryId = entry.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val sessionId = (entry.customMetadata[META_SESSION_ID] ?: customMetadata?.get(META_SESSION_ID)) as? String
            PreparedMemoryRow(
                id = entryId,
                appName = appName,
                userId = userId,
                sessionId = sessionId,
                author = entry.author,
                role = entry.content.role ?: Role.USER,
                text = text,
                timestamp = entry.timestamp,
                embedding = embedding?.let(::encodeVector),
                createdAt = System.currentTimeMillis(),
            )
        }
        if (prepared.isEmpty()) return@withContext
        mutex.withLock {
            val db = requireConnectionLocked()
            db.execSQL("BEGIN IMMEDIATE")
            try {
                for (row in prepared) {
                    db.prepare("DELETE FROM memory_fts WHERE entry_id = ?").use { stmt ->
                        stmt.bindText(1, row.id)
                        stmt.step()
                    }
                    db.prepare(
                        """
                        INSERT OR REPLACE INTO memory_entries(
                            id, app_name, user_id, session_id, author, role, text, timestamp, embedding, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                    ).use { stmt ->
                        stmt.bindText(1, row.id)
                        stmt.bindText(2, row.appName)
                        stmt.bindText(3, row.userId)
                        if (row.sessionId != null) stmt.bindText(4, row.sessionId) else stmt.bindNull(4)
                        if (row.author != null) stmt.bindText(5, row.author) else stmt.bindNull(5)
                        stmt.bindText(6, row.role)
                        stmt.bindText(7, row.text)
                        if (row.timestamp != null) stmt.bindText(8, row.timestamp) else stmt.bindNull(8)
                        if (row.embedding != null) stmt.bindBlob(9, row.embedding) else stmt.bindNull(9)
                        stmt.bindLong(10, row.createdAt)
                        stmt.step()
                    }
                    db.prepare("INSERT INTO memory_fts(entry_id, text) VALUES (?, ?)").use { stmt ->
                        stmt.bindText(1, row.id)
                        stmt.bindText(2, row.text)
                        stmt.step()
                    }
                }
                db.execSQL("COMMIT")
            } catch (error: Throwable) {
                runCatching { db.execSQL("ROLLBACK") }
                throw error
            }
        }
    }

    override suspend fun searchMemory(
        appName: String,
        userId: String,
        query: String,
    ): SearchMemoryResponse = withContext(ioDispatcher) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext SearchMemoryResponse(memories = emptyList())
        val queryVector = tryEmbedQuery(trimmed)
        val ranked = mutex.withLock {
            val db = requireConnectionLocked()
            val candidates = linkedMapOf<String, ScoredMemory>()

            val ftsQuery = buildFtsQuery(trimmed)
            if (ftsQuery.isNotEmpty()) {
                runCatching {
                    db.prepare(
                        """
                        SELECT e.id, e.session_id, e.author, e.role, e.text, e.timestamp, e.created_at,
                               bm25(memory_fts) AS rank
                        FROM memory_fts f
                        JOIN memory_entries e ON e.id = f.entry_id
                        WHERE memory_fts MATCH ? AND e.app_name = ? AND e.user_id = ?
                        ORDER BY rank ASC
                        LIMIT ?
                        """,
                    ).use { stmt ->
                        stmt.bindText(1, ftsQuery)
                        stmt.bindText(2, appName)
                        stmt.bindText(3, userId)
                        stmt.bindLong(4, (maxResults * 4).toLong())
                        while (stmt.step()) {
                            val id = stmt.getText(0)
                            val rawBm25 = stmt.getDouble(7)
                            val bm25Norm = if (!rawBm25.isFinite() || rawBm25 == 0.0) {
                                0.0
                            } else {
                                val mag = kotlin.math.abs(rawBm25)
                                mag / (1.0 + mag)
                            }
                            candidates[id] = ScoredMemory(
                                entry = readEntry(stmt),
                                createdAt = stmt.getLong(6),
                                lexicalScore = bm25Norm,
                                vectorScore = null,
                            )
                        }
                    }
                }
            }

            if (queryVector != null) {
                db.prepare(
                    """
                    SELECT id, session_id, author, role, text, timestamp, created_at, embedding
                    FROM memory_entries
                    WHERE app_name = ? AND user_id = ? AND embedding IS NOT NULL
                    ORDER BY created_at DESC
                    LIMIT ?
                    """,
                ).use { stmt ->
                    stmt.bindText(1, appName)
                    stmt.bindText(2, userId)
                    stmt.bindLong(3, VECTOR_SCAN_LIMIT.toLong())
                    while (stmt.step()) {
                        val id = stmt.getText(0)
                        val vector = decodeVector(stmt.getBlob(7))
                        val sim = cosineSimilarity(queryVector, vector)
                        if (sim <= 0.0) continue
                        val existing = candidates[id]
                        if (existing != null) {
                            candidates[id] = existing.copy(vectorScore = sim)
                        } else {
                            candidates[id] = ScoredMemory(
                                entry = readEntry(stmt),
                                createdAt = stmt.getLong(6),
                                lexicalScore = null,
                                vectorScore = sim,
                            )
                        }
                    }
                }
            }

            if (candidates.isEmpty()) {
                val likePattern = "%${trimmed.lowercase()}%"
                db.prepare(
                    """
                    SELECT id, session_id, author, role, text, timestamp, created_at
                    FROM memory_entries
                    WHERE app_name = ? AND user_id = ? AND lower(text) LIKE ?
                    ORDER BY created_at DESC
                    LIMIT ?
                    """,
                ).use { stmt ->
                    stmt.bindText(1, appName)
                    stmt.bindText(2, userId)
                    stmt.bindText(3, likePattern)
                    stmt.bindLong(4, maxResults.toLong())
                    while (stmt.step()) {
                        val id = stmt.getText(0)
                        candidates[id] = ScoredMemory(
                            entry = readEntry(stmt),
                            createdAt = stmt.getLong(6),
                            lexicalScore = 0.5,
                            vectorScore = null,
                        )
                    }
                }
            }

            candidates.values
                .sortedWith(
                    compareByDescending<ScoredMemory> { it.combinedScore() }
                        .thenByDescending { it.createdAt },
                )
                .take(maxResults)
                .map { it.entry }
        }
        SearchMemoryResponse(memories = ranked)
    }

    override fun close() {
        runBlocking {
            mutex.withLock {
                closed = true
                val toClose = connection
                connection = null
                if (toClose != null) {
                    if (databasePath != ":memory:") {
                        toClose.checkpointWalBestEffort()
                    }
                    runCatching { toClose.close() }
                }
            }
        }
    }

    private fun requireConnectionLocked(): SQLiteConnection {
        if (closed) throw IllegalStateException("SqliteMemoryService is closed")
        connection?.let { return it }
        val isInMemory = databasePath == ":memory:"
        if (!isInMemory) {
            File(databasePath).parentFile?.mkdirs()
        }
        val opened = driver.open(databasePath)
        try {
            if (!isInMemory) {
                opened.execSQL("PRAGMA journal_mode=WAL")
            }
            opened.execSQL("PRAGMA busy_timeout=5000")
            opened.execSQL("PRAGMA synchronous=NORMAL")
            opened.execSQL(
                """
                CREATE TABLE IF NOT EXISTS memory_entries (
                    id TEXT PRIMARY KEY NOT NULL,
                    app_name TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    session_id TEXT,
                    author TEXT,
                    role TEXT NOT NULL,
                    text TEXT NOT NULL,
                    timestamp TEXT,
                    embedding BLOB,
                    created_at INTEGER NOT NULL
                )
                """,
            )
            opened.execSQL(
                """
                CREATE INDEX IF NOT EXISTS idx_memory_entries_scope
                ON memory_entries(app_name, user_id, created_at DESC)
                """,
            )
            opened.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS memory_fts USING fts5(
                    entry_id UNINDEXED,
                    text,
                    tokenize='unicode61'
                )
                """,
            )
            connection = opened
            return opened
        } catch (error: Throwable) {
            runCatching { opened.close() }
            throw error
        }
    }

    private suspend fun tryEmbedDocument(text: String): FloatArray? {
        val runtime = embeddingRuntime ?: return null
        if (!runtime.isReady) return null
        return try {
            runtime.document(text)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun tryEmbedQuery(query: String): FloatArray? {
        val runtime = embeddingRuntime ?: return null
        if (!runtime.isReady) return null
        return try {
            runtime.query(query)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            null
        }
    }

    private fun readEntry(stmt: androidx.sqlite.SQLiteStatement): MemoryEntry {
        val id = stmt.getText(0)
        val sessionId = if (stmt.isNull(1)) null else stmt.getText(1)
        val author = if (stmt.isNull(2)) null else stmt.getText(2)
        val role = stmt.getText(3)
        val text = stmt.getText(4)
        val timestamp = if (stmt.isNull(5)) null else stmt.getText(5)
        val metadata = if (sessionId != null) mapOf<String, Any>(META_SESSION_ID to sessionId) else emptyMap()
        return MemoryEntry(
            content = Content(role = role, parts = listOf(Part(text = text))),
            id = id,
            author = author,
            timestamp = timestamp,
            customMetadata = metadata,
        )
    }

    private fun buildFtsQuery(query: String): String {
        val tokens = TOKEN_REGEX.findAll(query)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
            .toList()
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" OR ") { token ->
            val escaped = token.replace("\"", "\"\"")
            "\"$escaped\"*"
        }
    }

    private fun encodeVector(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    private fun decodeVector(bytes: ByteArray): FloatArray {
        val count = bytes.size / 4
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count) { buffer.float }
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
        if (a.isEmpty() || a.size != b.size) return 0.0
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            dot += x * y
            normA += x * x
            normB += y * y
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 0.0) (dot / denom).coerceIn(-1.0, 1.0) else 0.0
    }

    private data class PreparedMemoryRow(
        val id: String,
        val appName: String,
        val userId: String,
        val sessionId: String?,
        val author: String?,
        val role: String,
        val text: String,
        val timestamp: String?,
        val embedding: ByteArray?,
        val createdAt: Long,
    )

    private data class ScoredMemory(
        val entry: MemoryEntry,
        val createdAt: Long,
        val lexicalScore: Double?,
        val vectorScore: Double?,
    ) {
        fun combinedScore(): Double = when {
            lexicalScore != null && vectorScore != null -> 0.45 * lexicalScore + 0.55 * vectorScore
            vectorScore != null -> vectorScore
            lexicalScore != null -> lexicalScore
            else -> 0.0
        }
    }

    companion object {
        const val DATABASE_NAME = "looma_agent_memory.db"
        private const val META_SESSION_ID = "sessionId"
        private const val DEFAULT_MAX_RESULTS = 10
        private const val VECTOR_SCAN_LIMIT = 500
        private val TOKEN_REGEX = Regex("[\\p{L}\\p{N}_]+")
    }
}
