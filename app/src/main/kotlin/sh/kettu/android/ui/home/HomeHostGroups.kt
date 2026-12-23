package sh.kettu.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import sh.kettu.android.app.HostModel
import sh.kettu.android.app.HostUiState
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.android.ui.common.KettuHaptics
import sh.kettu.android.ui.common.kettuShadow
import sh.kettu.android.ui.common.rememberKettuHaptics
import sh.kettu.kit.model.HomeProjectLayout
import sh.kettu.kit.model.HomeProjectSort
import sh.kettu.kit.model.HomeProjectSorter
import sh.kettu.kit.model.HomeSequenceOrder
import sh.kettu.kit.remote.HostReach
import sh.kettu.kit.remote.Relay

// ============================================================================
// 首页按电脑分组模型、快照计算、H1 分组头、M1 配置菜单与双模式拖拽排序组件
// （1:1 对齐 iOS HomeHostGroups.swift）
// ============================================================================

/** 首页按电脑分组时，单台电脑下整理完毕的展示数据。 */
@Immutable
internal data class HomeHostProjectGroup(
    val host: HostModel,
    val hostState: HostUiState,
    /** 当前展示的项目行（已按排序偏好与空项目开关整理）。 */
    val items: List<HomeProject>,
    /** 因关闭「显示空项目」而被隐藏的空项目数。 */
    val hiddenEmptyCount: Int,
    /** 该电脑下可见非 `No project` 的项目数量（供组头展示计数）。 */
    val visibleProjectCount: Int,
    /** 该电脑下所有项目累计待审批数量（供折叠态摘要使用）。 */
    val waitingCount: Int,
    /** 该电脑下所有项目累计运行中数量（供折叠态摘要使用）。 */
    val runningCount: Int,
    /** 该电脑下最新活跃时间戳（供按最近活跃排序主机组使用）。 */
    val latestActivity: Double,
) {
    val id: String get() = host.id
}

