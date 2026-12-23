package sh.kettu.android.ui.home

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.remote.KnownHostStore

class UnreadComputersTest {
    private val before = KettuStrings.currentLocale

    @AfterEach
    fun restore() {
        KettuStrings.currentLocale = before
    }

    @Test
    fun `nothing is said while every pairing is read`() {
        assertNull(unreadComputersNote(KnownHostStore.Unread(), others = true))
    }

    @Test
    fun `the note counts the computers and says the others work`() {
        KettuStrings.currentLocale = "zh"
        assertEquals(
            "有一台电脑的配对记录读不出来，重新配对后才能用。其他电脑照常使用。",
            unreadComputersNote(KnownHostStore.Unread(records = 1), others = true),
        )
        assertEquals(
            "有 3 台电脑的配对记录读不出来，重新配对后才能用。",
            unreadComputersNote(KnownHostStore.Unread(records = 3), others = false),
        )
        KettuStrings.currentLocale = "en"
        assertEquals(
            "One computer’s pairing could not be read. Pair it again to use it. The others work as usual.",
            unreadComputersNote(KnownHostStore.Unread(records = 1), others = true),
        )
    }

    @Test
    fun `a file that couldn't be read is said over single records`() {
        KettuStrings.currentLocale = "zh"
        assertEquals(
            "以前的配对记录没能读到。这里没有列出来的电脑，重新配对后才能用。",
            unreadComputersNote(KnownHostStore.Unread(records = 1, file = true), others = false),
        )
    }
}
