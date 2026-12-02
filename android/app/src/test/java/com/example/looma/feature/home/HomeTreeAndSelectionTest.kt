package com.example.looma.feature.home

import com.example.looma.core.index.NoteEntry
import com.example.looma.core.index.NoteListing
import com.example.looma.core.index.NoteSort
import com.example.looma.core.model.FolderPath
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.Vault
import com.example.looma.core.model.VaultFolder
import com.example.looma.core.model.VaultId
import com.example.looma.core.note.NoteProperties
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HomeTreeAndSelectionTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val vault = Vault(VaultId("v1"), "/storage/emulated/0/Vault")

    private fun entry(path: String, title: String, epochSeconds: Long): NoteEntry = NoteEntry(
        id = NoteId(vault.id, NotePath(path)),
        title = title,
        modifiedAt = Instant.ofEpochSecond(epochSeconds),
        tags = emptySet(),
        coverPath = null,
        markdownSnippet = "snippet:$title",
    )

    private fun listing(
        items: List<NoteEntry>,
        folders: List<VaultFolder> = emptyList(),
    ): NoteListing = NoteListing(
        vault = vault,
        items = items,
        folders = folders,
        unreadableCount = 0,
        complete = true,
        version = 1L,
    )

    @Test
    fun homeTreeSynthesizesImplicitFoldersBuildsCrumbsAndCapsRecents() {
        val entries = (1..12).map { index ->
            val path = if (index == 12) "work/2026/latest.md" else "note-$index.md"
            entry(path, "Note $index", index.toLong() * 10)
        }
        val explicitEmpty = VaultFolder(vault.id, FolderPath("archive"))
        val tree = HomeTree.build(listing(items = entries, folders = listOf(explicitEmpty)))

        assertTrue(tree.contains(FolderPath.Root))
        assertTrue(tree.contains(FolderPath("archive")))
        assertTrue(tree.contains(FolderPath("work")))
        assertTrue(tree.contains(FolderPath("work/2026")))
        assertFalse(tree.contains(FolderPath("missing")))

        val root = tree.files(FolderPath.Root, NoteSort.LAST_MODIFIED)
        assertTrue(root.isAtRoot)
        assertTrue(root.crumbs.isEmpty())
        assertEquals(RECENT_LIMIT, root.recents.size)
        assertEquals("work/2026/latest.md", root.recents.first().id.path.relativePath)
        assertEquals(listOf("archive", "work"), root.folders.map { it.name })
        assertEquals(11, root.notes.size)

        val nested = tree.files(FolderPath("work/2026"), NoteSort.TITLE)
        assertFalse(nested.isAtRoot)
        assertTrue(nested.recents.isEmpty())
        assertEquals(
            listOf(
                HomeCrumb(FolderPath.Root, null),
                HomeCrumb(FolderPath("work"), "work"),
                HomeCrumb(FolderPath("work/2026"), "2026"),
            ),
            nested.crumbs,
        )
        assertEquals(listOf("work/2026/latest.md"), nested.notes.map { it.id.path.relativePath })

        val fallback = tree.files(FolderPath("non-existent"), NoteSort.LAST_MODIFIED)
        assertEquals(FolderPath.Root, fallback.path)
    }

    @Test
    fun homeTreeDeduplicatesFoldersIsolatesDirectChildrenAndKeepsRecentsSortedByLastModified() {
        val entries = listOf(
            entry("zulu.md", "Zulu", 300),
            entry("alpha.md", "Alpha", 100),
            entry("work/direct.md", "Direct", 200),
            entry("work/2026/nested.md", "Nested", 400),
        )
        val explicitFolders = listOf(
            VaultFolder(vault.id, FolderPath("work")),
            VaultFolder(vault.id, FolderPath("work")),
            VaultFolder(vault.id, FolderPath("work/2026")),
        )
        val tree = HomeTree.build(listing(items = entries, folders = explicitFolders))

        val rootByTitle = tree.files(FolderPath.Root, NoteSort.TITLE)
        assertEquals(listOf("work"), rootByTitle.folders.map { it.path.relativePath })
        assertEquals(listOf("alpha.md", "zulu.md"), rootByTitle.notes.map { it.id.path.relativePath })
        assertEquals(
            listOf("work/2026/nested.md", "zulu.md", "work/direct.md", "alpha.md"),
            rootByTitle.recents.map { it.id.path.relativePath },
        )

        val workByTitle = tree.files(FolderPath("work"), NoteSort.TITLE)
        assertEquals(listOf("work/2026"), workByTitle.folders.map { it.path.relativePath })
        assertEquals(listOf("work/direct.md"), workByTitle.notes.map { it.id.path.relativePath })
        assertTrue(workByTitle.recents.isEmpty())
    }

    @Test
    fun selectionRulesEnforceNoteAndFolderMutualExclusionAndKeepAlive() {
        val noteA = NoteId(vault.id, NotePath("a.md"))
        val noteB = NoteId(vault.id, NotePath("b.md"))
        val folder1 = VaultFolder(vault.id, FolderPath("f1"))
        val folder2 = VaultFolder(vault.id, FolderPath("f2"))

        assertNull(HomeSelection.None.tapNote(noteA))
        assertNull(HomeSelection.None.tapFolder(folder1))

        val selectedA = HomeSelection.None.longPressNote(noteA)
        assertEquals(HomeSelection.Notes(setOf(noteA)), selectedA)

        val selectedAB = selectedA.tapNote(noteB)
        assertEquals(HomeSelection.Notes(setOf(noteA, noteB)), selectedAB)

        val backToA = selectedAB!!.tapNote(noteB)
        assertEquals(HomeSelection.Notes(setOf(noteA)), backToA)

        val backToNone = backToA!!.tapNote(noteA)
        assertEquals(HomeSelection.None, backToNone)

        val switchedToFolder = selectedAB.tapFolder(folder1)
        assertEquals(HomeSelection.Folder(folder1), switchedToFolder)

        val switchedFolder2 = switchedToFolder!!.tapFolder(folder2)
        assertEquals(HomeSelection.Folder(folder2), switchedFolder2)

        val deselectedFolder = switchedFolder2!!.tapFolder(folder2)
        assertEquals(HomeSelection.None, deselectedFolder)

        val switchedBackToNote = HomeSelection.Folder(folder1).tapNote(noteA)
        assertEquals(HomeSelection.Notes(setOf(noteA)), switchedBackToNote)

        val longPressedFromFolder = HomeSelection.Folder(folder1).longPressNote(noteA)
        assertEquals(HomeSelection.Notes(setOf(noteA)), longPressedFromFolder)

        val longPressedSecondNote = HomeSelection.Notes(setOf(noteA)).longPressNote(noteB)
        assertEquals(HomeSelection.Notes(setOf(noteA, noteB)), longPressedSecondNote)

        val tree = HomeTree.build(
            listing(
                items = listOf(entry("a.md", "A", 1)),
                folders = listOf(folder1),
            ),
        )
        assertEquals(
            HomeSelection.Notes(setOf(noteA)),
            HomeSelection.Notes(setOf(noteA, noteB)).keepAlive(tree),
        )
        assertEquals(
            HomeSelection.None,
            HomeSelection.Notes(setOf(noteB)).keepAlive(tree),
        )
        assertEquals(
            HomeSelection.Folder(folder1),
            HomeSelection.Folder(folder1).keepAlive(tree),
        )
        assertEquals(
            HomeSelection.None,
            HomeSelection.Folder(folder2).keepAlive(tree),
        )
    }

    @Test
    fun finishPropertiesAndApplyDialogErrorIgnoreStaleRequests() {
        val noteA = entry("a.md", "A", 10)
        val noteB = entry("b.md", "B", 20)
        val req1 = HomeFileDialog.LoadingProperties(noteA.id)
        val req2 = HomeFileDialog.LoadingProperties(noteA.id)
        val props = NoteProperties(
            path = noteA.id.path,
            sizeBytes = 42,
            modifiedAt = Instant.ofEpochSecond(10),
            words = 5,
            characters = 20,
            checkboxesDone = 1,
            checkboxesTotal = 2,
        )

        val activeState = HomeUiState(
            vault = vault,
            selection = HomeSelection.Notes(setOf(noteA.id)),
            selectedNotes = listOf(noteA),
            dialog = req2,
        )
        assertEquals(activeState, activeState.finishProperties(req1, props))

        val loaded = activeState.finishProperties(req2, props)
        assertEquals(HomeFileDialog.Properties(props), loaded.dialog)

        val failed = activeState.finishProperties(req2, null, messageGeneration = 7L)
        assertNull(failed.dialog)
        assertEquals(HomeMessage(HomeNotice.ActionFailed, generation = 7L), failed.message)

        val selectionChanged = activeState.copy(
            selection = HomeSelection.Notes(setOf(noteB.id)),
            selectedNotes = listOf(noteB),
        )
        val dismissed = selectionChanged.finishProperties(req2, props)
        assertNull(dismissed.dialog)
        assertNull(dismissed.message)

        val renameDialog = HomeFileDialog.Rename(noteA.id, "a", id = 3L)
        val dismissedDialogState = activeState.copy(dialog = null)
        assertEquals(dismissedDialogState, dismissedDialogState.finishProperties(req2, props))
        assertEquals(dismissedDialogState, dismissedDialogState.finishProperties(req2, null, messageGeneration = 8L))

        val replacedDialogState = activeState.copy(dialog = renameDialog)
        assertEquals(replacedDialogState, replacedDialogState.finishProperties(req2, props))
        assertEquals(replacedDialogState, replacedDialogState.finishProperties(req2, null, messageGeneration = 8L))

        val dialogState = HomeUiState(dialog = renameDialog)
        assertEquals(dialogState, dialogState.applyDialogError(dialogId = 99L, error = HomeFileError.NAME_TAKEN))
        assertEquals(
            renameDialog.copy(error = HomeFileError.NAME_TAKEN),
            dialogState.applyDialogError(dialogId = 3L, error = HomeFileError.NAME_TAKEN).dialog,
        )
    }

    @Test
    fun folderPathWithinValidatesVaultBoundaryAndRejectsHiddenAndSiblingDirs() {
        val root = tempFolder.newFolder("vault")
        val child = File(root, "projects/2026").apply { mkdirs() }
        val hidden = File(root, ".looma/trash").apply { mkdirs() }
        val siblingWithSamePrefix = tempFolder.newFolder("vault-other")

        assertEquals(FolderPath.Root, root.folderPathWithin(root.absolutePath))
        assertEquals(FolderPath("projects/2026"), child.folderPathWithin(root.absolutePath))
        assertNull(hidden.folderPathWithin(root.absolutePath))
        assertNull(siblingWithSamePrefix.folderPathWithin(root.absolutePath))
    }
}
