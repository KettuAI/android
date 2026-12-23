package sh.kettu.android.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuIconView
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette

// Every small menu that opens at its button or at the row held: one line a row, the icon first, the
// value and the check at the end, and no text under a name. The one in use sits on a wash with its
// name in medium.

/** One line of a small menu. */
class PopItem(
    internal val kind: Kind = Kind.Row,
    val name: String = "",
    val icon: KettuIcon? = null,
    /** Drawn in place of [icon], such as an agent's or a computer's mark. */
    val art: (@Composable () -> Unit)? = null,
    val value: String? = null,
    /** The value in the attention orange. */
    val warm: Boolean = false,
    /** Drawn at the row's end, before the check, such as moving dots or an unread dot. */
    val tail: (@Composable () -> Unit)? = null,
    val on: Boolean = false,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    /** The menu stays open after a tap, for switches. */
    val stays: Boolean = false,
    /** The next level, which takes the card's place. */
    val more: List<PopItem>? = null,
    internal val tiles: List<PopItem> = emptyList(),
    val action: () -> Unit = {},
) {
    enum class Kind { Row, Line, Head, Tiles }

    companion object {
        val line: PopItem get() = PopItem(kind = Kind.Line)

        fun head(name: String) = PopItem(kind = Kind.Head, name = name)

        /** Up to three big buttons side by side. */
        fun tiles(items: List<PopItem>) = PopItem(kind = Kind.Tiles, tiles = items)
    }
}

/** Where a small menu opens, and whether it is open. */
@Stable
class PopAnchor {
    var open by mutableStateOf(false)
        private set
    internal var bounds by mutableStateOf(Rect.Zero)
    internal var level by mutableStateOf(emptyList<Int>())
    internal var coordinates: LayoutCoordinates? = null

    /** Set once the control has a place in the window. */
    internal var placed by mutableStateOf(false)

    /** The row held for this menu, which stands over the darkened page while it is open. */
    internal var row by mutableStateOf<PopAnchor?>(null)

    /** Set while this row is the one held; [copy] is then what it draws. */
    internal var lifted by mutableStateOf(false)
    internal var copy by mutableStateOf<GraphicsLayer?>(null)

    /** Where what carries [popAnchor] is in the window now. */
    internal fun rect(): Rect? = coordinates?.takeIf { it.isAttached }?.let { Rect(it.positionInRoot(), it.size.toSize()) }

    fun show() {
        rect()?.let { bounds = it }
        level = emptyList()
        open = true
    }

    /** Opens at [at], in the window, such as where a list too long to hang from was held. */
    fun show(at: Rect) {
        bounds = at
        level = emptyList()
        open = true
    }

    /** Opens at [held], which carries [liftedForMenu]. */
    fun showHeld(held: PopAnchor) {
        val at = held.rect() ?: return
        row?.lifted = false
        held.lifted = true
        row = held
        show(at)
    }

    internal fun gone() {
        row?.lifted = false
        row = null
    }

    fun close() {
        open = false
    }

    fun toggle() = if (open) close() else show()

    /** Takes [held] for the row whose menu is open, now that another layout draws it. */
    internal fun moveTo(held: PopAnchor) {
        held.lifted = true
        row = held
    }

    /** Waits for the control, or the row held, to come to rest in the layout it was moved to, such as in a drawer opening there. */
    internal suspend fun follow() {
        var last: Rect? = null
        repeat(20) {
            delay(80)
            val now = (row ?: this).rect()
            if (now != null && now == last) {
                bounds = now
                return
            }
            last = now
        }
        close()
    }
}

@Composable
fun rememberPopAnchor(): PopAnchor = remember { PopAnchor() }

fun Modifier.popAnchor(anchor: PopAnchor): Modifier = onGloballyPositioned {
    anchor.coordinates = it
    anchor.placed = true
}

/** Lets a row stand over the darkened page, while its menu is open. */
fun Modifier.liftedForMenu(anchor: PopAnchor): Modifier = drawWithCache {
    if (!anchor.lifted) {
        onDrawWithContent { drawContent() }
    } else {
        val copy = obtainGraphicsLayer()
        anchor.copy = copy
        onDrawWithContent {
            val row = this
            copy.record { row.drawContent() }
            drawLayer(copy)
        }
    }
}

