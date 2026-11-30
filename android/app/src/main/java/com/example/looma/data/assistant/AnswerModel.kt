package com.example.looma.data.assistant

import com.example.looma.data.assistant.runtime.LlmRuntimeBackend
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

internal enum class ThinkingEffort(val investigationSteps: Int) { Off(0), Low(1), Medium(2), High(3) }

internal enum class ModelSource { Hybrid, Local, Api }

internal enum class HybridStrategy { Auto, OnDevice, Cloud }

internal sealed interface GeneratorAvailability {
    data object Ready : GeneratorAvailability
    data class Downloadable(val bytes: Long? = null) : GeneratorAvailability
    data class Downloading(val progress: Float? = null) : GeneratorAvailability
    data object NeedsImport : GeneratorAvailability
    data class Unavailable(val reason: String? = null) : GeneratorAvailability
}

internal data class AnswerModel(
    val id: String,
    val source: ModelSource,
    val efforts: List<ThinkingEffort>,
    val defaultEffort: ThinkingEffort,
    val availability: GeneratorAvailability = GeneratorAvailability.Ready,
    val strategies: List<HybridStrategy> = emptyList(),
    val defaultStrategy: HybridStrategy? = null,
    val displayName: String? = null,
    val description: String? = null,
)

internal data class ModelChoice(
    val model: AnswerModel,
    val effort: ThinkingEffort,
    val strategy: HybridStrategy? = model.defaultStrategy,
)

internal interface LlmBackendProvider {
    val models: StateFlow<List<AnswerModel>>
    fun refresh() {}
    fun backend(model: AnswerModel): LlmRuntimeBackend?
    suspend fun prepare(model: AnswerModel): Result<Unit> = Result.success(Unit)
}

internal class AnswerModels(
    private val providers: List<LlmBackendProvider>,
) {
    val models: Flow<List<AnswerModel>> = if (providers.isEmpty()) {
        flowOf(emptyList())
    } else {
        combine(providers.map { it.models }) { lists -> lists.flatMap { it } }
    }

    fun installed(): List<AnswerModel> = providers.flatMap { it.models.value }

    fun refresh() {
        providers.forEach { it.refresh() }
    }

    fun backend(model: AnswerModel): LlmRuntimeBackend? =
        providers.firstNotNullOfOrNull { it.backend(model) }

    suspend fun prepare(model: AnswerModel): Result<Unit> {
        val owner = providers.firstOrNull { provider -> provider.models.value.any { it.id == model.id } }
            ?: return Result.failure(IllegalArgumentException("Unknown model: ${model.id}"))
        return owner.prepare(model)
    }
}
