package sh.kettu.android.ui.marketplace

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.client.FixtureChannel
import sh.kettu.kit.client.HostClient
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.model.MarketServer
import sh.kettu.kit.model.McpSpec
import sh.kettu.kit.model.McpTerminalRow

/**
 * 验证单服务“同时用于终端”开关逻辑（D5）与远程主机浏览器 OAuth 登录辅助逻辑。
 */
class McpTerminalOAuthLogicTest {

    private lateinit var prevLocale: String

    @BeforeEach
    fun setUp() {
        prevLocale = KettuStrings.currentLocale
        KettuStrings.currentLocale = "en"
    }

    @AfterEach
    fun tearDown() {
        KettuStrings.currentLocale = prevLocale
    }

    private fun sampleServer(terminal: Boolean? = null): MarketServer = MarketServer(
        id = "srv-linear",
        name = "linear",
        title = "Linear",
        source = "registry",
        spec = McpSpec(buildJsonObject {
            put("type", "http")
            put("url", "https://mcp.linear.app/mcp")
            put("oauth", buildJsonObject { put("flow", "browser") })
        }),
        terminal = terminal,
        rest = mapOf("futureExtra" to JsonPrimitive("preserved")),
    )

    @Test
    fun `单服务终端开关状态严格按 hasTerminalTakeover 与 server_terminal 计算`() {
        val rowsActive = listOf(
            McpTerminalRow(target = "claude-code", file = "~/.claude.json", on = true, changed = 0),
            McpTerminalRow(target = "codex", file = "~/.codex/config.toml", on = true, changed = 1),
            McpTerminalRow(target = "app:cursor", file = "~/.cursor/mcp.json", on = false, changed = 0),
        )
        val agentNames = mapOf("claude-code" to "Claude Code", "codex" to "Codex")

        // terminal = null（默认跟随）或 true 且存在已接管终端 -> 开关为开
        val stateDefault = computeMcpServerTerminalState(sampleServer(null), rowsActive, agentNames)
        assertTrue(stateDefault.hasTerminalTakeover)
        assertTrue(stateDefault.checked)
        assertEquals(listOf("Claude Code", "Codex"), stateDefault.activeTerminalNames)
        assertEquals(1, stateDefault.driftedRows.size)

        val stateTrue = computeMcpServerTerminalState(sampleServer(true), rowsActive, agentNames)
        assertTrue(stateTrue.checked)

        // terminal = false 仅排除此服务 -> 开关为关，但 hasTerminalTakeover 仍为 true
        val stateFalse = computeMcpServerTerminalState(sampleServer(false), rowsActive, agentNames)
        assertTrue(stateFalse.hasTerminalTakeover)
        assertFalse(stateFalse.checked)

        // 所有终端接管均关闭 -> hasTerminalTakeover 为 false，开关必为关
        val rowsOff = rowsActive.map { it.copy(on = false) }
        val stateNoTakeover = computeMcpServerTerminalState(sampleServer(true), rowsOff, agentNames)
        assertFalse(stateNoTakeover.hasTerminalTakeover)
        assertFalse(stateNoTakeover.checked)
        assertTrue(stateNoTakeover.activeTerminalNames.isEmpty())
    }

    @Test
    fun `切换单服务终端开关仅更新当前服务或引导打开接管管理页`() {
        val srvDefault = sampleServer(null)
        val srvExcluded = sampleServer(false)

        // 存在终端接管时：关闭开关仅写入该服务 terminal = false，并保留 rest 字段
        val disableAction = decideMcpServerTerminalToggle(
            server = srvDefault,
            hasTerminalTakeover = true,
            desiredChecked = false,
        ) as McpTerminalToggleAction.UpdateServerTerminal
        assertEquals(false, disableAction.updatedServer.terminal)
        assertEquals(JsonPrimitive("preserved"), disableAction.updatedServer.rest["futureExtra"])

        // 存在终端接管时：重新打开写入 terminal = true
        val enableAction = decideMcpServerTerminalToggle(
            server = srvExcluded,
            hasTerminalTakeover = true,
            desiredChecked = true,
        ) as McpTerminalToggleAction.UpdateServerTerminal
        assertEquals(true, enableAction.updatedServer.terminal)

        // 尚无终端接管时打开开关：若 server.terminal 为 false 则先恢复为 true 再打开接管弹窗
        val setupFromExcluded = decideMcpServerTerminalToggle(
            server = srvExcluded,
            hasTerminalTakeover = false,
            desiredChecked = true,
        ) as McpTerminalToggleAction.OpenTakeoverSetup
        assertEquals(true, setupFromExcluded.serverToEnable?.terminal)

        // 尚无终端接管时打开开关：若 server.terminal 不为 false，直接打开接管弹窗无需多写配置
        val setupFromDefault = decideMcpServerTerminalToggle(
            server = srvDefault,
            hasTerminalTakeover = false,
            desiredChecked = true,
        ) as McpTerminalToggleAction.OpenTakeoverSetup
        assertNull(setupFromDefault.serverToEnable)

        // 尚无终端接管时尝试关闭：NoOp
        assertEquals(
            McpTerminalToggleAction.NoOp,
            decideMcpServerTerminalToggle(srvDefault, hasTerminalTakeover = false, desiredChecked = false),
        )
    }

