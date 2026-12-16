package com.leftumbrella.aiusagelab.usage

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.leftumbrella.aiusagelab.UsageApplication
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Receives only structured quota reports from the ADB sync task. No intent filters or credential imports. */
class AntigravitySyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "${context.packageName}.SYNC_ANTIGRAVITY" || !isOrderedBroadcast) return
        val key = intent.getStringExtra("profile") ?: return
        val encoded = intent.getStringExtra("report") ?: return
        if (!key.matches(Regex("[0-9a-f]{64}")) || encoded.length !in 1..24000) return
        val create = intent.getBooleanExtra("create", false)
        val app = context.applicationContext as UsageApplication
        val pending = goAsync()
        app.scope.launch(Dispatchers.IO) {
            try {
                val report = Antigravity.parse(Base64.getUrlDecoder().decode(encoded).decodeToString())
                if (app.accounts.syncAntigravity(key, report, create)) {
                    pending.resultCode = Activity.RESULT_OK
                    pending.resultData = "quota-windows=${report.windows.size}"
                }
            } catch (_: IllegalArgumentException) {
                pending.resultCode = Activity.RESULT_CANCELED
            } catch (_: UsageFailure) {
                pending.resultCode = Activity.RESULT_CANCELED
            } finally {
                pending.finish()
            }
        }
    }
}
