package com.example.looma.feature.note.data

import android.content.Context
import com.example.looma.core.storage.AppPaths

fun NoteEditorPreferences(context: Context): NoteEditorPreferences =
    NoteEditorPreferences(AppPaths(context))
