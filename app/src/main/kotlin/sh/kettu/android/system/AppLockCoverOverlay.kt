package sh.kettu.android.system

import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuBrandIcon
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuProtectedSurface
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette

/**
 * Centered 64 dp Kettu brand icon badge displayed over the multitasking privacy blur in Android
 * Recents when App Lock is enabled (matching `g13-system/recents.html` and iOS PR #222 `RecentsIconBadge`).
 *
 * Designed to overlay any Activity wrapped in [AppLockGate] (`MainActivity` and `ShareActivity`).
 */
@Composable
fun RecentsPrivacyBlurOverlay(
    lock: AppLockController,
    modifier: Modifier = Modifier,
) {
    val locked by lock.locked.collectAsState()
    val obscured by lock.obscured.collectAsState()

    KettuProtectedSurface {
        val colors = Palette.colors
        AnimatedVisibility(
            visible = obscured && !locked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.app.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center,
            ) {
                KettuBrandIcon(
                    size = 64.dp,
                    elevated = true,
                )
            }
        }
    }
}

/**
 * The lock cover in a window of its own. It takes the window focus, and with it the keys, the
 * keyboard and Back, from the field that keeps the cursor under it; that field has them again once
 * this is gone.
 */
@Composable
fun AppLockWindow(onUnlock: () -> Unit, onLeave: () -> Unit) {
    Dialog(
        onDismissRequest = onLeave,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val light = !Palette.colors.isDark
        SideEffect {
            window?.apply {
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setWindowAnimations(0)
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                WindowCompat.getInsetsController(this, decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
        }
        KettuLockCoverScreen(onUnlock = onUnlock)
    }
}

/**
 * Hi-fi Android App Lock cover matching built-in Kettu trust styling (protected from themes).
 */
@Composable
fun KettuLockCoverScreen(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KettuProtectedSurface {
        val colors = Palette.colors
        Column(
            modifier = modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
                .background(colors.app.copy(alpha = 0.96f))
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.weight(1f))
            KettuBrandIcon(size = 64.dp, elevated = true)
            Spacer(Modifier.height(16.dp))
            Text(
                text = KettuStrings.t("Kettu is locked"),
                style = KettuType.navTitle,
                color = colors.ink,
            )
            Spacer(Modifier.weight(1f))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onUnlock)
                    .padding(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(colors.primaryBg),
                    contentAlignment = Alignment.Center,
                ) {
                    KettuIconView(icon = KettuIcon.Lock, size = 28.dp, tint = colors.primaryInk)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = KettuStrings.t("Tap to unlock"),
                    style = KettuType.facts,
                    color = colors.ink3,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
