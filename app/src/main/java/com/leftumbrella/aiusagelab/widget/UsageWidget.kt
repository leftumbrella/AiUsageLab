package com.leftumbrella.aiusagelab.widget

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import android.view.View
import android.widget.RemoteViews
import com.leftumbrella.aiusagelab.MainActivity
import com.leftumbrella.aiusagelab.R
import com.leftumbrella.aiusagelab.UsageApplication
import com.leftumbrella.aiusagelab.accounts.Account
import com.leftumbrella.aiusagelab.accounts.Dashboard
import com.leftumbrella.aiusagelab.ui.status
import com.leftumbrella.aiusagelab.ui.icon
import com.leftumbrella.aiusagelab.ui.message
import com.leftumbrella.aiusagelab.ui.balance
import com.leftumbrella.aiusagelab.ui.isLow
import com.leftumbrella.aiusagelab.ui.period
import com.leftumbrella.aiusagelab.ui.resetLabel
import com.leftumbrella.aiusagelab.usage.Issue
import com.leftumbrella.aiusagelab.usage.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val REFRESH = "com.leftumbrella.aiusagelab.REFRESH"
private const val REFRESH_JOB = 1
internal const val MANUAL = "manual"

class UsageWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == REFRESH) update(context, manual = true)
        else super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manual = false)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, options: Bundle,
    ) {
        update(context, manual = null)
    }

    // A resize only redraws. Periodic and manual network work may outlive the broadcast.
    private fun update(context: Context, manual: Boolean?) {
        val pending = goAsync()
        val app = context.applicationContext as UsageApplication
        app.scope.launch(Dispatchers.IO) {
            try {
                app.accounts.load()
                val state = app.accounts.state.value
                publish(app, state)
                if (manual == null || state.accounts.none { it.canRefresh && !it.refreshing }) return@launch
                val job = JobInfo.Builder(REFRESH_JOB, ComponentName(app, WidgetRefreshJob::class.java))
                    .setExtras(PersistableBundle().apply { putBoolean(MANUAL, manual) })
                if (manual || state.accounts.any { it.platform == Platform.ANTIGRAVITY && it.canRefresh }) {
                    job.setOverrideDeadline(0)
                } else {
                    job.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                }
                app.getSystemService(JobScheduler::class.java).schedule(job.build())
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        internal fun publish(context: Context, state: Dashboard) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, UsageWidget::class.java))
            for (id in ids) {
                val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                manager.updateAppWidget(id, views(context, state, wide = width >= 295))
            }
        }

        internal fun views(context: Context, state: Dashboard, wide: Boolean): RemoteViews {
            val open = Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            val activity = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE)
            val refresh = Intent(context, UsageWidget::class.java).setAction(REFRESH)
            val request = PendingIntent.getBroadcast(context, 0, refresh, PendingIntent.FLAG_IMMUTABLE)
            return RemoteViews(context.packageName, R.layout.widget).apply {
                setOnClickPendingIntent(R.id.widget_title, activity)
                setOnClickPendingIntent(R.id.widget_empty, activity)
                setOnClickPendingIntent(R.id.widget_refresh, request)
                val empty = state.accounts.isEmpty()
                setViewVisibility(R.id.widget_refresh, if (state.accounts.any { it.canRefresh }) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.widget_empty, if (empty) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.widget_accounts, if (empty) View.GONE else View.VISIBLE)
                setTextViewText(R.id.widget_empty, context.getString(
                    if (state.storageError) R.string.widget_error else R.string.widget_open,
                ))
                // Always replace the collection, also when the last account was deleted.
                val rows = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
                state.accounts.sortedBy { it.platform }.forEachIndexed { index, account ->
                    rows.addItem(index.toLong(), row(context, account, wide))
                }
                setRemoteAdapter(R.id.widget_accounts, rows.build())
                setPendingIntentTemplate(R.id.widget_accounts, activity)
            }
        }

        private fun row(context: Context, account: Account, wide: Boolean) =
            RemoteViews(context.packageName, R.layout.widget_account).apply {
                setOnClickFillInIntent(R.id.widget_row, Intent())
                setImageViewResource(R.id.widget_platform, account.platform.icon)
                setContentDescription(R.id.widget_platform, account.platform.title)
                setTextViewText(R.id.widget_name, account.name)
                setTextViewText(R.id.widget_updated, account.status(compact = true))
                val error = account.issue?.takeUnless { it == Issue.LINK_REPORT || account.refreshing }
                    ?.message?.substringBefore('，')
                setViewVisibility(R.id.widget_error, if (error == null) View.GONE else View.VISIBLE)
                setTextViewText(R.id.widget_error, error)
                removeAllViews(R.id.widget_meters)
                var previous: String? = null
                account.usage?.windows?.forEach { window ->
                    val group = window.modelGroup
                    if (group != null && group != previous) {
                        val heading = RemoteViews(context.packageName, R.layout.widget_group)
                        heading.setTextViewText(R.id.widget_group, group)
                        addView(R.id.widget_meters, heading)
                    }
                    previous = group
                    val meter = RemoteViews(context.packageName, R.layout.widget_meter).apply {
                        setTextViewText(R.id.widget_period, window.period)
                        setTextViewText(R.id.widget_percent, window.balance)
                        val percent = window.remainingPercent
                        setViewVisibility(R.id.widget_progress, if (percent == null) View.INVISIBLE else View.VISIBLE)
                        if (percent != null) setProgressBar(R.id.widget_progress, 1000, (percent * 10).toInt(), false)
                        setTextColor(R.id.widget_percent, context.getColor(
                            if (window.isLow) R.color.widget_error else R.color.widget_accent,
                        ))
                        setViewVisibility(R.id.widget_reset, if (wide) View.VISIBLE else View.GONE)
                        setTextViewText(R.id.widget_reset, window.resetLabel())
                    }
                    addView(R.id.widget_meters, meter)
                }
            }
    }
}
