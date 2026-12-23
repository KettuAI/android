package sh.kettu.android.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput

/** The row whose swipe buttons show. The app has one at most, and a touch anywhere else closes it. */
internal object OpenSwipe {
    class Row(val bounds: () -> Rect?, val close: () -> Unit)

    private var row: Row? = null

    /** The touch under way closed a row, and does nothing else in the list. */
    var closing = false
        private set

    fun opened(next: Row) {
        row = next
    }

    fun gone(old: Row) {
        if (row === old) row = null
    }

    fun touched(x: Float, y: Float) {
        closing = false
        val open = row ?: return
        if (open.bounds()?.let { x >= it.left && x < it.right && y >= it.top && y < it.bottom } == true) return
        row = null
        closing = true
        open.close()
    }
}

/**
 * Where the window was touched last. A question that comes up over a list has no control of its own
 * to hang from in a split layout, so it hangs from what was tapped or held for it.
 */
internal object LastTouch {
    private var at = Offset.Zero

    fun moved(to: Offset) {
        at = to
    }

    fun anchor(): PopAnchor = PopAnchor().apply {
        bounds = Rect(at, at)
        placed = true
    }
}

/** On the root of the window: a touch outside the open row closes it, and goes on to what it hit. */
internal fun Modifier.closesOpenSwipe(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        LastTouch.moved(down.position)
        OpenSwipe.touched(down.position.x, down.position.y)
    }
}

/** On a list with rows that swipe: the tap that closes one of them opens nothing. */
internal fun Modifier.keepsClosingTap(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!OpenSwipe.closing) return@awaitEachGesture
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { if (it.changedToUp()) it.consume() }
        } while (event.changes.any { it.pressed })
    }
}
