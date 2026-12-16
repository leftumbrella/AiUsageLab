package com.leftumbrella.aiusagelab.usage

import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection

private const val MAX_BODY = 1024 * 1024

/** Only called with hard-coded provider endpoints. Never follow a redirect with login material. */
internal fun getUsage(url: String, headers: Map<String, String>): String {
    val connection = URI.create(url).toURL().openConnection() as HttpsURLConnection
    try {
        connection.apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AiUsageLab/0.1 (Android)")
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        when (connection.responseCode) {
            200 -> Unit
            401, 403, in 300..399 -> throw UsageFailure(Issue.AUTH)
            429 -> throw UsageFailure(Issue.RATE_LIMIT)
            400, 404, 422 -> throw UsageFailure(Issue.FORMAT)
            else -> throw UsageFailure(Issue.SERVICE)
        }
        val bytes = connection.inputStream.use { it.readNBytes(MAX_BODY + 1) }
        if (bytes.size > MAX_BODY) throw UsageFailure(Issue.FORMAT)
        val body = bytes.decodeToString().trim()
        if (body.startsWith('<')) throw UsageFailure(Issue.AUTH)
        return body
    } catch (_: IOException) {
        throw UsageFailure(Issue.NETWORK)
    } finally {
        connection.disconnect()
    }
}
