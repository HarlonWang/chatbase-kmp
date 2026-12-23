package wang.harlon.chatbase.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import wang.harlon.chatbase.engine.ChatApi

class ChatQuotaTest {

    @Test
    fun without_allowance_shows_daily_usage() {
        val quota = ChatApi.wireJson.decodeFromString<ChatQuota>(
            """{"balance":97,"dailyGrant":100,"resetAt":"2026-12-24T00:00:00.000Z","tier":"pro"}""",
        )
        assertNull(quota.allowance)
        assertEquals(3, quota.usedPercent)
    }

    @Test
    fun with_allowance_shows_allowance_only() {
        val quota = ChatApi.wireJson.decodeFromString<ChatQuota>(
            """{"balance":0,"dailyGrant":100,"resetAt":"2026-12-24T00:00:00.000Z","tier":"pro",
               "allowance":{"granted":1000,"used":320,"resetAt":"2027-01-23T07:03:00.000Z","future":1}}""",
        )
        assertEquals(32, quota.usedPercent)
    }

    @Test
    fun percent_reaches_100_only_when_really_used_up() {
        assertEquals(99, ChatAllowance(granted = 1000, used = 999).usedPercent)
        assertEquals(100, ChatAllowance(granted = 1000, used = 1000).usedPercent)
        assertEquals(100, ChatQuota(balance = -3, dailyGrant = 100).usedPercent)
        assertEquals(100, ChatQuota(balance = 0, dailyGrant = 0).usedPercent)
    }

    @Test
    fun low_starts_at_20_percent_left_and_ends_when_used_up() {
        assertFalse(ChatAllowance(granted = 1000, used = 799).isLow)
        assertTrue(ChatAllowance(granted = 1000, used = 800).isLow)
        assertTrue(ChatAllowance(granted = 1000, used = 999).isLow)
        assertFalse(ChatAllowance(granted = 1000, used = 1000).isLow)
        assertFalse(ChatAllowance().isLow)
    }

    @Test
    fun reset_date_follows_the_users_time_zone() {
        val instant = parseInstant("2027-01-22T17:03:00.000Z")!!
        assertEquals(LocalDate(2027, 1, 22), localDateOf(instant, TimeZone.UTC))
        assertEquals(LocalDate(2027, 1, 23), localDateOf(instant, TimeZone.of("UTC+8")))
        assertNull(parseInstant("soon"))
        assertNull(parseInstant(""))
        assertNull(parseInstant(null))
    }
}
