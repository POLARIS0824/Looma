package com.example.looma.core.ui.components

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberPlatformNotice(): (String) -> Unit {
    val appContext = LocalContext.current.applicationContext
    return remember(appContext) {
        { message -> Toast.makeText(appContext, message, Toast.LENGTH_LONG).show() }
    }
}
