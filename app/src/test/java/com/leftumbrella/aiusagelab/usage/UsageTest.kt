package com.leftumbrella.aiusagelab.usage

import com.leftumbrella.aiusagelab.widget.WidgetReset
import com.leftumbrella.aiusagelab.widget.widgetReset
import com.leftumbrella.aiusagelab.widget.widgetWindows
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UsageTest {
    @Test fun widgetPairsWeeklyAndFiveHourQuotasOnlyWithinOneModelGroup() {
        val weekly = QuotaWindow(604_800, 0.0, null)
        val short = QuotaWindow(18_000, 72.0, null)
        assertEquals(listOf(weekly), listOf(weekly).widgetWindows())
        assertEquals(listOf(weekly, short), listOf(short, weekly).widgetWindows())
        val gemini = weekly.copy(modelGroup = "Gemini")
        val other = short.copy(modelGroup = "Gemini 4 Argon")
        assertEquals(listOf(gemini), listOf(other, gemini).widgetWindows())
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

    @Test fun antigravityPreservesModelsAndUsesTheRemainingFractionDirectly() {
        val result = Antigravity.parse(
            """{"status":"SUCCESS","command":{"name":"usage","data":{"groups":[
                {"name":"Gemini Models","buckets":[
                    {"id":"gemini-weekly","remaining_fraction":0.25,"reset_time":"2026-01-01T00:00:00Z"},
                    {"id":"gemini-5h","remaining_fraction":0}
                ]},
                {"name":"Claude and GPT models","buckets":[
                    {"window":"weekly","remainingFraction":1},
                    {"window":"5h","disabled":true,"remainingFraction":1}
                ]},
                {"name":"Gemini 4 Argon","buckets":[{"window":"weekly","remaining_fraction":0.5}]}
            ]}}}""",
        )
        assertEquals(
            listOf(
                QuotaWindow(18000, 0.0, null, "Gemini"),
                QuotaWindow(604800, 25.0, 1767225600, "Gemini"),
                QuotaWindow(604800, 100.0, null, "Claude / GPT"),
                QuotaWindow(604800, 50.0, null, "Gemini 4 Argon"),
            ), result.windows,
        )
    }

    @Test fun antigravityRejectsUnrelatedReportsAndNeverGuessesMissingValues() {
        val groups = """{"groups":[{"name":"Gemini","buckets":[
            {"window":"5h","remaining_fraction":1.1},{"window":"weekly","remaining_fraction":null},
            {"window":"daily","remaining_count":0}]}]}"""
        assertEquals(listOf(QuotaWindow(86400, null, null, "Gemini", 0)), Antigravity.parse(groups).windows)
        for (value in listOf(
            """{"status":"ERROR","command":{"name":"usage","data":$groups}}""",
            """{"status":"SUCCESS","command":{"name":"models","data":$groups}}""",
            """[{"data":{"viewer":{"rpcs":{"getUsageInfo":{"pools":[]}}}}}]""",
            """{"groups":[{"name":"Gemini","buckets":[{"window":"5h","disabled":true,"remainingFraction":0.5}]}]}""",
            "Cookie: SID=example",
        )) assertThrows(UsageFailure::class.java) { Antigravity.parse(value) }
    }

    @Test fun chatGptPreservesSingleWeeklyWindowAndZeroBalance() {
        val result = ChatGpt.parse(
            """{"plan_type":"pro","rate_limit":{
                "primary_window":{"used_percent":100,"limit_window_seconds":604800,"reset_after_seconds":75},
                "secondary_window":null}}""",
            now = 1000,
        )
        assertEquals(Usage(listOf(QuotaWindow(604800, 0.0, 1075)), "pro"), result)
    }

    @Test fun chatGptDoesNotInventAnUnusedWindow() {
        val result = ChatGpt.parse(
            """{"rate_limit":{"primary_window":{"reset_at":987},
                "secondary_window":{"used_percent":12.5,"reset_at":1234,"reset_after_seconds":60}}}""",
            now = 1000,
        )
        assertEquals(listOf(QuotaWindow(null, 87.5, 1234)), result.windows)
        val invalid = assertThrows(UsageFailure::class.java) {
            ChatGpt.parse("""{"rate_limit":{"primary_window":{"used_percent":"0"}}}""", now = 1000)
        }
        assertEquals(Issue.FORMAT, invalid.issue)
    }

    @Test fun importKeepsWorkspaceAndRejectsCrossProviderCredentials() {
        val auth = ChatGpt.session(
            """{"tokens":{"access_token":"unit-test","account_id":"work-a","refresh_token":"unused"}}""",
        )
        assertEquals("work-a", auth.accountId)
        assertEquals("unit-test", auth.secret)
        for (value in listOf("sk-test", "SID=sample", "abc\r\nOther: injected", """{"tokens":{}}""")) {
            assertThrows(IllegalArgumentException::class.java) { ChatGpt.session(value) }
        }
    }
}
