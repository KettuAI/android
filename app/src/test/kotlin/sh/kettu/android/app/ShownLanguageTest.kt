package sh.kettu.android.app

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

class ShownLanguageTest {
    @Test
    fun `the system's language is followed while Kettu has none of its own`() {
        val shown = ShownLanguage("system", Locale.SIMPLIFIED_CHINESE)
        assertFalse(shown.changed("system", Locale.SIMPLIFIED_CHINESE))
        assertTrue(shown.changed("system", Locale.US))
        assertFalse(shown.changed("system", Locale.US))
        assertTrue(shown.changed("system", Locale.TRADITIONAL_CHINESE))
    }

    @Test
    fun `a language chosen in Kettu stays when the system's changes`() {
        val shown = ShownLanguage("en", Locale.SIMPLIFIED_CHINESE)
        assertFalse(shown.changed("en", Locale.US))
        assertFalse(shown.changed("en", Locale.SIMPLIFIED_CHINESE))
        assertTrue(shown.changed("system", Locale.SIMPLIFIED_CHINESE))
    }
}
