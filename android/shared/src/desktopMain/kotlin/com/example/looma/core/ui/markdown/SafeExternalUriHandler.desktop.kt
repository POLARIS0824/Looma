package com.example.looma.core.ui.markdown

import androidx.compose.ui.platform.UriHandler
import java.io.IOException

internal actual fun openExternalUriSafely(delegate: UriHandler, uri: String) {
    try {
        delegate.openUri(uri)
    } catch (_: IllegalArgumentException) {
    } catch (_: UnsupportedOperationException) {
    } catch (_: IOException) {
    }
}
