package sh.kettu.android.ui.common

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.home.RowPress
import sh.kettu.android.ui.home.rowPress

class OpenSwipeTest {
    @Test
    fun `a touch outside the open row closes it, once`() {
        var closed = 0
        OpenSwipe.opened(OpenSwipe.Row({ Rect(0f, 100f, 400f, 150f) }, { closed++ }))
        OpenSwipe.touched(200f, 120f)
        assertEquals(0, closed)
        assertFalse(OpenSwipe.closing)
        OpenSwipe.touched(200f, 160f)
        assertEquals(1, closed)
        assertTrue(OpenSwipe.closing)
        // The next touch opens rows again.
        OpenSwipe.touched(200f, 160f)
        assertEquals(1, closed)
        assertFalse(OpenSwipe.closing)
    }

    @Test
    fun `a row that went does not close the one opened after it`() {
        var closed = 0
        val old = OpenSwipe.Row({ null }, {})
        OpenSwipe.opened(old)
        OpenSwipe.opened(OpenSwipe.Row({ null }, { closed++ }))
        OpenSwipe.gone(old)
        OpenSwipe.touched(0f, 0f)
        assertEquals(1, closed)
    }

    @Test
    fun `the touch that puts the buttons away does not open the row it hit`() {
        assertEquals(RowPress.Tapped, rowPress(pressed = false, taken = false, moved = 0f, slop = 8f))
        assertEquals(RowPress.GivenUp, rowPress(pressed = false, taken = true, moved = 0f, slop = 8f))
        assertEquals(RowPress.GivenUp, rowPress(pressed = true, taken = false, moved = 9f, slop = 8f))
        assertEquals(RowPress.Down, rowPress(pressed = true, taken = false, moved = 3f, slop = 8f))
    }

    @Test
    fun `a question over a list hangs from what was touched`() {
        LastTouch.moved(Offset(120f, 300f))
        val anchor = LastTouch.anchor()
        LastTouch.moved(Offset(5f, 5f))
        assertTrue(anchor.placed)
        assertEquals(Rect(120f, 300f, 120f, 300f), anchor.bounds)
    }
}
