package com.leftumbrella.aiusagelab

import android.app.Application
import com.leftumbrella.aiusagelab.accounts.AccountRepository
import com.leftumbrella.aiusagelab.accounts.AccountVault
import com.leftumbrella.aiusagelab.usage.ChatGpt
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.readAntigravityReport
import com.leftumbrella.aiusagelab.widget.UsageWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class UsageApplication : Application() {
    internal val accounts by lazy {
        AccountRepository(AccountVault(this)) { session ->
            when (session.platform) {
                Platform.CHATGPT -> ChatGpt.fetch(session)
                Platform.ANTIGRAVITY -> contentResolver.readAntigravityReport(requireNotNull(session.reportUri))
            }
        }
    }
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        scope.launch(Dispatchers.IO) {
            accounts.state.collect { state ->
                if (state.loaded || state.storageError) UsageWidget.publish(this@UsageApplication, state)
            }
        }
    }
}
