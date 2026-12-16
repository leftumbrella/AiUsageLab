package com.leftumbrella.aiusagelab.widget

import com.leftumbrella.aiusagelab.usage.QuotaWindow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val WEEK = 604_800L
internal const val FIVE_HOURS = 18_000L
private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

// One tile represents one account. Never pair quotas from different model groups.
internal fun List<QuotaWindow>.widgetWindows(): List<QuotaWindow> {
    val primary = firstOrNull { it.modelGroup.equals("Gemini", ignoreCase = true) }
        ?: firstOrNull { it.durationSeconds == WEEK || it.durationSeconds == FIVE_HOURS }
        ?: firstOrNull() ?: return emptyList()
    val group = filter { it.modelGroup == primary.modelGroup }
    return listOfNotNull(
        group.firstOrNull { it.durationSeconds == WEEK },
        group.firstOrNull { it.durationSeconds == FIVE_HOURS },
    ).ifEmpty { group.take(2) }
}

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
