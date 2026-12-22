package com.example.looma.core.vault

import android.app.Application
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class VaultStorageAccessDownloadsRegressionTest {
    private lateinit var storage: VaultStorageAccess
    private lateinit var storageRoot: File
    private lateinit var downloadsDir: File
    private lateinit var outsideDir: File

    @Before
    fun setUp() {
        assumeTrue("set LOOMA_REPRO_BUGS=1 to run bug reproduction tests", System.getenv("LOOMA_REPRO_BUGS") == "1")
        val app = ApplicationProvider.getApplicationContext<Application>()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        storage = VaultStorageAccess(app)
        storageRoot = Environment.getExternalStorageDirectory().canonicalFile
        downloadsDir = File(storageRoot, "Download-${UUID.randomUUID()}").apply { mkdirs() }.canonicalFile
        assertTrue(downloadsDir.isDirectory)
        outsideDir = File(requireNotNull(storageRoot.parentFile), "looma-outside-${UUID.randomUUID()}")
            .apply { mkdirs() }
            .canonicalFile
    }

    @After
    fun tearDown() {
        if (::downloadsDir.isInitialized) downloadsDir.deleteRecursively()
        if (::outsideDir.isInitialized) outsideDir.deleteRecursively()
    }

    @Test
    fun downloadsProviderRawTreeUriResolvesToDirectoryInsidePrimaryStorage() {
        val uri = downloadsTreeUri(downloadsDir)
        assertEquals("raw:${downloadsDir.canonicalPath}", DocumentsContract.getTreeDocumentId(uri))

        val resolved = storage.resolveVaultDirectory(uri)
        assertNotNull("Expected Downloads raw: tree URI to resolve: $uri", resolved)
        assertEquals(downloadsDir.canonicalFile, resolved?.canonicalFile)

        assertNull(storage.resolveVaultDirectory(downloadsTreeUri(storageRoot)))
        assertNull(storage.resolveVaultDirectory(downloadsTreeUri(outsideDir)))
    }

    private fun downloadsTreeUri(directory: File): Uri = Uri.Builder()
        .scheme("content")
        .authority("com.android.providers.downloads.documents")
        .appendPath("tree")
        .appendPath("raw:${directory.canonicalPath}")
        .build()
}
