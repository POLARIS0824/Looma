package com.example.looma.core.localmodel

import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
}
