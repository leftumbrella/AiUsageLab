package com.leftumbrella.aiusagelab

import android.app.Application
import com.leftumbrella.aiusagelab.accounts.AccountRepository
import com.leftumbrella.aiusagelab.accounts.AccountVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class UsageApplication : Application() {
    internal val accounts by lazy { AccountRepository(AccountVault(this)) }
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}
