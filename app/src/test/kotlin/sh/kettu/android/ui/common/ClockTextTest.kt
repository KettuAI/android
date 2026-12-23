package sh.kettu.android.ui.common

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.home.formatRelativeClock
import sh.kettu.android.ui.home.formatShortAgo
import java.time.ZoneId
import java.time.ZonedDateTime

class ClockTextTest {
    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 9, 26, 16, 30, 0, 0, zone)

    private fun at(time: ZonedDateTime) = time.toInstant().toEpochMilli().toDouble()

    private val locale = KettuStrings.currentLocale

    @BeforeEach
    fun english() {
        KettuStrings.currentLocale = "en"
    }

    @AfterEach
    fun restore() {
        KettuStrings.currentLocale = locale
        ClockText.twentyFourHours = { true }
    }

    @Test
    fun `the time of day follows the phone's 12 or 24 hours`() {
        ClockText.twentyFourHours = { false }
        assertEquals("4:06 PM", ClockText.time(now.withMinute(6), chinese = false))
        assertEquals("下午4:06", ClockText.time(now.withMinute(6), chinese = true))
        ClockText.twentyFourHours = { true }
        assertEquals("16:06", ClockText.time(now.withMinute(6), chinese = false))
        assertEquals("16:06", ClockText.time(now.withMinute(6), chinese = true))
    }

    @Test
    fun `a clock says the time today, then Yesterday, then the day`() {
        fun clock(time: ZonedDateTime) = formatRelativeClock(at(time), now.toInstant().toEpochMilli(), zone)
        assertEquals("16:27", clock(now.minusMinutes(3)))
        assertEquals("Yesterday", clock(now.minusDays(1)))
        assertEquals("Sep 24", clock(now.minusDays(2)))
    }

    @Test
    fun `a short time counts within today only`() {
        fun ago(time: ZonedDateTime) = formatShortAgo(at(time), now.toInstant().toEpochMilli(), zone)
        assertEquals("Now", ago(now.minusSeconds(20)))
        assertEquals("3 min", ago(now.minusMinutes(3)))
        assertEquals("5 h", ago(now.minusHours(5)))
        assertEquals("Yesterday", ago(now.minusHours(20)))
        assertEquals("Sep 24", ago(now.minusDays(2)))
    }

    @Test
    fun `long text gives up its middle`() {
        val name = "Archived “a very long title of a session that ends in tests”"
        assertEquals(name, middleEllipsis(name) { true })
        val cut = middleEllipsis(name) { it.length <= 30 }
        assertTrue(cut.length in 26..30, cut)
        assertTrue(cut.startsWith("Archived “a"), cut)
        assertTrue(cut.endsWith("tests”"), cut)
        assertFalse(cut.contains("very long title of a session"), cut)
        // An emoji, which takes two characters, is never cut in half.
        assertEquals("😀…😀", middleEllipsis("😀😀😀😀") { it.length <= 6 })
    }
}
