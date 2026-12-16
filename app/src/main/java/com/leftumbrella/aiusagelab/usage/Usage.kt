package com.leftumbrella.aiusagelab.usage

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

@Serializable
enum class Platform(val title: String) {
    CHATGPT("ChatGPT"),
    ANTIGRAVITY("Antigravity"),
}

@Serializable
data class QuotaWindow(
    val durationSeconds: Long?,
    val remainingPercent: Double?,
    val resetEpochSeconds: Long?,
    val modelGroup: String? = null,
    val remainingCount: Long? = null,
    val periodName: String? = null,
)

@Serializable
data class Usage(
    val windows: List<QuotaWindow>,
    val plan: String? = null,
    val sourceModifiedAt: Long? = null,
)

@Serializable
enum class Issue { AUTH, RATE_LIMIT, NETWORK, SERVICE, FORMAT, NO_QUOTA, LINK_REPORT, REPORT_FILE, REPORT_FORMAT }

class UsageFailure(val issue: Issue) : Exception()

// A regular class keeps credentials out of generated toString() methods.
@Serializable
class Session(
    val platform: Platform,
    val secret: String = "",
    val accountId: String? = null,
    val reportUri: String? = null,
    val cliKey: String? = null,
) {
    val canRefresh: Boolean get() = platform == Platform.CHATGPT || reportUri != null
}

internal data class AccountInput(val session: Session, val report: Usage? = null)

internal fun parseBody(text: String) = try {
    Json.parseToJsonElement(text)
} catch (_: IllegalArgumentException) {
    throw UsageFailure(Issue.FORMAT)
}

internal fun JsonObject.obj(key: String) = get(key) as? JsonObject

internal fun JsonObject.string(key: String) =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.number(key: String) =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

internal fun JsonObject.seconds(key: String) =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it > 0 }

internal fun validateHeader(value: String) {
    require(value.isNotBlank() && value.length <= 65536 && value.all { it in ' '..'~' })
}
