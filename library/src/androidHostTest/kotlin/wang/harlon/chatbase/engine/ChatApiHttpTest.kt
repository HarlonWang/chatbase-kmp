package wang.harlon.chatbase.engine

import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClientConfig
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import wang.harlon.chatbase.host.ChatAiEvent
import wang.harlon.chatbase.host.ChatHost
import wang.harlon.chatbase.host.chatHost
import wang.harlon.chatbase.model.ChatErrorCategory
import wang.harlon.chatbase.model.ChatMessage
import wang.harlon.chatbase.model.Role

/** 对着本地 HTTP 服务走真实请求：响应体字段能一路到达 [wang.harlon.chatbase.model.ChatError] 与额度模型。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatApiHttpTest {

    private object Host : ChatHost {
        override val apiBaseUrl = ""
        override val canSignIn = false
        override fun isLoggedInNow() = true
        override val isLoggedIn: Flow<Boolean> = flowOf(true)
        override fun signIn(source: String) {}
        override fun openPaywall(source: String) {}
        override fun reportGeneratedImage(imageUrl: String) {}
        override fun currentIsPro() = false
        override val isPro: Flow<Boolean> = flowOf(false)
        override val chatModelChoice: Flow<String> = flowOf("")
        override fun currentChatModelChoice() = ""
        override fun pinChatModel(id: String) {}
        override fun followServerDefault() {}
        override fun imagesMaxCount() = 9
        override fun imagesPerImageJpegKb() = 300
        override fun installId() = "install-1"
        override suspend fun requestLang() = "en"
        override fun configureHttpAuth(config: HttpClientConfig<*>) {}
        override fun onAiEvent(event: ChatAiEvent) {}
        override val proBadge = null
    }

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val api get() = ChatApi("http://127.0.0.1:${server.address.port}/api")
    private var installId: String? = null

    @BeforeTest
    fun setUp() {
        chatHost = Host
        server.start()
    }

    @AfterTest
    fun tearDown() = server.stop(0)

    private fun respond(path: String, status: Int, body: String) {
        server.createContext(path) { exchange ->
            installId = exchange.requestHeaders.getFirst("X-Install-Id")
            exchange.responseHeaders.add("Content-Type", "application/json")
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    @Test
    fun `429 的 scope 与 resetAt 到达 ChatError`() {
        respond(
            "/api/chat", 429,
            """{"error":"Quota exceeded","code":"quota_device","tier":"pro","scope":"allowance","resetAt":"2027-01-23T07:03:00.000Z"}""",
        )
        val e = assertFailsWith<ChatException> {
            runBlocking { api.send(listOf(ChatMessage(1, Role.USER, "hi")), onDelta = {}) }
        }
        assertTrue(e.error.isAllowanceExhausted)
        assertEquals("2027-01-23T07:03:00.000Z", e.error.resetAt)
    }

    @Test
    fun `quota 带安装标识并解析月度额度`() {
        respond(
            "/api/quota", 200,
            """{"balance":97,"dailyGrant":100,"resetAt":"2026-12-24T00:00:00.000Z","tier":"pro",
                "allowance":{"granted":1000,"used":320,"resetAt":"2027-01-23T07:03:00.000Z"}}""",
        )
        val quota = runBlocking { api.fetchQuota() }
        assertEquals("install-1", installId)
        assertEquals(320, quota.allowance?.used)
    }

    @Test
    fun `quota 失败统一抛 ChatException`() {
        respond("/api/quota", 500, "oops")
        val e = assertFailsWith<ChatException> { runBlocking { api.fetchQuota() } }
        assertEquals(ChatErrorCategory.SERVER, e.error.category)
        server.stop(0)
        assertFailsWith<ChatException> { runBlocking { api.fetchQuota() } }
    }
}
