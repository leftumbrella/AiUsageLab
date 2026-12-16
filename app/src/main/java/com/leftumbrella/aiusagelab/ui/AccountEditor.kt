package com.leftumbrella.aiusagelab.ui

import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.leftumbrella.aiusagelab.accounts.Account
import com.leftumbrella.aiusagelab.usage.ChatGpt
import com.leftumbrella.aiusagelab.usage.Gemini
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AccountEditor(
    platform: Platform,
    account: Account?,
    defaultName: String,
    save: suspend (String?, String, Session?) -> Boolean,
    delete: suspend (String) -> Boolean,
    dismiss: () -> Unit,
) {
    val isChat = platform == Platform.CHATGPT
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val clipboard = LocalClipboard.current
    var name by remember { mutableStateOf(account?.name ?: defaultName) }
    var index by remember { mutableStateOf((account?.googleIndex ?: 0).toString()) }
    // Never put tokens or file contents in a saved instance state.
    var imported by remember { mutableStateOf<Session?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }

    // Only read the explicitly requested source, without routing an account session through the IME.
    fun importSession(read: suspend () -> String) {
        working = true
        imported = null
        scope.launch {
            try {
                val input = read()
                require(input.length <= 131_072)
                imported = if (isChat) ChatGpt.session(input) else Gemini.session(input, 0)
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = if (isChat) "未识别到 ChatGPT 访问令牌" else "未识别到 Gemini 会话 Cookie"
            } finally {
                working = false
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importSession {
            withContext(Dispatchers.IO) {
                require(uri.scheme == "content")
                val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.readNBytes(131_073) }
                require(bytes.size <= 131_072)
                bytes.decodeToString()
            }
        }
    }

    fun submit() {
        val slot = index.toIntOrNull()
        if (slot == null || slot !in 0..9) {
            error = "请输入 0 至 9 的账号序号"
            return
        }
        val session = imported
        if (session == null && (account == null || slot != account.googleIndex)) {
            error = if (isChat) "请导入 ChatGPT 访问令牌" else "请导入对应账号的 Cookie"
            return
        }
        val replacement = if (isChat) session else session?.let { Gemini.session(it.secret, slot) }
        working = true
        scope.launch {
            if (save(account?.id, name, replacement)) dismiss() else error = "保存失败，请重试"
            working = false
        }
    }

    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = { if (!working) dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        // These are live sessions. In particular, ColorOS may offer to save a Cookie as a password.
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
                if (!isChat) {
                    OutlinedTextField(
                        value = index, onValueChange = { if (it.isEmpty() || it.toIntOrNull() in 0..9) index = it.takeLast(1) },
                        singleLine = true, label = { Text("Google 账号序号") },
                        supportingText = { Text("对应 Gemini 网址中的 /u/0 至 /u/9") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val kind = if (isChat) "访问令牌" else "会话 Cookie"
                    val usingSaved = account != null && index.toIntOrNull() == account.googleIndex
                    Text(
                        when {
                            imported != null -> "已读取$kind"
                            usingSaved -> "使用已保存的$kind"
                            else -> kind
                        },
                        fontWeight = FontWeight.Medium,
                        color = if (imported != null) colors.primary else colors.onSurface,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            importSession {
                                val clip = requireNotNull(clipboard.getClipEntry()).clipData
                                requireNotNull(clip.getItemAt(0).text).toString()
                            }
                        }, enabled = !working) { Text("粘贴") }
                        TextButton(onClick = { filePicker.launch(arrayOf("*/*")) }, enabled = !working) {
                            Text(if (isChat) "导入 auth.json" else "导入 Cookie 文件")
                        }
                    }
                    Text(
                        "凭据可用于访问账号，请勿分享。", fontSize = 13.sp, color = colors.onSurfaceVariant,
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
            text = { Text("将移除本机保存的凭据和额度记录。") },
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
