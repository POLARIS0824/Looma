package com.example.looma.data.assistant

import android.net.Uri
import com.example.looma.data.assistant.api.ApiConnectionStore
import com.example.looma.data.assistant.firebase.FirebaseHybridModelProvider
import com.example.looma.data.assistant.local.LocalModelRepository
import com.example.looma.data.assistant.api.KtorApiClient
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface LocalModelState {
    data object NotDownloaded : LocalModelState
    data object Failed : LocalModelState
    data class Downloading(val fraction: Float) : LocalModelState
    data object Ready : LocalModelState
}

internal data class LocalModelEntry(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val description: String?,
    val recommended: Boolean,
    val state: LocalModelState,
)

internal enum class ApiProvider(val defaultBaseUrl: String) {
    OpenAiCompatible("https://api.openai.com/v1"),
    Anthropic("https://api.anthropic.com"),
    Gemini("https://generativelanguage.googleapis.com"),
    Custom(""),
}

internal sealed interface ConnectionStatus {
    data object Unchecked : ConnectionStatus
    data object Checking : ConnectionStatus
    data object Ok : ConnectionStatus
    data object Failed : ConnectionStatus
}

internal data class ApiModel(val id: String, val enabled: Boolean)

internal data class ApiConnection(
    val id: String,
    val name: String,
    val provider: ApiProvider,
    val baseUrl: String,
    val apiKey: String,
    val status: ConnectionStatus,
    val models: List<ApiModel>,
) {
    companion object {
        fun draft(): ApiConnection = ApiConnection(
            id = UUID.randomUUID().toString(),
            name = "",
            provider = ApiProvider.OpenAiCompatible,
            baseUrl = "",
            apiKey = "",
            status = ConnectionStatus.Unchecked,
            models = emptyList(),
        )
    }
}

internal enum class LocalImport { Idle, Running, Failed }

internal fun apiModelId(connectionId: String, modelId: String): String = "api:$connectionId:$modelId"

internal interface ModelSettingsRepository {
    val localModels: StateFlow<List<LocalModelEntry>>
    val connections: StateFlow<List<ApiConnection>>
    val defaultModelId: StateFlow<String?>
    val localImport: StateFlow<LocalImport>
    val firebaseModelId: String?
    fun download(id: String)
    fun cancelDownload(id: String)
    fun deleteLocal(id: String)
    fun importLocal(uri: Uri)
    fun saveConnection(c: ApiConnection)
    fun deleteConnection(id: String)
    fun testConnection(id: String)
    fun fetchModels(id: String)
    fun setDefault(modelId: String)
}