/** 首页项目区的完整计算快照，统一支撑按电脑分组、平铺列表与编辑排序。 */
@Immutable
internal data class HomeProjectsSnapshot(
    /** 按电脑分组后的列表（多机 + 按电脑分组时渲染）。 */
    val groups: List<HomeHostProjectGroup>,
    /** 平铺或单机视图展示的项目列表（已应用排序与空项目过滤）。 */
    val flatItems: List<HomeProject>,
    /** 平铺编辑排序时使用的全量跨机项目列表（包含空项目与 No project，均支持跨机自由拖拽）。 */
    val allFlatEditableItems: List<HomeProject>,
    /** 标题行展示的可见项目数（不含 No project）。 */
    val visibleProjectCount: Int,
    /** 因关闭「显示空项目」而被隐藏的空项目总数。 */
    val hiddenEmptyCount: Int,
    /** 当前视图内用于计算活跃状态的所有已展示项目。 */
    val allDisplayedItems: List<HomeProject>,
) {
    companion object {
        /** 根据当前可见主机与用户展示偏好构建首页项目快照。 */
        fun build(
            hostPairs: List<Pair<HostModel, HostUiState>>,
            several: Boolean,
            layout: HomeProjectLayout,
            sort: HomeProjectSort,
            showEmpty: Boolean,
            flatOrder: List<String>,
            shownBotIds: Set<String> = emptySet(),
        ): HomeProjectsSnapshot {
            val grouped = several && layout == HomeProjectLayout.COMPUTER

            // 1. 组装每台主机的分组模型（各主机内先按桌面 project.order，再按当前排序策略整理）
            val rawGroups = ArrayList<HomeHostProjectGroup>(hostPairs.size)
            val allRawItems = ArrayList<HomeProject>()
            for ((host, state) in hostPairs) {
                val hostRows = HomeProject.rowsForHost(host, state, shownBotIds)
                allRawItems.addAll(hostRows)
                val sortedHostRows = HomeProjectSorter.sortProjects(
                    items = hostRows,
                    sort = sort,
                    keepNoProjectFirstInCustom = true,
                    descriptor = { it.sortable },
                )
                val filtered = if (showEmpty) sortedHostRows else sortedHostRows.filterNot { it.isEmptyProject }
                val hiddenCount = sortedHostRows.size - filtered.size
                val waiting = hostRows.sumOf { it.waitingCount }
                val running = hostRows.sumOf { it.runningCount }
                val latest = hostRows.maxOfOrNull { it.updatedAt } ?: 0.0
                rawGroups.add(
                    HomeHostProjectGroup(
                        host = host,
                        hostState = state,
                        items = filtered,
                        hiddenEmptyCount = hiddenCount,
                        visibleProjectCount = filtered.count { it.project != null },
                        waitingCount = waiting,
                        runningCount = running,
                        latestActivity = latest,
                    ),
                )
            }

            val orderedGroups = HomeProjectSorter.sortHosts(
                hosts = rawGroups,
                sort = sort,
                name = { it.hostState.name },
                latestActivity = { it.latestActivity },
            )

            // 2. 组装平铺 / 单机列表
            // 多机平铺：先应用本机跨机自定义序列 `flatOrder`（无记录时自然沿用主机顺序 + 各机桌面序），再按 `sort` 排序；
            // 单机视角：保留该机桌面顺序，`No project` 在自定义序下保持首位。
            val baseFlatAll = if (several) {
                HomeSequenceOrder.ordered(allRawItems, savedOrder = flatOrder) { it.id }
            } else {
                allRawItems
            }
            val sortedFlatAll = if (sort == HomeProjectSort.CUSTOM) {
                // Only here do the pinned projects come before the others.
                baseFlatAll.sortedBy { if (it.project == null) 0 else if (it.isPinned) 1 else 2 }
            } else {
                HomeProjectSorter.sortProjects(
                    items = baseFlatAll,
                    sort = sort,
                    keepNoProjectFirstInCustom = true,
                    descriptor = { it.sortable },
                )
            }
            val flatVisible = if (showEmpty) sortedFlatAll else sortedFlatAll.filterNot { it.isEmptyProject }
            val hiddenEmpty = sortedFlatAll.size - flatVisible.size

            val displayed = if (grouped) orderedGroups.flatMap { it.items } else flatVisible
            val visibleCount = if (grouped) {
                orderedGroups.sumOf { it.visibleProjectCount }
            } else {
                flatVisible.count { it.project != null }
            }

            return HomeProjectsSnapshot(
                groups = orderedGroups,
                flatItems = flatVisible,
                allFlatEditableItems = sortedFlatAll,
                visibleProjectCount = visibleCount,
                hiddenEmptyCount = hiddenEmpty,
                allDisplayedItems = displayed,
            )
        }
    }
}

/** 主机在 `homeFolds` 中的折叠键，避免与会话/任务 ID 冲突。 */
internal fun homeHostFoldKey(hostId: String): String = "host:$hostId"

/** 首页分组头右侧使用的超简短连接状态文案，防止挤压长电脑名。 */
internal fun HostUiState.compactHeaderConnection(nowMs: Long = System.currentTimeMillis()): String {
    if (needsKettuUpdate) return KettuStrings.t("Update needed")
    if (linkVisual != HostLinkVisual.Online && isActivelyRestartingForUpdate(nowMs)) {
        return KettuStrings.t("Updating…")
    }
    return when (effectiveLinkVisual(nowMs)) {
        HostLinkVisual.Online -> when (reach) {
            is HostReach.Direct -> KettuStrings.t("LAN")
            is HostReach.Relay -> KettuStrings.t("Relay")
            else -> KettuStrings.t("Online")
        }
        HostLinkVisual.Connecting -> KettuStrings.t("Connecting…")
        HostLinkVisual.Reconnecting -> KettuStrings.t("Reconnecting")
        HostLinkVisual.Failed -> KettuStrings.t("Can’t connect")
        HostLinkVisual.Offline -> {
            val since = lastOnlineMs ?: disconnectedAtMs
            if (since != null && since > 0L) {
                KettuStrings.tf("Offline · %@", formatShortAgo(since.toDouble(), nowMs))
            } else {
                KettuStrings.t("Offline")
            }
        }
    }
}

