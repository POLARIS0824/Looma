package com.example.looma.feature.agent.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.agent_choose_model
import com.example.looma.shared.resources.agent_configure_button
import com.example.looma.shared.resources.agent_empty_choose_model
import com.example.looma.shared.resources.agent_empty_no_model
import com.example.looma.shared.resources.agent_empty_scope
import com.example.looma.shared.resources.agent_empty_title
import com.example.looma.shared.resources.agent_history_title
import com.example.looma.shared.resources.agent_new_chat
import com.example.looma.shared.resources.agent_open_config
import com.example.looma.shared.resources.agent_skills_title
import com.example.looma.shared.resources.agent_title
import com.example.looma.shared.resources.app_name
import com.example.looma.shared.resources.ic_history
import com.example.looma.shared.resources.ic_more_vert
import com.example.looma.shared.resources.ic_neurology
import com.example.looma.shared.resources.ic_new_chat
import com.example.looma.shared.resources.ic_sparkle
import com.example.looma.shared.resources.models_imported_name
import com.example.looma.shared.resources.models_on_device_label
import com.example.looma.shared.resources.provider_edit_more
import com.example.looma.core.model.NoteId
import com.example.looma.core.ui.components.DelayedLoadingIndicator
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.agent.domain.AgentMessageRole
import com.example.looma.feature.agent.domain.AgentModelLabel
import com.example.looma.feature.agent.domain.AgentModelOption
import com.example.looma.feature.agent.domain.AgentUiState
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.agent.ui.components.AgentComposer
import com.example.looma.feature.agent.ui.components.AgentConversation
import com.example.looma.feature.agent.ui.components.AgentHistorySheet
import com.example.looma.feature.agent.ui.components.AgentModelSheet
import com.example.looma.feature.agent.ui.components.AgentQuestionLimit
import com.example.looma.feature.agent.ui.components.AgentSaveDialog
import com.example.looma.feature.agent.ui.components.AgentSkillsSheet

@Composable
internal fun AgentRoute(
    viewModel: AgentViewModel,
    onOpenSaved: (NoteId) -> Unit,
    onManageProviders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AgentScreen(
        state = state,
        onOpenModelSheet = viewModel::openModelSheet,
        onDismissModelSheet = viewModel::dismissModelSheet,
        onOpenHistorySheet = viewModel::openHistorySheet,
        onDismissHistorySheet = viewModel::dismissHistorySheet,
        onSelectSession = viewModel::selectSession,
        onDeleteSession = viewModel::deleteSession,
        onOpenSkillsSheet = viewModel::openSkillsSheet,
        onDismissSkillsSheet = viewModel::dismissSkillsSheet,
        onToggleSkill = viewModel::toggleSkill,
        onSelectModel = viewModel::selectModel,
        onSetEffort = viewModel::setEffort,
        onManageProviders = onManageProviders,
        onSend = viewModel::send,
        onCancel = viewModel::cancelResponse,
        onNewChat = viewModel::clearConversation,
        onRetry = viewModel::retryLast,
        onSaveAnswer = viewModel::saveAnswer,
        onOpenSaved = onOpenSaved,
        modifier = modifier,
    )
}