/** The menu of [anchor], drawn over the window while it is open. */
@Composable
fun PopMenu(anchor: PopAnchor, items: @Composable () -> List<PopItem>) {
    val progress = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    // Open before it was ever drawn here: the page moved to another layout with it.
    var moved by remember { mutableStateOf(anchor.open) }
    LaunchedEffect(anchor.open) {
        if (anchor.open) {
            if (moved) anchor.follow()
            moved = false
            if (!anchor.open) return@LaunchedEffect
            shown = true
            progress.animateTo(1f, Motion.popOpen())
        } else if (shown) {
            progress.animateTo(0f, Motion.popClose())
            anchor.gone()
            shown = false
        }
    }
    if (!shown) return
    OverlayPortal {
        BackHandler(enabled = anchor.open && !LocalAppCover.current.takesInput) { if (anchor.level.isEmpty()) anchor.close() else anchor.level = anchor.level.dropLast(1) }
        PopStage(anchor, { progress.value }) { PopCard(anchor, items()) }
    }
}

/** Puts the card under or over its button and grows it from there. */
@Composable
private fun PopStage(anchor: PopAnchor, progress: () -> Float, card: @Composable () -> Unit) {
    val overlays = LocalKettuOverlays.current
    val closeLabel = KettuStrings.t("Close menu")
    val shade = if (Palette.colors.isDark) 0.44f else 0.2f
    // How far the held row steps aside for a menu that does not fit beside it.
    var aside by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { if (anchor.row != null) drawRect(Color.Black.copy(alpha = shade * progress().coerceIn(0f, 1f))) }
            .pointerInput(anchor) { detectTapGestures(onPress = { anchor.close() }) }
            .semantics {
                contentDescription = closeLabel
                onClick { anchor.close(); true }
            },
    )
    anchor.row?.let { HeldRow(it, anchor.bounds.translate(-(overlays?.origin ?: Offset.Zero)), { aside }, progress) }
    Layout(content = card, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val origin = overlays?.origin ?: Offset.Zero
        val held = anchor.row != null
        val button = anchor.bounds.translate(-origin.x, -origin.y).let {
            // The held row's card is narrower than the row, and its menu starts where the card does.
            if (held) it.copy(left = it.left + (PopSpec.HeldSide + 8.dp).toPx(), right = it.right - PopSpec.HeldSide.toPx()) else it
        }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val up = button.center.y > height / 2f
        // A whole row's menu opens under its value, at the row's end.
        val trailing = !held && (button.center.x > width / 2f || button.width > 280.dp.toPx())
        val gap = (if (held) PopSpec.HeldGap else PopSpec.Gap).toPx()
        val room = max(160.dp.toPx(), (if (up) button.top else height - button.bottom) - gap - 56.dp.toPx())
        val spare = if (held) max(0f, (if (up) height - button.bottom else button.top) - PopSpec.HeldMargin.toPx()) else 0f
        val placeable = measurables.first().measure(
            Constraints(maxWidth = max(0, width - 20.dp.roundToPx()), maxHeight = (room + spare).roundToInt().coerceAtMost(height)),
        )
        // It stays there when the next level is shorter.
        aside = if (up) max(aside, placeable.height - room) else min(aside, room - placeable.height)
        val x = if (trailing) {
            width - max(10.dp.toPx(), width - button.right - 4.dp.toPx()) - placeable.width
        } else {
            max(10.dp.toPx(), button.left - 8.dp.toPx())
        }.coerceIn(10.dp.toPx(), max(10.dp.toPx(), width - placeable.width - 10.dp.toPx()))
        val y = aside + (if (up) button.top - gap - placeable.height else button.bottom + gap)
            .coerceIn(8.dp.toPx() - aside, max(8.dp.toPx(), height - placeable.height - 8.dp.toPx() - aside))
        val pivot = TransformOrigin(
            pivotFractionX = (button.center.x - x) / placeable.width.coerceAtLeast(1),
            pivotFractionY = ((if (up) button.top else button.bottom) + aside - y) / placeable.height.coerceAtLeast(1),
        )
        layout(width, height) {
            placeable.placeWithLayer(x.roundToInt(), y.roundToInt()) {
                val p = progress()
                transformOrigin = pivot
                scaleX = 0.6f + 0.4f * p
                scaleY = 0.6f + 0.4f * p
                alpha = p.coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
    }
}

/** The row held for the menu, on a card of its own. */
@Composable
private fun HeldRow(row: PopAnchor, at: Rect, aside: () -> Float, progress: () -> Float) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(PopSpec.HeldRadius)
    val side = PopSpec.HeldSide
    val density = LocalDensity.current
    val size = with(density) { DpSize((at.width.toDp() - side * 2).coerceAtLeast(0.dp), at.height.toDp()) }
    Box(
        Modifier
            .offset { IntOffset((at.left + side.toPx()).roundToInt(), (at.top + aside() * progress().coerceIn(0f, 1f)).roundToInt()) }
            .size(size)
            .graphicsLayer { alpha = progress().coerceIn(0f, 1f) }
            .softShadow(shape, Color.Black.copy(alpha = if (colors.isDark) 0.4f else 0.14f), radius = 20.dp, y = 6.dp)
            .clip(shape)
            .background(if (colors.isDark) colors.raised else colors.card)
            .drawBehind {
                // The words keep their distance to the card's edge.
                val copy = row.copy?.takeIf { !it.isReleased && row.lifted } ?: return@drawBehind
                val fit = (this.size.width - 8.dp.toPx() + 2 * (side.toPx() - 8.dp.toPx())) / at.width
                withTransform({
                    translate((this@drawBehind.size.width - at.width * fit) / 2f, this@drawBehind.size.height * (1f - fit) / 2f)
                    scale(fit, fit, Offset.Zero)
                }) { drawLayer(copy) }
            },
    )
}

