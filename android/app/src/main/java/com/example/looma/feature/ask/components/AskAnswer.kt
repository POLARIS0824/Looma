package com.example.looma.feature.ask.components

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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.looma.R
import com.example.looma.data.assistant.runtime.LlmError
import com.example.looma.domain.model.NoteId
import com.example.looma.feature.ask.AskIssue
import com.example.looma.feature.ask.AskStatus
import com.example.looma.feature.ask.ChatMessage
import com.example.looma.feature.ask.ChatRole
import com.example.looma.feature.ask.ChatToolCall
import com.example.looma.ui.components.DelayedLoadingIndicator
import com.example.looma.ui.components.ErrorBanner
import com.example.looma.ui.components.LoomaIcon
import com.example.looma.ui.components.PageMaxWidth
import com.example.looma.ui.components.pageMargin
import com.example.looma.ui.markdown.LoomaMarkdown
import com.example.looma.ui.markdown.MarkdownDensity
import com.example.looma.ui.theme.LoomaTheme
import org.json.JSONException
import org.json.JSONObject

private fun Modifier.pageColumn(margin: Dp): Modifier =
    widthIn(max = PageMaxWidth).fillMaxWidth().padding(horizontal = margin)

@Composable
internal fun AskEmpty(
    vaultName: String,
    hasModel: Boolean,
    issue: AskIssue?,
    onManageModels: () -> Unit,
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
                Modifier.pageColumn(pageMargin()).padding(vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.ask_empty_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall.copy(lineBreak = LineBreak.Heading),
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(R.string.ask_empty_scope, vaultName),
                    style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (!hasModel && !WindowInsets.isImeVisible) {
                    Text(
                        stringResource(R.string.ask_empty_no_model),
                        style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    FilledTonalButton(onClick = onManageModels, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.models_manage))
                    }
                }
                issue?.let { AskIssueBanner(it, onManageModels = onManageModels) }
            }
        }
    }
}

private fun LazyListState.isAtBottom(): Boolean {
    if (!canScrollForward) return true
    val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull() ?: return true
    if (lastVisible.index < layoutInfo.totalItemsCount - 1) return false
    val viewportBottom = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    return (lastVisible.offset + lastVisible.size) <= viewportBottom + 8
}

