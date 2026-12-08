package sh.kettu.android.ui.bots

import sh.kettu.android.app.HostModel
import sh.kettu.android.app.NeedBot
import sh.kettu.android.app.SessionAnswers
import sh.kettu.kit.model.BotRequestSourceKind
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.BotWorkRequestEntry
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolEntry

/** Bot 对话页底部工作审批停靠区展示的待审批工作项。 */
internal data class BotWorkApprovalItem(
    val key: String,
    val title: String,
    val projectName: String,
    val hostName: String,
    val targetHost: HostModel?,
    val workSessionId: String?,
    val escalatedEntryId: String? = null,
    val sourceKind: BotRequestSourceKind? = null,
    val sourceLabel: String? = null,
    val summary: String? = null,
)

/**
 * 判断该请求是否走主机 `permissions.respond` 通道——对于 `bot_work` 工作会话，
 * 主机会强制拦截直连调用并返回 `restricted`（要求在 Bot 主对话里处理）。
 */
internal val ThreadRequest.isBotWorkHostRestricted: Boolean
    get() = this is ThreadRequest.Permission ||
        this is ThreadRequest.Questions ||
        this is ThreadRequest.PlanApproval ||
        this is ThreadRequest.Elicitation

/**
 * 精准定位承载 `bot_work_request` 升级卡片的 Bot 主对话 `chatId`：
 * 优先匹配绑定了 `bot.mainSessionId` 的未归档对话，其次默认对话，最后兜底 `"main"`。
 */
internal fun resolveBotMainChatId(bot: BotView?): String {
    if (bot == null) return "main"
    val mainSid = bot.mainSessionId?.takeIf { it.isNotBlank() }
    if (mainSid != null) {
        bot.allChats
            .firstOrNull { !it.archived && it.sessionId == mainSid }
            ?.id
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
    }
    return bot.defaultChat?.id?.takeIf { it.isNotBlank() } ?: "main"
}

/**
 * 过滤底部 `BotWorkApprovalDock` 需要单独浮层展示的审批项：
 * 1. 当用户正处于 Bot 主对话且未切到“改为回复”模式时，已在主对话底部 `RequestDock` 中完整呈现的
 *    `ThreadRequest.BotWorkRequest` 不再重复展示在 `BotWorkApprovalDock` 中；
 * 2. 若某项对应的主对话升级请求已在本设备提交并在乐观隐藏中（[botMainAnswers]），也一并隐藏避免闪烁。
 */
internal fun filterDockWorkApprovals(
    waitingWorkApprovals: List<BotWorkApprovalItem>,
    mainPendingRequests: List<ThreadRequest>,
    isViewingBotMainChat: Boolean,
    replyInsteadMode: Boolean,
    escalatedMainRequests: List<ThreadRequest.BotWorkRequest> = emptyList(),
    botMainAnswers: SessionAnswers = SessionAnswers(),
): List<BotWorkApprovalItem> {
    if (waitingWorkApprovals.isEmpty()) return emptyList()
    val surfaced = if (isViewingBotMainChat && !replyInsteadMode) {
        mainPendingRequests.filterIsInstance<ThreadRequest.BotWorkRequest>()
    } else {
        emptyList()
    }
    val surfacedEntryIds = surfaced.mapTo(HashSet()) { it.entry.id }
    val surfacedWorkSessionIds = surfaced
        .mapNotNull { it.entry.workSessionId.takeIf(String::isNotBlank) }
        .toHashSet()
    return waitingWorkApprovals.filterNot { item ->
        val coveredByMainDock =
            (item.escalatedEntryId != null && item.escalatedEntryId in surfacedEntryIds) ||
                (item.workSessionId != null && item.workSessionId in surfacedWorkSessionIds)
        if (coveredByMainDock) return@filterNot true
        val matched = resolveEscalatedWorkRequest(
            item = item,
            escalatedRequests = escalatedMainRequests,
            totalApprovalCount = waitingWorkApprovals.size,
        )
        matched != null && botMainAnswers.hides(matched)
    }
}

/**
 * 从 Bot 主对话拉取到的升级请求列表中，为当前 [item] 匹配对应的 `ThreadRequest.BotWorkRequest`。
 */
internal fun resolveEscalatedWorkRequest(
    item: BotWorkApprovalItem,
    escalatedRequests: List<ThreadRequest.BotWorkRequest>,
    totalApprovalCount: Int = 1,
): ThreadRequest.BotWorkRequest? {
    if (escalatedRequests.isEmpty()) return null
    item.escalatedEntryId?.takeIf { it.isNotBlank() }?.let { entryId ->
        escalatedRequests.firstOrNull { it.entry.id == entryId }?.let { return it }
    }
    item.workSessionId?.takeIf { it.isNotBlank() }?.let { workSid ->
        escalatedRequests.firstOrNull { it.entry.workSessionId == workSid }?.let { return it }
    }
    return if (totalApprovalCount == 1 && escalatedRequests.size == 1) {
        escalatedRequests.first()
    } else {
        null
    }
}

