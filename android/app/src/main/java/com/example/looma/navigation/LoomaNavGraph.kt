package com.example.looma.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import com.example.looma.core.ui.components.MessagePage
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

    NavDisplay(
        backStack = backStack,
        modifier = modifier,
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
                HomePlaceholder(onChangeVault = { backStack.add(LoomaRoute.VaultSetup) })
            }
        },
    )
}

// TODO: 临时文件
@Composable
fun HomePlaceholder(onChangeVault: () -> Unit) {
    MessagePage(title = "Home", actionLabel = "Change vault", onAction = onChangeVault)
}