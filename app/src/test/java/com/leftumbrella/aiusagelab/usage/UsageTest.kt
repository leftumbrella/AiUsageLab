package com.leftumbrella.aiusagelab.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UsageTest {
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
