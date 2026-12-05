package sh.kettu.android.ui.session

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.PlanProgressRing
import sh.kettu.kit.model.PlanEntry
import sh.kettu.kit.model.PlanItem

/**
 * Pure presentation summary for the floating [PlanStrip] pill (matching iOS `PlanStrip.swift`).
 */
internal data class PlanStripSummary(
    val completed: Int,
    val total: Int,
    val activeIndex: Int?,
    val headline: String,
    val countLabel: String,
    val allDone: Boolean,
)

internal fun summarizePlanStrip(plan: PlanEntry): PlanStripSummary {
    val items = plan.items
    val total = items.size
    val completed = items.count { it.status == PlanItem.Status.COMPLETED }
    val activeIdx = items.indexOfFirst { it.status == PlanItem.Status.IN_PROGRESS }
        .takeIf { it >= 0 }
        ?: items.indexOfFirst { it.status == PlanItem.Status.PENDING }.takeIf { it >= 0 }
    val allDone = total > 0 && completed >= total
    val headline = when {
        activeIdx != null -> items[activeIdx].content
        allDone -> KettuStrings.t("Plan complete")
        else -> items.lastOrNull()?.content.orEmpty()
    }
    val stepNumber = when {
        activeIdx != null -> activeIdx + 1
        allDone -> total
        else -> completed.coerceAtLeast(1)
    }
    return PlanStripSummary(
        completed = completed,
        total = total,
        activeIndex = activeIdx,
        headline = headline,
        countLabel = "$stepNumber/$total",
        allDone = allDone,
    )
}

/**
 * Floating centered translucent pill overlaid at the top of the conversation viewport
 * (1:1 parity with iOS `PlanStrip.swift`):
 * - `34dp` compact frosted surface showing `PlanProgressRing`, `step/total · Current step`,
 *   and a smoothly rotating chevron.
 * - Tapping expands [PlanListPopover] in-place directly beneath the pill via an anchored `Popup`
 *   that hugs content for short plans and caps at `332dp` with internal scrolling & auto-scroll
 *   to the active step.
 */
@Composable
internal fun FloatingPlanStrip(
    plan: PlanEntry,
    isRunning: Boolean,
    modifier: Modifier = Modifier,
) {
    if (plan.items.isEmpty()) return
    val colors = Palette.colors
    val density = LocalDensity.current
    val summary = remember(plan) { summarizePlanStrip(plan) }
    var expanded by remember { mutableStateOf(false) }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "planStripChevron",
    )

    val pillSurface = if (colors.isDark) {
        colors.raised.copy(alpha = 0.92f)
    } else {
        colors.card.copy(alpha = 0.94f)
    }
    val pillBorder = if (colors.isDark) colors.lineStrong else colors.line
    val a11yLabel = KettuStrings.tf("%@ · %@", summary.countLabel, summary.headline)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            modifier = Modifier
                .height(34.dp)
                .widthIn(max = 310.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = a11yLabel
                    role = Role.Button
                }
                .clip(RoundedCornerShape(999.dp))
                .clickable { expanded = !expanded },
            shape = RoundedCornerShape(999.dp),
            color = pillSurface,
            border = BorderStroke(0.75.dp, pillBorder),
            shadowElevation = if (colors.isDark) 4.dp else 6.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                PlanProgressRing(
                    completed = summary.completed,
                    total = summary.total,
                    size = 15.dp,
                    showLabel = false,
                )
                Text(
                    text = summary.countLabel,
                    style = KettuType.tag.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.ink2,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = "·",
                    style = KettuType.tag,
                    color = colors.faint,
                )
                Text(
                    text = summary.headline,
                    style = KettuType.facts.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                KettuIconView(
                    icon = KettuIcon.ChevronDown,
                    size = 13.dp,
                    tint = colors.ink3,
                    modifier = Modifier.rotate(chevronRotation),
                )
            }
        }

        if (expanded) {
            val verticalOffsetPx = with(density) { 42.dp.roundToPx() }
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, verticalOffsetPx),
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                PlanListPopover(
                    items = plan.items,
                    activeIndex = summary.activeIndex,
                    isRunning = isRunning,
                )
            }
        }
    }
}

