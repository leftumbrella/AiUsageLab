package com.leftumbrella.aiusagelab.widget

import android.app.job.JobParameters
import android.app.job.JobService
import com.leftumbrella.aiusagelab.UsageApplication
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class WidgetRefreshJob : JobService() {
    private var active: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as UsageApplication
        active = app.scope.launch {
            app.accounts.refreshAll(staleOnly = !params.extras.getBoolean(MANUAL))
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        active?.cancel()
        return false
    }
}
