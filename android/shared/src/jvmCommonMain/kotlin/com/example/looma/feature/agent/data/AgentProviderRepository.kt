package com.example.looma.feature.agent.data

import com.example.looma.feature.agent.data.provider.ProviderCatalogClient
import com.example.looma.feature.agent.domain.AgentModelChoice
import com.example.looma.feature.agent.domain.ConnectionStatus
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ThinkingEffort
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private fun defaultAgentProviderScope(): CoroutineScope {
    val dispatcher = runCatching {
        Dispatchers.Main.immediate.isDispatchNeeded(EmptyCoroutineContext)
        Dispatchers.Main.immediate
    }.getOrElse {
        Dispatchers.Default
    }
    return CoroutineScope(SupervisorJob() + dispatcher)
}

class AgentProviderRepository(
    private val store: AgentProviderStore,
    private val client: ProviderCatalogClient,
    private val scope: CoroutineScope = defaultAgentProviderScope(),
) {
    private val connectionJobs = mutableMapOf<String, Job>()

    private val mutableConnections = MutableStateFlow<List<ProviderConnection>>(emptyList())
    val connections: StateFlow<List<ProviderConnection>> = mutableConnections.asStateFlow()

    private val mutableSelection = MutableStateFlow<AgentModelChoice?>(null)
    val selection: StateFlow<AgentModelChoice?> = mutableSelection.asStateFlow()

    private val mutableLoaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = mutableLoaded.asStateFlow()

    private val mutableDisabledSkills = MutableStateFlow<Set<String>>(emptySet())
    val disabledSkills: StateFlow<Set<String>> = mutableDisabledSkills.asStateFlow()

    init {
        scope.launch {
            val stored = runCatching { store.load() }.getOrElse { StoredAgentState(emptyList(), null) }
            mutableConnections.value = stored.connections.map { it.copy(status = ConnectionStatus.UNCHECKED) }
            mutableDisabledSkills.value = stored.disabledSkills
            val pruned = pruneSelection(stored.selection, mutableConnections.value)
            mutableSelection.value = pruned
            if (pruned != stored.selection) {
                runCatching { store.saveSelection(pruned) }
            }
            mutableLoaded.value = true
        }
    }

    fun connectionById(id: String): ProviderConnection? = mutableConnections.value.firstOrNull { it.id == id }

    suspend fun saveConnection(connection: ProviderConnection) {
        val previous = connectionById(connection.id)
        val contentChanged = previous == null ||
            previous.preset != connection.preset ||
            previous.protocol != connection.protocol ||
            previous.effectiveBaseUrl() != connection.effectiveBaseUrl() ||
            previous.apiKey != connection.apiKey
        val saved = connection.copy(
            status = if (contentChanged) ConnectionStatus.UNCHECKED else connection.status,
            keyUnavailable = false,
        )
        val next = mutableConnections.value.let { list ->
            if (list.any { it.id == saved.id }) {
                list.map { if (it.id == saved.id) saved else it }
            } else {
                list + saved
            }
        }
        mutableConnections.value = next
        val previousSelection = mutableSelection.value
        val pruned = pruneSelection(previousSelection, next)
        if (pruned != previousSelection) {
            mutableSelection.value = pruned
        }
        store.saveConnections(next)
        if (pruned != previousSelection) {
            store.saveSelection(pruned)
        }
    }

    suspend fun deleteConnection(id: String) {
        connectionJobs.remove(id)?.cancel()
        val next = mutableConnections.value.filterNot { it.id == id }
        mutableConnections.value = next
        val previousSelection = mutableSelection.value
        val pruned = pruneSelection(previousSelection, next)
        if (pruned != previousSelection) {
            mutableSelection.value = pruned
        }
        store.saveConnections(next)
        if (pruned != previousSelection) {
            store.saveSelection(pruned)
        }
    }

    fun selectModel(choice: AgentModelChoice?) {
        val next = pruneSelection(choice, mutableConnections.value)
        mutableSelection.value = next
        scope.launch {
            runCatching { store.saveSelection(next) }
        }
    }

    fun setEffort(effort: ThinkingEffort) {
        val current = mutableSelection.value ?: return
        val next = current.copy(effort = effort)
        mutableSelection.value = next
        scope.launch {
            runCatching { store.saveSelection(next) }
        }
    }

    fun setSkillEnabled(name: String, enabled: Boolean) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val next = if (enabled) {
            mutableDisabledSkills.value - trimmed
        } else {
            mutableDisabledSkills.value + trimmed
        }
        if (next == mutableDisabledSkills.value) return
        mutableDisabledSkills.value = next
        scope.launch {
            runCatching { store.saveDisabledSkills(next) }
        }
    }

    fun testConnection(id: String) {
        connectionJobs.remove(id)?.cancel()
        val connection = connectionById(id) ?: return
        connectionJobs[id] = scope.launch {
            updateConnection(id) { it.copy(status = ConnectionStatus.CHECKING) }
            val result = runCatching { client.listModels(connection) }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            val ok = result.isSuccess
            updateConnection(id) { it.copy(status = if (ok) ConnectionStatus.OK else ConnectionStatus.FAILED) }
        }
    }

    fun fetchModels(id: String) {
        connectionJobs.remove(id)?.cancel()
        val connection = connectionById(id) ?: return
        connectionJobs[id] = scope.launch {
            updateConnection(id) { it.copy(status = ConnectionStatus.CHECKING) }
            val result = runCatching { client.listModels(connection) }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            val ids = result.getOrNull()
            if (ids == null) {
                updateConnection(id) { it.copy(status = ConnectionStatus.FAILED) }
                return@launch
            }
            updateConnection(id) { current ->
                val fetchedSet = ids.toHashSet()
                val known = current.models.associateBy { it.id }
                val hadEnabled = current.models.any { it.enabled }
                val fetched = ids.mapIndexed { index, modelId ->
                    known[modelId] ?: ProviderModel(
                        id = modelId,
                        enabled = !hadEnabled && (ids.size <= 5 || index < 3),
                    )
                }
                val custom = current.models.filter { it.id !in fetchedSet }
                current.copy(status = ConnectionStatus.OK, models = fetched + custom)
            }
            runCatching { store.saveConnections(mutableConnections.value) }
        }
    }

    fun addModel(connectionId: String, modelId: String) {
        val connection = connectionById(connectionId) ?: return
        if (connection.models.any { it.id == modelId }) {
            updateConnection(connectionId) { current ->
                current.copy(
                    models = current.models.map { if (it.id == modelId) it.copy(enabled = true) else it },
                )
            }
        } else {
            updateConnection(connectionId) { current ->
                current.copy(models = current.models + ProviderModel(id = modelId, enabled = true))
            }
        }
        scope.launch {
            runCatching { store.saveConnections(mutableConnections.value) }
        }
    }

    private fun updateConnection(id: String, change: (ProviderConnection) -> ProviderConnection) {
        mutableConnections.update { list -> list.map { if (it.id == id) change(it) else it } }
    }

    private fun pruneSelection(
        choice: AgentModelChoice?,
        connections: List<ProviderConnection>,
    ): AgentModelChoice? {
        if (choice == null) return null
        if (choice.isLocal) return choice
        val connection = connections.firstOrNull { it.id == choice.connectionId } ?: return null
        val enabled = connection.models.any { it.id == choice.modelId && it.enabled }
        if (!enabled) return null
        return choice
    }
}