    @Test
    fun `终端开关副标题与名称列表在中英文下准确本地化`() {
        val rows = listOf(
            McpTerminalRow(target = "claude-code", file = "~/.claude.json", on = true),
            McpTerminalRow(target = "codex", file = "~/.codex/config.toml", on = true),
        )
        val names = mapOf("claude-code" to "Claude Code", "codex" to "Codex")
        val activeState = computeMcpServerTerminalState(sampleServer(), rows, names)
        val inactiveState = computeMcpServerTerminalState(sampleServer(), rows.map { it.copy(on = false) }, names)

        KettuStrings.currentLocale = "en"
        assertEquals(
            "Claude Code and Codex use Kettu's copy when you run them yourself on Studio",
            formatTerminalSwitchSubtitle(activeState, "Studio", isChinese = false),
        )
        assertEquals(
            "Turn on to choose which terminal apps sync with Kettu",
            formatTerminalSwitchSubtitle(inactiveState, "Studio", isChinese = false),
        )
        assertEquals("Claude Code, Codex, and Cursor", formatTerminalNameList(listOf("Claude Code", "Codex", "Cursor"), false))

        KettuStrings.currentLocale = "zh-CN"
        assertEquals(
            "当你在 Studio 自行运行时，Claude Code 和 Codex 会复用 Kettu 管理的这份配置",
            formatTerminalSwitchSubtitle(activeState, "Studio", isChinese = true),
        )
        assertEquals(
            "开启后可选择要与 Kettu 同步的终端应用",
            formatTerminalSwitchSubtitle(inactiveState, "Studio", isChinese = true),
        )
        assertEquals("Claude Code、Codex 和 Cursor", formatTerminalNameList(listOf("Claude Code", "Codex", "Cursor"), true))
    }

    @Test
    fun `准确识别旧主机拒绝 terminal 字段的错误并生成双语提示`() {
        assertTrue(
            isUnsupportedServerTerminalError(
                HostRpcException("invalid_params", """Unknown setting "marketplace.mcpEdit.put[0].terminal""""),
            ),
        )
        assertTrue(
            isUnsupportedServerTerminalError(
                HostRpcException("invalid_params", """Unknown setting "marketplace.mcp[0].terminal""""),
            ),
        )
        assertFalse(
            isUnsupportedServerTerminalError(
                HostRpcException("internal", "Disk full"),
            ),
        )

        KettuStrings.currentLocale = "en"
        assertTrue(formatUnsupportedServerTerminalMessage("MacBook").contains("MacBook"))
        KettuStrings.currentLocale = "zh-CN"
        assertTrue(formatUnsupportedServerTerminalMessage("MacBook").contains("MacBook"))
    }

    @Test
    fun `OAuth 展示域名提取优先使用授权地址并去 www`() {
        assertEquals(
            "linear.app",
            extractOAuthDisplayDomain(
                authUrl = "https://www.linear.app/oauth/authorize?client_id=1",
                website = "https://linear.app",
                serverUrl = "https://mcp.linear.app/mcp",
                fallback = "Linear",
            ),
        )
        assertEquals(
            "mcp.linear.app",
            extractOAuthDisplayDomain(
                authUrl = null,
                website = null,
                serverUrl = "https://mcp.linear.app/mcp",
                fallback = "Linear",
            ),
        )
        assertEquals(
            "Linear",
            extractOAuthDisplayDomain(authUrl = "", website = null, serverUrl = null, fallback = "Linear"),
        )
    }

    @Test
    fun `executeMarketOpenConnect 正确处理重新打开、无头降级、旧主机和失效登录`() = runTest {
        val channel = FixtureChannel().handle("market.openConnect") { params ->
            when (params["loginId"]?.toString()?.trim('"')) {
                "ok-id" -> buildJsonObject { put("opened", true) }
                "headless-id" -> buildJsonObject { put("opened", false) }
                "legacy-id" -> throw HostRpcException("unknown_method", "Unknown method market.openConnect")
                "expired-id" -> throw HostRpcException("not_found", "Login no longer active")
                else -> throw HostRpcException("internal", "Browser launch crashed")
            }
        }
        val client = HostClient(channel)

        assertEquals(ReopenBrowserOutcome.Reopened, executeMarketOpenConnect(client, "ok-id"))
        assertEquals(ReopenBrowserOutcome.FallbackToCopyLink, executeMarketOpenConnect(client, "headless-id"))
        assertEquals(ReopenBrowserOutcome.FallbackToCopyLink, executeMarketOpenConnect(client, "legacy-id"))
        assertEquals(ReopenBrowserOutcome.LoginNotFound, executeMarketOpenConnect(client, "expired-id"))
        val failed = executeMarketOpenConnect(client, "other-id") as ReopenBrowserOutcome.Failed
        assertEquals("Browser launch crashed", failed.message)
    }
}
