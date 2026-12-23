package wang.harlon.chatbase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import wang.harlon.chatbase.model.ChatAllowance
import wang.harlon.chatbase.model.ChatError
import wang.harlon.chatbase.model.ChatQuota

class AllowanceNotifierTest {

    private var quota = pro(used = 0)
    private var isPro = true
    private var stored: String? = null
    private var loads = 0
    private var failing = false

    private fun pro(used: Int, period: String = "P1") =
        ChatQuota(tier = ChatError.TIER_PRO, allowance = ChatAllowance(granted = 1000, used = used, resetAt = period))

    private fun notifier() = AllowanceNotifier(
        loadQuota = {
            loads++
            if (failing) error("offline")
            quota
        },
        isPro = { isPro },
        noticedPeriod = { stored },
        markNoticed = { stored = it },
    )

    @Test
    fun notifies_once_when_crossing_the_threshold() = runTest {
        val notifier = notifier()
        assertFalse(notifier.check())
        quota = pro(used = 850)
        assertTrue(notifier.check())
        assertEquals(850, notifier.notice.value?.used)
        assertEquals("P1", stored)
        notifier.dismiss()
        assertFalse(notifier.check())
        assertNull(notifier.notice.value)
        assertEquals(2, loads) // 提示过就不再查
    }

    @Test
    fun same_period_stays_quiet_after_restart_and_next_period_notifies_again() = runTest {
        quota = pro(used = 850)
        assertTrue(notifier().check())
        assertFalse(notifier().check())
        quota = pro(used = 900, period = "P2")
        assertTrue(notifier().check())
        assertEquals("P2", stored)
    }

    @Test
    fun not_pro_never_loads() = runTest {
        isPro = false
        assertFalse(notifier().check())
        assertEquals(0, loads)
    }

    @Test
    fun stops_asking_when_server_has_no_allowance() = runTest {
        quota = ChatQuota(balance = 50, dailyGrant = 100, tier = ChatError.TIER_PRO)
        val notifier = notifier()
        notifier.check()
        notifier.check()
        assertEquals(1, loads)
    }

    @Test
    fun keeps_asking_when_server_has_not_recognized_pro_yet() = runTest {
        quota = ChatQuota(balance = 5, dailyGrant = 10, tier = ChatError.TIER_USER)
        val notifier = notifier()
        assertFalse(notifier.check())
        quota = pro(used = 850)
        assertTrue(notifier.check())
    }

    @Test
    fun load_failure_is_silent_and_retried() = runTest {
        failing = true
        quota = pro(used = 850)
        val notifier = notifier()
        assertFalse(notifier.check())
        failing = false
        assertTrue(notifier.check())
    }
}
