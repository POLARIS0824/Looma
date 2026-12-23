package com.example.looma.feature.agent.data.local

import android.app.ActivityManager
import android.content.Context
import com.example.looma.core.localmodel.ModelFileSpec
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
    val minRamBytes: Long = 0L,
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

internal class GenerationModelCatalog(
    private val modelsProvider: () -> List<GenerationModelSpec>,
    private val totalRamBytesProvider: () -> Long,
) {
    constructor(context: Context) : this(
        modelsProvider = {
            val text = context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
            JSON.decodeFromString<GenerationCatalogFile>(text).models
        },
        totalRamBytesProvider = {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
            info.totalMem
        },
    )

    val models: List<GenerationModelSpec> by lazy(modelsProvider)

    private val totalRamBytes: Long by lazy(totalRamBytesProvider)

    fun spec(id: String): GenerationModelSpec? = models.firstOrNull { it.id == id }

    fun fitsDevice(spec: GenerationModelSpec): Boolean = totalRamBytes <= 0L || totalRamBytes >= spec.minRamBytes

    companion object {
        private const val ASSET_PATH = "models/generation.json"
        internal val JSON = Json { ignoreUnknownKeys = true }

        internal fun parseJson(text: String): List<GenerationModelSpec> =
            JSON.decodeFromString<GenerationCatalogFile>(text).models
    }
}
