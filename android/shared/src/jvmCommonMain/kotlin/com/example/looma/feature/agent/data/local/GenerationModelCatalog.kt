package com.example.looma.feature.agent.data.local

import com.example.looma.core.localmodel.ModelFileSpec
import com.example.looma.core.localmodel.SystemMemoryMonitor
import java.io.IOException
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class GenerationModelSpec(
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

class GenerationModelCatalog(
    private val modelsProvider: () -> List<GenerationModelSpec>,
    private val totalRamBytesProvider: () -> Long,
) {
    constructor(
        memoryMonitor: SystemMemoryMonitor,
        classLoader: ClassLoader = GenerationModelCatalog::class.java.classLoader
            ?: Thread.currentThread().contextClassLoader,
    ) : this(
        modelsProvider = { loadBundledModels(classLoader) },
        totalRamBytesProvider = memoryMonitor::totalRamBytes,
    )

    val models: List<GenerationModelSpec> by lazy(modelsProvider)

    private val totalRamBytes: Long by lazy(totalRamBytesProvider)

    fun spec(id: String): GenerationModelSpec? = models.firstOrNull { it.id == id }

    fun fitsDevice(spec: GenerationModelSpec): Boolean = totalRamBytes <= 0L || totalRamBytes >= spec.minRamBytes

    companion object {
        const val RESOURCE_PATH = "models/generation.json"
        val JSON = Json { ignoreUnknownKeys = true }

        fun parseJson(text: String): List<GenerationModelSpec> =
            JSON.decodeFromString<GenerationCatalogFile>(text).models

        fun loadBundledModels(
            classLoader: ClassLoader = GenerationModelCatalog::class.java.classLoader
                ?: Thread.currentThread().contextClassLoader,
        ): List<GenerationModelSpec> {
            val stream = classLoader.getResourceAsStream(RESOURCE_PATH)
                ?: throw IOException("Missing bundled resource: $RESOURCE_PATH")
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parseJson(text)
        }
    }
}
