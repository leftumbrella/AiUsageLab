# AiUsageLab

在 Android 17 及以上平板上查看多个 ChatGPT 和 Antigravity（反重力）账号的剩余额度。应用使用 Kotlin、Jetpack Compose 和原生桌面小组件，面向 OPPO ColorOS 设计。

## 添加账号

在首页点对应平台的加号，填写能区分账号的名称，按下表选择数据来源后保存。再次点加号就能继续添加。点铅笔可以改名、更换凭据或从本机删除账号。

| 平台 | 导入方式 | 额度来源 |
| --- | --- | --- |
| ChatGPT | 选择用 ChatGPT 登录 Codex 后生成的 `auth.json`，也可粘贴访问令牌或包含令牌的 JSON | ChatGPT 账号在 Codex 用量接口返回的周期额度。不同套餐和账号返回的周期可能不同 |
| Antigravity | 电脑通过 ADB 同步，或在平板上关联报告文件、粘贴 JSON | 首页按模型组显示，桌面优先显示 Gemini 主组，两处均隐藏 Claude / GPT 分组 |

## Antigravity

在使用反重力的电脑上安装 [Antigravity CLI](https://antigravity.google/docs/getting-started/) 1.5.22 或更高版本，使用自己的 Google 账号登录。可用 `agy login --status` 确认登录状态。

### 从电脑同步

安装本应用，连接已经授权 ADB 的平板。在仓库根目录打开 PowerShell，执行以下命令同步一次。下文「开发」列出了 SDK 要求。

```powershell
$env:JAVA_HOME = "$env:ProgramFiles\Android\Android Studio\jbr"
.\gradlew.bat :app:syncAntigravity
```

- 希望每 5 分钟更新一次时，使用 `.\gradlew.bat :app:syncAntigravity -Pwatch`，保持电脑端进程和设备连接。按 Ctrl+C 停止。平板单独操作不会启动电脑上的 CLI。
- 多台设备可用 `-PdeviceSerial=设备序列号` 指定目标。可用 `-PagyPath=可执行文件绝对路径` 指定 CLI，默认查找 Windows 官方安装位置、仓库本机的 `build/tools/agy.exe` 或 PATH。
- 首次同步新增「Antigravity CLI」。再次同步按当前 CLI 登录邮箱的 SHA-256 摘要匹配账号，保留自定义别名。每次只同步当前登录账号。切换账号后重新运行同步，旧账号保留最近一次数据。持续同步遇到账号变化会停止。
- 电脑仅向应用发送账号摘要、模型组、额度和重置字段。接收器要求发送方具有系统的 `android.permission.DUMP` 权限，应用自身不申请该权限。同步不需要输入 Google Cookie 或令牌。

### 手动导入

1. 使用 [官方用量命令](https://antigravity.google/docs/cli/commands/usage/) `agy usage --json` 获取额度。可直接粘贴输出，也可以在 PowerShell 中执行 `agy usage --json | Set-Content -Encoding utf8 antigravity-usage.json`，将文件传到平板后点击「关联文件」。
2. 为每个账号单独命名并关联不同文件。报告来源是 CLI 当前的登录账号，报告本身不能可靠确认用户身份。切换登录后请检查所用文件。
3. 文件刷新会重读同一个文档。要持续更新，需在电脑端重新生成报告并同步到同一位置。文件被移动或失去授权时请重新关联。粘贴的快照可通过编辑账号重新导入。

旧版 Gemini 网页账号升级后保留本地名称，显示「待关联」。请在铅笔菜单里导入对应的反重力报告。Gemini 网页 Cookie、Gemini API Key 和 Gemini CLI 额度均不用于此功能。反重力登录由官方运行时管理，详见 [Google 的第三方工具说明](https://antigravity.google/docs/faq/)。

## 刷新和桌面小组件

- 保存 ChatGPT 凭据后立即请求。首页可见期间，每 5 分钟检查一次过期数据。刷新按钮更新 ChatGPT 和关联文件，CLI 推送与手动快照分别标注来源及上次接收时间。
- 点击首页的「添加小组件」，或在桌面小组件列表选择「剩余额度」。每个账号占一个正方形，随组件宽度自动分栏，可上下滚动。多账号时缩矮卡片会切换为紧凑布局，拉高后可见数据来源和同步时间。点标题或账号打开应用，点刷新图标手动更新。
- 桌面圆环表示剩余比例，中心是 ChatGPT 或 Gemini 图标。绿色外圈对应周额度，蓝色内圈对应 5 小时额度。只有一个周期时显示单环，只有剩余次数时直接显示次数。
- 5 小时额度显示本地重置时刻（如 `21:05`）。周额度显示距重置的时间（如 `2天3小时`），不足一天时精确到分钟（如 `6小时25分钟`）。倒计时使用本地记录，不额外联网，系统调度可能延迟显示更新。
- 有小组件时，向系统申请每 30 分钟更新一次。实际时间由 Android 调度，ColorOS 省电策略和网络状态可能导致延迟。
- 数字表示剩余比例或剩余次数。时间按设备本地时区显示。刷新失败时保留上次成功的记录和时间，到重置点也不会自行推算为满额。登录失效后自动请求暂停，更新凭据或手动刷新即可重试。

## 隐私与限制

登录凭据可能授予账号访问权限。请只在可信设备上导入自己的凭据，不要发送给他人或提交到仓库。使用剪贴板或文件传递时，请妥善处理原始副本。桌面会显示账号别名和用量，建议使用不含隐私信息的别名。

- 仅在点击「粘贴」或选择文件后读取输入。ChatGPT 只保存访问令牌和可用的工作区标识，不保存导入文件中的刷新令牌。反重力仅保存解析出的额度及可选文件位置，不导入 Google 登录凭据。
- 账号和上次成功的用量用 Android Keystore 管理的密钥进行 AES-GCM 加密，写入本机不参与备份的应用私有目录。ChatGPT 请求直接发往平台 HTTPS 域名，禁止跟随重定向。反重力原始报告由用户管理，删除账号时保留原文件。删除本地账号不会注销平台上的会话。
- 平台接口与报告格式可能发生变化。错误、没有可用额度窗口或权限不足时，应用会给出相应状态。需要重新授权时，在原平台登录后重新导入。

## 开发

安装 Android 17 SDK（API 37），使用 Android Studio 的 JBR 或兼容 Gradle 9.4.1 的 JDK。通过 `ANDROID_HOME` 或本机 `local.properties` 配置 SDK 路径。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。单元测试使用合成响应，覆盖周期与百分比换算、反重力模型分组、登录失效、多账号并发及缓存隔离，不需要真实账号。发布前应使用自己的签名配置构建发行包。

## 参考

用量协议参考了 CodexBar 的 [ChatGPT / Codex 说明](https://github.com/steipete/CodexBar/blob/1a9a8cba8b445d351b10a263bbe7317e8b0cd486/docs/codex-oauth.md)和 [Antigravity CLI 报告说明](https://github.com/steipete/CodexBar/blob/1a9a8cba8b445d351b10a263bbe7317e8b0cd486/docs/antigravity.md)。图标来源及许可见 [第三方声明](THIRD_PARTY_NOTICES.md)。
