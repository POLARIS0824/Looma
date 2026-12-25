package com.example.looma.core.ui.markdown

import android.content.ActivityNotFoundException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

internal fun safeExternalMarkdownUri(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val parsed = try {
        URI(trimmed)
    } catch (_: URISyntaxException) {
        return null
    }
    val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return null
    return when (scheme) {
        "http", "https" -> trimmed.takeIf { !parsed.isOpaque && !parsed.host.isNullOrBlank() }
        "mailto" -> trimmed.takeIf { !parsed.schemeSpecificPart.isNullOrBlank() }
        else -> null
    }
}

internal class SafeExternalUriHandler(
    private val delegate: UriHandler,
) : UriHandler {
    override fun openUri(uri: String) {
        val safeUri = safeExternalMarkdownUri(uri) ?: return
        try {
            delegate.openUri(safeUri)
        } catch (_: IllegalArgumentException) {
        } catch (_: ActivityNotFoundException) {
        }
    }
}

@Composable
internal fun rememberSafeExternalUriHandler(): UriHandler {
    val delegate = LocalUriHandler.current
    return remember(delegate) {
        if (delegate is SafeExternalUriHandler) delegate else SafeExternalUriHandler(delegate)
    }
}
