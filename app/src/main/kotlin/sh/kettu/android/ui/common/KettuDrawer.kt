package sh.kettu.android.ui.common

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.hazeSource
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuIcon
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette

// Every half sheet: a drawer that comes out of the screen's bottom edge, touching the left, right
// and bottom edges and round only at the top. Drag down, tap outside or go back to put it away,
// drag up for more when it has more. Beside a split layout it is a card hanging from the control
// that opened it.

/** How tall a drawer is. */
sealed interface DrawerHeight {
    /** As tall as its content, up to the screen. */
    data object Fit : DrawerHeight

    /** Its half height, and the height it is pulled up to when it has more. */
    data class Half(val half: Dp, val tall: Dp? = null) : DrawerHeight

    /** Everything under the status bar. */
    data object Full : DrawerHeight
}

/** Puts the drawer this is in away with its motion. */
val LocalPutAway = compositionLocalOf<() -> Unit> { {} }

/** True once the drawer is pulled up, or when it has a single height: its lists scroll then. */
val LocalDrawerPulledUp = compositionLocalOf { true }

/** What the system's bar at the bottom needs under a drawer's own list. */
val LocalDrawerBottom = compositionLocalOf { 0.dp }

/**
 * Opens [content] as a drawer while [visible]. [onClose] sets that back; the drawer then leaves with
 * its motion. In a split layout it hangs from [anchor], when given.
 */
@Composable
fun KettuDrawer(
    visible: Boolean,
    onClose: () -> Unit,
    height: DrawerHeight = DrawerHeight.Fit,
    anchor: PopAnchor? = null,
    title: String? = null,
    fill: Color = Color.Unspecified,
    content: @Composable () -> Unit,
) {
    var present by remember { mutableStateOf(false) }
    val card = LocalSplitLayout.current && anchor != null
    // Still open as the page came to this layout, it waits for the control it hangs from.
    if (visible && !present && (!card || anchor.placed)) present = true
    if (!present) return
    val ground = if (fill == Color.Unspecified) Palette.colors.desk else fill
    OverlayPortal {
        DrawerStage(
            visible = visible,
            onClose = onClose,
            onGone = { present = false },
            height = height,
            source = if (card) anchor.takeSource() else null,
            title = title,
            fill = ground,
            content = content,
        )
    }
}

/** Opens a drawer for [item] while it is set, and keeps showing the last one as it leaves. */
@Composable
fun <T : Any> KettuDrawer(
    item: T?,
    onClose: () -> Unit,
    height: DrawerHeight = DrawerHeight.Fit,
    anchor: PopAnchor? = null,
    title: String? = null,
    fill: Color = Color.Unspecified,
    content: @Composable (T) -> Unit,
) {
    val last = rememberLast(item)
    KettuDrawer(item != null, onClose, height, anchor, title, fill) { last?.let { content(it) } }
}

/** [item], or while there is none the last there was, for what still shows it as it leaves. */
@Composable
internal fun <T : Any> rememberLast(item: T?): T? {
    var last by remember { mutableStateOf(item) }
    if (item != null && last != item) last = item
    return item ?: last
}

private fun PopAnchor.takeSource(): Rect {
    coordinates?.takeIf { it.isAttached }?.let {
        val at = it.localToRoot(Offset.Zero)
        bounds = Rect(at.x, at.y, at.x + it.size.width, at.y + it.size.height)
    }
    return bounds
}

/** Where a drawer stands between gone, resting and pulled, in pixels. */
@Stable
private class DrawerMotion(private val scope: CoroutineScope) {
    /** 0 away, 1 in place. */
    val out = Animatable(0f)

    /** How far the finger has it: down is positive. */
    var pull by mutableFloatStateOf(0f)
    var size = 0
    var up by mutableStateOf(false)

    /** The height it rests at when it is not as tall as its content; negative before it is known. */
    var rest by mutableFloatStateOf(-1f)
    private var job: Job? = null

    fun run(block: suspend CoroutineScope.() -> Unit) {
        job?.cancel()
        job = scope.launch(block = block)
    }

