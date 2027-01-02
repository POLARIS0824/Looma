package com.example.looma.desktop

import com.example.looma.feature.note.ui.ActiveNoteLifecycleGuard
import com.example.looma.feature.note.ui.NoteLeave

internal class DesktopQuitCoordinator(
    private val activeNoteGuard: () -> ActiveNoteLifecycleGuard?,
    private val restoreWindow: () -> Unit,
    private val completeShutdown: () -> Unit,
) {
    private var pendingQuit = false
    private var lastLeaveState = NoteLeave.Idle
    private var shutdownDispatched = false

    val isQuitPending: Boolean
        get() = pendingQuit

    fun requestQuit() {
        if (shutdownDispatched) return
        val guard = activeNoteGuard()
        if (guard == null) {
            pendingQuit = false
            dispatchShutdown()
            return
        }
        when (guard.leaveState) {
            NoteLeave.Saving -> {
                pendingQuit = true
                lastLeaveState = NoteLeave.Saving
            }
            NoteLeave.Blocked -> {
                pendingQuit = true
                lastLeaveState = NoteLeave.Blocked
                restoreWindow()
            }
            NoteLeave.Left -> {
                pendingQuit = false
                lastLeaveState = NoteLeave.Left
                dispatchShutdown()
            }
            NoteLeave.Idle -> {
                if (pendingQuit) return
                pendingQuit = true
                lastLeaveState = NoteLeave.Idle
                guard.requestLeave()
                if (pendingQuit && !shutdownDispatched) {
                    val afterRequest = guard.leaveState
                    lastLeaveState = afterRequest
                    when (afterRequest) {
                        NoteLeave.Blocked -> restoreWindow()
                        NoteLeave.Left -> {
                            pendingQuit = false
                            dispatchShutdown()
                        }
                        NoteLeave.Idle, NoteLeave.Saving -> Unit
                    }
                }
            }
        }
    }

    fun onActiveNoteLeaveStateChanged(leave: NoteLeave) {
        val previous = lastLeaveState
        lastLeaveState = leave
        if (!pendingQuit || shutdownDispatched) return
        when (leave) {
            NoteLeave.Saving -> Unit
            NoteLeave.Left -> {
                pendingQuit = false
                dispatchShutdown()
            }
            NoteLeave.Blocked -> restoreWindow()
            NoteLeave.Idle -> {
                if (previous == NoteLeave.Blocked || previous == NoteLeave.Saving) {
                    pendingQuit = false
                    if (previous == NoteLeave.Saving) {
                        restoreWindow()
                    }
                }
            }
        }
    }

    fun onActiveNoteLeft(): Boolean {
        if (!pendingQuit || shutdownDispatched) return false
        pendingQuit = false
        lastLeaveState = NoteLeave.Left
        dispatchShutdown()
        return true
    }

    private fun dispatchShutdown() {
        if (shutdownDispatched) return
        shutdownDispatched = true
        completeShutdown()
    }
}
