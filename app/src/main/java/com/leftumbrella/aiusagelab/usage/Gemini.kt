package com.leftumbrella.aiusagelab.usage

import java.net.URLEncoder
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Gemini Apps usage page, distinct from Code Assist / Gemini CLI quota. */
internal object Gemini {
    private const val HOST = "https://gemini.google.com"
    // Persisted UsagePageQuery, see CodexBar's gemini-web provider.
    private const val SIGNATURE = "2/5lDNmBrHIZkSoin7wYb4bP/STTnKMgWgTsrorauoKeg="
    private const val VARIABLES = """{"g1Request":{"entrypoints":["GEMINI_USAGE_SETTINGS_UPGRADE_BANNER"]},"workspaceRequest":{"recommendationsForSurfaceRequests":[]},"includeUsageLimits":true}"""
    private val periods = mapOf("GXU_FIVE_HOURLY" to 18_000L, "GXU_WEEKLY" to 604_800L)

    fun session(input: String, index: Int): Session {
        val text = input.trim()
        val cookie = if (text.startsWith("Cookie:", ignoreCase = true)) text.drop(7).trim() else text
        validateHeader(cookie)
        require(index in 0..9)
        require(cookie.substringBefore('=').matches(Regex("[a-zA-Z0-9_.-]+")) && cookie.contains('='))
        require(cookie.substringAfter('=').isNotBlank())
        return Session(Platform.GEMINI, cookie, googleIndex = index)
    }

    internal fun endpoint(index: Int): String {
        require(index in 0..9)
        // Do not probe other Google accounts if the selected one is signed out.
        return "$HOST/u/$index/_/BardChatUi/graphql/schemas/GEMINI_WEB_GRAPHQL/executeQuery" +
            "?query_signature=${URLEncoder.encode(SIGNATURE, Charsets.UTF_8)}" +
            "&variables=${URLEncoder.encode(VARIABLES, Charsets.UTF_8)}"
    }

    fun fetch(session: Session): Usage {
        val headers = mapOf("Cookie" to session.secret, "Referer" to "$HOST/usage")
        return parse(getUsage(endpoint(session.googleIndex), headers))
    }

    fun parse(body: String): Usage {
        val chunks = parseBody(body.trim().removePrefix(")]}'").trim()) as? JsonArray
            ?: throw UsageFailure(Issue.FORMAT)
        var failure = Issue.FORMAT
        // The first deferred chunk can contain only account metadata or extra credits.
        for (entry in chunks.filterIsInstance<JsonObject>()) {
            val data = entry.obj("data") ?: continue
            if (data["viewer"] == JsonNull) failure = Issue.AUTH
            val viewer = data.obj("viewer") ?: continue
            val limits = viewer.obj("if_can_see_usage_limits")
            val usage = limits?.obj("rpcs")?.get("getUsageInfo") ?: viewer.obj("rpcs")?.get("getUsageInfo")
            if (usage is JsonObject) return decodePools(usage)
            if (usage == JsonNull || viewer["if_can_see_usage_limits"] == JsonNull) {
                val errors = entry["errors"] as? JsonArray ?: continue
                val denied = errors.filterIsInstance<JsonObject>().any { error ->
                    val code = (error.obj("extensions")?.obj("status")?.get("code") as? JsonPrimitive)?.intOrNull
                    val path = error["path"] as? JsonArray
                    val fields = path?.map { (it as? JsonPrimitive)?.content }
                    (code == 7 || code == 16) && fields?.firstOrNull() == "viewer" &&
                        ("getUsageInfo" in fields || "if_can_see_usage_limits" in fields)
                }
                if (denied) failure = Issue.AUTH
            }
        }
        throw UsageFailure(failure)
    }

    private fun decodePools(usage: JsonObject): Usage {
        val pools = usage["pools"] as? JsonArray ?: throw UsageFailure(Issue.FORMAT)
        val known = pools.filterIsInstance<JsonObject>().filter { it.string("poolType") in periods }
        val windows = known.mapNotNull { pool ->
            val used = pool.number("percentageUsed")?.takeIf { it >= 0 } ?: return@mapNotNull null
            val reset = pool.obj("gxu")?.string("windowRefreshesAt")?.let {
                try {
                    Instant.parse(it).epochSecond
                } catch (_: DateTimeParseException) {
                    null
                }
            }
            QuotaWindow(periods[pool.string("poolType")], (100 - used * 100).coerceAtLeast(0.0), reset)
        }
        if (windows.isEmpty()) {
            throw UsageFailure(if (known.isEmpty()) Issue.NO_QUOTA else Issue.FORMAT)
        }
        val plan = if (usage.string("subscriptionTier") == "TIER1") "Pro" else null
        return Usage(windows.distinctBy { it.durationSeconds }.sortedBy { it.durationSeconds }, plan)
    }
}
