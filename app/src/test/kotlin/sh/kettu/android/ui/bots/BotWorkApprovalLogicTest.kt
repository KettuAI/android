package sh.kettu.android.ui.bots

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.app.NeedBot
import sh.kettu.android.app.SessionAnswers
import sh.kettu.android.app.answerKey
import sh.kettu.kit.model.BotChat
import sh.kettu.kit.model.BotChatKind
import sh.kettu.kit.model.BotDelivery
import sh.kettu.kit.model.BotDeliveryEntry
import sh.kettu.kit.model.BotView
import sh.kettu.kit.model.BotWorkRequestEntry
import sh.kettu.kit.model.PendingElicitation
import sh.kettu.kit.model.PendingPermission
import sh.kettu.kit.model.PendingQuestion
import sh.kettu.kit.model.PermissionKind
import sh.kettu.kit.model.ThreadRequest
import sh.kettu.kit.model.ToolEntry

/**
 * 验证 Bot 工作审批防循环状态机、主对话定位、去重与协议子类型拆解逻辑。
 */
class BotWorkApprovalLogicTest {

    private val allowOption = PendingPermission.Option("opt-allow", "Allow once", PermissionKind.ALLOW_ONCE)
    private val denyOption = PendingPermission.Option("opt-deny", "Deny", PermissionKind.REJECT_ONCE)

    private fun sampleBot(
        mainSessionId: String? = "sess-main",
        defaultChatId: String? = "chat-default",
        chats: List<BotChat>? = listOf(
            BotChat(id = "chat-default", kind = BotChatKind.USER, sessionId = "sess-main", title = "Main"),
            BotChat(id = "chat-side", kind = BotChatKind.USER, sessionId = "sess-side", title = "Side"),
        ),
    ): BotView = BotView(
        id = "bot-1",
        name = "Ops Fox",
        handle = "ops",
        agentId = "claude-code",
        mainSessionId = mainSessionId,
        defaultChatId = defaultChatId,
        chats = chats,
    )

    private fun sampleWorkRequest(
        entryId: String = "entry-1",
        workSessionId: String = "sess-work-1",
        permission: PendingPermission = PendingPermission(
            requestId = "perm-1",
            options = listOf(allowOption, denyOption),
        ),
        workHostId: String? = null,
    ): ThreadRequest.BotWorkRequest = ThreadRequest.BotWorkRequest(
        BotWorkRequestEntry(
            id = entryId,
            workSessionId = workSessionId,
            workSessionTitle = "Fix build",
            workHostId = workHostId,
            toolTitle = "Run gradle test",
            toolKind = ToolEntry.Kind.EXECUTE,
            permission = permission,
        ),
    )

    private fun sampleApprovalItem(
        key: String = "req:r1",
        workSessionId: String? = "sess-work-1",
        escalatedEntryId: String? = "entry-1",
    ): BotWorkApprovalItem = BotWorkApprovalItem(
        key = key,
        title = "Run gradle test",
        projectName = "android",
        hostName = "Studio Mac",
        targetHost = null,
        workSessionId = workSessionId,
        escalatedEntryId = escalatedEntryId,
    )

    @Test
    fun `isBotWorkHostRestricted identifies all permissions-respond request variants`() {
        val perm = PendingPermission(requestId = "p1", options = listOf(allowOption))
        val tool = ToolEntry(id = "t1", title = "Bash", permission = perm)

        assertTrue(ThreadRequest.Permission(tool, perm).isBotWorkHostRestricted)
        assertTrue(
            ThreadRequest.Questions(
                tool,
                perm,
                listOf(PendingQuestion(header = "Q", question = "Proceed?")),
            ).isBotWorkHostRestricted,
        )
        assertTrue(
            ThreadRequest.PlanApproval(
                tool,
                perm,
                PendingPermission.Plan(markdown = "# Plan"),
            ).isBotWorkHostRestricted,
        )
        assertTrue(
            ThreadRequest.Elicitation(
                tool,
                perm,
                PendingElicitation.Form(server = "mcp", message = "Fill", fields = emptyList()),
            ).isBotWorkHostRestricted,
        )
        // Bot 主对话内的升级卡片与代码交付不属于 workSession 直连受限权限
        assertFalse(sampleWorkRequest().isBotWorkHostRestricted)
        assertFalse(
            ThreadRequest.BotDelivery(
                BotDeliveryEntry(
                    id = "del-1",
                    botId = "bot-1",
                    requestId = "r1",
                    title = "Deliver",
                    projectName = "android",
                    delivery = BotDelivery(summary = "Ready", rule = null, reportedAt = 1.0),
                ),
            ).isBotWorkHostRestricted,
        )
    }

