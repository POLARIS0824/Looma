package com.example.looma.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack

@Composable
internal actual fun rememberLoomaNavBackStack(root: LoomaRoute): NavBackStack<NavKey> =
    rememberNavBackStack(root)
