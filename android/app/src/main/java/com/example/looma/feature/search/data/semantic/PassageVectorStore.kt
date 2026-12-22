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

class PassageVectorStore(context: Context, private val file: File) :
    SQLiteOpenHelper(context, file.absolutePath, null, 1) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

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
    }

    fun rank(
        vaultId: VaultId,
        query: FloatArray,
        ids: Collection<NoteId>? = null,
        limit: Int = Int.MAX_VALUE,
        checkActive: () -> Unit = {},
    ): List<RankedPassage> {
        if (!file.isFile || limit <= 0) return emptyList()
        val bestByNote = LinkedHashMap<NoteId, RankedPassage>()

        fun scan(sql: String, args: Array<String>) {
            readableDatabase.rawQuery(sql, args).use { cursor ->
                while (cursor.moveToNext()) {
                    checkActive()
                    val values = ByteBuffer.wrap(cursor.getBlob(5)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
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

        return bestByNote.values
            .sortedWith(RANKING)
            .take(limit)
    }

    private companion object {
        val RANKING = compareByDescending<RankedPassage> { it.score }.thenBy { it.id.path.relativePath }
    }
}
