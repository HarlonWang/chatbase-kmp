# chatbase-kmp

> [chatbase](https://github.com/HarlonWang/chatbase) 的 Compose Multiplatform 聊天 UI 与客户端——流式回复、模型选择、语音输入、附图、生图、联网搜索与本地历史。

[English](README.md) | **简体中文**

[![Maven Central](https://img.shields.io/maven-central/v/wang.harlon/chatbase-kmp)](https://central.sonatype.com/artifact/wang.harlon/chatbase-kmp)
[![license](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

服务端那一半是 [chatbase](https://github.com/HarlonWang/chatbase)，一个挂进你自己 Cloudflare Worker 的 npm 库。本库是完整的客户端：页面、SSE 引擎、Room 历史与线上协议。宿主 App 通过一个接口提供登录、Pro 裁决和几项偏好；SDK 不认识用户，也不认识订阅。

| 平台 | 状态 |
|---|---|
| Android | 已在生产环境（[TrendingAI](https://github.com/HarlonWang/TrendingAI)） |
| iOS | 已在生产环境，由 Kotlin Multiplatform 宿主消费 |

## 能力

- **一行拿到整页聊天。** `ChatScreen(onBack = ...)` 渲染会话列表、输入栏、模型选择器、带代码高亮和 LaTeX 公式的 Markdown、图片，以及额度与 Pro 门槛。宿主只画外面的壳。
- **协议留在 SDK 里。** chat、transcribe、models、quota 四个端点都在这里对 chatbase 的 `/api/chat/*` 说话，宿主不拼任何请求。
- **历史随升级保留。** 会话与消息落在 Room 库 `chat.db`，schema 有版本，迁移有测试。
- **身份与收款归你。** `ChatHost` 向 App 询问是否登录、是否 Pro，并请 App 打开登录页与付费页。SDK 不存 token，不知道商品。
- **埋点是事件，不是依赖。** 请求、完成、语音输入以 `ChatAiEvent` 上报，宿主映射成自己的词汇。

## 快速开始

**1. 加依赖。** SDK 自带各平台的 Ktor engine。

```kotlin
dependencies {
    implementation("wang.harlon:chatbase-kmp:<version>")
}
```

**2. 实现 `ChatHost`，在任何聊天 UI 被触达之前安装**：Android 放 `Application.onCreate`，iOS 放 `MainViewController` 工厂。

```kotlin
object MyChatHost : ChatHost {
    override val apiBaseUrl = "https://api.example.com/api"

    override val canSignIn = true
    override fun isLoggedInNow() = auth.state.value is LoggedIn
    override val isLoggedIn = auth.state.map { it is LoggedIn }
    override fun signIn(source: String) = auth.signIn(source)
    override fun openPaywall(source: String) = Paywall.open(source)
    override fun reportGeneratedImage(imageUrl: String) = Feedback.open(imageUrl)

    override fun currentIsPro() = settings.isPro
    override val isPro = settings.isProFlow

    override val chatModelChoice = settings.chatModelFlow
    override fun currentChatModelChoice() = settings.chatModel
    override fun pinChatModel(id: String) = settings.setChatModel(id)
    override fun followServerDefault() = settings.setChatModel(FOLLOW_SERVER_DEFAULT)

    override fun imagesMaxCount() = 9
    override fun imagesPerImageJpegKb() = 300
    override fun installId() = settings.installId
    override suspend fun requestLang() = if (settings.language == "zh") "zh" else "en"

    override fun configureHttpAuth(config: HttpClientConfig<*>) = config.installAuth(auth)
    override fun onAiEvent(event: ChatAiEvent) = analytics.track(event)
    override val proBadge: (@Composable () -> Unit)? = { ProBadge() }
}

fun installChatHost() { chatHost = MyChatHost }
```

**3. 启动时预热模型目录，然后挂页面。**

```kotlin
ChatModelsProvider.warmUp(appScope)

ChatScreen(
    onBack = { navController.popBackStack() },
    suggestions = listOf(ChatSuggestion(label = "你能做什么？", prompt = "你能做什么？")),
)
```

点击建议会直接发送它的 prompt。用 `action` 可以改成：

- `ChatSuggestionAction.FILL_INPUT`：prompt 只填进输入框，由用户补完再发送。适合需要用户先给材料（一段文字、一个主题）的动作。
- `ChatSuggestionAction.ATTACH_IMAGE`：让用户拍照或选图。宿主没有登录能力时不显示。

发图需要登录。覆写 `ChatHost.signIn(source, onSuccess)`，用户登录成功后会直接接着选图。

不接任何后端也能跑的最小宿主见 [`sample/`](sample/src/main/kotlin/wang/harlon/chatbase/sample/DemoChatHost.kt)。

## 额度面板与 Pro 月度额度

`ChatQuotaPanel()` 可以嵌进账户页或设置页，自己拉数据，标题与外框由宿主画。宿主想自己管加载时，用 `ChatApi.fetchQuota()` 配 `ChatQuotaPanel(quota)`。

服务端启用月度额度（chatbase 0.4.0+ 的 `allowance`）后，SDK 会自动：

- 面板改为只展示月度额度与恢复日期
- 模型选择器标出每个模型的消耗等级
- 剩余不多于 20% 时在输入框上方提示一次
- 用完后显示恢复日期与「用默认模型继续」按钮

要做到每期只提示一次，宿主需持久化 `ChatHost.allowanceNoticedPeriod()` / `markAllowanceNoticed()`；不实现则每次启动至多提示一次。`onAiEvent` 会多收到 `ChatAiEvent.AllowanceNotice`，对事件写了穷尽 `when` 的宿主需补这个分支。

## 线上协议

与服务端一起维护：[chatbase `docs/chat-protocol.md`](https://github.com/HarlonWang/chatbase/blob/main/docs/chat-protocol.md)。端点相对 `ChatHost.apiBaseUrl`。

## 构建

- Android：`./gradlew :library:testAndroidHostTest` 在 Robolectric 下跑 common 与 Android 测试。
- iOS：Markdown 解析绑 [cmark-gfm](https://github.com/apple/swift-cmark)。`library/native/build-cmark.sh` 首次用 CMake 编出静态库并打进 klib，消费方无需额外动作。
- App 吃本地源码：若 App 通过 `gradle/composite-substitutions` 支持 composite build，在它的 `local.properties` 加 `chatbase-kmp.dir=<路径>` 即可。
- 本库自己依赖 `wang.harlon:appsettings-kmp`（模型列表的卡片圆角规则）。本机要吃它的源码时，在本仓 `local.properties` 加 `appsettings-kmp.dir=<路径>`；CI 走 `libs.versions.toml` 的 Maven 版本，发版顺序是 appsettings-kmp 先、本库后。

## 许可

MIT。cmark-gfm 按其自身许可随库分发，见 `library/native/cmark-gfm-COPYING`。