@Composable
internal fun AskConversation(
    messages: List<ChatMessage>,
    status: AskStatus?,
    saving: Boolean,
    busy: Boolean,
    compacted: Boolean,
    issue: AskIssue?,
    onSaveMessage: (ChatMessage) -> Unit,
    onOpenSaved: (NoteId) -> Unit,
    onRetry: () -> Unit,
    onManageModels: () -> Unit,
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
    val lastToolCallsCount = lastMessage?.toolCalls?.size ?: 0
    val hasProgressItem = saving || status != null
    LaunchedEffect(messages.size) {
        stickToBottom = true
    }
    LaunchedEffect(messages.size, lastTextLength, lastThinkingLength, lastToolCallsCount, status, hasProgressItem) {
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
        if (compacted) {
            item(key = "compaction_notice") {
                Text(
                    stringResource(R.string.ask_context_compacted),
                    modifier = Modifier.pageColumn(pageMargin()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        itemsIndexed(messages, key = { _, msg -> msg.id }) { index, message ->
            val isLast = index == messages.lastIndex
            when (message.role) {
                ChatRole.User -> UserBubble(message.text)
                ChatRole.Assistant -> AssistantMessage(
                    message = message,
                    isLast = isLast,
                    busy = busy,
                    onSave = { onSaveMessage(message) },
                    onOpenSaved = onOpenSaved,
                    onRetry = onRetry,
                )
            }
        }

        if (saving || status != null) {
            item(key = "progress") {
                Row(
                    Modifier.pageColumn(pageMargin()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DelayedLoadingIndicator(loading = true, size = 32.dp)
                    Text(
                        when {
                            saving -> stringResource(R.string.ask_saving)
                            status is AskStatus.ToolCalling -> toolActionLabel(status.toolName)
                            status is AskStatus.Compacting -> stringResource(R.string.ask_compacting)
                            else -> stringResource(R.string.ask_thinking_chat)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (issue != null) {
            item(key = "issue") {
                Box(Modifier.pageColumn(pageMargin())) {
                    AskIssueBanner(
                        issue = issue,
                        onRetry = onRetry.takeIf { issue == AskIssue.Run || issue == AskIssue.Timeout },
                        onManageModels = onManageModels,
                    )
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
                text,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun AssistantMessage(
    message: ChatMessage,
    isLast: Boolean,
    busy: Boolean,
    onSave: () -> Unit,
    onOpenSaved: (NoteId) -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        Modifier.pageColumn(pageMargin()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (message.thinking.isNotBlank()) {
            ThinkingSection(
                thinking = message.thinking,
                isStreaming = message.isStreaming,
                hasAnswerText = message.text.isNotBlank(),
            )
        }

        if (message.toolCalls.isNotEmpty()) {
            ToolCallsSection(toolCalls = message.toolCalls)
        }

        if (message.text.isNotBlank()) {
            LoomaMarkdown(
                markdown = message.text,
                density = MarkdownDensity.Comfortable,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (!message.isStreaming) {
            val error = message.error
            if (error != null) {
                val detail = when (error) {
                    is LlmError.Failed -> error.message
                    is LlmError.AuthFailed -> error.message
                    else -> null
                }
                val errorText = detail?.takeIf { it.isNotBlank() } ?: stringResource(error.messageRes())
                if (isLast) {
                    ErrorBanner(
                        message = errorText,
                        actionLabel = stringResource(R.string.ask_retry),
                        onAction = onRetry,
                        actionEnabled = !busy,
                    )
                } else {
                    ErrorBanner(message = errorText)
                }
            } else if (message.text.isNotBlank()) {
                val meta = message.meta
                if (meta != null) {
                    val origin = stringResource(meta.originLabelRes())
                    val reason = meta.reason
                    val label = if (reason != null) {
                        stringResource(R.string.ask_origin_with_reason, origin, stringResource(reason.labelRes()))
                    } else {
                        origin
                    }
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val saved = message.savedNoteId
                    IconButton(
                        onClick = { if (saved == null) onSave() else onOpenSaved(saved) },
                        enabled = !busy,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        LoomaIcon(
                            if (saved == null) R.drawable.ic_note_add else R.drawable.ic_note,
                            stringResource(if (saved == null) R.string.ask_save_note else R.string.ask_open_saved),
                        )
                    }
                    if (isLast) {
                        IconButton(onClick = onRetry, enabled = !busy, shapes = IconButtonDefaults.shapes()) {
                            LoomaIcon(R.drawable.ic_retry, stringResource(R.string.ask_retry))
                        }
                    }
                }
            }
        }
    }
}

private fun LlmError.messageRes(): Int = when (this) {
    LlmError.Offline -> R.string.ask_error_offline
    LlmError.OnDeviceUnavailable -> R.string.ask_error_on_device_unavailable
    LlmError.OnDeviceBusy -> R.string.ask_error_on_device_busy
    LlmError.OnDeviceDeclined -> R.string.ask_nano_cannot_answer
    LlmError.ContextTooLong -> R.string.ask_error_context_too_long
    LlmError.AppCheckFailed -> R.string.ask_error_app_check
    LlmError.QuotaExceeded -> R.string.ask_error_quota
    is LlmError.AuthFailed -> R.string.ask_model_failed
    is LlmError.Failed -> R.string.ask_model_failed
}

@Composable
private fun AskIssueBanner(
    issue: AskIssue,
    onRetry: (() -> Unit)? = null,
    onManageModels: (() -> Unit)? = null,
) {
    val message = stringResource(
        when (issue) {
            AskIssue.Run -> R.string.ask_run_failed
            AskIssue.Timeout -> R.string.ask_timeout
            AskIssue.NoModel -> R.string.ask_no_model_selected
            AskIssue.ModelUnavailable -> R.string.ask_model_unavailable_body
            AskIssue.Save -> R.string.ask_save_failed
        },
    )
    when {
        issue == AskIssue.NoModel && onManageModels != null -> {
            ErrorBanner(message = message, actionLabel = stringResource(R.string.models_manage), onAction = onManageModels)
        }
        issue == AskIssue.ModelUnavailable && onManageModels != null -> {
            ErrorBanner(
                message = message,
                actionLabel = stringResource(R.string.ask_model_unavailable_action),
                onAction = onManageModels,
            )
        }
        onRetry != null -> {
            ErrorBanner(message = message, actionLabel = stringResource(R.string.ask_retry), onAction = onRetry)
        }
        else -> {
            ErrorBanner(message = message)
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
                LoomaIcon(
                    iconRes = R.drawable.ic_neurology,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.ask_thinking_process),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                LoomaIcon(
                    iconRes = R.drawable.ic_expand_more,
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
private fun ToolCallsSection(toolCalls: List<ChatToolCall>) {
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
                LoomaIcon(
                    iconRes = when {
                        anyRunning -> R.drawable.ic_sparkle
                        anyError -> R.drawable.ic_warning
                        else -> R.drawable.ic_check
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (anyError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.ask_tools_used_count, toolCalls.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                LoomaIcon(
                    iconRes = R.drawable.ic_expand_more,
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
                    toolCalls.forEach { call ->
                        ToolCallItem(call)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolCallItem(call: ChatToolCall) {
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
                LoomaIcon(
                    iconRes = when {
                        call.isRunning -> R.drawable.ic_sparkle
                        call.isError -> R.drawable.ic_warning
                        else -> R.drawable.ic_check
                    },
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (call.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = toolActionLabel(call.toolName),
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
                        text = stringResource(R.string.ask_tool_failed),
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

@Composable
private fun toolActionLabel(toolName: String): String = when (toolName.trim().lowercase().replace("-", "_")) {
    "search_vault" -> stringResource(R.string.ask_tool_searching_vault)
    "keyword_search" -> stringResource(R.string.ask_tool_keyword_search)
    "list_notes" -> stringResource(R.string.ask_tool_list_notes)
    "read_note" -> stringResource(R.string.ask_tool_read_note)
    "get_note_links" -> stringResource(R.string.ask_tool_get_note_links)
    "create_note" -> stringResource(R.string.ask_tool_create_note)
    "load_skill" -> stringResource(R.string.ask_tool_load_skill)
    "retrieve_context" -> stringResource(R.string.ask_tool_retrieve_context)
    else -> stringResource(R.string.ask_tool, toolName)
}

private fun extractToolPreview(argumentsJson: String): String {
    if (argumentsJson.isBlank() || argumentsJson == "{}") return ""
    return try {
        val obj = JSONObject(argumentsJson)
        val keys = listOf("query", "path", "title", "skill_name", "folder", "tag")
        for (key in keys) {
            if (!obj.isNull(key)) {
                val value = obj.optString(key, "").trim()
                if (value.isNotEmpty()) return value
            }
        }
        ""
    } catch (_: JSONException) {
        ""
    }
}

@Preview(name = "思考与工具调用", showBackground = true)
@Composable
private fun AskThinkingAndToolsPreview() {
    LoomaTheme(dynamicColor = false) {
        AskConversation(
            messages = listOf(
                ChatMessage(
                    id = "u1",
                    role = ChatRole.User,
                    text = "帮我总结一下最近关于项目架构的笔记",
                ),
                ChatMessage(
                    id = "a1",
                    role = ChatRole.Assistant,
                    text = "正在整理笔记中的架构结论，先检索相关文档并核对链接关系。",
                    thinking = "需要先通过语义检索定位架构相关笔记，再读取正文并提取核心决策。",
                    toolCalls = listOf(
                        ChatToolCall(
                            id = "t1",
                            toolName = "search_vault",
                            argumentsJson = """{"query":"项目架构"}""",
                            output = "找到 3 篇相关笔记：Architecture.md、SyncDesign.md、Notes.md",
                            isRunning = false,
                        ),
                        ChatToolCall(
                            id = "t2",
                            toolName = "read_note",
                            argumentsJson = """{"path":"Architecture.md"}""",
                            isRunning = true,
                        ),
                    ),
                    isStreaming = true,
                ),
            ),
            status = AskStatus.ToolCalling("read_note"),
            saving = false,
            busy = true,
            compacted = false,
            issue = null,
            onSaveMessage = {},
            onOpenSaved = {},
            onRetry = {},
            onManageModels = {},
            contentPadding = PaddingValues(16.dp),
        )
    }
}
