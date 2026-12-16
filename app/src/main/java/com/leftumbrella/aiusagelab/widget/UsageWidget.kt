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
                if (manual == null || state.accounts.all { it.refreshing }) return@launch
                val job = JobInfo.Builder(REFRESH_JOB, ComponentName(app, WidgetRefreshJob::class.java))
                    .setExtras(PersistableBundle().apply { putBoolean(MANUAL, manual) })
                if (manual) {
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
            val accounts = state.accounts.map { account ->
                val meters = account.usage?.windows.orEmpty().widgetWindows().map { window ->
                    val reset = window.widgetReset(now)
                    reset.nextChange?.let { nextChange = minOf(nextChange, it) }
                    window to reset.label
                }
                account to meters
            }
            val side = context.resources.getDimension(R.dimen.widget_account_size) /
                context.resources.displayMetrics.density
            for (id in ids) {
                val layouts = manager.getAppWidgetOptions(id).widgetSizes().associateWith { host ->
                    val grid = widgetGrid(host.width, host.height, side, accounts.size)
                    val tiles = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
                    accounts.forEachIndexed { index, (account, meters) ->
                        val lastColumn = (index + 1) % grid.columns == 0
                        tiles.addItem(index.toLong(), tile(context, account, meters, lastColumn))
                    }
                    views(context, state, tiles.build(), host, grid, side)
                }
                manager.updateAppWidget(id, RemoteViews(layouts))
            }

            // Coalesce countdowns across accounts. Never wake the tablet for a label change.
            val alarms = context.getSystemService(AlarmManager::class.java)
            val redraw = redrawIntent(context)
            if (nextChange == Long.MAX_VALUE) alarms.cancel(redraw)
            else alarms.set(AlarmManager.RTC, maxOf(now + 60, nextChange) * 1000, redraw)
        }

        private fun Bundle.widgetSizes(): List<SizeF> {
            val sizes = getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            // RemoteViews supports up to 16 sizes. Some hosts only provide orientation bounds.
            if (!sizes.isNullOrEmpty()) return sizes.take(16)
            fun size(width: String, height: String) = SizeF(getInt(width).toFloat(), getInt(height).toFloat())
            return listOf(
                size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT),
                size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),
            )
        }

        private fun redrawIntent(context: Context) = PendingIntent.getBroadcast(
            context, 0, Intent(context, UsageWidget::class.java).setAction(REDRAW), PendingIntent.FLAG_IMMUTABLE,
        )

        private fun views(
            context: Context, state: Dashboard, tiles: RemoteViews.RemoteCollectionItems,
            host: SizeF, grid: WidgetGrid, side: Float,
        ): RemoteViews {
            val open = Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            val activity = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE)
            val refresh = Intent(context, UsageWidget::class.java).setAction(REFRESH)
            val request = PendingIntent.getBroadcast(context, 0, refresh, PendingIntent.FLAG_IMMUTABLE)
            return RemoteViews(context.packageName, R.layout.widget).apply {
                // ColorOS scales a wrap-content widget to fill its desktop slot.
                setIntDimen(android.R.id.background, "setMinimumWidth", host.width, COMPLEX_UNIT_DIP)
                setIntDimen(android.R.id.background, "setMinimumHeight", host.height, COMPLEX_UNIT_DIP)
                setViewLayoutWidth(R.id.widget_grid, grid.columns * side, COMPLEX_UNIT_DIP)
                setViewLayoutHeight(R.id.widget_grid, grid.rows * side, COMPLEX_UNIT_DIP)
                setOnClickPendingIntent(R.id.widget_empty, activity)
                setOnClickPendingIntent(R.id.widget_refresh, request)
                val empty = state.accounts.isEmpty()
                visible(R.id.widget_grid, !empty)
                visible(R.id.widget_empty, empty)
                setTextViewText(R.id.widget_empty, context.getString(
                    if (state.storageError) R.string.widget_error else R.string.widget_open,
                ))
                setInt(R.id.widget_accounts, "setNumColumns", grid.columns)
                setRemoteAdapter(R.id.widget_accounts, tiles)
                setPendingIntentTemplate(R.id.widget_accounts, activity)
            }
        }

        private fun tile(
            context: Context, account: Account, meters: List<Pair<QuotaWindow, String>>, lastColumn: Boolean,
        ) = RemoteViews(context.packageName, R.layout.widget_account).apply {
            val dual = meters.size > 1
            square(R.id.widget_dial, if (dual) 60f else 70f)
            square(R.id.widget_icon, if (dual) 23f else 28f)
            // Leave room for the fixed refresh button as rows scroll past it.
            setViewLayoutMargin(
                R.id.widget_heading, RemoteViews.MARGIN_END, if (lastColumn) 22f else 0f, COMPLEX_UNIT_DIP,
            )
            setOnClickFillInIntent(R.id.widget_row, Intent())
            setTextViewText(R.id.widget_name, account.name)
            val error = if (account.refreshing) null else account.issue?.message
            val warning = error?.takeIf { meters.isNotEmpty() }?.substringBefore('，')
            setTextViewText(R.id.widget_updated, warning ?: account.status(compact = true))
            textColor(R.id.widget_updated, if (warning == null) R.color.widget_secondary else R.color.widget_error)
            visible(R.id.widget_meters, meters.isNotEmpty())
            visible(R.id.widget_error, meters.isEmpty() && error != null)
            setTextViewText(R.id.widget_error, error)

            ring(R.id.widget_outer, meters.getOrNull(0)?.first)
            ring(R.id.widget_inner, meters.getOrNull(1)?.first)
            removeAllViews(R.id.widget_meters)
            for ((window, reset) in meters) {
                val meter = RemoteViews(context.packageName, R.layout.widget_meter).apply {
                    setTextViewText(R.id.widget_percent, window.balance)
                    setContentDescription(R.id.widget_percent, "${window.period} ${window.balance}")
                    setTextViewText(R.id.widget_reset, reset)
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
