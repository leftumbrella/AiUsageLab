package com.leftumbrella.aiusagelab.widget

import android.app.AlarmManager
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
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.util.TypedValue.COMPLEX_UNIT_SP
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import com.leftumbrella.aiusagelab.MainActivity
import com.leftumbrella.aiusagelab.R
import com.leftumbrella.aiusagelab.UsageApplication
import com.leftumbrella.aiusagelab.accounts.Account
import com.leftumbrella.aiusagelab.accounts.Dashboard
import com.leftumbrella.aiusagelab.ui.balance
import com.leftumbrella.aiusagelab.ui.isLow
import com.leftumbrella.aiusagelab.ui.message
import com.leftumbrella.aiusagelab.ui.period
import com.leftumbrella.aiusagelab.ui.status
import com.leftumbrella.aiusagelab.usage.Issue
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.QuotaWindow
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val REFRESH = "com.leftumbrella.aiusagelab.REFRESH"
private const val REDRAW = "com.leftumbrella.aiusagelab.REDRAW"
private const val REFRESH_JOB = 1
internal const val MANUAL = "manual"

class UsageWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            REFRESH -> update(context, manual = true)
            REDRAW -> update(context, manual = null)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(redrawIntent(context))
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manual = false)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, options: Bundle,
    ) {
        update(context, manual = null)
    }

    // Resizing and countdown changes use only the last reading. Network work runs in a job.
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
            if (ids.isEmpty()) return
            val now = Instant.now().epochSecond
            var nextChange = Long.MAX_VALUE
            val accounts = state.accounts.sortedBy { it.platform }.map { account ->
                val meters = account.usage?.windows.orEmpty().widgetWindows().map { window ->
                    val reset = window.widgetReset(now)
                    reset.nextChange?.let { nextChange = minOf(nextChange, it) }
                    window to reset.label
                }
                account to meters
            }
            fun layout(compact: Boolean): RemoteViews {
                val tiles = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
                accounts.forEachIndexed { index, (account, meters) ->
                    tiles.addItem(index.toLong(), tile(context, account, meters, compact))
                }
                return views(context, state, tiles.build(), compact)
            }

            // Two standard rows need 48dp for the header, 2 × 168dp, a 10dp gap and 10dp below.
            val widget = if (accounts.size <= 1) layout(compact = false) else RemoteViews(
                mapOf(
                    SizeF(190f, 226f) to layout(compact = true),
                    SizeF(190f, 404f) to layout(compact = false),
                ),
            )
            manager.updateAppWidget(ids, widget)

            // Coalesce countdowns across accounts. Never wake the tablet for a label change.
            val alarms = context.getSystemService(AlarmManager::class.java)
            val redraw = redrawIntent(context)
            if (nextChange == Long.MAX_VALUE) alarms.cancel(redraw)
            else alarms.set(AlarmManager.RTC, maxOf(now + 60, nextChange) * 1000, redraw)
        }

        private fun redrawIntent(context: Context) = PendingIntent.getBroadcast(
            context, 0, Intent(context, UsageWidget::class.java).setAction(REDRAW), PendingIntent.FLAG_IMMUTABLE,
        )

        private fun views(
            context: Context, state: Dashboard, tiles: RemoteViews.RemoteCollectionItems, compact: Boolean,
        ): RemoteViews {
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
                visible(R.id.widget_refresh, state.accounts.any { it.canRefresh })
                visible(R.id.widget_empty, empty)
                visible(R.id.widget_accounts, !empty)
                setTextViewText(R.id.widget_empty, context.getString(
                    if (state.storageError) R.string.widget_error else R.string.widget_open,
                ))
                val inset = if (compact && state.accounts.size <= 4) 34f else 10f
                setViewLayoutMargin(R.id.widget_accounts, RemoteViews.MARGIN_START, inset, COMPLEX_UNIT_DIP)
                setViewLayoutMargin(R.id.widget_accounts, RemoteViews.MARGIN_END, inset, COMPLEX_UNIT_DIP)
                setIntDimen(R.id.widget_accounts, "setColumnWidth", if (compact) 116f else 168f, COMPLEX_UNIT_DIP)
                setRemoteAdapter(R.id.widget_accounts, tiles)
                setPendingIntentTemplate(R.id.widget_accounts, activity)
            }
        }

        private fun tile(
            context: Context, account: Account, meters: List<Pair<QuotaWindow, String>>, compact: Boolean,
        ) = RemoteViews(context.packageName, R.layout.widget_account).apply {
            square(R.id.widget_row, if (compact) 112f else 168f)
            square(R.id.widget_dial, if (compact) 52f else 86f)
            square(R.id.widget_inner, if (compact) 38f else 64f)
            square(R.id.widget_platform, if (compact) 21f else 34f)
            setViewLayoutWidth(R.id.widget_heading, if (compact) 96f else 146f, COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.widget_heading, if (compact) 23f else 32f, COMPLEX_UNIT_DIP)
            val longReset = meters.any { (_, reset) -> reset.length > 6 }
            val meterWidth = if (!compact) 146f else if (longReset) 104f else 98f
            setViewLayoutWidth(R.id.widget_meters, meterWidth, COMPLEX_UNIT_DIP)
            setTextViewTextSize(R.id.widget_name, COMPLEX_UNIT_SP, if (compact) 13f else 14f)
            setOnClickFillInIntent(R.id.widget_row, Intent())
            val (icon, platform) = when (account.platform) {
                Platform.CHATGPT -> R.drawable.ic_chatgpt to "ChatGPT"
                Platform.ANTIGRAVITY -> R.drawable.ic_gemini to "Gemini"
            }
            setImageViewResource(R.id.widget_platform, icon)
            setContentDescription(R.id.widget_platform, platform)
            setTextViewText(R.id.widget_name, account.name)
            val error = account.issue?.takeUnless { it == Issue.LINK_REPORT || account.refreshing }?.message
            val warning = error?.takeIf { meters.isNotEmpty() }?.substringBefore('，')
            val showStatus = !compact || account.refreshing || account.issue != null || meters.isEmpty()
            setInt(R.id.widget_name, "setGravity", if (showStatus) Gravity.START else Gravity.CENTER)
            visible(R.id.widget_updated, showStatus)
            setTextViewText(R.id.widget_updated, warning ?: account.status(compact = true))
            textColor(R.id.widget_updated, if (warning == null) R.color.widget_secondary else R.color.widget_error)
            visible(R.id.widget_meters, meters.isNotEmpty())
            visible(R.id.widget_error, meters.isEmpty() && error != null)
            setTextViewText(R.id.widget_error, error)

            val rings = meters.mapNotNull { (window, _) -> window.takeIf { it.remainingPercent != null } }
            ring(R.id.widget_outer, rings.getOrNull(0))
            ring(R.id.widget_inner, rings.getOrNull(1))
            removeAllViews(R.id.widget_meters)
            for ((window, reset) in meters) {
                val meter = RemoteViews(context.packageName, R.layout.widget_meter).apply {
                    val period = when {
                        compact && window.durationSeconds == WEEK -> "周"
                        compact && window.durationSeconds == FIVE_HOURS -> "5h"
                        else -> window.period
                    }
                    val periodWidth = if (!compact) 36f else if (longReset) 16f else 19f
                    setViewLayoutHeight(R.id.widget_meter, if (compact) 15f else 21f, COMPLEX_UNIT_DIP)
                    setViewLayoutWidth(R.id.widget_period, periodWidth, COMPLEX_UNIT_DIP)
                    setTextViewTextSize(R.id.widget_percent, COMPLEX_UNIT_SP, if (compact) 11f else 14f)
                    setTextViewText(R.id.widget_period, period)
                    setTextViewText(R.id.widget_percent, window.balance)
                    setTextViewText(R.id.widget_reset, reset)
                    textColor(R.id.widget_period, window.color)
                    textColor(R.id.widget_percent, if (window.isLow) R.color.widget_error else window.color)
                }
                addView(R.id.widget_meters, meter)
            }
        }

        private val QuotaWindow.color: Int
            get() = if (durationSeconds == FIVE_HOURS) R.color.widget_five_hour else R.color.widget_week

        private fun RemoteViews.square(id: Int, side: Float) {
            setViewLayoutWidth(id, side, COMPLEX_UNIT_DIP)
            setViewLayoutHeight(id, side, COMPLEX_UNIT_DIP)
        }

        private fun RemoteViews.visible(id: Int, show: Boolean) =
            setViewVisibility(id, if (show) View.VISIBLE else View.GONE)

        private fun RemoteViews.textColor(id: Int, resource: Int) =
            setColorStateList(id, "setTextColor", resource)

        private fun RemoteViews.ring(id: Int, window: QuotaWindow?) {
            val percent = window?.remainingPercent
            visible(id, percent != null)
            if (percent != null) {
                setProgressBar(id, 1000, (percent * 10).toInt(), false)
                setColorStateList(id, "setProgressTintList", window.color)
            }
        }
    }
}
