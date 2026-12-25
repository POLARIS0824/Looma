package com.example.looma.core.ui.input

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberPlainTextClipboard(): (label: String, text: String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { label, text ->
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(label, text))
        }
    }
}
