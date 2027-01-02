package com.example.looma.navigation

import androidx.navigation3.runtime.NavKey
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.NotePath
import com.example.looma.core.model.VaultId
import com.example.looma.feature.note.ui.ActiveNoteLifecycleGuard
import com.example.looma.feature.note.ui.NoteLeave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitPaneNavigationTest {

    @Test
    fun resolveCurrentDestinationKeepsNotesSelectedInSplitPaneAndHidesInCompact() {
        val noteA = LoomaRoute.Note.from(noteId("a.md"))
        val noteB = LoomaRoute.Note.from(noteId("b.md"))

        assertEquals(
            LoomaDestination.Notes,
            resolveCurrentDestination(listOf(LoomaRoute.Home, noteA), isListDetailActive = true),
        )
        assertEquals(
            LoomaDestination.Notes,
            resolveCurrentDestination(listOf(LoomaRoute.Home, noteA, noteB), isListDetailActive = true),
        )
        assertNull(
            resolveCurrentDestination(listOf(LoomaRoute.Home, noteA), isListDetailActive = false),
        )
        assertNull(
            resolveCurrentDestination(listOf(LoomaRoute.VaultSetup), isListDetailActive = false),
        )
        assertEquals(
            LoomaDestination.Settings,
            resolveCurrentDestination(listOf(LoomaRoute.Home, LoomaRoute.About), isListDetailActive = false),
        )
        assertEquals(
            LoomaDestination.Agent,
            resolveCurrentDestination(listOf(LoomaRoute.Home, LoomaRoute.Agent), isListDetailActive = false),
        )
        assertEquals(
            LoomaDestination.Trash,
            resolveCurrentDestination(listOf(LoomaRoute.Home, LoomaRoute.Trash), isListDetailActive = false),
        )
    }

    @Test
    fun replaceTopNotesWithKeepsDepthTwoAcrossTenSelections() {
        val backStack = mutableListOf<NavKey>(LoomaRoute.Home)

        for (index in 1..10) {
            backStack.replaceTopNotesWith(LoomaRoute.Note.from(noteId("note-$index.md")))
            assertEquals(2, backStack.size)
            assertEquals(LoomaRoute.Home, backStack[0])
            assertEquals(noteId("note-$index.md"), (backStack[1] as LoomaRoute.Note).noteId())
        }
    }

    @Test
    fun replaceTopNotesWithReplacesLinkedNoteChainAboveHome() {
        val backStack = mutableListOf<NavKey>(
            LoomaRoute.Home,
            LoomaRoute.Note.from(noteId("a.md")),
            LoomaRoute.Note.from(noteId("b.md")),
        )

        backStack.replaceTopNotesWith(LoomaRoute.Note.from(noteId("c.md")))

        assertEquals(2, backStack.size)
        assertEquals(LoomaRoute.Home, backStack[0])
        assertEquals(noteId("c.md"), (backStack[1] as LoomaRoute.Note).noteId())
    }

    @Test
    fun selectTopLevelDestinationSwitchesCleanlyFromSplitPane() {
        val backStack = mutableListOf<NavKey>(
            LoomaRoute.Home,
            LoomaRoute.Note.from(noteId("a.md")),
        )

        backStack.selectTopLevelDestination(LoomaRoute.Settings)
        assertEquals(listOf<NavKey>(LoomaRoute.Home, LoomaRoute.Settings), backStack)

        backStack.selectTopLevelDestination(LoomaRoute.Home)
        assertEquals(listOf<NavKey>(LoomaRoute.Home), backStack)
    }

    @Test
    fun leaveCoordinatorExecutesImmediatelyWhenNoGuardBound() {
        val coordinator = ActiveNoteLeaveCoordinator()
        var executed = 0

        coordinator.requestNavigation(guard = null) { executed++ }

        assertEquals(1, executed)
        assertFalse(coordinator.hasPendingAction)
    }

    @Test
    fun leaveCoordinatorRunsRequestLeaveAndConsumesOnSyncLeave() {
        val coordinator = ActiveNoteLeaveCoordinator()
        var executed = 0
        var leaveCalls = 0
        val guard = FakeGuard(
            onRequestLeave = {
                leaveCalls++
                leaveState = NoteLeave.Left
                assertTrue(coordinator.consumePendingAction())
            },
        )

        coordinator.requestNavigation(guard) { executed++ }

        assertEquals(1, leaveCalls)
        assertEquals(1, executed)
        assertFalse(coordinator.hasPendingAction)
    }

    @Test
    fun leaveCoordinatorDefersDuringSavingAndUsesLatestTarget() {
        val coordinator = ActiveNoteLeaveCoordinator()
        val executed = mutableListOf<String>()
        var leaveCalls = 0
        val guard = FakeGuard(
            onRequestLeave = {
                leaveCalls++
                leaveState = NoteLeave.Saving
            },
        )

        coordinator.requestNavigation(guard) { executed += "first" }
        coordinator.requestNavigation(guard) { executed += "second" }

        assertEquals(1, leaveCalls)
        assertTrue(executed.isEmpty())
        assertTrue(coordinator.hasPendingAction)

        assertTrue(coordinator.consumePendingAction())
        assertEquals(listOf("second"), executed)
        assertFalse(coordinator.hasPendingAction)
    }

    @Test
    fun leaveCoordinatorBlocksOnConflictCancelsOnDismissAndExecutesOnResolve() {
        val coordinator = ActiveNoteLeaveCoordinator()
        val executed = mutableListOf<String>()
        var leaveCalls = 0
        val guard = FakeGuard(
            onRequestLeave = {
                leaveCalls++
                leaveState = NoteLeave.Blocked
            },
        )

        coordinator.requestNavigation(guard) { executed += "target-1" }
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Blocked)

        assertEquals(1, leaveCalls)
        assertTrue(executed.isEmpty())
        assertTrue(coordinator.hasPendingAction)

        guard.leaveState = NoteLeave.Idle
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Idle)
        assertFalse(coordinator.hasPendingAction)
        assertFalse(coordinator.consumePendingAction())

        coordinator.requestNavigation(guard) { executed += "target-2" }
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Blocked)
        assertEquals(2, leaveCalls)
        assertTrue(coordinator.hasPendingAction)

        guard.leaveState = NoteLeave.Left
        assertTrue(coordinator.consumePendingAction())
        assertEquals(listOf("target-2"), executed)
        assertFalse(coordinator.hasPendingAction)
    }

    @Test
    fun leaveCoordinatorCancelPendingActionPreventsExecutionOnBack() {
        val coordinator = ActiveNoteLeaveCoordinator()
        var executed = 0
        val guard = FakeGuard(
            onRequestLeave = {
                leaveState = NoteLeave.Saving
            },
        )

        coordinator.requestNavigation(guard) { executed++ }
        assertTrue(coordinator.hasPendingAction)

        coordinator.cancelPendingAction()
        assertFalse(coordinator.hasPendingAction)
        assertFalse(coordinator.consumePendingAction())
        assertEquals(0, executed)
    }

    private class FakeGuard(
        private val onRequestLeave: FakeGuard.() -> Unit,
    ) : ActiveNoteLifecycleGuard {
        override var leaveState: NoteLeave = NoteLeave.Idle

        override fun requestLeave() {
            onRequestLeave(this)
        }

        override fun onBackground() = Unit
    }

    private fun noteId(path: String): NoteId = NoteId(VaultId("v1"), NotePath(path))
}
