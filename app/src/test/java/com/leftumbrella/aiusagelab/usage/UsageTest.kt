package com.leftumbrella.aiusagelab.usage

import com.leftumbrella.aiusagelab.widget.WidgetGrid
import com.leftumbrella.aiusagelab.widget.WidgetReset
import com.leftumbrella.aiusagelab.widget.widgetGrid
import com.leftumbrella.aiusagelab.widget.widgetReset
import com.leftumbrella.aiusagelab.widget.widgetWindows
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UsageTest {
    @Test fun widgetFitsOnlyWholeAccountTilesAndSkipsUnusedRows() {
        assertEquals(WidgetGrid(1, 1), widgetGrid(0f, 0f, 128f, 0))
        assertEquals(WidgetGrid(1, 1), widgetGrid(328f, 294f, 128f, 1))
        assertEquals(WidgetGrid(1, 2), widgetGrid(255.9f, 256f, 128f, 5))
        assertEquals(WidgetGrid(2, 1), widgetGrid(256f, 255.9f, 128f, 5))
        assertEquals(WidgetGrid(2, 2), widgetGrid(328f, 512f, 128f, 3))
    }

    @Test fun widgetPlacesWeeklyQuotaOutsideFiveHourQuota() {
        val weekly = QuotaWindow(604_800, 0.0, null)
        val short = QuotaWindow(18_000, 72.0, null)
        assertEquals(listOf(weekly), listOf(weekly).widgetWindows())
        assertEquals(listOf(weekly, short), listOf(short, weekly).widgetWindows())
    }

    @Test fun widgetResetUsesLocalTimeAcrossMidnightAndCountsDownAcrossOneDay() {
        val now = Instant.parse("2026-01-01T15:55:00Z").epochSecond
        val short = QuotaWindow(18_000, 42.0, now + 600)
        assertEquals("00:05", short.widgetReset(now, ZoneOffset.ofHours(8)).label)
        val weekly = QuotaWindow(604_800, 70.0, now + 86_400)
        assertEquals(WidgetReset("1天0小时", now + 1), weekly.widgetReset(now))
        assertEquals(WidgetReset("23小时59分钟", now + 61), weekly.widgetReset(now + 1))
        assertEquals("0小时1分钟", weekly.widgetReset(now + 86_340).label)
        assertEquals("不足1分钟", weekly.widgetReset(now + 86_399).label)
        assertEquals(WidgetReset("待刷新"), weekly.widgetReset(now + 86_400))
        assertEquals(WidgetReset(""), weekly.copy(resetEpochSeconds = null).widgetReset(now))
    }

    @Test fun codexPreservesSingleWeeklyWindowAndZeroBalance() {
        val result = Codex.parse(
            """{"plan_type":"pro","rate_limit":{
                "primary_window":{"used_percent":100,"limit_window_seconds":604800,"reset_after_seconds":75},
                "secondary_window":null}}""",
            now = 1000,
        )
        assertEquals(Usage(listOf(QuotaWindow(604800, 0.0, 1075)), "pro"), result)
    }

    @Test fun codexDoesNotInventAnUnusedWindow() {
        val result = Codex.parse(
            """{"rate_limit":{"primary_window":{"reset_at":987},
                "secondary_window":{"used_percent":12.5,"reset_at":1234,"reset_after_seconds":60}}}""",
            now = 1000,
        )
        assertEquals(listOf(QuotaWindow(null, 87.5, 1234)), result.windows)
        val invalid = assertThrows(UsageFailure::class.java) {
            Codex.parse("""{"rate_limit":{"primary_window":{"used_percent":"0"}}}""", now = 1000)
        }
        assertEquals(Issue.FORMAT, invalid.issue)
    }

    @Test fun importKeepsWorkspaceAndRejectsInvalidCredentials() {
        val auth = Codex.session(
            """{"tokens":{"access_token":"unit-test","account_id":"work-a","refresh_token":"unused"}}""",
        )
        assertEquals("work-a", auth.accountId)
        assertEquals("unit-test", auth.secret)
        for (value in listOf("sk-test", "SID=sample", "abc\r\nOther: injected", """{"tokens":{}}""")) {
            assertThrows(IllegalArgumentException::class.java) { Codex.session(value) }
        }
    }
}
