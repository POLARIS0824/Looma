package com.example.looma.core.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

@Composable
actual fun rememberAppVersionName(): String = remember {
    System.getProperty("looma.versionName")
        ?.takeIf { it.isNotBlank() }
        ?: object {}.javaClass.`package`?.implementationVersion.orEmpty()
}

actual val isDynamicColorSupported: Boolean = false

actual val usesAllFilesAccessPermission: Boolean = false

@Composable
actual fun rememberStorageAccessRequester(
    onResult: () -> Unit,
    onSettingsError: () -> Unit,
): () -> Unit {
    val currentOnResult by rememberUpdatedState(onResult)
    return remember { { currentOnResult() } }
}

@Composable
actual fun rememberNotificationPermissionRequester(): () -> Unit = remember { {} }
