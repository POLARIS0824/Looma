package com.example.looma.core.vault

import com.example.looma.core.platform.Win32ComConstants
import com.example.looma.core.ui.picker.DesktopFileDialogBackend
import com.example.looma.core.ui.picker.selectFileDialogBackend
import com.sun.jna.Memory
import com.sun.jna.Native
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VaultStorageAccessDesktopTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("looma-vault-access-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun validatesDirectoriesOnDesktop() {
        val access = VaultStorageAccess()
        assertTrue(access.hasAccess())

        val validDir = File(tempDir, "valid").apply { mkdirs() }
        assertNull(access.problemWith(validDir))

        val missingDir = File(tempDir, "does-not-exist")
        assertEquals(VaultProblem.Missing, access.problemWith(missingDir))

        val regularFile = File(tempDir, "note.md").apply { writeText("# Note") }
        assertEquals(VaultProblem.Missing, access.problemWith(regularFile))
    }

    @Test
    fun browseInfoWUsesPointerLayoutMatchingWin32StructSize() {
        val displayNameBuffer = Memory(260 * 2L).apply { clear() }
        val browseInfo = VaultStorageAccess.BrowseInfoW().apply {
            pszDisplayName = displayNameBuffer
        }
        assertEquals(8 * Native.POINTER_SIZE, browseInfo.size())
    }

    @Test
    fun windowsFilePickerUsesWin32ComBackendAndNonWindowsUsesAwt() {
        assertEquals(DesktopFileDialogBackend.WIN32_COM, selectFileDialogBackend(osName = "Windows 11"))
        assertEquals(DesktopFileDialogBackend.WIN32_COM, selectFileDialogBackend(osName = "Windows 10"))
        assertEquals(DesktopFileDialogBackend.AWT_FILE_DIALOG, selectFileDialogBackend(osName = "Linux"))
        assertEquals(DesktopFileDialogBackend.AWT_FILE_DIALOG, selectFileDialogBackend(osName = "Mac OS X"))
    }

    @Test
    fun browseInfoFallbackFlagsIncludeReturnOnlyFsDirsNewDialogStyleAndEditBox() {
        val flags = VaultStorageAccess.BROWSE_INFO_FLAGS
        assertTrue((flags and VaultStorageAccess.BIF_RETURNONLYFSDIRS) != 0)
        assertTrue((flags and VaultStorageAccess.BIF_NEWDIALOGSTYLE) != 0)
        assertTrue((flags and VaultStorageAccess.BIF_EDITBOX) != 0)
        assertEquals(
            VaultStorageAccess.BIF_RETURNONLYFSDIRS or
                VaultStorageAccess.BIF_NEWDIALOGSTYLE or
                VaultStorageAccess.BIF_EDITBOX,
            flags,
        )
    }

    @Test
    fun detectsUserCancelledHResultOnlyForErrorCancelled() {
        assertTrue(VaultStorageAccess.isUserCancelledHResult(0x800704C7.toInt()))
        assertTrue(VaultStorageAccess.isUserCancelledHResult(VaultStorageAccess.HRESULT_ERROR_CANCELLED))
        assertTrue(Win32ComConstants.isUserCancelledHResult(Win32ComConstants.HRESULT_ERROR_CANCELLED))
        assertFalse(VaultStorageAccess.isUserCancelledHResult(0))
        assertFalse(VaultStorageAccess.isUserCancelledHResult(1))
        assertFalse(VaultStorageAccess.isUserCancelledHResult(0x80004005.toInt()))
        assertFalse(VaultStorageAccess.isUserCancelledHResult(0x80040154.toInt()))
    }
}