    suspend fun settle(restTo: Float?) {
        val fromPull = pull
        val fromRest = rest
        animate(0f, 1f, animationSpec = Motion.drawerSettle()) { p, _ ->
            pull = fromPull * (1f - p)
            if (restTo != null) rest = fromRest + (restTo - fromRest) * p
        }
    }
}

@Composable
private fun DrawerStage(
    visible: Boolean,
    onClose: () -> Unit,
    onGone: () -> Unit,
    height: DrawerHeight,
    source: Rect?,
    title: String?,
    fill: Color,
    content: @Composable () -> Unit,
) {
    val colors = Palette.colors
    val density = LocalDensity.current
    val context = LocalContext.current
    val still = remember(context) { !isSystemAnimationEnabled(context) }
    val scope = rememberCoroutineScope()
    val motion = remember { DrawerMotion(scope) }
    val focus = LocalFocusManager.current
    val close by rememberUpdatedState(onClose)
    val gone by rememberUpdatedState(onGone)
    val overlays = LocalKettuOverlays.current
    val depth = LocalOverlayDepth.current
    // Fixed as it opens, so a control scrolling away does not take its card with it.
    val from = remember { source }

    LaunchedEffect(visible) {
        focus.clearFocus()
        if (visible) {
            motion.out.animateTo(1f, if (still) Motion.stillFade() else Motion.drawerOpen())
        } else {
            motion.out.animateTo(0f, if (still) Motion.stillFade() else Motion.drawerClose())
            gone()
        }
    }

    PredictiveBackHandler(enabled = visible && !LocalAppCover.current.takesInput) { progress ->
        val reach = with(density) { 90.dp.toPx() }
        try {
            progress.collect { if (from == null) motion.pull = it.progress * reach }
            close()
        } catch (cancelled: CancellationException) {
            motion.run { motion.settle(null) }
            throw cancelled
        }
    }

    val shade = if (from != null) 0.04f else if (colors.isDark) 0.44f else 0.2f
    val closeLabel = KettuStrings.t("Close")
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black.copy(alpha = shade * motion.out.value.coerceIn(0f, 1f))) }
            .pointerInput(Unit) { detectTapGestures { close() } }
            .semantics {
                contentDescription = closeLabel
                onClick { close(); true }
            },
    )

    // The page's blur is not what lies behind a drawer's own buttons.
    CompositionLocalProvider(
        LocalPutAway provides { close() },
        LocalSplitLayout provides false,
        LocalKettuHazeState provides null,
    ) {
        if (from != null) {
            val origin = overlays?.origin ?: Offset.Zero
            DrawerCard(from.translate(-origin.x, -origin.y), motion, height, title, fill, overlays, depth, content)
        } else {
            DrawerSheet(motion, still, height, title, fill, overlays, depth, close, content)
        }
    }
}

@Composable
private fun DrawerCard(
    from: Rect,
    motion: DrawerMotion,
    height: DrawerHeight,
    title: String?,
    fill: Color,
    overlays: KettuOverlays?,
    depth: Int,
    content: @Composable () -> Unit,
) {
    val colors = Palette.colors
    val shape = RoundedCornerShape(DrawerSpec.CardRadius)
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.ime)
            .layout { measurable, constraints ->
                val margin = DrawerSpec.CardMargin.toPx()
                val width = DrawerSpec.CardWidth.roundToPx().coerceAtMost(constraints.maxWidth - (2 * margin).roundToInt())
                var x = from.left
                if (x + width > constraints.maxWidth - margin) x = from.right - width
                x = x.coerceIn(margin, max(margin, constraints.maxWidth - width - margin))
                // A control low in the window opens its card from the middle instead of off its edge.
                val below = from.bottom + DrawerSpec.CardGap.toPx()
                val y = if (below > constraints.maxHeight * 0.6f) max(24.dp.toPx(), constraints.maxHeight * 0.24f) else below
                val room = (constraints.maxHeight - y - 24.dp.toPx()).roundToInt().coerceAtLeast(120)
                val wanted = when (height) {
                    DrawerHeight.Fit -> null
                    DrawerHeight.Full -> room
                    is DrawerHeight.Half -> (height.tall ?: height.half).roundToPx().coerceAtMost(room)
                }
                val placeable = measurable.measure(
                    if (wanted == null) Constraints(width, width, 0, room) else Constraints.fixed(width, wanted),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeWithLayer(x.roundToInt(), y.roundToInt()) {
                        val p = motion.out.value
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = 0.9f + 0.1f * p
                        scaleY = 0.9f + 0.1f * p
                        alpha = p.coerceIn(0f, 1f)
                    }
                }
            }
            .softShadow(shape, Color.Black.copy(alpha = if (colors.isDark) 0f else 0.2f), radius = 20.dp, y = 8.dp)
            .then(if (overlays != null) Modifier.hazeSource(overlays.haze, zIndex = depth.toFloat()) else Modifier)
            .clip(shape)
            .background(fill)
            .border(0.5.dp, colors.ink.copy(alpha = 0.1f), shape)
            .pointerInput(Unit) { detectTapGestures { } }
            .semantics { if (title != null) paneTitle = title },
    ) {
        CompositionLocalProvider(LocalDrawerPulledUp provides true, LocalDrawerBottom provides 0.dp) {
            if (height == DrawerHeight.Fit) Column(Modifier.verticalScroll(rememberScrollState())) { content() } else content()
        }
    }
}

