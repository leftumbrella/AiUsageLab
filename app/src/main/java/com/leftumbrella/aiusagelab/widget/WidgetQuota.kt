package com.leftumbrella.aiusagelab.widget

import com.leftumbrella.aiusagelab.usage.QuotaWindow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val WEEK = 604_800L
internal const val FIVE_HOURS = 18_000L
private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

internal data class WidgetGrid(val columns: Int, val rows: Int)

internal fun widgetGrid(width: Float, height: Float, side: Float, accountCount: Int): WidgetGrid {
    val count = accountCount.coerceAtLeast(1)
    val columns = (width / side).toInt().coerceIn(1, count)
    val rows = (height / side).toInt().coerceIn(1, (count + columns - 1) / columns)
    return WidgetGrid(columns, rows)
}

// The outer ring shows the weekly quota when present.
internal fun List<QuotaWindow>.widgetWindows(): List<QuotaWindow> = listOfNotNull(
    firstOrNull { it.durationSeconds == WEEK },
    firstOrNull { it.durationSeconds == FIVE_HOURS },
).ifEmpty { take(2) }

internal data class WidgetReset(val label: String, val nextChange: Long? = null)

internal fun QuotaWindow.widgetReset(now: Long, zone: ZoneId = ZoneId.systemDefault()): WidgetReset {
    val reset = resetEpochSeconds ?: return WidgetReset("")
    val remaining = reset - now
    if (remaining <= 0) return WidgetReset("待刷新")
    if (durationSeconds != WEEK) {
        return WidgetReset(Instant.ofEpochSecond(reset).atZone(zone).format(clock), reset)
    }

    // The countdown changes just after each whole-hour or whole-minute boundary.
    return when {
        remaining >= 86_400 -> WidgetReset(
            "${remaining / 86_400}天${remaining / 3_600 % 24}小时",
            now + remaining % 3_600 + 1,
        )
        remaining >= 60 -> WidgetReset(
            "${remaining / 3_600}小时${remaining / 60 % 60}分钟",
            now + remaining % 60 + 1,
        )
        else -> WidgetReset("不足1分钟", reset)
    }
}
