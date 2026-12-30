package wang.harlon.chatbase.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import wang.harlon.chatbase.ChatViewModel
import wang.harlon.chatbase.resources.Res
import wang.harlon.chatbase.resources.chat_assistant_title
import wang.harlon.chatbase.resources.chat_back
import wang.harlon.chatbase.resources.chat_history
import wang.harlon.chatbase.VoiceNotice
import wang.harlon.chatbase.engine.ChatApi
import wang.harlon.chatbase.engine.ChatEngine
import wang.harlon.chatbase.engine.VoiceTranscriber
import wang.harlon.chatbase.model.ChatModelsProvider
import wang.harlon.chatbase.model.ChatModelsResponse
import wang.harlon.chatbase.model.ChatQuota
import wang.harlon.chatbase.model.catalogProviderNames
import wang.harlon.chatbase.host.chatHost
import wang.harlon.chatbase.resources.chat_voice_empty
import wang.harlon.chatbase.resources.chat_voice_failed
import wang.harlon.chatbase.store.InMemoryChatStore
import wang.harlon.chatbase.store.rememberDefaultChatStore

/** 空会话欢迎态的建议动作（宿主注入）。[prompt] 对 [ChatSuggestionAction.ATTACH_IMAGE] 无意义。 */
data class ChatSuggestion(
    val label: String,
    val prompt: String = "",
    val action: ChatSuggestionAction = ChatSuggestionAction.SEND,
)

enum class ChatSuggestionAction {
    /** 以 prompt 直接发送一条普通消息 */
    SEND,

    /**
     * 只把 prompt 填进输入框、光标停在末尾，等用户补完自己发送，用于「需要用户先给材料」的动作；
     * 输入框里已有的文字保留在 prompt 之后
     */
    FILL_INPUT,

    /** 让用户拍照或选图，选完停在输入框。发图要登录，宿主没有登录能力时不显示这个建议 */
    ATTACH_IMAGE,
}

/** 把 [prompt] 放到 [input] 前面；[input] 以 [prompts] 之一开头（刚点过别的建议）时替换掉那段，不叠加。 */
internal fun draftFor(prompt: String, input: String, prompts: List<String>): String {
    val previous = prompts.filter { it.isNotEmpty() && input.startsWith(it) }.maxByOrNull { it.length }
    return prompt + input.removePrefix(previous.orEmpty())
}

