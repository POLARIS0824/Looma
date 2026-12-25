package com.example.looma

import com.example.looma.core.http.createLoomaHttpClient
import com.example.looma.core.index.IndexStorePort
import com.example.looma.core.index.NoteIndex
import com.example.looma.core.note.NoteFiles
import com.example.looma.core.note.NoteStore
import com.example.looma.core.s3.S3Client
import com.example.looma.core.vault.VaultProvider
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope

interface LoomaPlatformBindings {
    val appScope: CoroutineScope
    val vaults: VaultProvider
    fun createIndexStore(noteFiles: NoteFiles): IndexStorePort
    fun createHttpClient(): HttpClient = createLoomaHttpClient()
}

class LoomaGraph(
    private val bindings: LoomaPlatformBindings,
) {
    val appScope: CoroutineScope
        get() = bindings.appScope
    val noteFiles: NoteFiles by lazy { NoteFiles() }
    val indexStore: IndexStorePort by lazy { bindings.createIndexStore(noteFiles) }
    val notes: NoteStore by lazy { NoteStore(bindings.vaults, indexStore) }
    val noteIndex: NoteIndex by lazy { NoteIndex(indexStore, noteFiles, bindings.vaults, notes, appScope) }
    val httpClient: HttpClient by lazy { bindings.createHttpClient() }
    val s3Client: S3Client by lazy { S3Client(httpClient) }

    companion object {
        fun create(bindings: LoomaPlatformBindings): LoomaGraph = LoomaGraph(bindings)
    }
}