@Composable
private fun DrawerSheet(
    motion: DrawerMotion,
    still: Boolean,
    height: DrawerHeight,
    title: String?,
    fill: Color,
    overlays: KettuOverlays?,
    depth: Int,
    close: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = Palette.colors
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val tall = (height as? DrawerHeight.Half)?.tall
    val hasMore = tall != null
    val fit = height == DrawerHeight.Fit
    val shape = RoundedCornerShape(topStart = DrawerSpec.Radius, topEnd = DrawerSpec.Radius)
    val imeUp = WindowInsets.ime.asPaddingValues().calculateBottomPadding() > 0.dp
    val bottom = if (imeUp) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    fun wanted(up: Boolean): Float? = when (height) {
        is DrawerHeight.Half -> with(density) { ((if (up) height.tall else null) ?: height.half).toPx() }
        else -> null
    }
    // A list growing under the drawer changes what it rests at.
    LaunchedEffect(height) {
        val next = wanted(motion.up) ?: return@LaunchedEffect
        if (motion.rest < 0f) motion.rest = next else motion.run { motion.settle(next) }
    }
    if (motion.rest < 0f) wanted(motion.up)?.let { motion.rest = it }

    fun drag(by: Float) {
        motion.pull += by
    }

    fun settle(velocity: Float) {
        val pull = motion.pull
        // Where the finger's throw would land.
        val thrown = with(density) { (pull + velocity * 0.25f).toDp().value }
        if (thrown > DrawerSpec.CloseThrow && !(hasMore && motion.up)) {
            val size = motion.size.coerceAtLeast(1)
            scope.launch {
                motion.out.snapTo((1f - max(0f, pull) / size).coerceIn(0f, 1f))
                motion.pull = 0f
                close()
            }
            return
        }
        if (hasMore) {
            val next = if (thrown > DrawerSpec.LowerThrow) false else if (thrown < DrawerSpec.RaiseThrow) true else motion.up
            // What the finger already raised stays raised as it settles.
            if (pull < 0f && !motion.up) {
                motion.rest -= pull
                motion.pull = 0f
            }
            motion.up = next
        }
        motion.run { motion.settle(wanted(motion.up)) }
    }

    val scroll = remember(hasMore) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val y = available.y
                if (hasMore && !motion.up) {
                    drag(y)
                    return available
                }
                val pull = motion.pull
                val taken = when {
                    pull > 0f && y < 0f -> max(y, -pull)
                    pull < 0f && y > 0f -> minOf(y, -pull)
                    else -> return Offset.Zero
                }
                drag(taken)
                return Offset(0f, taken)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
                drag(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (motion.pull == 0f && !(hasMore && !motion.up)) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = DrawerSpec.TopGap)
            .windowInsetsPadding(WindowInsets.ime),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val room = constraints.maxHeight
                    val lift = max(0f, -motion.pull) * (if (hasMore && !motion.up) 1f else 0.125f)
                    val placeable = if (fit) {
                        val natural = measurable.measure(constraints.copy(minHeight = 0, maxHeight = room))
                        natural
                    } else {
                        val rest = if (height == DrawerHeight.Full) room.toFloat() else minOf(motion.rest, room.toFloat())
                        val tallest = room + 24.dp.toPx()
                        measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity).let {
                            val h = minOf(rest + lift, tallest).roundToInt().coerceAtLeast(120.dp.roundToPx().coerceAtMost(room))
                            Constraints(constraints.maxWidth, constraints.maxWidth, h, h)
                        })
                    }
                    val h = if (fit) placeable.height + lift.roundToInt() else placeable.height
                    motion.size = h
                    layout(placeable.width, h) { placeable.place(0, 0) }
                }
                .graphicsLayer {
                    val p = motion.out.value
                    translationY = max(0f, motion.pull) + if (still) 0f else (1f - p) * motion.size
                    if (still) alpha = p.coerceIn(0f, 1f)
                }
                .softShadow(shape, Color.Black.copy(alpha = if (colors.isDark) 0f else 0.1f), radius = 20.dp, y = (-4).dp)
                // The ground runs on below the edge, so a drawer springing past its place shows no gap.
                .drawBehind {
                    val r = CornerRadius(DrawerSpec.Radius.toPx())
                    val path = Path().apply {
                        addRoundRect(
                            RoundRect(0f, 0f, size.width, size.height + 120.dp.toPx(), topLeftCornerRadius = r, topRightCornerRadius = r),
                        )
                    }
                    drawPath(path, fill)
                }
                .then(if (overlays != null) Modifier.hazeSource(overlays.haze, zIndex = depth.toFloat()) else Modifier)
                .clip(shape)
                .background(fill)
                .then(if (colors.isDark) Modifier.border(0.5.dp, Color.White.copy(alpha = 0.1f), shape) else Modifier)
                .pointerInput(Unit) { detectTapGestures { } }
                .nestedScroll(scroll)
                .draggable(
                    state = rememberDraggableState { drag(it) },
                    orientation = Orientation.Vertical,
                    onDragStopped = { settle(it) },
                )
                .semantics {
                    if (title != null) paneTitle = title
                    dismiss { close(); true }
                },
        ) {
            CompositionLocalProvider(
                LocalDrawerPulledUp provides (!hasMore || motion.up),
                LocalDrawerBottom provides bottom,
            ) {
                val sides = WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal)
                Box(Modifier.windowInsetsPadding(sides)) {
                    if (fit) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = bottom)) { content() }
                    } else {
                        content()
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = DrawerSpec.GrabberTop)
                    .size(DrawerSpec.GrabberWidth, DrawerSpec.GrabberHeight)
                    .clip(CircleShape)
                    .background(colors.ink.copy(alpha = 0.22f)),
            )
        }
    }
}

/** A drawer's title bar: a round close button, the title in the middle and what goes at the end. */
@Composable
fun DrawerBar(title: String, modifier: Modifier = Modifier, trail: @Composable RowScope.() -> Unit = {}) {
    val putAway = LocalPutAway.current
    Box(
        modifier.fillMaxWidth().padding(start = 15.dp, end = 15.dp, top = 17.dp, bottom = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title,
            Modifier.padding(horizontal = 80.dp).semantics { heading() },
            style = KettuType.navTitle,
            color = Palette.colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton(KettuIcon.Close, KettuStrings.t("Close"), onClick = putAway)
            Spacer(Modifier.weight(1f))
            trail()
        }
    }
}

/** The round glass button of top bars and drawers. */
@Composable
fun GlassButton(
    icon: KettuIcon,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    onClick: () -> Unit,
) {
    KettuGlassIconButton(
        icon = icon,
        contentDescription = label,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        visualSize = BarSpec.GlassButton,
        touchSize = 44.dp,
        iconSize = BarSpec.GlassIcon,
        tint = tint,
    )
}

/** Icon buttons that share one glass capsule, such as the top bar's usage and search. */
@Composable
fun GlassGroup(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.kettuGlass(shape = CircleShape, shadowElevation = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