    @Test
    fun `resolveBotMainChatId picks the unarchived chat bound to mainSessionId before defaultChat fallback`() {
        val bot = sampleBot(
            mainSessionId = "sess-main-real",
            defaultChatId = "chat-other",
            chats = listOf(
                BotChat(id = "chat-archived", kind = BotChatKind.USER, sessionId = "sess-main-real", archived = true),
                BotChat(id = "chat-other", kind = BotChatKind.USER, sessionId = "sess-other"),
                BotChat(id = "chat-real", kind = BotChatKind.USER, sessionId = "sess-main-real"),
            ),
        )
        assertEquals("chat-real", resolveBotMainChatId(bot))
        assertEquals("chat-other", resolveBotMainChatId(bot.copy(mainSessionId = null)))
        assertEquals("main", resolveBotMainChatId(null))
    }

    @Test
    fun `filterDockWorkApprovals removes duplicates surfaced in main RequestDock and optimistically hidden answers`() {
        val item1 = sampleApprovalItem(key = "req:1", workSessionId = "w1", escalatedEntryId = "e1")
        val item2 = sampleApprovalItem(key = "req:2", workSessionId = "w2", escalatedEntryId = "e2")
        val req1 = sampleWorkRequest(entryId = "e1", workSessionId = "w1")
        val req2 = sampleWorkRequest(
            entryId = "e2",
            workSessionId = "w2",
            permission = PendingPermission(requestId = "perm-2", options = listOf(allowOption)),
        )

        // 主对话底部 RequestDock 已展示 req1 时，顶部停靠区只保留未覆盖的 item2
        val filteredInMain = filterDockWorkApprovals(
            waitingWorkApprovals = listOf(item1, item2),
            mainPendingRequests = listOf(req1),
            isViewingBotMainChat = true,
            replyInsteadMode = false,
        )
        assertEquals(listOf(item2), filteredInMain)

        // 当用户切到“改为回复”隐藏 RequestDock 或位于平行对话时，item1 保持可见
        assertEquals(
            listOf(item1, item2),
            filterDockWorkApprovals(
                waitingWorkApprovals = listOf(item1, item2),
                mainPendingRequests = listOf(req1),
                isViewingBotMainChat = true,
                replyInsteadMode = true,
            ),
        )
        assertEquals(
            listOf(item1, item2),
            filterDockWorkApprovals(
                waitingWorkApprovals = listOf(item1, item2),
                mainPendingRequests = listOf(req1),
                isViewingBotMainChat = false,
                replyInsteadMode = false,
            ),
        )

        // 本设备刚提交 req2 并进入乐观隐藏后，item2 立即收起不闪烁回刷新态
        val afterOptimisticAnswer = filterDockWorkApprovals(
            waitingWorkApprovals = listOf(item2),
            mainPendingRequests = emptyList(),
            isViewingBotMainChat = false,
            replyInsteadMode = false,
            escalatedMainRequests = listOf(req2),
            botMainAnswers = SessionAnswers(hidden = setOf(req2.answerKey)),
        )
        assertTrue(afterOptimisticAnswer.isEmpty())
    }

    @Test
    fun `resolveEscalatedWorkRequest matches by escalatedEntryId, workSessionId, or unambiguous single entry`() {
        val reqA = sampleWorkRequest(entryId = "eA", workSessionId = "wA")
        val reqB = sampleWorkRequest(entryId = "eB", workSessionId = "wB")

        assertEquals(
            reqB,
            resolveEscalatedWorkRequest(
                sampleApprovalItem(workSessionId = "wA", escalatedEntryId = "eB"),
                listOf(reqA, reqB),
                totalApprovalCount = 2,
            ),
        )
        assertEquals(
            reqA,
            resolveEscalatedWorkRequest(
                sampleApprovalItem(workSessionId = "wA", escalatedEntryId = null),
                listOf(reqA, reqB),
                totalApprovalCount = 2,
            ),
        )
        assertEquals(
            reqA,
            resolveEscalatedWorkRequest(
                sampleApprovalItem(workSessionId = null, escalatedEntryId = null),
                listOf(reqA),
                totalApprovalCount = 1,
            ),
        )
        assertNull(
            resolveEscalatedWorkRequest(
                sampleApprovalItem(workSessionId = "w-missing", escalatedEntryId = null),
                listOf(reqA, reqB),
                totalApprovalCount = 2,
            ),
        )
    }

