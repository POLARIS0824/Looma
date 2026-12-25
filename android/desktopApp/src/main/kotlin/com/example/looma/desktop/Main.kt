package com.example.looma.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.example.looma.LoomaGraph
import com.example.looma.core.locale.AppLanguage
import com.example.looma.core.locale.AppLocalePreferences
import com.example.looma.core.locale.ProvideAppLocale
import com.example.looma.core.locale.createDesktopLocaleDataStore
import com.example.looma.core.ui.theme.LoomaTheme
import com.example.looma.core.vault.VaultStatus
import com.example.looma.core.work.ActiveBackgroundWork
import com.example.looma.core.work.BackgroundWorkStatus
import com.example.looma.core.work.DesktopWorkRunner
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.app_name
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

fun main() = application {
    val defaultVaultDir = remember { File(System.getProperty("user.home"), "Looma") }
    val (graph, vaultProvider) = remember { createDesktopGraph(defaultVaultDir) }
    val workRunner = remember { DesktopWorkRunner(parentScope = graph.appScope) }
    val localePreferences = remember {
        val prefsFile = File(File(System.getProperty("user.home"), ".looma"), "looma_locale.preferences_pb")
        AppLocalePreferences(createDesktopLocaleDataStore(prefsFile))
    }
    val language by localePreferences.language.collectAsState(initial = AppLanguage.System)

    Window(
        onCloseRequest = {
            workRunner.close()
            exitApplication()
        },
        title = "Looma",
    ) {
        ProvideAppLocale(language = language) {
            LoomaTheme {
                DesktopShell(
                    graph = graph,
                    vaultProvider = vaultProvider,
                    activeWorkFlow = workRunner.activeWork,
                )
            }
        }
    }
}

@Composable
fun DesktopShell(
    graph: LoomaGraph,
    vaultProvider: DesktopVaultProvider,
    activeWorkFlow: StateFlow<List<ActiveBackgroundWork>> = remember { MutableStateFlow(emptyList()) },
) {
    val scope = rememberCoroutineScope()
    val vaultStatus by vaultProvider.status.collectAsState()
    val listing by graph.noteIndex.listing.collectAsState()
    val activeWork by activeWorkFlow.collectAsState()
    var pathInput by remember {
        mutableStateOf((vaultStatus as? VaultStatus.Ready)?.vault?.rootPath.orEmpty())
    }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(Res.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = pathInput,
                    onValueChange = { pathInput = it },
                    label = { Text("Vault directory") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        val initial = pathInput.takeIf { it.isNotBlank() }?.let(::File)
                        vaultProvider.pickDirectory(initial)?.let { selected ->
                            pathInput = selected.path
                            scope.launch {
                                errorMessage = null
                                val problem = vaultProvider.connectValidated(selected)
                                if (problem != null) {
                                    errorMessage = problem.toString()
                                } else {
                                    graph.noteIndex.refresh(force = true)
                                }
                            }
                        }
                    },
                ) {
                    Text("Browse")
                }
                Button(
                    onClick = {
                        scope.launch {
                            errorMessage = null
                            val problem = vaultProvider.connectValidated(File(pathInput))
                            if (problem != null) {
                                errorMessage = problem.toString()
                            } else {
                                graph.noteIndex.refresh(force = true)
                            }
                        }
                    },
                ) {
                    Text("Open & Scan")
                }
            }

            errorMessage?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            val notes = listing?.items.orEmpty()
            Text(
                text = "Indexed notes: ${notes.size}",
                style = MaterialTheme.typography.titleMedium,
            )

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(notes, key = { it.id.path.relativePath }) { note ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = note.title,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = note.id.path.relativePath,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            if (activeWork.isNotEmpty()) {
                DesktopWorkStatusBar(
                    items = activeWork,
                    onCancel = { item -> scope.launch { item.cancel() } },
                )
            }
        }
    }
}

@Composable
private fun DesktopWorkStatusBar(
    items: List<ActiveBackgroundWork>,
    onCancel: (ActiveBackgroundWork) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (item in items) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val detail = when (val status = item.status) {
                                BackgroundWorkStatus.Queued -> "Queued"
                                is BackgroundWorkStatus.Running -> {
                                    val label = status.label
                                    when {
                                        status.total > 0 && label != null ->
                                            "$label (${status.completed}/${status.total})"
                                        status.total > 0 -> "${status.completed}/${status.total}"
                                        label != null -> label
                                        else -> "Running"
                                    }
                                }
                            }
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = { onCancel(item) }) {
                            Text("Cancel")
                        }
                    }
                    when (val status = item.status) {
                        is BackgroundWorkStatus.Running if status.total > 0 -> {
                            LinearProgressIndicator(
                                progress = { (status.completed.toFloat() / status.total).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        else -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}
