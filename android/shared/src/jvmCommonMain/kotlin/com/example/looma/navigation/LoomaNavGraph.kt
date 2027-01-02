package com.example.looma.navigation

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberNavigationEventState
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventTransitionState.InProgress
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.looma.LaunchGate
import com.example.looma.LoomaAppContainer
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.core.ui.components.isCompactWindow
import com.example.looma.core.ui.components.isExpandedWindow
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.LocalDesktopShortcutRegistry
import com.example.looma.core.ui.input.desktopShortcuts
import com.example.looma.core.ui.navigation.ListDetailScene
import com.example.looma.core.ui.navigation.ListDetailSceneStrategy
import com.example.looma.core.ui.navigation.rememberListDetailSceneStrategy
import com.example.looma.core.ui.notecard.LocalSharedTransitionScope
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.vault.VaultStatus
import com.example.looma.feature.agent.ui.AgentRoute
import com.example.looma.feature.agent.ui.providers.ModelProviderEditRoute
import com.example.looma.feature.agent.ui.providers.ModelProvidersRoute
import com.example.looma.feature.home.HomeRoute
import com.example.looma.feature.home.trash.TrashRoute
import com.example.looma.feature.imagebed.ui.ImageBedSettingsRoute
import com.example.looma.feature.note.ui.ActiveNoteLifecycleGuard
import com.example.looma.feature.note.ui.NoteLeave
import com.example.looma.feature.note.ui.NoteRoute
import com.example.looma.feature.note.ui.NoteViewModel
import com.example.looma.feature.note.ui.settings.NoteEditorSettingsSection
import com.example.looma.feature.search.ui.home.HomeSearchField
import com.example.looma.feature.search.ui.home.HomeSearchOverlay
import com.example.looma.feature.search.ui.home.HomeSearchViewModel
import com.example.looma.feature.search.ui.home.rememberHomeSearchInputState
import com.example.looma.feature.search.ui.settings.SemanticSearchSettingsRoute
import com.example.looma.feature.search.ui.weave.WeaveAction
import com.example.looma.feature.settings.ui.AboutRoute
import com.example.looma.feature.settings.ui.SettingsRoute
import com.example.looma.feature.sync.ui.SyncSettingsRoute
import com.example.looma.feature.vault.VaultSetupRoute
import com.example.looma.feature.vault.VaultSetupViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class LoomaNavController {
    internal var onOpenNote: ((NoteId, Boolean, PassageAnchor?) -> Unit)? = null
    internal var onNavigateUp: (() -> Boolean)? = null
    internal var onPushRoute: ((LoomaRoute) -> Unit)? = null
    internal var externalNoteRefreshTick by mutableIntStateOf(0)
        private set

    var activeNoteGuard: ActiveNoteLifecycleGuard? = null
        private set
    var onActiveNoteLeaveStateChanged: ((NoteLeave) -> Unit)? = null
    var onActiveNoteLeft: (() -> Boolean)? = null

    fun openNote(noteId: NoteId, isNew: Boolean = false, passage: PassageAnchor? = null) {
        onOpenNote?.invoke(noteId, isNew, passage)
    }

    fun navigateUp() {
        onNavigateUp?.invoke()
    }

    fun tryNavigateUp(): Boolean = onNavigateUp?.invoke() == true

    fun openSettings() {
        onPushRoute?.invoke(LoomaRoute.Settings)
    }

    fun openVaultSetup() {
        onPushRoute?.invoke(LoomaRoute.VaultSetup)
    }

    fun notifyActiveNoteExternalChange() {
        externalNoteRefreshTick++
    }

    fun flushActiveNoteToBackground() {
        activeNoteGuard?.onBackground()
    }

    internal fun setActiveNoteGuard(guard: ActiveNoteLifecycleGuard) {
        activeNoteGuard = guard
    }

    internal fun clearActiveNoteGuard(guard: ActiveNoteLifecycleGuard) {
        if (activeNoteGuard === guard) {
            activeNoteGuard = null
        }
    }

    internal fun notifyActiveNoteLeaveState(leave: NoteLeave) {
        onActiveNoteLeaveStateChanged?.invoke(leave)
    }

    internal fun consumeActiveNoteLeft(): Boolean = onActiveNoteLeft?.invoke() == true
}

