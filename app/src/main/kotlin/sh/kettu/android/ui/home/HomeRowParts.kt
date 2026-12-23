package sh.kettu.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.theme.tabular
import sh.kettu.android.ui.common.DotMatrix
import sh.kettu.android.ui.common.HomeSize
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.ActionButton
import sh.kettu.android.ui.common.ActionSize
import sh.kettu.kit.model.PullRequestRef
import sh.kettu.kit.model.SessionAttention
import sh.kettu.kit.model.TaskStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Text of a list at [size], which grows with the reader's own text size. */
@Composable
internal fun listText(size: Float, weight: FontWeight = FontWeight.Normal): TextStyle =
    KettuType.body.copy(fontSize = size.sp, lineHeight = TextUnit.Unspecified, fontWeight = weight)

internal val HostUiState.isLive: Boolean get() = linkVisual == HostLinkVisual.Online

/** Connected, but its sessions did not come. */
internal val HostUiState.listFailed: Boolean get() = isLive && listError != null

/** Not connected and not on its way: what is shown of it is this device's saved copy. */
internal val HostUiState.isAway: Boolean
    get() = effectiveLinkVisual().let { it == HostLinkVisual.Offline || it == HostLinkVisual.Failed }

/** The one mark at a row's end. */
@Immutable
internal sealed class HomeRowEnd {
    data object None : HomeRowEnd()
    data object Waits : HomeRowEnd()
    data class Runs(val live: Boolean, val step: String?) : HomeRowEnd()
    data class Failed(val limited: Boolean) : HomeRowEnd()
    data object Unread : HomeRowEnd()
    data class Time(val text: String) : HomeRowEnd()
    data class Pull(val pull: PullRequestRef, val unread: Boolean) : HomeRowEnd()

    companion object {
        fun of(node: HomeNode, nowMs: Long): HomeRowEnd {
            if (node.needsYou) return Waits
            val task = node.task
            if (task != null && task.status == TaskStatus.RUNNING) {
                return if (task.error) Failed(false) else Time(task.at?.let { "$it/${task.steps.size}" }.orEmpty())
            }
            if (node.group == HomeGroup.Running) {
                val plan = node.session?.activeRunPlan()
                return Runs(node.hostState.isLive, plan?.let { "${it.number}/${it.total}" })
            }
            when (node.session?.let(RowEnding::of)) {
                RowEnding.Limit -> return Failed(true)
                RowEnding.Failed -> return Failed(false)
                else -> Unit
            }
            node.session?.pr?.let { return Pull(it, node.unseen) }
            if (node.unseen) return Unread
            return time(node.updatedAt, nowMs)
        }

        fun time(at: Double, nowMs: Long): HomeRowEnd = if (at > 0) Time(briefTime(at, nowMs)) else None
    }
}

/** Done and not seen yet. */
internal val HomeNode.unseen: Boolean
    get() = session?.attention == SessionAttention.UNREAD || task?.unread == true

private val DayInEnglish = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val DayInChinese = DateTimeFormatter.ofPattern("M月d日", Locale.SIMPLIFIED_CHINESE)

/** The shortest a row can say it: "Now", "4m", "3h", "2d", then the day. */
internal fun briefTime(at: Double, nowMs: Long = System.currentTimeMillis()): String {
    val seconds = (nowMs - at.toLong()) / 1000
    // The units are the same letters in both languages.
    return when {
        seconds < 60 -> KettuStrings.t("Now")
        seconds < 3600 -> "${seconds / 60}m"
        seconds < 86_400 -> "${seconds / 3600}h"
        seconds < 7 * 86_400 -> "${seconds / 86_400}d"
        else -> Instant.ofEpochMilli(at.toLong()).atZone(ZoneId.systemDefault())
            .format(if (KettuStrings.isChinese()) DayInChinese else DayInEnglish)
    }
}

