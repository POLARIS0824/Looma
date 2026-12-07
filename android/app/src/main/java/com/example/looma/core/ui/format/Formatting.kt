package com.example.looma.core.ui.format

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val dateTimeFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()

/**
 * 日期时间格式化函数
 */
fun formatDateTime(instant: Instant, locale: Locale = Locale.getDefault()): String {
    val formatter = dateTimeFormatters.computeIfAbsent(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(it)
    }
    return formatter.format(instant.atZone(ZoneId.systemDefault()))
}
