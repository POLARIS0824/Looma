package com.example.looma.feature.note.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.desktop_status_saved_note
import com.example.looma.shared.resources.editor_back
import com.example.looma.shared.resources.editor_encoding_readonly
import com.example.looma.shared.resources.editor_load_failed
import com.example.looma.shared.resources.editor_reload
import com.example.looma.shared.resources.editor_rename_blocked
import com.example.looma.shared.resources.editor_rename_failed
import com.example.looma.shared.resources.editor_rename_invalid
import com.example.looma.shared.resources.editor_rename_links
import com.example.looma.shared.resources.editor_rename_links_failed
import com.example.looma.shared.resources.editor_rename_stalled
import com.example.looma.shared.resources.editor_rename_taken
import com.example.looma.shared.resources.editor_too_large
import com.example.looma.shared.resources.note_image_error_network
import com.example.looma.shared.resources.note_image_error_not_configured
import com.example.looma.shared.resources.note_image_error_rejected
import com.example.looma.shared.resources.note_image_error_storage
import com.example.looma.shared.resources.note_image_error_too_large
import com.example.looma.shared.resources.note_image_error_unknown
import com.example.looma.shared.resources.note_image_error_unsupported
import com.example.looma.shared.resources.note_link_missing
import com.example.looma.shared.resources.note_passage_changed
import com.example.looma.core.model.NoteId
import com.example.looma.core.note.resolveImageSource
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.core.ui.components.rememberPlatformNotice
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.DesktopShortcutHandler
import com.example.looma.core.ui.input.LocalDesktopShortcutRegistry
import com.example.looma.core.ui.markdown.ImageSourceResolver
import com.example.looma.core.ui.markdown.LocalImageSourceResolver
import com.example.looma.core.ui.notecard.sharedCardBounds
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.markdown.MarkdownCheckbox
import com.example.looma.core.ui.markdown.PreparedMarkdown
import com.example.looma.core.ui.markdown.prepareMarkdown
import com.example.looma.core.ui.markdown.prepareMarkdownOpening
import com.example.looma.feature.imagebed.api.ImageInsertFailure
import com.example.looma.feature.note.api.NoteInsertion
import com.example.looma.feature.note.api.NoteSnapshot
import com.example.looma.feature.note.api.NoteWeaveHost
import com.example.looma.feature.note.api.WeaveResult
import com.example.looma.feature.note.domain.FenceIndex
import com.example.looma.feature.note.domain.MarkdownEditing
import com.example.looma.feature.note.domain.MarkdownFormatState
import com.example.looma.feature.note.domain.TextSelection
import com.example.looma.feature.note.domain.ToolbarItem
import com.example.looma.feature.note.domain.WikiLinkMatcher
import com.example.looma.feature.note.ui.components.NoteLeaveDialog
import com.example.looma.feature.note.ui.components.NoteLoadMessageScreen
import com.example.looma.feature.note.ui.components.NoteLoadingScreen
import com.example.looma.feature.note.ui.components.NoteNavigator
import com.example.looma.feature.note.ui.components.NoteSaveBanner
import com.example.looma.feature.note.ui.components.NoteStatusScaffold
import com.example.looma.feature.note.ui.components.NoteTopBar
import com.example.looma.feature.note.ui.editor.EditorMediaPasteItem
import com.example.looma.feature.note.ui.editor.LocalDesktopNoteMediaDropHost
import com.example.looma.feature.note.ui.editor.NoteBodyEditor
import com.example.looma.feature.note.ui.editor.NoteBuffer
import com.example.looma.feature.note.ui.editor.NoteEditorController
import com.example.looma.core.ui.picker.rememberImagePicker
import com.example.looma.feature.imagebed.api.PickedMedia
import com.example.looma.feature.note.ui.editor.NoteFormatBar
import com.example.looma.feature.note.ui.editor.NoteTitleField
import com.example.looma.feature.note.ui.editor.WikiLinkPanel
import com.example.looma.feature.note.ui.read.NoteReadBody
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
fun NoteRoute(
    viewModel: NoteViewModel,
    onNavigateUp: () -> Unit,
    onOpenNote: (NoteId) -> Unit,
    modifier: Modifier = Modifier,
    weave: @Composable (NoteWeaveHost) -> Unit = {},
    onBindLifecycleGuard: ((ActiveNoteLifecycleGuard?) -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navigateUp by rememberUpdatedState(onNavigateUp)
    var leftHandled by remember { mutableStateOf(false) }
    val handleNavigateUp = {
        if (!leftHandled) {
            leftHandled = true
            navigateUp()
        }
    }
    val latestHandleNavigateUp by rememberUpdatedState(handleNavigateUp)
    if (state.leave == NoteLeave.Left) {
        LaunchedEffect(Unit) {
            latestHandleNavigateUp()
        }
    }
    val showNotice = rememberPlatformNotice()
    val export = rememberDraftExport { message, _ ->
        showNotice(message)
    }
    val titleBuffer = rememberSaveable(saver = TextFieldState.Saver) { TextFieldState() }
    val buffer = viewModel.buffer
    val controller = remember(buffer) { NoteEditorController(buffer) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val requestGuardedLeave = {
        viewModel.requestLeave(
            clearFocus = {
                focusManager.clearFocus(force = true)
                controller.clearFocus()
                keyboard?.hide()
            },
            onLeft = latestHandleNavigateUp,
        )
    }
    val latestRequestGuardedLeave by rememberUpdatedState(requestGuardedLeave)

    if (onBindLifecycleGuard != null) {
        val guard = remember(viewModel) {
            object : ActiveNoteLifecycleGuard {
                override val leaveState: NoteLeave
                    get() = viewModel.uiState.value.leave

                override fun requestLeave() {
                    latestRequestGuardedLeave()
                }

                override fun onBackground() {
                    viewModel.onBackground()
                }
            }
        }
        DisposableEffect(guard, onBindLifecycleGuard) {
            onBindLifecycleGuard(guard)
            onDispose {
                onBindLifecycleGuard(null)
            }
        }
    }

    val navTransition = LocalNavAnimatedContentScope.current.transition
    val editorActive = !navTransition.isRunning && navTransition.currentState == EnterExitState.Visible

    val pickImage = rememberImagePicker(
        onPicked = { picked ->
            viewModel.insertImage(
                PickedMedia(
                    bytes = picked.bytes,
                    displayName = picked.displayName,
                    mimeType = picked.mimeType,
                ),
            ) {
                controller.requestFocus()
            }
        },
        onTooLarge = {
            viewModel.reportImageInsertFailure(ImageInsertFailure.ImageTooLarge)
        },
        onError = { detail ->
            viewModel.reportImageInsertFailure(ImageInsertFailure.Storage, detail)
        },
    )

    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onStart() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.onBackground() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onBackground() }

    val sharedModifier = modifier.sharedCardBounds(
        key = state.noteId,
        isExpanded = true,
    )

    Box(
        modifier = sharedModifier
            .fillMaxSize()
            .background(LoomaTokens.colors.noteCanvas),
    ) {
        when (val load = state.load) {
            NoteLoad.Loading -> NoteLoadingScreen(
                onNavigateUp = handleNavigateUp,
                modifier = Modifier.fillMaxSize(),
            )

            is NoteLoad.ReadOnly -> NoteStatusScaffold(handleNavigateUp, Modifier.fillMaxSize()) { padding ->
                Column(
                    Modifier
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = pageMargin()),
                ) {
                    Text(
                        text = stringResource(Res.string.editor_encoding_readonly),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    SelectionContainer {
                        Text(load.preview)
                    }
                }
            }

            NoteLoad.Failed -> NoteLoadMessageScreen(
                title = stringResource(Res.string.editor_load_failed),
                onNavigateUp = handleNavigateUp,
                actionLabel = stringResource(Res.string.editor_reload),
                onAction = viewModel::load,
                modifier = Modifier.fillMaxSize(),
            )

            NoteLoad.TooLarge -> NoteLoadMessageScreen(
                title = stringResource(Res.string.editor_too_large),
                onNavigateUp = handleNavigateUp,
                actionLabel = stringResource(Res.string.editor_back),
                onAction = handleNavigateUp,
                modifier = Modifier.fillMaxSize(),
            )

            NoteLoad.Missing -> NoteLoadMessageScreen(
                title = stringResource(Res.string.editor_load_failed),
                onNavigateUp = handleNavigateUp,
                actionLabel = stringResource(Res.string.editor_back),
                onAction = handleNavigateUp,
                modifier = Modifier.fillMaxSize(),
            )

            NoteLoad.Ready -> {
                val imageContext = state.imageContext
                val resolver = remember(imageContext) {
                    imageContext?.let { ctx ->
                        ImageSourceResolver { link, retry ->
                            resolveImageSource(ctx.vaultRoot, ctx.noteFile, link, refreshAttachments = retry)
                        }
                    } ?: ImageSourceResolver.None
                }
                CompositionLocalProvider(LocalImageSourceResolver provides resolver) {
                    NoteWorkspace(
                        viewModel = viewModel,
                        state = state,
                        controller = controller,
                        titleBuffer = titleBuffer,
                        onCommitTitle = viewModel::commitTitle,
                        onNoticeShown = viewModel::onNoticeShown,
                        onRequestLeave = { clearFocus ->
                            viewModel.requestLeave(clearFocus = clearFocus, onLeft = handleNavigateUp)
                        },
                        onRetrySave = viewModel::retrySave,
                        onOverwrite = viewModel::overwrite,
                        onReloadFromDisk = viewModel::reloadFromDisk,
                        onOpenNote = onOpenNote,
                        weave = weave,
                        onPickImage = pickImage,
                        onExport = { export(state.fileName, buffer.snapshot()) },
                        editorActive = editorActive,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (state.leave == NoteLeave.Blocked) {
        NoteLeaveDialog(
            state = state,
            onRetry = { viewModel.saveThenLeave(force = false, onLeft = handleNavigateUp) },
            onOverwrite = { viewModel.saveThenLeave(force = true, onLeft = handleNavigateUp) },
            onDiscard = { viewModel.discardAndLeave(onLeft = handleNavigateUp) },
            onDismiss = viewModel::dismissLeaveBlocked,
        )
    }
}

@Composable
private fun NoteWorkspace(
    viewModel: NoteViewModel,
    state: NoteUiState,
    controller: NoteEditorController,
    titleBuffer: TextFieldState,
    onCommitTitle: (String) -> Unit,
    onNoticeShown: (NoteNotice) -> Unit,
    onRequestLeave: (() -> Unit) -> Unit,
    onRetrySave: () -> Unit,
    onOverwrite: () -> Unit,
    onReloadFromDisk: () -> Unit,
    onOpenNote: (NoteId) -> Unit,
    onPickImage: () -> Unit,
    onExport: () -> Unit = {},
    weave: @Composable (NoteWeaveHost) -> Unit = {},
    editorActive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val buffer = controller.buffer
    val formatState = remember(buffer) { mutableStateOf(MarkdownFormatState()) }
    var mode by rememberSaveable {
        mutableStateOf(
            if (state.passageStart != null) NoteMode.Read else NoteMode.Edit,
        )
    }
    val fences = remember(buffer) { FenceIndex() }
    if (mode == NoteMode.Edit && editorActive) {
        LaunchedEffect(buffer) {
            snapshotFlow { FormatSelectionKey(buffer.version, buffer.selection) }.collectLatest { (version, selection) ->
                delay(48)
                if (buffer.version != version) return@collectLatest
                val currentSelection = buffer.selection
                val targetSelection = if (currentSelection == selection) selection else currentSelection
                formatState.value = MarkdownEditing.formatState(
                    buffer,
                    TextSelection(targetSelection.start, targetSelection.end),
                    fences,
                )
            }
        }
    }
    var passageOpened by rememberSaveable(state.passageStart) { mutableStateOf(false) }
    var linkPanelOpen by rememberSaveable { mutableStateOf(false) }
    var initialTitleFocusTaken by rememberSaveable { mutableStateOf(false) }
    val modeScroll = rememberNoteModeScrollState(controller)
    val readScroll = modeScroll.readScroll
    val weaveHost = remember(viewModel, modeScroll) {
        object : NoteWeaveHost {
            override val currentNoteId: NoteId
                get() = viewModel.currentNoteId

            override fun snapshot(): NoteSnapshot = viewModel.snapshot()

            override suspend fun commit(base: NoteSnapshot, insertion: NoteInsertion): WeaveResult =
                viewModel.commit(base, insertion)
        }
    }
    val titleFocus = remember { FocusRequester() }
    var isTitleFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val snackbarHostState = remember { SnackbarHostState() }
    val mediaDropHost = LocalDesktopNoteMediaDropHost.current
    val shortcutRegistry = LocalDesktopShortcutRegistry.current
    val handleInsertMediaBatch: (List<EditorMediaPasteItem>) -> Unit = remember(viewModel, controller) {
        { items ->
            viewModel.insertMediaBatch(items) {
                controller.requestFocus()
            }
        }
    }
    DisposableEffect(mediaDropHost, handleInsertMediaBatch, mode, editorActive) {
        if (mediaDropHost != null && mode == NoteMode.Edit && editorActive) {
            mediaDropHost.register(handleInsertMediaBatch)
        }
        onDispose {
            mediaDropHost?.unregister(handleInsertMediaBatch)
        }
    }
    val motion = MaterialTheme.motionScheme
    val modeEnter = fadeIn(motion.defaultEffectsSpec())
    val modeExit = fadeOut(motion.fastEffectsSpec())
    val appBarState = rememberTopAppBarState()
    val appBarScroll = TopAppBarDefaults.pinnedScrollBehavior(
        scrollableState = readScroll,
        state = appBarState,
    )
    val scope = rememberCoroutineScope()
    val clearEditorFocus: (Boolean, Boolean) -> Unit = { force, hideKeyboard ->
        focusManager.clearFocus(force = force)
        controller.clearFocus()
        if (hideKeyboard) keyboard?.hide()
    }
    val showMissingLink: (String) -> Unit = { target ->
        scope.launch {
            snackbarHostState.showSnackbar(getString(Res.string.note_link_missing, target))
        }
    }
    val leaveWorkspace = {
        onRequestLeave {
            clearEditorFocus(true, true)
        }
    }

    val onWikiLinkClick: (String) -> Unit = { target ->
        val id = state.wiki.resolve(target)
        if (id != null) {
            clearEditorFocus(true, true)
            onOpenNote(id)
        } else {
            showMissingLink(target)
        }
    }

    var previewState by remember(buffer) { mutableStateOf<VersionedPreview?>(null) }
    val preview = previewState?.prepared
    val latestClearEditorFocus by rememberUpdatedState(clearEditorFocus)
    val latestOnNoticeShown by rememberUpdatedState(onNoticeShown)
    val toggleMode: () -> Unit = {
        val next = modeScroll.prepareModeToggle(mode, preview, state.showInlineTitle)
        if (next == NoteMode.Read) {
            clearEditorFocus(true, true)
            if (previewState?.version != buffer.version) previewState = null
        }
        mode = next
    }
    val latestToggleMode by rememberUpdatedState(toggleMode)
    val latestOnRetrySave by rememberUpdatedState(onRetrySave)
    val latestFileName by rememberUpdatedState(state.fileName)
    val latestTitleFocused by rememberUpdatedState(isTitleFocused)
    val shortcutHandler = remember(scope, snackbarHostState) {
        DesktopShortcutHandler { shortcut ->
            when (shortcut) {
                DesktopShortcut.Save -> {
                    latestOnRetrySave()
                    val fileName = latestFileName
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(
                            getString(Res.string.desktop_status_saved_note, fileName),
                        )
                    }
                    true
                }
                DesktopShortcut.ToggleEditMode -> {
                    latestToggleMode()
                    true
                }
                DesktopShortcut.SelectAll -> latestTitleFocused
                else -> false
            }
        }
    }
    DisposableEffect(shortcutRegistry, shortcutHandler, editorActive) {
        if (shortcutRegistry != null && editorActive) {
            shortcutRegistry.register(shortcutHandler)
        }
        onDispose {
            shortcutRegistry?.unregister(shortcutHandler)
        }
    }

    if (editorActive) {
        LaunchedEffect(buffer, mode) {
            snapshotFlow {
                if (mode == NoteMode.Edit && buffer.length >= LARGE_NOTE_READ_THRESHOLD) null
                else buffer.version
            }.collectLatest { version ->
                if (version == null) return@collectLatest
                prepareNotePreview(
                    buffer = buffer,
                    mode = mode,
                    version = version,
                    currentPreview = { previewState },
                    onPreviewUpdate = { previewState = it },
                )
            }
        }
    }

    LaunchedEffect(mode) {
        appBarState.contentOffset = if (mode == NoteMode.Edit) -controller.totalScrollOffsetY else 0f
        if (mode == NoteMode.Read) {
            linkPanelOpen = false
            latestClearEditorFocus(false, true)
        }
    }

    val passageStart = state.passageStart
    if (passageStart != null && !passageOpened && editorActive) {
        LaunchedEffect(passageStart, previewState, mode, state.showInlineTitle) {
            val reading = (previewState?.takeIf { it.version == buffer.version }?.prepared as? PreparedMarkdown.Ready)
                ?: return@LaunchedEffect
            if (mode == NoteMode.Read) {
                modeScroll.openPassage(passageStart, reading, state.showInlineTitle)
            }
            passageOpened = true
        }
    }

    val request = modeScroll.pendingModeScroll
    val requestedPreview = if (request?.isReadRequest == true) preview else null
    if (request != null) {
        LaunchedEffect(request, requestedPreview, state.showInlineTitle) {
            modeScroll.applyPendingScroll(request, requestedPreview, state.showInlineTitle)
        }
    }

    val currentNotice = state.notices.firstOrNull()
    if (currentNotice != null) {
        LaunchedEffect(currentNotice) {
            val text = when (currentNotice) {
                is NoteNotice.TitleFailed -> titleErrorText(currentNotice.error)
                is NoteNotice.ImageFailed -> imageErrorText(currentNotice.failure, currentNotice.detail)
                is NoteNotice.Renamed -> if (currentNotice.linksFailed > 0) {
                    getString(Res.string.editor_rename_links_failed, currentNotice.linksFailed)
                } else {
                    getString(Res.string.editor_rename_links, currentNotice.linksUpdated)
                }
                NoteNotice.PassageChanged -> getString(Res.string.note_passage_changed)
            }
            snackbarHostState.showSnackbar(text)
            latestOnNoticeShown(currentNotice)
        }
    }

    val titleError = (currentNotice as? NoteNotice.TitleFailed)?.error

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(appBarScroll.nestedScrollConnection),
        containerColor = LoomaTokens.colors.noteCanvas,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.windowInsetsPadding(
                    WindowInsets.ime.exclude(ScaffoldDefaults.contentWindowInsets),
                ),
            )
        },
        topBar = {
            NoteTopBar(
                mode = mode,
                onNavigateUp = leaveWorkspace,
                actions = {
                    NoteNavigator(
                        snapshot = { buffer.snapshot() },
                        prepared = preview as? PreparedMarkdown.Ready,
                    ) { source, range ->
                        if (source == buffer.snapshot()) {
                            modeScroll.navigateToRange(mode, source, range)
                        }
                    }
                    weave(weaveHost)
                },
                onToggleMode = toggleMode,
                scrollBehavior = appBarScroll,
                title = {
                    if (!state.showInlineTitle) {
                        if (mode == NoteMode.Edit) {
                            NoteTitleField(
                                buffer = titleBuffer,
                                fileName = state.fileName,
                                isNewNote = state.isNewNote,
                                isRenaming = state.isRenaming,
                                textStyle = MaterialTheme.typography.titleMediumEmphasized,
                                focusRequester = titleFocus,
                                onCommit = onCommitTitle,
                                onFocusChange = { isTitleFocused = it },
                                requestInitialFocus = state.isNewNote && !initialTitleFocusTaken,
                                onInitialFocusShown = { initialTitleFocusTaken = true },
                                error = titleError,
                                onDone = { controller.requestFocus() },
                            )
                        } else {
                            Text(
                                text = state.fileName,
                                style = MaterialTheme.typography.titleMediumEmphasized,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        val topHorizontalPadding = PaddingValues(
            top = innerPadding.calculateTopPadding(),
            start = innerPadding.calculateStartPadding(layoutDirection),
            end = innerPadding.calculateEndPadding(layoutDirection),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(topHorizontalPadding)
                .consumeWindowInsets(topHorizontalPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NoteSaveBanner(
                state = state,
                onRetry = onRetrySave,
                onExport = onExport,
                onReload = onReloadFromDisk,
                onOverwrite = onOverwrite,
            )

            AnimatedContent(
                targetState = mode,
                modifier = Modifier.weight(1f),
                transitionSpec = { modeEnter togetherWith modeExit using null },
                label = "note-mode",
            ) { shownMode ->
                when (shownMode) {
                    NoteMode.Read -> {
                        val currentPreview = previewState
                        val renderedPreview = currentPreview?.prepared
                        val previewIsCurrent = currentPreview != null && currentPreview.version == buffer.version
                        val canShowPreview = when (renderedPreview) {
                            is PreparedMarkdown.Opening ->
                                modeScroll.canShowOpeningPreview(
                                    previewIsCurrent = previewIsCurrent,
                                    passageReady = state.passageStart == null || passageOpened,
                                )
                            else -> true
                        }
                        NoteReadBody(
                            preview = renderedPreview.takeIf { canShowPreview },
                            previewIsCurrent = previewIsCurrent,
                            scrollState = readScroll,
                            wiki = state.wiki,
                            onWikiLinkClick = onWikiLinkClick,
                            onOpenNote = onOpenNote,
                            onMissingLink = showMissingLink,
                            title = if (state.showInlineTitle) {
                                {
                                    Text(
                                        text = state.fileName,
                                        style = MaterialTheme.typography.headlineLargeEmphasized,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            onCheckboxToggle = { rendered, position, checked ->
                                if (
                                    rendered.source == buffer.snapshot() &&
                                    rendered.index.checkboxes.any { it.range.first == position && it.checked != checked }
                                ) {
                                    buffer.replaceRange(
                                        start = position,
                                        end = position + MarkdownCheckbox.MARKER_LENGTH,
                                        replacement = if (checked) MarkdownCheckbox.CHECKED else MarkdownCheckbox.UNCHECKED,
                                        newSelection = buffer.selection,
                                    )
                                }
                            },
                            contentPadding = PaddingValues(
                                start = pageMargin(),
                                end = pageMargin(),
                                top = 8.dp,
                                bottom = innerPadding.calculateBottomPadding() + 16.dp,
                            ),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    NoteMode.Edit -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        NoteBodyEditor(
                            controller = controller,
                            active = editorActive,
                            onScrollChanged = { offsetY ->
                                appBarState.contentOffset = -offsetY.toFloat()
                            },
                            hideUntilScrolled = modeScroll.pendingModeScroll is ModeScrollRequest.Edit,
                            onPasteMedia = handleInsertMediaBatch,
                            header = if (state.showInlineTitle) {
                                {
                                    NoteTitleField(
                                        buffer = titleBuffer,
                                        fileName = state.fileName,
                                        isNewNote = state.isNewNote,
                                        isRenaming = state.isRenaming,
                                        textStyle = MaterialTheme.typography.headlineLargeEmphasized,
                                        focusRequester = titleFocus,
                                        onCommit = onCommitTitle,
                                        onFocusChange = { focused ->
                                            isTitleFocused = focused
                                            if (focused) controller.expandHeader()
                                        },
                                        requestInitialFocus = state.isNewNote && !initialTitleFocusTaken,
                                        onInitialFocusShown = { initialTitleFocusTaken = true },
                                        error = titleError,
                                        onDone = { controller.requestFocus() },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp, bottom = 8.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                        if (linkPanelOpen) {
                            WikiLinkPanel(
                                candidates = state.wiki.linkables,
                                onPick = { note ->
                                    buffer.insertAtSelection("[[${WikiLinkMatcher.referenceFor(note, state.wiki.linkables)}]]")
                                    linkPanelOpen = false
                                    controller.requestFocus()
                                },
                                onDismiss = {
                                    linkPanelOpen = false
                                    controller.requestFocus()
                                },
                            )
                        }
                        NoteEditFormatBar(
                            formatState = formatState,
                            toolbarOrder = state.toolbarOrder,
                            controller = controller,
                            isUploadingImage = state.isInsertingImage,
                            wikiLinkOpen = linkPanelOpen,
                            onWikiLink = {
                                linkPanelOpen = !linkPanelOpen
                                if (linkPanelOpen) {
                                    clearEditorFocus(false, false)
                                } else {
                                    controller.requestFocus()
                                }
                            },
                            onInsertImage = onPickImage,
                        )
                    }
                }
            }
        }
    }
}

private suspend fun titleErrorText(error: NoteTitleError): String = when (error) {
    NoteTitleError.InvalidName -> getString(Res.string.editor_rename_invalid)
    NoteTitleError.NameTaken -> getString(Res.string.editor_rename_taken)
    NoteTitleError.Stalled -> getString(Res.string.editor_rename_stalled)
    NoteTitleError.Blocked -> getString(Res.string.editor_rename_blocked)
    NoteTitleError.Failed -> getString(Res.string.editor_rename_failed)
}

private suspend fun imageErrorText(
    failure: ImageInsertFailure,
    detail: String?,
): String = when (failure) {
    ImageInsertFailure.NotConfigured -> getString(Res.string.note_image_error_not_configured)
    ImageInsertFailure.Unsupported -> getString(Res.string.note_image_error_unsupported)
    ImageInsertFailure.ImageTooLarge -> getString(Res.string.note_image_error_too_large)
    ImageInsertFailure.Storage -> getString(Res.string.note_image_error_storage)
    ImageInsertFailure.Network -> getString(Res.string.note_image_error_network)
    ImageInsertFailure.Rejected -> getString(
        Res.string.note_image_error_rejected,
        detail.orEmpty(),
    )
    ImageInsertFailure.Unknown -> getString(Res.string.note_image_error_unknown)
}

private data class FormatSelectionKey(
    val version: Long,
    val selection: TextRange,
)

internal data class VersionedPreview(
    val version: Long,
    val prepared: PreparedMarkdown,
)

internal suspend fun prepareNotePreview(
    buffer: NoteBuffer,
    mode: NoteMode,
    version: Long,
    currentPreview: () -> VersionedPreview?,
    onPreviewUpdate: (VersionedPreview) -> Unit,
    idleDelayMillis: Long = READ_PREVIEW_IDLE_MILLIS,
    prepareOpening: suspend (String) -> PreparedMarkdown.Opening? = ::prepareMarkdownOpening,
    prepareFull: suspend (String) -> PreparedMarkdown = ::prepareMarkdown,
) {
    val current = currentPreview()
    if (current != null && current.version == version && current.prepared !is PreparedMarkdown.Opening) {
        return
    }
    if (mode == NoteMode.Edit) {
        delay(idleDelayMillis)
        if (buffer.version != version || buffer.length >= LARGE_NOTE_READ_THRESHOLD) {
            return
        }
    }
    val currentAfterDelay = currentPreview()
    if (
        currentAfterDelay != null &&
        currentAfterDelay.version == version &&
        currentAfterDelay.prepared !is PreparedMarkdown.Opening
    ) {
        return
    }
    val sourceVersion = buffer.version
    if (mode == NoteMode.Edit && sourceVersion != version) {
        return
    }
    val source = buffer.snapshot()
    if (
        currentAfterDelay != null &&
        currentAfterDelay.prepared.source == source &&
        currentAfterDelay.prepared !is PreparedMarkdown.Opening
    ) {
        onPreviewUpdate(VersionedPreview(sourceVersion, currentAfterDelay.prepared))
        return
    }
    if (
        source.length >= LARGE_NOTE_READ_THRESHOLD &&
        (currentAfterDelay == null || currentAfterDelay.prepared is PreparedMarkdown.Failed)
    ) {
        prepareOpening(source)?.let { onPreviewUpdate(VersionedPreview(sourceVersion, it)) }
    }
    onPreviewUpdate(VersionedPreview(sourceVersion, prepareFull(source)))
}

internal const val LARGE_NOTE_READ_THRESHOLD = 256 * 1024
internal const val READ_PREVIEW_IDLE_MILLIS = 1_500L

@Composable
private fun NoteEditFormatBar(
    formatState: State<MarkdownFormatState>,
    toolbarOrder: List<ToolbarItem>,
    controller: NoteEditorController,
    isUploadingImage: Boolean,
    wikiLinkOpen: Boolean,
    onWikiLink: () -> Unit,
    onInsertImage: () -> Unit,
) {
    val buffer = controller.buffer
    NoteFormatBar(
        formatState = formatState.value,
        toolbarOrder = toolbarOrder,
        canUndo = buffer.canUndo,
        canRedo = buffer.canRedo,
        isUploadingImage = isUploadingImage,
        wikiLinkOpen = wikiLinkOpen,
        onCommand = { command ->
            buffer.apply(command)
            controller.requestFocus()
        },
        onUndo = {
            buffer.undo()
            controller.requestFocus()
        },
        onRedo = {
            buffer.redo()
            controller.requestFocus()
        },
        onWikiLink = onWikiLink,
        onInsertImage = onInsertImage,
    )
}
