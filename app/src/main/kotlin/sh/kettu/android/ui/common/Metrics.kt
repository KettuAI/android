package sh.kettu.android.ui.common

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.pow

// The sizes and motions the shared parts are drawn with, in one place so every page agrees.

/** A spring given by how long it takes and how far it overshoots, 0 for not at all. */
fun <T> durationSpring(seconds: Float, bounce: Float = 0f, threshold: T? = null): FiniteAnimationSpec<T> = spring(
    dampingRatio = 1f - bounce,
    stiffness = (2.0 * PI / seconds).pow(2).toFloat(),
    visibilityThreshold = threshold,
)

object Motion {
    val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)

    fun <T> popOpen(): FiniteAnimationSpec<T> = durationSpring(0.30f, 0.18f)
    fun <T> popClose(): FiniteAnimationSpec<T> = tween(160, easing = EaseOut)
    fun <T> drawerOpen(): FiniteAnimationSpec<T> = durationSpring(0.42f, 0.12f)
    fun <T> drawerClose(): FiniteAnimationSpec<T> = durationSpring(0.32f, 0f)
    fun <T> drawerSettle(): FiniteAnimationSpec<T> = durationSpring(0.36f, 0.10f)

    /** For reduced motion: a plain fade in place of a slide. */
    fun <T> stillFade(): FiniteAnimationSpec<T> = tween(180, easing = EaseOut)

    /** Rows unfolding, a page of a menu turning, a chosen mark moving. */
    fun <T> snappy(seconds: Float = 0.24f): FiniteAnimationSpec<T> = durationSpring(seconds, 0.15f)
    fun <T> barFade(): FiniteAnimationSpec<T> = tween(150, easing = EaseOut)
}

/** The half sheet at the screen's bottom edge, and the card it becomes beside a split layout. */
object DrawerSpec {
    val Radius = 38.dp
    val CardRadius = 30.dp
    val CardWidth = 384.dp
    val CardMargin = 12.dp
    val CardGap = 8.dp
    val GrabberWidth = 36.dp
    val GrabberHeight = 5.dp
    val GrabberTop = 5.dp
    val TopGap = 8.dp

    /** How far a throw must reach, in dp, to close the drawer, lower it or raise it. */
    const val CloseThrow = 120f
    const val LowerThrow = 80f
    const val RaiseThrow = -60f
}

object PopSpec {
    val Radius = 22.dp
    val RowRadius = 16.dp
    val Padding = 6.dp
    val RowMinWidth = 224.dp
    val RowHeight = 44.dp
    val RowInset = 10.dp
    val HeadHeight = 28.dp
    val BackHeight = 40.dp
    val TileHeight = 56.dp
    val TileMinWidth = 72.dp
    val Gap = 6.dp

    /** The card of a row held for its menu. */
    val HeldSide = 16.dp
    val HeldRadius = 14.dp
    val HeldGap = 16.dp

    /** What stays free past a held row that stepped aside for a long menu. */
    val HeldMargin = 28.dp
}

object BarSpec {
    val TopBarHeight = 52.dp
    val TopBarFeather = 16.dp
    val Edge = 16.dp
    val GlassButton = 42.dp
    val GlassIcon = 20.dp
    val GroupCell = 44.dp
    val GroupIcon = 19.dp
    val NamedComputer = 100.dp
    val ArrowComputer = 78.dp
    val TabIcon = 21.dp
    val TabBarHeight = 62.dp
    val TabBarInset = 4.dp
    val TabBarSide = 21.dp
    val TabBarGap = 8.dp
    val TabDot = 8.dp
    val TabDotCut = 2.dp
    val TabBarMaxWidth = 460.dp

    /** The bar once the page is scrolled down: a round button at each end, the requests between. */
    val SmallBar = 48.dp
    val SmallBarSide = 28.dp
    val SmallBarGap = 13.dp

    /** How far over the bars the page fades out, and how far under their top it is gone. */
    val BottomFade = 28.dp
    val RequestBarHeight = 50.dp
    val RequestBarMaxWidth = 560.dp
}

object HomeSize {
    val Bot = 68.dp
    val Face = 48.dp
    val Row = 44.dp
    val Part = 36.dp
    val Edge = 16.dp
    val Mark = 24.dp

    /** Where a session's name starts under its project, under its Bot, and under a Bot's chat. */
    val Session = 50.dp
    val Work = 77.dp
    val Chat = 66.dp
}

/** Where the wide layouts change. */
object LayoutSpec {
    val Docked = 850.dp
    val ThreePanes = 1100.dp
    val ThreadMax = 700.dp
}
