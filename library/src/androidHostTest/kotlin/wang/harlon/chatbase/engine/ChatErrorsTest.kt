package wang.harlon.chatbase.engine

import wang.harlon.chatbase.model.ChatError
import wang.harlon.chatbase.model.ChatErrorCategory
import io.ktor.utils.io.ClosedByteChannelException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 异常分类器 [ChatErrors] 的纯函数单测：HTTP 状态码 / 传输异常 → [ChatErrorCategory]。 */
class ChatErrorsTest {

    @Test
    fun status_429_is_quota_with_status_code_and_detail() {
        val e = ChatErrors.forStatus(429, "quota_device", "limit reached")
        assertEquals(ChatErrorCategory.QUOTA, e.category)
        assertEquals(429, e.httpStatus)
        assertEquals("quota_device", e.code)
        assertEquals("limit reached", e.detail)
    }

    @Test
    fun status_429_carries_tier_for_quota_card_selection() {
        val anon = ChatErrors.forStatus(429, "quota_device", null, tier = "anonymous")
        assertEquals("anonymous", anon.tier)
        val user = ChatErrors.forStatus(429, "quota_device", null, tier = "user")
        assertEquals("user", user.tier)
    }

    @Test
    fun allowance_scope_and_reset_time_reach_the_card() {
        val e = ChatErrors.forStatus(429, "quota_device", null, "pro", "allowance", "2027-01-23T07:03:00.000Z")
        assertTrue(e.isAllowanceExhausted)
        assertEquals("2027-01-23T07:03:00.000Z", e.resetAt)
        assertFalse(ChatErrors.forStatus(429, "quota_device", null, "pro").isAllowanceExhausted)
        assertFalse(ChatErrors.forStatus(429, "quota_device", null, "pro", "weekly").isAllowanceExhausted)
        assertFalse(ChatErrors.forStatus(429, "quota_global", null, "pro", "allowance").isAllowanceExhausted)
    }

    @Test
    fun tier_defaults_to_null_when_absent() {
        assertEquals(null, ChatErrors.forStatus(429, "quota_device", null).tier)
    }

    @Test
    fun status_400_is_bad_request() {
        assertEquals(ChatErrorCategory.BAD_REQUEST, ChatErrors.forStatus(400, null, null).category)
    }

    @Test
    fun status_500_is_server() {
        assertEquals(ChatErrorCategory.SERVER, ChatErrors.forStatus(500, null, null).category)
    }

    /** 地区拒绝是 502，分类上仍属 SERVER（可重试）；「重试无效」由 UI 按 code 单独裁决，
     *  故这里锁定的契约是 code 必须原样透传上来 —— 丢了它 UI 就只能回落到「稍后再试」的误导文案。 */
    @Test
    fun region_blocked_stays_server_category_but_carries_code() {
        val e = ChatErrors.forStatus(502, ChatError.CODE_REGION_BLOCKED, "Region not supported")
        assertEquals(ChatErrorCategory.SERVER, e.category)
        assertEquals(ChatError.CODE_REGION_BLOCKED, e.code)
        assertTrue(e.category.retryable)
    }

    @Test
    fun status_502_is_server() {
        assertEquals(ChatErrorCategory.SERVER, ChatErrors.forStatus(502, null, null).category)
    }

    @Test
    fun status_carries_server_code() {
        assertEquals("content_too_long", ChatErrors.forStatus(400, "content_too_long", null).code)
    }

    @Test
    fun socket_timeout_is_timeout() {
        assertEquals(
            ChatErrorCategory.TIMEOUT,
            ChatErrors.forThrowable(SocketTimeoutException("timeout")).category,
        )
    }

    @Test
    fun unknown_host_is_network() {
        assertEquals(
            ChatErrorCategory.NETWORK,
            ChatErrors.forThrowable(UnknownHostException("no dns")).category,
        )
    }

    @Test
    fun connect_exception_is_network() {
        assertEquals(
            ChatErrorCategory.NETWORK,
            ChatErrors.forThrowable(ConnectException("refused")).category,
        )
    }

    /** ktor 会把底层异常包一层再抛（iOS 断流即 ClosedByteChannelException 包 DarwinHttpRequestException），
     *  分类要看穿包装，否则断网被误报为 UNKNOWN。 */
    @Test
    fun wrapped_network_cause_is_network() {
        assertEquals(
            ChatErrorCategory.NETWORK,
            ChatErrors.forThrowable(RuntimeException("wrapper", UnknownHostException("no dns"))).category,
        )
    }

    /** 外层 IOException 本身也认得（NETWORK），但内层 SocketTimeout 更具体，应以内层为准。 */
    @Test
    fun innermost_cause_wins_over_outer_match() {
        assertEquals(
            ChatErrorCategory.TIMEOUT,
            ChatErrors.forThrowable(IOException("closed", SocketTimeoutException("timeout"))).category,
        )
    }

    /** iOS 真机切后台超过宽限期后回来：ktor 读超时被包在 ClosedByteChannelException 里抛出 */
    @Test
    fun socket_timeout_wrapped_in_closed_channel_is_timeout() {
        val e = ClosedByteChannelException(SocketTimeoutException("Socket timeout has expired"))
        assertEquals(ChatErrorCategory.TIMEOUT, ChatErrors.forThrowable(e).category)
    }

    @Test
    fun unrecognized_cause_falls_back_to_outer_match() {
        assertEquals(
            ChatErrorCategory.NETWORK,
            ChatErrors.forThrowable(IOException("closed", IllegalStateException("x"))).category,
        )
    }

    @Test
    fun generic_throwable_is_unknown() {
        assertEquals(
            ChatErrorCategory.UNKNOWN,
            ChatErrors.forThrowable(RuntimeException("boom")).category,
        )
    }

    @Test
    fun logged_in_but_anonymous_tier_is_marked_auth_degraded() {
        val e = ChatErrors.forStatus(429, "quota_device", null, tier = "anonymous")
        assertTrue(ChatErrors.markAuthDegraded(e, sentAsLoggedIn = true).authDegraded)
    }

    @Test
    fun anonymous_tier_sent_while_logged_out_is_not_auth_degraded() {
        val e = ChatErrors.forStatus(429, "quota_device", null, tier = "anonymous")
        assertFalse(ChatErrors.markAuthDegraded(e, sentAsLoggedIn = false).authDegraded)
    }

    @Test
    fun user_tier_quota_is_never_auth_degraded() {
        val e = ChatErrors.forStatus(429, "quota_device", null, tier = "user")
        assertFalse(ChatErrors.markAuthDegraded(e, sentAsLoggedIn = true).authDegraded)
    }

    @Test
    fun quota_and_bad_request_are_not_retryable() {
        assertFalse(ChatErrorCategory.QUOTA.retryable)
        assertFalse(ChatErrorCategory.BAD_REQUEST.retryable)
    }

    @Test
    fun network_timeout_server_unknown_are_retryable() {
        assertTrue(ChatErrorCategory.NETWORK.retryable)
        assertTrue(ChatErrorCategory.TIMEOUT.retryable)
        assertTrue(ChatErrorCategory.SERVER.retryable)
        assertTrue(ChatErrorCategory.UNKNOWN.retryable)
    }
}
