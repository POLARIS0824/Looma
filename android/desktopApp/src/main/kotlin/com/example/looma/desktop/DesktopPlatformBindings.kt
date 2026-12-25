package com.example.looma.desktop

import com.example.looma.LoomaGraph
import com.example.looma.LoomaPlatformBindings
import com.example.looma.core.index.IndexStore
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.db.IndexDatabase
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.storage.AppPaths
import com.example.looma.core.vault.VaultProvider
import com.example.looma.core.vault.VaultStorageAccess
import com.example.looma.core.work.DesktopWorkRunner
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

class DesktopPlatformBindings(
    override val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    val appPaths: AppPaths = AppPaths(),
    val vaultStorage: VaultStorageAccess = VaultStorageAccess(),
    val vaultProvider: DesktopVaultProvider = DesktopVaultProvider(
        appPaths = appPaths,
        storage = vaultStorage,
        scope = appScope,
    ),
    val workRunner: DesktopWorkRunner = DesktopWorkRunner(parentScope = appScope),
) : LoomaPlatformBindings {
    override val vaults: VaultProvider
        get() = vaultProvider

    private val indexDatabaseLazy = lazy {
        IndexDatabase.build(appPaths).also { db ->
            appScope.coroutineContext[Job]?.invokeOnCompletion {
                db.close()
            }
        }
    }

    override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort =
        IndexStore(indexDatabaseLazy.value, noteFiles)
}

fun createDesktopGraph(
    vaultDirectory: File? = null,
    appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    appPaths: AppPaths = AppPaths(),
): Pair<LoomaGraph, DesktopVaultProvider> {
    val storage = VaultStorageAccess()
    val provider = DesktopVaultProvider(
        initialDirectory = vaultDirectory,
        appPaths = appPaths,
        storage = storage,
        scope = appScope,
    )
    val bindings = DesktopPlatformBindings(
        appScope = appScope,
        appPaths = appPaths,
        vaultStorage = storage,
        vaultProvider = provider,
    )
    return LoomaGraph.create(bindings) to provider
}
