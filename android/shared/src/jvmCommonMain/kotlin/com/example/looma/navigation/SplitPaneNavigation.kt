package com.example.looma.navigation

import androidx.navigation3.runtime.NavKey
import com.example.looma.feature.note.ui.ActiveNoteLifecycleGuard
import com.example.looma.feature.note.ui.NoteLeave

internal fun resolveCurrentDestination(
    backStack: List<NavKey>,
    isListDetailActive: Boolean,
): LoomaDestination? {
    val currentTop = backStack.lastOrNull()
    if (currentTop is LoomaRoute.Note && isListDetailActive) {
        val listRoute = backStack.dropLast(1).lastOrNull { it == LoomaRoute.Home }
        if (listRoute != null) {
            return LoomaDestination.Notes
        }
    }
    return when (currentTop) {
        LoomaRoute.Home -> LoomaDestination.Notes
        LoomaRoute.Agent -> LoomaDestination.Agent
        LoomaRoute.Trash -> LoomaDestination.Trash
        LoomaRoute.Settings,
        LoomaRoute.About,
        LoomaRoute.ImageBedSettings,
        LoomaRoute.SyncSettings,
        LoomaRoute.SemanticSearchSettings,
        -> LoomaDestination.Settings
        else -> null
    }
}

internal fun MutableList<NavKey>.replaceTopNotesWith(target: LoomaRoute.Note) {
    while (lastOrNull() is LoomaRoute.Note) {
        removeLastOrNull()
    }
    add(target)
}

internal fun MutableList<NavKey>.selectTopLevelDestination(target: LoomaRoute) {
    if (target == LoomaRoute.Home) {
        while (size > 1) removeLastOrNull()
        if (lastOrNull() != LoomaRoute.Home) {
            clear()
            add(LoomaRoute.Home)
        }
    } else {
        while (size > 1) removeLastOrNull()
        if (lastOrNull() != target) {
            add(target)
        }
    }
}

internal class ActiveNoteLeaveCoordinator {
    private var pendingAction: (() -> Unit)? = null
    private var lastLeaveState: NoteLeave = NoteLeave.Idle

    val hasPendingAction: Boolean
        get() = pendingAction != null

    fun requestNavigation(
        guard: ActiveNoteLifecycleGuard?,
        action: () -> Unit,
    ) {
        if (guard == null) {
            pendingAction = null
            action()
            return
        }
        when (guard.leaveState) {
            NoteLeave.Left -> {
                pendingAction = null
                lastLeaveState = NoteLeave.Left
                action()
            }
            NoteLeave.Saving -> {
                pendingAction = action
                lastLeaveState = NoteLeave.Saving
            }
            NoteLeave.Blocked -> {
                pendingAction = action
                lastLeaveState = NoteLeave.Blocked
            }
            NoteLeave.Idle -> {
                pendingAction = action
                lastLeaveState = NoteLeave.Idle
                guard.requestLeave()
                if (pendingAction != null) {
                    lastLeaveState = guard.leaveState
                }
            }
        }
    }

    fun cancelPendingAction() {
        pendingAction = null
    }

    fun onActiveNoteChanged() {
        lastLeaveState = NoteLeave.Idle
    }

    fun onActiveNoteLeaveStateChanged(leave: NoteLeave) {
        val previous = lastLeaveState
        lastLeaveState = leave
        if (leave == NoteLeave.Idle && (previous == NoteLeave.Blocked || previous == NoteLeave.Saving)) {
            pendingAction = null
        }
    }

    fun consumePendingAction(): Boolean {
        val action = pendingAction ?: return false
        pendingAction = null
        lastLeaveState = NoteLeave.Left
        action()
        return true
    }
}
