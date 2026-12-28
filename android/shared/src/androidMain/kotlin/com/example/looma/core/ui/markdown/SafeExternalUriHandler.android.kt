package com.example.looma.core.ui.markdown

import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler

internal actual fun openExternalUriSafely(delegate: UriHandler, uri: String) {
    try {
        delegate.openUri(uri)
    } catch (_: IllegalArgumentException) {
    } catch (_: ActivityNotFoundException) {
    }
}
