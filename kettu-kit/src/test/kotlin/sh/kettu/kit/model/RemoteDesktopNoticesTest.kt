package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.RemoteDesktopNoticeEffect.CLEAR
import sh.kettu.kit.model.RemoteDesktopNoticeEffect.KEEP
import sh.kettu.kit.model.RemoteDesktopNoticeEffect.SHOW

class RemoteDesktopNoticesTest {
    @Test
    fun `a cleared notice takes away only the one it belongs to`() {
        assertEquals(CLEAR, remoteDesktopNoticeEffect("uipi_blocked", "uipi_cleared", ""))
        assertEquals(CLEAR, remoteDesktopNoticeEffect("screen_saver_protected", "screen_saver_cleared", ""))
        assertEquals(CLEAR, remoteDesktopNoticeEffect("screen_locked", "screen_unlocked", ""))
        assertEquals(KEEP, remoteDesktopNoticeEffect("permission_lost", "screen_saver_cleared", ""))
        assertEquals(KEEP, remoteDesktopNoticeEffect(null, "uipi_cleared", ""))
    }

    @Test
    fun `a notice is shown when there are words for it`() {
        assertEquals(SHOW, remoteDesktopNoticeEffect(null, "screen_saver_active", ""))
        assertEquals(SHOW, remoteDesktopNoticeEffect("uipi_blocked", "from_a_newer_host", "Something new."))
        assertEquals(KEEP, remoteDesktopNoticeEffect("uipi_blocked", "from_a_newer_host", ""))
    }
}
