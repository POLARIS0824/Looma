package com.example.looma.core.ui.markdown

private val UriSchemePrefix = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

internal fun isRelativeUri(raw: String): Boolean =
    !UriSchemePrefix.containsMatchIn(raw.trim())
