package com.example.looma.desktop

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopWindowIconsTest {

    @Test
    fun loadsAllSevenResolutionsFromBundledLoomaIco() {
        val icons = DesktopWindowIcons.loadWindowIcons(
            isHeadless = false,
            resourcesDir = null,
        )

        val widths = icons.map { it.getWidth(null) }
        val heights = icons.map { it.getHeight(null) }
        assertEquals(listOf(16, 24, 32, 48, 64, 128, 256), widths)
        assertEquals(listOf(16, 24, 32, 48, 64, 128, 256), heights)
    }

    @Test
    fun loadsIconFromPackagedResourcesDirectoryBeforeClasspathFallback() {
        val tempDir = Files.createTempDirectory("looma-icon-res").toFile()
        try {
            val bundledBytes = DesktopWindowIcons::class.java.classLoader
                .getResourceAsStream("windows/Looma.ico")
                ?.use { it.readBytes() }
            assertTrue(bundledBytes != null && bundledBytes.isNotEmpty())
            tempDir.resolve("Looma.ico").writeBytes(bundledBytes!!)

            var classpathCalled = false
            val icons = DesktopWindowIcons.loadWindowIcons(
                isHeadless = false,
                resourcesDir = tempDir.absolutePath,
                readClasspathResource = {
                    classpathCalled = true
                    null
                },
            )
            assertEquals(7, icons.size)
            assertTrue(!classpathCalled)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun returnsEmptyListForHeadlessOrInvalidIcoBytes() {
        assertTrue(
            DesktopWindowIcons.loadWindowIcons(
                isHeadless = true,
                resourcesDir = null,
            ).isEmpty(),
        )
        assertTrue(
            DesktopWindowIcons.loadWindowIcons(
                isHeadless = false,
                resourcesDir = null,
                readClasspathResource = { null },
            ).isEmpty(),
        )
        assertTrue(DesktopWindowIcons.decodeIcoImages(ByteArray(0)).isEmpty())
        assertTrue(DesktopWindowIcons.decodeIcoImages(byteArrayOf(0, 0, 2, 0, 1, 0)).isEmpty())
        assertTrue(DesktopWindowIcons.decodeIcoImages(byteArrayOf(0, 0, 1, 0, 1, 0, 16, 16)).isEmpty())
    }
}
