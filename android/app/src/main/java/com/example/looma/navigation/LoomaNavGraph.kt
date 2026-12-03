package com.example.looma.navigation

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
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
import com.example.looma.LoomaApp
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.core.ui.notecard.LocalSharedTransitionScope
import com.example.looma.feature.home.HomeRoute
import com.example.looma.feature.home.trash.TrashRoute
import com.example.looma.feature.note.ui.NoteLeave
import com.example.looma.feature.note.ui.NoteRoute
import com.example.looma.feature.note.ui.NoteViewModel
import com.example.looma.feature.vault.VaultSetupRoute
import com.example.looma.feature.vault.VaultSetupViewModel

private val LocalSceneBackState = compositionLocalOf<NavigationEventState<SceneInfo<NavKey>>> {
    error("Missing scene back state")
}

@Composable
fun LoomaNavGraph(
    app: LoomaApp,
    launchGate: LaunchGate,
    modifier: Modifier = Modifier,
) {
    val status by app.vaults.status.collectAsStateWithLifecycle()
    val root = status.rootRoute()

    LaunchedEffect(root) {
        if (root != null) launchGate.release()
    }
    if (root == null) {
        LoadingPage(modifier = modifier, loading = launchGate.isReleased)
        return
    }

    val backStack = rememberNavBackStack(root)

    LaunchedEffect(root) {
        if (root == LoomaRoute.VaultSetup && backStack.lastOrNull() != LoomaRoute.VaultSetup) {
            backStack.clear()
            backStack.add(LoomaRoute.VaultSetup)
        }
    }

    val motion = MaterialTheme.motionScheme
    val noteMetadata = metadata {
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

    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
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
            entry<LoomaRoute.Home> {
                HomeRoute(
                    viewModel = viewModel(factory = app.home.homeViewModelFactory),
                    storage = app.home.storage,
                    onOpenNote = { backStack.add(LoomaRoute.Note.from(it)) },
                    onCreatedNote = { backStack.add(LoomaRoute.Note.from(it, isNew = true)) },
                    onMenuClick = {
                        if (backStack.lastOrNull() != LoomaRoute.Trash) {
                            backStack.add(LoomaRoute.Trash)
                        }
                    },
                    onSettingsClick = {},
                    searchField = { _, trailing -> trailing() },
                    searchOverlay = { _, _, _, _, _ -> },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.Trash> {
                TrashRoute(
                    viewModel = viewModel(factory = app.home.trashViewModelFactory),
                    onNavigateUp = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            entry<LoomaRoute.Note>(
                clazzContentKey = { it.visitId },
                metadata = noteMetadata,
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
                val navigateUp = {
                    if (isActive() && backStack.size > 1) {
                        backStack.removeLastOrNull()
                    }
                    Unit
                }
                if (isActive()) {
                    NoteBackHandler(
                        viewModel = noteViewModel,
                        enabled = backStack.size > 1,
                        canLeave = isActive,
                        onNavigateUp = navigateUp,
                    )
                }
                NoteRoute(
                    viewModel = noteViewModel,
                    onNavigateUp = navigateUp,
                    onOpenNote = { noteId -> backStack.add(LoomaRoute.Note.from(noteId)) },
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
    val sceneState = rememberSceneState(
        entries = entries,
        sceneStrategies = listOf(SinglePaneSceneStrategy()),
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

    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(
            LocalSceneBackState provides sceneBackState,
            LocalSharedTransitionScope provides this,
        ) {
            NavDisplay(
                sceneState = sceneState,
                navigationEventState = sceneBackState,
                modifier = Modifier.fillMaxSize(),
            )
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
    val noteState by viewModel.uiState.collectAsStateWithLifecycle()
    val backBlocked = noteState.leave == NoteLeave.Blocked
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