package com.example.looma.feature.search.data.semantic

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.storage.checkpointWalBestEffort
import com.example.looma.feature.search.domain.SemanticChunk
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.withLock
import kotlin.concurrent.write
import kotlin.math.abs
import kotlin.math.round

data class RankedPassage(
    val id: NoteId,
    val anchor: PassageAnchor,
    val section: String,
    val score: Double,
)

data class VaultIndexStatus(
    val completed: Boolean = false,
    val initialized: Boolean = false,
    val partial: Boolean = false,
    val hasPending: Boolean = false,
    val enabled: Boolean = false,
)

class VectorDimensionMismatchException(
    val storedDimensions: Int,
    val queryDimensions: Int,
) : IllegalStateException(
        "Vector dimension mismatch: stored $storedDimensions dimensions, query has $queryDimensions dimensions",
    )

class PassageVectorStore(
    private val file: File,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
) : Closeable {
    private val driver = BundledSQLiteDriver()
    private val dbLock = ReentrantLock()
    private var connection: SQLiteConnection? = null
    private val cacheLock = ReentrantReadWriteLock()
    private var cachedVault: VaultVectorIndex? = null
    private var cacheGeneration: Long = 0L

    val databaseFile: File
        get() = file

    @Volatile
    var lastRankBlobReads: Int = 0
        private set

    @Volatile
    var lastRankCandidateNotes: Int = 0
        private set

    @Volatile
    internal var totalSkippedQueries: Int = 0
        private set

    @Volatile
    internal var totalWriteTransactions: Int = 0
        private set

    @Volatile
    internal var lastPruneWriteTransactions: Int = 0
        private set

    @Volatile
    internal var lastPruneCacheScanPassages: Int = 0
        private set

    @Volatile
    internal var lastReplaceCacheBlobReads: Int = 0
        private set

    private fun maxCachedPassagesFor(dimensions: Int): Int =
        (maxCacheBytes / (dimensions.toLong() + 12L))
            .coerceAtLeast(0L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()

    override fun close() {
        evictCache()
        dbLock.withLock {
            val active = connection
            connection = null
            if (active != null) {
                active.checkpointWalBestEffort()
                runCatching { active.close() }
            }
        }
    }

    fun evictCache() {
        cacheLock.write {
            cacheGeneration++
            cachedVault = null
        }
    }

    fun isCacheWarm(vaultId: VaultId): Boolean =
        cacheLock.read { cachedVault?.vaultId == vaultId }

    private fun openConnectionLocked(): SQLiteConnection {
        connection?.let { return it }
        file.parentFile?.mkdirs()
        val opened = driver.open(file.absolutePath)
        try {
            opened.execSQL("PRAGMA busy_timeout=5000")
            opened.execSQL("PRAGMA journal_mode=WAL")
            opened.execSQL("PRAGMA synchronous=NORMAL")
            val version = readUserVersion(opened)
            when {
                version == 0 -> {
                    opened.execSQL("BEGIN IMMEDIATE")
                    try {
                        val lockedVersion = readUserVersion(opened)
                        when {
                            lockedVersion == 0 -> {
                                createSchema(opened)
                                opened.execSQL("PRAGMA user_version = $SCHEMA_VERSION")
                            }
                            lockedVersion != SCHEMA_VERSION -> {
                                migrateSchema(opened, lockedVersion, SCHEMA_VERSION)
                            }
                        }
                        opened.execSQL("COMMIT")
                    } catch (t: Throwable) {
                        runCatching { opened.execSQL("ROLLBACK") }
                        throw t
                    }
                }
                version != SCHEMA_VERSION -> {
                    migrateSchema(opened, version, SCHEMA_VERSION)
                }
            }
            connection = opened
            return opened
        } catch (t: Throwable) {
            runCatching { opened.close() }
            throw t
        }
    }

    private fun readUserVersion(conn: SQLiteConnection): Int =
        conn.prepare("PRAGMA user_version").use { stmt ->
            if (stmt.step()) stmt.getInt(0) else 0
        }

    private fun createSchema(conn: SQLiteConnection) {
        conn.execSQL(
            "CREATE TABLE documents (vault TEXT, path TEXT, revision TEXT NOT NULL, size_bytes INTEGER NOT NULL, modified_at INTEGER NOT NULL, PRIMARY KEY(vault,path))",
        )
        conn.execSQL(
            "CREATE TABLE vectors (vault TEXT, path TEXT, input TEXT, bytes BLOB NOT NULL, PRIMARY KEY(vault,path,input))",
        )
        conn.execSQL(
            "CREATE TABLE passages (vault TEXT, path TEXT, start INTEGER, end INTEGER, section TEXT NOT NULL, input TEXT NOT NULL, PRIMARY KEY(vault,path,start))",
        )
        conn.execSQL("CREATE INDEX passage_inputs ON passages(vault,path,input)")
        conn.execSQL("CREATE TABLE dirty (vault TEXT, path TEXT, ticket TEXT NOT NULL, PRIMARY KEY(vault,path))")
        conn.execSQL(
            "CREATE TABLE vault_state (vault TEXT PRIMARY KEY, enabled INTEGER NOT NULL DEFAULT 0, completed INTEGER NOT NULL DEFAULT 0, partial INTEGER NOT NULL DEFAULT 0, initialized INTEGER NOT NULL DEFAULT 0)",
        )
        conn.execSQL("CREATE TABLE skipped (vault TEXT, path TEXT, PRIMARY KEY(vault, path))")
    }

    private fun migrateSchema(conn: SQLiteConnection, oldVersion: Int, newVersion: Int) {
        error("Unsupported vector database version $oldVersion (expected $newVersion)")
    }

    private inline fun <T> withConnection(action: (SQLiteConnection) -> T): T = dbLock.withLock {
        action(openConnectionLocked())
    }

    private fun transaction(action: (SQLiteConnection) -> Unit) = inWriteTransaction(action)

    fun <T> inWriteTransaction(action: (SQLiteConnection) -> T): T = dbLock.withLock {
        val conn = openConnectionLocked()
        totalWriteTransactions++
        conn.execSQL("BEGIN IMMEDIATE")
        try {
            val result = action(conn)
            conn.execSQL("COMMIT")
            result
        } catch (t: Throwable) {
            runCatching { conn.execSQL("ROLLBACK") }
            throw t
        }
    }

    private fun SQLiteStatement.bindTexts(vararg args: String) {
        for (index in args.indices) {
            bindText(index + 1, args[index])
        }
    }

    private fun SQLiteConnection.exec(sql: String, vararg args: String) {
        prepare(sql).use { stmt ->
            stmt.bindTexts(*args)
            stmt.step()
        }
    }

    private fun any(query: String, vararg args: String): Boolean {
        if (!file.isFile) return false
        return withConnection { conn ->
            conn.prepare(query).use { stmt ->
                stmt.bindTexts(*args)
                stmt.step()
            }
        }
    }

    fun initialized(vault: VaultId): Boolean =
        any("SELECT 1 FROM vault_state WHERE vault=? AND initialized=1", vault.value)

    fun markInitialized(vault: VaultId) = transaction { conn ->
        conn.exec("INSERT OR IGNORE INTO vault_state (vault) VALUES (?)", vault.value)
        conn.exec("UPDATE vault_state SET initialized = 1 WHERE vault = ?", vault.value)
    }

    fun hasDocuments(vault: VaultId): Boolean = any("SELECT 1 FROM documents WHERE vault=? LIMIT 1", vault.value)

    fun hasPending(vault: VaultId): Boolean = any("SELECT 1 FROM dirty WHERE vault=? LIMIT 1", vault.value)

    fun vaultStatus(vault: VaultId): VaultIndexStatus {
        if (!file.isFile) return VaultIndexStatus()
        val v = vault.value
        val sql = """
            SELECT
                COALESCE(vs.completed, 0),
                COALESCE(vs.initialized, 0),
                COALESCE(vs.partial, 0),
                EXISTS(SELECT 1 FROM dirty WHERE vault=?),
                EXISTS(SELECT 1 FROM skipped WHERE vault=?),
                COALESCE(vs.enabled, CASE WHEN EXISTS(SELECT 1 FROM documents WHERE vault=?) THEN 1 ELSE 0 END)
            FROM (SELECT ? AS vault) q
            LEFT JOIN vault_state vs ON vs.vault = q.vault
        """.trimIndent()
        return withConnection { conn ->
            conn.prepare(sql).use { stmt ->
                stmt.bindTexts(v, v, v, v)
                if (!stmt.step()) {
                    VaultIndexStatus()
                } else {
                    VaultIndexStatus(
                        completed = stmt.getInt(0) != 0,
                        initialized = stmt.getInt(1) != 0,
                        partial = stmt.getInt(2) != 0 || stmt.getInt(4) != 0,
                        hasPending = stmt.getInt(3) != 0,
                        enabled = stmt.getInt(5) != 0,
                    )
                }
            }
        }
    }

    fun current(id: NoteId, rev: NoteRevision.Known): Boolean = any(
        "SELECT 1 FROM documents WHERE vault=? AND path=? AND revision=?",
        id.vaultId.value,
        id.path.relativePath,
        rev.sha256,
    )

    fun fingerprints(vault: VaultId): Map<NotePath, FileFingerprint> {
        if (!file.isFile) return emptyMap()
        return withConnection { conn ->
            buildMap {
                conn.prepare("SELECT path, size_bytes, modified_at FROM documents WHERE vault=?").use { stmt ->
                    stmt.bindText(1, vault.value)
                    while (stmt.step()) {
                        put(
                            NotePath(stmt.getText(0)),
                            FileFingerprint(stmt.getLong(1), stmt.getLong(2)),
                        )
                    }
                }
            }
        }
    }

    fun enable(vault: VaultId) = transaction { conn ->
        conn.exec("INSERT OR IGNORE INTO vault_state (vault) VALUES (?)", vault.value)
        conn.exec("UPDATE vault_state SET enabled = 1 WHERE vault = ?", vault.value)
    }

    fun disable(vault: VaultId) = transaction { conn ->
        conn.exec("INSERT OR IGNORE INTO vault_state (vault) VALUES (?)", vault.value)
        conn.exec("UPDATE vault_state SET enabled = 0 WHERE vault = ?", vault.value)
    }

    fun enabled(vault: VaultId): Boolean {
        if (!file.isFile) return false
        return withConnection { conn ->
            conn.prepare(
                "SELECT COALESCE((SELECT enabled FROM vault_state WHERE vault=?), CASE WHEN EXISTS(SELECT 1 FROM documents WHERE vault=?) THEN 1 ELSE 0 END)",
            ).use { stmt ->
                stmt.bindTexts(vault.value, vault.value)
                stmt.step() && stmt.getInt(0) != 0
            }
        }
    }

    fun complete(vault: VaultId) = transaction { conn ->
        conn.exec("INSERT OR IGNORE INTO vault_state (vault, enabled) VALUES (?, 1)", vault.value)
        conn.exec("UPDATE vault_state SET completed = 1 WHERE vault = ?", vault.value)
    }

    fun setPartial(vault: VaultId, partial: Boolean): Boolean {
        val next = if (partial) 1L else 0L
        var changed = false
        transaction { conn ->
            val current = conn.prepare("SELECT partial FROM vault_state WHERE vault=?").use { stmt ->
                stmt.bindText(1, vault.value)
                if (stmt.step()) stmt.getLong(0) else 0L
            }
            if (current != next) {
                conn.exec("INSERT OR IGNORE INTO vault_state (vault) VALUES (?)", vault.value)
                conn.prepare("UPDATE vault_state SET partial = ? WHERE vault = ?").use { stmt ->
                    stmt.bindLong(1, next)
                    stmt.bindText(2, vault.value)
                    stmt.step()
                }
                changed = true
            }
        }
        return changed
    }

    fun isSkipped(id: NoteId): Boolean {
        if (!file.isFile) return false
        return withConnection { conn ->
            totalSkippedQueries++
            conn.prepare("SELECT 1 FROM skipped WHERE vault=? AND path=?").use { stmt ->
                stmt.bindTexts(id.vaultId.value, id.path.relativePath)
                stmt.step()
            }
        }
    }

    fun skippedPaths(vault: VaultId): Set<NotePath> {
        if (!file.isFile) return emptySet()
        return withConnection { conn ->
            totalSkippedQueries++
            buildSet {
                conn.prepare("SELECT path FROM skipped WHERE vault=?").use { stmt ->
                    stmt.bindText(1, vault.value)
                    while (stmt.step()) {
                        add(NotePath(stmt.getText(0)))
                    }
                }
            }
        }
    }

    fun markSkipped(id: NoteId, skipped: Boolean) {
        if (skipped) {
            transaction { conn ->
                conn.exec("INSERT OR IGNORE INTO skipped VALUES(?,?)", id.vaultId.value, id.path.relativePath)
            }
        } else if (file.isFile) {
            transaction { conn ->
                conn.exec("DELETE FROM skipped WHERE vault=? AND path=?", id.vaultId.value, id.path.relativePath)
            }
        }
    }

    fun mark(vault: VaultId, paths: Collection<NotePath>, replaceTicket: Boolean = true) {
        if (paths.isEmpty()) return
        val ticket = UUID.randomUUID().toString()
        val sql = if (replaceTicket) {
            "INSERT OR REPLACE INTO dirty VALUES(?,?,?)"
        } else {
            "INSERT OR IGNORE INTO dirty VALUES(?,?,?)"
        }
        transaction { conn ->
            conn.prepare(sql).use { stmt ->
                for (path in paths) {
                    stmt.reset()
                    stmt.bindText(1, vault.value)
                    stmt.bindText(2, path.relativePath)
                    stmt.bindText(3, ticket)
                    stmt.step()
                }
            }
        }
    }

    fun dirty(vault: VaultId): Map<NotePath, String> {
        if (!file.isFile) return emptyMap()
        return withConnection { conn ->
            buildMap {
                conn.prepare("SELECT path,ticket FROM dirty WHERE vault=?").use { stmt ->
                    stmt.bindText(1, vault.value)
                    while (stmt.step()) {
                        put(NotePath(stmt.getText(0)), stmt.getText(1))
                    }
                }
            }
        }
    }

    fun clearDirty(id: NoteId, ticket: String) {
        if (!file.isFile) return
        transaction { conn ->
            conn.exec(
                "DELETE FROM dirty WHERE vault=? AND path=? AND ticket=?",
                id.vaultId.value,
                id.path.relativePath,
                ticket,
            )
        }
    }

    fun missing(vault: VaultId, ids: Set<NoteId>, checkActive: () -> Unit = {}): List<NoteId> {
        if (!file.isFile) return ids.toList()
        if (ids.isEmpty()) return emptyList()
        val cachedResult = cacheLock.read {
            val cache = cachedVault
            if (cache != null && cache.vaultId == vault) {
                buildList<NoteId> {
                    var count = 0
                    for (id in ids) {
                        if ((count++ and 255) == 0) checkActive()
                        if (id.vaultId != vault || id.path.relativePath !in cache.indexedDocumentPaths) {
                            add(id)
                        }
                    }
                }
            } else {
                null
            }
        }
        if (cachedResult != null) return cachedResult
        return buildList {
            for (group in ids.chunked(400)) {
                checkActive()
                val paths = group.map { it.path.relativePath }
                val slots = paths.joinToString(",") { "?" }
                val absent = paths.toMutableSet()
                withConnection { conn ->
                    conn.prepare("SELECT path FROM documents WHERE vault=? AND path IN ($slots)").use { stmt ->
                        stmt.bindText(1, vault.value)
                        paths.forEachIndexed { index, path -> stmt.bindText(index + 2, path) }
                        while (stmt.step()) {
                            absent.remove(stmt.getText(0))
                        }
                    }
                }
                group.filterTo(this) { it.path.relativePath in absent }
            }
        }
    }

    fun clearVault(vault: VaultId) {
        if (file.isFile) {
            transaction { conn ->
                for (table in listOf("passages", "vectors", "documents", "dirty", "skipped", "vault_state")) {
                    conn.exec("DELETE FROM $table WHERE vault=?", vault.value)
                }
            }
        }
        evictCache()
    }

    fun remove(id: NoteId) {
        if (!file.isFile) return
        transaction { conn ->
            for (table in listOf("passages", "vectors", "documents", "skipped")) {
                conn.exec("DELETE FROM $table WHERE vault=? AND path=?", id.vaultId.value, id.path.relativePath)
            }
        }
        cacheLock.write {
            cacheGeneration++
            val cache = cachedVault
            if (cache != null && cache.vaultId == id.vaultId) {
                cache.removeNote(id.path.relativePath)
            }
        }
    }

    fun prune(vault: VaultId, keep: Set<NoteId>, checkActive: () -> Unit = {}) {
        lastPruneWriteTransactions = 0
        lastPruneCacheScanPassages = 0
        if (!file.isFile) return
        val retiredPaths = withConnection { conn ->
            conn.prepare(
                "SELECT path FROM documents WHERE vault=? UNION SELECT path FROM skipped WHERE vault=?",
            ).use { stmt ->
                stmt.bindTexts(vault.value, vault.value)
                buildList {
                    var count = 0
                    while (stmt.step()) {
                        if ((count++ and 255) == 0) checkActive()
                        val path = stmt.getText(0)
                        if (NoteId(vault, NotePath(path)) !in keep) add(path)
                    }
                }
            }
        }
        if (retiredPaths.isEmpty()) return
        val deletedPaths = HashSet<String>(retiredPaths.size)
        var writeTransactions = 0
        try {
            for (group in retiredPaths.chunked(BATCH_SIZE)) {
                checkActive()
                val slots = group.joinToString(",") { "?" }
                transaction { conn ->
                    for (table in NOTE_TABLES) {
                        conn.prepare("DELETE FROM $table WHERE vault=? AND path IN ($slots)").use { stmt ->
                            stmt.bindText(1, vault.value)
                            group.forEachIndexed { index, path -> stmt.bindText(index + 2, path) }
                            stmt.step()
                        }
                    }
                }
                writeTransactions++
                deletedPaths.addAll(group)
            }
        } finally {
            lastPruneWriteTransactions = writeTransactions
            if (deletedPaths.isNotEmpty()) {
                var scannedPassages = 0
                cacheLock.write {
                    cacheGeneration++
                    val cache = cachedVault
                    if (cache != null && cache.vaultId == vault) {
                        scannedPassages = cache.removeNotes(deletedPaths)
                    }
                }
                lastPruneCacheScanPassages = scannedPassages
            }
        }
    }

    suspend fun replace(
        id: NoteId,
        revision: NoteRevision.Known,
        fingerprint: FileFingerprint,
        chunks: List<SemanticChunk>,
        key: (SemanticChunk) -> String,
        vector: suspend (SemanticChunk, String) -> FloatArray,
        checkActive: () -> Unit = {},
        verify: suspend () -> Unit = {},
        dimensions: Int = VECTOR_DIMENSIONS,
    ) {
        require(dimensions > 0)
        val expectedByteSize = dimensions.toLong() * Float.SIZE_BYTES.toLong()
        val vault = id.vaultId.value
        val path = id.path.relativePath
        val present = if (file.isFile) {
            withConnection { conn ->
                conn.prepare("SELECT input FROM vectors WHERE vault=? AND path=? AND LENGTH(bytes)=?").use { stmt ->
                    stmt.bindText(1, vault)
                    stmt.bindText(2, path)
                    stmt.bindLong(3, expectedByteSize)
                    buildSet {
                        while (stmt.step()) add(stmt.getText(0))
                    }
                }
            }.toMutableSet()
        } else {
            mutableSetOf()
        }
        val captureQuantized = cacheLock.read {
            cachedVault?.let { it.vaultId == id.vaultId && it.dimensions == dimensions } == true
        }
        val quantizedByInput = if (captureQuantized) HashMap<String, QuantizedVector>() else null
        val keys = ArrayList<String>(chunks.size)
        val batch = mutableListOf<Pair<String, ByteArray>>()
        fun flush() {
            if (batch.isEmpty()) return
            transaction { conn ->
                conn.prepare("INSERT OR REPLACE INTO vectors VALUES(?,?,?,?)").use { stmt ->
                    for ((input, bytes) in batch) {
                        stmt.reset()
                        stmt.bindText(1, vault)
                        stmt.bindText(2, path)
                        stmt.bindText(3, input)
                        stmt.bindBlob(4, bytes)
                        stmt.step()
                    }
                }
            }
            batch.clear()
        }
        for (chunk in chunks) {
            checkActive()
            val input = key(chunk)
            keys += input
            if (present.add(input)) {
                val values = vector(chunk, input)
                require(values.size == dimensions && values.all { it.isFinite() })
                if (quantizedByInput != null) {
                    val quantized = ByteArray(dimensions)
                    val scale = quantizeInto(values, quantized, 0)
                    if (scale.isFinite()) {
                        quantizedByInput[input] = QuantizedVector(quantized, scale)
                    }
                }
                val bytes = ByteBuffer.allocate(values.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
                bytes.asFloatBuffer().put(values)
                batch += input to bytes.array()
                if (batch.size >= 32) flush()
            }
        }
        flush()
        verify()
        transaction { conn ->
            conn.exec("DELETE FROM passages WHERE vault=? AND path=?", vault, path)
            conn.prepare("INSERT INTO passages VALUES(?,?,?,?,?,?)").use { insert ->
                chunks.forEachIndexed { index, chunk ->
                    checkActive()
                    insert.reset()
                    insert.bindText(1, vault)
                    insert.bindText(2, path)
                    insert.bindLong(3, chunk.start.toLong())
                    insert.bindLong(4, chunk.end.toLong())
                    insert.bindText(5, chunk.section)
                    insert.bindText(6, keys[index])
                    insert.step()
                }
            }
            conn.prepare("INSERT OR REPLACE INTO documents VALUES(?,?,?,?,?)").use { stmt ->
                stmt.bindText(1, vault)
                stmt.bindText(2, path)
                stmt.bindText(3, revision.sha256)
                stmt.bindLong(4, fingerprint.sizeBytes)
                stmt.bindLong(5, fingerprint.modifiedAtMillis)
                stmt.step()
            }
            conn.exec(
                "DELETE FROM vectors WHERE vault=? AND path=? AND input NOT IN (SELECT input FROM passages WHERE vault=? AND path=?)",
                vault,
                path,
                vault,
                path,
            )
        }
        syncReplacedNoteInCache(id, dimensions, chunks, keys, quantizedByInput.orEmpty())
    }

    private fun syncReplacedNoteInCache(
        id: NoteId,
        dimensions: Int,
        chunks: List<SemanticChunk>,
        keys: List<String>,
        quantizedByInput: Map<String, QuantizedVector>,
    ) {
        lastReplaceCacheBlobReads = 0
        val cachedDims = cacheLock.read {
            cachedVault?.takeIf { it.vaultId == id.vaultId }?.dimensions
        }
        if (cachedDims == null) {
            cacheLock.write { cacheGeneration++ }
            return
        }
        if (cachedDims != dimensions) {
            evictCache()
            return
        }
        val missingInputs = LinkedHashSet<String>()
        for (input in keys) {
            if (input !in quantizedByInput) {
                missingInputs.add(input)
            }
        }
        val reused = if (missingInputs.isEmpty()) {
            emptyMap()
        } else {
            loadQuantizedVectorsByInput(id.vaultId, id.path.relativePath, missingInputs.toList(), dimensions)
        }
        val quantizedPassages = buildList(chunks.size) {
            chunks.forEachIndexed { index, chunk ->
                val input = keys[index]
                val quantized = quantizedByInput[input] ?: reused[input] ?: return@forEachIndexed
                add(QuantizedPassage(start = chunk.start, vector = quantized.vector, scale = quantized.scale))
            }
        }
        val maxPassages = maxCachedPassagesFor(dimensions)
        cacheLock.write {
            cacheGeneration++
            val cache = cachedVault
            if (cache != null && cache.vaultId == id.vaultId) {
                if (cache.dimensions != dimensions) {
                    cachedVault = null
                } else {
                    val ok = cache.replaceNote(id.path.relativePath, quantizedPassages, maxPassages)
                    if (!ok) cachedVault = null
                }
            }
        }
    }

    private fun loadQuantizedVectorsByInput(
        vaultId: VaultId,
        path: String,
        inputs: List<String>,
        dimensions: Int,
    ): Map<String, QuantizedVector> {
        val scratch = FloatArray(dimensions)
        val expectedByteSize = dimensions * Float.SIZE_BYTES
        var blobReads = 0
        val loaded = withConnection { conn ->
            buildMap(inputs.size) {
                for (group in inputs.chunked(BATCH_SIZE)) {
                    val slots = group.joinToString(",") { "?" }
                    val sql = "SELECT input, bytes FROM vectors WHERE vault=? AND path=? AND input IN ($slots)"
                    conn.prepare(sql).use { stmt ->
                        stmt.bindText(1, vaultId.value)
                        stmt.bindText(2, path)
                        group.forEachIndexed { index, input -> stmt.bindText(index + 3, input) }
                        while (stmt.step()) {
                            val blob = stmt.getBlob(1)
                            blobReads++
                            if (blob.size != expectedByteSize) continue
                            ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(scratch)
                            val quantized = ByteArray(dimensions)
                            val scale = quantizeInto(scratch, quantized, 0)
                            if (!scale.isFinite()) continue
                            put(stmt.getText(0), QuantizedVector(vector = quantized, scale = scale))
                        }
                    }
                }
            }
        }
        lastReplaceCacheBlobReads = blobReads
        return loaded
    }

    fun rank(
        vaultId: VaultId,
        query: FloatArray,
        ids: Collection<NoteId>? = null,
        limit: Int = Int.MAX_VALUE,
        checkActive: () -> Unit = {},
    ): List<RankedPassage> {
        lastRankBlobReads = 0
        lastRankCandidateNotes = 0
        if (!file.isFile || limit <= 0) return emptyList()
        val dims = query.size
        require(dims > 0)
        val cachedMismatchDims = cacheLock.read {
            val cache = cachedVault
            if (cache != null && cache.vaultId == vaultId && cache.dimensions != dims) {
                cache.dimensions
            } else {
                null
            }
        }
        if (cachedMismatchDims != null) {
            throw VectorDimensionMismatchException(storedDimensions = cachedMismatchDims, queryDimensions = dims)
        }
        val queryInt8 = ByteArray(dims)
        val queryScale = quantizeInto(query, queryInt8, 0)
        if (!queryScale.isFinite()) return emptyList()

        val scopedPaths: Set<String>? = if (ids == null) {
            null
        } else {
            val filtered = HashSet<String>(ids.size)
            for (id in ids) {
                if (id.vaultId == vaultId) filtered.add(id.path.relativePath)
            }
            if (filtered.isEmpty()) return emptyList()
            filtered
        }

        val candidateLimit = if (limit >= Int.MAX_VALUE / STAGE1_MULTIPLIER) {
            Int.MAX_VALUE
        } else {
            maxOf(limit * STAGE1_MULTIPLIER, MIN_STAGE1_CANDIDATES)
        }

        if (scopedPaths != null && scopedPaths.size <= candidateLimit) {
            val warmFiltered = cacheLock.read {
                val cache = cachedVault
                if (cache != null && cache.vaultId == vaultId && cache.dimensions == dims) {
                    scopedPaths.filter { it in cache.pathToNoteIndex }
                } else {
                    null
                }
            }
            val pathsToRerank = warmFiltered ?: scopedPaths.toList()
            if (pathsToRerank.isEmpty()) return emptyList()
            lastRankCandidateNotes = pathsToRerank.size
            return rerankCandidates(vaultId, query, pathsToRerank, limit, checkActive, initialBlobReads = 0)
        }

        var loadBlobReads = 0
        val stage1Candidates = runStage1(
            vaultId = vaultId,
            dimensions = dims,
            queryInt8 = queryInt8,
            queryScale = queryScale,
            scopedPaths = scopedPaths,
            candidateLimit = candidateLimit,
            checkActive = checkActive,
            onLoadBlobReads = { loadBlobReads += it },
        ) ?: return rankExactScan(vaultId, query, ids, limit, checkActive)

        if (stage1Candidates.isEmpty()) {
            lastRankBlobReads = loadBlobReads
            lastRankCandidateNotes = 0
            return emptyList()
        }
        lastRankCandidateNotes = stage1Candidates.size
        return rerankCandidates(
            vaultId = vaultId,
            query = query,
            candidatePaths = stage1Candidates,
            limit = limit,
            checkActive = checkActive,
            initialBlobReads = loadBlobReads,
        )
    }

    private fun runStage1(
        vaultId: VaultId,
        dimensions: Int,
        queryInt8: ByteArray,
        queryScale: Float,
        scopedPaths: Set<String>?,
        candidateLimit: Int,
        checkActive: () -> Unit,
        onLoadBlobReads: (Int) -> Unit,
    ): List<String>? {
        val warmCandidates = cacheLock.read {
            val cache = cachedVault
            if (cache != null && cache.vaultId == vaultId && cache.dimensions == dimensions) {
                cache.selectCandidates(queryInt8, queryScale, scopedPaths, candidateLimit, checkActive)
            } else {
                null
            }
        }
        if (warmCandidates != null) return warmCandidates

        if (maxCachedPassagesFor(dimensions) <= 0) return null
        val genBefore = cacheLock.read { cacheGeneration }
        val loaded = loadVaultIndex(vaultId, dimensions, checkActive, onLoadBlobReads) ?: return null
        val installed = cacheLock.write {
            if (cacheGeneration == genBefore) {
                cachedVault = loaded
                true
            } else {
                false
            }
        }
        if (installed) {
            return cacheLock.read {
                val cache = cachedVault
                if (cache != null && cache.vaultId == vaultId && cache.dimensions == dimensions) {
                    cache.selectCandidates(queryInt8, queryScale, scopedPaths, candidateLimit, checkActive)
                } else {
                    loaded.selectCandidates(queryInt8, queryScale, scopedPaths, candidateLimit, checkActive)
                }
            }
        }
        return loaded.selectCandidates(queryInt8, queryScale, scopedPaths, candidateLimit, checkActive)
    }

    private fun loadVaultIndex(
        vaultId: VaultId,
        dimensions: Int,
        checkActive: () -> Unit,
        onLoadBlobReads: (Int) -> Unit,
    ): VaultVectorIndex? {
        val maxPassages = maxCachedPassagesFor(dimensions)
        val expectedByteSize = dimensions * Float.SIZE_BYTES
        return withConnection { conn ->
            val indexedDocs = HashSet<String>()
            conn.prepare("SELECT path FROM documents WHERE vault=?").use { stmt ->
                stmt.bindText(1, vaultId.value)
                while (stmt.step()) {
                    checkActive()
                    indexedDocs.add(stmt.getText(0))
                }
            }
            val countSql = """SELECT COUNT(*) FROM passages p
                JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
                WHERE p.vault=?"""
            val totalPassages = conn.prepare(countSql).use { stmt ->
                stmt.bindText(1, vaultId.value)
                if (stmt.step()) stmt.getInt(0) else 0
            }
            if (totalPassages > maxPassages) return@withConnection null

            val index = VaultVectorIndex(
                vaultId = vaultId,
                dimensions = dimensions,
                initialCapacity = maxOf(totalPassages, 16),
                indexedDocumentPaths = indexedDocs,
            )
            val scratch = FloatArray(dimensions)
            var blobReads = 0
            val sql = """SELECT p.path, p.start, v.bytes FROM passages p
                JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
                WHERE p.vault=?"""
            conn.prepare(sql).use { stmt ->
                stmt.bindText(1, vaultId.value)
                while (stmt.step()) {
                    checkActive()
                    val blob = stmt.getBlob(2)
                    blobReads++
                    if (blob.size != expectedByteSize) {
                        throw VectorDimensionMismatchException(
                            storedDimensions = blob.size / Float.SIZE_BYTES,
                            queryDimensions = dimensions,
                        )
                    }
                    ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(scratch)
                    if (!index.appendFromFloat(stmt.getText(0), stmt.getInt(1), scratch, maxPassages)) {
                        onLoadBlobReads(blobReads)
                        return@withConnection null
                    }
                }
            }
            onLoadBlobReads(blobReads)
            index
        }
    }

    private fun rerankCandidates(
        vaultId: VaultId,
        query: FloatArray,
        candidatePaths: List<String>,
        limit: Int,
        checkActive: () -> Unit,
        initialBlobReads: Int,
    ): List<RankedPassage> {
        val expectedByteSize = query.size * Float.SIZE_BYTES
        val bestByNote = LinkedHashMap<NoteId, RankedPassage>(candidatePaths.size)
        var blobReads = initialBlobReads
        if (candidatePaths.isNotEmpty()) {
            withConnection { conn ->
                for (group in candidatePaths.chunked(400)) {
                    checkActive()
                    val slots = group.joinToString(",") { "?" }
                    val sql = """SELECT p.path,d.revision,p.start,p.end,p.section,v.bytes FROM passages p
                        JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
                        WHERE p.vault=? AND p.path IN ($slots)"""
                    conn.prepare(sql).use { stmt ->
                        stmt.bindText(1, vaultId.value)
                        group.forEachIndexed { index, path -> stmt.bindText(index + 2, path) }
                        while (stmt.step()) {
                            checkActive()
                            val blob = stmt.getBlob(5)
                            blobReads++
                            if (blob.size != expectedByteSize) {
                                throw VectorDimensionMismatchException(
                                    storedDimensions = blob.size / Float.SIZE_BYTES,
                                    queryDimensions = query.size,
                                )
                            }
                            val score = dotProductLittleEndian(query, blob)
                            if (!score.isFinite()) continue
                            val id = NoteId(vaultId, NotePath(stmt.getText(0)))
                            if (score > (bestByNote[id]?.score ?: Double.NEGATIVE_INFINITY)) {
                                val anchor = PassageAnchor(stmt.getText(1), stmt.getInt(2), stmt.getInt(3))
                                bestByNote[id] = RankedPassage(id, anchor, stmt.getText(4), score)
                            }
                        }
                    }
                }
            }
        }
        lastRankBlobReads = blobReads
        return bestByNote.values
            .sortedWith(RANKING)
            .take(limit)
    }

    fun rankExactScan(
        vaultId: VaultId,
        query: FloatArray,
        ids: Collection<NoteId>? = null,
        limit: Int = Int.MAX_VALUE,
        checkActive: () -> Unit = {},
    ): List<RankedPassage> {
        lastRankBlobReads = 0
        lastRankCandidateNotes = 0
        if (!file.isFile || limit <= 0) return emptyList()
        require(query.isNotEmpty())
        val expectedByteSize = query.size * Float.SIZE_BYTES
        val bestByNote = LinkedHashMap<NoteId, RankedPassage>()
        var blobReads = 0

        fun scan(conn: SQLiteConnection, sql: String, args: List<String>) {
            conn.prepare(sql).use { stmt ->
                args.forEachIndexed { index, arg -> stmt.bindText(index + 1, arg) }
                while (stmt.step()) {
                    checkActive()
                    val blob = stmt.getBlob(5)
                    blobReads++
                    if (blob.size != expectedByteSize) {
                        throw VectorDimensionMismatchException(
                            storedDimensions = blob.size / Float.SIZE_BYTES,
                            queryDimensions = query.size,
                        )
                    }
                    val score = dotProductLittleEndian(query, blob)
                    if (!score.isFinite()) continue
                    val id = NoteId(vaultId, NotePath(stmt.getText(0)))
                    if (score > (bestByNote[id]?.score ?: Double.NEGATIVE_INFINITY)) {
                        val anchor = PassageAnchor(stmt.getText(1), stmt.getInt(2), stmt.getInt(3))
                        bestByNote[id] = RankedPassage(id, anchor, stmt.getText(4), score)
                    }
                }
            }
        }

        if (ids == null) {
            val sql = """SELECT p.path,d.revision,p.start,p.end,p.section,v.bytes FROM passages p
                JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
                WHERE p.vault=?"""
            withConnection { conn ->
                scan(conn, sql, listOf(vaultId.value))
            }
        } else {
            val scoped = ids.filter { it.vaultId == vaultId }
            if (scoped.isEmpty()) return emptyList()
            withConnection { conn ->
                for (group in scoped.chunked(400)) {
                    checkActive()
                    val slots = group.joinToString(",") { "?" }
                    val args = listOf(vaultId.value) + group.map { it.path.relativePath }
                    val sql = """SELECT p.path,d.revision,p.start,p.end,p.section,v.bytes FROM passages p
                        JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
                        WHERE p.vault=? AND p.path IN ($slots)"""
                    scan(conn, sql, args)
                }
            }
        }

        lastRankBlobReads = blobReads
        lastRankCandidateNotes = bestByNote.size
        return bestByNote.values
            .sortedWith(RANKING)
            .take(limit)
    }

    private class QuantizedVector(
        val vector: ByteArray,
        val scale: Float,
    )

    private class QuantizedPassage(
        val start: Int,
        val vector: ByteArray,
        val scale: Float,
    )

    private class VaultVectorIndex(
        val vaultId: VaultId,
        val dimensions: Int,
        initialCapacity: Int,
        val indexedDocumentPaths: HashSet<String>,
    ) {
        val notePaths = ArrayList<String>()
        val pathToNoteIndex = HashMap<String, Int>()
        private var vectors = ByteArray(initialCapacity * dimensions)
        private var passageScales = FloatArray(initialCapacity)
        private var passageNoteIndex = IntArray(initialCapacity)
        private var passageStart = IntArray(initialCapacity)
        private var passageCount = 0
        private var activePassageCount = 0
        private var tombstoneCount = 0

        fun appendFromFloat(path: String, start: Int, source: FloatArray, maxPassages: Int): Boolean {
            if (activePassageCount >= maxPassages) return false
            ensureCapacity(passageCount + 1)
            val offset = passageCount * dimensions
            val scale = quantizeInto(source, vectors, offset)
            if (!scale.isFinite()) return true
            val noteIdx = getOrCreateNoteIndex(path)
            passageScales[passageCount] = scale
            passageNoteIndex[passageCount] = noteIdx
            passageStart[passageCount] = start
            passageCount++
            activePassageCount++
            return true
        }

        fun removeNote(path: String) {
            indexedDocumentPaths.remove(path)
            val noteIdx = pathToNoteIndex.remove(path) ?: return
            tombstoneNotePassages(noteIdx)
            maybeCompact()
        }

        fun removeNotes(paths: Set<String>): Int {
            if (paths.isEmpty()) return 0
            val noteCount = notePaths.size
            var removedMask: BooleanArray? = null
            var anyRemoved = false
            for (path in paths) {
                indexedDocumentPaths.remove(path)
                val noteIdx = pathToNoteIndex.remove(path)
                if (noteIdx != null) {
                    val mask = removedMask ?: BooleanArray(noteCount).also { removedMask = it }
                    mask[noteIdx] = true
                    anyRemoved = true
                }
            }
            if (!anyRemoved) return 0
            val mask = removedMask!!
            val scanned = passageCount
            for (p in 0 until passageCount) {
                val noteIdx = passageNoteIndex[p]
                if (noteIdx >= 0 && mask[noteIdx]) {
                    passageNoteIndex[p] = -1
                    activePassageCount--
                    tombstoneCount++
                }
            }
            maybeCompact()
            return scanned
        }

        fun replaceNote(path: String, passages: List<QuantizedPassage>, maxPassages: Int): Boolean {
            indexedDocumentPaths.add(path)
            val existingNoteIdx = pathToNoteIndex.remove(path)
            if (existingNoteIdx != null) {
                tombstoneNotePassages(existingNoteIdx)
            }
            if (activePassageCount + passages.size > maxPassages) {
                return false
            }
            if (passages.isNotEmpty()) {
                maybeCompact()
                ensureCapacity(passageCount + passages.size)
                val noteIdx = getOrCreateNoteIndex(path)
                for (passage in passages) {
                    val offset = passageCount * dimensions
                    System.arraycopy(passage.vector, 0, vectors, offset, dimensions)
                    passageScales[passageCount] = passage.scale
                    passageNoteIndex[passageCount] = noteIdx
                    passageStart[passageCount] = passage.start
                    passageCount++
                    activePassageCount++
                }
            } else {
                maybeCompact()
            }
            return true
        }

        fun selectCandidates(
            queryInt8: ByteArray,
            queryScale: Float,
            scopedPaths: Set<String>?,
            candidateLimit: Int,
            checkActive: () -> Unit,
        ): List<String> {
            val noteCount = notePaths.size
            if (noteCount == 0 || activePassageCount == 0) return emptyList()

            val allowedNotes: BooleanArray? = if (scopedPaths == null) {
                null
            } else {
                var anyAllowed = false
                val mask = BooleanArray(noteCount)
                for (path in scopedPaths) {
                    val idx = pathToNoteIndex[path]
                    if (idx != null) {
                        mask[idx] = true
                        anyAllowed = true
                    }
                }
                if (!anyAllowed) return emptyList()
                mask
            }

            val bestNoteScore = FloatArray(noteCount).apply { fill(Float.NEGATIVE_INFINITY) }
            val vecs = vectors
            val scales = passageScales
            val noteIndices = passageNoteIndex
            val dims = dimensions

            for (p in 0 until passageCount) {
                if ((p and 255) == 0) checkActive()
                val noteIdx = noteIndices[p]
                if (noteIdx < 0) continue
                if (allowedNotes != null && !allowedNotes[noteIdx]) continue
                var dot0 = 0
                var dot1 = 0
                var dot2 = 0
                var dot3 = 0
                var i = 0
                var base = p * dims
                while (i + 4 <= dims) {
                    dot0 += queryInt8[i] * vecs[base]
                    dot1 += queryInt8[i + 1] * vecs[base + 1]
                    dot2 += queryInt8[i + 2] * vecs[base + 2]
                    dot3 += queryInt8[i + 3] * vecs[base + 3]
                    i += 4
                    base += 4
                }
                while (i < dims) {
                    dot0 += queryInt8[i] * vecs[base]
                    i++
                    base++
                }
                val approxScore = (dot0 + dot1 + dot2 + dot3) * scales[p] * queryScale
                if (approxScore > bestNoteScore[noteIdx]) {
                    bestNoteScore[noteIdx] = approxScore
                }
            }

            val heapCap = candidateLimit.coerceAtMost(noteCount)
            val heapNoteIdx = IntArray(heapCap)
            val heapScore = FloatArray(heapCap)
            var heapSize = 0

            for (noteIdx in 0 until noteCount) {
                val score = bestNoteScore[noteIdx]
                if (score == Float.NEGATIVE_INFINITY) continue
                if (heapSize < heapCap) {
                    heapNoteIdx[heapSize] = noteIdx
                    heapScore[heapSize] = score
                    siftUp(heapNoteIdx, heapScore, heapSize)
                    heapSize++
                } else if (isBetterCandidate(score, noteIdx, heapScore[0], heapNoteIdx[0])) {
                    heapNoteIdx[0] = noteIdx
                    heapScore[0] = score
                    siftDown(heapNoteIdx, heapScore, heapSize)
                }
            }

            return ArrayList<String>(heapSize).apply {
                for (i in 0 until heapSize) {
                    add(notePaths[heapNoteIdx[i]])
                }
            }
        }

        private fun isBetterCandidate(scoreA: Float, noteIdxA: Int, scoreB: Float, noteIdxB: Int): Boolean {
            if (scoreA != scoreB) return scoreA > scoreB
            return notePaths[noteIdxA] < notePaths[noteIdxB]
        }

        private fun siftUp(heapNoteIdx: IntArray, heapScore: FloatArray, startIndex: Int) {
            var child = startIndex
            while (child > 0) {
                val parent = (child - 1) ushr 1
                if (isBetterCandidate(heapScore[parent], heapNoteIdx[parent], heapScore[child], heapNoteIdx[child])) {
                    val tmpIdx = heapNoteIdx[parent]
                    val tmpScore = heapScore[parent]
                    heapNoteIdx[parent] = heapNoteIdx[child]
                    heapScore[parent] = heapScore[child]
                    heapNoteIdx[child] = tmpIdx
                    heapScore[child] = tmpScore
                    child = parent
                } else {
                    break
                }
            }
        }

        private fun siftDown(heapNoteIdx: IntArray, heapScore: FloatArray, heapSize: Int) {
            var parent = 0
            while (true) {
                val left = (parent shl 1) + 1
                if (left >= heapSize) break
                val right = left + 1
                var worst = left
                if (right < heapSize &&
                    isBetterCandidate(heapScore[left], heapNoteIdx[left], heapScore[right], heapNoteIdx[right])
                ) {
                    worst = right
                }
                if (isBetterCandidate(heapScore[parent], heapNoteIdx[parent], heapScore[worst], heapNoteIdx[worst])) {
                    val tmpIdx = heapNoteIdx[parent]
                    val tmpScore = heapScore[parent]
                    heapNoteIdx[parent] = heapNoteIdx[worst]
                    heapScore[parent] = heapScore[worst]
                    heapNoteIdx[worst] = tmpIdx
                    heapScore[worst] = tmpScore
                    parent = worst
                } else {
                    break
                }
            }
        }

        private fun getOrCreateNoteIndex(path: String): Int {
            return pathToNoteIndex.getOrPut(path) {
                val next = notePaths.size
                notePaths.add(path)
                next
            }
        }

        private fun tombstoneNotePassages(noteIdx: Int) {
            for (p in 0 until passageCount) {
                if (passageNoteIndex[p] == noteIdx) {
                    passageNoteIndex[p] = -1
                    activePassageCount--
                    tombstoneCount++
                }
            }
        }

        private fun maybeCompact() {
            if (tombstoneCount <= COMPACT_MIN_TOMBSTONES || tombstoneCount * 2 <= activePassageCount) return
            val dims = dimensions
            val newNotePaths = ArrayList<String>(pathToNoteIndex.size)
            val newPathToIndex = HashMap<String, Int>(pathToNoteIndex.size)
            val remap = IntArray(notePaths.size) { -1 }
            for ((path, oldIdx) in pathToNoteIndex) {
                val newIdx = newNotePaths.size
                newNotePaths.add(path)
                newPathToIndex[path] = newIdx
                remap[oldIdx] = newIdx
            }
            var writeIdx = 0
            for (readIdx in 0 until passageCount) {
                val oldNoteIdx = passageNoteIndex[readIdx]
                if (oldNoteIdx < 0) continue
                val newNoteIdx = remap[oldNoteIdx]
                if (newNoteIdx < 0) continue
                if (writeIdx != readIdx) {
                    System.arraycopy(vectors, readIdx * dims, vectors, writeIdx * dims, dims)
                    passageScales[writeIdx] = passageScales[readIdx]
                    passageStart[writeIdx] = passageStart[readIdx]
                }
                passageNoteIndex[writeIdx] = newNoteIdx
                writeIdx++
            }
            notePaths.clear()
            notePaths.addAll(newNotePaths)
            pathToNoteIndex.clear()
            pathToNoteIndex.putAll(newPathToIndex)
            passageCount = writeIdx
            activePassageCount = writeIdx
            tombstoneCount = 0
        }

        private fun ensureCapacity(required: Int) {
            val currentCap = passageNoteIndex.size
            if (required <= currentCap) return
            var newCap = maxOf(currentCap, 16)
            while (newCap < required) newCap = newCap shl 1
            vectors = vectors.copyOf(newCap * dimensions)
            passageScales = passageScales.copyOf(newCap)
            passageNoteIndex = passageNoteIndex.copyOf(newCap)
            passageStart = passageStart.copyOf(newCap)
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val VECTOR_DIMENSIONS = 768
        const val DEFAULT_MAX_CACHE_BYTES = 32L * 1024L * 1024L

        private val RANKING = compareByDescending<RankedPassage> { it.score }.thenBy { it.id.path.relativePath }
        private val NOTE_TABLES = listOf("passages", "vectors", "documents", "skipped")
        private const val BATCH_SIZE = 400
        private const val STAGE1_MULTIPLIER = 3
        private const val MIN_STAGE1_CANDIDATES = 64
        private const val COMPACT_MIN_TOMBSTONES = 256

        private fun dotProductLittleEndian(query: FloatArray, blob: ByteArray): Double {
            val dims = query.size
            if (blob.size != dims * Float.SIZE_BYTES) return Double.NaN
            var sum = 0.0
            var offset = 0
            for (i in 0 until dims) {
                val bits = (blob[offset].toInt() and 0xFF) or
                    ((blob[offset + 1].toInt() and 0xFF) shl 8) or
                    ((blob[offset + 2].toInt() and 0xFF) shl 16) or
                    ((blob[offset + 3].toInt() and 0xFF) shl 24)
                sum += query[i].toDouble() * Float.fromBits(bits).toDouble()
                offset += 4
            }
            return sum
        }

        private fun quantizeInto(source: FloatArray, dest: ByteArray, destOffset: Int): Float {
            val dims = source.size
            var maxAbs = 0f
            for (i in 0 until dims) {
                val v = source[i]
                if (!v.isFinite()) return Float.NaN
                val a = abs(v)
                if (a > maxAbs) maxAbs = a
            }
            if (maxAbs == 0f) {
                dest.fill(0, destOffset, destOffset + dims)
                return 0f
            }
            val invScale = 127f / maxAbs
            for (i in 0 until dims) {
                val q = round(source[i] * invScale).toInt().coerceIn(-127, 127)
                dest[destOffset + i] = q.toByte()
            }
            return maxAbs / 127f
        }
    }
}
