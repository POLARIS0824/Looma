package com.example.looma.desktop

import com.example.looma.LoomaGraph
import com.example.looma.LoomaPlatformBindings
import com.example.looma.core.index.InMemoryIndexStore
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.vault.VaultProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class DesktopPlatformBindings(
    override val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    val vaultProvider: DesktopVaultProvider = DesktopVaultProvider(),
) : LoomaPlatformBindings {
    override val vaults: VaultProvider
        get() = vaultProvider

    override fun createIndexStore(noteFiles: NoteFiles): IndexStorePort = InMemoryIndexStore(noteFiles)
}

fun createDesktopGraph(
    vaultDirectory: File? = null,
    appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
): Pair<LoomaGraph, DesktopVaultProvider> {
    val provider = DesktopVaultProvider(vaultDirectory)
    val bindings = DesktopPlatformBindings(
        appScope = appScope,
        vaultProvider = provider,
    )
    return LoomaGraph.create(bindings) to provider
}
