package com.example.looma.core.ui.format

import java.text.DateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

/**
 * 日期时间格式化函数
 */
fun formatDateTime(instant: Instant, locale: Locale = Locale.getDefault()): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
        .format(Date.from(instant))
