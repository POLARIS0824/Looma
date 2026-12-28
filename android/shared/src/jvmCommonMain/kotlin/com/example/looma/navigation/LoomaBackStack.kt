package com.example.looma.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

@Composable
internal expect fun rememberLoomaNavBackStack(root: LoomaRoute): NavBackStack<NavKey>
