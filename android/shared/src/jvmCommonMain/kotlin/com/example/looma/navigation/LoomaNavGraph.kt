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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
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
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberNavigationEventState
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventTransitionState.InProgress
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.NavigationEventState
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.looma.LaunchGate
import com.example.looma.LoomaAppContainer
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.core.ui.components.isCompactWindow
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.desktopShortcuts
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

private val LocalSceneBackState = compositionLocalOf<NavigationEventState<SceneInfo<NavKey>>> {
    error("Missing scene back state")
}

class LoomaNavController {
    internal var onOpenNote: ((NoteId, Boolean, PassageAnchor?) -> Unit)? = null
    internal var onNavigateUp: (() -> Unit)? = null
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

    val pushRoute: (LoomaRoute) -> Unit = { target ->
        if (backStack.lastOrNull() != target) {
            backStack.add(target)
        }
    }
    val navigateUp: () -> Unit = {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        }
    }
    val guardedNavigateUp: () -> Unit = {
        if (backStack.size > 1) {
            val guard = activeNoteGuard
            if (backStack.lastOrNull() is LoomaRoute.Note && guard != null) {
                guard.requestLeave()
            } else {
                navigateUp()
            }
        }
    }

    if (navController != null) {
        DisposableEffect(navController, backStack) {
            navController.onOpenNote = { noteId, isNew, passage ->
                backStack.add(LoomaRoute.Note.from(noteId, isNew = isNew, passage = passage))
            }
            navController.onNavigateUp = guardedNavigateUp
            navController.onPushRoute = pushRoute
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
                    onOpenNote = { backStack.add(LoomaRoute.Note.from(it)) },
                    onCreatedNote = { backStack.add(LoomaRoute.Note.from(it, isNew = true)) },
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
                                backStack.add(LoomaRoute.Note.from(noteId, passage = passage))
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
                        if (navController?.consumeActiveNoteLeft() != true && backStack.size > 1) {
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
                if (active && navController != null) {
                    LaunchedEffect(noteViewModel, navController) {
                        noteViewModel.uiState
                            .map { it.leave }
                            .distinctUntilChanged()
                            .collect { leave ->
                                navController.notifyActiveNoteLeaveState(leave)
                            }
                    }
                }
                if (active) {
                    NoteBackHandler(
                        viewModel = noteViewModel,
                        enabled = backStack.size > 1,
                        canLeave = isActive,
                        onNavigateUp = noteNavigateUp,
                    )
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

    val currentTop = backStack.lastOrNull()
    val currentDestination = when (currentTop) {
        LoomaRoute.Home -> LoomaDestination.Notes
        LoomaRoute.Agent -> LoomaDestination.Agent
        LoomaRoute.Trash -> LoomaDestination.Trash
        LoomaRoute.Settings,
        LoomaRoute.About,
        LoomaRoute.ImageBedSettings,
        LoomaRoute.SyncSettings,
        LoomaRoute.SemanticSearchSettings,
        -> LoomaDestination.Settings
        else -> null
    }
    val railBackState = rememberNavigationEventState(NavigationEventInfo.None)
    if (currentDestination != null && compact && railState.targetValue == WideNavigationRailValue.Expanded) {
        NavigationBackHandler(
            state = railBackState,
            isBackEnabled = true,
            onBackCompleted = { scope.launch { railState.collapse() } },
        )
    }

    val onBack = {
        if (backStack.size > 1 && backStack.lastOrNull() !is LoomaRoute.Note) {
            backStack.removeLastOrNull()
        }
        Unit
    }
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>()
    val sceneStrategies = remember(listDetailStrategy) {
        listOf(listDetailStrategy, SinglePaneSceneStrategy<NavKey>())
    }
    val sceneState = rememberSceneState(
        entries = entries,
        sceneStrategies = sceneStrategies,
        onBack = onBack,
    )
    val sceneBackState = rememberNavigationEventState(sceneState)
    if (backStack.lastOrNull() !is LoomaRoute.Note) {
        NavigationBackHandler(
            state = sceneBackState,
            isBackEnabled = backStack.size > 1,
            onBackCompleted = onBack,
        )
    }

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
            if (target == LoomaRoute.Home) {
                while (backStack.size > 1) backStack.removeLastOrNull()
                if (backStack.lastOrNull() != LoomaRoute.Home) {
                    backStack.clear()
                    backStack.add(LoomaRoute.Home)
                }
            } else {
                while (backStack.size > 1) backStack.removeLastOrNull()
                if (backStack.lastOrNull() != target) {
                    backStack.add(target)
                }
            }
        },
        modifier = modifier.desktopShortcuts { shortcut ->
            if (shortcut == DesktopShortcut.NavigateBack && backStack.size > 1) {
                guardedNavigateUp()
                true
            } else {
                false
            }
        },
    ) {
        val directionMultiplier = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
            CompositionLocalProvider(
                LocalSceneBackState provides sceneBackState,
                LocalSharedTransitionScope provides this,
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

@Composable
private fun NoteBackHandler(
    viewModel: NoteViewModel,
    enabled: Boolean,
    canLeave: () -> Boolean,
    onNavigateUp: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val sceneBackState = LocalSceneBackState.current
    val blockBackState = rememberNavigationEventState(NavigationEventInfo.None)
    val backBlocked by remember(viewModel) {
        viewModel.uiState.map { it.leave == NoteLeave.Blocked }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val backState = if (sceneBackState.transitionState is InProgress) {
        sceneBackState
    } else if (backBlocked) {
        blockBackState
    } else {
        sceneBackState
    }
    NavigationBackHandler(state = backState, isBackEnabled = enabled) {
        if (!canLeave()) return@NavigationBackHandler
        viewModel.requestLeave(
            clearFocus = { focusManager.clearFocus(force = true) },
            onLeft = onNavigateUp,
        )
    }
}
