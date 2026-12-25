package com.example.looma.feature.search.data.semantic

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.looma.core.localmodel.EmbeddingGemma
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.NoteRevision
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import com.example.looma.feature.search.domain.SemanticChunk
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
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

class PassageVectorStore(
    context: Context,
    private val file: File,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
) : SQLiteOpenHelper(context, file.absolutePath, null, 1) {
    private val cacheLock = ReentrantReadWriteLock()
    private var cachedVault: VaultVectorIndex? = null
    private var cacheGeneration: Long = 0L

    @Volatile
    internal var lastRankBlobReads: Int = 0
        private set

    @Volatile
    internal var lastRankCandidateNotes: Int = 0
        private set

    private val maxCachedPassages: Int = (maxCacheBytes / BYTES_PER_CACHED_PASSAGE)
        .coerceAtLeast(0L)
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun close() {
        evictCache()
        super.close()
    }

    fun evictCache() {
        cacheLock.write {
            cacheGeneration++
            cachedVault = null
        }
    }

    internal fun isCacheWarm(vaultId: VaultId): Boolean =
        cacheLock.read { cachedVault?.vaultId == vaultId }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE documents (vault TEXT, path TEXT, revision TEXT NOT NULL, size_bytes INTEGER NOT NULL, modified_at INTEGER NOT NULL, PRIMARY KEY(vault,path))",
        )
        db.execSQL(
            "CREATE TABLE vectors (vault TEXT, path TEXT, input TEXT, bytes BLOB NOT NULL, PRIMARY KEY(vault,path,input))",
        )
        db.execSQL(
            "CREATE TABLE passages (vault TEXT, path TEXT, start INTEGER, end INTEGER, section TEXT NOT NULL, input TEXT NOT NULL, PRIMARY KEY(vault,path,start))",
        )
        db.execSQL("CREATE INDEX passage_inputs ON passages(vault,path,input)")
        db.execSQL("CREATE TABLE dirty (vault TEXT, path TEXT, ticket TEXT NOT NULL, PRIMARY KEY(vault,path))")
        db.execSQL(
            "CREATE TABLE vault_state (vault TEXT PRIMARY KEY, enabled INTEGER NOT NULL DEFAULT 0, completed INTEGER NOT NULL DEFAULT 0, partial INTEGER NOT NULL DEFAULT 0, initialized INTEGER NOT NULL DEFAULT 0)",
        )
        db.execSQL("CREATE TABLE skipped (vault TEXT, path TEXT, PRIMARY KEY(vault, path))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("Unsupported vector database version $oldVersion")

    private fun any(query: String, vararg args: String): Boolean =
        file.isFile && readableDatabase.rawQuery(query, args).use { it.moveToFirst() }

    fun initialized(vault: VaultId): Boolean =
        any("SELECT 1 FROM vault_state WHERE vault=? AND initialized=1", vault.value)

    fun markInitialized(vault: VaultId) = transaction { db ->
        db.execSQL("INSERT OR IGNORE INTO vault_state (vault) VALUES (?)", arrayOf(vault.value))
        db.execSQL("UPDATE vault_state SET initialized = 1 WHERE vault = ?", arrayOf(vault.value))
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
        return readableDatabase.rawQuery(sql, arrayOf(v, v, v, v)).use { cursor ->
            if (!cursor.moveToFirst()) {
                VaultIndexStatus()
            } else {
                VaultIndexStatus(
                    completed = cursor.getInt(0) != 0,
                    initialized = cursor.getInt(1) != 0,
                    partial = cursor.getInt(2) != 0 || cursor.getInt(4) != 0,
                    hasPending = cursor.getInt(3) != 0,
                    enabled = cursor.getInt(5) != 0,
                )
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
        return buildMap {
            readableDatabase.rawQuery(
                "SELECT path, size_bytes, modified_at FROM documents WHERE vault=?",
                arrayOf(vault.value),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    put(
                        NotePath(cursor.getString(0)),
                        FileFingerprint(cursor.getLong(1), cursor.getLong(2)),
                    )
                }
            }
        }
    }

    fun enable(vault: VaultId) = transaction { db ->
        db.execSQL("INSERT OR IGNORE INTO vault_state (vault) VALUES (?)", arrayOf(vault.value))
        db.execSQL("UPDATE vault_state SET enabled = 1 WHERE vault = ?", arrayOf(vault.value))
    }

    fun disable(vault: VaultId) = transaction { db ->
        db.execSQL("INSERT OR IGNORE INTO vault_state (vault) VALUES (?)", arrayOf(vault.value))
        db.execSQL("UPDATE vault_state SET enabled = 0 WHERE vault = ?", arrayOf(vault.value))
    }

    fun enabled(vault: VaultId): Boolean {
        if (!file.isFile) return false
        return readableDatabase.rawQuery(
            "SELECT COALESCE((SELECT enabled FROM vault_state WHERE vault=?), CASE WHEN EXISTS(SELECT 1 FROM documents WHERE vault=?) THEN 1 ELSE 0 END)",
            arrayOf(vault.value, vault.value),
        ).use { cursor -> cursor.moveToFirst() && cursor.getInt(0) != 0 }
    }

    fun complete(vault: VaultId) = transaction { db ->
        db.execSQL("INSERT OR IGNORE INTO vault_state (vault, enabled) VALUES (?, 1)", arrayOf(vault.value))
        db.execSQL("UPDATE vault_state SET completed = 1 WHERE vault = ?", arrayOf(vault.value))
    }

    fun setPartial(vault: VaultId, partial: Boolean): Boolean {
        val next = if (partial) 1 else 0
        var changed = false
        transaction { db ->
            val current = db.rawQuery("SELECT partial FROM vault_state WHERE vault=?", arrayOf(vault.value)).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
            if (current != next) {
                db.execSQL("INSERT OR IGNORE INTO vault_state (vault) VALUES (?)", arrayOf(vault.value))
                db.execSQL("UPDATE vault_state SET partial = ? WHERE vault = ?", arrayOf<Any>(next, vault.value))
                changed = true
            }
        }
        return changed
    }

    fun isSkipped(id: NoteId): Boolean =
        any("SELECT 1 FROM skipped WHERE vault=? AND path=?", id.vaultId.value, id.path.relativePath)

    fun markSkipped(id: NoteId, skipped: Boolean) {
        if (skipped) {
            writableDatabase.execSQL(
                "INSERT OR IGNORE INTO skipped VALUES(?,?)",
                arrayOf(id.vaultId.value, id.path.relativePath),
            )
        } else if (file.isFile) {
            writableDatabase.delete("skipped", "vault=? AND path=?", arrayOf(id.vaultId.value, id.path.relativePath))
        }
    }

    private inline fun transaction(action: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            action(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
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
        transaction { db ->
            for (path in paths) db.execSQL(sql, arrayOf(vault.value, path.relativePath, ticket))
        }
    }

    fun dirty(vault: VaultId): Map<NotePath, String> {
        if (!file.isFile) return emptyMap()
        return buildMap {
            readableDatabase.rawQuery("SELECT path,ticket FROM dirty WHERE vault=?", arrayOf(vault.value)).use {
                while (it.moveToNext()) put(NotePath(it.getString(0)), it.getString(1))
            }
        }
    }

    fun clearDirty(id: NoteId, ticket: String) {
        if (!file.isFile) return
        writableDatabase.delete(
            "dirty",
            "vault=? AND path=? AND ticket=?",
            arrayOf(id.vaultId.value, id.path.relativePath, ticket),
        )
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
                val args = (listOf(vault.value) + paths).toTypedArray()
                val absent = paths.toMutableSet()
                readableDatabase.rawQuery("SELECT path FROM documents WHERE vault=? AND path IN ($slots)", args).use {
                    while (it.moveToNext()) absent.remove(it.getString(0))
                }
                group.filterTo(this) { it.path.relativePath in absent }
            }
        }
    }

    fun remove(id: NoteId) {
        if (!file.isFile) return
        transaction { db ->
            val args = arrayOf(id.vaultId.value, id.path.relativePath)
            for (table in listOf("passages", "vectors", "documents", "skipped")) {
                db.delete(table, "vault=? AND path=?", args)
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
        if (!file.isFile) return
        val retired = readableDatabase.rawQuery(
            "SELECT path FROM documents WHERE vault=? UNION SELECT path FROM skipped WHERE vault=?",
            arrayOf(vault.value, vault.value),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = NoteId(vault, NotePath(cursor.getString(0)))
                    if (id !in keep) add(id)
                }
            }
        }
        retired.forEach {
            checkActive()
            remove(it)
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
    ) {
        val vault = id.vaultId.value
        val path = id.path.relativePath
        val args = arrayOf(vault, path)
        val present = readableDatabase.rawQuery("SELECT input FROM vectors WHERE vault=? AND path=?", args).use {
            buildSet { while (it.moveToNext()) add(it.getString(0)) }
        }.toMutableSet()
        val keys = ArrayList<String>(chunks.size)
        val batch = mutableListOf<Pair<String, ByteArray>>()
        fun flush() {
            if (batch.isEmpty()) return
            transaction { db ->
                for ((input, bytes) in batch) {
                    db.execSQL("INSERT OR IGNORE INTO vectors VALUES(?,?,?,?)", arrayOf(vault, path, input, bytes))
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
                require(values.size == EmbeddingGemma.DIMENSIONS && values.all { it.isFinite() })
                val bytes = ByteBuffer.allocate(values.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
                bytes.asFloatBuffer().put(values)
                batch += input to bytes.array()
                if (batch.size >= 32) flush()
            }
        }
        flush()
        verify()
        transaction { db ->
            db.delete("passages", "vault=? AND path=?", args)
            db.compileStatement("INSERT INTO passages VALUES(?,?,?,?,?,?)").use { insert ->
                insert.bindString(1, vault)
                insert.bindString(2, path)
                chunks.forEachIndexed { index, chunk ->
                    checkActive()
                    insert.bindLong(3, chunk.start.toLong())
                    insert.bindLong(4, chunk.end.toLong())
                    insert.bindString(5, chunk.section)
                    insert.bindString(6, keys[index])
                    insert.executeInsert()
                }
            }
            db.execSQL(
                "INSERT OR REPLACE INTO documents VALUES(?,?,?,?,?)",
                arrayOf<Any>(vault, path, revision.sha256, fingerprint.sizeBytes, fingerprint.modifiedAtMillis),
            )
            db.execSQL(
                "DELETE FROM vectors WHERE vault=? AND path=? AND input NOT IN (SELECT input FROM passages WHERE vault=? AND path=?)",
                arrayOf(vault, path, vault, path),
            )
        }
        syncReplacedNoteInCache(id)
    }

    private fun syncReplacedNoteInCache(id: NoteId) {
        val shouldSync = cacheLock.read { cachedVault?.vaultId == id.vaultId }
        if (!shouldSync) {
            cacheLock.write { cacheGeneration++ }
            return
        }
        val quantizedPassages = loadQuantizedNotePassages(id.vaultId, id.path.relativePath)
        cacheLock.write {
            cacheGeneration++
            val cache = cachedVault
            if (cache != null && cache.vaultId == id.vaultId) {
                val ok = cache.replaceNote(id.path.relativePath, quantizedPassages, maxCachedPassages)
                if (!ok) cachedVault = null
            }
        }
    }

    private fun loadQuantizedNotePassages(vaultId: VaultId, path: String): List<QuantizedPassage> {
        val scratch = FloatArray(EmbeddingGemma.DIMENSIONS)
        val sql = """SELECT p.start, v.bytes FROM passages p
            JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
            WHERE p.vault=? AND p.path=?"""
        return buildList {
            readableDatabase.rawQuery(sql, arrayOf(vaultId.value, path)).use { cursor ->
                while (cursor.moveToNext()) {
                    val blob = cursor.getBlob(1)
                    if (blob.size != EmbeddingGemma.DIMENSIONS * Float.SIZE_BYTES) continue
                    ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(scratch)
                    val quantized = ByteArray(EmbeddingGemma.DIMENSIONS)
                    val scale = quantizeInto(scratch, quantized, 0)
                    if (!scale.isFinite()) continue
                    add(QuantizedPassage(start = cursor.getInt(0), vector = quantized, scale = scale))
                }
            }
        }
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
        if (query.size != EmbeddingGemma.DIMENSIONS) {
            return rankExactScan(vaultId, query, ids, limit, checkActive)
        }
        val queryInt8 = ByteArray(EmbeddingGemma.DIMENSIONS)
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
                if (cache != null && cache.vaultId == vaultId) {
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
        queryInt8: ByteArray,
        queryScale: Float,
        scopedPaths: Set<String>?,
        candidateLimit: Int,
        checkActive: () -> Unit,
        onLoadBlobReads: (Int) -> Unit,
    ): List<String>? {
        val warmCandidates = cacheLock.read {
            val cache = cachedVault
            if (cache != null && cache.vaultId == vaultId) {
                cache.selectCandidates(queryInt8, queryScale, scopedPaths, candidateLimit, checkActive)
            } else {
                null
            }
        }
        if (warmCandidates != null) return warmCandidates

        if (maxCachedPassages <= 0) return null
        val genBefore = cacheLock.read { cacheGeneration }
        val loaded = loadVaultIndex(vaultId, checkActive, onLoadBlobReads) ?: return null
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
                if (cache != null && cache.vaultId == vaultId) {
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
        checkActive: () -> Unit,
        onLoadBlobReads: (Int) -> Unit,
    ): VaultVectorIndex? {
        val indexedDocs = HashSet<String>()
        readableDatabase.rawQuery("SELECT path FROM documents WHERE vault=?", arrayOf(vaultId.value)).use { cursor ->
            while (cursor.moveToNext()) {
                checkActive()
                indexedDocs.add(cursor.getString(0))
            }
        }
        val countSql = """SELECT COUNT(*) FROM passages p
            JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
            WHERE p.vault=?"""
        val totalPassages = readableDatabase.rawQuery(countSql, arrayOf(vaultId.value)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
        if (totalPassages > maxCachedPassages) return null

        val index = VaultVectorIndex(
            vaultId = vaultId,
            initialCapacity = maxOf(totalPassages, 16),
            indexedDocumentPaths = indexedDocs,
        )
        val scratch = FloatArray(EmbeddingGemma.DIMENSIONS)
        var blobReads = 0
        val sql = """SELECT p.path, p.start, v.bytes FROM passages p
            JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
            WHERE p.vault=?"""
        readableDatabase.rawQuery(sql, arrayOf(vaultId.value)).use { cursor ->
            while (cursor.moveToNext()) {
                checkActive()
                val blob = cursor.getBlob(2)
                blobReads++
                if (blob.size != EmbeddingGemma.DIMENSIONS * Float.SIZE_BYTES) continue
                ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(scratch)
                if (!index.appendFromFloat(cursor.getString(0), cursor.getInt(1), scratch, maxCachedPassages)) {
                    onLoadBlobReads(blobReads)
                    return null
                }
            }
        }
        onLoadBlobReads(blobReads)
        return index
    }

    private fun rerankCandidates(
        vaultId: VaultId,
        query: FloatArray,
        candidatePaths: List<String>,
        limit: Int,
        checkActive: () -> Unit,
        initialBlobReads: Int,
    ): List<RankedPassage> {
        val bestByNote = LinkedHashMap<NoteId, RankedPassage>(candidatePaths.size)
        var blobReads = initialBlobReads
        for (group in candidatePaths.chunked(400)) {
            checkActive()
            val slots = group.joinToString(",") { "?" }
            val args = (listOf(vaultId.value) + group).toTypedArray()
            val sql = """SELECT p.path,d.revision,p.start,p.end,p.section,v.bytes FROM passages p
                JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
                WHERE p.vault=? AND p.path IN ($slots)"""
            readableDatabase.rawQuery(sql, args).use { cursor ->
                while (cursor.moveToNext()) {
                    checkActive()
                    val blob = cursor.getBlob(5)
                    blobReads++
                    val values = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                    if (values.remaining() != query.size) continue
                    var score = 0.0
                    for (value in query) score += value.toDouble() * values.get()
                    if (!score.isFinite()) continue
                    val id = NoteId(vaultId, NotePath(cursor.getString(0)))
                    if (score > (bestByNote[id]?.score ?: Double.NEGATIVE_INFINITY)) {
                        val anchor = PassageAnchor(cursor.getString(1), cursor.getInt(2), cursor.getInt(3))
                        bestByNote[id] = RankedPassage(id, anchor, cursor.getString(4), score)
                    }
                }
            }
        }
        lastRankBlobReads = blobReads
        return bestByNote.values
            .sortedWith(RANKING)
            .take(limit)
    }

    internal fun rankExactScan(
        vaultId: VaultId,
        query: FloatArray,
        ids: Collection<NoteId>? = null,
        limit: Int = Int.MAX_VALUE,
        checkActive: () -> Unit = {},
    ): List<RankedPassage> {
        lastRankBlobReads = 0
        lastRankCandidateNotes = 0
        if (!file.isFile || limit <= 0) return emptyList()
        val bestByNote = LinkedHashMap<NoteId, RankedPassage>()
        var blobReads = 0

        fun scan(sql: String, args: Array<String>) {
            readableDatabase.rawQuery(sql, args).use { cursor ->
                while (cursor.moveToNext()) {
                    checkActive()
                    val blob = cursor.getBlob(5)
                    blobReads++
                    val values = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                    if (values.remaining() != query.size) continue
                    var score = 0.0
                    for (value in query) score += value.toDouble() * values.get()
                    if (!score.isFinite()) continue
                    val id = NoteId(vaultId, NotePath(cursor.getString(0)))
                    if (score > (bestByNote[id]?.score ?: Double.NEGATIVE_INFINITY)) {
                        val anchor = PassageAnchor(cursor.getString(1), cursor.getInt(2), cursor.getInt(3))
                        bestByNote[id] = RankedPassage(id, anchor, cursor.getString(4), score)
                    }
                }
            }
        }

        if (ids == null) {
            val sql = """SELECT p.path,d.revision,p.start,p.end,p.section,v.bytes FROM passages p
                JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
                WHERE p.vault=?"""
            scan(sql, arrayOf(vaultId.value))
        } else {
            val scoped = ids.filter { it.vaultId == vaultId }
            if (scoped.isEmpty()) return emptyList()
            for (group in scoped.chunked(400)) {
                checkActive()
                val slots = group.joinToString(",") { "?" }
                val args = (listOf(vaultId.value) + group.map { it.path.relativePath }).toTypedArray()
                val sql = """SELECT p.path,d.revision,p.start,p.end,p.section,v.bytes FROM passages p
                    JOIN documents d USING(vault,path) JOIN vectors v USING(vault,path,input)
                    WHERE p.vault=? AND p.path IN ($slots)"""
                scan(sql, args)
            }
        }

        lastRankBlobReads = blobReads
        lastRankCandidateNotes = bestByNote.size
        return bestByNote.values
            .sortedWith(RANKING)
            .take(limit)
    }

    private class QuantizedPassage(
        val start: Int,
        val vector: ByteArray,
        val scale: Float,
    )

    private class VaultVectorIndex(
        val vaultId: VaultId,
        initialCapacity: Int,
        val indexedDocumentPaths: HashSet<String>,
    ) {
        val notePaths = ArrayList<String>()
        val pathToNoteIndex = HashMap<String, Int>()
        private var vectors = ByteArray(initialCapacity * EmbeddingGemma.DIMENSIONS)
        private var passageScales = FloatArray(initialCapacity)
        private var passageNoteIndex = IntArray(initialCapacity)
        private var passageStart = IntArray(initialCapacity)
        private var passageCount = 0
        private var activePassageCount = 0
        private var tombstoneCount = 0

        fun appendFromFloat(path: String, start: Int, source: FloatArray, maxPassages: Int): Boolean {
            if (activePassageCount >= maxPassages) return false
            ensureCapacity(passageCount + 1)
            val offset = passageCount * EmbeddingGemma.DIMENSIONS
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
                    val offset = passageCount * EmbeddingGemma.DIMENSIONS
                    System.arraycopy(passage.vector, 0, vectors, offset, EmbeddingGemma.DIMENSIONS)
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

            val bestNoteScore = FloatArray(noteCount) { Float.NEGATIVE_INFINITY }
            val vecs = vectors
            val scales = passageScales
            val noteIndices = passageNoteIndex
            val dims = EmbeddingGemma.DIMENSIONS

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
                while (i < dims) {
                    dot0 += queryInt8[i] * vecs[base]
                    dot1 += queryInt8[i + 1] * vecs[base + 1]
                    dot2 += queryInt8[i + 2] * vecs[base + 2]
                    dot3 += queryInt8[i + 3] * vecs[base + 3]
                    i += 4
                    base += 4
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
            val dims = EmbeddingGemma.DIMENSIONS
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
            vectors = vectors.copyOf(newCap * EmbeddingGemma.DIMENSIONS)
            passageScales = passageScales.copyOf(newCap)
            passageNoteIndex = passageNoteIndex.copyOf(newCap)
            passageStart = passageStart.copyOf(newCap)
        }
    }

    private companion object {
        val RANKING = compareByDescending<RankedPassage> { it.score }.thenBy { it.id.path.relativePath }
        const val STAGE1_MULTIPLIER = 3
        const val MIN_STAGE1_CANDIDATES = 64
        const val COMPACT_MIN_TOMBSTONES = 256
        const val BYTES_PER_CACHED_PASSAGE = (EmbeddingGemma.DIMENSIONS + 12).toLong()
        const val DEFAULT_MAX_CACHE_BYTES = 32L * 1024L * 1024L

        fun quantizeInto(source: FloatArray, dest: ByteArray, destOffset: Int): Float {
            var maxAbs = 0f
            for (i in 0 until EmbeddingGemma.DIMENSIONS) {
                val v = source[i]
                if (!v.isFinite()) return Float.NaN
                val a = abs(v)
                if (a > maxAbs) maxAbs = a
            }
            if (maxAbs == 0f) {
                dest.fill(0, destOffset, destOffset + EmbeddingGemma.DIMENSIONS)
                return 0f
            }
            val invScale = 127f / maxAbs
            for (i in 0 until EmbeddingGemma.DIMENSIONS) {
                val q = round(source[i] * invScale).toInt().coerceIn(-127, 127)
                dest[destOffset + i] = q.toByte()
            }
            return maxAbs / 127f
        }
    }
}
