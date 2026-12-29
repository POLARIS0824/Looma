package com.example.looma.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

@Composable
internal actual fun rememberLoomaNavBackStack(root: LoomaRoute): NavBackStack<NavKey> =
    remember { NavBackStack(root) }
