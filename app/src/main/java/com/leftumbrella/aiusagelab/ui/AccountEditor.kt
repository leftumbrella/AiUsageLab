package com.leftumbrella.aiusagelab.ui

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    var name by remember { mutableStateOf(account?.name ?: defaultName) }
    var index by remember { mutableStateOf((account?.googleIndex ?: 0).toString()) }
    // Never put tokens or file contents in a saved instance state.
    var credential by remember { mutableStateOf("") }
    var imported by remember { mutableStateOf<Session?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = true
        scope.launch {
            try {
                imported = withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.readNBytes(131_073) }
                    require(bytes.size <= 131_072)
                    ChatGpt.session(bytes.decodeToString())
                }
                credential = ""
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "无法读取访问令牌，请选择已登录 ChatGPT 的 auth.json"
            } finally {
                working = false
            }
        }
    }

    fun submit() {
        val slot = index.toIntOrNull()
        if (slot == null || slot !in 0..9) {
            error = "请输入 0 至 9 的账号序号"
            return
        }
        val replacement = try {
            when {
                imported != null -> imported
                credential.isBlank() && account != null && slot == account.googleIndex -> null
                isChat -> ChatGpt.session(credential)
                else -> Gemini.session(credential, slot)
            }
        } catch (_: IllegalArgumentException) {
            error = if (isChat) "需要 ChatGPT 访问令牌或 auth.json" else "请输入对应账号的完整 Cookie"
            return
        }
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
                Column {
                    if (imported == null) {
                        OutlinedTextField(
                            value = credential, onValueChange = { credential = it; error = null },
                            singleLine = true,
                            label = { Text(if (isChat) "访问令牌" else "Gemini 会话 Cookie") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            supportingText = if (account != null) {
                                { Text("留空沿用原凭据") }
                            } else null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("已读取访问令牌", color = colors.primary)
                    }
                    if (isChat) {
                        TextButton(onClick = { filePicker.launch(arrayOf("*/*")) }, enabled = !working) {
                            Text(if (imported == null) "从 auth.json 导入" else "重新选择文件")
                        }
                    }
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
