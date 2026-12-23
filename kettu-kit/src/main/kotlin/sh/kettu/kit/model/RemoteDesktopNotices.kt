package sh.kettu.kit.model

/** The notices that only end earlier ones, and which ones they end. */
private val NOTICE_ENDS = mapOf(
    "uipi_cleared" to setOf("uipi_blocked"),
    "screen_saver_cleared" to setOf("screen_saver_view_only", "screen_saver_protected", "screen_saver_active"),
    "screen_unlocked" to setOf("screen_locked"),
)

/** The notices this app has words of its own for, which come without a message. */
private val NOTICES_WITH_WORDS = NOTICE_ENDS.values.flatten().toSet() + setOf("permission_lost", "encoder_fallback")

/** What a viewer does with the notice it shows once another arrives. */
enum class RemoteDesktopNoticeEffect { SHOW, CLEAR, KEEP }

fun remoteDesktopNoticeEffect(shown: String?, code: String, message: String): RemoteDesktopNoticeEffect {
    NOTICE_ENDS[code]?.let { ended ->
        return if (shown in ended) RemoteDesktopNoticeEffect.CLEAR else RemoteDesktopNoticeEffect.KEEP
    }
    // One this version does not know has only its message to show.
    return if (code !in NOTICES_WITH_WORDS && message.isBlank()) {
        RemoteDesktopNoticeEffect.KEEP
    } else {
        RemoteDesktopNoticeEffect.SHOW
    }
}
