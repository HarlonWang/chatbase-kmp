package wang.harlon.chatbase.model

import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable

/**
 * 当前身份的额度（`GET /api/quota`），单位均为点。
 *
 * @param resetAt 每日额度的下次恢复时刻（ISO-8601）
 * @param allowance Pro 月度额度；服务端启用后才有。有它时每日余额只是防滥用上限，界面只该展示它
 */
@Serializable
data class ChatQuota(
    val balance: Int = 0,
    val dailyGrant: Int = 0,
    val resetAt: String = "",
    val tier: String = ChatError.TIER_ANONYMOUS,
    val allowance: ChatAllowance? = null,
) {
    /** 界面该展示的那份额度已用百分比，见 [usedPercent] */
    val usedPercent: Int
        get() = allowance?.usedPercent ?: usedPercent(dailyGrant - balance, dailyGrant)
}

/** Pro 月度额度。[resetAt] 是本期结束时刻（ISO-8601），同时当作这一期的标识。 */
@Serializable
data class ChatAllowance(
    val granted: Int = 0,
    val used: Int = 0,
    val resetAt: String = "",
) {
    val usedPercent: Int get() = usedPercent(used, granted)

    /** 剩余不多于 20% 且还没用完：该提示一次了 */
    val isLow: Boolean get() = used < granted && (granted - used) * 5L <= granted
}

/** 向下取整，没真用完之前不会显示成 100%；额度为 0 视为用完。 */
private fun usedPercent(used: Int, granted: Int): Int =
    if (granted <= 0) 100 else (used * 100L / granted).toInt().coerceIn(0, 100)

/** 服务端下发的 ISO-8601 时刻；解析不了返回 null，由界面略去时间。 */
internal fun parseInstant(iso: String?): Instant? = iso?.let { Instant.parseOrNull(it) }

/** 恢复日期按用户所在时区算。 */
internal fun localDateOf(instant: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): LocalDate =
    instant.toLocalDateTime(zone).date
