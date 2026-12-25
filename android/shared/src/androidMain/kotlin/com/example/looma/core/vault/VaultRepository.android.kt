package com.example.looma.core.vault

import android.content.Context
import com.example.looma.core.storage.AppPaths
import kotlinx.coroutines.CoroutineScope

fun VaultRepository(
    context: Context,
    storage: VaultStorageAccess,
    scope: CoroutineScope,
): VaultRepository = VaultRepository(AppPaths(context), storage, scope)
