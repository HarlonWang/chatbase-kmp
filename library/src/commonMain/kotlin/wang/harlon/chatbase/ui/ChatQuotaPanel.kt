package wang.harlon.chatbase.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import wang.harlon.chatbase.core.epochMillis
import wang.harlon.chatbase.engine.ChatApi
import wang.harlon.chatbase.host.chatHost
import wang.harlon.chatbase.model.ChatQuota
import wang.harlon.chatbase.model.parseInstant
import wang.harlon.chatbase.resources.Res
import wang.harlon.chatbase.resources.chat_panel_allowance_exhausted
import wang.harlon.chatbase.resources.chat_panel_allowance_used
import wang.harlon.chatbase.resources.chat_panel_daily_exhausted
import wang.harlon.chatbase.resources.chat_panel_daily_used
import wang.harlon.chatbase.resources.chat_panel_error
import wang.harlon.chatbase.resources.chat_panel_resets_in_hours
import wang.harlon.chatbase.resources.chat_panel_resets_soon
import wang.harlon.chatbase.resources.chat_retry

/**
 * 额度面板，供宿主嵌进账户页或设置页：自己拉数据，登录态或档位变化时重拉。
 * 只画内容，不带标题与卡片外框，由宿主按自己的页面样式包。
 *
 * @param refreshKey 变化即重拉，供宿主接下拉刷新
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatQuotaPanel(
    modifier: Modifier = Modifier,
    refreshKey: Any? = null,
) {
    val loggedIn by chatHost.isLoggedIn.collectAsState(chatHost.isLoggedInNow())
    val isPro by chatHost.isPro.collectAsState(chatHost.currentIsPro())
    // 换了身份，旧数字就是别人的：随 key 清空。只是刷新则保留旧值，避免闪一下加载态
    var quota by remember(loggedIn, isPro) { mutableStateOf<ChatQuota?>(null) }
    var failed by remember(loggedIn, isPro) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(loggedIn, isPro, refreshKey, attempt) {
        failed = false
        try {
            quota = ChatApi.fetchQuota()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            failed = true
        }
    }
    val current = quota
    when {
        current != null -> ChatQuotaPanel(quota = current, modifier = modifier)
        failed -> Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.chat_panel_error),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { attempt++ }) { Text(stringResource(Res.string.chat_retry)) }
        }
        else -> Box(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            LoadingIndicator(modifier = Modifier.size(24.dp))
        }
    }
}

/**
 * 额度面板的无状态形态：宿主自己用 [ChatApi.fetchQuota] 管加载时用它。
 * 有月度额度时只展示月度额度与恢复日期，没有则展示每日额度；都只讲用掉的比例，不写点数。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatQuotaPanel(
    quota: ChatQuota,
    modifier: Modifier = Modifier,
) {
    val allowance = quota.allowance
    val percent = quota.usedPercent
    val exhausted = percent >= 100
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = when {
                allowance != null && exhausted -> stringResource(Res.string.chat_panel_allowance_exhausted)
                allowance != null -> stringResource(Res.string.chat_panel_allowance_used, "$percent%")
                exhausted -> stringResource(Res.string.chat_panel_daily_exhausted)
                else -> stringResource(Res.string.chat_panel_daily_used, "$percent%")
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        val stroke = with(LocalDensity.current) { Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round) }
        LinearWavyProgressIndicator(
            progress = { percent / 100f },
            color = if (percent >= 90) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
            stroke = stroke,
            trackStroke = stroke,
            modifier = Modifier.fillMaxWidth(),
        )
        val resetText = if (allowance != null) allowanceResetText(allowance.resetAt) else dailyResetText(quota.resetAt)
        if (resetText != null) {
            Text(
                text = resetText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 每日额度的恢复倒计时，每分钟自算一次，页面停久了也不会显示偏大。 */
@Composable
private fun dailyResetText(resetAt: String): String? {
    val target = remember(resetAt) { parseInstant(resetAt)?.toEpochMilliseconds() } ?: return null
    val hours by produceState(hoursUntil(target), target) {
        while (true) {
            delay(1.minutes)
            value = hoursUntil(target)
        }
    }
    return if (hours <= 1) {
        stringResource(Res.string.chat_panel_resets_soon)
    } else {
        stringResource(Res.string.chat_panel_resets_in_hours, hours.toString())
    }
}

/** 向上取整的剩余小时数，已过期为 0 */
private fun hoursUntil(target: Long): Long =
    ((target - epochMillis()).coerceAtLeast(0) + HOUR_MS - 1) / HOUR_MS

private const val HOUR_MS = 3_600_000L
