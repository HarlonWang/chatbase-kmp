package wang.harlon.chatbase.ui

import androidx.compose.runtime.Composable
import kotlinx.datetime.LocalDate
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.number
import org.jetbrains.compose.resources.stringResource
import wang.harlon.chatbase.model.localDateOf
import wang.harlon.chatbase.model.parseInstant
import wang.harlon.chatbase.resources.Res
import wang.harlon.chatbase.resources.chat_allowance_resets_on
import wang.harlon.chatbase.resources.chat_month_day

/** 「1月23日」/「Jan 23」 */
@Composable
internal fun monthDayText(date: LocalDate): String = stringResource(
    Res.string.chat_month_day,
    date.month.number.toString(),
    date.day.toString(),
    MonthNames.ENGLISH_ABBREVIATED.names[date.month.number - 1],
)

/** 「1月23日恢复」；时间解析不了时为 null，由调用方略去这一行。 */
@Composable
internal fun allowanceResetText(resetAt: String?): String? =
    parseInstant(resetAt)?.let { stringResource(Res.string.chat_allowance_resets_on, monthDayText(localDateOf(it))) }
