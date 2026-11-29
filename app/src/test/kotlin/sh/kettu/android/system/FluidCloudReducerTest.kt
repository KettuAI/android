package sh.kettu.android.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.theme.AgentMarkArt
import sh.kettu.android.theme.normalizeHarnessMarkId
import sh.kettu.kit.model.LastTurn
import sh.kettu.kit.model.PlanItem
import sh.kettu.kit.model.PlanProgress
import sh.kettu.kit.model.SessionStatus
import sh.kettu.kit.model.SessionSummary

class FluidCloudReducerTest {

    private fun makeSession(
        id: String = "s1",
        status: SessionStatus = SessionStatus.RUNNING,
        permissionCount: Int = 0,
        turnStartedAt: Double? = 1_000.0,
        plan: PlanProgress? = null,
        lastTurn: LastTurn? = null,
    ): HostSessionRef = HostSessionRef(
        hostId = "h1",
        hostName = "hina-SER",
        session = SessionSummary(
            id = id,
            agentId = "antigravity",
            projectPath = "/work/demo",
            title = "流体云开发",
            status = status,
            permissionCount = permissionCount,
            updatedAt = 2_000.0,
            plan = plan,
            turnStartedAt = turnStartedAt,
            lastTurn = lastTurn,
        ),
    )

    @Test
    fun stripsMarkdownIntoCleanSingleLineSummary() {
        val raw = """
            ### ✅ 已完成改动
            ```kotlin
            val ignored = 42
            ```
            - 接入 **sessions.outline** 与 [sessions.outputs](https://kettu.sh)
            > 支持 `ColorOS 17` 流体云卡片摘要
        """.trimIndent()

        val cleaned = FluidCloudMarkdown.stripMarkdownSummary(raw)
        assertEquals("✅ 已完成改动 接入 sessions.outline 与 sessions.outputs 支持 ColorOS 17 流体云卡片摘要", cleaned)
    }

    @Test
    fun enforcesTurnIsolationForLiveReplyAndShowsFinalSummaryOnDone() {
        val reducer = FluidCloudReducer()
        val key = "h1:s1"

        // Turn 1 finished with an old reply; now Turn 2 starts (turnStartedAt = 2000) with stale digest from turn 1000.
        val staleDigest = mapOf(
            key to FluidSessionDigest(
                latestPrompt = "帮我加上流体云摘要",
                latestReply = "上一轮的旧回复不应泄露",
                lastTurnMs = 12_500L,
                replyUpdatedForTurn = 1_000L,
            ),
        )
        val runningSnap = reducer.reduce(
            allSessions = listOf(makeSession(status = SessionStatus.RUNNING, turnStartedAt = 2_000.0)),
            digestsByKey = staleDigest,
            zh = true,
            nowMs = 5_000L,
        )
        assertNotNull(runningSnap)
        assertEquals(FluidCloudReducer.Kind.RUNNING, runningSnap!!.kind)
        assertEquals("帮我加上流体云摘要", runningSnap.userPrompt)
        assertNull(runningSnap.replySummary, "Stale reply from prior turn must not leak during RUNNING")

        // Turn 2 finishes and new reply arrives.
        val doneDigest = mapOf(
            key to FluidSessionDigest(
                latestPrompt = "帮我加上流体云摘要",
                latestReply = "已完整落地提问与回复摘要",
                lastTurnMs = 18_400L,
                replyUpdatedForTurn = 2_000L,
            ),
        )
        val doneSnap = reducer.reduce(
            allSessions = listOf(makeSession(status = SessionStatus.READY, turnStartedAt = null)),
            digestsByKey = doneDigest,
            zh = true,
            nowMs = 20_000L,
        )
        assertNotNull(doneSnap)
        assertEquals(FluidCloudReducer.Kind.DONE, doneSnap!!.kind)
        assertEquals("已完整落地提问与回复摘要", doneSnap.replySummary)
        assertEquals(18_400L, doneSnap.lastTurnMs)
        assertTrue(doneSnap.subtitle.startsWith("答: 已完整落地提问与回复摘要"))
    }

    @Test
    fun suppressesCompletedTodosOnSubsequentTurnAfterSingleCelebration() {
        val reducer = FluidCloudReducer()
        val key = "h1:s1"
        val incompletePlan = PlanProgress(
            done = 1,
            total = 2,
            current = PlanProgress.Step(index = 1, text = "编写测试"),
        )
        val completedPlan = PlanProgress(
            done = 2,
            total = 2,
        )
        val completedTodos = listOf(
            PlanItem("实现功能", status = PlanItem.Status.COMPLETED),
            PlanItem("编写测试", status = PlanItem.Status.COMPLETED),
        )

        // 1. Running with incomplete plan -> plan visible.
        val snap1 = reducer.reduce(
            allSessions = listOf(makeSession(status = SessionStatus.RUNNING, turnStartedAt = 1_000.0, plan = incompletePlan)),
            zh = true,
            nowMs = 2_000L,
        )
        assertEquals(1, snap1?.progressDone)
        assertEquals(2, snap1?.progressTotal)

        // 2. Finishes with 2/2 -> celebrated once on DONE.
        val snap2 = reducer.reduce(
            allSessions = listOf(makeSession(status = SessionStatus.READY, turnStartedAt = null, plan = completedPlan)),
            digestsByKey = mapOf(key to FluidSessionDigest(todoItems = completedTodos)),
            zh = true,
            nowMs = 3_000L,
        )
        assertEquals(FluidCloudReducer.Kind.DONE, snap2?.kind)
        assertEquals(2, snap2?.progressDone)
        assertEquals(2, snap2?.progressTotal)
        assertEquals(2, snap2?.todoItems?.size)

        // 3. Subsequent turn starts while Kettu still retains the old 2/2 plan -> suppressed!
        val snap3 = reducer.reduce(
            allSessions = listOf(makeSession(status = SessionStatus.RUNNING, turnStartedAt = 5_000.0, plan = completedPlan)),
            digestsByKey = mapOf(key to FluidSessionDigest(todoItems = completedTodos)),
            zh = true,
            nowMs = 6_000L,
        )
        assertEquals(FluidCloudReducer.Kind.RUNNING, snap3?.kind)
        assertNull(snap3?.progressDone)
        assertNull(snap3?.progressTotal)
        assertTrue(snap3?.todoItems.isNullOrEmpty())
    }

    @Test
    fun resolvesOfficialBundledHarnessMarksForCommonAgentIds() {
        val pairs = listOf(
            "antigravity" to "antigravity",
            "claude" to "claude-code",
            "claude-code~work" to "claude-code",
            "codex" to "codex",
            "gemini-cli" to "gemini",
            "opencode" to "opencode",
            "deepseek-harness" to "deepseek",
            "kimi-code" to "kimi",
            "pi" to "pi",
        )
        for ((input, expectedKey) in pairs) {
            val normalized = normalizeHarnessMarkId(input)
            assertEquals(expectedKey, normalized)
            assertNotNull(AgentMarkArt.of(normalized), "Expected official AgentMarkArt for $input -> $normalized")
        }
    }
}
