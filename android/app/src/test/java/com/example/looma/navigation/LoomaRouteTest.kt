package com.example.looma.navigation

import androidx.navigation3.runtime.NavKey
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.model.VaultId
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoomaRouteTest {

    private val vaultA = VaultId("vault-a")
    private val vaultB = VaultId("vault-b")

    @Test
    fun noteRouteGeneratesDistinctNonBlankDefaultVisitIds() {
        val first = LoomaRoute.Note(vaultId = vaultA.value, relativePath = "a.md")
        val second = LoomaRoute.Note(vaultId = vaultA.value, relativePath = "a.md")

        assertTrue(first.visitId.isNotBlank())
        assertTrue(second.visitId.isNotBlank())
        assertNotEquals(first.visitId, second.visitId)
        assertFalse(first.isNew)
        assertNull(first.passage)
    }

    @Test
    fun noteRouteSupportsSerializableRoundTripWithAndWithoutPassage() {
        val withPassage = LoomaRoute.Note(
            vaultId = vaultA.value,
            relativePath = "folder/note.md",
            isNew = true,
            visitId = "visit-ser-1",
            passage = PassageAnchor(revision = "rev-1", start = 10, end = 25),
        )
        val withoutPassage = LoomaRoute.Note(
            vaultId = vaultB.value,
            relativePath = "plain.md",
            isNew = false,
            visitId = "visit-ser-2",
            passage = null,
        )

        val encodedWith = Json.encodeToString(LoomaRoute.Note.serializer(), withPassage)
        val decodedWith = Json.decodeFromString(LoomaRoute.Note.serializer(), encodedWith)
        assertEquals(withPassage, decodedWith)

        val encodedWithout = Json.encodeToString(LoomaRoute.Note.serializer(), withoutPassage)
        val decodedWithout = Json.decodeFromString(LoomaRoute.Note.serializer(), encodedWithout)
        assertEquals(withoutPassage, decodedWithout)
    }

    @Test
    fun retargetNoteVisitsUpdatesAllMatchingVisitsPreservingVisitMetadata() {
        val anchor = PassageAnchor(revision = "rev-1", start = 12, end = 48)
        val firstVisit = LoomaRoute.Note(
            vaultId = vaultA.value,
            relativePath = "old/Note.md",
            isNew = true,
            visitId = "visit-1",
            passage = anchor,
        )
        val otherNote = LoomaRoute.Note(
            vaultId = vaultA.value,
            relativePath = "old/Other.md",
            isNew = false,
            visitId = "visit-2",
            passage = null,
        )
        val otherVault = LoomaRoute.Note(
            vaultId = vaultB.value,
            relativePath = "old/Note.md",
            isNew = false,
            visitId = "visit-3",
            passage = null,
        )
        val secondVisit = LoomaRoute.Note(
            vaultId = vaultA.value,
            relativePath = "old/Note.md",
            isNew = false,
            visitId = "visit-4",
            passage = null,
        )
        val stack = mutableListOf<NavKey>(
            LoomaRoute.Home,
            firstVisit,
            otherNote,
            otherVault,
            LoomaRoute.Trash,
            secondVisit,
        )

        stack.retargetNoteVisits(
            from = NoteId(vaultA, NotePath("old/Note.md")),
            to = NoteId(vaultA, NotePath("new/Renamed.md")),
        )

        assertEquals(
            listOf<NavKey>(
                LoomaRoute.Home,
                LoomaRoute.Note(
                    vaultId = vaultA.value,
                    relativePath = "new/Renamed.md",
                    isNew = true,
                    visitId = "visit-1",
                    passage = anchor,
                ),
                otherNote,
                otherVault,
                LoomaRoute.Trash,
                LoomaRoute.Note(
                    vaultId = vaultA.value,
                    relativePath = "new/Renamed.md",
                    isNew = false,
                    visitId = "visit-4",
                    passage = null,
                ),
            ),
            stack,
        )
    }

    @Test
    fun retargetNoteVisitsLeavesStackUnchangedWhenNoVisitMatches() {
        val existing = LoomaRoute.Note(
            vaultId = vaultA.value,
            relativePath = "keep.md",
            visitId = "visit-keep",
        )
        val stack = mutableListOf<NavKey>(LoomaRoute.VaultSetup, LoomaRoute.Home, existing)
        val snapshot = stack.toList()

        stack.retargetNoteVisits(
            from = NoteId(vaultA, NotePath("missing.md")),
            to = NoteId(vaultA, NotePath("moved.md")),
        )

        assertEquals(snapshot, stack)
    }

    @Test
    fun retargetNoteVisitsHandlesEmptyBackstackAndSelfRetarget() {
        val emptyStack = mutableListOf<NavKey>()
        emptyStack.retargetNoteVisits(
            from = NoteId(vaultA, NotePath("a.md")),
            to = NoteId(vaultA, NotePath("b.md")),
        )
        assertTrue(emptyStack.isEmpty())

        val visit = LoomaRoute.Note(
            vaultId = vaultA.value,
            relativePath = "same.md",
            isNew = true,
            visitId = "visit-same",
            passage = PassageAnchor(revision = "rev-1", start = 0, end = 5),
        )
        val stack = mutableListOf<NavKey>(LoomaRoute.Home, visit)
        val snapshot = stack.toList()

        stack.retargetNoteVisits(
            from = NoteId(vaultA, NotePath("same.md")),
            to = NoteId(vaultA, NotePath("same.md")),
        )

        assertEquals(snapshot, stack)
    }
}
