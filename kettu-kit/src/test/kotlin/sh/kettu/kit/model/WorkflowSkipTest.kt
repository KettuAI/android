package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

/**
 * Which steps the user can leave out of a workflow. The host, the desktop and the phones share this
 * rule and this table of cases, so a change to one of them is made in all.
 */
class WorkflowSkipTest {
    /** A step and where its outcomes lead: steps, `end:done` or `end:dropped`. */
    private class Step(val id: String, vararg val to: List<String>, val by: StepBy = StepBy.AGENT)

    private class Ask(val skipped: List<String>, val step: String, val can: Boolean)

    private class Case(val why: String, val steps: List<Step>, val asks: List<Ask>)

    private fun to(vararg ids: String) = ids.toList()

    private val cases = listOf(
        Case(
            why = "steps in a row, until one is left",
            steps = listOf(
                Step("plan", to("build")),
                Step("build", to("ship")),
                Step("ship", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "plan", true),
                Ask(emptyList(), "build", true),
                Ask(emptyList(), "ship", true),
                Ask(listOf("plan"), "build", true),
                Ask(listOf("plan", "build"), "ship", false),
                Ask(listOf("ship", "plan"), "build", false),
                Ask(listOf("build"), "build", true),
                Ask(emptyList(), "nowhere", false),
            ),
        ),
        Case(
            why = "an arrow back and one that gives the task up are no way forward",
            steps = listOf(
                Step("build", to("check")),
                Step("check", to("ship"), to("build"), to("check"), to("end:dropped")),
                Step("ship", to("end:done"), to("build")),
                Step("never", to("build"), to("end:dropped")),
            ),
            asks = listOf(
                Ask(emptyList(), "check", true),
                Ask(emptyList(), "ship", true),
                Ask(emptyList(), "never", false),
            ),
        ),
        Case(
            why = "outcomes that lead to different places leave the choice to the user",
            steps = listOf(
                Step("triage", to("fix"), to("ask")),
                Step("fix", to("ship"), to("ship")),
                Step("ask", to("ship"), to("end:done")),
                Step("plan", to("ship"), to("ship", "tell")),
                Step("ship", to("end:done"), to("end:done")),
                Step("tell", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "triage", false),
                Ask(emptyList(), "fix", true),
                Ask(emptyList(), "ask", false),
                Ask(emptyList(), "plan", false),
                Ask(emptyList(), "ship", true),
            ),
        ),
        Case(
            why = "a step that splits, the branches, and the one that brings them together",
            steps = listOf(
                Step("split", to("front", "back")),
                Step("front", to("join")),
                Step("back", to("join")),
                Step("join", to("ship"), to("split")),
                Step("ship", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "split", true),
                Ask(listOf("split"), "front", true),
                Ask(listOf("split", "front"), "back", true),
                Ask(listOf("split", "front", "back"), "join", true),
                Ask(listOf("split", "front", "back", "join"), "ship", false),
            ),
        ),
        Case(
            why = "a step that brings branches together and splits again has to merge them",
            steps = listOf(
                Step("split", to("a", "b")),
                Step("a", to("join")),
                Step("b", to("join")),
                Step("join", to("c", "d")),
                Step("c", to("end:done")),
                Step("d", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "join", false),
                Ask(listOf("a", "b"), "join", false),
                Ask(emptyList(), "a", true),
            ),
        ),
        Case(
            why = "so has one of two steps in a row that do so together, whichever is asked about last",
            steps = listOf(
                Step("split", to("a", "b")),
                Step("a", to("join")),
                Step("b", to("join")),
                Step("join", to("tidy")),
                Step("tidy", to("again")),
                Step("again", to("c", "d"), to("join")),
                Step("c", to("end:done")),
                Step("d", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "join", true),
                Ask(emptyList(), "again", true),
                Ask(listOf("join"), "again", true),
                Ask(listOf("again"), "join", true),
                Ask(listOf("join", "tidy"), "again", false),
                Ask(listOf("join", "again"), "tidy", false),
                Ask(listOf("tidy", "again"), "join", false),
            ),
        ),
        Case(
            why = "the user merges nothing, so a step of theirs in between does not help",
            steps = listOf(
                Step("split", to("a", "b")),
                Step("a", to("join")),
                Step("b", to("join")),
                Step("join", to("again"), by = StepBy.YOU),
                Step("again", to("c", "d")),
                Step("c", to("end:done")),
                Step("d", to("end:done")),
            ),
            asks = listOf(
                Ask(emptyList(), "again", false),
                Ask(emptyList(), "join", true),
            ),
        ),
    )

    private fun workflowOf(steps: List<Step>) = Workflow(
        name = "Flow",
        steps = steps.map { step ->
            WorkflowStep(
                id = step.id,
                name = step.id,
                by = step.by,
                outcomes = step.to.mapIndexed { at, ids ->
                    val end = when (ids.first()) {
                        "end:done" -> TaskEnd.DONE
                        "end:dropped" -> TaskEnd.DROPPED
                        else -> null
                    }
                    WorkflowOutcome(name = "Outcome ${at + 1}", to = if (end == null) ids else emptyList(), end = end)
                },
            )
        },
    )

    @TestFactory
    fun `which steps can be left out`(): List<DynamicTest> = cases.flatMap { case ->
        val workflow = workflowOf(case.steps)
        case.asks.map { ask ->
            DynamicTest.dynamicTest("${case.why}: with ${ask.skipped} skipped, ${ask.step} -> ${ask.can}") {
                assertEquals(ask.can, workflow.canSkipStep(ask.step, ask.skipped))
            }
        }
    }

    @Test
    fun `a step left out goes on to the next one that is not`() {
        val workflow = workflowOf(cases.first().steps)
        assertEquals("build", workflow.stepAfterSkipping("plan"))
        assertEquals("ship", workflow.stepAfterSkipping("plan", listOf("build")))
        assertNull(workflow.stepAfterSkipping("ship"))
    }
}
