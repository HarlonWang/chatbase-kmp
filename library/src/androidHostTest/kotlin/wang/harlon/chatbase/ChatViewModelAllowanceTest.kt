package wang.harlon.chatbase

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import wang.harlon.chatbase.engine.ChatEngine
import wang.harlon.chatbase.engine.ChatException
import wang.harlon.chatbase.host.ChatAiEvent
import wang.harlon.chatbase.host.ChatAllowanceStep
import wang.harlon.chatbase.model.ChatAllowance
import wang.harlon.chatbase.model.ChatError
import wang.harlon.chatbase.model.ChatErrorCategory
import wang.harlon.chatbase.model.ChatMessage
import wang.harlon.chatbase.model.ChatModelsResponse
import wang.harlon.chatbase.model.ChatQuota
import wang.harlon.chatbase.model.ImageGenerationEvent
import wang.harlon.chatbase.model.SearchEvent

/** Pro 月度额度：快用完提示、用完后换默认模型继续。 */
class ChatViewModelAllowanceTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private val exhausted = ChatError(
        ChatErrorCategory.QUOTA,
        code = ChatError.CODE_QUOTA_DEVICE,
        tier = ChatError.TIER_PRO,
        scope = ChatError.SCOPE_ALLOWANCE,
        resetAt = "2099-01-23T07:03:00.000Z",
    )

    /** 与服务端同一条规则：没换回默认模型、或还开着搜索，就仍被拦 */
    private class MeteredEngine(val error: ChatError, val onDefaultModel: () -> Boolean) : ChatEngine {
        val searches = mutableListOf<Boolean>()

        override suspend fun send(
            history: List<ChatMessage>,
            onDelta: (String) -> Unit,
            search: Boolean,
            onSearch: (SearchEvent) -> Unit,
            imageGeneration: Boolean,
            onImageGeneration: (ImageGenerationEvent) -> Unit,
        ): String {
            searches += search
            if (!onDefaultModel() || search || imageGeneration) throw ChatException(error)
            return "ok"
        }
    }

    private val events = mutableListOf<ChatAiEvent>()
    private val steps get() = events.filterIsInstance<ChatAiEvent.AllowanceNotice>().map { it.step }
    private var onDefault = false
    private var quota = ChatQuota(tier = ChatError.TIER_PRO)

    private fun vm(error: ChatError = exhausted) = MeteredEngine(error) { onDefault }.let { engine ->
        engine to ChatViewModel(
            engine,
            loadModels = { ChatModelsResponse() },
            allowanceNotifier = AllowanceNotifier({ quota }, isPro = { true }, noticedPeriod = { null }, markNoticed = {}),
            followServerDefault = { onDefault = true },
            track = { events += it },
            modelSelection = { flowOf("pinned" to true) },
        )
    }

    @Test
    fun `额度用完后点按继续：换回默认模型、关掉搜索并重发成功`() = runTest(dispatcher) {
        val (engine, viewModel) = vm()
        advanceUntilIdle()
        viewModel.toggleWebSearch()
        viewModel.sendText("hi")
        advanceUntilIdle()
        val failed = viewModel.uiState.value.messages.last()
        assertEquals(exhausted, failed.error)
        assertFalse(onDefault) // 不自动换
        assertEquals(listOf(ChatAllowanceStep.EXHAUSTED), steps)

        viewModel.continueWithDefaultModel(failed)
        advanceUntilIdle()
        assertEquals("ok", viewModel.uiState.value.messages.last().content)
        assertEquals(listOf(true, false), engine.searches)
        assertFalse(viewModel.searchEnabled.value)
        assertEquals(listOf(ChatAllowanceStep.EXHAUSTED, ChatAllowanceStep.SWITCHED_TO_DEFAULT), steps)
    }

    @Test
    fun `每日额度用完或 scope 不认识时不走换模型`() = runTest(dispatcher) {
        for (scope in listOf(null, "weekly")) {
            events.clear()
            val (engine, viewModel) = vm(exhausted.copy(scope = scope))
            viewModel.sendText("hi")
            advanceUntilIdle()
            viewModel.continueWithDefaultModel(viewModel.uiState.value.messages.last())
            advanceUntilIdle()
            assertFalse(onDefault)
            assertEquals(1, engine.searches.size)
            assertEquals(emptyList(), steps)
        }
    }

    @Test
    fun `回复成功后剩余不多则提示，随后用完时收起`() = runTest(dispatcher) {
        onDefault = true
        quota = quota.copy(allowance = ChatAllowance(granted = 1000, used = 850, resetAt = "2099-01-23T07:03:00.000Z"))
        val (_, viewModel) = vm()
        viewModel.sendText("hi")
        advanceUntilIdle()
        assertNotNull(viewModel.allowanceNotice.value)
        assertEquals(listOf(ChatAllowanceStep.LOW), steps)

        onDefault = false
        viewModel.sendText("again")
        advanceUntilIdle()
        assertNull(viewModel.allowanceNotice.value)
        assertEquals(listOf(ChatAllowanceStep.LOW, ChatAllowanceStep.EXHAUSTED), steps)
    }
}
