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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leftumbrella.aiusagelab.R
import com.leftumbrella.aiusagelab.accounts.Account
import com.leftumbrella.aiusagelab.accounts.Dashboard
import com.leftumbrella.aiusagelab.usage.QuotaWindow
import com.leftumbrella.aiusagelab.usage.Session
import com.leftumbrella.aiusagelab.widget.UsageWidget

private class EditTarget(val account: Account?)

@Composable
internal fun Overview(
    dashboard: Dashboard,
    refresh: (String?) -> Unit,
    save: suspend (String?, String, Session?) -> Boolean,
    delete: suspend (String) -> Boolean,
) {
    var editor by remember { mutableStateOf<EditTarget?>(null) }
    val accounts = dashboard.accounts
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            val wide = maxWidth >= 800.dp && accounts.size > 1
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
                    if (accounts.isNotEmpty()) {
                        TextButton(
                            onClick = { refresh(null) }, enabled = accounts.none { it.refreshing },
                        ) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("全部刷新")
                        }
                    }
                }
                CodexAccounts(accounts, wide, edit = { editor = EditTarget(it) }, refresh = refresh)
            }
        }
    }
    editor?.let { target ->
        AccountEditor(
            account = target.account,
            defaultName = generateSequence(1) { it + 1 }.map { "Codex $it" }
                .first { name -> accounts.none { it.name == name } },
            save = save,
            delete = delete,
            dismiss = { editor = null },
        )
    }
}

@Composable
private fun CodexAccounts(
    accounts: List<Account>,
    wide: Boolean,
    edit: (Account?) -> Unit,
    refresh: (String) -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val empty = accounts.isEmpty()
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column {
            Row(
                Modifier.fillMaxWidth().then(if (empty) Modifier.clickable { edit(null) } else Modifier)
                    .padding(start = 20.dp, end = 14.dp, top = if (empty) 26.dp else 14.dp, bottom = if (empty) 26.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_chatgpt), null,
                    modifier = Modifier.size(if (empty) 56.dp else 44.dp)
                        .background(accent.copy(alpha = 0.10f), CircleShape).padding(if (empty) 12.dp else 10.dp),
                    tint = accent,
                )
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(stringResource(R.string.codex), fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (empty) "访问令牌或 auth.json" else "${accounts.size} 个账号",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { edit(null) }) {
                    Icon(
                        Icons.Default.Add, "添加 Codex 账号", tint = accent,
                        modifier = Modifier.background(accent.copy(alpha = 0.10f), CircleShape).padding(7.dp),
                    )
                }
            }
            accounts.chunked(if (wide) 2 else 1).forEach { row ->
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { account ->
                        AccountRow(
                            account, Modifier.weight(1f),
                            edit = { edit(account) }, refresh = { refresh(account.id) },
                        )
                    }
                    if (wide && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AccountRow(account: Account, modifier: Modifier, edit: () -> Unit, refresh: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(account.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                val status = account.status()
                val plan = account.usage?.plan?.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() }
                Text(listOfNotNull(plan, status).joinToString("  ·  "), color = colors.onSurfaceVariant, fontSize = 13.sp)
            }
            IconButton(refresh, enabled = !account.refreshing) {
                if (account.refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Refresh, "刷新${account.name}", tint = colors.onSurfaceVariant)
            }
            IconButton(edit) {
                Icon(Icons.Default.Edit, "编辑${account.name}", modifier = Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
        if (!account.refreshing && account.issue != null) {
            Text(account.issue.message, modifier = Modifier.padding(top = 8.dp), color = colors.error, fontSize = 14.sp)
        }
        account.usage?.windows?.forEach { QuotaMeter(it) }
    }
}

@Composable
private fun QuotaMeter(window: QuotaWindow) {
    val colors = MaterialTheme.colorScheme
    val tint = if (window.isLow) colors.error else colors.primary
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
    Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(colors.surfaceContainer)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth((window.remainingPercent / 100).toFloat()).background(tint, CircleShape))
    }
}
