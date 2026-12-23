package sh.kettu.android.ui.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.system.KEY_LOCK_APP

/** Verifies screenshot protection window flag toggling and preference observation lifecycle. */
class SecureScreenTest {

    private class FakeSecureScreenWindow : SecureScreenWindow {
        var flagSecure: Boolean = false
        var allowsRecentsScreenshot: Boolean = true
        val actions = mutableListOf<String>()

        override fun addSecureFlag() {
            flagSecure = true
            actions += "add"
        }

        override fun clearSecureFlag() {
            flagSecure = false
            actions += "clear"
        }

        override fun setRecentsScreenshotEnabled(enabled: Boolean) {
            allowsRecentsScreenshot = enabled
            actions += "recents:$enabled"
        }
    }

    @Test
    fun `applySecureScreen enables FLAG_SECURE and disables recents screenshots when turned on`() {
        val window = FakeSecureScreenWindow()

        applySecureScreen(window, SecureScreen(screenshots = true, recents = true))

        assertTrue(window.flagSecure)
        assertFalse(window.allowsRecentsScreenshot)
        assertEquals(listOf("add", "recents:false"), window.actions)
    }

    @Test
    fun `applySecureScreen clears FLAG_SECURE and allows recents screenshots when turned off`() {
        val window = FakeSecureScreenWindow()
        applySecureScreen(window, SecureScreen(screenshots = true, recents = true))
        window.actions.clear()

        applySecureScreen(window, SecureScreen(screenshots = false, recents = false))

        assertFalse(window.flagSecure)
        assertTrue(window.allowsRecentsScreenshot)
        assertEquals(listOf("clear", "recents:true"), window.actions)
    }

    @Test
    fun `observer syncs on start, reacts to setting changes, ignores unrelated keys, and stops cleanly`() {
        var stored = true
        var locks = false
        val window = FakeSecureScreenWindow()
        var registeredListener: ((String?) -> Unit)? = null
        var registerCount = 0
        var unregisterCount = 0

        val observer = SecureScreenObserver(
            read = { SecureScreen.of(hidden = stored, locks = locks, recentsApart = true) },
            registerListener = { listener ->
                registerCount++
                registeredListener = listener
                val unregister: () -> Unit = {
                    unregisterCount++
                    if (registeredListener === listener) registeredListener = null
                }
                unregister
            },
            apply = { applySecureScreen(window, it) },
        )

        // Initial creation sync applies FLAG_SECURE before the first frame.
        observer.sync()
        assertTrue(window.flagSecure)
        assertFalse(window.allowsRecentsScreenshot)
        assertEquals(0, registerCount)

        // Starting observes changes; calling start twice does not register a duplicate listener.
        observer.start()
        observer.start()
        assertEquals(1, registerCount)

        // Unrelated preference keys do not trigger redundant window flag updates.
        window.actions.clear()
        registeredListener?.invoke("otherKey")
        assertTrue(window.actions.isEmpty())

        // Turning the setting off clears FLAG_SECURE immediately.
        stored = false
        registeredListener?.invoke(KEY_FLAG_SECURE)
        assertFalse(window.flagSecure)
        assertTrue(window.allowsRecentsScreenshot)

        // Turning it back on re-applies FLAG_SECURE.
        stored = true
        registeredListener?.invoke(KEY_FLAG_SECURE)
        assertTrue(window.flagSecure)
        assertFalse(window.allowsRecentsScreenshot)

        // Clearing preferences (key == null) re-reads the fallback value (false).
        stored = false
        registeredListener?.invoke(null)
        assertFalse(window.flagSecure)
        assertTrue(window.allowsRecentsScreenshot)

        // Turning the app lock on hides the recent-apps preview and leaves screenshots alone.
        locks = true
        registeredListener?.invoke(KEY_LOCK_APP)
        assertFalse(window.flagSecure)
        assertFalse(window.allowsRecentsScreenshot)

        // Stopping unregisters the listener so later preference changes are ignored.
        observer.stop()
        assertEquals(1, unregisterCount)
        assertEquals(null, registeredListener)

        // Syncing on resume still reads the latest preference after stopping.
        stored = true
        observer.sync()
        assertTrue(window.flagSecure)
        assertFalse(window.allowsRecentsScreenshot)
    }

    @Test
    fun `the app lock keeps Kettu out of the recent apps on every Android`() {
        assertEquals(SecureScreen(screenshots = false, recents = true), SecureScreen.of(hidden = false, locks = true, recentsApart = true))
        assertEquals(SecureScreen(screenshots = true, recents = true), SecureScreen.of(hidden = false, locks = true, recentsApart = false))
        assertEquals(SecureScreen(screenshots = true, recents = true), SecureScreen.of(hidden = true, locks = false, recentsApart = true))
        assertEquals(SecureScreen(screenshots = false, recents = false), SecureScreen.of(hidden = false, locks = false, recentsApart = true))
    }
}
