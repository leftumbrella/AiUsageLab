package com.leftumbrella.aiusagelab.usage

import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** Official agy usage --json output. No session credentials or raw CLI logs are retained. */
internal object Antigravity {
    const val MAX_BYTES = 1024 * 1024

    fun parse(input: String): Usage {
        if (input.length > MAX_BYTES) throw UsageFailure(Issue.FORMAT)
        val root = parseBody(input.trim().removePrefix("\uFEFF")) as? JsonObject
            ?: throw UsageFailure(Issue.FORMAT)
        val payload = if ("command" in root || "status" in root) {
            val command = root.obj("command")
            if (root.string("status") != "SUCCESS" || command?.string("name") != "usage") {
                throw UsageFailure(Issue.FORMAT)
            }
            command.obj("data") ?: throw UsageFailure(Issue.FORMAT)
        } else root
        val groups = payload["groups"] as? JsonArray ?: throw UsageFailure(Issue.FORMAT)
        val windows = groups.filterIsInstance<JsonObject>().flatMap { group ->
            val buckets = group["buckets"] as? JsonArray ?: return@flatMap emptyList()
            val name = group.label() ?: return@flatMap emptyList()
            val label = when (name.lowercase(Locale.ROOT)) {
                "gemini models" -> "Gemini"
                "claude and gpt models", "claude + gpt models" -> "Claude / GPT"
                else -> name
            }
            buckets.filterIsInstance<JsonObject>().mapNotNull { it.window(label) }.sortedBy { it.durationSeconds }
        }
        if (windows.isEmpty()) throw UsageFailure(Issue.NO_QUOTA)
        // Imported content must also fit in a RemoteViews transaction.
        if (windows.size > 64) throw UsageFailure(Issue.REPORT_FORMAT)
        return Usage(windows)
    }

    private fun JsonObject.label() =
        (string("name") ?: string("displayName") ?: string("display_name"))?.trim()?.takeIf { it.isNotEmpty() }?.take(80)

    private fun JsonObject.window(group: String): QuotaWindow? {
        if ((get("disabled") as? JsonPrimitive)?.booleanOrNull == true) return null
        val quota = obj("remaining") ?: this
        val fraction = (quota.number("remaining_fraction") ?: quota.number("remainingFraction"))
            ?.takeIf { it in 0.0..1.0 }
        val count = ((quota["remaining_count"] ?: quota["remainingCount"]) as? JsonPrimitive)
            ?.longOrNull?.takeIf { it >= 0 }
        if (fraction == null && count == null) return null

        val cadence = string("window")?.trim()?.takeIf { it.isNotEmpty() }
        val id = string("id") ?: string("bucketId") ?: string("bucket_id")
        val hint = (cadence ?: id ?: label()).orEmpty().lowercase(Locale.ROOT)
        val seconds = when {
            "weekly" in hint || hint == "7d" -> 604_800L
            "5h" in hint || "5-hour" in hint || "five hour" in hint || "five-hour" in hint || "session" in hint -> 18_000L
            "daily" in hint || hint == "24h" -> 86_400L
            else -> null
        }
        val reset = (string("reset_time") ?: string("resetTime"))?.let {
            try {
                Instant.parse(it).epochSecond
            } catch (_: DateTimeParseException) {
                null
            }
        }
        return QuotaWindow(
            durationSeconds = seconds,
            remainingPercent = fraction?.times(100),
            resetEpochSeconds = reset,
            modelGroup = group,
            remainingCount = count,
            periodName = if (seconds == null) (cadence ?: label() ?: id)?.take(40) else null,
        )
    }
}