    @Test
    fun `resolveBotWorkDockMode never falls back to work session and handles every state cleanly`() {
        val bot = sampleBot()
        val permReq = sampleWorkRequest(workHostId = "remote-host")
        val formReq = sampleWorkRequest(
            permission = PendingPermission(
                requestId = "perm-form",
                elicitation = PendingElicitation.Form(server = "gh", message = "Sign in", fields = emptyList()),
            ),
        )

        // 离线直接提示离线
        assertEquals(
            BotWorkDockMode.Offline,
            resolveBotWorkDockMode(
                isOnline = false,
                isViewingBotMainChat = true,
                bot = bot,
                matchedRequest = permReq,
                isLoading = false,
                fetchError = null,
            ),
        )

        // 无论本地还是跨机工作审批，只要拿到主对话升级请求即可原地直提
        assertEquals(
            BotWorkDockMode.DirectAnswer(permReq, "sess-main"),
            resolveBotWorkDockMode(
                isOnline = true,
                isViewingBotMainChat = false,
                bot = bot,
                matchedRequest = permReq,
                isLoading = false,
                fetchError = null,
            ),
        )

        // 平行对话里遇到表单类复杂请求，引导切换到 Bot 主对话（绝不踢回工作会话）
        assertEquals(
            BotWorkDockMode.SwitchToMainChat("chat-default"),
            resolveBotWorkDockMode(
                isOnline = true,
                isViewingBotMainChat = false,
                bot = bot,
                matchedRequest = formReq,
                isLoading = false,
                fetchError = null,
            ),
        )

        // 已在主对话里时，表单类请求也直接原地处理
        assertEquals(
            BotWorkDockMode.DirectAnswer(formReq, "sess-main"),
            resolveBotWorkDockMode(
                isOnline = true,
                isViewingBotMainChat = true,
                bot = bot,
                matchedRequest = formReq,
                isLoading = false,
                fetchError = null,
            ),
        )

        // 加载中保持 Loading，不渲染跳转按钮
        assertEquals(
            BotWorkDockMode.Loading,
            resolveBotWorkDockMode(
                isOnline = true,
                isViewingBotMainChat = true,
                bot = bot,
                matchedRequest = null,
                isLoading = true,
                fetchError = null,
            ),
        )

        // 已在主对话但尚未同步或拉取失败时提供原地刷新重试，绝不跳回工作会话
        assertEquals(
            BotWorkDockMode.RetryInMainChat("Network timeout"),
            resolveBotWorkDockMode(
                isOnline = true,
                isViewingBotMainChat = true,
                bot = bot,
                matchedRequest = null,
                isLoading = false,
                fetchError = "Network timeout",
            ),
        )

        // 位于平行对话且未同步到时，引导切往 Bot 主对话
        assertEquals(
            BotWorkDockMode.SwitchToMainChat("chat-default"),
            resolveBotWorkDockMode(
                isOnline = true,
                isViewingBotMainChat = false,
                bot = bot,
                matchedRequest = null,
                isLoading = false,
                fetchError = null,
            ),
        )
    }

    @Test
    fun `resolveBotWorkApprovalSubRequest maps entry permission payloads to native ThreadRequest subtypes`() {
        val baseEntry = BotWorkRequestEntry(id = "e1", workSessionId = "w1", toolTitle = "Bash")
        assertNull(resolveBotWorkApprovalSubRequest(baseEntry))

        val permSub = resolveBotWorkApprovalSubRequest(
            baseEntry.copy(permission = PendingPermission(requestId = "p1", options = listOf(allowOption))),
        )
        assertTrue(permSub is ThreadRequest.Permission)

        val qSub = resolveBotWorkApprovalSubRequest(
            baseEntry.copy(
                permission = PendingPermission(
                    requestId = "p2",
                    questions = listOf(PendingQuestion(header = "H", question = "Q")),
                ),
            ),
        )
        assertTrue(qSub is ThreadRequest.Questions)

        val planSub = resolveBotWorkApprovalSubRequest(
            baseEntry.copy(
                permission = PendingPermission(
                    requestId = "p3",
                    plan = PendingPermission.Plan(markdown = "# Step 1"),
                ),
            ),
        )
        assertTrue(planSub is ThreadRequest.PlanApproval)

        val formSub = resolveBotWorkApprovalSubRequest(
            baseEntry.copy(
                permission = PendingPermission(
                    requestId = "p4",
                    elicitation = PendingElicitation.Form(server = "mcp", message = "Input", fields = emptyList()),
                ),
            ),
        )
        assertTrue(formSub is ThreadRequest.Elicitation)
    }

    @Test
    fun `resolveBotWorkMainAnswerSession routes restricted bot_work requests to homeHost mainSessionId`() {
        val perm = PendingPermission(requestId = "p1", options = listOf(allowOption))
        val restrictedReq = ThreadRequest.Permission(ToolEntry(id = "t1", title = "Bash", permission = perm), perm)
        val bot = sampleBot(mainSessionId = "sess-main-home")
        val needBot = NeedBot(hostId = "home-1", botId = "bot-1", bot = bot, name = "Ops Fox")

        assertEquals(
            "home-1" to "sess-main-home",
            resolveBotWorkMainAnswerSession(isBotWorkSession = true, request = restrictedReq, needBot = needBot),
        )
        assertNull(
            resolveBotWorkMainAnswerSession(isBotWorkSession = false, request = restrictedReq, needBot = needBot),
        )
        assertNull(
            resolveBotWorkMainAnswerSession(
                isBotWorkSession = true,
                request = restrictedReq,
                needBot = needBot.copy(bot = bot.copy(mainSessionId = null)),
            ),
        )
    }
}
