package com.example.ui.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TimeFormatters {

    const val DATE_UNAVAILABLE = "Date unavailable"
    const val FULL_DATE_UNAVAILABLE = "Publication date unavailable"

    fun formatRelativeCompact(timestampMillis: Long?, nowMillis: Long = System.currentTimeMillis()): String {
        if (timestampMillis == null) return DATE_UNAVAILABLE
        val diff = (nowMillis - timestampMillis).coerceAtLeast(0L)
        val minutes = diff / 60_000L
        val hours = diff / 3_600_000L
        val days = diff / 86_400_000L
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "${minutes}m"
            hours < 24 -> "${hours}h"
            days < 7 -> "${days}d"
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMillis))
        }
    }

    fun formatFullDateTime(timestampMillis: Long?): String {
        if (timestampMillis == null) return FULL_DATE_UNAVAILABLE
        return SimpleDateFormat("EEE, MMM d yyyy · HH:mm", Locale.getDefault()).format(Date(timestampMillis))
    }
}
