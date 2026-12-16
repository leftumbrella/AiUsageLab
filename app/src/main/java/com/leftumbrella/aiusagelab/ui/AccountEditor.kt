package com.leftumbrella.aiusagelab.ui

import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.leftumbrella.aiusagelab.accounts.Account
import com.leftumbrella.aiusagelab.usage.AccountInput
import com.leftumbrella.aiusagelab.usage.Antigravity
import com.leftumbrella.aiusagelab.usage.ChatGpt
import com.leftumbrella.aiusagelab.usage.Issue
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.Session
import com.leftumbrella.aiusagelab.usage.UsageFailure
import com.leftumbrella.aiusagelab.usage.readAntigravityReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AccountEditor(
    platform: Platform,
    account: Account?,
    defaultName: String,
    save: suspend (String?, String, AccountInput?) -> Boolean,
    delete: suspend (String) -> Boolean,
    dismiss: () -> Unit,
) {
    val isChat = platform == Platform.CHATGPT
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val clipboard = LocalClipboard.current
    var name by remember { mutableStateOf(account?.name ?: defaultName) }
    // Never put tokens or file contents in a saved instance state.
    var imported by remember { mutableStateOf<AccountInput?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }

    // Only read the explicitly requested source, without routing an account session through the IME.
    fun importSource(read: suspend () -> AccountInput) {
        working = true
        imported = null
        scope.launch {
            try {
                imported = read()
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: UsageFailure) {
                error = when (failure.issue) {
                    Issue.REPORT_FILE, Issue.NO_QUOTA -> failure.issue.message
                    else -> "需要 agy usage --json 生成的额度报告"
                }
            } catch (_: Exception) {
                error = if (isChat) "未识别到 ChatGPT 访问令牌" else "无法读取 Antigravity 额度报告"
            } finally {
                working = false
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importSource {
            withContext(Dispatchers.IO) {
                require(uri.scheme == "content")
                if (isChat) {
                    val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.readNBytes(131_073) }
                    require(bytes.size <= 131_072)
                    AccountInput(ChatGpt.session(bytes.decodeToString()))
                } else {
                    val report = resolver.readAntigravityReport(uri.toString())
                    AccountInput(Session(platform, reportUri = uri.toString()), report)
                }
            }
        }
    }

    fun submit() {
        val replacement = imported
        if (replacement == null && (account == null || account.issue == Issue.LINK_REPORT)) {
            error = if (isChat) "请导入 ChatGPT 访问令牌" else "请关联报告文件或粘贴额度 JSON"
            return
        }
        working = true
        scope.launch {
            if (save(account?.id, name, replacement)) dismiss()
            else error = if (replacement?.session?.reportUri != null) "无法保存文件关联，请重新选择或粘贴 JSON" else "保存失败，请重试"
            working = false
        }
    }

    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = { if (!working) dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // Keep imports out of the ColorOS password manager.
        val host = LocalView.current
        val autofill = LocalAutofillManager.current
        DisposableEffect(host, autofill) {
            host.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            host.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            onDispose { autofill?.cancel() }
        }
        Surface(
            Modifier.imePadding().padding(16.dp).widthIn(max = 492.dp).fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(platform.icon), null, tint = platform.accent(), modifier = Modifier.size(27.dp))
                    Spacer(Modifier.width(12.dp))
                    val operation = if (account == null) "添加" else "编辑"
                    Text("$operation ${platform.title} 账号", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedTextField(
                    value = name, onValueChange = { if (it.length <= 48) name = it },
                    singleLine = true, label = { Text("账号名称") }, modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when {
                            isChat && imported != null -> "已读取访问令牌"
                            isChat && account != null -> "使用已保存的访问令牌"
                            isChat -> "访问令牌"
                            imported?.session?.reportUri != null -> "已选择报告文件"
                            imported != null -> "已读取额度快照"
                            account?.fromCli == true -> "已关联 Antigravity CLI"
                            account?.canRefresh == true -> "已关联报告文件"
                            account?.usage != null -> "已保存额度快照"
                            else -> "agy usage --json"
                        },
                        fontWeight = FontWeight.Medium,
                        color = if (imported != null) colors.primary else colors.onSurface,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            importSource {
                                val clip = requireNotNull(clipboard.getClipEntry()).clipData
                                val text = requireNotNull(clip.getItemAt(0).text).toString()
                                withContext(Dispatchers.Default) {
                                    if (isChat) {
                                        require(text.length <= 131_072)
                                        AccountInput(ChatGpt.session(text))
                                    } else AccountInput(Session(platform), Antigravity.parse(text))
                                }
                            }
                        }, enabled = !working) { Text(if (isChat) "粘贴" else "粘贴 JSON") }
                        TextButton(onClick = { filePicker.launch(arrayOf("*/*")) }, enabled = !working) {
                            Text(if (isChat) "导入 auth.json" else "关联文件")
                        }
                    }
                    Text(
                        when {
                            isChat -> "凭据可用于访问账号，请勿分享。"
                            account?.fromCli == true -> "导入其他来源并保存会解除 CLI 关联。"
                            else -> "刷新时重读关联文件，粘贴仅保存快照。"
                        },
                        fontSize = 13.sp, color = colors.onSurfaceVariant,
                    )
                }
                error?.let { Text(it, color = colors.error, fontSize = 14.sp) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (account != null) {
                        IconButton({ confirming = true }, enabled = !working) {
                            Icon(Icons.Default.Delete, "删除账号", tint = colors.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(dismiss, enabled = !working) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = ::submit, enabled = !working && name.isNotBlank()) {
                        Text(if (working) "处理中" else "保存")
                    }
                }
            }
        }
    }
    if (confirming && account != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("删除「${account.name}」？") },
            text = { Text(if (isChat) "将移除本机保存的凭据和额度记录。" else "将移除本机额度记录，保留原始文件。") },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    working = true
                    scope.launch {
                        if (delete(account.id)) dismiss() else error = "删除失败，请重试"
                        working = false
                    }
                }) { Text("删除", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("取消") } },
        )
    }
}
