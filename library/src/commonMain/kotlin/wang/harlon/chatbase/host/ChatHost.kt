package wang.harlon.chatbase.host

import androidx.compose.runtime.Composable
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import kotlinx.coroutines.flow.Flow

/** AI 请求终态。 */
enum class ChatAiOutcome { OK, ERROR, INTERRUPTED }

/** 语音录入的终态（转写前漏斗）；一次按住恰好一条。 */
enum class ChatVoiceOutcome { SENT, CANCELLED, TOO_SHORT, EMPTY, ERROR, PERMISSION_DENIED, PRO_GATE }

/** Pro 月度额度的三个节点：提示快用完、请求因用完被拦、用户点了「用默认模型继续」。 */
enum class ChatAllowanceStep { LOW, EXHAUSTED, SWITCHED_TO_DEFAULT }

/** SDK 上报给宿主的埋点事件；Requested 与 Completed 一次请求恰好各一条。 */
sealed interface ChatAiEvent {
    data class Requested(
        val from: String,
        val imageCount: Int? = null,
    ) : ChatAiEvent

    data class Completed(
        val outcome: ChatAiOutcome,
        val durationMs: Long? = null,
        val reason: String? = null,
        val tier: String? = null,
    ) : ChatAiEvent

    /** 语音录入结果；转写成功后的发送另走 [Requested]（from = "voice"），不重复计。 */
    data class VoiceInput(
        val outcome: ChatVoiceOutcome,
        val durationMs: Long? = null,
    ) : ChatAiEvent

    /** Pro 月度额度提示；[ChatAllowanceStep.EXHAUSTED] 与同一次请求的 [Completed] 并存，不替代它。 */
    data class AllowanceNotice(val step: ChatAllowanceStep) : ChatAiEvent
}

/** [ChatHost.openPaywall] 的 source 词汇，新增触点在此登记，别在调用点自造。 */
object PaywallSource {
    const val MODEL_LOCKED = "chat_model_locked"
    const val VOICE_GATE = "chat_voice_gate"
    const val IMAGE_GENERATION_GATE = "chat_image_generation_gate"
    const val SEARCH_GATE = "chat_search_gate"
    const val QUOTA_CARD = "chat_quota_card"
}

/**
 * chat SDK 的宿主契约：登录、档位、偏好持久化、埋点、网络鉴权全部由宿主注入，
 * SDK 对宿主 app 零依赖。接入方在任何 chat UI/引擎被触达之前给 [chatHost] 赋值
 * （示例见本仓 sample 模块的 DemoChatHost）。
 */
interface ChatHost {

    /** chat 服务端根地址（含 `/api`，不带尾斜杠），四个端点都挂在它下面；协议见服务端包 `@whlong/chatbase` 的 docs/chat-protocol.md。 */
    val apiBaseUrl: String

    /** 宿主是否具备登录能力；false 时 SDK 隐藏一切登录入口（按匿名档运行）。 */
    val canSignIn: Boolean

    /** 当前是否已登录（会话未恢复完成时按未登录处理）。 */
    fun isLoggedInNow(): Boolean

    /** 登录态变化流，配合 [isLoggedInNow] 作首帧初值。 */
    val isLoggedIn: Flow<Boolean>

    /** 唤起宿主登录流程。[source] 为入口标识（如 "chat_welcome"），供宿主埋点归因。 */
    fun signIn(source: String)

    /**
     * 同上，登录成功后回调 [onSuccess]，用于接着做被登录打断的事（如选图）。用户放弃登录时不得回调，也不得留到下次登录。
     * 不实现则登录后停在原处，由用户重新点一次。
     */
    fun signIn(source: String, onSuccess: () -> Unit) = signIn(source)

    /** 打开宿主的 Pro 订阅页。[source] 取 [PaywallSource]，供宿主埋点归因。 */
    fun openPaywall(source: String)

    /** 举报一张 AI 生成的图片（Play 要求 AI 生成内容可在 App 内举报）。[imageUrl] 由宿主带进反馈表单。 */
    fun reportGeneratedImage(imageUrl: String)

    /** 当前是否 Pro 档（宿主本地缓存口径，不打网络）。 */
    fun currentIsPro(): Boolean

    val isPro: Flow<Boolean>

    /** 模型选择偏好（宿主持久化）。空串表示跟随服务端默认，见 [wang.harlon.chatbase.model.FOLLOW_SERVER_DEFAULT]。 */
    val chatModelChoice: Flow<String>

    fun currentChatModelChoice(): String

    /** 钉住某个具体模型 id。 */
    fun pinChatModel(id: String)

    /** 解除钉住，回到跟随服务端默认。 */
    fun followServerDefault()

    /** 单条消息可附图上限。 */
    fun imagesMaxCount(): Int

    /** 单图压缩预算（KB）。 */
    fun imagesPerImageJpegKb(): Int

    /** 单次语音录入时长上限（毫秒），与服务端校验闸同源。 */
    fun voiceMaxDurationMs(): Int = 60_000

    /**
     * 已提示过「月度额度快用完」的那一期（[markAllowanceNoticed] 存下的值），没有则为 null。
     * 两个方法配对实现才能做到每期只提示一次；用默认实现时每次启动至多提示一次。
     */
    fun allowanceNoticedPeriod(): String? = null

    /** 记下这一期已提示过，[period] 原样持久化即可，不要解析。 */
    fun markAllowanceNoticed(period: String) {}

    /** 安装标识，随请求头 `X-Install-Id` 透传（服务端限流维度）。 */
    fun installId(): String

    /** 本次请求应使用的语言（"zh" / "en"），由宿主按 app 语言设置与系统语言解析。 */
    suspend fun requestLang(): String

    /** 给 SDK 的 HttpClient 装鉴权（带 token、401 刷新等），无登录能力的宿主可空实现。 */
    fun configureHttpAuth(config: HttpClientConfig<*>)

    /** SDK 建好的 client 交宿主登记（如登出时统一清 token 缓存），默认不登记。 */
    fun registerAuthorizedClient(client: HttpClient) {}

    /** SDK 埋点出口，宿主映射到自己的事件词汇后上报。 */
    fun onAiEvent(event: ChatAiEvent)

    /** Pro 档徽章 slot；null 时 SDK 不渲染徽章位。 */
    val proBadge: (@Composable () -> Unit)?
}

lateinit var chatHost: ChatHost

fun isChatHostInstalled(): Boolean = ::chatHost.isInitialized
