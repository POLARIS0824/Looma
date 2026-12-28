package com.example.looma.core.localmodel

import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFileDownloaderDiskFullTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun isOutOfStorageDetectsPosixAndWindowsDiskFullMessages() {
        val downloader = ModelFileDownloader(tempFolder.newFolder())

        assertTrue(downloader.isOutOfStorage(IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue(downloader.isOutOfStorage(IOException("There is not enough space on the disk")))
        assertTrue(downloader.isOutOfStorage(IOException("Write error: DISK FULL")))
        assertTrue(downloader.isOutOfStorage(IOException("Win32 error 112: ERROR_DISK_FULL")))
        assertTrue(
            downloader.isOutOfStorage(
                IOException("failed to flush", IOException("There is NOT ENOUGH SPACE on drive C:")),
            ),
        )

        assertFalse(downloader.isOutOfStorage(IOException("Connection reset by peer")))
        assertFalse(downloader.isOutOfStorage(IOException("Access is denied")))
        assertFalse(downloader.isOutOfStorage(IOException()))
    }

    @Test
    fun publishIfValidRetriesTransientAccessDeniedAndFallsBackOnAtomicMoveNotSupported() = runTest {
        val dir = tempFolder.newFolder("models-retry")
        val payload = "verified-model-bytes".toByteArray(Charsets.UTF_8)
        val spec = ModelFileSpec(
            fileName = "model.litertlm",
            bytes = payload.size.toLong(),
            sha256 = sha256Hex(payload),
            url = "https://example.invalid/model.litertlm",
        )
        File(dir, spec.fileName).writeText("stale")
        val pending = File(dir, "${spec.fileName}.partial").apply { writeBytes(payload) }

        val sleeps = mutableListOf<Long>()
        val seenOptions = mutableListOf<List<CopyOption>>()
        var attempts = 0
        val downloader = ModelFileDownloader(dir).apply {
            retrySleeper = { sleeps += it }
            fileMover = { s, t, opts ->
                seenOptions += opts.toList()
                attempts++
                when (attempts) {
                    1, 2 -> throw AccessDeniedException(s.toString(), t.toString(), "antivirus scan")
                    3 -> {
                        assertTrue(StandardCopyOption.ATOMIC_MOVE in opts)
                        throw AtomicMoveNotSupportedException(s.toString(), t.toString(), "unsupported")
                    }
                    else -> Files.move(s, t, *opts)
                }
            }
        }

        val progress = mutableListOf<Int>()
        downloader.download(spec) { progress += it }

        assertEquals(4, attempts)
        assertEquals(listOf(20L, 40L), sleeps)
        assertEquals(listOf(StandardCopyOption.REPLACE_EXISTING), seenOptions.last())
        assertEquals(listOf(100), progress)
        assertFalse(pending.exists())
        assertEquals("verified-model-bytes", downloader.file(spec).readText())
        assertNotNull(downloader.open(spec))
    }

    @Test
    fun publishIfValidRethrowsWhenAccessDeniedRetriesExhaust() = runTest {
        val dir = tempFolder.newFolder("models-exhausted")
        val payload = "verified-model-bytes".toByteArray(Charsets.UTF_8)
        val spec = ModelFileSpec(
            fileName = "model.litertlm",
            bytes = payload.size.toLong(),
            sha256 = sha256Hex(payload),
            url = "https://example.invalid/model.litertlm",
        )
        val pending = File(dir, "${spec.fileName}.partial").apply { writeBytes(payload) }

        val sleeps = mutableListOf<Long>()
        var attempts = 0
        val downloader = ModelFileDownloader(dir).apply {
            retrySleeper = { sleeps += it }
            fileMover = { s, t, _ ->
                attempts++
                throw AccessDeniedException(s.toString(), t.toString(), "persistent lock")
            }
        }

        try {
            downloader.download(spec) {}
            fail("Expected AccessDeniedException")
        } catch (_: AccessDeniedException) {
        }

        assertEquals(5, attempts)
        assertEquals(listOf(20L, 40L, 80L, 160L), sleeps)
        assertTrue(pending.exists())
        assertFalse(downloader.file(spec).exists())
        assertNull(downloader.open(spec))
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
