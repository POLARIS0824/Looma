package com.example.looma.desktop

import com.example.looma.feature.note.ui.ActiveNoteLifecycleGuard
import com.example.looma.feature.note.ui.NoteLeave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopQuitCoordinatorTest {

    private class FakeActiveNoteGuard(
        override var leaveState: NoteLeave = NoteLeave.Idle,
        private val onRequestLeave: (FakeActiveNoteGuard) -> Unit = {},
    ) : ActiveNoteLifecycleGuard {
        var requestLeaveCount: Int = 0
            private set
        var onBackgroundCount: Int = 0
            private set

        override fun requestLeave() {
            requestLeaveCount++
            onRequestLeave(this)
        }

        override fun onBackground() {
            onBackgroundCount++
        }
    }

    @Test
    fun requestQuitCompletesImmediatelyWhenNoActiveNoteIsOpen() {
        var shutdownCount = 0
        var restoreCount = 0
        val coordinator = DesktopQuitCoordinator(
            activeNoteGuard = { null },
            restoreWindow = { restoreCount++ },
            completeShutdown = { shutdownCount++ },
        )

        coordinator.requestQuit()
        coordinator.requestQuit()

        assertEquals(1, shutdownCount)
        assertEquals(0, restoreCount)
        assertFalse(coordinator.isQuitPending)
    }

    @Test
    fun requestQuitWaitsForSavingThenCompletesOnLeftAndSuppressesDuplicateRequests() {
        var shutdownCount = 0
        var restoreCount = 0
        val guard = FakeActiveNoteGuard(
            onRequestLeave = { it.leaveState = NoteLeave.Saving },
        )
        val coordinator = DesktopQuitCoordinator(
            activeNoteGuard = { guard },
            restoreWindow = { restoreCount++ },
            completeShutdown = { shutdownCount++ },
        )

        coordinator.requestQuit()
        coordinator.requestQuit()
        coordinator.requestQuit()

        assertEquals(1, guard.requestLeaveCount)
        assertEquals(0, shutdownCount)
        assertEquals(0, restoreCount)
        assertTrue(coordinator.isQuitPending)

        guard.leaveState = NoteLeave.Left
        assertTrue(coordinator.onActiveNoteLeft())
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Left)

        assertEquals(1, shutdownCount)
        assertFalse(coordinator.isQuitPending)
    }

    @Test
    fun requestQuitOnCleanNoteCompletesImmediatelyViaOnActiveNoteLeft() {
        var shutdownCount = 0
        lateinit var coordinator: DesktopQuitCoordinator
        val guard = FakeActiveNoteGuard(
            onRequestLeave = {
                it.leaveState = NoteLeave.Left
                assertTrue(coordinator.onActiveNoteLeft())
            },
        )
        coordinator = DesktopQuitCoordinator(
            activeNoteGuard = { guard },
            restoreWindow = {},
            completeShutdown = { shutdownCount++ },
        )

        coordinator.requestQuit()

        assertEquals(1, guard.requestLeaveCount)
        assertEquals(1, shutdownCount)
        assertFalse(coordinator.isQuitPending)
    }

    @Test
    fun blockedQuitRestoresWindowAndCompletesWhenNoteLeavesAfterRetryOverwriteOrDiscard() {
        var shutdownCount = 0
        var restoreCount = 0
        val guard = FakeActiveNoteGuard(
            onRequestLeave = { it.leaveState = NoteLeave.Saving },
        )
        val coordinator = DesktopQuitCoordinator(
            activeNoteGuard = { guard },
            restoreWindow = { restoreCount++ },
            completeShutdown = { shutdownCount++ },
        )

        coordinator.requestQuit()
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Saving)
        guard.leaveState = NoteLeave.Blocked
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Blocked)

        assertEquals(0, shutdownCount)
        assertEquals(1, restoreCount)
        assertTrue(coordinator.isQuitPending)

        guard.leaveState = NoteLeave.Saving
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Saving)
        coordinator.requestQuit()
        assertEquals(1, guard.requestLeaveCount)
        assertEquals(0, shutdownCount)

        guard.leaveState = NoteLeave.Left
        assertTrue(coordinator.onActiveNoteLeft())

        assertEquals(1, shutdownCount)
        assertFalse(coordinator.isQuitPending)
    }

    @Test
    fun dismissingBlockedLeaveDialogCancelsPendingQuitSoLaterBackDoesNotQuit() {
        var shutdownCount = 0
        var restoreCount = 0
        val guard = FakeActiveNoteGuard(
            onRequestLeave = { it.leaveState = NoteLeave.Saving },
        )
        val coordinator = DesktopQuitCoordinator(
            activeNoteGuard = { guard },
            restoreWindow = { restoreCount++ },
            completeShutdown = { shutdownCount++ },
        )

        coordinator.requestQuit()
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Saving)
        guard.leaveState = NoteLeave.Blocked
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Blocked)

        assertEquals(1, restoreCount)
        assertTrue(coordinator.isQuitPending)

        guard.leaveState = NoteLeave.Idle
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Idle)

        assertFalse(coordinator.isQuitPending)
        assertEquals(0, shutdownCount)

        guard.leaveState = NoteLeave.Left
        assertFalse(coordinator.onActiveNoteLeft())
        assertEquals(0, shutdownCount)
    }

    @Test
    fun requestQuitWhileAlreadyBlockedRestoresWindowAndKeepsPendingQuit() {
        var shutdownCount = 0
        var restoreCount = 0
        val guard = FakeActiveNoteGuard(leaveState = NoteLeave.Blocked)
        val coordinator = DesktopQuitCoordinator(
            activeNoteGuard = { guard },
            restoreWindow = { restoreCount++ },
            completeShutdown = { shutdownCount++ },
        )

        coordinator.requestQuit()

        assertEquals(0, guard.requestLeaveCount)
        assertEquals(1, restoreCount)
        assertEquals(0, shutdownCount)
        assertTrue(coordinator.isQuitPending)

        guard.leaveState = NoteLeave.Left
        assertTrue(coordinator.onActiveNoteLeft())
        assertEquals(1, shutdownCount)
    }

    @Test
    fun titleRejectionReturningToIdleFromSavingCancelsPendingQuitAndRestoresWindow() {
        var shutdownCount = 0
        var restoreCount = 0
        val guard = FakeActiveNoteGuard(
            onRequestLeave = { it.leaveState = NoteLeave.Saving },
        )
        val coordinator = DesktopQuitCoordinator(
            activeNoteGuard = { guard },
            restoreWindow = { restoreCount++ },
            completeShutdown = { shutdownCount++ },
        )

        coordinator.requestQuit()
        guard.leaveState = NoteLeave.Idle
        coordinator.onActiveNoteLeaveStateChanged(NoteLeave.Idle)

        assertFalse(coordinator.isQuitPending)
        assertEquals(0, shutdownCount)
        assertEquals(1, restoreCount)
    }

    @Test
    fun requestQuitWhileBackSaveInProgressQueuesPendingQuitWithoutDuplicateRequestLeave() {
        var shutdownCount = 0
        val guard = FakeActiveNoteGuard(leaveState = NoteLeave.Saving)
        val coordinator = DesktopQuitCoordinator(
            activeNoteGuard = { guard },
            restoreWindow = {},
            completeShutdown = { shutdownCount++ },
        )

        coordinator.requestQuit()

        assertEquals(0, guard.requestLeaveCount)
        assertEquals(0, shutdownCount)
        assertTrue(coordinator.isQuitPending)

        guard.leaveState = NoteLeave.Left
        assertTrue(coordinator.onActiveNoteLeft())
        assertEquals(1, shutdownCount)
    }
}
