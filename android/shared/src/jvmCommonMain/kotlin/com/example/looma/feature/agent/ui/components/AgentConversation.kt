package com.example.looma.feature.agent.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.agent_generated_with
import com.example.looma.shared.resources.agent_open_saved
import com.example.looma.shared.resources.agent_retry
import com.example.looma.shared.resources.agent_save_note
import com.example.looma.shared.resources.agent_saving_answer
import com.example.looma.shared.resources.agent_stopped
import com.example.looma.shared.resources.agent_thinking
import com.example.looma.shared.resources.agent_thinking_process
import com.example.looma.shared.resources.agent_tool_failed
import com.example.looma.shared.resources.agent_tools_used_count
import com.example.looma.shared.resources.ic_check
import com.example.looma.shared.resources.ic_expand_more
import com.example.looma.shared.resources.ic_neurology
import com.example.looma.shared.resources.ic_note
import com.example.looma.shared.resources.ic_note_add
import com.example.looma.shared.resources.ic_retry
import com.example.looma.shared.resources.ic_sparkle
import com.example.looma.shared.resources.ic_warning
import com.example.looma.core.model.NoteId
import com.example.looma.core.ui.components.DelayedLoadingIndicator
import com.example.looma.core.ui.components.ErrorBanner
import com.example.looma.core.ui.components.ErrorBannerAction
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.feature.agent.domain.AgentMessage
import com.example.looma.feature.agent.domain.AgentMessageRole
import com.example.looma.feature.agent.domain.AgentToolCall
import com.example.looma.feature.agent.domain.AgentFailure

private fun Modifier.pageColumn(margin: Dp): Modifier =
    widthIn(max = PageMaxWidth).fillMaxWidth().padding(horizontal = margin)

private fun LazyListState.isAtBottom(): Boolean {
    if (!canScrollForward) return true
    val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull() ?: return true
    if (lastVisible.index < layoutInfo.totalItemsCount - 1) return false
    val viewportBottom = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    return (lastVisible.offset + lastVisible.size) <= viewportBottom + 8
}

