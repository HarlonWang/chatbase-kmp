package wang.harlon.chatbase.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import wang.harlon.chatbase.core.epochMillis
import wang.harlon.chatbase.host.PaywallSource
import wang.harlon.chatbase.host.chatHost
import wang.harlon.chatbase.resources.Res
import wang.harlon.chatbase.resources.chat_allowance_continue_default
import wang.harlon.chatbase.resources.chat_allowance_exhausted
import wang.harlon.chatbase.resources.chat_allowance_renewed
import wang.harlon.chatbase.resources.chat_quota_auth_degraded
import wang.harlon.chatbase.resources.chat_quota_exceeded
import wang.harlon.chatbase.resources.chat_quota_login_cta
import wang.harlon.chatbase.resources.chat_quota_pro_exceeded
import wang.harlon.chatbase.resources.chat_quota_unlocked
import wang.harlon.chatbase.resources.chat_quota_user_exceeded
import wang.harlon.chatbase.resources.chat_retry
import wang.harlon.chatbase.resources.chat_upgrade_pro
import wang.harlon.chatbase.model.ChatError
import wang.harlon.chatbase.model.parseInstant

/**
 * 个人配额触顶卡片（`quota_device`），按档位分形态：
 * - 匿名触顶：登录 CTA（转化点）
 * - 匿名触顶后完成登录：提示已解锁，给重试按钮直接续聊
 * - Pro 月度额度用完（`scope = allowance`）：恢复日期 +「用默认模型继续」。换模型由用户点按，不自动换
 * - 登录触顶：提示下方一行「升级 Pro」进订阅页（可带一行 CTA、不拦截，见 product-plan 的转化入口克制原则）
 *
 * 全局熔断（`quota_global`）不走本卡片，仍是普通错误文案——语义上与个人额度承诺切开。
 *
 * 匿名档的登录 CTA 是身份引导不是付费引导，匿名撞墙不推 Pro：登录后才有资格买。
 *
 * 文案刻意不写具体数字：后端配额是 credits 账本、各 feature 费率不同，
 * 一次深度调研就吃掉登录档一天的额度，任何写死的「每天 N 条」都会立刻变成谎话。
 */
@Composable
internal fun QuotaLimitCard(
    error: ChatError,
    onRetry: () -> Unit,
    onContinueWithDefault: (() -> Unit)?,
) {
    val loggedIn by chatHost.isLoggedIn.collectAsState(chatHost.isLoggedInNow())
    val isProTier = error.tier == ChatError.TIER_PRO
    val isUserTier = error.tier == ChatError.TIER_USER

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            error.isAllowanceExhausted -> AllowanceExhausted(error, onRetry, onContinueWithDefault)
            isProTier -> {
                // Pro 触顶（极罕见）：不透数字的软着陆，无 CTA（已是 Pro，明日恢复）
                QuotaText(Res.string.chat_quota_pro_exceeded)
            }
            isUserTier -> {
                QuotaText(Res.string.chat_quota_user_exceeded)
                TextButton(onClick = { chatHost.openPaywall(PaywallSource.QUOTA_CARD) }) {
                    Text(stringResource(Res.string.chat_upgrade_pro))
                }
            }
            loggedIn -> {
                if (error.authDegraded) {
                    // 发请求时就自认已登录、却被按匿名档处理（token 刷新失败/被拒）：
                    // 如实提示登录态未生效，不给「已解锁、重发即可」的死循环误导
                    QuotaText(Res.string.chat_quota_auth_degraded)
                } else {
                    // 匿名触顶后完成了登录：配额键已切换，重发即可继续
                    QuotaText(Res.string.chat_quota_unlocked)
                }
                TextButton(onClick = onRetry) {
                    Text(stringResource(Res.string.chat_retry))
                }
            }
            else -> {
                QuotaText(Res.string.chat_quota_exceeded)
                if (chatHost.canSignIn) {
                    Button(onClick = {
                        chatHost.signIn("chat_quota_card")
                    }) {
                        Text(stringResource(Res.string.chat_quota_login_cta))
                    }
                }
            }
        }
    }
}

/** 错误行会落库：过了恢复时间再回看这条，就不该还说「已用完」，改为可直接重发。 */
@Composable
private fun AllowanceExhausted(error: ChatError, onRetry: () -> Unit, onContinueWithDefault: (() -> Unit)?) {
    val resetAt = remember(error.resetAt) { parseInstant(error.resetAt)?.toEpochMilliseconds() ?: Long.MAX_VALUE }
    // 页面停在这里等到恢复时刻，也要自己变过来
    val renewed by produceState(resetAt <= epochMillis(), resetAt) {
        while (resetAt > epochMillis()) delay(1.minutes)
        value = true
    }
    if (renewed) {
        QuotaText(Res.string.chat_allowance_renewed)
        TextButton(onClick = onRetry) {
            Text(stringResource(Res.string.chat_retry))
        }
        return
    }
    QuotaText(Res.string.chat_allowance_exhausted)
    allowanceResetText(error.resetAt)?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (onContinueWithDefault != null) {
        FilledTonalButton(onClick = onContinueWithDefault) {
            Text(stringResource(Res.string.chat_allowance_continue_default))
        }
    }
}

@Composable
private fun QuotaText(resId: StringResource) {
    Text(
        text = stringResource(resId),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
