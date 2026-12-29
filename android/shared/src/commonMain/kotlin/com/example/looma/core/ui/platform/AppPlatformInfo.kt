package com.example.looma.core.ui.platform

import androidx.compose.runtime.Composable

@Composable
expect fun rememberAppVersionName(): String

expect val isDynamicColorSupported: Boolean

expect val usesAllFilesAccessPermission: Boolean

@Composable
expect fun rememberStorageAccessRequester(
    onResult: () -> Unit,
    onSettingsError: () -> Unit,
): () -> Unit

@Composable
expect fun rememberNotificationPermissionRequester(): () -> Unit
