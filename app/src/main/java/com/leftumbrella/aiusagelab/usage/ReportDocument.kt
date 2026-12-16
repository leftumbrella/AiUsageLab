package com.leftumbrella.aiusagelab.usage

import android.content.ContentResolver
import android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED
import androidx.core.net.toUri
import java.io.IOException

internal fun ContentResolver.readAntigravityReport(source: String): Usage {
    val uri = source.toUri()
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw UsageFailure(Issue.REPORT_FILE)
    try {
        val bytes = openInputStream(uri)?.use { it.readNBytes(Antigravity.MAX_BYTES + 1) }
            ?: throw UsageFailure(Issue.REPORT_FILE)
        if (bytes.size > Antigravity.MAX_BYTES) throw UsageFailure(Issue.REPORT_FORMAT)
        val usage = Antigravity.parse(bytes.decodeToString())
        // Some document providers omit modification times. Unchanged readings keep their first timestamp.
        val modified = runCatching {
            query(uri, arrayOf(COLUMN_LAST_MODIFIED), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        }.getOrNull()?.takeIf { it in 1..System.currentTimeMillis() }
        return usage.copy(sourceModifiedAt = modified)
    } catch (error: UsageFailure) {
        if (error.issue == Issue.FORMAT) throw UsageFailure(Issue.REPORT_FORMAT)
        throw error
    } catch (_: IOException) {
        throw UsageFailure(Issue.REPORT_FILE)
    } catch (_: SecurityException) {
        throw UsageFailure(Issue.REPORT_FILE)
    }
}
