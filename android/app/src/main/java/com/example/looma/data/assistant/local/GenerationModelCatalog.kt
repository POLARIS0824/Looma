package com.example.looma.data.assistant.local

import android.app.ActivityManager
import android.content.Context
import com.example.looma.data.inference.ModelFileSpec
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class GenerationModelSpec(
    val id: String,
    val name: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
    val minRamBytes: Long = 0,
    val supportsThinking: Boolean? = null,
    val recommended: Boolean = false,
    val description: Map<String, String> = emptyMap(),
) {
    val file: ModelFileSpec get() = ModelFileSpec("$id.litertlm", bytes, sha256, url)

    fun localizedDescription(locale: Locale = Locale.getDefault()): String? =
        description[locale.toLanguageTag()] ?: description[locale.language] ?: description["en"]
}

@Serializable
private data class GenerationCatalogFile(val models: List<GenerationModelSpec> = emptyList())

internal class GenerationModelCatalog(private val context: Context) {
    val models: List<GenerationModelSpec> by lazy {
        val text = context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
        JSON.decodeFromString<GenerationCatalogFile>(text).models
    }

    private val totalRamBytes: Long by lazy {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        info.totalMem
    }

    fun spec(id: String): GenerationModelSpec? = models.firstOrNull { it.id == id }

    fun fitsDevice(spec: GenerationModelSpec): Boolean = totalRamBytes <= 0 || totalRamBytes >= spec.minRamBytes

    private companion object {
        const val ASSET_PATH = "models/generation.json"
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
