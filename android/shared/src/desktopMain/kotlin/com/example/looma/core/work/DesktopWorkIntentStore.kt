package com.example.looma.core.work

import com.example.looma.core.storage.AppPaths
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PersistedWorkIntent(
    val key: String,
    val kind: String,
    val title: String,
    val requiresNetwork: Boolean = false,
    val payload: Map<String, String> = emptyMap(),
    val createdAtMillis: Long = System.currentTimeMillis(),
) {
    fun workKind(): BackgroundWorkKind? = BackgroundWorkKind.entries.firstOrNull { it.name == kind }
}

class DesktopWorkIntentStore(
    private val file: File,
) {
    constructor(appPaths: AppPaths) : this(
        File(appPaths.noBackupSubdirPath(DIRECTORY_NAME), FILE_NAME),
    )

    private val lock = Any()

    fun loadAll(): List<PersistedWorkIntent> = synchronized(lock) {
        readLocked()
    }

    fun get(key: String): PersistedWorkIntent? = synchronized(lock) {
        readLocked().firstOrNull { it.key == key }
    }

    fun upsert(intent: PersistedWorkIntent) = synchronized(lock) {
        val current = readLocked().toMutableList()
        val index = current.indexOfFirst { it.key == intent.key }
        if (index >= 0) {
            current[index] = intent
        } else {
            current.add(intent)
        }
        writeLocked(current)
    }

    fun remove(key: String): Boolean = synchronized(lock) {
        val current = readLocked().toMutableList()
        val removed = current.removeAll { it.key == key }
        if (removed) {
            writeLocked(current)
        }
        removed
    }

    fun clear() = synchronized(lock) {
        if (file.exists()) {
            file.delete()
        }
    }

    private fun readLocked(): List<PersistedWorkIntent> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val text = file.readText(Charsets.UTF_8)
            if (text.isBlank()) {
                emptyList()
            } else {
                json.decodeFromString<PersistedWorkQueueEnvelope>(text).intents
            }
        }.getOrElse { emptyList() }
    }

    private fun writeLocked(intents: List<PersistedWorkIntent>) {
        if (intents.isEmpty()) {
            if (file.exists()) {
                file.delete()
            }
            return
        }
        val parent = file.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val encoded = json.encodeToString(PersistedWorkQueueEnvelope(intents = intents))
        val tempFile = File(parent, "${file.name}.tmp")
        tempFile.writeText(encoded, Charsets.UTF_8)
        try {
            Files.move(
                tempFile.toPath(),
                file.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: Exception) {
            Files.move(
                tempFile.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    @Serializable
    private data class PersistedWorkQueueEnvelope(
        val version: Int = 1,
        val intents: List<PersistedWorkIntent> = emptyList(),
    )

    companion object {
        const val DIRECTORY_NAME = "work-queue"
        const val FILE_NAME = "pending-work.json"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
