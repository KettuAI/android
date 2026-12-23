package sh.kettu.android.ui.common

import android.content.Context
import android.text.format.DateFormat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import sh.kettu.android.app.KettuStrings

/** The time of day as the phone is set to show it, with 12 or 24 hours. */
internal object ClockText {
    @Volatile
    var twentyFourHours: () -> Boolean = { true }

    fun follow(context: Context) {
        val app = context.applicationContext
        twentyFourHours = { DateFormat.is24HourFormat(app) }
    }

    private val full = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val half = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val halfInChinese = DateTimeFormatter.ofPattern("ah:mm", Locale.SIMPLIFIED_CHINESE)
    private val day = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val dayInChinese = DateTimeFormatter.ofPattern("M月d日", Locale.SIMPLIFIED_CHINESE)

    fun time(at: ZonedDateTime, chinese: Boolean = KettuStrings.isChinese()): String =
        at.format(if (twentyFourHours()) full else if (chinese) halfInChinese else half)

    /** "Sep 26", in the language of the app. */
    fun day(at: ZonedDateTime, chinese: Boolean = KettuStrings.isChinese()): String =
        at.format(if (chinese) dayInChinese else day)
}
