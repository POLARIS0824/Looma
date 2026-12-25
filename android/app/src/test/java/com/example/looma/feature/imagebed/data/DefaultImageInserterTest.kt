package com.example.looma.feature.imagebed.data

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.LinkHint
import com.example.looma.core.note.NoteChange
import com.example.looma.core.note.NoteIndexPort
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.imagebed.api.ImageInsertResult
import com.example.looma.feature.imagebed.api.PickedMedia
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class DefaultImageInserterTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val pngHeader = byteArrayOf(
        0x89.toByte(),
        0x50,
        0x4E,
        0x47,
        0x0D,
        0x0A,
        0x1A,
        0x0A,
        0x00,
        0x00,
        0x00,
        0x0D,
    )

    @Test
    fun insertPickedMediaSavesLocalAttachmentAndRejectsUnsupportedOrOversized() = runTest {
        val vaultDir = tempFolder.newFolder("vault")
        val vault = Vault(VaultId("v1"), vaultDir.canonicalPath)
        val noteStore = NoteStore(
            vaults = object : VaultProvider {
                override suspend fun requireCurrentVault(): Vault = vault
            },
            index = object : NoteIndexPort {
                override suspend fun apply(change: NoteChange) = Unit
                override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
            },
        )
        val context = RuntimeEnvironment.getApplication()
        val preferences = ImageBedPreferences(AppPaths(context))
        val s3Client = S3Client(HttpClient(MockEngine { respondOk() }))
        val inserter = DefaultImageInserter(
            notes = noteStore,
            preferences = preferences,
            s3Uploader = S3ImageBedUploader(s3Client),
        )
        val noteId = NoteId(vault.id, NotePath("notes/Demo.md"))

        val inserted = inserter.insert(
            media = PickedMedia(
                bytes = pngHeader,
                displayName = "diagram.png",
                mimeType = "image/png",
            ),
            note = noteId,
        )
        assertTrue("Expected Inserted but got $inserted", inserted is ImageInsertResult.Inserted)
        val snippet = (inserted as ImageInsertResult.Inserted).snippet
        assertTrue(snippet.startsWith("![[") && snippet.endsWith(".png]]"))

        val unsupported = inserter.insert(
            media = PickedMedia(
                bytes = "hello world".toByteArray(),
                displayName = "readme.txt",
                mimeType = "text/plain",
            ),
            note = noteId,
        )
        assertEquals(ImageInsertResult.Failed(ImageInsertFailure.Unsupported), unsupported)

        val tooLarge = inserter.insert(
            media = PickedMedia(
                bytes = ByteArray(MAX_IMAGE_BYTES + 1),
                displayName = "huge.png",
                mimeType = "image/png",
            ),
            note = noteId,
        )
        assertEquals(ImageInsertResult.Failed(ImageInsertFailure.ImageTooLarge), tooLarge)

        val savedFiles = vaultDir.walkTopDown().filter { it.isFile && it.extension == "png" }.toList()
        assertEquals(1, savedFiles.size)
        assertEquals(File(savedFiles.single().absolutePath).readBytes().size, pngHeader.size)
    }
}
