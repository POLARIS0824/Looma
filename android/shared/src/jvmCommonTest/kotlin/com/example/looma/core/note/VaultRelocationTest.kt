package com.example.looma.core.note

import com.example.looma.core.index.buildIndexedNote
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultId
import java.io.File
import java.io.IOException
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
}
