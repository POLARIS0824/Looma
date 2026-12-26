package com.example.looma.feature.sync.data

import android.content.Context
import com.example.looma.core.storage.AppPaths

fun SyncPreferences(context: Context): SyncPreferences = SyncPreferences(AppPaths(context))
