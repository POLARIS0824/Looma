package com.example.looma.navigation

import androidx.navigation3.runtime.NavKey
import com.example.looma.core.vault.VaultStatus
import kotlinx.serialization.Serializable

@Serializable
sealed interface LoomaRoute : NavKey {
    @Serializable
    data object VaultSetup : LoomaRoute

    @Serializable
    data object Home : LoomaRoute

    @Serializable
    data object Trash : LoomaRoute
}

internal fun VaultStatus.rootRoute(): LoomaRoute? = when (this) {
    VaultStatus.Checking -> null
    VaultStatus.None, is VaultStatus.Unavailable -> LoomaRoute.VaultSetup
    is VaultStatus.Ready -> LoomaRoute.Home
}