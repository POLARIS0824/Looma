package com.example.looma.feature.search.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.looma.core.markdown.forEachLineRange
import com.example.looma.core.markdown.frontmatterEnd
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.FileFingerprint
import com.example.looma.feature.search.domain.MAX_MARKDOWN_CONTEXT_CHARS
import com.example.looma.feature.search.domain.plainText
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

data class IndexedDocumentMeta(
    val fingerprint: FileFingerprint,
    val metaHash: Int,
)

data class IndexedKeywordDocument(
    val path: NotePath,
    val fingerprint: FileFingerprint,
    val metaHash: Int,
    val tokens: String,
)

class KeywordFtsStore(
    context: Context,
    private val file: File,
) : SQLiteOpenHelper(context, ensureParentDir(file).absolutePath, null, SCHEMA_VERSION) {
    private val writeLock = Any()
    private val cacheLock = ReentrantReadWriteLock()
    private var cachedVaultId: VaultId? = null
    private var cachedDocs: HashMap<String, IndexedDocumentMeta>? = null
    private var cachedPathsByDocId: HashMap<Long, String>? = null

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE documents (
                docid INTEGER PRIMARY KEY AUTOINCREMENT,
                vault TEXT NOT NULL,
                path TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                modified_at INTEGER NOT NULL,
                meta_hash INTEGER NOT NULL,
                UNIQUE(vault, path)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE VIRTUAL TABLE note_fts USING fts4(tokens, tokenize=simple)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS note_fts")
        db.execSQL("DROP TABLE IF EXISTS documents")
        onCreate(db)
    }

    override fun close() {
        evictCache()
        super.close()
    }

    fun evictCache() {
        cacheLock.write {
            cachedVaultId = null
            cachedDocs = null
            cachedPathsByDocId = null
        }
    }

    fun indexedMetadata(vaultId: VaultId): Map<String, IndexedDocumentMeta> {
        cacheLock.read {
            val cached = cachedDocs
            if (cached != null && cachedVaultId == vaultId) {
                return cached
            }
        }
        if (!file.isFile) return emptyMap()
        val loaded = HashMap<String, IndexedDocumentMeta>()
        val byDocId = HashMap<Long, String>()
        readableDatabase.rawQuery(
            "SELECT docid, path, size_bytes, modified_at, meta_hash FROM documents WHERE vault=?",
            arrayOf(vaultId.value),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val docId = cursor.getLong(0)
                val path = cursor.getString(1)
                byDocId[docId] = path
                loaded[path] = IndexedDocumentMeta(
                    fingerprint = FileFingerprint(cursor.getLong(2), cursor.getLong(3)),
                    metaHash = cursor.getInt(4),
                )
            }
        }
        cacheLock.write {
            cachedVaultId = vaultId
            cachedDocs = loaded
            cachedPathsByDocId = byDocId
        }
        return loaded
    }

    fun applyBatch(
        vaultId: VaultId,
        upserts: List<IndexedKeywordDocument>,
        removed: Collection<NotePath>,
    ) {
        if (upserts.isEmpty() && removed.isEmpty()) return
        synchronized(writeLock) {
            ensureParentDir(file)
            val db = writableDatabase
            val vault = vaultId.value
            val removedDocIds = ArrayList<Long>(removed.size)
            val upsertedDocIds = ArrayList<Pair<Long, String>>(upserts.size)
            db.beginTransactionNonExclusive()
            try {
                if (removed.isNotEmpty()) {
                    db.compileStatement("DELETE FROM note_fts WHERE docid=?").use { deleteFts ->
                        db.compileStatement("DELETE FROM documents WHERE docid=?").use { deleteDoc ->
                            for (path in removed) {
                                val docId = findDocId(db, vault, path.relativePath) ?: continue
                                deleteFts.bindLong(1, docId)
                                deleteFts.executeUpdateDelete()
                                deleteDoc.bindLong(1, docId)
                                deleteDoc.executeUpdateDelete()
                                removedDocIds += docId
                            }
                        }
                    }
                }
                if (upserts.isNotEmpty()) {
                    db.compileStatement("DELETE FROM note_fts WHERE docid=?").use { deleteFts ->
                        db.compileStatement(
                            "UPDATE documents SET size_bytes=?, modified_at=?, meta_hash=? WHERE docid=?",
                        ).use { updateDoc ->
                            db.compileStatement(
                                "INSERT INTO documents(vault, path, size_bytes, modified_at, meta_hash) VALUES(?,?,?,?,?)",
                            ).use { insertDoc ->
                                db.compileStatement(
                                    "INSERT INTO note_fts(docid, tokens) VALUES(?,?)",
                                ).use { insertFts ->
                                    for (doc in upserts) {
                                        val relPath = doc.path.relativePath
                                        val existingId = findDocId(db, vault, relPath)
                                        val docId = if (existingId != null) {
                                            deleteFts.bindLong(1, existingId)
                                            deleteFts.executeUpdateDelete()
                                            updateDoc.bindLong(1, doc.fingerprint.sizeBytes)
                                            updateDoc.bindLong(2, doc.fingerprint.modifiedAtMillis)
                                            updateDoc.bindLong(3, doc.metaHash.toLong())
                                            updateDoc.bindLong(4, existingId)
                                            updateDoc.executeUpdateDelete()
                                            existingId
                                        } else {
                                            insertDoc.bindString(1, vault)
                                            insertDoc.bindString(2, relPath)
                                            insertDoc.bindLong(3, doc.fingerprint.sizeBytes)
                                            insertDoc.bindLong(4, doc.fingerprint.modifiedAtMillis)
                                            insertDoc.bindLong(5, doc.metaHash.toLong())
                                            insertDoc.executeInsert()
                                        }
                                        insertFts.bindLong(1, docId)
                                        insertFts.bindString(2, doc.tokens)
                                        insertFts.executeInsert()
                                        upsertedDocIds += docId to relPath
                                    }
                                }
                            }
                        }
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            cacheLock.write {
                val cached = cachedDocs
                val byDocId = cachedPathsByDocId
                if (cached != null && byDocId != null && cachedVaultId == vaultId) {
                    val updated = HashMap(cached)
                    val updatedByDocId = HashMap(byDocId)
                    for (path in removed) {
                        updated.remove(path.relativePath)
                    }
                    for (docId in removedDocIds) {
                        updatedByDocId.remove(docId)
                    }
                    for (doc in upserts) {
                        updated[doc.path.relativePath] = IndexedDocumentMeta(doc.fingerprint, doc.metaHash)
                    }
                    for ((docId, relPath) in upsertedDocIds) {
                        updatedByDocId[docId] = relPath
                    }
                    cachedDocs = updated
                    cachedPathsByDocId = updatedByDocId
                }
            }
        }
    }

    fun queryCandidatePaths(vaultId: VaultId, keyword: String): Set<String> {
        if (!file.isFile) return emptySet()
        val matchExpr = buildMatchQuery(keyword) ?: return emptySet()
        val warmByDocId = cacheLock.read {
            if (cachedVaultId == vaultId) cachedPathsByDocId else null
        }
        val matched = LinkedHashSet<String>()
        if (warmByDocId != null) {
            readableDatabase.rawQuery(
                "SELECT docid FROM note_fts WHERE tokens MATCH ?",
                arrayOf(matchExpr),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val path = warmByDocId[cursor.getLong(0)]
                    if (path != null) matched.add(path)
                }
            }
            return matched
        }
        readableDatabase.rawQuery(
            """
            SELECT d.path
            FROM note_fts f
            CROSS JOIN documents d ON d.docid = f.docid
            WHERE f.tokens MATCH ? AND d.vault = ?
            """.trimIndent(),
            arrayOf(matchExpr, vaultId.value),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                matched.add(cursor.getString(0))
            }
        }
        return matched
    }

    private fun findDocId(db: SQLiteDatabase, vault: String, relativePath: String): Long? =
        db.rawQuery(
            "SELECT docid FROM documents WHERE vault=? AND path=?",
            arrayOf(vault, relativePath),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }

    companion object {
        private const val SCHEMA_VERSION = 1
        private const val MAX_QUERY_TRIGRAMS = 32
        const val MIN_FTS_QUERY_LENGTH = 3

        internal fun computeMetaHash(title: String, tags: Set<String>): Int {
            var tagXor = 0
            var tagSum = 0
            for (tag in tags) {
                val h = tag.hashCode()
                tagXor = tagXor xor h
                tagSum += h
            }
            var result = title.hashCode()
            result = 31 * result + tags.size
            result = 31 * result + tagXor
            result = 31 * result + tagSum
            return result
        }

        internal fun buildDocumentTokens(
            title: String,
            tags: Set<String>,
            rawText: String,
        ): String {
            val trigrams = LongTrigramSet()
            addTrigrams(trigrams, title, 0, title.length)
            for (tag in tags) {
                addPrefixedTagTrigrams(trigrams, tag)
            }
            if (rawText.isNotEmpty()) {
                val bodyStart = frontmatterEnd(rawText)
                if (bodyStart < rawText.length) {
                    forEachLineRange(rawText, bodyStart) { start, end, _ ->
                        val length = end - start
                        if (length >= MIN_FTS_QUERY_LENGTH) {
                            addTrigrams(trigrams, rawText, start, end)
                            if (length <= MAX_MARKDOWN_CONTEXT_CHARS && hasCleanupCandidate(rawText, start, end)) {
                                val cleaned = plainText(rawText.substring(start, end))
                                if (cleaned.length >= MIN_FTS_QUERY_LENGTH) {
                                    addTrigrams(trigrams, cleaned, 0, cleaned.length)
                                }
                            }
                        }
                        true
                    }
                }
            }
            val sb = StringBuilder(trigrams.size * 6)
            var first = true
            trigrams.forEach { packed ->
                if (!first) sb.append(' ') else first = false
                appendEncodedTrigram(sb, packed)
            }
            return sb.toString()
        }

        internal fun buildMatchQuery(keyword: String): String? {
            val len = keyword.length
            if (len < MIN_FTS_QUERY_LENGTH) return null
            val lastStart = len - MIN_FTS_QUERY_LENGTH
            val maxTokens = (lastStart / MIN_FTS_QUERY_LENGTH) + 2
            val ordered = ArrayList<Long>(minOf(maxTokens, MAX_QUERY_TRIGRAMS))
            val seen = LongTrigramSet()
            var i = 0
            while (i < lastStart) {
                val packed = packTrigram(
                    normalizeChar(keyword[i]),
                    normalizeChar(keyword[i + 1]),
                    normalizeChar(keyword[i + 2]),
                )
                if (seen.add(packed)) {
                    ordered.add(packed)
                }
                i += MIN_FTS_QUERY_LENGTH
            }
            val lastPacked = packTrigram(
                normalizeChar(keyword[lastStart]),
                normalizeChar(keyword[lastStart + 1]),
                normalizeChar(keyword[lastStart + 2]),
            )
            if (seen.add(lastPacked)) {
                ordered.add(lastPacked)
            }
            if (ordered.isEmpty()) return null
            val sb = StringBuilder(minOf(ordered.size, MAX_QUERY_TRIGRAMS) * 6)
            if (ordered.size <= MAX_QUERY_TRIGRAMS) {
                for (idx in ordered.indices) {
                    if (idx > 0) sb.append(' ')
                    appendEncodedTrigram(sb, ordered[idx])
                }
            } else {
                val lastIndex = ordered.size - 1
                for (slot in 0 until MAX_QUERY_TRIGRAMS) {
                    val idx = (slot.toLong() * lastIndex / (MAX_QUERY_TRIGRAMS - 1)).toInt()
                    if (slot > 0) sb.append(' ')
                    appendEncodedTrigram(sb, ordered[idx])
                }
            }
            return sb.toString()
        }

        private fun addPrefixedTagTrigrams(out: LongTrigramSet, tag: String) {
            val totalLen = tag.length + 1
            if (totalLen < MIN_FTS_QUERY_LENGTH) return
            val c0 = '#'
            val c1 = normalizeChar(tag[0])
            val c2 = normalizeChar(tag[1])
            out.add(packTrigram(c0, c1, c2))
            if (tag.length >= MIN_FTS_QUERY_LENGTH) {
                addTrigrams(out, tag, 0, tag.length)
            }
        }

        private fun addTrigrams(out: LongTrigramSet, text: CharSequence, start: Int, end: Int) {
            if (end - start < MIN_FTS_QUERY_LENGTH) return
            var c0 = normalizeChar(text[start])
            var c1 = normalizeChar(text[start + 1])
            for (i in start + 2 until end) {
                val c2 = normalizeChar(text[i])
                out.add(packTrigram(c0, c1, c2))
                c0 = c1
                c1 = c2
            }
        }

        private fun hasCleanupCandidate(text: CharSequence, start: Int, end: Int): Boolean {
            var i = start
            while (i < end && text[i].isWhitespace()) i++
            if (i < end) {
                val first = text[i]
                if (first == '#' || first == '>' || first == '-' || first == '*' || first == '+' || first.isDigit()) {
                    return true
                }
            }
            for (idx in i until end) {
                when (text[idx]) {
                    '[', '*', '_', '~', '`' -> return true
                }
            }
            return false
        }

        private fun normalizeChar(ch: Char): Char = when {
            ch in 'A'..'Z' -> (ch.code + 32).toChar()
            ch.code < 128 -> ch
            else -> ch.uppercaseChar().lowercaseChar()
        }

        private fun packTrigram(c0: Char, c1: Char, c2: Char): Long =
            (c0.code.toLong() shl 32) or (c1.code.toLong() shl 16) or c2.code.toLong()

        private fun appendEncodedTrigram(out: StringBuilder, packed: Long) {
            val c0 = (packed ushr 32).toInt()
            val c1 = ((packed ushr 16) and 0xFFFF).toInt()
            val c2 = (packed and 0xFFFF).toInt()
            if ((c0 or c1 or c2) < 128) {
                out.append('a')
                val compact = (c0 shl 14) or (c1 shl 7) or c2
                out.append(compact.toString(36))
            } else {
                out.append('n')
                out.append(packed.toString(36))
            }
        }

        private fun ensureParentDir(file: File): File {
            file.parentFile?.mkdirs()
            return file
        }
    }

    private class LongTrigramSet(initialCapacity: Int = 64) {
        private var table = LongArray(initialCapacity) { EMPTY }
        private var mask = initialCapacity - 1
        private var threshold = (initialCapacity * 3) / 4
        var size: Int = 0
            private set

        fun add(value: Long): Boolean {
            if (size >= threshold) rehash()
            var slot = mix(value) and mask
            while (true) {
                val existing = table[slot]
                if (existing == EMPTY) {
                    table[slot] = value
                    size++
                    return true
                }
                if (existing == value) return false
                slot = (slot + 1) and mask
            }
        }

        inline fun forEach(action: (Long) -> Unit) {
            for (value in table) {
                if (value != EMPTY) action(value)
            }
        }

        private fun rehash() {
            val old = table
            val nextCap = old.size shl 1
            table = LongArray(nextCap) { EMPTY }
            mask = nextCap - 1
            threshold = (nextCap * 3) / 4
            for (value in old) {
                if (value == EMPTY) continue
                var slot = mix(value) and mask
                while (table[slot] != EMPTY) {
                    slot = (slot + 1) and mask
                }
                table[slot] = value
            }
        }

        private fun mix(x: Long): Int {
            var h = x xor (x ushr 33)
            h *= -0xae502812aa7333L
            h = h xor (h ushr 33)
            return h.toInt()
        }

        private companion object {
            const val EMPTY = -1L
        }
    }
}
