package com.leftumbrella.aiusagelab.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leftumbrella.aiusagelab.R
import com.leftumbrella.aiusagelab.accounts.Account
import com.leftumbrella.aiusagelab.accounts.Dashboard
import com.leftumbrella.aiusagelab.usage.Issue
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.QuotaWindow
import com.leftumbrella.aiusagelab.usage.AccountInput
import com.leftumbrella.aiusagelab.widget.UsageWidget

private data class EditTarget(val platform: Platform, val account: Account? = null)

@Composable
internal fun Overview(
    dashboard: Dashboard,
    refresh: (String?) -> Unit,
    save: suspend (String?, String, AccountInput?) -> Boolean,
    delete: suspend (String) -> Boolean,
) {
    var editor by remember { mutableStateOf<EditTarget?>(null) }
    val accounts = dashboard.accounts
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            val wide = maxWidth >= 800.dp
            val padding = if (maxWidth >= 600.dp) 32.dp else 16.dp
            Column(
                Modifier.widthIn(max = 1200.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = padding, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(R.drawable.ic_gauge), contentDescription = null,
                        modifier = Modifier.size(34.dp).background(Color(0xFF074E45), RoundedCornerShape(11.dp))
                            .padding(1.dp), tint = Color.Unspecified,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("AiUsageLab", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    val context = LocalContext.current
                    val widgets = remember(context) { AppWidgetManager.getInstance(context) }
                    if (remember(widgets) { widgets.isRequestPinAppWidgetSupported }) {
                        TextButton(onClick = {
                            val widget = ComponentName(context, UsageWidget::class.java)
                            if (!widgets.requestPinAppWidget(widget, null, null)) {
                                Toast.makeText(context, "请从桌面添加小组件", Toast.LENGTH_SHORT).show()
                            }
                        }) { Text("添加小组件") }
                    }
                }
                if (!dashboard.loaded && !dashboard.storageError) {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    return@Column
                }
                if (dashboard.storageError) {
                    Text("无法读写本地账号数据，请检查设备存储后重试", color = colors.error)
                    if (!dashboard.loaded) {
                        Button(onClick = { refresh(null) }) { Text("重试") }
                        return@Column
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (accounts.isEmpty()) "添加账号" else "剩余额度",
                        modifier = Modifier.weight(1f), fontSize = 31.sp, fontWeight = FontWeight.Bold,
                    )
                    if (accounts.any { it.canRefresh }) {
                        TextButton(
                            onClick = { refresh(null) }, enabled = accounts.none { it.refreshing },
                        ) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("全部刷新")
                        }
                    }
                }
                @Composable
                fun group(platform: Platform, modifier: Modifier) {
                    ProviderGroup(
                        platform, accounts.filter { it.platform == platform }, modifier,
                        edit = { editor = EditTarget(platform, it) }, refresh = { refresh(it) },
                    )
                }
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Platform.entries.forEach { group(it, Modifier.weight(1f)) }
                    }
                } else {
                    Platform.entries.forEach { group(it, Modifier.fillMaxWidth()) }
                }
            }
        }
    }
    editor?.let { target ->
        AccountEditor(
            platform = target.platform,
            account = target.account,
            defaultName = generateSequence(1) { it + 1 }.map { "${target.platform.title} $it" }
                .first { name -> accounts.none { it.name == name } },
            save = save,
            delete = delete,
            dismiss = { editor = null },
        )
    }
}

@Composable
private fun ProviderGroup(
    platform: Platform,
    accounts: List<Account>,
    modifier: Modifier,
    edit: (Account?) -> Unit,
    refresh: (String) -> Unit,
) {
    val accent = platform.accent()
    val empty = accounts.isEmpty()
    Surface(modifier, shape = RoundedCornerShape(24.dp)) {
        Column {
            Row(
                Modifier.fillMaxWidth().then(if (empty) Modifier.clickable { edit(null) } else Modifier)
                    .padding(start = 20.dp, end = 14.dp, top = if (empty) 26.dp else 14.dp, bottom = if (empty) 26.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(platform.icon), null,
                    modifier = Modifier.size(if (empty) 56.dp else 44.dp)
                        .background(accent.copy(alpha = 0.10f), CircleShape).padding(if (empty) 12.dp else 10.dp),
                    tint = accent,
                )
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(platform.title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            !empty -> "${accounts.size} 个账号"
                            platform == Platform.CHATGPT -> "访问令牌或 auth.json"
                            else -> "反重力额度报告"
                        },
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { edit(null) }) {
                    Icon(
                        Icons.Default.Add, "添加 ${platform.title} 账号", tint = accent,
                        modifier = Modifier.background(accent.copy(alpha = 0.10f), CircleShape).padding(7.dp),
                    )
                }
            }
            accounts.forEach { account ->
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                AccountRow(account, edit = { edit(account) }, refresh = { refresh(account.id) })
            }
        }
    }
}

@Composable
private fun AccountRow(account: Account, edit: () -> Unit, refresh: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(account.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                val status = account.status()
                val plan = account.usage?.plan?.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() }
                Text(listOfNotNull(plan, status).joinToString("  ·  "), color = colors.onSurfaceVariant, fontSize = 13.sp)
            }
            if (account.canRefresh) {
                IconButton(refresh, enabled = !account.refreshing) {
                    if (account.refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Refresh, "刷新${account.name}", tint = colors.onSurfaceVariant)
                }
            }
            if (account.issue == Issue.LINK_REPORT) {
                TextButton(edit) { Text("关联报告") }
            } else IconButton(edit) {
                Icon(Icons.Default.Edit, "编辑${account.name}", modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
        if (!account.refreshing && account.issue != null && account.issue != Issue.LINK_REPORT) {
            Text(account.issue.message, modifier = Modifier.padding(top = 8.dp), color = colors.error, fontSize = 14.sp)
        }
        account.usage?.windows?.groupBy { it.modelGroup }?.forEach { (model, windows) ->
            if (model != null) {
                Text(model, Modifier.padding(top = 16.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            windows.forEach { QuotaMeter(it, account.platform.accent()) }
        }
    }
}

@Composable
private fun QuotaMeter(window: QuotaWindow, accent: Color) {
    val colors = MaterialTheme.colorScheme
    val tint = if (window.isLow) colors.error else accent
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(window.period, modifier = Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(
            window.resetLabel(), modifier = Modifier.weight(1.7f), textAlign = TextAlign.End,
            fontSize = 13.sp, color = colors.onSurfaceVariant,
        )
        Text(
            window.balance, Modifier.widthIn(min = 78.dp).padding(start = 8.dp),
            color = tint, textAlign = TextAlign.End, fontWeight = FontWeight.SemiBold,
            fontSize = 23.sp, style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
    window.remainingPercent?.let { percent ->
        Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(colors.surfaceContainer)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((percent / 100).toFloat()).background(tint, CircleShape))
        }
    }
}
