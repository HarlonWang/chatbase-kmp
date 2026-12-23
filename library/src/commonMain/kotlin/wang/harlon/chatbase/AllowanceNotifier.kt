package wang.harlon.chatbase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import wang.harlon.chatbase.host.chatHost
import wang.harlon.chatbase.host.isChatHostInstalled
import wang.harlon.chatbase.model.ChatAllowance
import wang.harlon.chatbase.model.ChatError
import wang.harlon.chatbase.model.ChatQuota

/**
 * Pro 月度额度剩余不多于 20% 时提示一次，每期一次。
 *
 * 每次回复成功后查一次额度；非 Pro、本期已提示过、或服务端没启用月度额度时不再查，免得每条消息都多一个请求。
 */
class AllowanceNotifier internal constructor(
    private val loadQuota: suspend () -> ChatQuota,
    private val isPro: () -> Boolean = { isChatHostInstalled() && chatHost.currentIsPro() },
    private val noticedPeriod: () -> String? = { chatHost.allowanceNoticedPeriod() },
    private val markNoticed: (String) -> Unit = { chatHost.markAllowanceNoticed(it) },
) {
    private val _notice = MutableStateFlow<ChatAllowance?>(null)

    /** 待展示的提示；用户关掉后回到 null */
    val notice: StateFlow<ChatAllowance?> = _notice.asStateFlow()

    /** 本进程内不必再查：服务端没启用，或本期已提示过。跨期与启用都等下次启动，不值得为此持续轮询 */
    private var settled = false

    /** 返回本次是否新出了提示。查询失败静默，下一条消息再试。 */
    suspend fun check(): Boolean {
        if (settled || !isPro()) return false
        val quota = try {
            loadQuota()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return false
        }
        if (settled) return false // 查询在途时上一次检查已有结论
        val allowance = quota.allowance
        if (allowance == null) {
            // 本地还是 Pro、服务端已按别的档算时，没有 allowance 不代表没启用
            settled = quota.tier == ChatError.TIER_PRO
            return false
        }
        if (noticedPeriod() == allowance.resetAt) {
            settled = true
            return false
        }
        if (!allowance.isLow) return false
        settled = true
        markNoticed(allowance.resetAt)
        _notice.value = allowance
        return true
    }

    fun dismiss() {
        _notice.value = null
    }
}
