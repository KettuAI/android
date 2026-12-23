package sh.kettu.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.ActionButton
import sh.kettu.android.ui.common.ActionKind
import sh.kettu.android.ui.common.ActionSize
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.kit.remote.KnownHostStore

/** What is said of paired computers whose records can't be read, beside [others] that can. */
internal fun unreadComputersNote(unread: KnownHostStore.Unread, others: Boolean): String? {
    val note = when {
        unread.file -> KettuStrings.t("Earlier pairings could not be read. Pair any computer missing here again to use it.")
        unread.records == 1 -> KettuStrings.t("One computer’s pairing could not be read. Pair it again to use it.")
        unread.records > 1 -> KettuStrings.tf(
            "The pairings of %@ computers could not be read. Pair them again to use them.",
            unread.records.toString(),
        )
        else -> return null
    }
    if (!others) return note
    val fine = KettuStrings.t("The others work as usual.")
    return if (KettuStrings.isChinese()) note + fine else "$note $fine"
}

/** Home when computers are paired and none of them could be read. Neither way out changes what is stored. */
@Composable
internal fun HomeUnreadComputers(onRetry: () -> Unit, onPair: () -> Unit, onSettings: () -> Unit) {
    val colors = Palette.colors
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(horizontal = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            KettuIconView(KettuIcon.Alert, size = 28.dp, tint = colors.ink3)
            Text(
                KettuStrings.t("Could not read your computers"),
                Modifier.padding(top = 14.dp).semantics { heading() },
                style = listText(20f, FontWeight.SemiBold),
                color = colors.ink,
                textAlign = TextAlign.Center,
            )
            Text(
                KettuStrings.t("Their pairings are still on this phone; nothing was deleted. Try again, or pair them again if that doesn’t help."),
                Modifier.padding(top = 4.dp),
                style = KettuType.body.copy(fontSize = listText(15f).fontSize),
                color = colors.ink3,
                textAlign = TextAlign.Center,
            )
            ActionButton(
                KettuStrings.t("Try again"),
                onRetry,
                Modifier.padding(top = 20.dp),
                kind = ActionKind.Primary,
                size = ActionSize.Large,
                fill = true,
            )
            ActionButton(
                KettuStrings.t("Pair again"),
                onPair,
                Modifier.padding(top = 10.dp),
                size = ActionSize.Large,
                fill = true,
            )
            ActionButton(
                KettuStrings.t("Settings"),
                onSettings,
                Modifier.padding(top = 6.dp),
                kind = ActionKind.Ghost,
                size = ActionSize.Large,
                fill = true,
            )
        }
    }
}

/** Over the list of computers, about the ones that couldn't be read. */
@Composable
internal fun UnreadComputersNotice(
    note: String,
    onPair: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .fillMaxWidth()
            .background(colors.dangerTint, shape)
            .border(0.5.dp, colors.dangerBorder, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        KettuIconView(KettuIcon.Alert, size = 18.dp, tint = colors.dangerStrong)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(note, style = KettuType.facts, color = colors.danger)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(KettuStrings.t("Pair again"), onPair, size = ActionSize.Small)
                if (onRetry != null) ActionButton(KettuStrings.t("Try again"), onRetry, size = ActionSize.Small)
                ActionButton(KettuStrings.t("Remove"), onRemove, size = ActionSize.Small)
            }
        }
    }
}

/** Asks before the records that can't be read are removed; nobody can tell whose they are. */
@Composable
internal fun RemoveUnreadComputersDialog(
    unread: KnownHostStore.Unread,
    others: Boolean,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Palette.colors
    val one = !unread.file && unread.records == 1
    val sentences = listOfNotNull(
        when {
            unread.file -> KettuStrings.t("Kettu can’t tell which computers they were for.")
            one -> KettuStrings.t("Kettu can’t tell which computer it was for.")
            else -> KettuStrings.tf("Kettu can’t tell which %@ computers they were for.", unread.records.toString())
        },
        if (others) KettuStrings.t("Your other computers are not affected.") else null,
        KettuStrings.t(if (one) "To use it later, pair it again." else "To use them later, pair them again."),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = {
            Text(
                KettuStrings.t(
                    if (one) "Remove the pairing that can’t be read?" else "Remove the pairings that can’t be read?",
                ),
                style = KettuType.navTitle,
                color = colors.ink,
            )
        },
        text = {
            Text(
                sentences.joinToString(if (KettuStrings.isChinese()) "" else " "),
                style = KettuType.body,
                color = colors.ink2,
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(KettuStrings.t("Cancel"), color = colors.ink2) }
        },
        confirmButton = {
            TextButton(onClick = onRemove) {
                Text(KettuStrings.t("Remove"), color = colors.dangerStrong, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}
