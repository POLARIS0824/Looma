package com.example.looma.feature.imagebed.domain

import com.example.looma.core.s3.S3RequestSigner

object ImageLinkFormatter {
    fun buildPublicUrl(config: S3ImageBedConfig, objectKey: String): String {
        val connection = config.connection
        val options = config.options
        val cleanKey = objectKey.trimStart('/')
        val formattedKey = if (options.encodeUrl) S3RequestSigner.encodePath(cleanKey) else cleanKey
        val rawPublicBase = connection.publicBaseUrl.trim()
        val baseUrl = if (rawPublicBase.isNotEmpty()) {
            val withScheme = if ("://" in rawPublicBase) rawPublicBase else "https://$rawPublicBase"
            val normalizedBase = withScheme.trimEnd('/')
            if (formattedKey.isEmpty()) normalizedBase else "$normalizedBase/$formattedKey"
        } else {
            S3RequestSigner.objectUrl(connection.toEndpointConfig(), cleanKey, encodeKey = options.encodeUrl)
        }
        val suffix = options.urlSuffix.trim()
        return if (suffix.isEmpty()) baseUrl else "$baseUrl$suffix"
    }

    fun formatSnippet(
        url: String,
        alt: String,
        format: ImageLinkFormat,
        customTemplate: String,
    ): String = when (format) {
        ImageLinkFormat.Markdown -> "![${escapeMarkdownAlt(alt)}]($url)"
        ImageLinkFormat.Html -> "<img src=\"${escapeHtmlAttr(url)}\" alt=\"${escapeHtmlAttr(alt)}\" />"
        ImageLinkFormat.PlainUrl -> url
        ImageLinkFormat.Custom -> customTemplate
            .ifBlank { S3UploadOptions.DEFAULT_CUSTOM_LINK_TEMPLATE }
            .replace("{url}", url)
            .replace("{alt}", alt)
    }

    private fun escapeMarkdownAlt(alt: String): String = buildString(alt.length) {
        for (ch in alt) {
            when (ch) {
                '\r', '\n' -> append(' ')
                '\\', '[', ']' -> {
                    append('\\')
                    append(ch)
                }
                else -> append(ch)
            }
        }
    }

    private fun escapeHtmlAttr(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\r', '\n' -> append(' ')
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }
}
