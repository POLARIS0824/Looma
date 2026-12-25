package com.example.looma.core.ui.input

import androidx.compose.runtime.Composable

@Composable
expect fun rememberPlainTextClipboard(): (label: String, text: String) -> Unit