/** The orange dot of what waits for the user. */
@Composable
internal fun WaitDot(modifier: Modifier = Modifier, size: Dp = 9.dp) {
    val label = KettuStrings.t("Needs you")
    Box(modifier.width(18.dp).clearAndSetSemantics { contentDescription = label }, Alignment.Center) {
        val color = Palette.colors.attDot
        Box(Modifier.requiredSize(size * 1.75f).background(color.copy(alpha = 0.2f), CircleShape))
        Box(Modifier.size(size).background(color, CircleShape))
    }
}

@Composable
private fun UnreadDot() {
    val label = KettuStrings.t("Unread")
    Box(Modifier.width(18.dp).clearAndSetSemantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.size(8.dp).background(Palette.colors.control, CircleShape))
    }
}

@Composable
private fun RunMark(live: Boolean) {
    Box(Modifier.width(18.dp), Alignment.Center) {
        DotMatrix(size = 14.dp, color = if (live) Palette.colors.attDot else Palette.colors.faint, animated = live)
    }
}

@Composable
internal fun HomeRowEndView(end: HomeRowEnd, modifier: Modifier = Modifier) {
    val colors = Palette.colors
    val text = listText(15f).tabular
    when (end) {
        HomeRowEnd.None -> Unit
        HomeRowEnd.Waits -> WaitDot(modifier)
        is HomeRowEnd.Runs -> {
            val label = KettuStrings.t("Running")
            Row(
                modifier.clearAndSetSemantics { contentDescription = label },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (end.step != null) Text(end.step, style = text, color = colors.ink3, maxLines = 1, softWrap = false)
                RunMark(end.live)
            }
        }
        is HomeRowEnd.Failed -> Text(
            KettuStrings.t(if (end.limited) "Limit" else "Failed"),
            modifier,
            style = listText(15f, FontWeight.Medium),
            color = colors.danger,
            maxLines = 1,
            softWrap = false,
        )
        HomeRowEnd.Unread -> UnreadDot()
        is HomeRowEnd.Time -> Text(end.text, modifier, style = text, color = colors.ink3, maxLines = 1, softWrap = false)
        is HomeRowEnd.Pull -> Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = when (end.pull.state) {
                "merged" -> colors.ghMerged
                "closed" -> colors.ghClosed
                "draft" -> colors.ghDraft
                else -> colors.ghOpen
            }
            val label = KettuStrings.tf("Pull request #%@", end.pull.number.toString())
            Row(
                Modifier.clearAndSetSemantics { contentDescription = label },
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KettuIconView(KettuIcon.Pr, size = 15.dp, tint = tint)
                Text(end.pull.number.toString(), style = text, color = tint, maxLines = 1, softWrap = false)
            }
            if (end.unread) UnreadDot()
        }
    }
}

private val Grey = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** Drawn without its colors and paler, as everything of a computer that is away. */
internal fun Modifier.dimmed(dim: Boolean): Modifier = if (!dim) {
    this
} else {
    drawWithContent {
        drawIntoCanvas { canvas ->
            val paint = Paint().apply {
                alpha = 0.62f
                colorFilter = Grey
            }
            canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), paint)
            drawContent()
            canvas.restore()
        }
    }
}

/**
 * A row of Home: its height, its indent, the wash under it when it is the one open beside the list,
 * and the fill while a finger is on it.
 */
