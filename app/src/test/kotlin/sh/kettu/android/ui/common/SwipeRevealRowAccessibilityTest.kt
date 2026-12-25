package sh.kettu.android.ui.common

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.theme.KettuIcon
import java.io.File

class SwipeRevealRowAccessibilityTest {

    @Test
    fun `buildSwipeAccessibilityActions mirrors leading then trailing labels and order and returns empty when none`() {
        assertTrue(
            buildSwipeAccessibilityActions(
                leadingActions = emptyList(),
                trailingActions = emptyList(),
                onInvoke = {},
            ).isEmpty(),
        )

        val log = mutableListOf<String>()
        val pin = SwipeRowAction(
            icon = KettuIcon.Pin,
            label = "Pin",
            backgroundColor = Color.Blue,
            onClick = { log += "pin" },
        )
        val markRead = SwipeRowAction(
            icon = KettuIcon.CheckDouble,
            label = "Mark as read",
            backgroundColor = Color.Green,
            onClick = { log += "read" },
        )
        val archive = SwipeRowAction(
            icon = KettuIcon.Archive,
            label = "Archive",
            backgroundColor = Color.Gray,
            onClick = { log += "archive" },
        )
        val delete = SwipeRowAction(
            icon = KettuIcon.Trash,
            label = "Delete",
            backgroundColor = Color.Red,
            onClick = { log += "delete" },
        )

        val actions = buildSwipeAccessibilityActions(
            leadingActions = listOf(pin, markRead),
            trailingActions = listOf(archive, delete),
            onInvoke = { action ->
                log += "close"
                action.onClick()
            },
        )

        assertEquals(listOf("Pin", "Mark as read", "Archive", "Delete"), actions.map { it.label })

        // Invoking each accessibility action routes through the shared onInvoke callback and returns true.
        assertTrue(actions[0].action())
        assertTrue(actions[3].action())
        assertEquals(listOf("close", "pin", "close", "delete"), log)
    }

    @Test
    fun `buildSwipeAccessibilityActions handles trailing-only and skips blank labels`() {
        val invoked = mutableListOf<String>()
        val blank = SwipeRowAction(
            icon = KettuIcon.Archive,
            label = "   ",
            backgroundColor = Color.Gray,
            onClick = { invoked += "blank" },
        )
        val dismiss = SwipeRowAction(
            icon = KettuIcon.Archive,
            label = "Dismiss",
            backgroundColor = Color.Blue,
            onClick = { invoked += "dismiss-with-undo" },
        )

        val actions = buildSwipeAccessibilityActions(
            leadingActions = emptyList(),
            trailingActions = listOf(blank, dismiss),
            onInvoke = { it.onClick() },
        )

        assertEquals(listOf("Dismiss"), actions.map { it.label })
        assertTrue(actions.single().action())
        assertEquals(listOf("dismiss-with-undo"), invoked)
    }

    @Test
    fun `SwipeRevealRow attaches customActions on the foreground row only when actions exist and hides buttons when idle`() {
        val sourceFile = locateSourceFile("app/src/main/kotlin/sh/kettu/android/ui/common/SwipeRevealRow.kt")
        val source = sourceFile.readText(Charsets.UTF_8)
        val start = source.indexOf("fun SwipeRevealRow(")
        assertTrue(start >= 0, "Could not find SwipeRevealRow definition")
        val end = source.indexOf("@Composable\nprivate fun SwipeActionButton(", startIndex = start)
            .takeIf { it > start } ?: source.length
        val fnSource = source.substring(start, end)

        // Empty-actions fast path must not attach customActions semantics.
        val fastPathEnd = fnSource.indexOf("return", startIndex = fnSource.indexOf("leadingActions.isEmpty()"))
        assertTrue(fastPathEnd > 0, "Expected early return when both action lists are empty")
        val fastPath = fnSource.substring(0, fastPathEnd)
        assertTrue(
            !fastPath.contains("customActions"),
            "SwipeRevealRow must not add customActions when there are no swipe actions",
        )

        // Idle buttons must stay uncomposed until dragged so screen readers do not see duplicate actions.
        assertTrue(
            fnSource.contains("if (leadingActions.isNotEmpty() && showLeading)"),
            "Leading swipe buttons must only compose when dragged open",
        )
        assertTrue(
            fnSource.contains("if (trailingActions.isNotEmpty() && showTrailing)"),
            "Trailing swipe buttons must only compose when dragged open",
        )

        // Foreground row must expose customActions via the same invokeAction path only when non-empty.
        assertTrue(
            fnSource.contains("if (accessibilityActions.isNotEmpty())") &&
                fnSource.contains("Modifier.semantics { customActions = accessibilityActions }"),
            "SwipeRevealRow foreground row must expose swipe actions via semantics customActions only when non-empty",
        )
        assertTrue(
            fnSource.contains("onInvoke = invokeAction") &&
                fnSource.contains("onClick = { invokeAction(action) }"),
            "SwipeRevealRow buttons and customActions must share the same invokeAction execution path",
        )
    }

    private fun locateSourceFile(relativeFromRepoRoot: String): File {
        val direct = File(relativeFromRepoRoot)
        if (direct.exists()) return direct
        val fromAppModule = File("..", relativeFromRepoRoot)
        if (fromAppModule.exists()) return fromAppModule
        error("Could not locate $relativeFromRepoRoot from ${File(".").absolutePath}")
    }
}
