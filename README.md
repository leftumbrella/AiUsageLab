# AiUsageLab

在 Android 17 及以上平板上查看多个 ChatGPT 和 Gemini 账号的剩余额度。应用使用 Kotlin、Jetpack Compose 和原生桌面小组件，面向 OPPO ColorOS 设计。

## 添加账号

在首页点对应平台的加号，填写能区分账号的名称，导入自己的登录凭据后保存。再次点加号就能继续添加。点铅笔可以改名、更换凭据或从本机删除账号。

| 平台 | 导入方式 | 额度来源 |
| --- | --- | --- |
| ChatGPT | 选择用 ChatGPT 登录 Codex 后生成的 `auth.json`，也可粘贴访问令牌或包含令牌的 JSON | ChatGPT 账号在 Codex 用量接口返回的周期额度。不同套餐和账号返回的周期可能不同 |
| Gemini | 粘贴本人 Gemini 网页会话的单行 Cookie，或选择存放该行的 UTF-8 文本文件 | [Gemini 应用用量页](https://gemini.google.com/usage)的 5 小时和每周额度，按实际返回展示 |

Google 账号序号对应同一浏览器会话里的网址。例如，`/u/2/` 对应序号 `2`，默认账号为 `0`。同一会话可以分别添加不同序号。序号可能随浏览器登录顺序变化，重新登录后请对照账号确认。应用只请求选中的序号。

当前版本采用手动导入，没有内置网页登录。OpenAI API Key、Gemini API Key 和 Gemini CLI 凭据不适用于以上两种用量。关于额度范围，可查看 [OpenAI 的共享用量说明](https://help.openai.com/en/articles/20001625-understanding-chatgpt-and-codex-shared-usage-limits)和 [Google 的 Gemini 应用限制说明](https://support.google.com/gemini/answer/16275805?hl=zh-Hans)。

## 刷新和桌面小组件

- 保存新凭据后立即请求。首页可单独刷新账号或全部刷新。首页可见期间，每 5 分钟检查一次过期数据。
- 点击首页的「添加小组件」，或在桌面小组件列表选择「剩余额度」。列表可滚动，点标题或账号打开应用，点刷新图标手动更新。拉宽组件可看到重置时间。
- 有小组件时，向系统申请每 30 分钟更新一次。实际时间由 Android 调度，ColorOS 省电策略和网络状态可能导致延迟。
- 数字表示剩余比例。时间按设备本地时区显示。刷新失败时保留上次成功的记录和时间，到重置点也不会自行推算为满额。登录失效后自动请求暂停，更新凭据或手动刷新即可重试。

## 隐私与限制

登录凭据可能授予账号访问权限。请只在可信设备上导入自己的凭据，不要发送给他人或提交到仓库。使用剪贴板或文件传递时，请妥善处理原始副本。桌面会显示账号别名和用量，建议使用不含隐私信息的别名。

- 仅在点击「粘贴」或选择文件后读取输入。ChatGPT 只保存访问令牌和可用的工作区标识，不保存导入文件中的刷新令牌。Gemini 保存用户提供的 Cookie 和所选序号。
- 账号和上次成功的用量用 Android Keystore 管理的密钥进行 AES-GCM 加密，写入本机不参与备份的应用私有目录。查询直接发往对应平台的 HTTPS 域名，禁止跟随重定向。删除本地账号不会注销平台上的会话。
- 两个平台均使用可能发生变化的用量接口。错误、没有可用额度窗口或权限不足时，应用会给出相应状态。需要重新授权时，在原平台登录后重新导入。

## 开发

安装 Android 17 SDK（API 37），使用 Android Studio 的 JBR 或兼容 Gradle 9.4.1 的 JDK。通过 `ANDROID_HOME` 或本机 `local.properties` 配置 SDK 路径。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。单元测试使用合成响应，覆盖周期与百分比换算、分段数据、登录失效、多账号并发及缓存隔离，不需要真实账号。发布前应使用自己的签名配置构建发行包。

## 参考

用量协议参考了 CodexBar 的 [ChatGPT / Codex 说明](https://github.com/steipete/CodexBar/blob/1a9a8cba8b445d351b10a263bbe7317e8b0cd486/docs/codex-oauth.md)和 [Gemini 应用实现](https://github.com/steipete/CodexBar/blob/1a9a8cba8b445d351b10a263bbe7317e8b0cd486/Sources/CodexBarCore/Resources/Plugins/gemini-web.ts)。图标来源及许可见 [第三方声明](THIRD_PARTY_NOTICES.md)。
