package com.example.looma.core.vault

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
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
}
