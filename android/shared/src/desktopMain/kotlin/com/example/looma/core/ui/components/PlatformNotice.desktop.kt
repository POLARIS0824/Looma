package com.example.looma.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalDesktopNoticeHandler = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
actual fun rememberPlatformNotice(): (String) -> Unit = LocalDesktopNoticeHandler.current
