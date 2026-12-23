package wang.harlon.chatbase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import wang.harlon.chatbase.core.epochMillis
import wang.harlon.chatbase.host.chatHost
import wang.harlon.chatbase.host.isChatHostInstalled
import wang.harlon.chatbase.model.ChatAllowance
import wang.harlon.chatbase.model.ChatError
import wang.harlon.chatbase.model.ChatQuota
import wang.harlon.chatbase.model.parseInstant

/** 宿主没实现持久化时的兜底：聊天页重建后也不重复提示，做到每次启动至多一次 */
private var noticedThisLaunch: String? = null

/**
 * Pro 月度额度剩余不多于 20% 时提示一次，每期一次。
 *
 * 每次回复成功后查一次额度；非 Pro、本期已提示过、或服务端没启用月度额度时不再查，免得每条消息都多一个请求。
 */
class AllowanceNotifier internal constructor(
    private val loadQuota: suspend () -> ChatQuota,
    private val isPro: () -> Boolean = { isChatHostInstalled() && chatHost.currentIsPro() },
    private val noticedPeriod: () -> String? = { chatHost.allowanceNoticedPeriod() ?: noticedThisLaunch },
    private val markNoticed: (String) -> Unit = {
        noticedThisLaunch = it
        chatHost.markAllowanceNoticed(it)
    },
    private val now: () -> Long = { epochMillis() },
) {
    private val _notice = MutableStateFlow<ChatAllowance?>(null)

    /** 待展示的提示；用户关掉后回到 null */
    val notice: StateFlow<ChatAllowance?> = _notice.asStateFlow()

    /** 在此之前不必再查：本期已提示过则等到本期结束，服务端没启用则等下次启动 */
    private var quietUntil = 0L
    private var loading = false

    /** 每次 [reset] / [dismiss] 加一：在途查询返回时对不上，结果就已过时，丢弃 */
    private var generation = 0

    /** 返回本次是否新出了提示。查询失败静默，下一条消息再试。 */
    internal suspend fun check(): Boolean {
        if (loading || now() < quietUntil || !isPro()) return false
        val startedAt = generation
        loading = true
        val quota = try {
            loadQuota()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return false
        } finally {
            loading = false
        }
        if (generation != startedAt) return false
        val allowance = quota.allowance
        if (allowance == null) {
            // 本地还是 Pro、服务端已按别的档算时，没有 allowance 不代表没启用
            if (quota.tier == ChatError.TIER_PRO) quietUntil = Long.MAX_VALUE
            return false
        }
        val noticed = noticedPeriod() == allowance.resetAt
        if (!noticed && !allowance.isLow) return false
        quietUntil = parseInstant(allowance.resetAt)?.toEpochMilliseconds() ?: Long.MAX_VALUE
        if (noticed) return false
        _notice.value = allowance
        markNoticed(allowance.resetAt)
        return true
    }

    /** 收起提示：用户关掉，或额度已经用完、改由用完的卡片说明。 */
    internal fun dismiss() {
        generation++
        _notice.value = null
    }

    /** 不再是 Pro（登出、换账号、到期）：上一个身份的提示与结论都作废。 */
    internal fun reset() {
        dismiss()
        quietUntil = 0L
    }
}
