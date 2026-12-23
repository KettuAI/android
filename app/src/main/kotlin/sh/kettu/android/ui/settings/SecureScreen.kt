package sh.kettu.android.ui.settings

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.view.WindowManager
import androidx.core.content.edit
import sh.kettu.android.system.KEY_LOCK_APP
import sh.kettu.android.system.LOCK_PREFS_NAME

internal const val SECURITY_PREFS_NAME = "kettu_security_ui_prefs"
internal const val KEY_FLAG_SECURE = "flagSecureRecents"

/** Window surface controlled by screenshot and recent-apps preview protection. */
internal interface SecureScreenWindow {
    fun addSecureFlag()
    fun clearSecureFlag()
    fun setRecentsScreenshotEnabled(enabled: Boolean)
}

/** What is kept out of pictures of Kettu's windows. */
internal data class SecureScreen(val screenshots: Boolean, val recents: Boolean) {
    companion object {
        /**
         * The setting [hidden] keeps Kettu out of both. The app lock ([locks]) needs it out of the
         * recent apps too: the system takes that picture as the user leaves, before a cover is
         * drawn. Before Android 13 only the flag against screenshots does that ([recentsApart]
         * false).
         */
        fun of(hidden: Boolean, locks: Boolean, recentsApart: Boolean) =
            SecureScreen(screenshots = hidden || (locks && !recentsApart), recents = hidden || locks)
    }
}

/** Reads whether screenshot and recent-apps preview protection is enabled. */
internal fun readSecureScreenEnabled(context: Context): Boolean =
    context.getSharedPreferences(SECURITY_PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_FLAG_SECURE, false)

private fun readSecureScreen(context: Context): SecureScreen = SecureScreen.of(
    hidden = readSecureScreenEnabled(context),
    locks = context.getSharedPreferences(LOCK_PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_LOCK_APP, false),
    recentsApart = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
)

/** Persists screenshot protection and applies it to [activity] immediately. */
internal fun saveSecureScreen(activity: Activity, enabled: Boolean) {
    activity.getSharedPreferences(SECURITY_PREFS_NAME, Context.MODE_PRIVATE).edit {
        putBoolean(KEY_FLAG_SECURE, enabled)
    }
    applySecureScreen(activity.asSecureScreenWindow(), readSecureScreen(activity))
}

/** Keeps [window] out of the pictures [secure] names, and allows the others. */
internal fun applySecureScreen(window: SecureScreenWindow, secure: SecureScreen) {
    if (secure.screenshots) {
        window.addSecureFlag()
    } else {
        window.clearSecureFlag()
    }
    window.setRecentsScreenshotEnabled(!secure.recents)
}

private fun Activity.asSecureScreenWindow(): SecureScreenWindow = object : SecureScreenWindow {
    override fun addSecureFlag() {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun clearSecureFlag() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun setRecentsScreenshotEnabled(enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            this@asSecureScreenWindow.setRecentsScreenshotEnabled(enabled)
        }
    }
}

/**
 * Keeps an activity window synchronized with the stored screenshot protection and app lock preferences
 * across activity creation, resumes, and live preference updates.
 */
internal class SecureScreenObserver(
    private val read: () -> SecureScreen,
    private val registerListener: ((String?) -> Unit) -> () -> Unit,
    private val apply: (SecureScreen) -> Unit,
) {
    private var unregister: (() -> Unit)? = null

    /** Applies the current stored setting immediately. */
    fun sync() {
        apply(read())
    }

    /** Applies the current setting and observes future preference changes until [stop]. */
    fun start() {
        sync()
        if (unregister != null) return
        unregister = registerListener { key ->
            if (key == null || key == KEY_FLAG_SECURE || key == KEY_LOCK_APP) {
                apply(read())
            }
        }
    }

    /** Stops observing preference changes. */
    fun stop() {
        unregister?.invoke()
        unregister = null
    }
}

/** Creates a [SecureScreenObserver] bound to [activity] and its security preferences. */
internal fun createSecureScreenObserver(activity: Activity): SecureScreenObserver =
    SecureScreenObserver(
        read = { readSecureScreen(activity) },
        registerListener = { onChanged ->
            val stores = listOf(SECURITY_PREFS_NAME, LOCK_PREFS_NAME).map { activity.getSharedPreferences(it, Context.MODE_PRIVATE) }
            // Keep a strong reference in the unregister closure so SharedPreferences' weak map retains it.
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                onChanged(key)
            }
            stores.forEach { it.registerOnSharedPreferenceChangeListener(listener) }
            val unregister: () -> Unit = {
                stores.forEach { it.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            unregister
        },
        apply = { secure -> applySecureScreen(activity.asSecureScreenWindow(), secure) },
    )
