package com.leftumbrella.aiusagelab.usage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal object ChatGpt {
    private const val USAGE_URL = "https://chatgpt.com/backend-api/wham/usage"

    // Keep only the bearer and workspace ID, never the CLI's refresh token or ID token.
    fun session(input: String): Session {
        val text = input.trim()
        val root = if (text.startsWith('{')) {
            try {
                Json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException()
            } catch (_: IllegalArgumentException) {
                throw IllegalArgumentException()
            }
        } else null
        val tokens = root?.obj("tokens") ?: root
        val token = if (tokens != null) {
            tokens.string("access_token") ?: tokens.string("accessToken") ?: throw IllegalArgumentException()
        } else {
            if (text.startsWith("Bearer ", ignoreCase = true)) text.drop(7).trim() else text
        }
        val workspace = tokens?.string("account_id") ?: root?.obj("account")?.string("id")
        validateHeader(token)
        require(!token.startsWith("sk-") && token.matches(Regex("[A-Za-z0-9._~+/-]+=*")))
        if (workspace != null) require(workspace.matches(Regex("[A-Za-z0-9_-]{1,200}")))
        return Session(Platform.CHATGPT, token, workspace)
    }

    fun fetch(session: Session): Usage {
        val headers = buildMap {
            put("Authorization", "Bearer ${session.secret}")
            session.accountId?.let { put("ChatGPT-Account-Id", it) }
        }
        return parse(getUsage(USAGE_URL, headers), System.currentTimeMillis() / 1000)
    }

    fun parse(body: String, now: Long): Usage {
        val root = parseBody(body) as? JsonObject ?: throw UsageFailure(Issue.FORMAT)
        if (!root.containsKey("rate_limit")) throw UsageFailure(Issue.FORMAT)
        val limits = root.obj("rate_limit") ?: throw UsageFailure(Issue.NO_QUOTA)
        // Pro may return a single primary window lasting a week. Order is not a duration.
        val windows = listOf("primary_window", "secondary_window").mapNotNull { key ->
            val window = limits.obj(key) ?: return@mapNotNull null
            val used = window.number("used_percent")?.takeIf { it >= 0 } ?: return@mapNotNull null
            val reset = window.seconds("reset_at")?.takeIf { it <= 253402300799 }
                ?: window.seconds("reset_after_seconds")?.takeIf { it <= 31_536_000 }?.plus(now)
            QuotaWindow(window.seconds("limit_window_seconds"), (100 - used).coerceAtLeast(0.0), reset)
        }
        if (windows.isEmpty()) {
            val hasWindow = limits.obj("primary_window") != null || limits.obj("secondary_window") != null
            throw UsageFailure(if (hasWindow) Issue.FORMAT else Issue.NO_QUOTA)
        }
        return Usage(windows.sortedBy { it.durationSeconds }, root.string("plan_type")?.take(40))
    }
}
