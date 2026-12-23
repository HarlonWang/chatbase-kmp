package wang.harlon.chatbase.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.temporal.ChronoUnit
import wang.harlon.chatbase.engine.ChatEngine
import wang.harlon.chatbase.engine.ChatException
import wang.harlon.chatbase.model.ChatAllowance
import wang.harlon.chatbase.model.ChatError
import wang.harlon.chatbase.model.ChatErrorCategory
import wang.harlon.chatbase.model.ChatMessage
import wang.harlon.chatbase.model.ChatModelCaps
import wang.harlon.chatbase.model.ChatModelOption
import wang.harlon.chatbase.model.ChatModelsResponse
import wang.harlon.chatbase.model.ChatQuota
import wang.harlon.chatbase.model.ImageGenerationEvent
import wang.harlon.chatbase.model.SearchEvent
import wang.harlon.chatbase.ui.ChatQuotaPanel
import wang.harlon.chatbase.ui.ChatScreen

/**
 * 离线演示 Pro 月度额度：默认模型正常回复，回复后出现「快用完」提示；
 * 换成别的模型或开搜索再发，触发「已用完」卡片，点「用默认模型继续」可续聊。
 */
object AllowanceDemo {
    private val resetAt = Instant.now().plus(20, ChronoUnit.DAYS).toString()

    private val catalog = ChatModelsResponse(
        default = "demo-basic",
        models = listOf(
            ChatModelOption("demo-basic", "Demo Basic", costLevel = 0),
            ChatModelOption("demo-small", "Demo Small", minTier = "pro", costLevel = 1),
            ChatModelOption("demo-large", "Demo Large", minTier = "pro", costLevel = 2),
            ChatModelOption("demo-max", "Demo Max", minTier = "pro", costLevel = 3, caps = ChatModelCaps(search = false)),
        ),
    )

    private class Engine : ChatEngine {
        private val reply = FakeChatEngine()

        override suspend fun send(
            history: List<ChatMessage>,
            onDelta: (String) -> Unit,
            search: Boolean,
            onSearch: (SearchEvent) -> Unit,
            imageGeneration: Boolean,
            onImageGeneration: (ImageGenerationEvent) -> Unit,
        ): String {
            val model = DemoChatHost.currentChatModelChoice()
            if (search || imageGeneration || (model.isNotEmpty() && model != catalog.default)) {
                throw ChatException(
                    ChatError(
                        ChatErrorCategory.QUOTA,
                        code = ChatError.CODE_QUOTA_DEVICE,
                        httpStatus = 429,
                        tier = ChatError.TIER_PRO,
                        scope = ChatError.SCOPE_ALLOWANCE,
                        resetAt = resetAt,
                    ),
                )
            }
            return reply.send(history, onDelta, search, onSearch, imageGeneration, onImageGeneration)
        }
    }

    @Composable
    fun Chat(onBack: () -> Unit) {
        DemoChatHost.demoPro = true
        ChatScreen(
            onBack = onBack,
            engine = remember { Engine() },
            persistent = false,
            transcriber = null,
            loadModels = { catalog },
            loadQuota = { quota(used = 850) },
        )
    }

    /** 额度面板的五种状态 */
    @Composable
    fun Panels() {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                listOf(
                    quota(used = 320),
                    quota(used = 930),
                    quota(used = 1000),
                    daily(balance = 60),
                    daily(balance = 0),
                ).forEach {
                    OutlinedCard { ChatQuotaPanel(quota = it, modifier = Modifier.padding(16.dp)) }
                }
            }
        }
    }

    private fun quota(used: Int) = ChatQuota(
        balance = 97, dailyGrant = 100, tier = ChatError.TIER_PRO,
        allowance = ChatAllowance(granted = 1000, used = used, resetAt = resetAt),
    )

    private fun daily(balance: Int) = ChatQuota(
        balance = balance, dailyGrant = 100, tier = ChatError.TIER_USER,
        resetAt = Instant.now().plus(5, ChronoUnit.HOURS).toString(),
    )
}