/** Minimal immutable layout slot for a visible item in a vertical reorderable list. */
internal data class VerticalDragItemSlot(
    val key: String,
    val index: Int,
    val offset: Int,
    val size: Int,
) {
    val bottom: Int get() = offset + size
    val center: Float get() = offset + size / 2f
}

/** Immutable snapshot of the list viewport and visible items used for drag-reorder math. */
internal data class VerticalDragLayoutSnapshot(
    val visibleItems: List<VerticalDragItemSlot>,
    val viewportStartOffset: Int,
    val viewportEndOffset: Int,
)

private fun LazyListLayoutInfo.toVerticalDragLayoutSnapshot(): VerticalDragLayoutSnapshot =
    VerticalDragLayoutSnapshot(
        visibleItems = visibleItemsInfo.mapNotNull { info ->
            val key = info.key as? String ?: return@mapNotNull null
            VerticalDragItemSlot(
                key = key,
                index = info.index,
                offset = info.offset,
                size = info.size,
            )
        },
        viewportStartOffset = viewportStartOffset,
        viewportEndOffset = viewportEndOffset,
    )

/**
 * Group-isolated vertical drag-to-reorder state machine for [LazyColumn]:
 * - Supports live in-place reordering within isolated groups (per-host pinned/unpinned buckets or
 *   flat cross-host project lists) inside a single [LazyColumn].
 * - Maintains a local [workingOrder] during the gesture and commits once on release to avoid
 *   mid-drag RPC churn.
 * - Waits for Compose layout to reflect a swap before evaluating further swaps so downward and
 *   upward drags never reverse themselves against stale pre-recomposition [LazyListLayoutInfo].
 * - Supports edge auto-scroll with visual offset compensation near the top and bottom viewport edges.
 */
