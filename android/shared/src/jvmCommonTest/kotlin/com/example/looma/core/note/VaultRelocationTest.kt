package com.example.looma.core.note

import com.example.looma.core.index.buildIndexedNote
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import com.example.looma.core.vault.VaultProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultRelocationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newVault(): Pair<File, Vault> {
        val root = tempFolder.newFolder()
        return root to Vault(VaultId("v1"), root.absolutePath)
    }

    private fun writeFile(root: File, relative: String, content: String): File =
        File(root, relative).apply {
            parentFile.mkdirs()
            writeText(content)
        }

    @Test
    fun renameAndMoveNotesRelinkWikiMarkdownAndImagesWhilePreservingCode() {
        val (root, vault) = newVault()
        writeFile(root, "assets/pic.png", "png")
        writeFile(root, "target.md", "# Target\n![](assets/pic.png)")
        val ref = writeFile(
            root,
            "ref.md",
            """
            See [[target]] and [link](target.md#sec).
            ```
            [[target]]
            ```
            """.trimIndent(),
        )

        val relocation = VaultRelocation(vault)
        val renamed = relocation.renameNote(NoteId(vault.id, NotePath("target.md")), "renamed")
        assertEquals(NotePath("renamed.md"), renamed.path)
        assertTrue(renamed.linksUpdated >= 2)
        val refAfterRename = ref.readText()
        assertTrue(refAfterRename.contains("[[renamed]]"))
        assertTrue(refAfterRename.contains("[link](renamed.md#sec)"))
        assertTrue(refAfterRename.contains("```\n[[target]]\n```"))

        val moved = relocation.moveNote(NoteId(vault.id, NotePath("renamed.md")), FolderPath("sub"))
        assertEquals(NotePath("sub/renamed.md"), moved.path)
        assertTrue(File(root, "sub/renamed.md").readText().contains("../assets/pic.png"))
        assertTrue(ref.readText().contains("[link](sub/renamed.md#sec)"))
    }

    @Test
    fun batchMoveAndRestoreLocationsWork() {
        val (root, vault) = newVault()
        writeFile(root, "a.md", "A")
        writeFile(root, "b.md", "B")
        val idA = NoteId(vault.id, NotePath("a.md"))
        val idB = NoteId(vault.id, NotePath("b.md"))

        val relocation = VaultRelocation(vault)
        val moved = relocation.moveNotes(listOf(idA, idB), FolderPath("box"))
        assertEquals(NotePath("box/a.md"), moved.path[idA])
        assertEquals(NotePath("box/b.md"), moved.path[idB])
        assertTrue(File(root, "box/a.md").isFile)
        assertTrue(File(root, "box/b.md").isFile)

        val restored = relocation.restoreLocations(
            mapOf(
                NoteId(vault.id, NotePath("box/a.md")) to NotePath("a.md"),
                NoteId(vault.id, NotePath("box/b.md")) to NotePath("b.md"),
            ),
        )
        assertEquals(2, restored.path)
        assertTrue(File(root, "a.md").isFile)
        assertTrue(File(root, "b.md").isFile)
    }

    @Test
    fun walRecoversFromCrashAtEveryStage() {
        val stages = listOf("intent", "move", "replace", "complete")
        for (stage in stages) {
            val (root, vault) = newVault()
            writeFile(root, "old.md", "# Old")
            val ref = writeFile(root, "ref.md", "Link [[old]]")

            val crashing = VaultRelocation(vault).apply {
                afterIo = { point ->
                    if (point == stage) throw IOException("simulated crash at $stage")
                }
            }
            try {
                crashing.renameNote(NoteId(vault.id, NotePath("old.md")), "new")
                fail("Expected RelocationStalledException at stage $stage")
            } catch (_: RelocationStalledException) {
            }

            val report = VaultRelocation(vault).recoverPending()
            assertNull("Stage $stage should recover cleanly", report.stalled)
            assertFalse(File(root, "old.md").exists())
            assertTrue(File(root, "new.md").isFile)
            assertEquals("Link [[new]]", ref.readText())
        }
    }

    @Test
    fun stalledRelocationCanBeAbandoned() {
        val (root, vault) = newVault()
        writeFile(root, "old.md", "# Old")
        writeFile(root, "ref.md", "Link [[old]]")

        val crashing = VaultRelocation(vault).apply {
            afterIo = { point ->
                if (point == "intent") throw IOException("crash after intent")
            }
        }
        val stalled = try {
            crashing.renameNote(NoteId(vault.id, NotePath("old.md")), "new")
            fail("Expected RelocationStalledException")
            error("unreachable")
        } catch (e: RelocationStalledException) {
            e.stalled
        }

        File(root, "old.md").writeText("tampered externally")
        val report = VaultRelocation(vault).recoverPending()
        assertNotNull(report.stalled)
        assertEquals(stalled.journalId, report.stalled?.journalId)

        VaultRelocation(vault).abandon(stalled.journalId)
        assertTrue(File(root, ".looma/abandoned-operations/${stalled.journalId}").isDirectory)
        assertNull(VaultRelocation(vault).recoverPending().stalled)
    }

    @Test
    fun caseOnlyRenameCompletesCleanly() {
        val (root, vault) = newVault()
        writeFile(root, "alpha.md", "# Alpha")
        val result = VaultRelocation(vault).renameNote(NoteId(vault.id, NotePath("alpha.md")), "Alpha")
        assertEquals(NotePath("Alpha.md"), result.path)
        assertTrue(root.list().orEmpty().contains("Alpha.md"))
    }

    @Test
    fun folderMoveWithMalformedPercentInImageLinkDoesNotCrash() {
        val (root, vault) = newVault()
        writeFile(root, "dir/100%real.png", "png")
        writeFile(root, "dir/note.md", "![pic](100%real.png)")

        val result = VaultRelocation(vault).renameFolder(FolderPath("dir"), "dir2")
        assertEquals(FolderPath("dir2"), result.path)
        assertTrue(File(root, "dir2/note.md").isFile)
    }

    @Test
    fun folderMoveWithLinkHintsStillRewritesImageLinks() {
        val (root, vault) = newVault()
        writeFile(root, "media/pic.png", "png")
        val refFile = writeFile(root, "ref.md", "![remote](https://example.com/a.png)\n![local](media/pic.png)")
        val indexed = buildIndexedNote(
            vault = vault,
            path = NotePath("ref.md"),
            text = refFile.readText(),
            fingerprint = refFile.fingerprint(),
        )
        val hints = mapOf(
            NotePath("ref.md") to LinkHint(
                fingerprint = indexed.fingerprint,
                links = indexed.links,
                hasCover = indexed.coverPath != null,
            ),
        )

        val moved = VaultRelocation(vault, linkHints = hints).renameFolder(FolderPath("media"), "media2")
        assertEquals(FolderPath("media2"), moved.path)
        assertTrue(refFile.readText().contains("media2/pic.png"))
    }

    @Test
    fun inProcessRelocationHashesMovedFilesOnceAndSkipsJournalRehash() {
        val (root, vault) = newVault()
        writeFile(root, "proj/note1.md", "# Note 1")
        writeFile(root, "proj/note2.md", "# Note 2")
        writeFile(root, "proj/sub/note3.md", "# Note 3")
        File(root, "proj/assets/img1.png").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(16 * 1024) { it.toByte() })
        }
        File(root, "proj/assets/img2.png").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(16 * 1024) { (it * 3).toByte() })
        }
        val ref1 = writeFile(root, "ref1.md", "See [[proj/note1]] and [n2](proj/note2.md)")
        val ref2 = writeFile(root, "ref2.md", "![img](proj/assets/img1.png)")

        val hashesByPath = mutableMapOf<String, Int>()
        val relocation = VaultRelocation(vault).apply {
            onFileHash = { path -> hashesByPath[path] = (hashesByPath[path] ?: 0) + 1 }
        }

        val moved = relocation.renameFolder(FolderPath("proj"), "proj-renamed")
        assertEquals(FolderPath("proj-renamed"), moved.path)
        assertTrue(ref1.readText().contains("proj-renamed/note2.md"))
        assertTrue(ref2.readText().contains("proj-renamed/assets/img1.png"))

        val movedFiles = listOf(
            "proj/note1.md",
            "proj/note2.md",
            "proj/sub/note3.md",
            "proj/assets/img1.png",
            "proj/assets/img2.png",
        )
        for (path in movedFiles) {
            assertEquals("Expected $path to be hashed once", 1, hashesByPath[path])
        }
        assertTrue((hashesByPath["ref1.md"] ?: 0) <= 1)
        assertTrue((hashesByPath["ref2.md"] ?: 0) <= 1)
        assertTrue(hashesByPath.keys.none { it.startsWith(".looma/operations/") })
    }

    @Test
    fun noteStoreRelocationRunsRecoverPendingOnlyOnce() = runBlocking {
        val (root, vault) = newVault()
        writeFile(root, "dir/a.md", "# A")
        writeFile(root, "dir/b.md", "# B")
        writeFile(root, "standalone.md", "# Standalone")
        writeFile(root, "dest/.keep", "")
        val store = NoteStore(
            vaults = object : VaultProvider {
                override suspend fun requireCurrentVault(): Vault = vault
            },
            index = object : NoteIndexPort {
                override suspend fun apply(change: NoteChange) = Unit
                override suspend fun linkHints(vaultId: VaultId): Map<NotePath, LinkHint> = emptyMap()
            },
        )

        var recoverCalls = 0
        VaultRelocation.onRecoverPending = { recoverCalls++ }
        try {
            recoverCalls = 0
            store.renameFolder(FolderPath("dir"), "dir2")
            assertEquals(1, recoverCalls)

            recoverCalls = 0
            store.moveFolder(FolderPath("dir2"), FolderPath("dest"))
            assertEquals(1, recoverCalls)

            recoverCalls = 0
            store.renameNote(NoteId(vault.id, NotePath("standalone.md")), "renamed")
            assertEquals(1, recoverCalls)

            recoverCalls = 0
            store.moveNote(NoteId(vault.id, NotePath("renamed.md")), FolderPath("dest"))
            assertEquals(1, recoverCalls)

            recoverCalls = 0
            store.moveNotes(listOf(NoteId(vault.id, NotePath("dest/renamed.md"))), FolderPath.Root)
            assertEquals(1, recoverCalls)

            recoverCalls = 0
            store.restoreLocations(mapOf(NoteId(vault.id, NotePath("renamed.md")) to NotePath("dest/renamed.md")))
            assertEquals(1, recoverCalls)
        } finally {
            VaultRelocation.onRecoverPending = null
        }
    }

    @Test
    fun inProcessReferrerTamperingStallsWithoutOverwriting() {
        val (root, vault) = newVault()
        writeFile(root, "old.md", "# Old")
        val ref = writeFile(root, "ref.md", "Link [[old]]")

        val relocation = VaultRelocation(vault).apply {
            afterIo = { point ->
                if (point == "move") {
                    ref.writeText("externally modified")
                }
            }
        }
        try {
            relocation.renameNote(NoteId(vault.id, NotePath("old.md")), "new")
            fail("Expected RelocationStalledException when referrer changed before replace")
        } catch (_: RelocationStalledException) {
        }
        assertEquals("externally modified", ref.readText())
    }

    @Test
    fun folderRelocationBenchmarkShowsReducedHashingAndLatency() {
        fun populateVault(root: File) {
            for (i in 0 until 40) {
                writeFile(root, "bundle/sub${i % 4}/note-$i.md", "# Note $i\nBody content for note $i.")
            }
            val payload = ByteArray(128 * 1024) { it.toByte() }
            for (i in 0 until 15) {
                File(root, "bundle/media/blob-$i.png").apply {
                    parentFile?.mkdirs()
                    writeBytes(payload)
                }
            }
            for (i in 0 until 10) {
                writeFile(
                    root,
                    "refs/ref-$i.md",
                    "See [n](../bundle/sub${i % 4}/note-$i.md) and ![b](../bundle/media/blob-$i.png)",
                )
            }
        }

        val (rootWarm, vaultWarm) = newVault()
        writeFile(rootWarm, "warm/a.md", "# Warm")
        VaultRelocation(vaultWarm).renameFolder(FolderPath("warm"), "warm-moved")

        val (rootFast, vaultFast) = newVault()
        populateVault(rootFast)
        var fastHashes = 0
        val fastStart = System.nanoTime()
        VaultRelocation(vaultFast).apply {
            onFileHash = { fastHashes++ }
        }.renameFolder(FolderPath("bundle"), "bundle-moved")
        val fastElapsedMs = (System.nanoTime() - fastStart) / 1_000_000.0

        val (rootCold, vaultCold) = newVault()
        populateVault(rootCold)
        var coldHashes = 0
        val coldStart = System.nanoTime()
        try {
            VaultRelocation(vaultCold).apply {
                onFileHash = { coldHashes++ }
                afterIo = { point -> if (point == "intent") throw IOException("simulated crash") }
            }.renameFolder(FolderPath("bundle"), "bundle-moved")
            fail("Expected RelocationStalledException")
        } catch (_: RelocationStalledException) {
        }
        val report = VaultRelocation(vaultCold).apply {
            onFileHash = { coldHashes++ }
        }.recoverPending()
        val coldElapsedMs = (System.nanoTime() - coldStart) / 1_000_000.0

        assertNull(report.stalled)
        assertTrue(File(rootFast, "bundle-moved/media/blob-0.png").isFile)
        assertTrue(File(rootCold, "bundle-moved/media/blob-0.png").isFile)
        assertEquals(
            File(rootFast, "refs/ref-0.md").readText(),
            File(rootCold, "refs/ref-0.md").readText(),
        )
        assertTrue(
            "Expected in-process hashes ($fastHashes) to be much lower than full replay ($coldHashes)",
            fastHashes * 4 < coldHashes,
        )
        println(
            "VaultRelocation benchmark: inProcess=$fastHashes hashes (${"%.2f".format(fastElapsedMs)} ms), " +
                "coldReplay=$coldHashes hashes (${"%.2f".format(coldElapsedMs)} ms)",
        )
    }
}