@Composable
internal fun HomeRowFrame(
    modifier: Modifier = Modifier,
    height: Dp = HomeSize.Row,
    leading: Dp = HomeSize.Edge,
    dim: Boolean = false,
    selected: Boolean = false,
    press: InteractionSource? = null,
    spacing: Dp = 10.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = Palette.colors
    val pressed = press?.collectIsPressedAsState()?.value == true
    Row(
        modifier
            .fillMaxWidth()
            .then(if (pressed) Modifier.background(colors.hover) else Modifier)
            .then(
                if (selected) {
                    Modifier.drawWithContent {
                        val inset = 6.dp.toPx()
                        drawRoundRect(
                            colors.selected,
                            Offset(inset, 0f),
                            Size(size.width - inset * 2, size.height),
                            CornerRadius(14.dp.toPx()),
                        )
                        drawContent()
                    }
                } else {
                    Modifier
                },
            )
            .defaultMinSize(minHeight = height)
            .dimmed(dim)
            .padding(start = leading, end = HomeSize.Edge),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The chevron at a row's end, turned down while what it holds is open. */
@Composable
internal fun HomeChevron(turn: Float) {
    Box(Modifier.width(18.dp), Alignment.Center) {
        TurnedIcon(KettuIcon.ChevronRight, 13.dp, turn, Palette.colors.faint)
    }
}

@Composable
internal fun TurnedIcon(icon: KettuIcon, size: Dp, turn: Float, tint: Color) =
    KettuIconView(icon, Modifier.graphicsLayer { rotationZ = turn }, size = size, tint = tint)

/** One line that is cut at its end, taking the room left. */
@Composable
internal fun LineText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Text(text, modifier, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** How many wait and run under a heading that is folded. */
@Composable
internal fun HomeCounts(waiting: Int, running: Int, live: Boolean) {
    val style = listText(15f).tabular
    val ink = Palette.colors.ink2
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (waiting > 0) {
            WaitDot()
            Text(waiting.toString(), style = style, color = ink)
        }
        if (running > 0) {
            if (waiting > 0) Spacer(Modifier.width(1.dp))
            RunMark(live)
            Text(running.toString(), style = style, color = ink)
        }
    }
}

/** A line above the list that says what is in the way or what the list is narrowed to. */
@Composable
internal fun HomeNotice(
    icon: KettuIcon,
    text: String,
    note: String? = null,
    /** Why, in the computer's own words, under the line. */
    reason: String? = null,
    button: String? = null,
    onButton: () -> Unit = {},
) {
    val colors = Palette.colors
    HomeRowFrame {
        Box(Modifier.width(HomeSize.Mark), Alignment.Center) { KettuIconView(icon, size = 18.dp, tint = colors.ink2) }
        Column(Modifier.weight(1f).padding(vertical = if (reason.isNullOrBlank()) 0.dp else 8.dp)) {
            LineText(text, listText(15f, FontWeight.Medium), colors.ink2)
            if (!reason.isNullOrBlank()) {
                Text(reason, style = KettuType.facts, color = colors.ink3, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (note != null) Text(note, style = KettuType.facts, color = colors.ink3, maxLines = 1, softWrap = false)
        if (button != null) ActionButton(button, onButton, size = ActionSize.Small)
    }
}

/** The list's shape while a computer sends it the first time. */
@Composable
internal fun HomeLoading() {
    val fill = Palette.colors.subtle

    @Composable
    fun bar(width: Dp) = Box(Modifier.size(width, 11.dp).background(fill, CircleShape))
    Column(Modifier.clearAndSetSemantics { }) {
        repeat(2) {
            HomeRowFrame(height = HomeSize.Bot, spacing = 12.dp) {
                Box(Modifier.size(HomeSize.Face).background(fill, RoundedCornerShape(13.dp)))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    bar(110.dp)
                    bar(210.dp)
                }
            }
        }
        listOf(150, 230, 200, 120, 170).forEachIndexed { index, width ->
            HomeRowFrame(leading = if (index == 1 || index == 2) HomeSize.Session else HomeSize.Edge) {
                Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(fill))
                bar(width.dp)
            }
        }
    }
}

/** A part's heading, such as Bots or Projects, with what adds to it at its end. */
@Composable
internal fun HomePartTitle(title: String, trail: @Composable () -> Unit = {}) {
    HomeRowFrame(height = HomeSize.Part) {
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = listText(15f, FontWeight.Medium),
            color = Palette.colors.ink3,
            maxLines = 1,
        )
        trail()
    }
}
