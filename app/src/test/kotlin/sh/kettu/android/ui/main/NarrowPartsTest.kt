package sh.kettu.android.ui.main

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NarrowPartsTest {
    @Test
    fun `the computer button gives up its name, then its arrow, and stays round`() {
        assertEquals(ComputerRoom.Name, computerRoom(120.dp))
        assertEquals(ComputerRoom.Arrow, computerRoom(90.dp))
        assertEquals(ComputerRoom.Mark, computerRoom(44.dp))
        // The same width holds less at 1.6 times the font size.
        assertEquals(ComputerRoom.Mark, computerRoom(120.dp / 1.6f))
    }

    @Test
    fun `a line that is too short cuts its longer part`() {
        // "Online" beside "86% · 5h 10m left".
        assertEquals(60 to 140, shareLine(60, 300, 200))
        // "Official relay · Tokyo · 2 running" beside "86%".
        assertEquals(150 to 50, shareLine(300, 50, 200))
        assertEquals(100 to 100, shareLine(300, 280, 200))
        assertEquals(60 to 100, shareLine(60, 100, 200))
        assertEquals(60 to 0, shareLine(60, 0, 200))
    }
}
