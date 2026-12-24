package com.example.looma.core.ui.markdown

import androidx.compose.ui.platform.UriHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SafeExternalUriHandlerTest {
    @Test
    fun allowsHttpHttpsAndMailtoSchemesCaseInsensitively() {
        assertEquals(
            "https://example.com/docs?q=1#top",
            safeExternalMarkdownUri("https://example.com/docs?q=1#top"),
        )
        assertEquals(
            "http://example.com",
            safeExternalMarkdownUri("http://example.com"),
        )
        assertEquals(
            "HTTPS://EXAMPLE.COM/path",
            safeExternalMarkdownUri("HTTPS://EXAMPLE.COM/path"),
        )
        assertEquals(
            "HtTp://[::1]:8080/test",
            safeExternalMarkdownUri("HtTp://[::1]:8080/test"),
        )
        assertEquals(
            "mailto:user@example.com",
            safeExternalMarkdownUri("mailto:user@example.com"),
        )
        assertEquals(
            "Mailto:user@example.com?subject=Hello",
            safeExternalMarkdownUri("Mailto:user@example.com?subject=Hello"),
        )
        assertEquals(
            "https://example.com/trimmed",
            safeExternalMarkdownUri("  https://example.com/trimmed \n"),
        )
    }

    @Test
    fun rejectsDisallowedAndMalformedUris() {
        val blocked = listOf(
            "tel:5550100",
            "TEL:5550100",
            "sms:",
            "sms:5550100",
            "content://com.example.provider/item/1",
            "file:///etc/passwd",
            "intent://scan/#Intent;scheme=zxing;package=com.example;end",
            "javascript:alert(1)",
            "custom-scheme://marker",
            "",
            "   ",
            "relative/note.md",
            "//example.com/protocol-relative",
            "http:example.com",
            "https://",
            "http:///no-host",
            "http://:80",
            "mailto:",
            "https://example.com/has space",
        )
        for (uri in blocked) {
            assertNull("Expected URI to be rejected: $uri", safeExternalMarkdownUri(uri))
        }
    }

    @Test
    fun handlerForwardsOnlyAllowedUrisAndSwallowsDelegateErrors() {
        val opened = mutableListOf<String>()
        val handler = SafeExternalUriHandler(
            object : UriHandler {
                override fun openUri(uri: String) {
                    if (uri.contains("boom")) throw IllegalArgumentException("invalid")
                    opened += uri
                }
            },
        )

        handler.openUri("  https://example.com/ok  ")
        handler.openUri("mailto:team@example.com")
        handler.openUri("tel:5550100")
        handler.openUri("sms:5550100")
        handler.openUri("content://com.example/1")
        handler.openUri("file:///tmp/a")
        handler.openUri("intent://open")
        handler.openUri("javascript:alert(1)")
        handler.openUri("custom-scheme://marker")
        handler.openUri("https://boom.example.com")

        assertEquals(
            listOf("https://example.com/ok", "mailto:team@example.com"),
            opened,
        )
    }
}
