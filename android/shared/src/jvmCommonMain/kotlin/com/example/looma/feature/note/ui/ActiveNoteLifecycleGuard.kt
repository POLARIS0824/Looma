package com.example.looma.feature.note.ui

interface ActiveNoteLifecycleGuard {
    val leaveState: NoteLeave
    fun requestLeave()
    fun onBackground()
}