/**
 * 全屏聊天页。单 ViewModel（key 固定）+ 会话抽屉：VM 挂 Activity 作用域，
 * 进程内再次进入续接现场，新会话经抽屉「新会话」产生。
 *
 * @param engine 默认正式引擎 [ChatApi]；Demo 可注入 FakeChatEngine。
 * @param persistent Demo/预览可关（纯内存模式）
 * @param loadModels 模型目录来源；默认拉线上目录。离线 Demo、性能基准传固定目录，避免网络请求与目录到达后的重组
 * @param loadQuota 额度来源，只用于「月度额度快用完」的提示；离线 Demo 传固定值
 * @param navigationIcon 顶栏左侧图标；null 时为调用 [onBack] 的返回箭头。chat 作为宿主首页时用它放设置入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onBack: () -> Unit,
    engine: ChatEngine = ChatApi.shared,
    initialMessages: List<wang.harlon.chatbase.model.ChatMessage> = emptyList(),
    persistent: Boolean = true,
    suggestions: List<ChatSuggestion> = emptyList(),
    transcriber: VoiceTranscriber? = ChatApi.sharedTranscriber,
    loadModels: suspend () -> ChatModelsResponse = { ChatModelsProvider.get() },
    navigationIcon: (@Composable () -> Unit)? = null,
    loadQuota: suspend () -> ChatQuota = { ChatApi.fetchQuota() },
) {
    val store = if (persistent) rememberDefaultChatStore() else remember { InMemoryChatStore() }
    val viewModel: ChatViewModel = viewModel(key = "chat") {
        ChatViewModel(engine, initialMessages, store, transcriber = transcriber, loadModels = loadModels, loadQuota = loadQuota)
    }
    val state by viewModel.uiState.collectAsState()
    val showNotice = rememberShowNotice()
    val voiceEmptyText = stringResource(Res.string.chat_voice_empty)
    val voiceFailedText = stringResource(Res.string.chat_voice_failed)
    var showVoiceProDialog by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel) {
        viewModel.voiceNotices.collect { notice ->
            when (notice) {
                VoiceNotice.EMPTY -> showNotice(voiceEmptyText)
                VoiceNotice.FAILED -> showNotice(voiceFailedText)
                // 本地 Pro 态过期被服务端拦下：与按钮侧同一个门槛弹窗，而不是一条没出口的提示
                VoiceNotice.PRO_REQUIRED -> showVoiceProDialog = true
            }
        }
    }
    if (showVoiceProDialog) {
        VoiceProGateDialog(onDismiss = { showVoiceProDialog = false })
    }
    val threads by viewModel.threads.collectAsState()
    val currentThreadId by viewModel.currentThreadId.collectAsState()

    // AI 一开始回复就收起键盘；clearFocus 而非只 hide，避免「键盘没了但光标还在闪」
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.isSending) {
        if (state.isSending) focusManager.clearFocus()
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    fun closeDrawer() = scope.launch { drawerState.close() }

    var viewer by remember { mutableStateOf<ChatViewer?>(null) }
    LaunchedEffect(viewer) {
        if (viewer != null) focusManager.clearFocus()
    }
    Box {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ThreadDrawer(
                    threads = threads,
                    currentThreadId = currentThreadId,
                    onNewThread = {
                        viewModel.startNewThread()
                        closeDrawer()
                    },
                    onSwitch = { id ->
                        viewModel.switchThread(id)
                        closeDrawer()
                    },
                    onRename = viewModel::renameThread,
                    onDelete = viewModel::deleteThread,
                )
            },
        ) {
            val catalog by viewModel.catalog.collectAsState()
            ChatScaffold(
                topBar = {
                    ChatTopAppBar(
                        // 模型选择器就是标题；只有一个可选模型时无从选择，回落文字标题
                        title = {
                            if (chatModelPickerVisible(catalog)) {
                                ModelPicker(catalog = catalog)
                            } else {
                                Text(
                                    text = stringResource(Res.string.chat_assistant_title),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        navigationIcon = navigationIcon ?: {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(Res.string.chat_back),
                                )
                            }
                        },
                        actions = {
                            // 会话抽屉入口（纯内存模式无历史可言，隐藏）
                            if (persistent) {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(
                                        imageVector = Icons.Filled.Menu,
                                        contentDescription = stringResource(Res.string.chat_history),
                                    )
                                }
                            }
                        },
                    )
                },
                bottomBar = {
                    val searchActive by viewModel.searchEnabled.collectAsState()
                    val imageGenerationActive by viewModel.imageGenerationEnabled.collectAsState()
                    val caps by viewModel.currentCaps.collectAsState()
                    val allowanceNotice by viewModel.allowanceNotice.collectAsState()
                    var draft by remember { mutableStateOf<ChatInputDraft?>(null) }
                    var attachRequest by remember { mutableStateOf<ChatAttachRequest?>(null) }
                    Column {
                        allowanceNotice?.let {
                            AllowanceNoticeBar(
                                allowance = it,
                                onDismiss = viewModel::dismissAllowanceNotice,
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                            )
                        }
                        // 建议动作行（描边 = 建议、填充的「当前配置」行 = 已生效状态，靠样式分层）：
                        // 宿主按入口注入，仅空会话欢迎态展示——发送后与恢复历史会话都自然隐藏
                        if (suggestions.isNotEmpty() && state.messages.isEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val visible = suggestions.filter { it.action != ChatSuggestionAction.ATTACH_IMAGE || chatHost.canSignIn }
                                visible.forEach { suggestion ->
                                    OutlinedButton(
                                        onClick = {
                                            when (suggestion.action) {
                                                ChatSuggestionAction.SEND -> viewModel.sendText(suggestion.prompt)
                                                ChatSuggestionAction.FILL_INPUT -> {
                                                    val prompts = suggestions.filter { it.action == ChatSuggestionAction.FILL_INPUT }.map { it.prompt }
                                                    // 直接取 VM 的最新值：state 要等重组才更新，打完字立刻点会盖掉最后几个字
                                                    val text = draftFor(suggestion.prompt, viewModel.uiState.value.input, prompts)
                                                    viewModel.updateInput(text)
                                                    draft = ChatInputDraft(text)
                                                }
                                                ChatSuggestionAction.ATTACH_IMAGE -> attachRequest = ChatAttachRequest()
                                            }
                                        },
                                        enabled = !state.isBusy,
                                    ) {
                                        Text(suggestion.label)
                                    }
                                }
                            }
                        }
                        // 已开启的能力行：回答「下一条消息以什么配置发出去」
                        ChatContextRow(
                            searchActive = searchActive,
                            onToggleSearch = viewModel::toggleWebSearch,
                            modifier = Modifier.padding(horizontal = 12.dp),
                            imageGenerationActive = imageGenerationActive,
                            onToggleImageGeneration = viewModel::toggleImageGeneration,
                        )
                        ChatInputBar(
                            input = state.input,
                            canSend = state.canSend,
                            pendingImages = state.pendingImages,
                            searchActive = searchActive,
                            onToggleSearch = viewModel::toggleWebSearch,
                            imageGenerationActive = imageGenerationActive,
                            onToggleImageGeneration = viewModel::toggleImageGeneration,
                            caps = caps,
                            onInputChange = viewModel::updateInput,
                            onSend = viewModel::send,
                            onAddImage = viewModel::addPendingImage,
                            onRemoveImage = viewModel::removePendingImage,
                            autoFocus = true,
                            voiceEnabled = viewModel.voiceAvailable,
                            isTranscribing = state.isTranscribing,
                            voiceMaxDurationMs = chatHost.voiceMaxDurationMs(),
                            onVoiceRecorded = viewModel::sendVoice,
                            onVoiceOutcome = viewModel::reportVoiceOutcome,
                            draft = draft,
                            attachRequest = attachRequest,
                        )
                    }
                },
            ) { padding ->
                Box(
                    modifier = Modifier.fillMaxSize()
                        .padding(padding)
                        // 点消息区/欢迎区收起键盘。detectTapGestures 走 Main pass，
                        // 消息里的链接点击、列表滚动等子手势照常先消费，不会被这里抢走
                        .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } },
                ) {
                    if (state.messages.isEmpty()) {
                        ChatWelcome(providerNames = catalogProviderNames(catalog))
                    } else {
                        MessageList(
                            messages = state.messages,
                            isSending = state.isSending,
                            onRetry = viewModel::retry,
                            onContinueWithDefault = viewModel::continueWithDefaultModel,
                            onOpenViewer = { viewer = it },
                        )
                    }
                }
            }
        }
        ChatViewerOverlay(viewer = viewer, messages = state.messages, onDismiss = { viewer = null })
    }
}
