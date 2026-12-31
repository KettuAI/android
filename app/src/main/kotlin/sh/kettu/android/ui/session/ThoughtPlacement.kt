package sh.kettu.android.ui.session

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal val ExpandedThoughtPadding = 3.dp

internal class ThoughtViewport(
    private val state: LazyListState,
    private val detachFromBottom: () -> Unit,
) {
    var list: LayoutCoordinates? = null
    var topInsetPx by mutableIntStateOf(0)

    fun headerOffset(card: LayoutCoordinates): Int {
        val viewport = list ?: return 0
        val available = viewport.size.height - topInsetPx - state.layoutInfo.afterContentPadding
        if (card.size.height <= available) return 0
        val top = viewport.localPositionOf(card, Offset.Zero).y.roundToInt()
        return (topInsetPx - top).coerceAtLeast(0)
    }

    fun anchorCollapse(groupKey: String, shiftPx: Int) {
        if (shiftPx == 0) return
        val group = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == groupKey } ?: return
        detachFromBottom()
        state.requestScrollToItem(group.index, -group.offset - shiftPx)
    }
}

internal class ThoughtPlacement(
    private val viewport: ThoughtViewport,
    private val groupKey: String,
) {
    private var collapseShiftPx = 0

    fun anchorCollapse() = viewport.anchorCollapse(groupKey, collapseShiftPx)

    @Composable
    fun Card(modifier: Modifier, content: @Composable () -> Unit) {
        Layout(content, modifier) { children, constraints ->
            val header = children.first().measure(constraints)
            val body = children.getOrNull(1)?.measure(constraints)
            val bodyHeight = body?.height ?: 0
            layout(header.width, header.height + bodyHeight) {
                val offset = if (body == null) 0 else coordinates?.let(viewport::headerOffset) ?: 0
                collapseShiftPx = if (offset > 0) offset + ExpandedThoughtPadding.roundToPx() else 0
                body?.placeRelative(0, header.height)
                header.placeRelative(0, offset.coerceAtMost(bodyHeight), zIndex = 1f)
            }
        }
    }
}
