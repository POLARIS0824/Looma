package com.example.looma.core.ui.format

import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattingTest {
    @Test
    fun formatDateTimeFormatsInstantForGivenLocale() {
        val instant = Instant.parse("2026-05-10T08:30:00Z")
        val us = formatDateTime(instant, Locale.US)
        val zh = formatDateTime(instant, Locale.CHINA)

        assertTrue(us.isNotBlank())
        assertTrue(zh.isNotBlank())
        assertTrue(us.contains("2026"))
        assertTrue(zh.contains("2026"))
        assertNotEquals(us, zh)
    }
}