internal class LoomaModelSettingsRepository(
    private val store: ApiConnectionStore,
    private val apiClient: KtorApiClient,
    private val local: LocalModelRepository,
    private val generator: LocalGenerator,
    private val defaultModel: Flow<String?>,
    private val saveDefaultModel: suspend (String?) -> Unit,
    firebaseConfigured: Boolean,
) : ModelSettingsRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connectionJobs = mutableMapOf<String, Job>()
    private val mutableConnections = MutableStateFlow<List<ApiConnection>>(emptyList())
    private val mutableImport = MutableStateFlow(LocalImport.Idle)

    override val localModels = local.entries
    override val connections = mutableConnections.asStateFlow()
    override val defaultModelId: StateFlow<String?> = defaultModel
        .map { it?.takeIf(String::isNotBlank) }
        .stateIn(scope, SharingStarted.Eagerly, null)
    override val localImport = mutableImport.asStateFlow()
    override val firebaseModelId: String? = FirebaseHybridModelProvider.MODEL_ID.takeIf { firebaseConfigured }

    init {
        scope.launch {
            mutableConnections.value = store.connections.first()
            clearMissingDefault()
        }
    }

    override fun download(id: String) {
        scope.launch { local.download(id) }
    }

    override fun cancelDownload(id: String) {
        scope.launch { local.cancelDownload(id) }
    }

    override fun deleteLocal(id: String) {
        scope.launch {
            local.installed.value.firstOrNull { it.id == id }?.let { generator.releaseIfUsing(it.file) }
            local.delete(id)
            if (defaultModelId.value == id) saveDefaultModel(null)
        }
    }

    override fun importLocal(uri: Uri) {
        if (mutableImport.value == LocalImport.Running) return
        mutableImport.value = LocalImport.Running
        scope.launch {
            val result = runCatching { generator.import(uri) }
            mutableImport.value = if (result.isSuccess) LocalImport.Idle else LocalImport.Failed
            if (result.isSuccess && defaultModelId.value == null) saveDefaultModel(LocalModelRepository.IMPORTED_MODEL_ID)
        }
    }

    override fun saveConnection(c: ApiConnection) {
        mutableConnections.update { list ->
            val previous = list.firstOrNull { it.id == c.id }
            val changed = previous == null || previous.provider != c.provider ||
                previous.baseUrl != c.baseUrl || previous.apiKey != c.apiKey
            val saved = if (changed && previous != null) c.copy(status = ConnectionStatus.Unchecked) else c
            if (previous == null) list + saved else list.map { if (it.id == c.id) saved else it }
        }
        persistConnections()
    }

    override fun deleteConnection(id: String) {
        connectionJobs.remove(id)?.cancel()
        mutableConnections.update { list -> list.filterNot { it.id == id } }
        persistConnections()
    }

    override fun testConnection(id: String) {
        connectionJobs.remove(id)?.cancel()
        val connection = mutableConnections.value.firstOrNull { it.id == id } ?: return
        connectionJobs[id] = scope.launch {
            updateConnection(id) { it.copy(status = ConnectionStatus.Checking) }
            val nextStatus = if (apiClient.testConnection(connection).isSuccess) ConnectionStatus.Ok else ConnectionStatus.Failed
            updateConnection(id) { it.copy(status = nextStatus) }
            store.saveConnections(mutableConnections.value)
        }
    }

    override fun fetchModels(id: String) {
        connectionJobs.remove(id)?.cancel()
        val connection = mutableConnections.value.firstOrNull { it.id == id } ?: return
        connectionJobs[id] = scope.launch {
            updateConnection(id) { it.copy(status = ConnectionStatus.Checking) }
            val result = apiClient.listModels(connection)
            val ids = result.getOrNull()
            if (ids == null) {
                updateConnection(id) { it.copy(status = ConnectionStatus.Failed) }
            } else {
                val fetchedSet = ids.toHashSet()
                updateConnection(id) { current ->
                    val known = current.models.associateBy { it.id }
                    val hadEnabled = current.models.any { it.enabled }
                    val fetched = ids.mapIndexed { index, modelId ->
                        known[modelId] ?: ApiModel(id = modelId, enabled = !hadEnabled && (ids.size <= 5 || index < 3))
                    }
                    val custom = current.models.filter { it.id !in fetchedSet }
                    current.copy(status = ConnectionStatus.Ok, models = fetched + custom)
                }
            }
            store.saveConnections(mutableConnections.value)
        }
    }

    override fun setDefault(modelId: String) {
        scope.launch { saveDefaultModel(modelId) }
    }

    private fun persistConnections() {
        val snapshot = mutableConnections.value
        scope.launch {
            store.saveConnections(snapshot)
            clearMissingDefault()
        }
    }

    private fun updateConnection(id: String, change: (ApiConnection) -> ApiConnection) {
        mutableConnections.update { list -> list.map { if (it.id == id) change(it) else it } }
    }

    private suspend fun clearMissingDefault() {
        val current = defaultModel.first()?.takeIf(String::isNotBlank) ?: return
        if (!current.startsWith("api:")) return
        val exists = mutableConnections.value.any { connection ->
            connection.models.any { it.enabled && apiModelId(connection.id, it.id) == current }
        }
        if (!exists) saveDefaultModel(null)
    }
}
