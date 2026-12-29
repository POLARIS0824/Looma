package com.example.looma.core.ui.format

import androidx.compose.runtime.Composable

@Composable
expect fun formatShortFileSize(bytes: Long): String

@Composable
expect fun formatFileSize(bytes: Long): String