@Composable
private fun PopCard(anchor: PopAnchor, root: List<PopItem>) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(PopSpec.Radius)
    val haze = LocalKettuOverlays.current?.haze
    CompositionLocalProvider(LocalKettuHazeState provides haze) {
        Box(
            Modifier
                .softShadow(shape, Color.Black.copy(alpha = if (colors.isDark) 0.4f else 0.14f), radius = 24.dp, y = 8.dp)
                .kettuGlass(shape = shape, style = KettuGlassStyle.Popover, shadowElevation = 0.dp)
                // Taps between the rows stay in the card.
                .pointerInput(Unit) { detectTapGestures { } }
                .semantics { paneTitle = KettuStrings.t("Menu") },
        ) {
            AnimatedContent(
                targetState = anchor.level,
                transitionSpec = {
                    (fadeIn(Motion.snappy(0.2f)) togetherWith fadeOut(Motion.snappy(0.2f))) using
                        SizeTransform(clip = false) { _, _ -> Motion.snappy(0.2f) }
                },
                contentAlignment = Alignment.TopStart,
                label = "pop level",
            ) { level ->
                var title: String? = null
                var items = root
                for (index in level) {
                    val item = items.getOrNull(index) ?: break
                    val more = item.more ?: break
                    title = item.name
                    items = more
                }
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(PopSpec.Padding)
                        .width(IntrinsicSize.Max),
                ) {
                    if (title != null) PopBack(title) { anchor.level = anchor.level.dropLast(1) }
                    items.forEachIndexed { index, item ->
                        PopLine(item) { picked ->
                            if (picked.more != null) {
                                anchor.level = level + index
                            } else {
                                if (!picked.stays) anchor.close()
                                picked.action()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PopBack(title: String, onClick: () -> Unit) {
    val colors = Palette.colors
    Row(
        Modifier
            .fillMaxWidth()
            .widthIn(min = PopSpec.RowMinWidth)
            .heightIn(min = PopSpec.BackHeight)
            .clip(RoundedCornerShape(PopSpec.RowRadius))
            .clickable(onClick = onClick)
            .padding(horizontal = PopSpec.RowInset),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            KettuIconView(KettuIcon.Back, size = 15.dp, tint = colors.ink3)
        }
        Text(title, style = KettuType.button, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PopLine(item: PopItem, pick: (PopItem) -> Unit) {
    val colors = Palette.colors
    when (item.kind) {
        PopItem.Kind.Line -> Box(
            Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = PopSpec.RowInset).height(0.5.dp).background(colors.line),
        )
        PopItem.Kind.Head -> Box(
            Modifier.heightIn(min = PopSpec.HeadHeight).padding(horizontal = PopSpec.RowInset).semantics { heading() },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(item.name, style = KettuType.facts, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PopItem.Kind.Tiles -> Row(Modifier.fillMaxWidth()) {
            item.tiles.forEach { tile -> PopTile(tile, Modifier.weight(1f)) { pick(tile) } }
        }
        PopItem.Kind.Row -> PopRow(item) { pick(item) }
    }
}

@Composable
private fun PopTile(tile: PopItem, modifier: Modifier, onClick: () -> Unit) {
    val colors = Palette.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Column(
        modifier
            .widthIn(min = PopSpec.TileMinWidth)
            .heightIn(min = PopSpec.TileHeight)
            .clip(RoundedCornerShape(PopSpec.RowRadius))
            .background(if (pressed) colors.hover else Color.Transparent)
            .clickable(source, null, enabled = tile.enabled, role = Role.Button, onClick = onClick)
            .alpha(if (tile.enabled) 1f else 0.4f)
            .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        tile.icon?.let { KettuIconView(it, size = 20.dp, tint = colors.ink) }
        Text(
            tile.name,
            style = KettuType.pill.copy(fontSize = 12.sp),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PopRow(item: PopItem, onClick: () -> Unit) {
    val colors = Palette.colors
    val ink = if (item.danger) colors.danger else colors.ink
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val chosen = item.on && !item.stays
    val wash = when {
        chosen && item.danger -> colors.dangerStrong.copy(alpha = if (colors.isDark) 0.2f else 0.1f)
        chosen -> colors.selected
        pressed -> colors.hover
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .widthIn(min = PopSpec.RowMinWidth)
            .heightIn(min = PopSpec.RowHeight)
            .clip(RoundedCornerShape(PopSpec.RowRadius))
            .background(wash)
            .clickable(source, null, enabled = item.enabled, role = Role.Button, onClick = onClick)
            .semantics { if (item.on) selected = true }
            .alpha(if (item.enabled) 1f else 0.4f)
            .padding(horizontal = PopSpec.RowInset),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.art != null) {
            Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) { item.art.invoke() }
        } else if (item.icon != null) {
            Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                KettuIconView(item.icon, size = 17.dp, tint = if (item.danger) ink else colors.ink2)
            }
        }
        Text(
            item.name,
            Modifier.weight(1f),
            style = KettuType.body.copy(fontWeight = if (item.on) FontWeight.Medium else FontWeight.Normal),
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        item.value?.let {
            Text(
                it,
                Modifier.widthIn(max = 180.dp),
                style = KettuType.button.copy(fontWeight = FontWeight.Normal),
                color = if (item.warm) colors.att else colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        item.tail?.invoke()
        if (item.on) KettuIconView(KettuIcon.Check, size = 16.dp, tint = ink)
        if (item.more != null) KettuIconView(KettuIcon.ChevronRight, size = 12.dp, tint = colors.faint)
    }
}

/**
 * A control whose menu opens at it. With [primary], a tap does that and holding it opens the menu.
 * [content] draws the control; give it the shape its press should show in through [modifier].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PopButton(
    items: @Composable () -> List<PopItem>,
    modifier: Modifier = Modifier,
    primary: (() -> Unit)? = null,
    label: String? = null,
    enabled: Boolean = true,
    /** Names the menu on its page, where it then stays open as the page moves to another layout. */
    kept: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val anchor = if (kept != null) rememberKept("menu:$kept") { PopAnchor() } else rememberPopAnchor()
    val haptics = rememberKettuHaptics()
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .popAnchor(anchor)
            .combinedClickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onLongClickLabel = if (primary != null) KettuStrings.t("Show menu") else null,
                onLongClick = if (primary != null) {
                    {
                        haptics.longPress()
                        anchor.show()
                    }
                } else {
                    null
                },
                onClick = primary ?: anchor::toggle,
            )
            .kettuPressScale(pressedScale = 0.97f, enabled = enabled, interactionSource = source)
            .semantics { if (label != null) contentDescription = label },
        contentAlignment = Alignment.Center,
        content = content,
    )
    PopMenu(anchor, items)
}
