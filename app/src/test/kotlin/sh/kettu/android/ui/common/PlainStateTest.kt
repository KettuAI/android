package sh.kettu.android.ui.common

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Unfolding a phone draws its pages in another tree, where every `remember` starts over. What the
 * user picked, typed or is being asked has to be kept with the page ([rememberKeptState] and its
 * kin), so these pages and shared parts may only remember plainly what is named here: what is read
 * again from the computer, measured, or part of a movement.
 */
class PlainStateTest {
    private val plain = mapOf(
        // Read from the computer again, and how that went.
        "ProjectFolderBrowserSheet.kt" to "homePath drives supportsDrives completion listedDrives loading loadError requestSeq",
        "ProjectRemovalDialog.kt" to "stopping ready",
        "ProjectPages.kt" to "gitStatus openedSwipeKey nowMs switcherEverOpened moreMenuEverOpened menuEverOpened loadError attempt",
        "SearchScreen.kt" to "searches opened artifacts routines said asking noSearch",
        "HomeSessionActions.kt" to "work",
        "HomeScreen.kt" to "nowMs height",
        "HomeRows.kt" to "chatsMiddle row",
        "ComputerDrawer.kt" to "now",
        // Closed by a touch anywhere, as a scroll would.
        "ArchivedSessionsScreen.kt" to "openedSwipeKey",
        "BotAvatarPickerSheet.kt" to "lastZoomHapticTick",
        // Drawing and movement.
        "KettuPopMenu.kt" to "shown moved aside",
        "SwipeRevealRow.kt" to "rowWidth thresholdCrossedSide dragged",
        "KettuDrawer.kt" to "present last",
        "KettuControls.kt" to "pressed dragging pressedCount initialized lastTrackWidthPx lastCount pulled actionTriggered field lifecycleStarted",
        "ProjectIconComponents.kt" to "decodedBitmap",
        "RowDustOverlay.kt" to "frameTick",
        "ScreenCornerInsets.kt" to "cornerRadiusPx",
        "PlainTextField.kt" to "field",
        "KeptState.kt" to "times",
        "LockAwareWindows.kt" to "opened",
    )

    /** Pages of later phases, kept when their phase comes. */
    private val later = setOf("MarkdownAndRichViews.kt", "ThreadRefViews.kt", "ThreadRefs.kt", "HostFolderBrowserSheet.kt")

    @Test
    fun `the pages keep what the user picked, typed or is asked`() {
        val ui = File("src/main/kotlin/sh/kettu/android/ui")
        val files = listOf("home", "projects", "search", "newsession", "common").flatMap { File(ui, it).listFiles().orEmpty().toList() } +
            listOf("bots/NewBotScreen.kt", "bots/BotAvatarPickerSheet.kt", "hosts/ArchivedSessionsScreen.kt", "main/ComputerDrawer.kt", "main/TabTopBar.kt")
                .map { File(ui, it) }
        val state = Regex("""va[lr] (\w+)(?:: [^=\n]+)? (?:by|=) remember(?:Saveable)?(?:\([^{\n]*\))?\s*\{\s*(?:mutable\w+|TextFieldState|Random)\b""")
        val found = files.filter { it.extension == "kt" && it.name !in later }.flatMap { file ->
            val allowed = plain[file.name].orEmpty().split(' ')
            state.findAll(file.readText()).map { it.groupValues[1] }.filter { it !in allowed }.map { "${file.name}: $it" }
        }
        assertEquals(emptyList<String>(), found)
    }
}