@Composable
internal fun AgentConversation(
    messages: List<AgentMessage>,
    running: Boolean,
    savingAnswer: Boolean,
    saveFailure: AgentFailure?,
    modelName: String,
    onRetry: () -> Unit,
    onSaveMessage: (AgentMessage) -> Unit,
    onOpenSaved: (NoteId) -> Unit,
    contentPadding: PaddingValues,
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val bottomPaddingPx = with(density) { (contentPadding.calculateBottomPadding() + 16.dp).roundToPx() }
    val currentBottomPaddingPx by rememberUpdatedState(bottomPaddingPx)
    var stickToBottom by remember { mutableStateOf(true) }
    var programmaticScroll by remember { mutableStateOf(false) }

    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
            )
        }.collect {
            if (!programmaticScroll) {
                stickToBottom = listState.isAtBottom()
            }
        }
    }

    LaunchedEffect(listState) {
        var previousBottomPaddingPx = currentBottomPaddingPx
        snapshotFlow { currentBottomPaddingPx }.collect { newBottomPaddingPx ->
            val delta = newBottomPaddingPx - previousBottomPaddingPx
            previousBottomPaddingPx = newBottomPaddingPx
            if (delta > 0 && stickToBottom) {
                programmaticScroll = true
                try {
                    listState.scrollBy(delta.toFloat())
                } finally {
                    programmaticScroll = false
                }
            }
        }
    }

    val lastMessage = messages.lastOrNull()
    val lastTextLength = lastMessage?.text?.length ?: 0
    val lastThinkingLength = lastMessage?.thinking?.length ?: 0
    val lastTools = lastMessage?.tools
    val lastToolsCount = lastTools?.size ?: 0
    val hasProgressItem = running || savingAnswer
    LaunchedEffect(messages.size) {
        stickToBottom = true
    }
    LaunchedEffect(messages.size, lastTextLength, lastThinkingLength, lastTools, lastToolsCount, running, hasProgressItem, savingAnswer) {
        if (messages.isNotEmpty() && stickToBottom) {
            programmaticScroll = true
            try {
                val targetIndex = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                listState.scrollToItem(targetIndex, Int.MAX_VALUE)
            } finally {
                programmaticScroll = false
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
            val isLast = index == messages.lastIndex
            when (message.role) {
                AgentMessageRole.USER -> UserBubble(message.text)
                AgentMessageRole.ASSISTANT -> AssistantMessage(
                    message = message,
                    isLast = isLast,
                    running = running && isLast,
                    busy = running || savingAnswer,
                    modelName = modelName,
                    onRetry = if (isLast) onRetry else null,
                    onSave = { onSaveMessage(message) },
                    onOpenSaved = onOpenSaved,
                )
            }
        }

        if (running || savingAnswer) {
            item(key = "progress") {
                Row(
                    Modifier.pageColumn(pageMargin()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DelayedLoadingIndicator(loading = true, size = 32.dp)
                    val runningTool = lastMessage?.tools?.lastOrNull { it.isRunning }?.name
                    Text(
                        when {
                            savingAnswer -> stringResource(Res.string.agent_saving_answer)
                            runningTool != null -> agentToolLabel(runningTool)
                            else -> stringResource(Res.string.agent_thinking)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (saveFailure != null) {
            item(key = "save_failure") {
                Box(Modifier.pageColumn(pageMargin())) {
                    ErrorBanner(message = agentFailureText(saveFailure))
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(Modifier.pageColumn(pageMargin()), horizontalArrangement = Arrangement.End) {
        Surface(
            modifier = Modifier.padding(start = 48.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.large,
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun AssistantMessage(
    message: AgentMessage,
    isLast: Boolean,
    running: Boolean,
    busy: Boolean,
    modelName: String,
    onRetry: (() -> Unit)?,
    onSave: () -> Unit,
    onOpenSaved: (NoteId) -> Unit,
) {
    Column(
        Modifier.pageColumn(pageMargin()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (message.thinking.isNotBlank()) {
            ThinkingSection(
                thinking = message.thinking,
                isStreaming = running,
                hasAnswerText = message.text.isNotBlank(),
            )
        }
        if (message.tools.isNotEmpty()) {
            ToolCallsSection(toolCalls = message.tools)
        }
        if (message.text.isNotBlank()) {
            AgentMarkdown(
                markdown = message.text,
                isStreaming = running,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!running) {
            val failure = message.failure
            if (failure != null) {
                ErrorBanner(
                    message = agentFailureText(failure),
                    actions = if (isLast && onRetry != null) {
                        {
                            ErrorBannerAction(
                                label = stringResource(Res.string.agent_retry),
                                onClick = onRetry,
                                enabled = !busy,
                            )
                        }
                    } else {
                        null
                    },
                )
            } else if (message.cancelled) {
                Text(
                    text = stringResource(Res.string.agent_stopped),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AgentAnswerActions(
                    message = message,
                    onSave = onSave,
                    onOpenSaved = onOpenSaved,
                    onRetry = onRetry,
                    enabled = !busy,
                )
            } else if (message.text.isNotBlank()) {
                Text(
                    text = stringResource(Res.string.agent_generated_with, modelName),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AgentAnswerActions(
                    message = message,
                    onSave = onSave,
                    onOpenSaved = onOpenSaved,
                    onRetry = onRetry,
                    enabled = !busy,
                )
            }
        }
    }
}

@Composable
private fun AgentAnswerActions(
    message: AgentMessage,
    onSave: () -> Unit,
    onOpenSaved: (NoteId) -> Unit,
    onRetry: (() -> Unit)?,
    enabled: Boolean,
) {
    val saved = message.savedNoteId
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(
            onClick = { if (saved == null) onSave() else onOpenSaved(saved) },
            enabled = enabled,
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                painter = painterResource(if (saved == null) Res.drawable.ic_note_add else Res.drawable.ic_note),
                contentDescription = stringResource(
                    if (saved == null) Res.string.agent_save_note else Res.string.agent_open_saved,
                ),
            )
        }
        if (onRetry != null) {
            IconButton(
                onClick = onRetry,
                enabled = enabled,
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_retry),
                    contentDescription = stringResource(Res.string.agent_retry),
                )
            }
        }
    }
}


@Composable
private fun ThinkingSection(
    thinking: String,
    isStreaming: Boolean,
    hasAnswerText: Boolean,
) {
    val motion = MaterialTheme.motionScheme
    var userExpanded by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val expanded = userExpanded ?: (isStreaming && !hasAnswerText)
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motion.fastSpatialSpec(),
        label = "thinkingChevron",
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { userExpanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_neurology),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(Res.string.agent_thinking_process),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = painterResource(Res.drawable.ic_expand_more),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(chevronRotation),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
            ) {
                Text(
                    text = thinking.trim(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ToolCallsSection(toolCalls: List<AgentToolCall>) {
    val motion = MaterialTheme.motionScheme
    val anyRunning = toolCalls.any { it.isRunning }
    val anyError = toolCalls.any { it.isError }
    var userExpanded by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val expanded = userExpanded ?: anyRunning
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motion.fastSpatialSpec(),
        label = "toolsChevron",
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { userExpanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(
                        when {
                            anyRunning -> Res.drawable.ic_sparkle
                            anyError -> Res.drawable.ic_warning
                            else -> Res.drawable.ic_check
                        },
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (anyError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(Res.string.agent_tools_used_count, toolCalls.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = painterResource(Res.drawable.ic_expand_more),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(chevronRotation),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    toolCalls.forEach { call -> ToolCallItem(call) }
                }
            }
        }
    }
}

@Composable
private fun ToolCallItem(call: AgentToolCall) {
    var detailExpanded by rememberSaveable(call.id) { mutableStateOf(false) }
    val preview = remember(call.argumentsJson) { extractToolPreview(call.argumentsJson) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = !call.isRunning && (call.output != null || call.argumentsJson.isNotBlank())) {
                    detailExpanded = !detailExpanded
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(
                        when {
                            call.isRunning -> Res.drawable.ic_sparkle
                            call.isError -> Res.drawable.ic_warning
                            else -> Res.drawable.ic_check
                        },
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (call.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = agentToolLabel(call.name),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (call.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (preview.isNotEmpty()) {
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (call.isError) {
                    Text(
                        text = stringResource(Res.string.agent_tool_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (detailExpanded) {
                val outputText = call.output?.trim().orEmpty()
                if (outputText.isNotEmpty()) {
                    val clipped = if (outputText.length > 500) outputText.take(500) + "…" else outputText
                    Text(
                        text = clipped,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (call.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
