package com.example.looma.feature.home

import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSelectionTest {

    private val vaultId = VaultId("test-vault")
    private val noteA = NoteId(vaultId, NotePath("a.md"))
    private val noteB = NoteId(vaultId, NotePath("b.md"))
    private val noteC = NoteId(vaultId, NotePath("c.md"))
    private val noteD = NoteId(vaultId, NotePath("d.md"))
    private val ordered = listOf(noteA, noteB, noteC, noteD)

    @Test
    fun ctrlClickTogglesNotesAndUpdatesAnchor() {
        val s1 = HomeSelection.None.ctrlClickNote(noteA)
        assertEquals(HomeSelection.Notes(setOf(noteA)), s1)
        assertEquals(noteA, (s1 as HomeSelection.Notes).anchor)

        val s2 = s1.ctrlClickNote(noteC)
        assertEquals(HomeSelection.Notes(setOf(noteA, noteC)), s2)
        assertEquals(noteC, (s2 as HomeSelection.Notes).anchor)

        val s3 = s2.ctrlClickNote(noteC)
        assertEquals(HomeSelection.Notes(setOf(noteA)), s3)

        val s4 = s3.ctrlClickNote(noteA)
        assertEquals(HomeSelection.None, s4)
    }

    @Test
    fun shiftClickSelectsForwardAndBackwardRangeFromAnchor() {
        val anchored = HomeSelection.None.ctrlClickNote(noteB)
        val forward = anchored.shiftClickNote(noteD, ordered)
        assertEquals(HomeSelection.Notes(setOf(noteB, noteC, noteD)), forward)
        assertEquals(noteB, (forward as HomeSelection.Notes).anchor)

        val backward = anchored.shiftClickNote(noteA, ordered)
        assertEquals(HomeSelection.Notes(setOf(noteA, noteB)), backward)
        assertEquals(noteB, (backward as HomeSelection.Notes).anchor)
    }

    @Test
    fun shiftClickWithoutPriorSelectionSelectsTargetAlone() {
        val single = HomeSelection.None.shiftClickNote(noteC, ordered)
        assertEquals(HomeSelection.Notes(setOf(noteC)), single)
    }
}
