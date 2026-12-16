package com.leftumbrella.aiusagelab.ui

import com.leftumbrella.aiusagelab.accounts.Account
import com.leftumbrella.aiusagelab.usage.Issue
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.QuotaWindow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal val Issue.message: String
    get() = when (this) {
        Issue.AUTH -> "登录已失效或无权限，请更新凭据"
        Issue.RATE_LIMIT -> "请求过于频繁，请稍后刷新"
        Issue.NETWORK -> "无法连接，请检查网络"
        Issue.SERVICE -> "平台暂时不可用"
        Issue.FORMAT -> "平台返回的数据格式已变化"
        Issue.NO_QUOTA -> "该账号未返回可用额度"
        Issue.LINK_REPORT -> "请编辑账号，关联反重力额度报告"
        Issue.REPORT_FILE -> "无法读取报告，请重新关联文件"
        Issue.REPORT_FORMAT -> "报告无效，请重新导出额度"
    }

internal fun Account.status(compact: Boolean = false): String = when {
    refreshing -> "刷新中"
    issue == Issue.LINK_REPORT -> "待关联"
    updatedAt == null -> "尚未同步"
    fromCli -> "CLI ${updateTime(updatedAt)}"
    platform == Platform.ANTIGRAVITY -> (if (canRefresh) "文件 " else "快照 ") + updateTime(updatedAt)
    compact -> updateTime(updatedAt)
    else -> "${updateTime(updatedAt)} 更新"
}

internal val QuotaWindow.period: String
    get() = when (val seconds = durationSeconds) {
        null -> periodName ?: "当前周期"
        604_800L -> "每周"
        else -> when {
            seconds % 86_400 == 0L -> "${seconds / 86_400} 天"
            seconds % 3_600 == 0L -> "${seconds / 3_600} 小时"
            seconds % 60 == 0L -> "${seconds / 60} 分钟"
            else -> "$seconds 秒"
        }
    }

internal val QuotaWindow.balance: String
    get() {
        val percent = remainingPercent ?: return remainingCount?.let { "$it 次" } ?: "—"
        return when {
            percent == 0.0 -> "0%"
            percent < 1 -> "<1%"
            percent > 99 && percent < 100 -> ">99%"
            else -> "${percent.roundToInt()}%"
        }
    }

internal val QuotaWindow.isLow get() = remainingPercent?.let { it <= 10 } ?: (remainingCount == 0L)

private val dateTime = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.CHINA)
private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

internal fun updateTime(epochMillis: Long): String {
    val local = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
    return local.format(if (local.toLocalDate() == LocalDate.now()) clock else dateTime)
}

internal fun QuotaWindow.resetLabel(): String = when {
    resetEpochSeconds == null -> ""
    resetEpochSeconds <= System.currentTimeMillis() / 1000 -> "重置后待刷新"
    else -> "${Instant.ofEpochSecond(resetEpochSeconds).atZone(ZoneId.systemDefault()).format(dateTime)} 重置"
}