@Composable
fun LoomaNavGraph(
    app: LoomaAppContainer,
    launchGate: LaunchGate,
    appearanceLoaded: Boolean = true,
    navController: LoomaNavController? = null,
    modifier: Modifier = Modifier,
) {
    val status by app.vaults.status.collectAsStateWithLifecycle()
    val root = status.rootRoute()
    val readyVault = (status as? VaultStatus.Ready)?.vault

    if (root != null && appearanceLoaded) {
        LaunchedEffect(launchGate) {
            launchGate.release()
        }
    }
    if (root == null) {
        LoadingPage(modifier = modifier, loading = launchGate.isReleased)
        return
    }

    val backStack = rememberLoomaNavBackStack(root)
    val railState = rememberWideNavigationRailState()
    val compact = isCompactWindow()
    val expanded = isExpandedWindow()
    val scope = rememberCoroutineScope()

    if (root == LoomaRoute.VaultSetup && backStack.lastOrNull() != LoomaRoute.VaultSetup) {
        LaunchedEffect(root) {
            backStack.clear()
            backStack.add(LoomaRoute.VaultSetup)
        }
    }

    val motion = MaterialTheme.motionScheme
    val fadeMetadata = remember(motion) {
        metadata {
            put(NavDisplay.TransitionKey) {
                fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
            }
            put(NavDisplay.PopTransitionKey) {
                fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
            }
            put(NavDisplay.PredictivePopTransitionKey) {
                fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
            }
        }
    }
    val noteMetadata = remember(motion) {
        metadata {
            put(NavDisplay.TransitionKey) {
                fadeIn(motion.defaultEffectsSpec()) togetherWith
                    fadeOut(motion.slowEffectsSpec(), targetAlpha = 0.85f)
            }
            put(NavDisplay.PopTransitionKey) {
                fadeIn(motion.fastEffectsSpec(), initialAlpha = 0.85f) togetherWith
                    fadeOut(motion.defaultEffectsSpec())
            }
            put(NavDisplay.PredictivePopTransitionKey) {
                fadeIn(motion.defaultEffectsSpec(), initialAlpha = 0.85f) togetherWith
                    (scaleOut(
                        targetScale = 0.90f,
                        animationSpec = motion.defaultSpatialSpec(),
                    ) + fadeOut(motion.defaultEffectsSpec()))
            }
        }
    }

    val homeMetadata = remember(fadeMetadata) {
        fadeMetadata + ListDetailSceneStrategy.listPane()
    }
    val detailNoteMetadata = remember(noteMetadata) {
        noteMetadata + ListDetailSceneStrategy.detailPane()
    }

    var activeNoteGuard by remember { mutableStateOf<ActiveNoteLifecycleGuard?>(null) }
    var activeNoteLeaveState by remember { mutableStateOf(NoteLeave.Idle) }
    val leaveCoordinator = remember { ActiveNoteLeaveCoordinator() }
    val activeNoteVisitId = (backStack.lastOrNull() as? LoomaRoute.Note)?.visitId
    LaunchedEffect(activeNoteVisitId) {
        activeNoteLeaveState = NoteLeave.Idle
        leaveCoordinator.onActiveNoteChanged()
    }

    val pushRoute: (LoomaRoute) -> Unit = { target ->
        if (backStack.lastOrNull() != target) {
            backStack.add(target)
        }
    }
    val openNoteFromListOrExternal: (NoteId, Boolean, PassageAnchor?) -> Unit = { noteId, isNew, passage ->
        val activeNote = backStack.lastOrNull() as? LoomaRoute.Note
        val isSameSingleNote = expanded &&
            activeNote != null &&
            activeNote.noteId() == noteId &&
            !isNew &&
            passage == null &&
            backStack.count { it is LoomaRoute.Note } == 1
        if (!isSameSingleNote) {
            val target = LoomaRoute.Note.from(noteId, isNew = isNew, passage = passage)
            val navigate: () -> Unit = {
                if (expanded) {
                    backStack.replaceTopNotesWith(target)
                } else {
                    backStack.add(target)
                }
            }
            if (activeNote != null) {
                leaveCoordinator.requestNavigation(activeNoteGuard, navigate)
            } else {
                navigate()
            }
        }
    }
    val navigateUp: () -> Unit = {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        }
    }
    val guardedNavigateUp: () -> Boolean = {
        if (backStack.size > 1) {
            leaveCoordinator.cancelPendingAction()
            val guard = activeNoteGuard
            if (backStack.lastOrNull() is LoomaRoute.Note && guard != null) {
                guard.requestLeave()
            } else {
                navigateUp()
            }
            true
        } else {
            false
        }
    }

    val latestOpenNote by rememberUpdatedState(openNoteFromListOrExternal)
    val latestGuardedNavigateUp by rememberUpdatedState(guardedNavigateUp)
    val latestPushRoute by rememberUpdatedState(pushRoute)

    if (navController != null) {
        DisposableEffect(navController, backStack) {
            navController.onOpenNote = { noteId, isNew, passage ->
                latestOpenNote(noteId, isNew, passage)
            }
            navController.onNavigateUp = { latestGuardedNavigateUp() }
            navController.onPushRoute = { latestPushRoute(it) }
            onDispose {
                navController.onOpenNote = null
                navController.onNavigateUp = null
                navController.onPushRoute = null
            }
        }
    }

    val saveableStateHolderDecorator = rememberSaveableStateHolderNavEntryDecorator<NavKey>()
    val viewModelStoreDecorator = rememberViewModelStoreNavEntryDecorator<NavKey>()
    val entryDecorators = remember(saveableStateHolderDecorator, viewModelStoreDecorator) {
        listOf(saveableStateHolderDecorator, viewModelStoreDecorator)
    }
    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = entryDecorators,
        entryProvider = entryProvider {
            entry<LoomaRoute.VaultSetup> {
                VaultSetupRoute(
                    viewModel = viewModel(factory = VaultSetupViewModel.factory(app.vaults)),
                    storage = app.vaultStorage,
                    onConnected = {
                        backStack.clear()
                        backStack.add(LoomaRoute.Home)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.Home>(
                clazzContentKey = { "home/${readyVault?.id?.value.orEmpty()}" },
                metadata = homeMetadata,
            ) {
                val searchViewModel: HomeSearchViewModel = viewModel(
                    factory = app.search.homeSearchViewModelFactory(),
                )
                val searchInput = rememberHomeSearchInputState()
                HomeRoute(
                    viewModel = viewModel(factory = app.home.homeViewModelFactory),
                    storage = app.home.storage,
                    onOpenNote = { openNoteFromListOrExternal(it, false, null) },
                    onCreatedNote = { openNoteFromListOrExternal(it, true, null) },
                    onMenuClick = { scope.launch { railState.toggle() } },
                    onSettingsClick = { pushRoute(LoomaRoute.Settings) },
                    searchField = { bar, trailing ->
                        val vaultName by remember(searchViewModel) {
                            searchViewModel.uiState.map { it.vaultName }.distinctUntilChanged()
                        }.collectAsStateWithLifecycle(initialValue = readyVault?.name.orEmpty())
                        HomeSearchField(
                            vaultName = vaultName,
                            bar = bar,
                            input = searchInput,
                            onSearchSubmit = searchViewModel::record,
                            trailing = trailing,
                        )
                    },
                    searchOverlay = { bar, inputField, isGridMode, sort, visible ->
                        HomeSearchOverlay(
                            viewModel = searchViewModel,
                            bar = bar,
                            input = searchInput,
                            inputField = inputField,
                            isGridMode = isGridMode,
                            sort = sort,
                            visible = visible,
                            onOpenNote = { noteId, passage ->
                                openNoteFromListOrExternal(noteId, false, passage)
                            },
                            onOpenSemanticSettings = { pushRoute(LoomaRoute.SemanticSearchSettings) },
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.Trash>(metadata = fadeMetadata) {
                TrashRoute(
                    viewModel = viewModel(factory = app.home.trashViewModelFactory),
                    onNavigateUp = navigateUp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.Agent>(metadata = fadeMetadata) {
                val factory = remember(app) { app.agent.agentViewModelFactory() }
                AgentRoute(
                    viewModel = viewModel(factory = factory),
                    onOpenSaved = { noteId -> backStack.add(LoomaRoute.Note.from(noteId)) },
                    onManageProviders = {
                        if (backStack.lastOrNull() == LoomaRoute.Agent) {
                            backStack.add(LoomaRoute.ModelProviders)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.ModelProviders> {
                val factory = remember(app) { app.agent.modelProvidersViewModelFactory() }
                ModelProvidersRoute(
                    viewModel = viewModel(factory = factory),
                    onAdd = {
                        if (backStack.lastOrNull() == LoomaRoute.ModelProviders) {
                            backStack.add(LoomaRoute.ModelProviderEdit())
                        }
                    },
                    onEdit = { connectionId ->
                        if (backStack.lastOrNull() == LoomaRoute.ModelProviders) {
                            backStack.add(LoomaRoute.ModelProviderEdit(connectionId))
                        }
                    },
                    onNavigateUp = navigateUp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.ModelProviderEdit> { route ->
                ModelProviderEditRoute(
                    viewModel = viewModel(
                        factory = app.agent.modelProviderEditViewModelFactory(route.connectionId),
                    ),
                    onDuplicated = { connectionId ->
                        if (backStack.lastOrNull() == route) {
                            backStack[backStack.lastIndex] = LoomaRoute.ModelProviderEdit(connectionId)
                        }
                    },
                    onNavigateUp = {
                        if (backStack.lastOrNull() == route && backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.Settings>(metadata = fadeMetadata) {
                SettingsRoute(
                    viewModel = viewModel(factory = app.settings.settingsViewModelFactory()),
                    onNavigateUp = navigateUp,
                    onChangeVaultClick = { pushRoute(LoomaRoute.VaultSetup) },
                    onImageBedClick = { pushRoute(LoomaRoute.ImageBedSettings) },
                    onSemanticSearchClick = { pushRoute(LoomaRoute.SemanticSearchSettings) },
                    onModelProvidersClick = { pushRoute(LoomaRoute.ModelProviders) },
                    onSyncClick = { pushRoute(LoomaRoute.SyncSettings) },
                    onAboutClick = { pushRoute(LoomaRoute.About) },
                    editorSection = {
                        NoteEditorSettingsSection(
                            viewModel = viewModel(factory = app.note.editorSettingsViewModelFactory()),
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.About> {
                AboutRoute(
                    onNavigateUp = navigateUp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.ImageBedSettings> {
                ImageBedSettingsRoute(
                    viewModel = viewModel(factory = app.imageBed.settingsViewModelFactory()),
                    onNavigateUp = navigateUp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.SyncSettings> {
                SyncSettingsRoute(
                    viewModel = viewModel(factory = app.sync.settingsViewModelFactory()),
                    vaultName = readyVault?.name.orEmpty(),
                    onNavigateUp = navigateUp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.SemanticSearchSettings> {
                SemanticSearchSettingsRoute(
                    viewModel = viewModel(factory = app.search.semanticSettingsViewModelFactory()),
                    vaultName = readyVault?.name.orEmpty(),
                    onNavigateUp = navigateUp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.Note>(
                clazzContentKey = { it.visitId },
                metadata = detailNoteMetadata,
            ) { route ->
                val noteViewModel: NoteViewModel = viewModel(
                    factory = app.note.noteViewModelFactory(
                        id = route.noteId(),
                        isNew = route.isNew,
                        passage = route.passage,
                        onMoved = { from, to -> backStack.retargetNoteVisits(from, to) },
                    ),
                )
                val isActive = {
                    (backStack.lastOrNull() as? LoomaRoute.Note)?.visitId == route.visitId
                }
                val active = isActive()
                val refreshTick = navController?.externalNoteRefreshTick ?: 0
                LaunchedEffect(active, refreshTick) {
                    if (active) noteViewModel.onStart()
                }
                val openFromNote: (NoteId, PassageAnchor?) -> Unit = { noteId, passage ->
                    noteViewModel.prepareToOpenLinkedNote {
                        if (isActive() && noteId != noteViewModel.currentNoteId) {
                            backStack.add(LoomaRoute.Note.from(noteId, passage = passage))
                        }
                    }
                }
                val noteNavigateUp = {
                    if (isActive()) {
                        if (navController?.consumeActiveNoteLeft() == true) {
                            leaveCoordinator.cancelPendingAction()
                        } else if (!leaveCoordinator.consumePendingAction() && backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    }
                    Unit
                }
                val bindGuard: ((ActiveNoteLifecycleGuard?) -> Unit)? = if (active) {
                    remember(route.visitId, navController) {
                        var registered: ActiveNoteLifecycleGuard? = null
                        { guard: ActiveNoteLifecycleGuard? ->
                            if (guard != null) {
                                registered = guard
                                activeNoteGuard = guard
                                navController?.setActiveNoteGuard(guard)
                            } else {
                                val previous = registered
                                if (previous != null) {
                                    if (activeNoteGuard === previous) {
                                        activeNoteGuard = null
                                    }
                                    navController?.clearActiveNoteGuard(previous)
                                    registered = null
                                }
                            }
                        }
                    }
                } else {
                    null
                }
                if (active) {
                    LaunchedEffect(noteViewModel, navController) {
                        noteViewModel.uiState
                            .map { it.leave }
                            .distinctUntilChanged()
                            .collect { leave ->
                                activeNoteLeaveState = leave
                                leaveCoordinator.onActiveNoteLeaveStateChanged(leave)
                                navController?.notifyActiveNoteLeaveState(leave)
                            }
                    }
                }
                NoteRoute(
                    viewModel = noteViewModel,
                    onNavigateUp = noteNavigateUp,
                    onOpenNote = { noteId -> openFromNote(noteId, null) },
                    weave = { host ->
                        WeaveAction(
                            host = host,
                            semantic = app.search.semantic,
                            feedback = app.search.weaveFeedback,
                            noteIndex = app.noteIndex,
                            onOpenNote = openFromNote,
                            onOpenSemanticSettings = { pushRoute(LoomaRoute.SemanticSearchSettings) },
                        )
                    },
                    onBindLifecycleGuard = bindGuard,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        },
    )

    val onBack = {
        if (backStack.size > 1 && backStack.lastOrNull() !is LoomaRoute.Note) {
            backStack.removeLastOrNull()
        }
        Unit
    }
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(isExpanded = expanded)
    val sceneStrategies = remember(listDetailStrategy) {
        listOf(listDetailStrategy, SinglePaneSceneStrategy<NavKey>())
    }
    val sceneState = rememberSceneState(
        entries = entries,
        sceneStrategies = sceneStrategies,
        onBack = onBack,
    )
    val currentDestination = resolveCurrentDestination(
        backStack = backStack,
        isListDetailActive = sceneState.currentScene is ListDetailScene<*>,
    )
    val railBackState = rememberNavigationEventState(NavigationEventInfo.None)
    if (currentDestination != null && compact && railState.targetValue == WideNavigationRailValue.Expanded) {
        NavigationBackHandler(
            state = railBackState,
            isBackEnabled = true,
            onBackCompleted = { scope.launch { railState.collapse() } },
        )
    }
    val sceneBackState = rememberNavigationEventState(sceneState)
    val blockBackState = rememberNavigationEventState(NavigationEventInfo.None)
    val isNoteOnTop = backStack.lastOrNull() is LoomaRoute.Note
    val activeBackState = if (isNoteOnTop && sceneBackState.transitionState !is InProgress && activeNoteLeaveState == NoteLeave.Blocked) {
        blockBackState
    } else {
        sceneBackState
    }
    NavigationBackHandler(
        state = activeBackState,
        isBackEnabled = backStack.size > 1,
        onBackCompleted = {
            if (isNoteOnTop) {
                guardedNavigateUp()
            } else {
                onBack()
            }
        },
    )

    val hasDesktopShortcutRegistry = LocalDesktopShortcutRegistry.current != null

    LoomaNavigationRail(
        state = railState,
        compact = compact,
        current = currentDestination,
        vaultName = readyVault?.name.orEmpty(),
        onSelect = { destination ->
            if (compact) scope.launch { railState.collapse() }
            val target = when (destination) {
                LoomaDestination.Notes -> LoomaRoute.Home
                LoomaDestination.Agent -> LoomaRoute.Agent
                LoomaDestination.Trash -> LoomaRoute.Trash
                LoomaDestination.Settings -> LoomaRoute.Settings
            }
            val navigate = { backStack.selectTopLevelDestination(target) }
            if (backStack.lastOrNull() is LoomaRoute.Note) {
                leaveCoordinator.requestNavigation(activeNoteGuard, navigate)
            } else {
                navigate()
            }
        },
        modifier = modifier.desktopShortcuts(enabled = !hasDesktopShortcutRegistry) { shortcut ->
            if (shortcut == DesktopShortcut.NavigateBack) {
                guardedNavigateUp()
            } else {
                false
            }
        },
    ) {
        val directionMultiplier = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
            CompositionLocalProvider(
                LocalSharedTransitionScope provides if (expanded) null else this,
            ) {
                NavDisplay(
                    sceneState = sceneState,
                    navigationEventState = sceneBackState,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LoomaTokens.colors.page),
                    transitionSpec = {
                        slideInHorizontally(
                            animationSpec = motion.defaultSpatialSpec(),
                            initialOffsetX = { directionMultiplier * it },
                        ) togetherWith (
                            slideOutHorizontally(
                                animationSpec = motion.defaultSpatialSpec(),
                                targetOffsetX = { directionMultiplier * -it / 4 },
                            ) + fadeOut(motion.defaultEffectsSpec())
                        )
                    },
                    popTransitionSpec = {
                        (
                            slideInHorizontally(
                                animationSpec = motion.defaultSpatialSpec(),
                                initialOffsetX = { directionMultiplier * -it / 4 },
                            ) + fadeIn(motion.defaultEffectsSpec())
                        ) togetherWith slideOutHorizontally(
                            animationSpec = motion.defaultSpatialSpec(),
                            targetOffsetX = { directionMultiplier * it },
                        )
                    },
                    predictivePopTransitionSpec = {
                        (
                            slideInHorizontally(
                                animationSpec = motion.defaultSpatialSpec(),
                                initialOffsetX = { directionMultiplier * -it / 4 },
                            ) + fadeIn(motion.defaultEffectsSpec())
                        ) togetherWith (
                            slideOutHorizontally(
                                animationSpec = motion.defaultSpatialSpec(),
                                targetOffsetX = { directionMultiplier * it },
                            ) + scaleOut(
                                targetScale = 0.92f,
                                animationSpec = motion.defaultSpatialSpec(),
                            )
                        )
                    },
                )
            }
        }
    }
}
