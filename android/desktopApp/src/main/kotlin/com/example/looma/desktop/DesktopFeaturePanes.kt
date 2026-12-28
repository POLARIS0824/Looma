package com.example.looma.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.looma.LoomaGraph
import com.example.looma.core.localmodel.DesktopEmbeddingConfig
import com.example.looma.core.localmodel.EmbeddingRuntime
import com.example.looma.core.vault.VaultStatus
import com.example.looma.feature.agent.data.AgentRunUpdate
import com.example.looma.feature.agent.data.local.DesktopLocalAiConnectionTester
import com.example.looma.feature.agent.data.local.DesktopLocalInferenceConfig
import com.example.looma.feature.agent.domain.AgentMessage
import com.example.looma.feature.agent.domain.AgentMessageRole
import com.example.looma.feature.agent.domain.AgentModelChoice
import com.example.looma.feature.agent.domain.AgentSessionSummary
import com.example.looma.feature.agent.domain.ON_DEVICE_CONNECTION_ID
import com.example.looma.feature.agent.domain.ProviderConnection
import com.example.looma.feature.agent.domain.ProviderModel
import com.example.looma.feature.agent.domain.ProviderPreset
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.imagebed.domain.ImageBedSettings
import com.example.looma.feature.imagebed.domain.ImageUploadTarget
import com.example.looma.feature.imagebed.domain.S3ConnectionConfig
import com.example.looma.feature.sync.data.SyncActiveWork
import com.example.looma.feature.sync.domain.S3SyncConfig
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
internal fun DesktopAgentPane(
    graph: LoomaGraph,
    vaultProvider: DesktopVaultProvider,
    localAiPreferences: DesktopLocalAiPreferences?,
    onBack: () -> Unit,
    onStatus: (String) -> Unit,
    onError: (String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val agentRuntime = graph.agentRuntime
    val providerRepo = graph.agentProviderRepository
    val vaultStatus by vaultProvider.status.collectAsState()
    val currentVault = (vaultStatus as? VaultStatus.Ready)?.vault

    val connections by (providerRepo?.connections?.collectAsState() ?: remember { mutableStateOf(emptyList()) })
    val selection by (providerRepo?.selection?.collectAsState() ?: remember { mutableStateOf(null) })
    val localAiSettings by (localAiPreferences?.settings?.collectAsState()
        ?: remember { mutableStateOf(DesktopLocalAiSettings()) })

    var activeTab by remember { mutableStateOf(0) }
    var promptInput by remember { mutableStateOf("") }
    var isRunning by remember { mutableStateOf(false) }
    val messages = remember { mutableStateListOf<AgentMessage>() }
    var sessions by remember { mutableStateOf<List<AgentSessionSummary>>(emptyList()) }
    var nextMessageId by remember { mutableStateOf(1L) }

    LaunchedEffect(currentVault?.id, agentRuntime) {
        if (currentVault != null && agentRuntime != null) {
            runCatching { agentRuntime.listSessions(currentVault.id) }
                .onSuccess { sessions = it }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("Back") }
                Text("AI Agent", style = MaterialTheme.typography.titleLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeTab == 0) {
                    Button(onClick = { activeTab = 0 }) { Text("Chat") }
                } else {
                    OutlinedButton(onClick = { activeTab = 0 }) { Text("Chat") }
                }
                if (activeTab == 1) {
                    Button(onClick = { activeTab = 1 }) { Text("Providers") }
                } else {
                    OutlinedButton(onClick = { activeTab = 1 }) { Text("Providers") }
                }
                if (activeTab == 2) {
                    Button(onClick = { activeTab = 2 }) { Text("Local AI") }
                } else {
                    OutlinedButton(onClick = { activeTab = 2 }) { Text("Local AI") }
                }
            }
        }

        HorizontalDivider()

        when (activeTab) {
            0 -> {
                val activeConnection = selection?.let { sel ->
                    connections.firstOrNull { it.id == sel.connectionId }
                } ?: connections.firstOrNull { it.enabledModels.isNotEmpty() }
                val activeModelId = selection?.modelId
                    ?: activeConnection?.enabledModels?.firstOrNull()?.id
                    ?: localAiSettings.inferenceModelIdOverride.ifBlank { "local-model" }
                val useLocal = selection?.isLocal == true || activeConnection == null

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (useLocal) {
                            "Target: Local Endpoint ($activeModelId)"
                        } else {
                            "Target: ${activeConnection.name} / $activeModelId"
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                agentRuntime?.reset()
                                messages.clear()
                                onStatus("Started new agent session")
                            },
                        ) {
                            Text("New Chat")
                        }
                        if (isRunning) {
                            OutlinedButton(onClick = { agentRuntime?.cancelActiveLocal() }) {
                                Text("Stop")
                            }
                        }
                    }
                }

                if (sessions.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Recent:", style = MaterialTheme.typography.labelMedium)
                        sessions.take(3).forEach { summary ->
                            TextButton(
                                onClick = {
                                    val vault = currentVault ?: return@TextButton
                                    val runtime = agentRuntime ?: return@TextButton
                                    scope.launch {
                                        runCatching { runtime.loadSession(vault.id, summary.sessionId) }
                                            .onSuccess { loaded ->
                                                messages.clear()
                                                messages.addAll(loaded)
                                            }
                                            .onFailure { err -> onError(err.message) }
                                    }
                                },
                            ) {
                                Text(summary.title.take(24).ifBlank { summary.sessionId.take(8) })
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(messages, key = { it.id }) { msg ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = if (msg.role == AgentMessageRole.USER) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (msg.role == AgentMessageRole.USER) "You" else "Looma",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                if (msg.thinking.isNotBlank()) {
                                    Text(
                                        text = msg.thinking,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = msg.text.ifBlank { if (isRunning) "Thinking..." else "" },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = promptInput,
                        onValueChange = { promptInput = it },
                        label = { Text("Ask Looma about your notes...") },
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = !isRunning && promptInput.isNotBlank() && agentRuntime != null,
                        onClick = {
                            val runtime = agentRuntime ?: return@Button
                            val text = promptInput.trim()
                            promptInput = ""
                            onError(null)
                            val userId = nextMessageId++
                            val assistantId = nextMessageId++
                            messages.add(AgentMessage(id = userId, role = AgentMessageRole.USER, text = text))
                            messages.add(AgentMessage(id = assistantId, role = AgentMessageRole.ASSISTANT, text = ""))
                            isRunning = true
                            scope.launch {
                                runCatching {
                                    val finalResponse = runtime.run(
                                        prompt = text,
                                        connection = if (useLocal) null else activeConnection,
                                        modelId = activeModelId,
                                        effort = selection?.effort ?: ThinkingEffort.OFF,
                                    ) { update ->
                                        val idx = messages.indexOfFirst { it.id == assistantId }
                                        if (idx >= 0) {
                                            val cur = messages[idx]
                                            when (update) {
                                                is AgentRunUpdate.Text -> {
                                                    messages[idx] = cur.copy(text = cur.text + update.text)
                                                }
                                                is AgentRunUpdate.Thinking -> {
                                                    messages[idx] = cur.copy(thinking = cur.thinking + update.text)
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                    val idx = messages.indexOfFirst { it.id == assistantId }
                                    if (idx >= 0 && messages[idx].text.isBlank()) {
                                        messages[idx] = messages[idx].copy(text = finalResponse)
                                    }
                                    if (currentVault != null) {
                                        sessions = runtime.listSessions(currentVault.id)
                                    }
                                }.onFailure { err ->
                                    onError(err.message ?: "Agent request failed")
                                }
                                isRunning = false
                            }
                        },
                    ) {
                        Text(if (isRunning) "Running..." else "Send")
                    }
                }
            }

            1 -> {
                var name by remember { mutableStateOf("") }
                var baseUrl by remember { mutableStateOf(ProviderPreset.OPENAI.defaultBaseUrl) }
                var apiKey by remember { mutableStateOf("") }
                var modelId by remember { mutableStateOf("gpt-4o-mini") }

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Add Remote Provider (OpenAI-compatible)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Connection Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("Base URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DesktopSecretTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = "API Key",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = modelId,
                        onValueChange = { modelId = it },
                        label = { Text("Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = providerRepo != null && name.isNotBlank() && modelId.isNotBlank(),
                            onClick = {
                                val repo = providerRepo ?: return@Button
                                scope.launch {
                                    val id = UUID.randomUUID().toString()
                                    val conn = ProviderConnection(
                                        id = id,
                                        name = name.trim(),
                                        preset = ProviderPreset.CUSTOM,
                                        baseUrl = baseUrl.trim(),
                                        apiKey = apiKey.trim(),
                                        models = listOf(ProviderModel(modelId.trim(), enabled = true)),
                                    )
                                    repo.saveConnection(conn)
                                    repo.selectModel(AgentModelChoice(id, modelId.trim(), ThinkingEffort.OFF))
                                    name = ""
                                    apiKey = ""
                                    onStatus("Saved provider ${conn.name}")
                                }
                            },
                        ) {
                            Text("Save & Select")
                        }
                        OutlinedButton(
                            enabled = providerRepo != null,
                            onClick = {
                                val repo = providerRepo ?: return@OutlinedButton
                                scope.launch {
                                    repo.selectModel(
                                        AgentModelChoice(
                                            connectionId = ON_DEVICE_CONNECTION_ID,
                                            modelId = localAiSettings.inferenceModelIdOverride.ifBlank { "local-model" },
                                        ),
                                    )
                                    onStatus("Selected Local Endpoint")
                                }
                            },
                        ) {
                            Text("Use Local Endpoint")
                        }
                    }

                    HorizontalDivider()
                    Text("Saved Providers (${connections.size})", style = MaterialTheme.typography.titleMedium)
                    connections.forEach { conn ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(conn.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${conn.effectiveBaseUrl()} (${conn.status})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = {
                                            val firstModel = conn.enabledModels.firstOrNull()?.id ?: return@TextButton
                                            scope.launch {
                                                providerRepo?.selectModel(
                                                    AgentModelChoice(conn.id, firstModel, ThinkingEffort.OFF),
                                                )
                                                onStatus("Selected ${conn.name} / $firstModel")
                                            }
                                        },
                                    ) {
                                        Text("Select")
                                    }
                                    TextButton(onClick = { providerRepo?.testConnection(conn.id) }) {
                                        Text("Test")
                                    }
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                providerRepo?.deleteConnection(conn.id)
                                                onStatus("Deleted ${conn.name}")
                                            }
                                        },
                                    ) {
                                        Text("Delete")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                var infUrl by remember(localAiSettings) { mutableStateOf(localAiSettings.inferenceBaseUrl) }
                var infKey by remember(localAiSettings) { mutableStateOf(localAiSettings.inferenceApiKey) }
                var infModel by remember(localAiSettings) { mutableStateOf(localAiSettings.inferenceModelIdOverride) }
                var infThinking by remember(localAiSettings) { mutableStateOf(localAiSettings.inferenceThinkingModels) }
                var embUrl by remember(localAiSettings) { mutableStateOf(localAiSettings.embeddingBaseUrl) }
                var embModel by remember(localAiSettings) { mutableStateOf(localAiSettings.embeddingModelId) }
                var embKey by remember(localAiSettings) { mutableStateOf(localAiSettings.embeddingApiKey) }
                var embDim by remember(localAiSettings) {
                    mutableStateOf(localAiSettings.embeddingDimensions.toString())
                }
                var testingInference by remember { mutableStateOf(false) }
                var testingEmbedding by remember { mutableStateOf(false) }
                var inferenceTestResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
                var embeddingTestResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Local OpenAI-Compatible Inference (Ollama / llama.cpp / LM Studio)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = infUrl,
                        onValueChange = { infUrl = it },
                        label = { Text("Inference Base URL (e.g. http://127.0.0.1:11434/v1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = infModel,
                        onValueChange = { infModel = it },
                        label = { Text("Model ID Override") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DesktopSecretTextField(
                        value = infKey,
                        onValueChange = { infKey = it },
                        label = "Inference API Key (optional)",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = infThinking,
                        onValueChange = { infThinking = it },
                        label = { Text("Thinking Models (comma-separated or *)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            enabled = !testingInference && infUrl.isNotBlank(),
                            onClick = {
                                testingInference = true
                                inferenceTestResult = null
                                onError(null)
                                scope.launch {
                                    val result = DesktopLocalAiConnectionTester.testInference(
                                        httpClient = graph.httpClient,
                                        config = DesktopLocalInferenceConfig(
                                            baseUrl = infUrl.trim(),
                                            apiKey = infKey.trim(),
                                            modelIdOverride = infModel.trim().ifEmpty { null },
                                        ),
                                    )
                                    result.onSuccess { message ->
                                        inferenceTestResult = true to message
                                        onStatus(message)
                                    }.onFailure { err ->
                                        val message = err.message ?: "Inference endpoint test failed"
                                        inferenceTestResult = false to message
                                        onError(message)
                                    }
                                    testingInference = false
                                }
                            },
                        ) {
                            Text(if (testingInference) "Testing..." else "Test Inference Endpoint")
                        }
                        inferenceTestResult?.let { (ok, message) ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                    }

                    HorizontalDivider()
                    Text("Local Embedding Endpoint (Semantic Search & Memory)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = embUrl,
                        onValueChange = { embUrl = it },
                        label = { Text("Embedding Base URL (e.g. http://127.0.0.1:11434/v1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = embModel,
                        onValueChange = { embModel = it },
                        label = { Text("Embedding Model ID (e.g. nomic-embed-text)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DesktopSecretTextField(
                        value = embKey,
                        onValueChange = { embKey = it },
                        label = "Embedding API Key (optional)",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = embDim,
                        onValueChange = { embDim = it },
                        label = { Text("Embedding Dimensions") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            enabled = !testingEmbedding && embUrl.isNotBlank() && embModel.isNotBlank(),
                            onClick = {
                                testingEmbedding = true
                                embeddingTestResult = null
                                onError(null)
                                scope.launch {
                                    val configuredDimensions = embDim.toIntOrNull()
                                        ?.takeIf { it > 0 }
                                        ?: EmbeddingRuntime.DIMENSIONS
                                    val result = DesktopLocalAiConnectionTester.testEmbedding(
                                        httpClient = graph.httpClient,
                                        config = DesktopEmbeddingConfig(
                                            baseUrl = embUrl.trim(),
                                            modelId = embModel.trim(),
                                            apiKey = embKey.trim(),
                                            dimensions = configuredDimensions,
                                        ),
                                    )
                                    result.onSuccess { check ->
                                        embeddingTestResult = true to check.message
                                        onStatus(check.message)
                                    }.onFailure { err ->
                                        val message = err.message ?: "Embedding endpoint test failed"
                                        embeddingTestResult = false to message
                                        onError(message)
                                    }
                                    testingEmbedding = false
                                }
                            },
                        ) {
                            Text(if (testingEmbedding) "Testing..." else "Test Embedding Endpoint")
                        }
                        embeddingTestResult?.let { (ok, message) ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                    }

                    Button(
                        enabled = localAiPreferences != null,
                        onClick = {
                            val prefs = localAiPreferences ?: return@Button
                            scope.launch {
                                runCatching {
                                    prefs.save(
                                        DesktopLocalAiSettings(
                                            inferenceBaseUrl = infUrl,
                                            inferenceApiKey = infKey,
                                            inferenceModelIdOverride = infModel,
                                            inferenceThinkingModels = infThinking,
                                            embeddingBaseUrl = embUrl,
                                            embeddingModelId = embModel,
                                            embeddingApiKey = embKey,
                                            embeddingDimensions = embDim.toIntOrNull()
                                                ?.takeIf { it > 0 }
                                                ?: EmbeddingRuntime.DIMENSIONS,
                                        ),
                                    )
                                    onStatus("Saved Desktop Local AI settings")
                                }.onFailure { err -> onError(err.message) }
                            }
                        },
                    ) {
                        Text("Save Local AI Settings")
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopSyncPane(
    graph: LoomaGraph,
    onBack: () -> Unit,
    onStatus: (String) -> Unit,
    onError: (String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val syncRepo = graph.syncRepository
    val syncStatus by (syncRepo?.status?.collectAsState(initial = null) ?: remember { mutableStateOf(null) })

    val config = syncStatus?.config ?: S3SyncConfig()
    var endpoint by remember(config) { mutableStateOf(config.endpoint) }
    var region by remember(config) { mutableStateOf(config.region) }
    var bucket by remember(config) { mutableStateOf(config.bucket) }
    var accessKey by remember(config) { mutableStateOf(config.accessKey) }
    var secretKey by remember(config) { mutableStateOf(config.secretKey) }
    var remotePrefix by remember(config) { mutableStateOf(config.remotePrefix) }
    var pathStyle by remember(config) { mutableStateOf(config.pathStyle) }
    var previewSummary by remember { mutableStateOf<String?>(null) }

    fun currentConfig() = S3SyncConfig(
        endpoint = endpoint.trim(),
        region = region.trim().ifEmpty { S3SyncConfig.DEFAULT_REGION },
        bucket = bucket.trim(),
        accessKey = accessKey.trim(),
        secretKey = secretKey.trim(),
        remotePrefix = remotePrefix.trim(),
        pathStyle = pathStyle,
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("Back") }
                Text("S3 Vault Sync", style = MaterialTheme.typography.titleLarge)
            }
            val activeWork = syncStatus?.activeWork
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeWork != null) {
                    OutlinedButton(
                        onClick = { scope.launch { syncRepo?.cancelSync() } },
                    ) {
                        Text("Cancel Sync")
                    }
                } else {
                    Button(
                        enabled = syncRepo != null,
                        onClick = {
                            val repo = syncRepo ?: return@Button
                            scope.launch {
                                onError(null)
                                runCatching {
                                    repo.saveConfig(currentConfig())
                                    repo.enqueueSync()
                                    onStatus("Enqueued vault sync")
                                }.onFailure { err -> onError(err.message ?: "Failed to start sync") }
                            }
                        },
                    ) {
                        Text("Sync Now")
                    }
                }
            }
        }

        HorizontalDivider()

        syncStatus?.activeWork?.let { work ->
            val label = when (work) {
                SyncActiveWork.Queued -> "Sync queued"
                is SyncActiveWork.Running -> "Syncing (${work.phase.name}): ${work.completed}/${work.total}"
            }
            Text(text = label, style = MaterialTheme.typography.labelLarge)
        }

        syncStatus?.lastState?.let { last ->
            Text(
                text = "Last sync: ${last.lastOutcome} (up ${last.lastUploaded}, down ${last.lastDownloaded}, conflicts ${last.lastConflicts})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            last.lastErrorMessage?.let { msg ->
                Text(text = msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }

        previewSummary?.let { summary ->
            Text(text = summary, style = MaterialTheme.typography.bodyMedium)
        }

        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it },
            label = { Text("S3 Endpoint URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = region,
            onValueChange = { region = it },
            label = { Text("Region") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = bucket,
            onValueChange = { bucket = it },
            label = { Text("Bucket") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = accessKey,
            onValueChange = { accessKey = it },
            label = { Text("Access Key") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        DesktopSecretTextField(
            value = secretKey,
            onValueChange = { secretKey = it },
            label = "Secret Key",
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = remotePrefix,
            onValueChange = { remotePrefix = it },
            label = { Text("Remote Prefix (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = pathStyle, onCheckedChange = { pathStyle = it })
            Text("Use path-style addressing", style = MaterialTheme.typography.bodyMedium)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = syncRepo != null,
                onClick = {
                    val repo = syncRepo ?: return@Button
                    scope.launch {
                        onError(null)
                        runCatching {
                            repo.saveConfig(currentConfig())
                            onStatus("Saved S3 sync configuration")
                        }.onFailure { err -> onError(err.message) }
                    }
                },
            ) {
                Text("Save Config")
            }
            OutlinedButton(
                enabled = syncRepo != null,
                onClick = {
                    val repo = syncRepo ?: return@OutlinedButton
                    scope.launch {
                        onError(null)
                        val result = repo.testConnection(currentConfig())
                        result.onSuccess { onStatus("S3 sync connection succeeded") }
                            .onFailure { err -> onError(err.message ?: "Connection failed") }
                    }
                },
            ) {
                Text("Test Connection")
            }
            OutlinedButton(
                enabled = syncRepo != null,
                onClick = {
                    val repo = syncRepo ?: return@OutlinedButton
                    scope.launch {
                        onError(null)
                        runCatching {
                            repo.saveConfig(currentConfig())
                            val preview = repo.previewFirstSync()
                            val plan = preview.plan
                            previewSummary =
                                "Preview: ${plan.uploadCount} upload(s), ${plan.downloadCount} download(s), ${plan.conflictCount} conflict(s), ${plan.skipped.size} skipped"
                        }.onFailure { err -> onError(err.message ?: "Preview failed") }
                    }
                },
            ) {
                Text("Preview Sync")
            }
        }
    }
}

@Composable
internal fun DesktopImageBedPane(
    graph: LoomaGraph,
    onBack: () -> Unit,
    onStatus: (String) -> Unit,
    onError: (String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val prefs = graph.imageBedPreferences
    val uploader = graph.s3ImageBedUploader
    val settings by (prefs?.settings?.collectAsState(initial = ImageBedSettings())
        ?: remember { mutableStateOf(ImageBedSettings()) })

    val conn = settings.s3.connection
    val opts = settings.s3.options
    var endpoint by remember(conn) { mutableStateOf(conn.endpoint) }
    var region by remember(conn) { mutableStateOf(conn.region) }
    var bucket by remember(conn) { mutableStateOf(conn.bucket) }
    var accessKey by remember(conn) { mutableStateOf(conn.accessKey) }
    var secretKey by remember(conn) { mutableStateOf(conn.secretKey) }
    var pathPrefix by remember(conn) { mutableStateOf(conn.pathPrefix) }
    var publicBaseUrl by remember(conn) { mutableStateOf(conn.publicBaseUrl) }
    var pathStyle by remember(conn) { mutableStateOf(conn.pathStyle) }
    var publicRead by remember(conn) { mutableStateOf(conn.publicRead) }
    var compressEnabled by remember(opts) { mutableStateOf(opts.compressEnabled) }
    var convertToWebp by remember(opts) { mutableStateOf(opts.convertToWebp) }

    fun currentConnection() = S3ConnectionConfig(
        endpoint = endpoint.trim(),
        region = region.trim().ifEmpty { S3ConnectionConfig.DEFAULT_REGION },
        bucket = bucket.trim(),
        accessKey = accessKey.trim(),
        secretKey = secretKey.trim(),
        pathPrefix = pathPrefix.trim(),
        publicBaseUrl = publicBaseUrl.trim(),
        pathStyle = pathStyle,
        publicRead = publicRead,
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("Back") }
                Text("Image Bed Settings", style = MaterialTheme.typography.titleLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val isLocal = settings.target == ImageUploadTarget.LocalAttachment
                if (isLocal) {
                    Button(onClick = {}) { Text("Local Attachment") }
                    OutlinedButton(
                        onClick = { scope.launch { prefs?.saveTarget(ImageUploadTarget.ImageBed) } },
                    ) {
                        Text("S3 Image Bed")
                    }
                } else {
                    OutlinedButton(
                        onClick = { scope.launch { prefs?.saveTarget(ImageUploadTarget.LocalAttachment) } },
                    ) {
                        Text("Local Attachment")
                    }
                    Button(onClick = {}) { Text("S3 Image Bed") }
                }
            }
        }

        HorizontalDivider()

        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it },
            label = { Text("S3 Endpoint URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = region,
            onValueChange = { region = it },
            label = { Text("Region") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = bucket,
            onValueChange = { bucket = it },
            label = { Text("Bucket") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = accessKey,
            onValueChange = { accessKey = it },
            label = { Text("Access Key") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        DesktopSecretTextField(
            value = secretKey,
            onValueChange = { secretKey = it },
            label = "Secret Key",
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pathPrefix,
            onValueChange = { pathPrefix = it },
            label = { Text("Path Prefix (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = publicBaseUrl,
            onValueChange = { publicBaseUrl = it },
            label = { Text("Public Base URL (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = pathStyle, onCheckedChange = { pathStyle = it })
                Text("Path-style", style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = publicRead, onCheckedChange = { publicRead = it })
                Text("Public-read ACL", style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = compressEnabled, onCheckedChange = { compressEnabled = it })
                Text("Compress", style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = convertToWebp, onCheckedChange = { convertToWebp = it })
                Text("Convert to WebP", style = MaterialTheme.typography.bodyMedium)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = prefs != null,
                onClick = {
                    val targetPrefs = prefs ?: return@Button
                    scope.launch {
                        onError(null)
                        runCatching {
                            targetPrefs.saveS3Connection(currentConnection())
                            targetPrefs.updateS3Options { current ->
                                current.copy(
                                    compressEnabled = compressEnabled,
                                    convertToWebp = convertToWebp,
                                )
                            }
                            onStatus("Saved Image Bed configuration")
                        }.onFailure { err -> onError(err.message) }
                    }
                },
            ) {
                Text("Save Settings")
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        onError(null)
                        runCatching {
                            uploader.testConnection(currentConnection())
                            onStatus("Image Bed S3 connection succeeded")
                        }.onFailure { err -> onError(err.message ?: "Connection failed") }
                    }
                },
            ) {
                Text("Test Connection")
            }
        }
    }
}

@Composable
internal fun DesktopSecretTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) {
                Text(if (visible) "Hide" else "Show")
            }
        },
        modifier = modifier,
    )
}
