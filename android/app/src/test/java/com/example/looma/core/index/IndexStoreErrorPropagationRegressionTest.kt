package com.example.looma.core.index

import android.app.Application
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.ChangedNote
import com.example.looma.core.note.FileFingerprint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.WrittenContent
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class IndexStoreErrorPropagationRegressionTest {
    private lateinit var db: IndexDatabase
    private lateinit var store: IndexStore
    private lateinit var vault: Vault
    private lateinit var rootDir: File

    @Before
    fun setUp() {
        assumeTrue("set LOOMA_REPRO_BUGS=1 to run bug reproduction tests", System.getenv("LOOMA_REPRO_BUGS") == "1")
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        rootDir = File(Environment.getExternalStorageDirectory(), "looma-index-error-${UUID.randomUUID()}").apply {
            mkdirs()
        }
        db = Room.inMemoryDatabaseBuilder(app, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = IndexStore(db, NoteFiles())
        vault = Vault(VaultId("v1"), rootDir.absolutePath)
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) db.close()
        if (::rootDir.isInitialized) rootDir.deleteRecursively()
    }

    @Test
    fun applyPropagatesDatabaseWriteFailure() = runBlocking {
        store.apply(indexedChange("warmup.md", "# Warmup"))
        assertEquals(1, store.load(vault.id).size)

        db.close()

        try {
            store.apply(indexedChange("a.md", "# A"))
            fail("Expected indexing failure to propagate")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun indexedChange(path: String, text: String): NoteChange = NoteChange(
        vault = vault,
        changed = listOf(
            ChangedNote(
                path = NotePath(path),
                written = WrittenContent(
                    text = text,
                    fingerprint = FileFingerprint(sizeBytes = text.toByteArray().size.toLong(), modifiedAtMillis = 1),
                ),
            ),
        ),
    )
}
