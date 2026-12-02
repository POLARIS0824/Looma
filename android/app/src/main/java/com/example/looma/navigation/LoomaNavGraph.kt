package com.example.looma.navigation

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.example.looma.LaunchGate
import com.example.looma.LoomaApp
import com.example.looma.core.ui.components.LoadingPage
import com.example.looma.core.ui.notecard.LocalSharedTransitionScope
import com.example.looma.feature.home.HomeRoute
import com.example.looma.feature.home.trash.TrashRoute
import com.example.looma.feature.vault.VaultSetupRoute
import com.example.looma.feature.vault.VaultSetupViewModel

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

    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            NavDisplay(
                backStack = backStack,
                modifier = Modifier.fillMaxSize(),
                onBack = {
                    if (backStack.size > 1) {
                        backStack.removeLastOrNull()
                    }
                },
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
                            onOpenNote = {},
                            onCreatedNote = {},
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
                },
            )
        }
    }
}