/**
 * Anchored in-place plan popover (matching iOS `PlanListPopover`):
 * - Hugs content for short plans, caps height at `332dp` with smooth scrolling for long plans.
 * - Auto-scrolls to the active step on open and highlights it cleanly without repeating the header.
 */
@Composable
private fun PlanListPopover(
    items: List<PlanItem>,
    activeIndex: Int?,
    isRunning: Boolean,
) {
    val colors = Palette.colors
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex, items.size) {
        val target = activeIndex ?: return@LaunchedEffect
        if (target in items.indices) {
            listState.scrollToItem(index = (target - 1).coerceAtLeast(0))
        }
    }

    val surfaceColor = if (colors.isDark) {
        colors.card.copy(alpha = 0.97f)
    } else {
        colors.card.copy(alpha = 0.98f)
    }

    Surface(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .widthIn(min = 240.dp, max = 360.dp)
            .fillMaxWidth()
            .heightIn(max = 332.dp),
        shape = RoundedCornerShape(18.dp),
        color = surfaceColor,
        border = BorderStroke(0.75.dp, if (colors.isDark) colors.lineStrong else colors.line),
        shadowElevation = if (colors.isDark) 8.dp else 12.dp,
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(
                items = items,
                key = { idx, item -> "${idx}_${item.content}" },
            ) { idx, item ->
                val isCurrent = idx == activeIndex && item.status == PlanItem.Status.IN_PROGRESS
                val isDone = item.status == PlanItem.Status.COMPLETED
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isCurrent) colors.controlTint else colors.card.copy(alpha = 0f))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    PlanStepMark(
                        status = item.status,
                        isRunning = isRunning,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        text = item.content,
                        style = KettuType.facts.copy(
                            fontSize = 13.5.sp,
                            lineHeight = 18.5.sp,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                        ),
                        color = when {
                            isDone -> colors.ink3
                            isCurrent -> colors.ink
                            else -> colors.ink2
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/**
 * Step status glyph matching iOS `StepMark` & `Breathing`:
 * - Completed: green check circle (`colors.ok`).
 * - In progress: breathing blue/fox progress ring while running, solid highlight ring when parked.
 * - Pending: quiet hollow circle.
 */
@Composable
private fun PlanStepMark(
    status: PlanItem.Status,
    isRunning: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Palette.colors
    when (status) {
        PlanItem.Status.COMPLETED -> {
            KettuIconView(
                icon = KettuIcon.CheckCircle,
                size = 15.dp,
                tint = colors.ok,
                modifier = modifier,
            )
        }
        PlanItem.Status.IN_PROGRESS -> {
            val alpha = if (isRunning) {
                val transition = rememberInfiniteTransition(label = "planStepBreathe")
                val animated by transition.animateFloat(
                    initialValue = 0.45f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "planStepAlpha",
                )
                animated
            } else {
                0.85f
            }
            Canvas(modifier = modifier.size(15.dp)) {
                val stroke = 2.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(
                    color = colors.control.copy(alpha = 0.22f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke),
                )
                drawArc(
                    color = colors.control.copy(alpha = alpha),
                    startAngle = -90f,
                    sweepAngle = 220f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                drawCircle(
                    color = colors.control.copy(alpha = alpha),
                    radius = 2.2.dp.toPx(),
                    center = Offset(size.width / 2f, size.height / 2f),
                )
            }
        }
        PlanItem.Status.PENDING -> {
            Canvas(modifier = modifier.size(15.dp)) {
                val stroke = 1.5.dp.toPx()
                drawCircle(
                    color = colors.faint.copy(alpha = 0.6f),
                    radius = (size.minDimension - stroke) / 2f,
                    style = Stroke(width = stroke),
                )
            }
        }
    }
}