/**
 * Bot 对话页底部 `BotWorkApprovalDock` 的确定性交互模式（绝不把审批操作回退为跳回只读工作会话）：
 * - [DirectAnswer]：已就绪，直接在停靠区渲染完整请求交互并提交至 Bot 主对话 `mainSessionId`；
 * - [SwitchToMainChat]：用户位于非主对话且需要主对话完整交互（如表单或未同步），一键切至 Bot 主对话；
 * - [Loading]：正在拉取 Bot 主对话的升级审批请求；
 * - [RetryInMainChat]：已在主对话但尚未同步到对应请求（如网络波动或正在流转），提供重试刷新；
 * - [Offline]：Bot 所在电脑离线，禁止提交并展示离线提示。
 */
internal sealed class BotWorkDockMode {
    data class DirectAnswer(
        val request: ThreadRequest.BotWorkRequest,
        val mainSessionId: String,
    ) : BotWorkDockMode()

    data class SwitchToMainChat(val mainChatId: String) : BotWorkDockMode()

    data object Loading : BotWorkDockMode()

    data class RetryInMainChat(val error: String?) : BotWorkDockMode()

    data object Offline : BotWorkDockMode()
}

/** 根据在线状态、当前所在对话与主对话升级请求同步状态，决策 `BotWorkApprovalDock` 的交互模式。 */
internal fun resolveBotWorkDockMode(
    isOnline: Boolean,
    isViewingBotMainChat: Boolean,
    bot: BotView,
    matchedRequest: ThreadRequest.BotWorkRequest?,
    isLoading: Boolean,
    fetchError: String?,
): BotWorkDockMode {
    if (!isOnline) return BotWorkDockMode.Offline
    val botMainSessionId = bot.mainSessionId?.takeIf { it.isNotBlank() }
    val mainChatId = resolveBotMainChatId(bot)
    if (matchedRequest != null && botMainSessionId != null) {
        val needsFullSheet = matchedRequest.entry.permission?.elicitation != null
        return if (needsFullSheet && !isViewingBotMainChat) {
            BotWorkDockMode.SwitchToMainChat(mainChatId = mainChatId)
        } else {
            BotWorkDockMode.DirectAnswer(request = matchedRequest, mainSessionId = botMainSessionId)
        }
    }
    if (isLoading) return BotWorkDockMode.Loading
    if (!isViewingBotMainChat) return BotWorkDockMode.SwitchToMainChat(mainChatId = mainChatId)
    return BotWorkDockMode.RetryInMainChat(error = fetchError)
}

/** 将 `BotWorkRequestEntry` 合成为对应的 [ToolEntry]，用于复用完整权限/问答/计划/表单卡片。 */
internal fun syntheticBotWorkToolEntry(entry: BotWorkRequestEntry): ToolEntry = ToolEntry(
    id = entry.id,
    title = entry.toolTitle.ifBlank { entry.workSessionTitle },
    toolKind = entry.toolKind,
    status = if (entry.waits) ToolEntry.Status.PENDING else ToolEntry.Status.COMPLETED,
    locations = entry.locations,
    rawInput = entry.rawInput,
    description = entry.reason,
    permission = entry.permission,
    permissionResult = entry.permissionResult,
)

/**
 * 将 `BotWorkRequestEntry` 拆解为其承载的具体等待请求形态（Permission / Questions / PlanApproval / Elicitation）。
 */
internal fun resolveBotWorkApprovalSubRequest(entry: BotWorkRequestEntry): ThreadRequest? {
    val perm = entry.permission ?: return null
    val tool = syntheticBotWorkToolEntry(entry)
    val elicitation = perm.elicitation
    val plan = perm.plan
    val questions = perm.questions
    return when {
        elicitation != null -> ThreadRequest.Elicitation(tool, perm, elicitation)
        plan != null -> ThreadRequest.PlanApproval(tool, perm, plan)
        !questions.isNullOrEmpty() -> ThreadRequest.Questions(tool, perm, questions)
        else -> ThreadRequest.Permission(tool, perm)
    }
}

/**
 * 解析全局请求弹窗中 `bot_work` 会话受限请求的合法提交目标 `(homeHostId, mainSessionId)`；
 * 若无法定位所属 Bot 的主对话会话 ID 则返回 `null`，调用方应引导进入 Bot 主对话而非直连工作会话。
 */
internal fun resolveBotWorkMainAnswerSession(
    isBotWorkSession: Boolean,
    request: ThreadRequest,
    needBot: NeedBot?,
): Pair<String, String>? {
    if (!isBotWorkSession || !request.isBotWorkHostRestricted) return null
    val bot = needBot ?: return null
    val mainSessionId = bot.bot?.mainSessionId?.takeIf { it.isNotBlank() } ?: return null
    return bot.hostId to mainSessionId
}
