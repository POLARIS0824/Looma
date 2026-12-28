package com.example.looma.feature.sync.data

import com.example.looma.core.s3.S3RequestSigner
import com.example.looma.feature.sync.domain.SyncRelativePath
import java.io.File
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncLocalStoreMoveRetryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var root: File

    @Before
    fun setUp() {
        root = tempFolder.newFolder("vault")
    }

    @After
    fun tearDown() {
        SyncLocalStore.fileMover = { s, t, opts -> Files.move(s, t, *opts) }
        SyncLocalStore.retrySleeper = Thread::sleep
    }

    @Test
    fun commitDownloadedNewRetriesTransientAccessDeniedAndFallsBackOnAtomicMoveNotSupported() {
        val path = SyncRelativePath("notes/new.md")
        val content = "new-remote-note"
        val staged = SyncLocalStore.createStagingFile(root).apply { writeText(content) }
        val sleeps = mutableListOf<Long>()
        val seenOptions = mutableListOf<List<CopyOption>>()
        var attempts = 0

        SyncLocalStore.retrySleeper = { sleeps += it }
        SyncLocalStore.fileMover = { s, t, opts ->
            seenOptions += opts.toList()
            attempts++
            when (attempts) {
                1, 2 -> throw AccessDeniedException(s.toString(), t.toString(), "locked")
                3 -> {
                    assertTrue(StandardCopyOption.ATOMIC_MOVE in opts)
                    throw AtomicMoveNotSupportedException(s.toString(), t.toString(), "unsupported")
                }
                else -> Files.move(s, t, *opts)
            }
        }

        val result = SyncLocalStore.commitDownloadedNew(root, path, staged, sha256Of(content))

        assertTrue(result is LocalCommitResult.Committed)
        assertEquals(4, attempts)
        assertEquals(listOf(20L, 40L), sleeps)
        assertEquals(listOf(StandardCopyOption.REPLACE_EXISTING), seenOptions.last())
        assertFalse(staged.exists())
        assertEquals(content, File(root, path.value).readText())
    }

    @Test
    fun commitDownloadedUpdateAndConflictResolutionRetryTransientAccessDenied() {
        val path = SyncRelativePath("notes/shared.md")
        val target = File(root, path.value).apply {
            parentFile?.mkdirs()
            writeText("v1")
        }

        val sleeps = mutableListOf<Long>()
        var attempts = 0
        SyncLocalStore.retrySleeper = { sleeps += it }
        SyncLocalStore.fileMover = { s, t, opts ->
            attempts++
            if (attempts == 1) {
                throw AccessDeniedException(s.toString(), t.toString(), "locked")
            }
            Files.move(s, t, *opts)
        }

        val stagedV2 = SyncLocalStore.createStagingFile(root).apply { writeText("v2") }
        val updated = SyncLocalStore.commitDownloadedUpdate(
            root = root,
            path = path,
            stagedFile = stagedV2,
            downloadedSha256 = sha256Of("v2"),
            expectedLocalSha256 = sha256Of("v1"),
        )
        assertTrue(updated is LocalCommitResult.Committed)
        assertEquals("v2", target.readText())
        assertEquals(2, attempts)
        assertEquals(listOf(20L), sleeps)

        target.writeText("local-edit")
        attempts = 0
        sleeps.clear()
        val stagedRemote = SyncLocalStore.createStagingFile(root).apply { writeText("remote-v3") }
        val conflicted = SyncLocalStore.commitConflictResolution(
            root = root,
            path = path,
            stagedRemoteFile = stagedRemote,
            downloadedSha256 = sha256Of("remote-v3"),
        )
        assertTrue(conflicted is LocalCommitResult.CommittedWithConflictCopy)
        conflicted as LocalCommitResult.CommittedWithConflictCopy
        assertEquals("remote-v3", target.readText())
        assertEquals("local-edit", conflicted.conflictFile.readText())
        assertEquals(2, attempts)
        assertEquals(listOf(20L), sleeps)
    }

    @Test
    fun commitDownloadedNewRethrowsWhenAccessDeniedRetriesExhaust() {
        val path = SyncRelativePath("notes/locked.md")
        val content = "blocked"
        val staged = SyncLocalStore.createStagingFile(root).apply { writeText(content) }
        val sleeps = mutableListOf<Long>()
        var attempts = 0

        SyncLocalStore.retrySleeper = { sleeps += it }
        SyncLocalStore.fileMover = { s, t, _ ->
            attempts++
            throw AccessDeniedException(s.toString(), t.toString(), "persistent lock")
        }

        try {
            SyncLocalStore.commitDownloadedNew(root, path, staged, sha256Of(content))
            fail("Expected AccessDeniedException")
        } catch (_: AccessDeniedException) {
        }

        assertEquals(5, attempts)
        assertEquals(listOf(20L, 40L, 80L, 160L), sleeps)
        assertTrue(staged.exists())
        assertFalse(File(root, path.value).exists())
    }

    private fun sha256Of(content: String): String =
        S3RequestSigner.sha256Hex(content.toByteArray(Charsets.UTF_8))
}
