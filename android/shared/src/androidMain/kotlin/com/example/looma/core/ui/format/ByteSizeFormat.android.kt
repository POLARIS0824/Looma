package com.example.looma.core.ui.format

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun formatShortFileSize(bytes: Long): String =
    Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
actual fun formatFileSize(bytes: Long): String =
    Formatter.formatFileSize(LocalContext.current, bytes)