@Composable
internal fun AgentScreen(
    state: AgentUiState,
    onOpenModelSheet: () -> Unit,
    onDismissModelSheet: () -> Unit,
    onOpenHistorySheet: () -> Unit,
    onDismissHistorySheet: () -> Unit,
    onSelectSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onOpenSkillsSheet: () -> Unit,
    onDismissSkillsSheet: () -> Unit,
    onToggleSkill: (String, Boolean) -> Unit,
    onSelectModel: (AgentModelOption) -> Unit,
    onSetEffort: (ThinkingEffort) -> Unit,
    onManageProviders: () -> Unit,
    onSend: (String) -> Unit,
    onCancel: () -> Unit,
    onNewChat: () -> Unit,
    onRetry: () -> Unit,
    onSaveAnswer: (messageId: Long, title: String) -> Unit,
    onOpenSaved: (NoteId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val input = rememberTextFieldState()
    var saveTarget by rememberSaveable { mutableStateOf<Long?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val configured = state.selection != null
    val modelName = state.selection?.let { selection ->
        when (val label = selection.displayLabel) {
            AgentModelLabel.OnDevice -> stringResource(Res.string.models_on_device_label)
            AgentModelLabel.ImportedModel -> stringResource(Res.string.models_imported_name)
            is AgentModelLabel.Text -> label.value
        }
    }.orEmpty()
    val busy = state.running || state.savingAnswer
    val firstUserMessage = state.messages.firstOrNull { it.role == AgentMessageRole.USER }?.text
    val topBarTitle = firstUserMessage?.replace('\n', ' ') ?: stringResource(Res.string.agent_title)
    val dismissKeyboard = {
        focus.clearFocus(force = true)
        keyboard?.hide()
    }
    val openModels = {
        dismissKeyboard()
        onOpenModelSheet()
    }
    val openProviders = {
        dismissKeyboard()
        onManageProviders()
    }
    val openHistory = {
        dismissKeyboard()
        onOpenHistorySheet()
    }
    val openSkills = {
        dismissKeyboard()
        onOpenSkillsSheet()
    }

    if (state.showModelSheet) {
        AgentModelSheet(
            models = state.models,
            selection = state.selection,
            onSelect = onSelectModel,
            onEffort = onSetEffort,
            onManageProviders = {
                onDismissModelSheet()
                openProviders()
            },
            onDismiss = onDismissModelSheet,
        )
    }

    if (state.showHistorySheet) {
        AgentHistorySheet(
            sessions = state.sessions,
            currentSessionId = state.currentSessionId,
            busy = busy,
            onSelect = onSelectSession,
            onDelete = onDeleteSession,
            onDismiss = onDismissHistorySheet,
        )
    }

    if (state.showSkillsSheet) {
        AgentSkillsSheet(
            skills = state.skills,
            busy = busy,
            onToggle = onToggleSkill,
            onDismiss = onDismissSkillsSheet,
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = LoomaTokens.colors.page,
        topBar = {
            TopAppBar(
                title = { Text(topBarTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = LoomaTokens.colors.page,
                    scrolledContainerColor = LoomaTokens.colors.page,
                ),
                actions = {
                    IconButton(
                        onClick = openHistory,
                        enabled = !busy,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_history),
                            contentDescription = stringResource(Res.string.agent_history_title),
                        )
                    }
                    if (state.messages.isNotEmpty() && !busy) {
                        IconButton(onClick = onNewChat, shapes = IconButtonDefaults.shapes()) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_new_chat),
                                contentDescription = stringResource(Res.string.agent_new_chat),
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = !busy,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_more_vert),
                                contentDescription = stringResource(Res.string.provider_edit_more),
                            )
                        }
                        DropdownMenuPopup(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.agent_skills_title)) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(Res.drawable.ic_sparkle),
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        openSkills()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.agent_open_config)) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(Res.drawable.ic_neurology),
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        openProviders()
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (configured && state.loaded) {
                AgentComposer(
                    input = input,
                    model = modelName,
                    running = state.running,
                    busy = state.savingAnswer,
                    sheetOpen = state.showModelSheet,
                    onSend = {
                        val question = input.text.toString()
                        if (question.isNotBlank() && question.length <= AgentQuestionLimit && !busy) {
                            onSend(question)
                            input.clearText()
                            focus.clearFocus()
                        }
                    },
                    onStop = onCancel,
                    onModel = openModels,
                )
            }
        },
    ) { padding ->
        when {
            !state.loaded -> AgentLoading(padding)
            state.messages.isEmpty() -> AgentEmpty(
                vaultName = state.vaultName.ifBlank { stringResource(Res.string.app_name) },
                configured = configured,
                hasModels = state.models.isNotEmpty(),
                onConfigure = if (state.models.isNotEmpty()) openModels else openProviders,
                contentPadding = padding,
            )
            else -> AgentConversation(
                messages = state.messages,
                running = state.running,
                savingAnswer = state.savingAnswer,
                saveFailure = state.answerSaveFailure,
                modelName = modelName,
                onRetry = onRetry,
                onSaveMessage = { saveTarget = it.id },
                onOpenSaved = onOpenSaved,
                contentPadding = padding,
            )
        }
    }

    val messageToSave = saveTarget?.let { id ->
        state.messages.firstOrNull {
            it.id == id && it.role == AgentMessageRole.ASSISTANT && it.text.isNotBlank()
        }
    }
    if (messageToSave != null) {
        val defaultTitle = remember(messageToSave.id) {
            val index = state.messages.indexOfFirst { it.id == messageToSave.id }
            val prompt = state.messages.take(index.coerceAtLeast(0))
                .lastOrNull { it.role == AgentMessageRole.USER }
                ?.text
            (prompt ?: messageToSave.text).lineSequence().firstOrNull().orEmpty().trim().take(72)
        }
        AgentSaveDialog(
            answer = messageToSave.text,
            defaultTitle = defaultTitle,
            busy = state.savingAnswer || state.running,
            onSave = { title ->
                onSaveAnswer(messageToSave.id, title)
                saveTarget = null
            },
            onDismiss = { saveTarget = null },
        )
    }
}

@Composable
private fun AgentLoading(contentPadding: PaddingValues) {
    Box(
        modifier = Modifier.fillMaxSize().padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        DelayedLoadingIndicator(loading = true, size = 40.dp)
    }
}

@Composable
private fun AgentEmpty(
    vaultName: String,
    configured: Boolean,
    hasModels: Boolean,
    onConfigure: () -> Unit,
    contentPadding: PaddingValues,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(contentPadding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = PageMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = pageMargin())
                    .padding(vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(Res.string.agent_empty_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall.copy(lineBreak = LineBreak.Heading),
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(Res.string.agent_empty_scope, vaultName),
                    style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (!configured) {
                    Text(
                        stringResource(
                            if (hasModels) Res.string.agent_empty_choose_model else Res.string.agent_empty_no_model,
                        ),
                        style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    FilledTonalButton(onClick = onConfigure, shapes = ButtonDefaults.shapes()) {
                        Text(
                            stringResource(
                                if (hasModels) Res.string.agent_choose_model else Res.string.agent_configure_button,
                            ),
                        )
                    }
                }
            }
        }
    }
}
