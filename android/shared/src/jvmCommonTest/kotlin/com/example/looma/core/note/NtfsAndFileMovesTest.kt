package com.example.looma.core.note

import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NotePath
import java.io.File
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NtfsAndFileMovesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun windowsReservedDeviceNamesRejectedWithAndWithoutExtensions() {
        val reserved = listOf(
            "CON",
            "con",
            "PRN",
            "AUX",
            "NUL",
            "COM1",
            "com9",
            "LPT1",
            "lpt9",
            "CON.md",
            "aux.txt",
            "nul.tar.gz",
            "Com3.md",
            "LPT4 .md",
        )
        for (name in reserved) {
            assertTrue("Expected reserved: $name", isWindowsReservedDeviceName(name))
        }

        val allowed = listOf(
            "console",
            "CON1",
            "COM0",
            "COM10",
            "LPT0",
            "LPT10",
            "my-nul.md",
            "_CON.md",
            "aux_notes.md",
        )
        for (name in allowed) {
            assertFalse("Expected allowed: $name", isWindowsReservedDeviceName(name))
        }
    }

    @Test
    fun vaultPathRulesRejectsReservedNamesAndTrailingSpacesOrDots() {
        val root = tempFolder.newFolder()
        val rules = VaultPathRules(root, maxPathLength = null)

        fun expectFailure(expected: VaultFileFailure, block: () -> Unit) {
            try {
                block()
                fail("Expected $expected")
            } catch (e: VaultFileException) {
                assertEquals(expected, e.failure)
            }
        }

        for (bad in listOf("CON", "con", "PRN", "AUX", "NUL", "COM1", "LPT9", "aux.txt")) {
            expectFailure(VaultFileFailure.INVALID_NAME) {
                rules.createFolder(FolderPath.Root, bad)
            }
        }

        for (badPath in listOf(
            "CON.md",
            "nested/aux.md",
            "COM1/note.md",
            "folder /note.md",
            "folder./note.md",
            "note.md ",
            "note.md.",
        )) {
            expectFailure(VaultFileFailure.INVALID_PATH) {
                rules.noteFile(NotePath(badPath))
            }
        }
    }

    @Test
    fun safeFilenameNormalizesTrailingSpacesDotsAndReservedDeviceNames() {
        assertEquals("_CON", safeFilename("CON", "Untitled"))
        assertEquals("_aux", safeFilename("aux.md", "Untitled"))
        assertEquals("_LPT1", safeFilename("  LPT1.  ", "Untitled"))
        assertEquals("hello", safeFilename("hello...   ", "Untitled"))

        val truncatedWithTrailingSpace = "a".repeat(71) + " b"
        val sanitized = safeFilename(truncatedWithTrailingSpace, "Untitled")
        assertFalse(hasTrailingSpaceOrDot(sanitized))
        assertEquals("a".repeat(71), sanitized)

        val truncatedWithTrailingDot = "a".repeat(71) + ".b"
        val sanitizedDot = safeFilename(truncatedWithTrailingDot, "Untitled")
        assertFalse(hasTrailingSpaceOrDot(sanitizedDot))
        assertEquals("a".repeat(71), sanitizedDot)
    }

    @Test
    fun vaultPathRulesEnforcesMaxPathLengthGuard() {
        val root = tempFolder.newFolder()
        val rules = VaultPathRules(root, maxPathLength = 240)
        val longRelative = (1..10).joinToString("/") { "segment_${it}_12345678901234567890" } + "/note.md"
        assertTrue(File(root, longRelative).canonicalPath.length > 240)

        try {
            rules.noteFile(NotePath(longRelative))
            fail("Expected INVALID_PATH for path > 240 chars")
        } catch (e: VaultFileException) {
            assertEquals(VaultFileFailure.INVALID_PATH, e.failure)
        }
    }

    @Test
    fun moveAtomicallyWithRetryFallsBackOnAtomicMoveNotSupported() {
        val dir = tempFolder.newFolder()
        val source = File(dir, "src.txt").apply { writeText("hello") }.toPath()
        val target = File(dir, "dst.txt").toPath()
        val seenOptions = mutableListOf<List<CopyOption>>()

        moveAtomicallyWithRetry(
            source = source,
            target = target,
            replaceExisting = true,
            sleeper = {},
            mover = { s, t, opts ->
                seenOptions += opts.toList()
                if (StandardCopyOption.ATOMIC_MOVE in opts) {
                    throw AtomicMoveNotSupportedException(s.toString(), t.toString(), "unsupported")
                }
                Files.move(s, t, *opts)
            },
        )

        assertEquals(2, seenOptions.size)
        assertTrue(StandardCopyOption.ATOMIC_MOVE in seenOptions[0])
        assertTrue(StandardCopyOption.REPLACE_EXISTING in seenOptions[0])
        assertEquals(listOf(StandardCopyOption.REPLACE_EXISTING), seenOptions[1])
        assertFalse(Files.exists(source))
        assertEquals("hello", Files.readString(target))
    }

    @Test
    fun moveAtomicallyWithRetryRetriesOnAccessDeniedWithBoundedBackoff() {
        val dir = tempFolder.newFolder()
        val source = File(dir, "src.txt").apply { writeText("payload") }.toPath()
        val target = File(dir, "dst.txt").toPath()
        val sleeps = mutableListOf<Long>()
        var attempts = 0

        moveAtomicallyWithRetry(
            source = source,
            target = target,
            replaceExisting = true,
            maxAttempts = 5,
            initialDelayMillis = 20L,
            maxTotalDelayMillis = 500L,
            sleeper = { sleeps += it },
            mover = { s, t, opts ->
                attempts++
                if (attempts < 4) {
                    throw AccessDeniedException(s.toString(), t.toString(), "locked by antivirus")
                }
                Files.move(s, t, *opts)
            },
        )

        assertEquals(4, attempts)
        assertEquals(listOf(20L, 40L, 80L), sleeps)
        assertTrue(sleeps.sum() <= 500L)
        assertEquals("payload", Files.readString(target))
    }

    @Test
    fun moveAtomicallyWithRetryThrowsAfterExhaustingAttemptsAndDoesNotRetryFileAlreadyExists() {
        val dir = tempFolder.newFolder()
        val source = File(dir, "src.txt").apply { writeText("data") }.toPath()
        val target = File(dir, "dst.txt").toPath()
        var attempts = 0
        val sleeps = mutableListOf<Long>()

        try {
            moveAtomicallyWithRetry(
                source = source,
                target = target,
                maxAttempts = 4,
                initialDelayMillis = 20L,
                maxTotalDelayMillis = 500L,
                sleeper = { sleeps += it },
                mover = { s, t, _ ->
                    attempts++
                    throw AccessDeniedException(s.toString(), t.toString(), "still locked")
                },
            )
            fail("Expected AccessDeniedException")
        } catch (_: AccessDeniedException) {
            assertEquals(4, attempts)
            assertEquals(listOf(20L, 40L, 80L), sleeps)
        }

        var existsAttempts = 0
        try {
            moveAtomicallyWithRetry(
                source = source,
                target = target,
                replaceExisting = false,
                sleeper = {},
                mover = { s, t, _ ->
                    existsAttempts++
                    throw FileAlreadyExistsException(t.toString())
                },
            )
            fail("Expected FileAlreadyExistsException")
        } catch (_: FileAlreadyExistsException) {
            assertEquals(1, existsAttempts)
        }
    }
}