@Stable
internal class VerticalDragReorderState internal constructor(
    private val layoutSnapshot: () -> VerticalDragLayoutSnapshot,
    private val pinViewport: () -> Unit,
    private val onStartHaptic: () -> Unit,
    private val onSwapHaptic: () -> Unit,
) {
    constructor(
        listState: LazyListState,
        haptics: KettuHaptics,
    ) : this(
        layoutSnapshot = { listState.layoutInfo.toVerticalDragLayoutSnapshot() },
        pinViewport = {
            listState.requestScrollToItem(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
            )
        },
        onStartHaptic = { haptics.threshold() },
        onSwapHaptic = { haptics.segmentTick() },
    )

    /** Currently dragged group identifier (restricts swaps strictly within the group). */
    var activeGroupKey by mutableStateOf<String?>(null)
        private set

    /** Currently dragged LazyColumn item key. */
    var draggingItemKey by mutableStateOf<String?>(null)
        private set

    /** Live visual key order for the active group during an ongoing drag. */
    var workingOrder by mutableStateOf<List<String>?>(null)
        private set

    /** Where the dragged row is drawn from its place at [placedTop], which the next layout gives it. */
    var dragOffsetY by mutableFloatStateOf(0f)
        private set

    /** Viewport edge auto-scroll velocity (px/frame; negative scrolls up, positive scrolls down). */
    var overscrollVelocity by mutableFloatStateOf(0f)
        private set

    private var initialOrder: List<String> = emptyList()
    private var commitCallback: ((fromIndex: Int, toIndex: Int, initial: List<String>, final: List<String>) -> Unit)? = null
    private var awaitingLayoutSync: Boolean = false

    /** The top of the dragged row's place in the list. With [dragOffsetY] it makes where the finger holds the row. */
    private var placedTop by mutableFloatStateOf(0f)
    private var pendingLayoutOffsetShift: Float = 0f

    /** Reorders [items] according to [workingOrder] when [groupKey] is active; returns [items] otherwise. */
    fun <T> orderedForGroup(
        groupKey: String,
        items: List<T>,
        itemKeyOf: (T) -> String,
    ): List<T> {
        if (activeGroupKey != groupKey) return items
        val live = workingOrder ?: return items
        val map = items.associateBy(itemKeyOf)
        val reordered = ArrayList<T>(items.size)
        for (key in live) {
            map[key]?.let { reordered.add(it) }
        }
        // Fallback: append any items that arrived mid-drag so nothing disappears.
        if (reordered.size < items.size) {
            val present = live.toHashSet()
            for (item in items) {
                if (itemKeyOf(item) !in present) reordered.add(item)
            }
        }
        return reordered
    }

    /** Starts a vertical drag-to-reorder gesture for [itemKey] within [groupKey]. */
    fun startDrag(
        groupKey: String,
        itemKey: String,
        groupItemKeys: List<String>,
        onCommit: (fromIndex: Int, toIndex: Int, initial: List<String>, final: List<String>) -> Unit,
    ) {
        if (groupItemKeys.size <= 1 || itemKey !in groupItemKeys) return
        activeGroupKey = groupKey
        draggingItemKey = itemKey
        initialOrder = groupItemKeys
        workingOrder = groupItemKeys
        dragOffsetY = 0f
        placedTop = layoutSnapshot().visibleItems.firstOrNull { it.key == itemKey }?.offset?.toFloat() ?: 0f
        overscrollVelocity = 0f
        awaitingLayoutSync = false
        pendingLayoutOffsetShift = 0f
        commitCallback = onCommit
        onStartHaptic()
    }

    /** Applies a pointer vertical drag delta and checks for neighbor midpoint crossing. */
    fun onDragDelta(deltaY: Float, edgeThresholdPx: Float) {
        if (draggingItemKey == null) return
        dragOffsetY += deltaY
        checkSwapAndOverscroll(edgeThresholdPx)
    }

    /** Compensates visual offset after edge auto-scroll consumes [consumedY] px and re-checks swaps. */
    fun onAutoScrolled(consumedY: Float, edgeThresholdPx: Float) {
        if (draggingItemKey == null || consumedY == 0f) return
        dragOffsetY += consumedY
        placedTop -= consumedY
        checkSwapAndOverscroll(edgeThresholdPx)
    }

    /**
     * How far the dragged row is drawn from where the list has it now. Read while drawing, so the row
     * stays under the finger in the very frame the rows above it fold and the list moves up.
     */
    fun translation(): Float {
        val top = layoutSnapshot().visibleItems.firstOrNull { it.key == draggingItemKey }?.offset ?: return dragOffsetY
        return placedTop + dragOffsetY - top
    }

    /** Looks at the list again after each layout, which a swap or a folded row above changes. */
    fun onFrame(edgeThresholdPx: Float) {
        if (draggingItemKey == null) return
        checkSwapAndOverscroll(edgeThresholdPx)
    }

    /** Ends the active drag session and invokes the commit callback when the item moved. */
    fun endDrag(cancelled: Boolean = false) {
        val draggedKey = draggingItemKey
        val finalList = workingOrder
        val startList = initialOrder
        val commit = commitCallback

        activeGroupKey = null
        draggingItemKey = null
        workingOrder = null
        dragOffsetY = 0f
        overscrollVelocity = 0f
        awaitingLayoutSync = false
        pendingLayoutOffsetShift = 0f
        initialOrder = emptyList()
        commitCallback = null

        if (!cancelled && draggedKey != null && finalList != null && commit != null) {
            val fromIndex = startList.indexOf(draggedKey)
            val toIndex = finalList.indexOf(draggedKey)
            if (fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex) {
                commit(fromIndex, toIndex, startList, finalList)
            }
        }
    }

    private fun checkSwapAndOverscroll(edgeThresholdPx: Float) {
        val draggedKey = draggingItemKey ?: return
        val order = workingOrder ?: return
        val snapshot = layoutSnapshot()
        val visible = snapshot.visibleItems
        val currentInfo = visible.firstOrNull { it.key == draggedKey }
        if (currentInfo == null) {
            overscrollVelocity = 0f
            return
        }
        val currentIdx = order.indexOf(draggedKey)
        if (currentIdx < 0) return

        val layoutSynced = isLayoutSyncedWithOrder(visible, order)
        if (awaitingLayoutSync) {
            if (!layoutSynced) {
                // Layout still reflects pre-swap slot offsets; keep edge overscroll accurate with
                // the projected post-swap top and wait for Compose to finish laying out the swap.
                val projectedTop = currentInfo.offset + pendingLayoutOffsetShift + dragOffsetY
                updateOverscrollVelocity(
                    draggedTop = projectedTop,
                    draggedBottom = projectedTop + currentInfo.size,
                    viewportStart = snapshot.viewportStartOffset.toFloat(),
                    viewportEnd = snapshot.viewportEndOffset.toFloat(),
                    edgeThresholdPx = edgeThresholdPx,
                )
                return
            }
            awaitingLayoutSync = false
            pendingLayoutOffsetShift = 0f
        } else if (!layoutSynced) {
            return
        }
        dragOffsetY += placedTop - currentInfo.offset
        placedTop = currentInfo.offset.toFloat()

        val draggedTop = currentInfo.offset + dragOffsetY
        val draggedBottom = draggedTop + currentInfo.size
        val draggedCenter = draggedTop + currentInfo.size / 2f

        // Evaluate at most one swap direction against the current layout pass; checking the
        // opposite direction immediately against stale pre-recomposition offsets would undo a
        // downward swap on the spot.
        val swappedDown = if (currentIdx < order.lastIndex) {
            val nextKey = order[currentIdx + 1]
            val nextInfo = visible.firstOrNull { it.key == nextKey }
            if (nextInfo != null && nextInfo.index > currentInfo.index && draggedCenter > nextInfo.center) {
                val layoutShift = (nextInfo.bottom - currentInfo.bottom).toFloat()
                swapInWorkingOrder(
                    from = currentIdx,
                    to = currentIdx + 1,
                    layoutShift = layoutShift,
                )
                true
            } else {
                false
            }
        } else {
            false
        }

        if (!swappedDown && currentIdx > 0) {
            val prevKey = order[currentIdx - 1]
            val prevInfo = visible.firstOrNull { it.key == prevKey }
            if (prevInfo != null && prevInfo.index < currentInfo.index && draggedCenter < prevInfo.center) {
                val layoutShift = -(currentInfo.offset - prevInfo.offset).toFloat()
                swapInWorkingOrder(
                    from = currentIdx,
                    to = currentIdx - 1,
                    layoutShift = layoutShift,
                )
            }
        }

        updateOverscrollVelocity(
            draggedTop = draggedTop,
            draggedBottom = draggedBottom,
            viewportStart = snapshot.viewportStartOffset.toFloat(),
            viewportEnd = snapshot.viewportEndOffset.toFloat(),
            edgeThresholdPx = edgeThresholdPx,
        )
    }

    private fun isLayoutSyncedWithOrder(
        visible: List<VerticalDragItemSlot>,
        order: List<String>,
    ): Boolean {
        val rankByKey = HashMap<String, Int>(order.size * 2)
        order.forEachIndexed { idx, key -> rankByKey[key] = idx }
        val orderedVisible = if (isSortedByIndex(visible)) visible else visible.sortedBy { it.index }
        var previousRank = -1
        for (slot in orderedVisible) {
            val rank = rankByKey[slot.key] ?: continue
            if (rank <= previousRank) return false
            previousRank = rank
        }
        return true
    }

    private fun isSortedByIndex(slots: List<VerticalDragItemSlot>): Boolean {
        for (i in 1 until slots.size) {
            if (slots[i].index < slots[i - 1].index) return false
        }
        return true
    }

    private fun updateOverscrollVelocity(
        draggedTop: Float,
        draggedBottom: Float,
        viewportStart: Float,
        viewportEnd: Float,
        edgeThresholdPx: Float,
    ) {
        if (edgeThresholdPx <= 0f) {
            overscrollVelocity = 0f
            return
        }
        overscrollVelocity = when {
            draggedTop < viewportStart + edgeThresholdPx -> {
                val ratio = ((viewportStart + edgeThresholdPx - draggedTop) / edgeThresholdPx).coerceIn(0f, 1f)
                -ratio * 18f
            }
            draggedBottom > viewportEnd - edgeThresholdPx -> {
                val ratio = ((draggedBottom - (viewportEnd - edgeThresholdPx)) / edgeThresholdPx).coerceIn(0f, 1f)
                ratio * 18f
            }
            else -> 0f
        }
    }

    private fun swapInWorkingOrder(from: Int, to: Int, layoutShift: Float) {
        val current = workingOrder ?: return
        if (from !in current.indices || to !in current.indices || from == to) return
        val next = current.toMutableList()
        val moved = next.removeAt(from)
        next.add(to, moved)
        workingOrder = next
        dragOffsetY -= layoutShift
        placedTop += layoutShift
        awaitingLayoutSync = true
        pendingLayoutOffsetShift = layoutShift
        // Pin first visible item anchor so swapping row 0 does not jump LazyColumn's scroll position.
        pinViewport()
        onSwapHaptic()
    }
}

