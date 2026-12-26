package com.example.looma.core.vault

import com.example.looma.core.ui.picker.IMAGE_EXTENSIONS
import com.example.looma.core.ui.picker.createExtensionFilter
import com.example.looma.core.ui.picker.shouldUseSwingFileChooser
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
    fun windowsImagePickerUsesSwingExtensionFilter() {
        assertTrue(shouldUseSwingFileChooser(osName = "Windows 11", allowedExtensions = IMAGE_EXTENSIONS))
        assertFalse(shouldUseSwingFileChooser(osName = "Windows 11", allowedExtensions = null))
        assertFalse(shouldUseSwingFileChooser(osName = "Windows 11", allowedExtensions = emptySet()))
        assertFalse(shouldUseSwingFileChooser(osName = "Linux", allowedExtensions = IMAGE_EXTENSIONS))
        assertFalse(shouldUseSwingFileChooser(osName = "Mac OS X", allowedExtensions = IMAGE_EXTENSIONS))

        val filter = createExtensionFilter(IMAGE_EXTENSIONS)
        assertTrue(filter.accept(File(tempDir, "photo.png")))
        assertTrue(filter.accept(File(tempDir, "photo.JPG")))
        assertTrue(filter.accept(File(tempDir, "anim.webp")))
        assertFalse(filter.accept(File(tempDir, "notes.md")))
        assertFalse(filter.accept(File(tempDir, "readme.txt")))
    }
}
