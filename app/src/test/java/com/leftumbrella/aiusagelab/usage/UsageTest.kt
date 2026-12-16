package com.leftumbrella.aiusagelab.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UsageTest {
    @Test fun geminiReadsDeferredUsageAndIgnoresCredits() {
        val result = Gemini.parse(
            """)]}'
            [
              {"data":{"viewer":{"if_extra_usage_enabled":{"rpcs":{"getUsageInfo":{"pools":[]}}}}}},
              {"data":{"viewer":{"if_can_see_usage_limits":{"rpcs":{"getUsageInfo":{"pools":[
                {"poolType":"GXU_WEEKLY","percentageUsed":0.125,"gxu":{"windowRefreshesAt":"bad-date"}},
                {"poolType":"GXU_FIVE_HOURLY","percentageUsed":0,"gxu":{"windowRefreshesAt":"2026-01-01T00:00:00.000Z"}}
              ]}}}}}}
            ]""",
        )
        assertEquals(
            listOf(QuotaWindow(18000, 100.0, 1767225600), QuotaWindow(604800, 87.5, null)),
            result.windows,
        )
    }

    @Test fun geminiLegacyResponseAndAccountSelection() {
        val session = Gemini.session("Cookie: SID=test; pref=xyz", 2)
        assertEquals("SID=test; pref=xyz", session.secret)
        assertEquals("https://gemini.google.com/u/2/", Gemini.endpoint(session.googleIndex).substringBefore("_/"))
        assertThrows(IllegalArgumentException::class.java) { Gemini.session("SID=test\nOther: header", 0) }
        val usage = Gemini.parse(
            """[{"data":{"viewer":{"rpcs":{"getUsageInfo":{"pools":[
               {"poolType":"GXU_WEEKLY","percentageUsed":1.1},
               {"poolType":"GXU_FIVE_HOURLY","percentageUsed":null}
            ]}}}}}]""",
        )
        assertEquals(listOf(QuotaWindow(604800, 0.0, null)), usage.windows)
    }

    @Test fun signedOutAndUnknownResponsesAreDifferentErrors() {
        val denied = """[{"data":{"viewer":{"if_can_see_usage_limits":null}},
            "errors":[{"extensions":{"status":{"code":16}},"path":["viewer","if_can_see_usage_limits"]}]}]"""
        assertEquals(Issue.AUTH, assertThrows(UsageFailure::class.java) { Gemini.parse(denied) }.issue)
        assertEquals(Issue.FORMAT, assertThrows(UsageFailure::class.java) { Gemini.parse("[]") }.issue)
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