/** Creates and drives [VerticalDragReorderState]'s per-frame layout sync and edge auto-scroll loop. */
@Composable
internal fun rememberVerticalDragReorderState(
    listState: LazyListState,
): VerticalDragReorderState {
    val haptics = rememberKettuHaptics()
    val density = LocalDensity.current
    val edgeThresholdPx = remember(density) { with(density) { 68.dp.toPx() } }
    val state = remember(listState, haptics) { VerticalDragReorderState(listState, haptics) }

    LaunchedEffect(state.draggingItemKey) {
        if (state.draggingItemKey == null) return@LaunchedEffect
        while (state.draggingItemKey != null) {
            withFrameNanos { }
            state.onFrame(edgeThresholdPx)
            val speed = state.overscrollVelocity
            if (speed != 0f) {
                val consumed = listState.scrollBy(speed)
                if (consumed != 0f) {
                    state.onAutoScrolled(consumed, edgeThresholdPx)
                }
            }
        }
    }
    return state
}

/** What a touch on a row has come to before it counts as held. */
internal enum class RowPress { Down, Tapped, GivenUp }

/**
 * A finger lifted where it came down taps the row, unless the list took the touch, as it does with
 * the one that puts the buttons of another row away; [moved] past [slop] it scrolls or swipes.
 */
