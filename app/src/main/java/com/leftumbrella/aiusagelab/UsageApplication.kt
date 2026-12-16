package com.leftumbrella.aiusagelab

import android.app.Application
import com.leftumbrella.aiusagelab.accounts.AccountRepository
import com.leftumbrella.aiusagelab.accounts.AccountVault
import com.leftumbrella.aiusagelab.usage.Codex
import com.leftumbrella.aiusagelab.widget.UsageWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class UsageApplication : Application() {
    internal val accounts by lazy { AccountRepository(AccountVault(this), Codex::fetch) }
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