internal fun rowPress(pressed: Boolean, taken: Boolean, moved: Float, slop: Float): RowPress = when {
    !pressed -> if (taken) RowPress.GivenUp else RowPress.Tapped
    moved > slop -> RowPress.GivenUp
    else -> RowPress.Down
}

/**
 * Visual lift & direct in-place hold-and-drag reorder container for Home project rows.
 *
 * - Tap opens/toggles the row.
 * - Moving before the long-press timeout yields to `LazyColumn` scrolling and `SwipeRevealRow`.
 * - Holding without moving past drag threshold opens [onLongPressMenu].
 * - Holding and dragging vertically when [dragEnabled] is true lifts the row and swaps slots live
 *   within [groupKey] via [reorderState], committing on release.
 */
internal fun Modifier.inPlaceHoldDragProject(
    itemKey: String,
    groupKey: String,
    groupItemKeys: List<String>,
    dragEnabled: Boolean,
    reorderState: VerticalDragReorderState,
    onTap: () -> Unit,
    onLongPressMenu: () -> Unit,
    onMenuCancel: () -> Unit,
    press: MutableInteractionSource,
    onCommit: (fromIndex: Int, toIndex: Int, initial: List<String>, final: List<String>) -> Unit,
    onAccessibilityStep: ((delta: Int) -> Unit)? = null,
): Modifier = composed {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val edgeThresholdPx = remember(density) { with(density) { 68.dp.toPx() } }
    val latestGroupKey by rememberUpdatedState(groupKey)
    val latestGroupKeys by rememberUpdatedState(groupItemKeys)
    val latestDragEnabled by rememberUpdatedState(dragEnabled)
    val latestOnTap by rememberUpdatedState(onTap)
    val latestOnLongPressMenu by rememberUpdatedState(onLongPressMenu)
    val latestOnMenuCancel by rememberUpdatedState(onMenuCancel)
    val latestOnCommit by rememberUpdatedState(onCommit)
    val pressScope = rememberCoroutineScope()

    val a11yModifier = if (dragEnabled && onAccessibilityStep != null && groupItemKeys.size > 1) {
        val currentIdx = groupItemKeys.indexOf(itemKey)
        val actions = buildList {
            if (currentIdx > 0) {
                add(CustomAccessibilityAction(KettuStrings.t("Move up")) { onAccessibilityStep(-1); true })
            }
            if (currentIdx in 0 until groupItemKeys.lastIndex) {
                add(CustomAccessibilityAction(KettuStrings.t("Move down")) { onAccessibilityStep(1); true })
            }
        }
        Modifier.semantics { customActions = actions }
    } else {
        Modifier
    }

    this
        .pointerInput(itemKey) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val touchSlop = viewConfiguration.touchSlop
                var releasedBeforeLongPress = false
                var movedBeforeLongPress = false
                val interaction = PressInteraction.Press(down.position)
                // Shown once the finger rests, so a scroll does not flash each row it starts on.
                val pressing = pressScope.launch {
                    delay(80)
                    press.emit(interaction)
                }
                fun release() {
                    val shown = pressing.isCompleted
                    pressing.cancel()
                    if (shown) pressScope.launch { press.emit(PressInteraction.Release(interaction)) }
                }

                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val moved = change.position - down.position
                        when (rowPress(change.pressed, change.isConsumed, maxOf(abs(moved.x), abs(moved.y)), touchSlop)) {
                            RowPress.Down -> continue
                            RowPress.Tapped -> releasedBeforeLongPress = true
                            RowPress.GivenUp -> movedBeforeLongPress = true
                        }
                        if (!change.pressed) change.consume()
                        break
                    }
                }

                release()
                if (releasedBeforeLongPress) {
                    latestOnTap()
                    return@awaitEachGesture
                }
                if (movedBeforeLongPress) {
                    return@awaitEachGesture
                }

                // Long-press threshold reached while held stationary.
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                latestOnLongPressMenu()
                if (!latestDragEnabled || latestGroupKeys.size <= 1) return@awaitEachGesture

                var dragStarted = false
                var accumDy = 0f
                val dragTriggerSlop = touchSlop * 0.7f
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (dragStarted) reorderState.endDrag(cancelled = false)
                            break
                        }
                        val dy = change.position.y - change.previousPosition.y
                        if (!dragStarted) {
                            accumDy += dy
                            if (abs(change.position.y - down.position.y) > dragTriggerSlop) {
                                dragStarted = true
                                latestOnMenuCancel()
                                change.consume()
                                reorderState.startDrag(
                                    groupKey = latestGroupKey,
                                    itemKey = itemKey,
                                    groupItemKeys = latestGroupKeys,
                                    onCommit = latestOnCommit,
                                )
                                reorderState.onDragDelta(accumDy, edgeThresholdPx)
                            }
                        } else {
                            change.consume()
                            reorderState.onDragDelta(dy, edgeThresholdPx)
                        }
                    }
                } finally {
                    if (dragStarted && reorderState.draggingItemKey == itemKey) {
                        reorderState.endDrag(cancelled = true)
                    }
                }
            }
        }
        .then(a11yModifier)
}

/** Lifts the row being moved over the others; put it on the list's own item. */
@Composable
internal fun Modifier.liftedWhileMoved(state: VerticalDragReorderState, itemKey: String): Modifier {
    if (state.draggingItemKey != itemKey) return this
    val shape = RoundedCornerShape(14.dp)
    return this
        .zIndex(10f)
        .graphicsLayer { translationY = state.translation() }
        .kettuShadow(
            elevation = 8.dp,
            shape = shape,
            ambientAlphaLight = 0.08f,
            spotAlphaLight = 0.16f,
            ambientAlphaDark = 0.30f,
            spotAlphaDark = 0.50f,
        )
        .clip(shape)
        .background(Palette.colors.card)
}
