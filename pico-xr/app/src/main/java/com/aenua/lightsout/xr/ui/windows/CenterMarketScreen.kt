package com.aenua.lightsout.xr.ui.windows

import androidx.activity.ComponentActivity
import android.util.Log
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aenua.lightsout.xr.*
import com.aenua.lightsout.xr.model.BenchmarkIndexSnap
import com.aenua.lightsout.xr.model.DebateRunSnap
import com.aenua.lightsout.xr.model.LlmProviderSpec
import com.aenua.lightsout.xr.model.NearStageState
import com.aenua.lightsout.xr.model.StockMarketPanel
import com.aenua.lightsout.xr.model.intradayDefaultDaysOf
import com.aenua.lightsout.xr.model.isIntradayPeriod
import com.aenua.lightsout.xr.state.CockpitSpatialAnchorBridge
import com.aenua.lightsout.xr.state.MarketBoardState
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.state.WorkbenchUiState
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.charts.InteractiveWebStockChartStage
import com.aenua.lightsout.xr.ui.charts.StockTimelineRangeSlider
import com.aenua.lightsout.xr.ui.charts.buildUniform5mIntradaySeries
import com.aenua.lightsout.xr.ui.components.*
import com.aenua.lightsout.xr.ui.stage.NearGroundExpandedDetailPanel
import com.aenua.lightsout.xr.ui.stage.NearGroundLiveDebateProgressPopup
import com.aenua.lightsout.xr.ui.stage.SpatialDebateCarouselScreen
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val TOP_TAB_BAR_FLOATING_CENTER_OFFSET = 45.dp // 16.dp passthrough gap + 29.dp half-height of 58.dp top pill
private val SINGLE_STOCK_SHELL_HEIGHT = 820.dp
private val PICO_PLANAR_MAX_WINDOW_WIDTH = 2700.dp
private val PICO_PLANAR_MAX_WINDOW_HEIGHT = 1800.dp
private val MAX_BOARD_SHELL_HEIGHT = PICO_PLANAR_MAX_WINDOW_HEIGHT - 32.dp
private val MULTI_STOCK_FIXED_CARD_HEIGHT = 303.dp // 202 + 303*2 + 12 = 820.dp (exact 0.0dp match with 1-stock height!)
private val MULTI_STOCK_CARD_GAP = 12.dp
// Exact tight multi-stock chrome without dead gap (TopBar ~72 + Padding 32 + Toolbar 38 + Gaps 16 + Slider 44 = 202dp)
private val MULTI_STOCK_CHROME_NO_BANNER = 202.dp
private val AppleSmoothWindowEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
// Gentle S-curve glide & soft bloom easing so spatial window movement and vertical expansion unfold unhurriedly
private val SoftSpatialGlideEasing = CubicBezierEasing(0.28f, 0.06f, 0.18f, 1.0f)
private val LocalCockpitVisibilityState = compositionLocalOf<State<Float>> { mutableFloatStateOf(1f) }
private val LocalDebateDeckVeilState = compositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }
private val SoftSpatialRevealEasing = CubicBezierEasing(0.20f, 0.65f, 0.28f, 1.0f)

private val LEFT_WATCHLIST_ARC_WIDTH = 330.dp
private val RIGHT_NEWS_ARC_WIDTH = 380.dp
private val SIDE_RAIL_ARC_GAP = 16.dp
private val COCKPIT_BASE_Z_FORWARD = 14.dp
private val COCKPIT_MULTI_BASE_Z_FORWARD = 14.8.dp
// Edge-aligned dock poses for 780.dp @multi wings onto 1280.dp @wide borders (±640.dp = ±250.dp ± 390.dp):
// - Both @multi wings stay 100% SOLID OPAQUE (`windowAlpha == 1.0f`) throughout 1<->2 so PICO SPR's 3D Z-buffer
//   (`DepthWrite = ON`) NEVER discards a backing board behind a semi-transparent front window (`0.00%` VST bleed!).
// - When two morphing wings have different stock heights (e.g. 3..5 stocks vs empty 820.dp), the taller wing ALWAYS
//   takes `EDGE_DOCK_FRONT_Z_DP` (`16.4f`) and the shorter wing takes `EDGE_DOCK_BACK_Z_DP` (`15.2f`), guaranteeing
//   that NO transparent top/bottom region of a shorter front quad ever depth-occludes an opaque back quad (Law 2)!
private const val EDGE_DOCK_FRONT_Z_DP = 16.4f
private const val EDGE_DOCK_BACK_Z_DP = 15.2f

private const val POSE_KEY_LEFT_WATCHLIST = "__left_watchlist__"
private const val POSE_KEY_RIGHT_NEWS = "__right_news__"

@Immutable
private data class RawPanelPose(
    val xDp: Float,
    val zDp: Float,
    val yawDeg: Float,
)

@Immutable
private data class CockpitTangentLayout(
    val leftWatchlist: RawPanelPose,
    val rightNews: RawPanelPose,
    val boardsById: Map<String, RawPanelPose>,
) {
    fun poseMapWithRails(): Map<String, RawPanelPose> {
        val m = HashMap<String, RawPanelPose>(boardsById.size + 4)
        m[POSE_KEY_LEFT_WATCHLIST] = leftWatchlist
        m[POSE_KEY_RIGHT_NEWS] = rightNews
        m.putAll(boardsById)
        return m
    }
}

private enum class PanelTransitionMode {
    STEADY_GLIDE,
    ENTERING,
    EXITING,
    SPLIT_WING_FROM_WIDE,    // 1 -> 2: 100%-opaque 780.dp wings peel outward from ±640.dp while morphing 1280->780 in 2D
    HOLD_WIDE_BACKING_OUT,   // 1 -> 2: 1280.dp board holds binary alpha=1f for 10 VSyncs behind opaque wings, then parks at z=6.dp
    MERGE_WING_TO_WIDE,      // 2 -> 1: 100%-opaque 780.dp wings glide inward to ±640.dp while morphing 780->1280 in 2D
    PREPARE_WIDE_BACKING_IN, // 2 -> 1: 1280.dp board wakes at binary alpha=1f behind opaque wings 14 VSyncs before dock settles
    DORMANT_HIDDEN,          // Parked at alpha = 0f & z = 6.dp behind active cockpit with 0 CPU/GPU draw
}

private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

// Zero-slope S-curve fade (`f'(0) = 0`, `f'(1) = 0`, `f(u) + f(1 - u) = 1`) eliminating Frame-0 onset & landing flashes
private fun smoothCosineFade(u: Float): Float {
    val clamped = u.coerceIn(0f, 1f)
    return 0.5f * (1f - cos(Math.PI.toFloat() * clamped))
}

private fun lerpPose(a: RawPanelPose, b: RawPanelPose, t: Float): RawPanelPose = RawPanelPose(
    xDp = lerpFloat(a.xDp, b.xDp, t),
    zDp = lerpFloat(a.zDp, b.zDp, t),
    yawDeg = lerpFloat(a.yawDeg, b.yawDeg, t),
)

private fun computeSlotPoseAt(
    rawT: Float,
    fromPose: RawPanelPose,
    toPose: RawPanelPose,
    mode: PanelTransitionMode,
): RawPanelPose {
    val t = rawT.coerceIn(0f, 1f)
    when (mode) {
        PanelTransitionMode.DORMANT_HIDDEN -> return toPose
        PanelTransitionMode.HOLD_WIDE_BACKING_OUT -> {
            return if (t < 0.16f) fromPose else toPose.copy(zDp = DORMANT_PARKED_Z_DP)
        }
        PanelTransitionMode.PREPARE_WIDE_BACKING_IN -> {
            return if (t >= 0.78f) toPose else toPose.copy(zDp = DORMANT_PARKED_Z_DP)
        }
        else -> {}
    }
    if (fromPose == toPose) return toPose
    val poseT = when (mode) {
        PanelTransitionMode.STEADY_GLIDE,
        PanelTransitionMode.SPLIT_WING_FROM_WIDE,
        PanelTransitionMode.MERGE_WING_TO_WIDE -> SoftSpatialGlideEasing.transform(t)
        PanelTransitionMode.ENTERING -> {
            SoftSpatialRevealEasing.transform(((t - 0.12f) / 0.88f).coerceIn(0f, 1f))
        }
        PanelTransitionMode.EXITING -> {
            FastOutSlowInEasing.transform((t / 0.40f).coerceIn(0f, 1f))
        }
        PanelTransitionMode.HOLD_WIDE_BACKING_OUT,
        PanelTransitionMode.PREPARE_WIDE_BACKING_IN,
        PanelTransitionMode.DORMANT_HIDDEN -> 1f
    }
    return if (poseT >= 0.999f) toPose else lerpPose(fromPose, toPose, poseT)
}

private fun computeSlotAlphaAt(
    rawT: Float,
    mode: PanelTransitionMode,
    initialAlpha: Float,
): Float {
    val t = rawT.coerceIn(0f, 1f)
    return when (mode) {
        // CRITICAL: Every overlapping 1<->2 window is strictly 100% OPAQUE (`1f`) or parked OFF (`0f`),
        // NEVER `0 < alpha < 1`, so PICO SPR's `DepthWrite = ON` 3D Z-buffer can NEVER punch a hole to VST!
        PanelTransitionMode.STEADY_GLIDE,
        PanelTransitionMode.SPLIT_WING_FROM_WIDE,
        PanelTransitionMode.MERGE_WING_TO_WIDE -> 1f
        PanelTransitionMode.DORMANT_HIDDEN -> 0f
        PanelTransitionMode.HOLD_WIDE_BACKING_OUT -> if (t < 0.16f) 1f else 0f
        PanelTransitionMode.PREPARE_WIDE_BACKING_IN -> if (t >= 0.78f) 1f else 0f
        PanelTransitionMode.ENTERING -> {
            val enterRaw = ((t - 0.12f) / 0.88f).coerceIn(0f, 1f)
            lerpFloat(initialAlpha, 1f, SoftSpatialRevealEasing.transform(enterRaw))
        }
        PanelTransitionMode.EXITING -> {
            val exitRaw = (t / 0.40f).coerceIn(0f, 1f)
            initialAlpha * (1f - FastOutSlowInEasing.transform(exitRaw))
        }
    }
}

private fun computeWideSliceAlphaAt(
    rawT: Float,
    mode: PanelTransitionMode,
    initialWideSliceAlpha: Float,
): Float {
    val t = rawT.coerceIn(0f, 1f)
    return when (mode) {
        PanelTransitionMode.SPLIT_WING_FROM_WIDE -> {
            val u = (t / 0.42f).coerceIn(0f, 1f)
            initialWideSliceAlpha * (1f - smoothCosineFade(u))
        }
        PanelTransitionMode.MERGE_WING_TO_WIDE -> {
            val u = ((t - 0.24f) / 0.52f).coerceIn(0f, 1f)
            lerpFloat(initialWideSliceAlpha, 1f, smoothCosineFade(u))
        }
        PanelTransitionMode.DORMANT_HIDDEN -> initialWideSliceAlpha
        PanelTransitionMode.STEADY_GLIDE,
        PanelTransitionMode.ENTERING,
        PanelTransitionMode.EXITING,
        PanelTransitionMode.HOLD_WIDE_BACKING_OUT,
        PanelTransitionMode.PREPARE_WIDE_BACKING_IN -> 0f
    }
}

private fun computeWingVisualCardHeightAt(
    rawT: Float,
    mode: PanelTransitionMode,
    ownVisualHeightVal: Float,
    wideVisualHeightVal: Float?,
): Float {
    if (wideVisualHeightVal == null || abs(ownVisualHeightVal - wideVisualHeightVal) <= 0.5f) {
        return ownVisualHeightVal
    }
    val t = rawT.coerceIn(0f, 1f)
    return when (mode) {
        PanelTransitionMode.SPLIT_WING_FROM_WIDE -> {
            // Hold full wide height until t = 0.18 (strictly after @wide backing parks at t = 0.16 -> 0% VST bleed & 0 right-half crop!),
            // then smoothly glide the 2D Skia card height to `ownVisualHeightVal` over t = 0.18..0.78!
            val u = ((t - 0.18f) / 0.60f).coerceIn(0f, 1f)
            lerpFloat(wideVisualHeightVal, ownVisualHeightVal, SoftSpatialGlideEasing.transform(u))
        }
        PanelTransitionMode.MERGE_WING_TO_WIDE -> {
            // Smoothly glide the 2D Skia card height from `ownVisualHeightVal` to `wideVisualHeightVal` over t = 0.10..0.72
            // so both wings match `wideVisualHeightVal` 100% flush BEFORE @wide backing wakes at t = 0.78!
            val u = ((t - 0.10f) / 0.62f).coerceIn(0f, 1f)
            lerpFloat(ownVisualHeightVal, wideVisualHeightVal, SoftSpatialGlideEasing.transform(u))
        }
        PanelTransitionMode.DORMANT_HIDDEN -> wideVisualHeightVal
        else -> ownVisualHeightVal
    }
}

private fun rotationForYaw(yawDeg: Float): Rotation3D? =
    if (abs(yawDeg) < 0.08f) null else Rotation3D(yawDeg, RotationAxis3D.Y)

@Immutable
private data class MountedBoardSlot(
    val instanceKey: String, // RESIDENT_WIDE_INSTANCE_KEY (1280.dp permanent) or "$boardId@multi" (780.dp)
    val boardId: String,
    val fixedWidthDp: Dp,
    val isMultiMode: Boolean,
    val showAsFirstBoard: Boolean,
    val fromPose: RawPanelPose,
    val toPose: RawPanelPose,
    val mode: PanelTransitionMode,
    val initialAlpha: Float = 1f,
    val morphWideBoardId: String? = null,
    val isLeftMorphWing: Boolean = true,
    val initialWideSliceAlpha: Float = 0f,
) {
    val isOutgoing: Boolean
        get() = mode == PanelTransitionMode.EXITING ||
            mode == PanelTransitionMode.HOLD_WIDE_BACKING_OUT ||
            mode == PanelTransitionMode.MERGE_WING_TO_WIDE

    val isPrunableExit: Boolean
        get() = mode == PanelTransitionMode.EXITING ||
            mode == PanelTransitionMode.HOLD_WIDE_BACKING_OUT

    val isDormantHidden: Boolean
        get() = mode == PanelTransitionMode.DORMANT_HIDDEN
}

@Immutable
private data class CockpitShellSlice(
    val multiWindowExpanded: Boolean,
    val boardIds: List<String>,
    val boardHeightsValById: Map<String, Float>,
    val oneOrTwoBoardEnvelopeDp: Dp,
    val activeTopTab: SpatialTopTab,
    val isDebateRunning: Boolean,
    val lightsOutDimmingActive: Boolean,
    val firstBoardTargetHeightDp: Dp,
    val showSettingsModal: Boolean,
    val hasModalOpen: Boolean,
    val hasDebateReportOpen: Boolean,
)

private fun buildCockpitShellSlice(st: WorkbenchUiState): CockpitShellSlice {
    val firstBoard = st.marketBoards.firstOrNull()
        ?: MarketBoardState(boardId = SCREEN_PRIMARY, colorSlot = 0)
    val heightsMap = HashMap<String, Float>(st.marketBoards.size.coerceAtLeast(1) * 2)
    var maxHeightVal = SINGLE_STOCK_SHELL_HEIGHT.value
    for (b in st.marketBoards) {
        val h = desiredBoardShellHeightFor(b).value
        heightsMap[b.boardId] = h
        if (h > maxHeightVal) maxHeightVal = h
    }
    val sharedEnvelopeDp = if (st.marketBoards.size <= 2) {
        maxHeightVal.dp
    } else {
        SINGLE_STOCK_SHELL_HEIGHT
    }
    return CockpitShellSlice(
        multiWindowExpanded = st.multiWindowExpanded,
        boardIds = st.marketBoards.map { it.boardId },
        boardHeightsValById = heightsMap,
        oneOrTwoBoardEnvelopeDp = sharedEnvelopeDp,
        activeTopTab = st.activeTopTab,
        isDebateRunning = st.activeDebateRun?.status == "RUNNING",
        lightsOutDimmingActive = st.lightsOutDimmingActive,
        firstBoardTargetHeightDp = desiredBoardShellHeightFor(firstBoard),
        showSettingsModal = st.showSettingsModal,
        hasModalOpen = st.showSettingsModal || st.showTradeModalSymbol != null,
        hasDebateReportOpen = st.expandedCardKey != null,
    )
}

@Immutable
private data class IsolatedBoardSlice(
    val board: MarketBoardState,
    val isBoardActive: Boolean,
    val canAddBoard: Boolean,
    val maVisible: Map<String, Boolean>,
    val initialized: Boolean,
    val loadingMarket: Boolean,
    val benchmarks: List<BenchmarkIndexSnap>,
    val activeTopTab: SpatialTopTab,
    val isDebateRunning: Boolean,
    val lightsOutDimmingActive: Boolean,
)

private val SINGLE_BOARD_WIDTH = 1280.dp
private val MULTI_BOARD_FIXED_WIDTH = 780.dp
private val MULTI_BOARD_FIXED_GAP = 16.dp

private const val RESIDENT_WIDE_INSTANCE_KEY = "__resident_wide_board__"
private const val RESIDENT_MULTI_SLOT_0_KEY = "__resident_multi_0__"
private const val RESIDENT_MULTI_SLOT_1_KEY = "__resident_multi_1__"
private val RESIDENT_MULTI_POOL_KEYS = listOf(RESIDENT_MULTI_SLOT_0_KEY, RESIDENT_MULTI_SLOT_1_KEY)
private const val DORMANT_PARKED_Z_DP = 6.0f // Strictly behind active boards (z >= 14.0.dp) when sleeping at alpha = 0f
private const val PLACEHOLDER_WARM_BOARD_ID = "__warm_empty_board__"
private val STATIC_DORMANT_PARKED_POSE = RawPanelPose(0f, DORMANT_PARKED_Z_DP, 0f)

private fun boardWidthForCount(count: Int): Dp =
    if (count <= 1) SINGLE_BOARD_WIDTH else MULTI_BOARD_FIXED_WIDTH

private fun boardGapForCount(count: Int): Dp =
    if (count <= 1) 0.dp else MULTI_BOARD_FIXED_GAP

private fun slotFallbackMultiKeyOf(boardId: String): String = "$boardId@multi"

private fun dormantMultiPose(isLeftSlot: Boolean): RawPanelPose {
    val halfDiff = (SINGLE_BOARD_WIDTH.value - MULTI_BOARD_FIXED_WIDTH.value) * 0.5f
    return RawPanelPose(
        xDp = if (isLeftSlot) -halfDiff else +halfDiff,
        zDp = DORMANT_PARKED_Z_DP,
        yawDeg = 0f,
    )
}

private fun edgeAlignedDockPose(
    isLeftWing: Boolean,
    isFrontWing: Boolean = isLeftWing,
): RawPanelPose {
    val halfDiff = (SINGLE_BOARD_WIDTH.value - MULTI_BOARD_FIXED_WIDTH.value) * 0.5f // 250f => ±250 ± 390 = ±640.dp!
    return RawPanelPose(
        xDp = if (isLeftWing) -halfDiff else +halfDiff,
        zDp = if (isFrontWing) EDGE_DOCK_FRONT_Z_DP else EDGE_DOCK_BACK_Z_DP,
        yawDeg = 0f,
    )
}

private fun topTabPoseForFirstBoard(boardPose: RawPanelPose): RawPanelPose =
    boardPose.copy(zDp = max(boardPose.zDp + 3.2f, 19.2f))

private fun offsetPoseAlongLocalRight(base: RawPanelPose, rightDp: Float): RawPanelPose {
    val rad = Math.toRadians(base.yawDeg.toDouble())
    val rx = cos(rad).toFloat()
    val rz = (-sin(rad)).toFloat()
    return RawPanelPose(
        xDp = base.xDp + rx * rightDp,
        zDp = base.zDp + rz * rightDp,
        yawDeg = base.yawDeg,
    )
}

/**
 * Zero-Resize Dual-Avatar Cross-Morph & Rigid-Body 3D Cockpit Glide Controller:
 * - Every `Augment` instance (`instanceKey = "$boardId@wide"` at `1280.dp` or `"$boardId@multi"` at `780.dp`)
 *   is born, lives, and dies at ONE immutable width (`0` `PXR-HWUI: Resize` UV-stretch glitches across `1..5`!).
 * - `2 <-> 5` transitions keep surviving `@multi` keys alive in pure 3D rigid-body glide (`0` layout re-measures!).
 * - `1 <-> 2` transitions perform a silky ~300ms spatial cross-morph handoff:
 *   - `1 -> 2`: `1280.dp` `@wide` avatar softly recedes & dissolves (`FLAG_NOT_TOUCHABLE`) while twin `780.dp`
 *     `@multi` boards glide symmetrically outward like split-screen wings (`x: ±160 -> ±398.dp`).
 *   - `2 -> 1`: `@multi` boards converge inward & dissolve while a crisp `1280.dp` `@wide` board blooms along
 *     the survivor's exact inward momentum vector to dead-center `(0, 14, 0°)`.
 * - Single unified `mountedBoardSlots` list preserves `instanceKey` when an active window becomes `EXITING` / `MORPH_OUT`
 *   so Compose reuses the live `[SpatialWindow]` in place without destroy-and-recreate blinks.
 */
@Stable
private class CockpitGlideController(
    initialIds: List<String>,
    initialPoses: Map<String, RawPanelPose>,
) {
    var committedIds: List<String> = initialIds
        private set
    private var isTransitioning: Boolean = false
    var transitionSeq by mutableIntStateOf(0)
        private set
    var transitionDurationMs: Int = 760
        private set
    val rawClock = mutableFloatStateOf(1f)

    var leftFromPose by mutableStateOf(
        initialPoses[POSE_KEY_LEFT_WATCHLIST] ?: RawPanelPose(-820f, COCKPIT_BASE_Z_FORWARD.value, 14f)
    )
        private set
    var leftToPose by mutableStateOf(leftFromPose)
        private set

    var rightFromPose by mutableStateOf(
        initialPoses[POSE_KEY_RIGHT_NEWS] ?: RawPanelPose(845f, COCKPIT_BASE_Z_FORWARD.value, -14f)
    )
        private set
    var rightToPose by mutableStateOf(rightFromPose)
        private set

    private fun resolveFirstBoardPose(
        ids: List<String>,
        poses: Map<String, RawPanelPose>,
    ): RawPanelPose {
        val firstId = ids.firstOrNull() ?: SCREEN_PRIMARY
        val fallbackZ = if (ids.size <= 1) COCKPIT_BASE_Z_FORWARD.value else COCKPIT_MULTI_BASE_Z_FORWARD.value
        return poses[firstId] ?: RawPanelPose(0f, fallbackZ, 0f)
    }

    var topTabFromPose by mutableStateOf(
        topTabPoseForFirstBoard(resolveFirstBoardPose(initialIds, initialPoses))
    )
        private set
    var topTabToPose by mutableStateOf(topTabFromPose)
        private set

    private val multiKeyByBoardId = HashMap<String, String>()

    var mountedBoardSlots by mutableStateOf(buildSettledSlots(initialIds, initialPoses))
        private set

    private fun assignMultiKeysForActiveIds(
        activeIds: List<String>,
        busyPoolKeys: Set<String>,
    ) {
        val activeSet = activeIds.toSet()
        multiKeyByBoardId.keys.retainAll(activeSet)
        val usedPoolKeys = HashSet<String>(busyPoolKeys)
        for (id in activeIds) {
            val existingKey = multiKeyByBoardId[id]
            if (existingKey != null && existingKey in RESIDENT_MULTI_POOL_KEYS) {
                usedPoolKeys.add(existingKey)
            }
        }
        activeIds.forEachIndexed { idx, id ->
            if (multiKeyByBoardId[id] == null) {
                val preferred = when (idx) {
                    0 -> RESIDENT_MULTI_SLOT_0_KEY
                    1 -> RESIDENT_MULTI_SLOT_1_KEY
                    else -> null
                }
                val chosen = when {
                    preferred != null && preferred !in usedPoolKeys -> preferred
                    else -> RESIDENT_MULTI_POOL_KEYS.firstOrNull { it !in usedPoolKeys }
                        ?: slotFallbackMultiKeyOf(id)
                }
                multiKeyByBoardId[id] = chosen
                if (chosen in RESIDENT_MULTI_POOL_KEYS) {
                    usedPoolKeys.add(chosen)
                }
            }
        }
    }

    private fun buildSettledSlots(
        ids: List<String>,
        poseMap: Map<String, RawPanelPose>,
    ): List<MountedBoardSlot> {
        val isMulti = ids.size > 1
        val firstId = ids.firstOrNull() ?: SCREEN_PRIMARY
        val stationaryWidePose = RawPanelPose(0f, COCKPIT_BASE_Z_FORWARD.value, 0f)
        val parkedWidePose = RawPanelPose(0f, DORMANT_PARKED_Z_DP, 0f)
        if (!isMulti) {
            multiKeyByBoardId.clear()
            val p = poseMap[firstId] ?: stationaryWidePose
            return listOf(
                MountedBoardSlot(
                    instanceKey = RESIDENT_WIDE_INSTANCE_KEY,
                    boardId = firstId,
                    fixedWidthDp = SINGLE_BOARD_WIDTH,
                    isMultiMode = false,
                    showAsFirstBoard = true,
                    fromPose = p,
                    toPose = p,
                    mode = PanelTransitionMode.STEADY_GLIDE,
                    initialAlpha = 1f,
                ),
                // Pre-warmed resident 780.dp wings with 1280.dp morph backdrop pre-composed (`0ms` cold cost on 1 -> 2!)
                MountedBoardSlot(
                    instanceKey = RESIDENT_MULTI_SLOT_0_KEY,
                    boardId = firstId,
                    fixedWidthDp = MULTI_BOARD_FIXED_WIDTH,
                    isMultiMode = true,
                    showAsFirstBoard = true,
                    fromPose = dormantMultiPose(isLeftSlot = true),
                    toPose = dormantMultiPose(isLeftSlot = true),
                    mode = PanelTransitionMode.DORMANT_HIDDEN,
                    initialAlpha = 0f,
                    morphWideBoardId = firstId,
                    isLeftMorphWing = true,
                    initialWideSliceAlpha = 1f,
                ),
                MountedBoardSlot(
                    instanceKey = RESIDENT_MULTI_SLOT_1_KEY,
                    boardId = PLACEHOLDER_WARM_BOARD_ID,
                    fixedWidthDp = MULTI_BOARD_FIXED_WIDTH,
                    isMultiMode = true,
                    showAsFirstBoard = false,
                    fromPose = dormantMultiPose(isLeftSlot = false),
                    toPose = dormantMultiPose(isLeftSlot = false),
                    mode = PanelTransitionMode.DORMANT_HIDDEN,
                    initialAlpha = 0f,
                    morphWideBoardId = firstId,
                    isLeftMorphWing = false,
                    initialWideSliceAlpha = 1f,
                ),
            )
        }

        assignMultiKeysForActiveIds(ids, emptySet())
        val keepTwoBoardMorphWarm = (ids.size == 2)
        val result = ArrayList<MountedBoardSlot>(ids.size + 3)
        // Keep the single 1280.dp [SpatialWindow] resident & pre-warmed at alpha = 0f & z = 6.dp
        result.add(
            MountedBoardSlot(
                instanceKey = RESIDENT_WIDE_INSTANCE_KEY,
                boardId = firstId,
                fixedWidthDp = SINGLE_BOARD_WIDTH,
                isMultiMode = false,
                showAsFirstBoard = true,
                fromPose = parkedWidePose,
                toPose = parkedWidePose,
                mode = PanelTransitionMode.DORMANT_HIDDEN,
                initialAlpha = 0f,
            )
        )
        val mountedPoolKeys = HashSet<String>(2)
        ids.forEachIndexed { idx, id ->
            val instKey = multiKeyByBoardId[id] ?: slotFallbackMultiKeyOf(id)
            if (instKey in RESIDENT_MULTI_POOL_KEYS) mountedPoolKeys.add(instKey)
            val p = poseMap[id] ?: RawPanelPose(0f, COCKPIT_MULTI_BASE_Z_FORWARD.value, 0f)
            result.add(
                MountedBoardSlot(
                    instanceKey = instKey,
                    boardId = id,
                    fixedWidthDp = MULTI_BOARD_FIXED_WIDTH,
                    isMultiMode = true,
                    showAsFirstBoard = (id == firstId),
                    fromPose = p,
                    toPose = p,
                    mode = PanelTransitionMode.STEADY_GLIDE,
                    initialAlpha = 1f,
                    morphWideBoardId = if (keepTwoBoardMorphWarm) firstId else null,
                    isLeftMorphWing = (idx == 0),
                    initialWideSliceAlpha = 0f,
                )
            )
        }
        RESIDENT_MULTI_POOL_KEYS.forEachIndexed { poolIdx, poolKey ->
            if (poolKey !in mountedPoolKeys) {
                val parked = dormantMultiPose(isLeftSlot = poolIdx == 0)
                result.add(
                    MountedBoardSlot(
                        instanceKey = poolKey,
                        boardId = PLACEHOLDER_WARM_BOARD_ID,
                        fixedWidthDp = MULTI_BOARD_FIXED_WIDTH,
                        isMultiMode = true,
                        showAsFirstBoard = false,
                        fromPose = parked,
                        toPose = parked,
                        mode = PanelTransitionMode.DORMANT_HIDDEN,
                        initialAlpha = 0f,
                        morphWideBoardId = null,
                        isLeftMorphWing = (poolIdx == 0),
                        initialWideSliceAlpha = 0f,
                    )
                )
            }
        }
        return result
    }

    fun syncInComposition(
        activeIds: List<String>,
        targetPoseMap: Map<String, RawPanelPose>,
        boardHeightsValById: Map<String, Float>,
    ) {
        val targetLeft = targetPoseMap[POSE_KEY_LEFT_WATCHLIST] ?: leftToPose
        val targetRight = targetPoseMap[POSE_KEY_RIGHT_NEWS] ?: rightToPose
        val targetTopTab = topTabPoseForFirstBoard(resolveFirstBoardPose(activeIds, targetPoseMap))

        if (activeIds == committedIds) {
            if (!isTransitioning) {
                if (leftToPose != targetLeft || leftFromPose != targetLeft) {
                    leftFromPose = targetLeft
                    leftToPose = targetLeft
                }
                if (rightToPose != targetRight || rightFromPose != targetRight) {
                    rightFromPose = targetRight
                    rightToPose = targetRight
                }
                if (topTabToPose != targetTopTab || topTabFromPose != targetTopTab) {
                    topTabFromPose = targetTopTab
                    topTabToPose = targetTopTab
                }
                val settled = buildSettledSlots(activeIds, targetPoseMap)
                if (mountedBoardSlots != settled) {
                    mountedBoardSlots = settled
                }
            }
            return
        }

        val curRawT = Snapshot.withoutReadObservation { rawClock.floatValue }.coerceIn(0f, 1f)
        val railEasedT = SoftSpatialGlideEasing.transform(curRawT)
        val liveLeft = lerpPose(leftFromPose, leftToPose, railEasedT)
        val liveRight = lerpPose(rightFromPose, rightToPose, railEasedT)
        val liveTopTab = lerpPose(topTabFromPose, topTabToPose, railEasedT)

        val liveSlotPoses = HashMap<String, RawPanelPose>(mountedBoardSlots.size + 2)
        val liveSlotAlphas = HashMap<String, Float>(mountedBoardSlots.size + 2)
        val liveWideSliceAlphas = HashMap<String, Float>(mountedBoardSlots.size + 2)
        for (slot in mountedBoardSlots) {
            val lp = computeSlotPoseAt(curRawT, slot.fromPose, slot.toPose, slot.mode)
            val la = computeSlotAlphaAt(curRawT, slot.mode, slot.initialAlpha)
            val lw = computeWideSliceAlphaAt(curRawT, slot.mode, slot.initialWideSliceAlpha)
            liveSlotPoses[slot.instanceKey] = lp
            liveSlotAlphas[slot.instanceKey] = la
            liveWideSliceAlphas[slot.instanceKey] = lw
        }

        val prevMulti = committedIds.size > 1
        val nextMulti = activeIds.size > 1
        val isModeMorph = (prevMulti != nextMulti)
        val prevFirstId = committedIds.firstOrNull() ?: SCREEN_PRIMARY
        val nextFirstId = activeIds.firstOrNull() ?: SCREEN_PRIMARY
        val existingByKey = mountedBoardSlots.associateBy { it.instanceKey }

        // Pool keys still visibly fading a closed board cannot be reassigned until their exit reaches 0f
        val activeSet = if (nextMulti) activeIds.toSet() else emptySet()
        val busyFadingPoolKeys = HashSet<String>(2)
        for (slot in mountedBoardSlots) {
            if (!slot.isMultiMode) continue
            if (slot.instanceKey !in RESIDENT_MULTI_POOL_KEYS) continue
            val a = liveSlotAlphas[slot.instanceKey] ?: 0f
            if (a > 0.004f && slot.boardId !in activeSet) {
                busyFadingPoolKeys.add(slot.instanceKey)
            }
        }

        if (nextMulti) {
            assignMultiKeysForActiveIds(activeIds, busyFadingPoolKeys)
        }
        val nextActiveMultiKeySet = if (nextMulti) {
            activeIds.mapNotNull { multiKeyByBoardId[it] }.toSet()
        } else {
            emptySet()
        }

        val nextSlots = ArrayList<MountedBoardSlot>(activeIds.size + mountedBoardSlots.size + 3)
        val stationaryWidePose = RawPanelPose(0f, COCKPIT_BASE_Z_FORWARD.value, 0f)
        val parkedWidePose = RawPanelPose(0f, DORMANT_PARKED_Z_DP, 0f)

        // 1. Always preserve the single resident 1280.dp @wide slot (strictly binary alpha = 1f or 0f!)
        val existingWide = existingByKey[RESIDENT_WIDE_INSTANCE_KEY]
        val curWideAlpha = liveSlotAlphas[RESIDENT_WIDE_INSTANCE_KEY] ?: if (prevMulti) 0f else 1f
        if (!nextMulti) {
            val wideDest = targetPoseMap[nextFirstId] ?: stationaryWidePose
            nextSlots.add(
                MountedBoardSlot(
                    instanceKey = RESIDENT_WIDE_INSTANCE_KEY,
                    boardId = nextFirstId,
                    fixedWidthDp = SINGLE_BOARD_WIDTH,
                    isMultiMode = false,
                    showAsFirstBoard = true,
                    fromPose = if (curWideAlpha > 0.5f) wideDest else parkedWidePose,
                    toPose = wideDest,
                    mode = if (curWideAlpha > 0.5f) {
                        PanelTransitionMode.STEADY_GLIDE
                    } else {
                        PanelTransitionMode.PREPARE_WIDE_BACKING_IN
                    },
                    initialAlpha = if (curWideAlpha > 0.5f) 1f else 0f,
                )
            )
        } else if (curWideAlpha > 0.5f) {
            // Hold 100%-opaque 1280.dp backing for 10 VSync frames behind waking opaque @multi wings (0 VSync commit gap!)
            nextSlots.add(
                MountedBoardSlot(
                    instanceKey = RESIDENT_WIDE_INSTANCE_KEY,
                    boardId = existingWide?.boardId ?: prevFirstId,
                    fixedWidthDp = SINGLE_BOARD_WIDTH,
                    isMultiMode = false,
                    showAsFirstBoard = true,
                    fromPose = stationaryWidePose,
                    toPose = stationaryWidePose,
                    mode = PanelTransitionMode.HOLD_WIDE_BACKING_OUT,
                    initialAlpha = 1f,
                )
            )
        } else {
            nextSlots.add(
                MountedBoardSlot(
                    instanceKey = RESIDENT_WIDE_INSTANCE_KEY,
                    boardId = nextFirstId,
                    fixedWidthDp = SINGLE_BOARD_WIDTH,
                    isMultiMode = false,
                    showAsFirstBoard = true,
                    fromPose = parkedWidePose,
                    toPose = parkedWidePose,
                    mode = PanelTransitionMode.DORMANT_HIDDEN,
                    initialAlpha = 0f,
                )
            )
        }

        // 2. Keep outgoing 780.dp @multi instances alive under their exact instanceKey until exit/dock completes
        val activeMultiOrdered = mountedBoardSlots
            .filter { it.isMultiMode && (liveSlotAlphas[it.instanceKey] ?: 0f) > 0.004f }
            .sortedBy { (liveSlotPoses[it.instanceKey] ?: it.toPose).xDp }
        val mergeLeftHeightVal = activeMultiOrdered.firstOrNull()?.let {
            boardHeightsValById[it.boardId]
        } ?: SINGLE_STOCK_SHELL_HEIGHT.value
        val mergeRightHeightVal = activeMultiOrdered.getOrNull(1)?.let {
            boardHeightsValById[it.boardId]
        } ?: SINGLE_STOCK_SHELL_HEIGHT.value
        val mergeLeftWinsFront = mergeLeftHeightVal >= mergeRightHeightVal

        for (slot in mountedBoardSlots) {
            if (!slot.isMultiMode) continue
            if (slot.instanceKey in nextActiveMultiKeySet) continue
            val curAlpha = liveSlotAlphas[slot.instanceKey] ?: 0f
            if (curAlpha <= 0.004f) continue
            val curPose = liveSlotPoses[slot.instanceKey] ?: slot.toPose
            val curWideSlice = liveWideSliceAlphas[slot.instanceKey] ?: 0f

            if (!nextMulti) {
                // 2 -> 1 (100%-Opaque Inward Wing Merge + In-Wing 2D Canvas Morph):
                // Both wings hold outer windowAlpha = 1.0f while docking flush onto ±640.dp and morphing in 2D into survivor!
                // Taller wing always takes front Z (`16.4.dp`) so transparent top/bottom of a shorter wing never occludes it!
                val rankIdx = activeMultiOrdered.indexOfFirst { it.instanceKey == slot.instanceKey }
                val isLeftWing = if (activeMultiOrdered.size >= 2 && rankIdx >= 0) (rankIdx == 0) else (curPose.xDp <= 0f)
                val isFrontWing = if (isLeftWing) mergeLeftWinsFront else !mergeLeftWinsFront
                val dockDest = edgeAlignedDockPose(isLeftWing = isLeftWing, isFrontWing = isFrontWing)
                nextSlots.add(
                    slot.copy(
                        fromPose = curPose,
                        toPose = dockDest,
                        mode = PanelTransitionMode.MERGE_WING_TO_WIDE,
                        initialAlpha = 1f,
                        morphWideBoardId = nextFirstId,
                        isLeftMorphWing = isLeftWing,
                        initialWideSliceAlpha = curWideSlice,
                    )
                )
            } else {
                val exitStart = curPose.copy(zDp = (curPose.zDp - 4f).coerceAtLeast(3f))
                val exitDest = RawPanelPose(
                    xDp = curPose.xDp,
                    zDp = (curPose.zDp - 14f).coerceAtLeast(3f),
                    yawDeg = curPose.yawDeg,
                )
                nextSlots.add(
                    slot.copy(
                        fromPose = exitStart,
                        toPose = exitDest,
                        mode = PanelTransitionMode.EXITING,
                        initialAlpha = curAlpha,
                        morphWideBoardId = null,
                        initialWideSliceAlpha = 0f,
                    )
                )
            }
        }

        // 3. Mount or glide active 780.dp @multi target instances when in multi-board mode (2..5)
        if (nextMulti) {
            val keepTwoBoardMorphWarm = (activeIds.size == 2)
            val splitLeftHeightVal = activeIds.firstOrNull()?.let { boardHeightsValById[it] } ?: SINGLE_STOCK_SHELL_HEIGHT.value
            val splitRightHeightVal = activeIds.getOrNull(1)?.let { boardHeightsValById[it] } ?: SINGLE_STOCK_SHELL_HEIGHT.value
            val splitLeftWinsFront = splitLeftHeightVal >= splitRightHeightVal
            activeIds.forEachIndexed { idx, boardId ->
                val instKey = multiKeyByBoardId[boardId] ?: slotFallbackMultiKeyOf(boardId)
                val dest = targetPoseMap[boardId] ?: RawPanelPose(0f, COCKPIT_MULTI_BASE_Z_FORWARD.value, 0f)
                val existing = existingByKey[instKey]
                val wasDormantPoolSlot = existing != null && existing.isDormantHidden

                if (existing != null && !wasDormantPoolSlot) {
                    val curPose = liveSlotPoses[instKey] ?: dest
                    val curWideSlice = liveWideSliceAlphas[instKey] ?: 0f
                    if (existing.mode == PanelTransitionMode.MERGE_WING_TO_WIDE || curWideSlice > 0.004f) {
                        // Rapid mid-flight reversal (2 -> 1 -> 2): reverse smoothly from live pose & live 2D morph progress!
                        nextSlots.add(
                            existing.copy(
                                boardId = boardId,
                                showAsFirstBoard = (boardId == nextFirstId),
                                fromPose = curPose,
                                toPose = dest,
                                mode = PanelTransitionMode.SPLIT_WING_FROM_WIDE,
                                initialAlpha = 1f,
                                morphWideBoardId = existing.morphWideBoardId ?: nextFirstId,
                                isLeftMorphWing = (idx == 0),
                                initialWideSliceAlpha = curWideSlice,
                            )
                        )
                    } else {
                        nextSlots.add(
                            existing.copy(
                                boardId = boardId,
                                showAsFirstBoard = (boardId == nextFirstId),
                                fromPose = curPose,
                                toPose = dest,
                                mode = PanelTransitionMode.STEADY_GLIDE,
                                initialAlpha = 1f,
                                morphWideBoardId = if (keepTwoBoardMorphWarm) nextFirstId else null,
                                isLeftMorphWing = (idx == 0),
                                initialWideSliceAlpha = 0f,
                            )
                        )
                    }
                } else if (isModeMorph) {
                    // 1 -> 2: Wake pre-warmed resident 780.dp wing at 100% outer opacity directly at ±640.dp borders!
                    val isLeftWing = if (activeIds.size == 2) (idx == 0) else (dest.xDp < 0f)
                    val isFrontWing = if (isLeftWing) splitLeftWinsFront else !splitLeftWinsFront
                    val spawnFrom = edgeAlignedDockPose(isLeftWing = isLeftWing, isFrontWing = isFrontWing)
                    nextSlots.add(
                        MountedBoardSlot(
                            instanceKey = instKey,
                            boardId = boardId,
                            fixedWidthDp = MULTI_BOARD_FIXED_WIDTH,
                            isMultiMode = true,
                            showAsFirstBoard = (boardId == nextFirstId),
                            fromPose = spawnFrom,
                            toPose = dest,
                            mode = PanelTransitionMode.SPLIT_WING_FROM_WIDE,
                            initialAlpha = 1f,
                            morphWideBoardId = prevFirstId,
                            isLeftMorphWing = isLeftWing,
                            initialWideSliceAlpha = 1f,
                        )
                    )
                } else {
                    // 2 -> 3 -> 4 -> 5: Standard new 780.dp board materializing into non-overlapping outer arc slot
                    val spawnFrom = dest.copy(zDp = (dest.zDp - 12f).coerceAtLeast(4f))
                    nextSlots.add(
                        MountedBoardSlot(
                            instanceKey = instKey,
                            boardId = boardId,
                            fixedWidthDp = MULTI_BOARD_FIXED_WIDTH,
                            isMultiMode = true,
                            showAsFirstBoard = (boardId == nextFirstId),
                            fromPose = spawnFrom,
                            toPose = dest,
                            mode = PanelTransitionMode.ENTERING,
                            initialAlpha = 0f,
                            morphWideBoardId = null,
                            isLeftMorphWing = (idx == 0),
                            initialWideSliceAlpha = 0f,
                        )
                    )
                }
            }
        }

        // 4. Ensure both resident 780.dp pool slots stay permanently mounted in DORMANT_HIDDEN when not active/fading
        val presentKeys = nextSlots.mapTo(HashSet(nextSlots.size * 2)) { it.instanceKey }
        RESIDENT_MULTI_POOL_KEYS.forEachIndexed { poolIdx, poolKey ->
            if (poolKey !in presentKeys) {
                val parked = dormantMultiPose(isLeftSlot = poolIdx == 0)
                val warmBoardId = if (!nextMulti && poolIdx == 0) nextFirstId else PLACEHOLDER_WARM_BOARD_ID
                nextSlots.add(
                    MountedBoardSlot(
                        instanceKey = poolKey,
                        boardId = existingByKey[poolKey]?.boardId ?: warmBoardId,
                        fixedWidthDp = MULTI_BOARD_FIXED_WIDTH,
                        isMultiMode = true,
                        showAsFirstBoard = (poolIdx == 0 && !nextMulti),
                        fromPose = parked,
                        toPose = parked,
                        mode = PanelTransitionMode.DORMANT_HIDDEN,
                        initialAlpha = 0f,
                        morphWideBoardId = if (!nextMulti) nextFirstId else null,
                        isLeftMorphWing = (poolIdx == 0),
                        initialWideSliceAlpha = if (!nextMulti) 1f else 0f,
                    )
                )
            }
        }

        val hasAddition = activeIds.size > committedIds.size
        isTransitioning = true
        committedIds = activeIds
        transitionDurationMs = when {
            isModeMorph -> 680
            hasAddition -> 760
            else -> 680
        }
        leftFromPose = liveLeft
        leftToPose = targetLeft
        rightFromPose = liveRight
        rightToPose = targetRight
        topTabFromPose = liveTopTab
        topTabToPose = targetTopTab
        mountedBoardSlots = nextSlots
        rawClock.floatValue = 0f
        transitionSeq++
    }

    fun pruneTransparentExits(curRawT: Float) {
        val hasCompletedPrunable = mountedBoardSlots.any { slot ->
            slot.isPrunableExit && computeSlotAlphaAt(curRawT, slot.mode, slot.initialAlpha) <= 0.004f
        }
        if (!hasCompletedPrunable) return

        val nextFirstId = committedIds.firstOrNull() ?: SCREEN_PRIMARY
        val singleModeTarget = committedIds.size <= 1
        val parkedWidePose = RawPanelPose(0f, DORMANT_PARKED_Z_DP, 0f)
        val updated = ArrayList<MountedBoardSlot>(mountedBoardSlots.size)
        for (slot in mountedBoardSlots) {
            if (!slot.isPrunableExit) {
                updated.add(slot)
                continue
            }
            val a = computeSlotAlphaAt(curRawT, slot.mode, slot.initialAlpha)
            if (a > 0.004f) {
                updated.add(slot)
            } else if (slot.instanceKey == RESIDENT_WIDE_INSTANCE_KEY) {
                // Keep resident 1280.dp [SpatialWindow] parked silently at z = 6.dp in DORMANT_HIDDEN
                updated.add(
                    slot.copy(
                        boardId = nextFirstId,
                        showAsFirstBoard = true,
                        fromPose = parkedWidePose,
                        toPose = parkedWidePose,
                        mode = PanelTransitionMode.DORMANT_HIDDEN,
                        initialAlpha = 0f,
                    )
                )
            } else if (slot.instanceKey in RESIDENT_MULTI_POOL_KEYS) {
                // Keep resident 780.dp pool [SpatialWindow] parked silently behind at z = 6.dp (0 destroy/create!)
                val isSlot0 = slot.instanceKey == RESIDENT_MULTI_SLOT_0_KEY
                val parked = dormantMultiPose(isLeftSlot = isSlot0)
                updated.add(
                    slot.copy(
                        boardId = if (singleModeTarget && isSlot0) nextFirstId else PLACEHOLDER_WARM_BOARD_ID,
                        showAsFirstBoard = (singleModeTarget && isSlot0),
                        fromPose = parked,
                        toPose = parked,
                        mode = PanelTransitionMode.DORMANT_HIDDEN,
                        initialAlpha = 0f,
                        morphWideBoardId = if (singleModeTarget) nextFirstId else null,
                        isLeftMorphWing = isSlot0,
                        initialWideSliceAlpha = if (singleModeTarget) 1f else 0f,
                    )
                )
            }
        }
        mountedBoardSlots = updated
    }

    fun settleAtTarget(
        activeIds: List<String>,
        targetPoseMap: Map<String, RawPanelPose>,
    ) {
        isTransitioning = false
        rawClock.floatValue = 1f
        val targetLeft = targetPoseMap[POSE_KEY_LEFT_WATCHLIST] ?: leftToPose
        val targetRight = targetPoseMap[POSE_KEY_RIGHT_NEWS] ?: rightToPose
        val targetTopTab = topTabPoseForFirstBoard(resolveFirstBoardPose(activeIds, targetPoseMap))
        leftFromPose = targetLeft
        leftToPose = targetLeft
        rightFromPose = targetRight
        rightToPose = targetRight
        topTabFromPose = targetTopTab
        topTabToPose = targetTopTab
        mountedBoardSlots = buildSettledSlots(activeIds, targetPoseMap)
    }
}

/**
 * Circumscribed Edge-to-Edge Tangent Chaining around the user's viewing sphere (`radiusDpVal` ~ 3400 dp):
 * - Unlike inscribed-circle center placement (which pushed side rails ~110 dp forward and sank inner board edges
 *   to `z < 0` behind `CenterMarketWindow`), tangent edge-chaining hinges every adjacent window directly from
 *   the neighbor's outer edge across `gap` (`0.0 dp` Z-step protrusion at every seam!).
 * - Every panel's entire surface stays strictly at `z >= COCKPIT_BASE_Z_FORWARD > 0.dp`, guaranteeing 100%
 *   unobstructed ray-cast and hand-touch hit-testing across all 1..5 boards.
 */
private fun computeTangentCockpitLayout(
    boardIds: List<String>,
    boardWidthDp: Dp,
    boardGapDp: Dp,
    radiusDpVal: Float,
): CockpitTangentLayout {
    val n = boardIds.size.coerceAtLeast(1)
    val w = boardWidthDp.value
    val g = boardGapDp.value
    val sideGap = SIDE_RAIL_ARC_GAP.value
    val wLeft = LEFT_WATCHLIST_ARC_WIDTH.value
    val wRight = RIGHT_NEWS_ARC_WIDTH.value
    val baseZ = if (n <= 1) COCKPIT_BASE_Z_FORWARD.value else COCKPIT_MULTI_BASE_Z_FORWARD.value
    val r = radiusDpVal.coerceAtLeast(1600f)

    val boardPoses = HashMap<String, RawPanelPose>(n * 2)

    var rightEdgeX: Float
    var rightEdgeZ: Float
    var rightAng: Float

    var leftEdgeX: Float
    var leftEdgeZ: Float
    var leftAng: Float

    if (n % 2 == 1) {
        val mid = (n - 1) / 2
        boardPoses[boardIds[mid]] = RawPanelPose(xDp = 0f, zDp = baseZ, yawDeg = 0f)
        rightEdgeX = w * 0.5f
        rightEdgeZ = baseZ
        rightAng = 0f

        leftEdgeX = -w * 0.5f
        leftEdgeZ = baseZ
        leftAng = 0f

        for (i in (mid + 1) until n) {
            val stepTurn = 2f * atan((w + g) / (2f * r))
            val nextAng = rightAng + stepTurn
            val midAng = 0.5f * (rightAng + nextAng)
            val inX = rightEdgeX + g * cos(midAng)
            val inZ = rightEdgeZ + g * sin(midAng)
            val cx = inX + 0.5f * w * cos(nextAng)
            val cz = inZ + 0.5f * w * sin(nextAng)
            // PICO SPR `ISpaceWindowAttributes.setRotateAxis(0, 1, 0)` uses right-handed +Y = Up:
            // right-side panels (x > 0) require -yawDeg (< 0) to turn leftward toward the user at (0, 0, +R)!
            val yawDeg = (-Math.toDegrees(nextAng.toDouble())).toFloat()
            boardPoses[boardIds[i]] = RawPanelPose(xDp = cx, zDp = cz, yawDeg = yawDeg)
            rightEdgeX = inX + w * cos(nextAng)
            rightEdgeZ = inZ + w * sin(nextAng)
            rightAng = nextAng
        }

        for (i in (mid - 1) downTo 0) {
            val stepTurn = 2f * atan((w + g) / (2f * r))
            val nextAng = leftAng + stepTurn
            val midAng = 0.5f * (leftAng + nextAng)
            val inX = leftEdgeX - g * cos(midAng)
            val inZ = leftEdgeZ + g * sin(midAng)
            val cx = inX - 0.5f * w * cos(nextAng)
            val cz = inZ + 0.5f * w * sin(nextAng)
            // Left-side panels (x < 0) require +yawDeg (> 0) to turn rightward toward the user at (0, 0, +R)!
            val yawDeg = (+Math.toDegrees(nextAng.toDouble())).toFloat()
            boardPoses[boardIds[i]] = RawPanelPose(xDp = cx, zDp = cz, yawDeg = yawDeg)
            leftEdgeX = inX - w * cos(nextAng)
            leftEdgeZ = inZ + w * sin(nextAng)
            leftAng = nextAng
        }
    } else {
        val rightMid = n / 2
        val leftMid = rightMid - 1
        val firstTurn = atan((0.5f * g + 0.5f * w) / r)

        // Right inner board
        val rInX = 0.5f * g
        val rInZ = baseZ
        val rCx = rInX + 0.5f * w * cos(firstTurn)
        val rCz = rInZ + 0.5f * w * sin(firstTurn)
        boardPoses[boardIds[rightMid]] = RawPanelPose(
            xDp = rCx,
            zDp = rCz,
            yawDeg = (-Math.toDegrees(firstTurn.toDouble())).toFloat(),
        )
        rightEdgeX = rInX + w * cos(firstTurn)
        rightEdgeZ = rInZ + w * sin(firstTurn)
        rightAng = firstTurn

        // Left inner board
        val lInX = -0.5f * g
        val lInZ = baseZ
        val lCx = lInX - 0.5f * w * cos(firstTurn)
        val lCz = lInZ + 0.5f * w * sin(firstTurn)
        boardPoses[boardIds[leftMid]] = RawPanelPose(
            xDp = lCx,
            zDp = lCz,
            yawDeg = (+Math.toDegrees(firstTurn.toDouble())).toFloat(),
        )
        leftEdgeX = lInX - w * cos(firstTurn)
        leftEdgeZ = lInZ + w * sin(firstTurn)
        leftAng = firstTurn

        for (i in (rightMid + 1) until n) {
            val stepTurn = 2f * atan((w + g) / (2f * r))
            val nextAng = rightAng + stepTurn
            val midAng = 0.5f * (rightAng + nextAng)
            val inX = rightEdgeX + g * cos(midAng)
            val inZ = rightEdgeZ + g * sin(midAng)
            val cx = inX + 0.5f * w * cos(nextAng)
            val cz = inZ + 0.5f * w * sin(nextAng)
            val yawDeg = (-Math.toDegrees(nextAng.toDouble())).toFloat()
            boardPoses[boardIds[i]] = RawPanelPose(xDp = cx, zDp = cz, yawDeg = yawDeg)
            rightEdgeX = inX + w * cos(nextAng)
            rightEdgeZ = inZ + w * sin(nextAng)
            rightAng = nextAng
        }

        for (i in (leftMid - 1) downTo 0) {
            val stepTurn = 2f * atan((w + g) / (2f * r))
            val nextAng = leftAng + stepTurn
            val midAng = 0.5f * (leftAng + nextAng)
            val inX = leftEdgeX - g * cos(midAng)
            val inZ = leftEdgeZ + g * sin(midAng)
            val cx = inX - 0.5f * w * cos(nextAng)
            val cz = inZ + 0.5f * w * sin(nextAng)
            val yawDeg = (+Math.toDegrees(nextAng.toDouble())).toFloat()
            boardPoses[boardIds[i]] = RawPanelPose(xDp = cx, zDp = cz, yawDeg = yawDeg)
            leftEdgeX = inX - w * cos(nextAng)
            leftEdgeZ = inZ + w * sin(nextAng)
            leftAng = nextAng
        }
    }

    // Chain Left Watchlist Rail flush from Board 0's outer-left edge
    val leftRailTurn = 2f * atan((0.5f * w + sideGap + 0.5f * wLeft) / (2f * r))
    val leftRailAng = leftAng + leftRailTurn
    val leftMidAng = 0.5f * (leftAng + leftRailAng)
    val lRailInX = leftEdgeX - sideGap * cos(leftMidAng)
    val lRailInZ = leftEdgeZ + sideGap * sin(leftMidAng)
    val lRailCx = lRailInX - 0.5f * wLeft * cos(leftRailAng)
    val lRailCz = lRailInZ + 0.5f * wLeft * sin(leftRailAng)
    val leftPose = RawPanelPose(
        xDp = lRailCx,
        zDp = lRailCz,
        yawDeg = (+Math.toDegrees(leftRailAng.toDouble())).toFloat(),
    )

    // Chain Right News Drawer flush from Board (n-1)'s outer-right edge
    val rightRailTurn = 2f * atan((0.5f * w + sideGap + 0.5f * wRight) / (2f * r))
    val rightRailAng = rightAng + rightRailTurn
    val rightMidAng = 0.5f * (rightAng + rightRailAng)
    val rRailInX = rightEdgeX + sideGap * cos(rightMidAng)
    val rRailInZ = rightEdgeZ + sideGap * sin(rightMidAng)
    val rRailCx = rRailInX + 0.5f * wRight * cos(rightRailAng)
    val rRailCz = rRailInZ + 0.5f * wRight * sin(rightRailAng)
    val rightPose = RawPanelPose(
        xDp = rRailCx,
        zDp = rRailCz,
        yawDeg = (-Math.toDegrees(rightRailAng.toDouble())).toFloat(),
    )

    return CockpitTangentLayout(
        leftWatchlist = leftPose,
        rightNews = rightPose,
        boardsById = boardPoses,
    )
}

private fun desiredBoardShellHeightFor(
    board: MarketBoardState,
): Dp {
    val count = if (board.selectedSymbols.isEmpty()) {
        1
    } else {
        max(board.selectedSymbols.size, board.marketPanels.size).coerceAtLeast(1)
    }
    if (count <= 2) return SINGLE_STOCK_SHELL_HEIGHT
    return (MULTI_STOCK_CHROME_NO_BANNER + MULTI_STOCK_FIXED_CARD_HEIGHT * count + MULTI_STOCK_CARD_GAP * (count - 1))
        .coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)
}

@Stable
private class BoardVisualSession {
    val customRangeByPeriod = HashMap<String, Pair<String, String>>()
    var lastScrollPx: Int = 0
    val symbolEnterUptimeMs = HashMap<String, Long>()
    private var primedInitial = false
    var modeChoreographer: BoardModeChoreographer? = null
        private set

    fun getOrCreateModeChoreographer(
        rawMode: String,
        firstPanel: StockMarketPanel?,
    ): BoardModeChoreographer {
        val existing = modeChoreographer
        if (existing != null) return existing
        return BoardModeChoreographer(rawMode, firstPanel).also {
            modeChoreographer = it
        }
    }

    fun syncSymbols(selectedSymbols: List<String>, nowUptimeMs: Long) {
        if (!primedInitial) {
            primedInitial = true
            selectedSymbols.forEach { sym ->
                symbolEnterUptimeMs[sym] = 0L
            }
            return
        }
        val activeSet = selectedSymbols.toSet()
        symbolEnterUptimeMs.keys.retainAll(activeSet)
        selectedSymbols.forEach { sym ->
            if (!symbolEnterUptimeMs.containsKey(sym)) {
                symbolEnterUptimeMs[sym] = nowUptimeMs
            }
        }
    }

    fun alignPendingSymbolRevealsToNow(nowUptimeMs: Long) {
        for (entry in symbolEnterUptimeMs.entries) {
            val ts = entry.value
            if (ts > 0L && (nowUptimeMs - ts) < 320L) {
                entry.setValue(nowUptimeMs)
            }
        }
    }
}

private fun fmt2(v: Double?, signed: Boolean = false, suffix: String = ""): String {
    if (v == null) return "--"
    val base = if (signed) String.format(Locale.US, "%+.2f", v) else String.format(Locale.US, "%.2f", v)
    return "$base$suffix"
}

private fun fmtPriceSmart(v: Double?, prefix: String = "", signed: Boolean = false): String {
    if (v == null) return "--"
    val hasThirdDecimal = abs((v * 1000.0).roundToInt()) % 10 != 0
    val fmt = when {
        signed && hasThirdDecimal -> "%+.3f"
        signed -> "%+.2f"
        hasThirdDecimal -> "%.3f"
        else -> "%.2f"
    }
    return "$prefix${String.format(Locale.US, fmt, v)}"
}

private fun currencySymbolOf(market: String, symbol: String): String =
    if (market.equals("hk", ignoreCase = true) || (symbol.length == 5 && symbol.startsWith("0"))) "HK$" else "¥"

private fun exchangeLabelOf(symbol: String, market: String, industry: String): String {
    val ex = when {
        market.equals("hk", ignoreCase = true) || (symbol.length == 5 && symbol.startsWith("0")) -> "HKEX · 港交所"
        symbol.startsWith("688") -> "SSE STAR · 科创板"
        symbol.startsWith("6") -> "SSE · 上交所"
        symbol.startsWith("30") -> "SZSE ChiNext · 创业板"
        symbol.startsWith("0") -> "SZSE · 深交所"
        symbol.startsWith("920") -> "BSE · 北交所"
        symbol.startsWith("8") || symbol.startsWith("4") -> "NEEQ · 新三板"
        else -> "BSE · 北交所"
    }
    return if (industry.isNotBlank()) "$ex · $industry" else ex
}

/**
 * Center Market Window (`CenterMarketWindow`, `1280×820 dp`):
 * Restored 1:1 to the original desktop project's Apple Stocks Charcoal Dark (`#1C1C1E`) aesthetic:
 * - Frameless `.window-topbar` with expandable `上证 / 深证 / 创业板 / 科创50` live index strip & compute status
 * - `.stock-hero` (`28sp` bold code + `20sp` muted name + exchange subtitle + `30×30dp` quiet icon buttons)
 * - `.price-bar` (`30sp` monospace price + signed delta + `#9B2C2C`/`#1F7A4C` `PctPill` + capsule period tabs)
 * - Borderless transparent K-Line / Intraday / CYQ chart canvas with exact MA5/10/20/60 swatches
 * - Condensed single-row `关键指标` & `我的持仓` hairline strips
 * - Bottom `.pred-card` playing-card shelf (`+` launch card + natural-week verdict cards -> enters `StageStyle.Mixed`)
 * - Adaptive `2 / 4` multi-stock comparison grid when multiple stocks are checked in the Left Watchlist Rail.
 */
@Composable
fun CenterMarketScreen() {
    val shellFlow = remember {
        WorkbenchStore.state
            .map { buildCockpitShellSlice(it) }
            .distinctUntilChanged()
    }
    val shell by shellFlow.collectAsState(initial = buildCockpitShellSlice(WorkbenchStore.state.value))
    val navigator = LocalSpatialNavigator.current
    val localContext = LocalContext.current
    val activity = localContext as? ComponentActivity
    val lengthConverter = LocalPhysicalLengthConverter.current

    // Synchronously close companion popups and Stage whenever the primary Center Market Window is closed
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                WorkbenchStore.onHeadsetResumed()
            } else if (event == Lifecycle.Event.ON_DESTROY && activity?.isChangingConfigurations != true) {
                WorkbenchStore.closeAllCompanionContainersOnMainExit(navigator, ALL_COMPANION_WINDOW_IDS)
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        if (WorkbenchStore.consumeInitialSideWindowsAutoOpen()) {
            WorkbenchStore.setMultiWindowExpanded(true)
        }
    }

    val pendingDeepLink by WorkbenchStore.pendingDeepLink.collectAsState()
    LaunchedEffect(pendingDeepLink?.nonce) {
        val req = pendingDeepLink ?: return@LaunchedEffect
        if (req.targetTab == "debate") {
            delay(350L)
            WorkbenchStore.switchToDebateImmersiveTab(navigator = navigator, toggleIfAlreadyOpen = false)
            if (req.stockSymbol == null) {
                WorkbenchStore.clearPendingDeepLink(req.nonce)
            }
        } else if (req.targetTab == "watchlist") {
            WorkbenchStore.switchToWatchlistTab(navigator)
            WorkbenchStore.clearPendingDeepLink(req.nonce)
        }
    }

    // Ergonomically calibrated to PICO OS 6 `WorldScale.Dynamic` seated viewing sphere (~1.32m / ~1820 dp):
    // Curves all 1..5 boards & side rails into a natural concave cockpit (`2 boards: ±12.3°`, `3 boards: 0°/±24.7°`,
    // `5 boards: 0°/±24.7°/±49.3°`, rails `±66.8°`) so every board's surface normal points directly at the wearer's eyes.
    val viewSphereRadiusVal = remember(lengthConverter) {
        runCatching { lengthConverter.lengthToDp(1.32f, LengthUnit.Meters).value }
            .getOrDefault(1820f)
            .coerceIn(1700f, 1980f)
    }

    val activeIds = shell.boardIds.ifEmpty { listOf(SCREEN_PRIMARY) }
    val activeCount = activeIds.size.coerceIn(1, 5)
    val targetBoardWidthDp = remember(activeCount) { boardWidthForCount(activeCount) }
    val targetGapDp = remember(activeCount) { boardGapForCount(activeCount) }
    val targetLayout = remember(activeIds, targetBoardWidthDp, targetGapDp, viewSphereRadiusVal) {
        computeTangentCockpitLayout(
            boardIds = activeIds,
            boardWidthDp = targetBoardWidthDp,
            boardGapDp = targetGapDp,
            radiusDpVal = viewSphereRadiusVal,
        )
    }
    val targetPoseMap = remember(targetLayout) { targetLayout.poseMapWithRails() }

    val cachedBoardSnaps = remember { HashMap<String, MarketBoardState>() }
    val boardSessions = remember { HashMap<String, BoardVisualSession>() }
    for (b in WorkbenchStore.state.value.marketBoards) {
        cachedBoardSnaps[b.boardId] = b
    }

    val knownBoardHeightsById = HashMap<String, Float>(cachedBoardSnaps.size + shell.boardHeightsValById.size + 2)
    for ((id, snap) in cachedBoardSnaps) {
        knownBoardHeightsById[id] = desiredBoardShellHeightFor(snap).value
    }
    knownBoardHeightsById.putAll(shell.boardHeightsValById)

    // Silky 90fps Zero-Twitch Cockpit Glide Choreographer:
    // - Synchronously primes `rawClock = 0f`, `enteringIds`, and `startPoses = livePoses` during composition BEFORE
    //   Frame 0 draws, eliminating 1-frame `LaunchedEffect` lag flashes or sideways jumps!
    val glideController = remember {
        CockpitGlideController(
            initialIds = activeIds,
            initialPoses = targetPoseMap,
        )
    }
    glideController.syncInComposition(
        activeIds = activeIds,
        targetPoseMap = targetPoseMap,
        boardHeightsValById = knownBoardHeightsById,
    )

    if (cachedBoardSnaps.size > 8 || boardSessions.size > 12) {
        val keepIds = HashSet<String>(activeIds.size + glideController.mountedBoardSlots.size + 2)
        keepIds.addAll(activeIds)
        keepIds.add(PLACEHOLDER_WARM_BOARD_ID)
        glideController.mountedBoardSlots.forEach { slot ->
            keepIds.add(slot.boardId)
            slot.morphWideBoardId?.let { keepIds.add(it) }
        }
        if (cachedBoardSnaps.size > 8) {
            cachedBoardSnaps.keys.retainAll(keepIds)
        }
        if (boardSessions.size > 12) {
            boardSessions.keys.retainAll(keepIds)
        }
    }

    val latestActiveIds by rememberUpdatedState(activeIds)
    val latestTargetPoseMap by rememberUpdatedState(targetPoseMap)

    LaunchedEffect(glideController.transitionSeq) {
        if (glideController.transitionSeq == 0) return@LaunchedEffect
        val durationNs = glideController.transitionDurationMs.coerceAtLeast(120) * 1_000_000L
        var startNs = 0L
        while (true) {
            val nowNs = withFrameNanos { it }
            if (startNs == 0L) startNs = nowNs
            val frac = ((nowNs - startNs).toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)
            glideController.rawClock.floatValue = frac
            glideController.pruneTransparentExits(frac)
            if (frac >= 1f) break
        }
        glideController.settleAtTarget(latestActiveIds, latestTargetPoseMap)
    }

    val worldCenterAnchor = remember { NormalizedPoint3D(0.5f, 0.5f, 0f) }
    val glideState: State<Float> = glideController.rawClock
    val mountedSlots = glideController.mountedBoardSlots
    val firstBoardLiveHeightVal = remember { mutableFloatStateOf(shell.firstBoardTargetHeightDp.value) }
    val zeroDebateVeilState = remember { mutableFloatStateOf(0f) }

    // Smoothly fade out & hibernate all Shared-Space cockpit Augment windows when entering Full-Space `推演` Stage,
    // and restore all 1..5 resident boards in-place with 0ms recreation when returning to `自选`.
    val cockpitVisibilityState = animateFloatAsState(
        targetValue = if (shell.activeTopTab == SpatialTopTab.DEBATE) 0f else 1f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "cockpitVisibilityFade",
    )
    var wasInDebateStage by remember { mutableStateOf(shell.activeTopTab == SpatialTopTab.DEBATE) }
    LaunchedEffect(shell.activeTopTab) {
        if (shell.activeTopTab == SpatialTopTab.DEBATE) {
            wasInDebateStage = true
        } else if (wasInDebateStage) {
            wasInDebateStage = false
            runCatching { navigator.closeStage() }
        }
    }
    DisposableEffect(activity) {
        // 宿主窗口是系统默认的 2560×1440 空白 2D 窗口，所有可交互内容都在独立的悬浮面板窗口里。
        // 若它可触摸，眼手交互（注视 + 捏合）会把捏合发给它而不是前方的看板（实测 3 个看板时第一个看板的「＋」被拦截）。
        // 与推演页一致：始终仅设置 FLAG_NOT_TOUCHABLE（不动 FLAG_NOT_FOCUSABLE），各悬浮面板触控不受影响。
        val hostWin = activity?.window
        hostWin?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        onDispose {
            hostWin?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        }
    }

    CompositionLocalProvider(
        LocalCockpitVisibilityState provides cockpitVisibilityState,
        LocalDebateDeckVeilState provides zeroDebateVeilState,
    ) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        // 0. Invisible empty ECS Entity anchored at CenterMarketWindow's exact (0.5, 0.5, 0) back-plane origin
        //    (NO alpha=0f graphicsLayer so SpatialAdapterBackend never culls its ECS transform in Full Space!)
        CenterWindowExactOriginProbe()

        // 1. Left Watchlist Rail (`自选`, hibernates seamlessly when entering Full-Space `推演`)
        if (shell.multiWindowExpanded) {
            GlidingSpatialAugmentPanel(
                anchor = worldCenterAnchor,
                fromPose = glideController.leftFromPose,
                toPose = glideController.leftToPose,
                glideProgressState = glideState,
                mode = PanelTransitionMode.STEADY_GLIDE,
                widthDp = LEFT_WATCHLIST_ARC_WIDTH,
                heightDp = SINGLE_STOCK_SHELL_HEIGHT,
                focusable = true,
            ) {
                LeftWatchlistScreen()
            }
        }

        // 1b. Dedicated Floating Top Tab Pill (`[ 自选 | 推演 ]` + sibling `⚙` Settings button aligned 1:1 with Full Space)
        IsolatedFloatingTopTabHost(
            anchor = worldCenterAnchor,
            fromPose = glideController.topTabFromPose,
            toPose = glideController.topTabToPose,
            firstBoardLiveHeightState = firstBoardLiveHeightVal,
            glideProgressState = glideState,
            activeTab = shell.activeTopTab,
            isDebateRunning = shell.isDebateRunning,
            lightsOutDimmingActive = shell.lightsOutDimmingActive,
            showSettingsModal = shell.showSettingsModal,
            navigator = navigator,
        )

        // 2. Unified Active + Outgoing Market Board Slots (`中间的主体窗口`)
        val sharedTwoBoardEnvelope = if (activeCount <= 2) shell.oneOrTwoBoardEnvelopeDp else null
        mountedSlots.forEach { slot ->
            key(slot.instanceKey) {
                val isActiveHeightReporter = (
                    slot.showAsFirstBoard &&
                        !slot.isDormantHidden &&
                        !slot.isOutgoing &&
                        slot.mode != PanelTransitionMode.PREPARE_WIDE_BACKING_IN
                    ) || (
                    slot.mode == PanelTransitionMode.MERGE_WING_TO_WIDE &&
                        slot.isLeftMorphWing
                    )
                PingPongMarketBoardSlot(
                    slot = slot,
                    anchor = worldCenterAnchor,
                    glideState = glideState,
                    sharedTwoBoardEnvelopeDp = sharedTwoBoardEnvelope,
                    cachedBoardSnaps = cachedBoardSnaps,
                    boardSessions = boardSessions,
                    firstBoardLiveHeightState = firstBoardLiveHeightVal,
                    reportFirstBoardHeight = isActiveHeightReporter,
                )
            }
        }

        // 3. Right News Drawer (`资讯`, fades smoothly with cockpitVisibilityState)
        if (shell.multiWindowExpanded) {
            GlidingSpatialAugmentPanel(
                anchor = worldCenterAnchor,
                fromPose = glideController.rightFromPose,
                toPose = glideController.rightToPose,
                glideProgressState = glideState,
                mode = PanelTransitionMode.STEADY_GLIDE,
                widthDp = RIGHT_NEWS_ARC_WIDTH,
                heightDp = SINGLE_STOCK_SHELL_HEIGHT,
                focusable = false,
            ) {
                RightNewsScreen()
            }
        }

        // 4. Foreground Centered Settings & Quick-Trade Modal Overlay (`focusable = true` for API key / price input)
        if (shell.hasModalOpen && shell.activeTopTab != SpatialTopTab.DEBATE) {
            Augment(
                anchor = worldCenterAnchor,
                alignment = AugmentContentAlignment.Center,
                offset = DpOffset3D(x = 0.dp, y = 0.dp, z = 140.dp),
                rotation3D = null,
                cornerRadius = 18.dp,
                enableMaterialBackground = false,
                focusable = true,
            ) {
                IsolatedCockpitModalHost()
            }
        }
    }
    }
}

@Composable
private fun IsolatedFloatingTopTabHost(
    anchor: NormalizedPoint3D,
    fromPose: RawPanelPose,
    toPose: RawPanelPose,
    firstBoardLiveHeightState: State<Float>,
    glideProgressState: State<Float>,
    activeTab: SpatialTopTab,
    isDebateRunning: Boolean,
    lightsOutDimmingActive: Boolean,
    showSettingsModal: Boolean,
    navigator: SpatialNavigator,
) {
    val lengthConverter = LocalPhysicalLengthConverter.current
    val windowDpMeters = remember(lengthConverter) {
        runCatching { lengthConverter.dpToLength(1000.dp, LengthUnit.Meters) / 1000f }
            .getOrDefault(0.000727f)
            .coerceIn(0.00035f, 0.0025f)
    }
    val liveFirstHeightDp = firstBoardLiveHeightState.value.dp
        .coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)
    val liveTopTabPose = if (fromPose == toPose) {
        toPose
    } else {
        computeSlotPoseAt(glideProgressState.value.coerceIn(0f, 1f), fromPose, toPose, PanelTransitionMode.STEADY_GLIDE)
    }
    SideEffect {
        CockpitSpatialAnchorBridge.updateTopTabLayoutInWindow(
            xDp = liveTopTabPose.xDp,
            yUpDp = liveFirstHeightDp.value * 0.5f + TOP_TAB_BAR_FLOATING_CENTER_OFFSET.value,
            zDp = liveTopTabPose.zDp,
            yawDeg = liveTopTabPose.yawDeg,
            boardHeightDp = liveFirstHeightDp.value,
            localDpMeters = windowDpMeters,
        )
    }
    val topBarYOffsetDp = -(liveFirstHeightDp * 0.5f + TOP_TAB_BAR_FLOATING_CENTER_OFFSET)
    GlidingSpatialAugmentPanel(
        anchor = anchor,
        fromPose = fromPose,
        toPose = toPose,
        yOffsetDp = topBarYOffsetDp,
        glideProgressState = glideProgressState,
        mode = PanelTransitionMode.STEADY_GLIDE,
        widthDp = null,
        heightDp = null,
        focusable = false,
    ) {
        SpatialDarkTopTabBar(
            activeTab = activeTab,
            isDebateRunning = isDebateRunning,
            onSelectTab = { tab ->
                when (tab) {
                    SpatialTopTab.WATCHLIST -> WorkbenchStore.switchToWatchlistTab(navigator)
                    SpatialTopTab.DEBATE -> WorkbenchStore.switchToDebateImmersiveTab(
                        navigator = navigator,
                        toggleIfAlreadyOpen = true,
                    )
                }
            },
            trailingContent = if (activeTab == SpatialTopTab.DEBATE && lightsOutDimmingActive) {
                {
                    SleekPillButton(
                        label = "🌑 恢复亮度",
                        small = true,
                        capsule = true,
                        variant = PillVariant.AmberSoft,
                        onClick = { WorkbenchStore.clearLightsOutDimming() },
                    )
                }
            } else {
                null
            },
        )
    }

    val settingsFromPose = remember(fromPose) { offsetPoseAlongLocalRight(fromPose, 156f) }
    val settingsToPose = remember(toPose) { offsetPoseAlongLocalRight(toPose, 156f) }
    GlidingSpatialAugmentPanel(
        anchor = anchor,
        fromPose = settingsFromPose,
        toPose = settingsToPose,
        yOffsetDp = topBarYOffsetDp,
        glideProgressState = glideProgressState,
        mode = PanelTransitionMode.STEADY_GLIDE,
        widthDp = 46.dp,
        heightDp = 46.dp,
        focusable = false,
    ) {
        FloatingTopBarSettingsButton(
            active = showSettingsModal,
            onClick = { WorkbenchStore.setShowSettingsModal(!showSettingsModal) },
        )
    }
}

@Composable
private fun FloatingTopBarSettingsButton(
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .subtleSpatialHover(scaleOnHover = 1.07f)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "打开设置" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(39.dp)
                .clip(CircleShape)
                .background(if (active) Color(0xFF2D2D33) else Color(0xF81C1C1E))
                .border(
                    1.dp,
                    if (active) Color(0x52FFFFFF) else AppColors.borderStrong,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "⚙",
                style = PicoTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (active) AppColors.textPrimary else AppColors.textSecondary,
            )
        }
    }
}

@Composable
private fun CenterWindowExactOriginProbe() {
    val densityVal = LocalDensity.current.density
    val probeRef = remember { arrayOfNulls<Entity>(1) }

    DisposableEffect(Unit) {
        onDispose {
            val ent = probeRef[0]
            if (CockpitSpatialAnchorBridge.windowCenterProbeEntity === ent) {
                CockpitSpatialAnchorBridge.windowCenterProbeEntity = null
            }
            ent?.destroy(true)
            probeRef[0] = null
        }
    }

    SpatialView(
        modifier = Modifier.size(10.dp),
        initial = { content, _ ->
            val probe = Entity()
            content.addEntity(probe)
            probeRef[0] = probe
            CockpitSpatialAnchorBridge.windowCenterProbeEntity = probe

            runCatching {
                val halfPx = 5f * densityVal
                val pBackCenter = content.convertPosition(
                    Vector3(halfPx, halfPx, 0f),
                    ViewCoordinateSpace.Local,
                    content.localSpatialCoordinateSpace,
                )
                val pRight1000Dp = content.convertPosition(
                    Vector3(halfPx + 1000f * densityVal, halfPx, 0f),
                    ViewCoordinateSpace.Local,
                    content.localSpatialCoordinateSpace,
                )
                probe.components[TransformComponent::class.java]?.setPosition(pBackCenter)
                val dx = pRight1000Dp.x - pBackCenter.x
                val dy = pRight1000Dp.y - pBackCenter.y
                val dz = pRight1000Dp.z - pBackCenter.z
                val spanM = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                val dpM = spanM / 1000f
                if (dpM in 0.00025f..0.0035f) {
                    CockpitSpatialAnchorBridge.windowLocalDpMeters = dpM
                }
            }
        },
        update = { _, _ -> },
    )
}

/**
 * Off-Screen Stunt-Double Ping-Pong Vertical Resize Host (`0` visible `PXR-HWUI: Resize` frames & `0%` VST bleed):
 * - Enforces the Golden Invariant: an `Augment` shell NEVER mutates its outer `Window` height while `windowAlpha > 0f`.
 * - Growing (`820 -> 1135 -> 1450 -> 1768.dp`): Standby shell resizes off-screen at `alpha = 0f` (`z = 6.dp`), waits for
 *   its `DialogLayout` measured height to match `expectedHeightPx` PLUS 7 VSyncs for Vulkan swapchain commit, and promotes
 *   at `zBoost = 0f` (`cur` steps back `-0.45.dp` for 6 VSyncs without mid-animation resize on shared `RenderThread`!).
 * - Shrinking (`1768 -> 1450 -> 1135 -> 820.dp`): Active shell FIRST shrinks its inner 2D Skia card (`540ms`, `0` resize),
 *   then swaps seamlessly to the tight `targetOuterH` standby shell and trims the old shell in idle so PICO OS 6 lifts the
 *   native `WorldSpaceNative` Caption Bar back up cleanly.
 * - `1 <-> 2` Boards with `3..5` Stocks: Resident `@wide`, `@multi_0`, and `@multi_1` stay pre-warmed at `H_max` in idle
 *   (`+740ms / +880ms`), so BOTH `1 -> 2` and `2 -> 1` run with `0` `PXR-HWUI: Resize`s while `computeWingVisualCardHeightAt`
 *   smoothly morphs the shorter wing's 2D Skia card height behind the taller front wing (`z = 16.4.dp > 15.2.dp`).
 */
@Composable
private fun PingPongMarketBoardSlot(
    slot: MountedBoardSlot,
    anchor: NormalizedPoint3D,
    glideState: State<Float>,
    sharedTwoBoardEnvelopeDp: Dp?,
    cachedBoardSnaps: Map<String, MarketBoardState>,
    boardSessions: MutableMap<String, BoardVisualSession>,
    firstBoardLiveHeightState: MutableFloatState,
    reportFirstBoardHeight: Boolean,
) {
    fun resolveHeights(st: WorkbenchUiState): Pair<Dp, Dp?> {
        val mainBoard = (if (slot.isOutgoing) cachedBoardSnaps[slot.boardId] else st.marketBoards.firstOrNull { it.boardId == slot.boardId })
            ?: cachedBoardSnaps[slot.boardId]
            ?: st.marketBoards.firstOrNull { it.boardId == slot.boardId }
        val ownH = (mainBoard?.let { desiredBoardShellHeightFor(it) } ?: SINGLE_STOCK_SHELL_HEIGHT)
            .coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)
        val wideH = slot.morphWideBoardId?.let { wid ->
            val wb = st.marketBoards.firstOrNull { it.boardId == wid } ?: cachedBoardSnaps[wid]
            wb?.let { desiredBoardShellHeightFor(it).coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT) }
        }
        return ownH to wideH
    }

    var heightPair by remember(slot.boardId, slot.morphWideBoardId) {
        mutableStateOf(resolveHeights(WorkbenchStore.state.value))
    }
    val prevMeta = remember { arrayOf<Any?>(slot.boardId, slot.morphWideBoardId, slot.isDormantHidden, slot.isOutgoing) }
    if (
        prevMeta[0] != slot.boardId ||
        prevMeta[1] != slot.morphWideBoardId ||
        prevMeta[2] != slot.isDormantHidden ||
        prevMeta[3] != slot.isOutgoing
    ) {
        prevMeta[0] = slot.boardId
        prevMeta[1] = slot.morphWideBoardId
        prevMeta[2] = slot.isDormantHidden
        prevMeta[3] = slot.isOutgoing
        heightPair = resolveHeights(WorkbenchStore.state.value)
    }

    LaunchedEffect(slot.boardId, slot.morphWideBoardId, slot.isDormantHidden, slot.isOutgoing) {
        if (slot.isDormantHidden) return@LaunchedEffect
        WorkbenchStore.state
            .map { st -> resolveHeights(st) }
            .distinctUntilChanged()
            .collect { pair -> heightPair = pair }
    }

    val (ownTargetHeightDp, morphWideHeightDp) = heightPair
    val isModeMorphInFlight = slot.mode == PanelTransitionMode.SPLIT_WING_FROM_WIDE ||
        slot.mode == PanelTransitionMode.HOLD_WIDE_BACKING_OUT ||
        slot.mode == PanelTransitionMode.MERGE_WING_TO_WIDE ||
        slot.mode == PanelTransitionMode.PREPARE_WIDE_BACKING_IN

    val baseDesiredOuterDp = when {
        sharedTwoBoardEnvelopeDp != null -> {
            max(
                max(sharedTwoBoardEnvelopeDp.value, ownTargetHeightDp.value),
                morphWideHeightDp?.value ?: 0f,
            ).dp
        }
        morphWideHeightDp != null && (isModeMorphInFlight || (slot.isDormantHidden && slot.initialWideSliceAlpha > 0.5f)) -> {
            max(ownTargetHeightDp.value, morphWideHeightDp.value).dp
        }
        else -> ownTargetHeightDp
    }.coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)

    val isResidentSlot = slot.instanceKey == RESIDENT_WIDE_INSTANCE_KEY ||
        slot.instanceKey in RESIDENT_MULTI_POOL_KEYS
    var hasMountedSecondShell by remember { mutableStateOf(isResidentSlot) }
    var activeIdx by remember { mutableIntStateOf(0) }
    val shellOuterDp = remember {
        mutableStateListOf(baseDesiredOuterDp.value, SINGLE_STOCK_SHELL_HEIGHT.value)
    }
    val shellMeasuredHeightPx = remember { mutableStateListOf(0, 0) }
    val shellShown = remember { mutableStateListOf(true, false) }
    val shellWarming = remember { mutableStateListOf(false, false) }
    val shellZBoost = remember { mutableStateListOf(0f, 0f) }
    val visualHeightAnim = remember { Animatable(ownTargetHeightDp.value) }
    val densityVal = LocalDensity.current.density

    val desiredOuterHeightDp = (if (isModeMorphInFlight) {
        max(baseDesiredOuterDp.value, shellOuterDp[activeIdx]).dp
    } else {
        baseDesiredOuterDp
    }).coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)

    val session = boardSessions.getOrPut(slot.boardId) { BoardVisualSession() }
    val morphWideSession = slot.morphWideBoardId?.let { wid ->
        boardSessions.getOrPut(wid) { BoardVisualSession() }
    }

    LaunchedEffect(desiredOuterHeightDp, ownTargetHeightDp, slot.isDormantHidden, slot.mode) {
        val targetOuterH = desiredOuterHeightDp.value
        val ownTargetH = ownTargetHeightDp.value

        if (slot.isDormantHidden) {
            val cur = activeIdx
            val other = 1 - cur
            shellShown[cur] = true
            shellShown[other] = false
            shellWarming[0] = false
            shellWarming[1] = false
            shellZBoost[0] = 0f
            shellZBoost[1] = 0f
            visualHeightAnim.snapTo(ownTargetH)
            val needCurResize = abs(shellOuterDp[cur] - targetOuterH) > 0.5f
            val needOtherTrim = hasMountedSecondShell && shellOuterDp[other] > targetOuterH + 0.5f
            if (needCurResize || needOtherTrim) {
                // Defer dormant wing/wide pre-allocation strictly past any active 520..680ms board animation on shared RenderThread!
                delay(if (slot.instanceKey == RESIDENT_MULTI_SLOT_1_KEY) 880L else 740L)
                if (abs(shellOuterDp[cur] - targetOuterH) > 0.5f) {
                    shellOuterDp[cur] = targetOuterH
                }
                if (hasMountedSecondShell && shellOuterDp[other] > targetOuterH + 0.5f) {
                    delay(140L)
                    shellOuterDp[other] = targetOuterH
                }
            }
            return@LaunchedEffect
        }

        if (slot.mode == PanelTransitionMode.PREPARE_WIDE_BACKING_IN) {
            // @wide is invisible (alpha = 0f at z = 6.dp) until t = 0.78 (~530ms): snap immediately while hidden!
            val cur = activeIdx
            val other = 1 - cur
            shellShown[cur] = true
            shellShown[other] = false
            shellWarming[0] = false
            shellWarming[1] = false
            shellZBoost[0] = 0f
            shellZBoost[1] = 0f
            if (abs(shellOuterDp[cur] - targetOuterH) > 0.5f) {
                shellOuterDp[cur] = targetOuterH
            }
            visualHeightAnim.snapTo(ownTargetH)
            return@LaunchedEffect
        }

        val cur = activeIdx
        val next = 1 - cur

        // Drain any in-flight 6-VSync backing overlap from an interrupted rapid click before reusing `next`
        if (shellShown[next]) {
            repeat(4) { withFrameNanos {} }
            shellShown[next] = false
            shellZBoost[cur] = 0f
            shellZBoost[next] = 0f
            repeat(2) { withFrameNanos {} }
        }
        shellWarming[cur] = false
        shellZBoost[cur] = 0f

        val isWingMorphMode = slot.mode == PanelTransitionMode.SPLIT_WING_FROM_WIDE ||
            slot.mode == PanelTransitionMode.MERGE_WING_TO_WIDE
        val curOuterH = shellOuterDp[cur]

        suspend fun awaitStandbyMeasuredAndCommitted(shellIndex: Int, targetDpVal: Float) {
            val expectedPx = (targetDpVal * densityVal).roundToInt()
            var waited = 0
            while (waited < 24 && abs(shellMeasuredHeightPx[shellIndex] - expectedPx) > 4) {
                withFrameNanos {}
                waited++
            }
            // Wait 7 additional VSyncs (~78ms) after DialogLayout measurement so RenderThread finishes
            // `PXR-HWUI: Resize` + `SPR-Page: rebuild page` + Vulkan frame commit before promotion!
            repeat(7) { withFrameNanos {} }
        }

        if (abs(targetOuterH - curOuterH) <= 0.5f) {
            shellWarming[next] = false
            if (isWingMorphMode) {
                visualHeightAnim.snapTo(ownTargetH)
            } else if (abs(visualHeightAnim.value - ownTargetH) > 0.5f) {
                val dur = if (ownTargetH > visualHeightAnim.value) 520 else 540
                visualHeightAnim.animateTo(
                    targetValue = ownTargetH,
                    animationSpec = tween(durationMillis = dur, easing = SoftSpatialGlideEasing),
                )
            } else {
                visualHeightAnim.snapTo(ownTargetH)
            }
            if (hasMountedSecondShell && shellOuterDp[next] > targetOuterH + 0.5f) {
                delay(160L)
                shellOuterDp[next] = targetOuterH
            }
            return@LaunchedEffect
        }

        if (targetOuterH > curOuterH + 0.5f) {
            // GROWING: 1) Allocate taller swapchain off-screen at alpha = 0f until measured & committed on GPU
            if (!hasMountedSecondShell) {
                hasMountedSecondShell = true
                withFrameNanos {}
            }
            val needsResizeOnNext = abs(shellOuterDp[next] - targetOuterH) > 0.5f
            shellOuterDp[next] = targetOuterH
            shellWarming[next] = true
            if (needsResizeOnNext) {
                awaitStandbyMeasuredAndCommitted(next, targetOuterH)
            } else {
                repeat(4) { withFrameNanos {} }
            }

            // Align new stock-row reveal clock right at promotion so row bloom and window expansion start together!
            session.alignPendingSymbolRevealsToNow(android.os.SystemClock.uptimeMillis())

            // 2) Promote `next` at exact final Z (`zBoost = 0f`) while `cur` steps back `-0.45.dp` for 6 VSyncs.
            //    CRITICAL: Do NOT resize `shellOuterDp[cur]` here — avoids a mid-animation `PXR-HWUI: Resize` stall!
            shellZBoost[next] = 0f
            shellZBoost[cur] = -0.45f
            shellShown[next] = true
            shellWarming[next] = false
            activeIdx = next

            if (isWingMorphMode) {
                visualHeightAnim.snapTo(ownTargetH)
                repeat(6) { withFrameNanos {} }
                shellShown[cur] = false
                shellZBoost[cur] = 0f
            } else {
                kotlinx.coroutines.coroutineScope {
                    launch {
                        repeat(6) { withFrameNanos {} }
                        shellShown[cur] = false
                        shellZBoost[cur] = 0f
                    }
                    visualHeightAnim.animateTo(
                        targetValue = ownTargetH,
                        animationSpec = tween(durationMillis = 520, easing = SoftSpatialGlideEasing),
                    )
                }
            }
        } else {
            // SHRINKING: 1) Smoothly shrink inner 2D card inside `cur` FIRST (`0` outer resize during 540ms motion!)
            if (isWingMorphMode) {
                visualHeightAnim.snapTo(ownTargetH)
            } else if (abs(visualHeightAnim.value - ownTargetH) > 0.5f) {
                visualHeightAnim.animateTo(
                    targetValue = ownTargetH,
                    animationSpec = tween(durationMillis = 540, easing = SoftSpatialGlideEasing),
                )
            } else {
                visualHeightAnim.snapTo(ownTargetH)
            }

            // 2) Warm tight `targetOuterH` standby shell off-screen (`0` resize if `next` was already `targetOuterH`!)
            if (!hasMountedSecondShell) {
                hasMountedSecondShell = true
                withFrameNanos {}
            }
            val needsResizeOnNext = abs(shellOuterDp[next] - targetOuterH) > 0.5f
            shellOuterDp[next] = targetOuterH
            shellWarming[next] = true
            if (needsResizeOnNext) {
                awaitStandbyMeasuredAndCommitted(next, targetOuterH)
            } else {
                repeat(4) { withFrameNanos {} }
            }

            // 3) Seamlessly promote tight `targetOuterH` shell at `zBoost = 0f`, hold `cur` backing 6 VSyncs, then trim `cur` in idle
            shellZBoost[next] = 0f
            shellZBoost[cur] = -0.45f
            shellShown[next] = true
            shellWarming[next] = false
            activeIdx = next

            repeat(6) { withFrameNanos {} }
            shellShown[cur] = false
            shellZBoost[cur] = 0f
            if (shellOuterDp[cur] > targetOuterH + 0.5f) {
                delay(160L)
                shellOuterDp[cur] = targetOuterH
            }
        }
    }

    val shellCount = if (hasMountedSecondShell) 2 else 1
    for (shellIdx in 0 until shellCount) {
        key(shellIdx) {
            val isShellVisible = !slot.isDormantHidden && shellShown[shellIdx]
            val panelMode = if (isShellVisible) slot.mode else PanelTransitionMode.DORMANT_HIDDEN
            // Keep hidden/dormant shells pinned to `STATIC_DORMANT_PARKED_POSE` so Compose 100% skips sleeping Dialogs!
            val panelFromPose = if (isShellVisible) slot.fromPose else STATIC_DORMANT_PARKED_POSE
            val panelToPose = if (isShellVisible) slot.toPose else STATIC_DORMANT_PARKED_POSE
            val isHostDormant = slot.isDormantHidden || (!shellShown[shellIdx] && !shellWarming[shellIdx])
            val isSessionDriver = isShellVisible && !slot.isOutgoing && shellIdx == activeIdx
            val outerH = shellOuterDp[shellIdx].dp.coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)
            val visualH = min(visualHeightAnim.value, shellOuterDp[shellIdx]).dp
                .coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)

            GlidingSpatialAugmentPanel(
                anchor = anchor,
                fromPose = panelFromPose,
                toPose = panelToPose,
                yOffsetDp = 0.dp,
                zBoostDp = if (isShellVisible) shellZBoost[shellIdx] else 0f,
                glideProgressState = glideState,
                mode = panelMode,
                initialAlpha = if (isShellVisible) slot.initialAlpha else 0f,
                widthDp = slot.fixedWidthDp,
                heightDp = null,
                focusable = false,
            ) {
                key(slot.boardId) {
                    IsolatedMarketBoardHost(
                        boardId = slot.boardId,
                        isFirstBoard = slot.showAsFirstBoard,
                        hasMultipleBoards = slot.isMultiMode,
                        isOutgoing = slot.isOutgoing,
                        isDormantHidden = isHostDormant,
                        isSessionDriver = isSessionDriver,
                        fixedBoardWidthDp = slot.fixedWidthDp,
                        outerEnvelopeHeightDp = outerH,
                        visualCardHeightDp = visualH,
                        boardSession = session,
                        morphWideBoardSession = morphWideSession,
                        fallbackSnap = cachedBoardSnaps[slot.boardId],
                        morphWideBoardId = slot.morphWideBoardId,
                        morphWideFallbackSnap = slot.morphWideBoardId?.let { cachedBoardSnaps[it] },
                        isLeftMorphWing = slot.isLeftMorphWing,
                        glideProgressState = glideState,
                        transitionMode = slot.mode,
                        initialWideSliceAlpha = slot.initialWideSliceAlpha,
                        measuredHeightPxList = shellMeasuredHeightPx,
                        shellIndex = shellIdx,
                        firstBoardLiveHeightState = firstBoardLiveHeightState,
                        reportFirstBoardHeight = reportFirstBoardHeight && isShellVisible && shellIdx == activeIdx,
                    )
                }
            }
        }
    }
}

private val StaticOpaqueGraphicsLayerBlock: GraphicsLayerScope.() -> Unit = {
    alpha = 1f
    scaleX = 1f
    scaleY = 1f
}

private val StaticHiddenGraphicsLayerBlock: GraphicsLayerScope.() -> Unit = {
    alpha = 0f
    scaleX = 1f
    scaleY = 1f
}

@Immutable
private data class DynamicCenteredCardShape(
    val cardHeightPx: Int,
    val cornerRadiusPx: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val clampedH = cardHeightPx.toFloat().coerceIn(1f, size.height)
        val topInset = (size.height - clampedH) * 0.5f
        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = topInset,
                right = size.width,
                bottom = topInset + clampedH,
                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
            )
        )
    }
}

/**
 * Isolated 90fps Pose-Gliding Augment Wrapper:
 * - Reads `glideProgressState.value` ONLY inside this thin scope so child screens (`LeftWatchlistScreen`,
 *   `IsolatedMarketBoardHost`, `RightNewsScreen`) are 100% SKIPPED by Compose during all frames of a 3D glide!
 * - Uses singleton `StaticOpaqueGraphicsLayerBlock` (`===` reference equality) whenever `alpha == 1f && scale == 1f`
 *   so rigid-body gliding windows (`LeftWatchlist`, `TopTab`, `RightNews`, `@multi` outer wrappers) submit ZERO
 *   redundant 2D `RenderThread` / `BufferQueue` redraws while moving in 3D!
 */
@Composable
private fun GlidingSpatialAugmentPanel(
    anchor: NormalizedPoint3D,
    fromPose: RawPanelPose,
    toPose: RawPanelPose,
    yOffsetDp: Dp = 0.dp,
    zBoostDp: Float = 0f,
    glideProgressState: State<Float>,
    mode: PanelTransitionMode,
    initialAlpha: Float = 1f,
    widthDp: Dp?,
    heightDp: Dp?,
    focusable: Boolean = false,
    content: @Composable () -> Unit,
) {
    val isDormant = mode == PanelTransitionMode.DORMANT_HIDDEN
    val hasWideHoldParkedOut = if (mode == PanelTransitionMode.HOLD_WIDE_BACKING_OUT) {
        remember(glideProgressState) { derivedStateOf { glideProgressState.value >= 0.16f } }.value
    } else {
        false
    }
    val hasWidePrepareWokenIn = if (mode == PanelTransitionMode.PREPARE_WIDE_BACKING_IN) {
        remember(glideProgressState) { derivedStateOf { glideProgressState.value >= 0.78f } }.value
    } else {
        false
    }

    val curPose = when (mode) {
        PanelTransitionMode.DORMANT_HIDDEN -> toPose
        PanelTransitionMode.HOLD_WIDE_BACKING_OUT -> {
            if (hasWideHoldParkedOut) toPose.copy(zDp = DORMANT_PARKED_Z_DP) else fromPose
        }
        PanelTransitionMode.PREPARE_WIDE_BACKING_IN -> {
            if (hasWidePrepareWokenIn) toPose else toPose.copy(zDp = DORMANT_PARKED_Z_DP)
        }
        else -> {
            if (fromPose == toPose) {
                toPose
            } else {
                computeSlotPoseAt(glideProgressState.value.coerceIn(0f, 1f), fromPose, toPose, mode)
            }
        }
    }
    val curRotation = rotationForYaw(curPose.yawDeg)
    val effectiveZDp = (curPose.zDp + zBoostDp).dp
    val cockpitVisState = LocalCockpitVisibilityState.current
    val cockpitVis = cockpitVisState.value.coerceIn(0f, 1f)
    val isCockpitHibernated = cockpitVis < 0.02f
    val isCockpitFading = cockpitVis in 0.001f..0.999f
    val isNonInteractive = isDormant ||
        isCockpitHibernated ||
        isCockpitFading ||
        mode == PanelTransitionMode.EXITING ||
        mode == PanelTransitionMode.HOLD_WIDE_BACKING_OUT ||
        mode == PanelTransitionMode.PREPARE_WIDE_BACKING_IN ||
        mode == PanelTransitionMode.MERGE_WING_TO_WIDE

    Augment(
        anchor = anchor,
        alignment = AugmentContentAlignment.Center,
        offset = DpOffset3D(x = curPose.xDp.dp, y = yOffsetDp, z = effectiveZDp),
        rotation3D = curRotation,
        cornerRadius = 32.dp,
        enableMaterialBackground = false,
        focusable = focusable,
    ) {
        val view = LocalView.current
        SideEffect {
            val win = (view as? DialogWindowProvider)?.window
                ?: (view.parent as? DialogWindowProvider)?.window
            if (win != null) {
                val curFlags = win.attributes.flags
                val wantNotTouchable = isNonInteractive
                val hasNotTouchable = (curFlags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0
                // Never mutate FLAG_NOT_FOCUSABLE here — DialogWrapper.updateParameters owns focusable so we never
                // ping-pong WindowManager flags or trigger `SPR-Page: rebuild page` BufferQueue teardowns!
                if (wantNotTouchable != hasNotTouchable) {
                    val mask = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    val value = if (wantNotTouchable) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0
                    win.setFlags(value, mask)
                }
            }
        }
        val sizeMod = when {
            widthDp != null && heightDp != null -> Modifier.size(width = widthDp, height = heightDp)
            widthDp != null -> Modifier.width(widthDp)
            heightDp != null -> Modifier.height(heightDp)
            else -> Modifier
        }
        // Keep graphicsLayer PERMANENTLY attached across STEADY_GLIDE, transitions, and DORMANT_HIDDEN,
        // using constant singleton blocks whenever alpha/scale are invariant so PXR-HWUI does ZERO 2D redraws!
        val layerBlock: GraphicsLayerScope.() -> Unit = if (cockpitVis <= 0.001f) {
            StaticHiddenGraphicsLayerBlock
        } else if (isCockpitFading) {
            remember(mode, initialAlpha, glideProgressState, cockpitVisState) {
                val fadeBlock: GraphicsLayerScope.() -> Unit = {
                    val v = cockpitVisState.value.coerceIn(0f, 1f)
                    val baseA = when (mode) {
                        PanelTransitionMode.DORMANT_HIDDEN -> 0f
                        PanelTransitionMode.ENTERING,
                        PanelTransitionMode.EXITING -> computeSlotAlphaAt(
                            glideProgressState.value.coerceIn(0f, 1f),
                            mode,
                            initialAlpha,
                        )
                        else -> 1f
                    }
                    alpha = baseA * v
                    val s = 0.965f + 0.035f * v
                    scaleX = s
                    scaleY = s
                }
                fadeBlock
            }
        } else when (mode) {
            PanelTransitionMode.STEADY_GLIDE,
            PanelTransitionMode.SPLIT_WING_FROM_WIDE,
            PanelTransitionMode.MERGE_WING_TO_WIDE -> StaticOpaqueGraphicsLayerBlock
            PanelTransitionMode.DORMANT_HIDDEN -> StaticHiddenGraphicsLayerBlock
            PanelTransitionMode.HOLD_WIDE_BACKING_OUT -> {
                if (hasWideHoldParkedOut) StaticHiddenGraphicsLayerBlock else StaticOpaqueGraphicsLayerBlock
            }
            PanelTransitionMode.PREPARE_WIDE_BACKING_IN -> {
                if (hasWidePrepareWokenIn) StaticOpaqueGraphicsLayerBlock else StaticHiddenGraphicsLayerBlock
            }
            PanelTransitionMode.ENTERING,
            PanelTransitionMode.EXITING -> remember(mode, initialAlpha, glideProgressState) {
                val dynamicBlock: GraphicsLayerScope.() -> Unit = {
                    val liveT = glideProgressState.value.coerceIn(0f, 1f)
                    alpha = computeSlotAlphaAt(liveT, mode, initialAlpha)
                    val sc = when (mode) {
                        PanelTransitionMode.ENTERING -> {
                            val enterT = SoftSpatialRevealEasing.transform(((liveT - 0.12f) / 0.88f).coerceIn(0f, 1f))
                            0.955f + 0.045f * enterT
                        }
                        PanelTransitionMode.EXITING -> {
                            val exitT = FastOutSlowInEasing.transform((liveT / 0.40f).coerceIn(0f, 1f))
                            1f - 0.04f * exitT
                        }
                        else -> 1f
                    }
                    scaleX = sc
                    scaleY = sc
                }
                dynamicBlock
            }
        }
        Box(
            modifier = sizeMod.graphicsLayer(layerBlock),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

/**
 * Self-contained reactive host for a single Market Board (`boardId`):
 * - Subscribes ONLY to its own `IsolatedBoardSlice` (`distinctUntilChanged()`), so interacting with Board 2
 *   NEVER recomposes Board 1, Board 3, Board 4, or Board 5!
 * - Suspends `StateFlow` collection completely while `isDormantHidden` (`0` CPU/GPU cost when parked)
 *   and refreshes synchronously in Frame-0 composition upon wake-up!
 * - Performs `1 <-> 2` `1280.dp <-> 780.dp` content crossfade strictly inside this single 2D Skia/HWUI canvas
 *   over a 100%-opaque `#1C1C1E` shell (`composite alpha == 1.000f` every pixel, `0.00%` 3D Z-buffer VST bleed!).
 */
@Composable
private fun IsolatedMarketBoardHost(
    boardId: String,
    isFirstBoard: Boolean,
    hasMultipleBoards: Boolean,
    isOutgoing: Boolean,
    isDormantHidden: Boolean = false,
    isSessionDriver: Boolean = true,
    fixedBoardWidthDp: Dp,
    outerEnvelopeHeightDp: Dp,
    visualCardHeightDp: Dp,
    boardSession: BoardVisualSession? = null,
    morphWideBoardSession: BoardVisualSession? = null,
    fallbackSnap: MarketBoardState?,
    morphWideBoardId: String? = null,
    morphWideFallbackSnap: MarketBoardState? = null,
    isLeftMorphWing: Boolean = true,
    glideProgressState: State<Float>? = null,
    transitionMode: PanelTransitionMode = PanelTransitionMode.STEADY_GLIDE,
    initialWideSliceAlpha: Float = 0f,
    measuredHeightPxList: MutableList<Int>? = null,
    shellIndex: Int = 0,
    firstBoardLiveHeightState: MutableFloatState? = null,
    reportFirstBoardHeight: Boolean = false,
) {
    fun buildSliceFor(
        targetId: String,
        targetIsFirst: Boolean,
        useFallbackFirst: Boolean,
        snap: MarketBoardState?,
        st: WorkbenchUiState,
    ): IsolatedBoardSlice {
        val b = (if (useFallbackFirst) snap else st.marketBoards.firstOrNull { it.boardId == targetId })
            ?: snap
            ?: st.marketBoards.firstOrNull { it.boardId == targetId }
            ?: MarketBoardState(boardId = targetId, colorSlot = 0)
        return IsolatedBoardSlice(
            board = b,
            isBoardActive = !useFallbackFirst && !isDormantHidden && st.activeMarketScreenId == targetId,
            canAddBoard = st.canAddMarketScreen(),
            maVisible = st.maVisible,
            initialized = st.initialized,
            loadingMarket = st.loadingMarket,
            benchmarks = if (targetIsFirst) st.benchmarks else emptyList(),
            activeTopTab = if (targetIsFirst) st.activeTopTab else SpatialTopTab.WATCHLIST,
            isDebateRunning = targetIsFirst && st.activeDebateRun?.status == "RUNNING",
            lightsOutDimmingActive = targetIsFirst && st.lightsOutDimmingActive,
        )
    }

    var slice by remember(boardId) {
        mutableStateOf(buildSliceFor(boardId, isFirstBoard, isOutgoing, fallbackSnap, WorkbenchStore.state.value))
    }
    var morphWideSlice by remember(morphWideBoardId) {
        mutableStateOf(
            morphWideBoardId?.let { wid ->
                buildSliceFor(wid, targetIsFirst = true, useFallbackFirst = false, snap = morphWideFallbackSnap, st = WorkbenchStore.state.value)
            }
        )
    }

    val prevFlags = remember(boardId) { booleanArrayOf(isDormantHidden, isOutgoing, isFirstBoard) }
    val prevMorphId = remember(boardId) { arrayOf(morphWideBoardId) }
    if (
        prevFlags[0] != isDormantHidden ||
        prevFlags[1] != isOutgoing ||
        prevFlags[2] != isFirstBoard ||
        prevMorphId[0] != morphWideBoardId
    ) {
        prevFlags[0] = isDormantHidden
        prevFlags[1] = isOutgoing
        prevFlags[2] = isFirstBoard
        prevMorphId[0] = morphWideBoardId
        val curSt = WorkbenchStore.state.value
        if (!isDormantHidden) {
            slice = buildSliceFor(boardId, isFirstBoard, isOutgoing, fallbackSnap, curSt)
        }
        morphWideSlice = morphWideBoardId?.let { wid ->
            buildSliceFor(wid, targetIsFirst = true, useFallbackFirst = false, snap = morphWideFallbackSnap, st = curSt)
        }
    }

    LaunchedEffect(boardId, isFirstBoard, isOutgoing, isDormantHidden, morphWideBoardId) {
        if (isDormantHidden) return@LaunchedEffect
        WorkbenchStore.state
            .map { st ->
                val main = buildSliceFor(boardId, isFirstBoard, isOutgoing, fallbackSnap, st)
                val wide = morphWideBoardId?.let { wid ->
                    buildSliceFor(wid, targetIsFirst = true, useFallbackFirst = false, snap = morphWideFallbackSnap, st = st)
                }
                main to wide
            }
            .distinctUntilChanged()
            .collect { (main, wide) ->
                slice = main
                morphWideSlice = wide
            }
    }

    val morphWideHeightDp = morphWideSlice?.let { desiredBoardShellHeightFor(it.board) }
    val envelopeShellHeightDp = outerEnvelopeHeightDp
        .coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)
    val clampedOwnVisualHeightDp = visualCardHeightDp
        .coerceIn(SINGLE_STOCK_SHELL_HEIGHT, envelopeShellHeightDp)
    val needsWingHeightMorph = !isDormantHidden &&
        glideProgressState != null &&
        morphWideHeightDp != null &&
        (transitionMode == PanelTransitionMode.SPLIT_WING_FROM_WIDE || transitionMode == PanelTransitionMode.MERGE_WING_TO_WIDE) &&
        abs(clampedOwnVisualHeightDp.value - morphWideHeightDp.value) > 0.5f

    val reportedStaticHeightVal = clampedOwnVisualHeightDp.value
    SideEffect {
        if (reportFirstBoardHeight && !needsWingHeightMorph && firstBoardLiveHeightState != null) {
            firstBoardLiveHeightState.floatValue = reportedStaticHeightVal
        }
    }
    if (reportFirstBoardHeight && needsWingHeightMorph && firstBoardLiveHeightState != null && glideProgressState != null) {
        val wideHeightForReport = morphWideHeightDp ?: clampedOwnVisualHeightDp
        LaunchedEffect(transitionMode, clampedOwnVisualHeightDp, wideHeightForReport) {
            snapshotFlow { glideProgressState.value }
                .collect { rawT ->
                    firstBoardLiveHeightState.floatValue = computeWingVisualCardHeightAt(
                        rawT = rawT,
                        mode = transitionMode,
                        ownVisualHeightVal = clampedOwnVisualHeightDp.value,
                        wideVisualHeightVal = wideHeightForReport.value,
                    ).coerceIn(SINGLE_STOCK_SHELL_HEIGHT.value, envelopeShellHeightDp.value)
                }
        }
    }

    val activeMorphWide = morphWideSlice
    val shellClipShape = remember { RoundedCornerShape(32.dp) }

    Box(
        modifier = Modifier
            .width(fixedBoardWidthDp)
            .height(envelopeShellHeightDp)
            .onSizeChanged { sz ->
                if (measuredHeightPxList != null && shellIndex in measuredHeightPxList.indices) {
                    if (measuredHeightPxList[shellIndex] != sz.height) {
                        measuredHeightPxList[shellIndex] = sz.height
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Fixed-bounds GPU texture caching (`CompositingStrategy.Offscreen`) + Draw-phase `Outline.Rounded` card inset:
        // - Keeps EVERY `graphicsLayer` carrying multi-stock K-line charts at 100% IMMUTABLE `(width, height)` bounds across
        //   all 61 frames of `1 <-> 2`, so `PXR-HWUI` NEVER destroys/reallocates ~22 MB Vulkan offscreen textures or replays
        //   vector K-line `Path`s during the morph — each wing composites as 2 pre-baked GPU textured quads in < 0.3 ms!
        val ownHVal = clampedOwnVisualHeightDp.value
        val wideHVal = (morphWideHeightDp ?: clampedOwnVisualHeightDp).value
        val maxEnvHVal = envelopeShellHeightDp.value
        val glideStateForDraw = glideProgressState

        val cardShellModifier = if (needsWingHeightMorph) {
            val nonNullGlide = requireNotNull(glideStateForDraw)
            val dynamicClipBlock = remember(nonNullGlide, transitionMode, ownHVal, wideHVal, maxEnvHVal) {
                val block: GraphicsLayerScope.() -> Unit = {
                    val rawT = nonNullGlide.value.coerceIn(0f, 1f)
                    val hDpVal = computeWingVisualCardHeightAt(
                        rawT = rawT,
                        mode = transitionMode,
                        ownVisualHeightVal = ownHVal,
                        wideVisualHeightVal = wideHVal,
                    ).coerceIn(SINGLE_STOCK_SHELL_HEIGHT.value, maxEnvHVal)
                    val hPx = (hDpVal * density).roundToInt().coerceAtLeast(1)
                    clip = true
                    shape = DynamicCenteredCardShape(
                        cardHeightPx = hPx,
                        cornerRadiusPx = 32.dp.toPx(),
                    )
                }
                block
            }
            Modifier
                .width(fixedBoardWidthDp)
                .height(envelopeShellHeightDp)
                .graphicsLayer(dynamicClipBlock)
                .drawBehind {
                    val rawT = nonNullGlide.value.coerceIn(0f, 1f)
                    val hDpVal = computeWingVisualCardHeightAt(
                        rawT = rawT,
                        mode = transitionMode,
                        ownVisualHeightVal = ownHVal,
                        wideVisualHeightVal = wideHVal,
                    ).coerceIn(SINGLE_STOCK_SHELL_HEIGHT.value, maxEnvHVal)
                    val cardH = (hDpVal * density).roundToInt().toFloat().coerceIn(1f, size.height)
                    val topInset = (size.height - cardH) * 0.5f
                    val r = 32.dp.toPx()
                    drawRoundRect(
                        color = AppColors.bgCanvas,
                        topLeft = Offset(0f, topInset),
                        size = Size(size.width, cardH),
                        cornerRadius = CornerRadius(r, r),
                    )
                }
        } else {
            Modifier
                .width(fixedBoardWidthDp)
                .height(clampedOwnVisualHeightDp)
                .clip(shellClipShape)
                .background(AppColors.bgCanvas)
        }

        Box(
            modifier = cardShellModifier,
            contentAlignment = Alignment.Center,
        ) {
            if (activeMorphWide != null && glideStateForDraw != null) {
                val wideCardHeightDp = (morphWideHeightDp ?: clampedOwnVisualHeightDp)
                    .coerceIn(SINGLE_STOCK_SHELL_HEIGHT, MAX_BOARD_SHELL_HEIGHT)
                val wideSliceLayerBlock = remember(isDormantHidden, glideStateForDraw, transitionMode, initialWideSliceAlpha) {
                    val block: GraphicsLayerScope.() -> Unit = {
                        compositingStrategy = CompositingStrategy.Offscreen
                        val t = if (isDormantHidden) 1f else glideStateForDraw.value.coerceIn(0f, 1f)
                        val w = computeWideSliceAlphaAt(t, transitionMode, initialWideSliceAlpha)
                        alpha = if (w > 0.002f) 1f else 0f
                    }
                    block
                }
                Box(
                    modifier = Modifier
                        .size(width = fixedBoardWidthDp, height = wideCardHeightDp)
                        .clipToBounds()
                        .clearAndSetSemantics {}
                        .graphicsLayer(wideSliceLayerBlock),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .wrapContentSize(
                                align = if (isLeftMorphWing) Alignment.CenterStart else Alignment.CenterEnd,
                                unbounded = true,
                            )
                            .size(width = SINGLE_BOARD_WIDTH, height = wideCardHeightDp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val isWideSliceDormant = isDormantHidden || (
                            transitionMode != PanelTransitionMode.SPLIT_WING_FROM_WIDE &&
                                transitionMode != PanelTransitionMode.MERGE_WING_TO_WIDE
                            )
                        MarketBoardCard(
                            board = activeMorphWide.board,
                            isBoardActive = false,
                            canAddBoard = activeMorphWide.canAddBoard,
                            benchmarks = activeMorphWide.benchmarks,
                            maVisible = activeMorphWide.maVisible,
                            initialized = activeMorphWide.initialized,
                            loadingMarket = activeMorphWide.loadingMarket,
                            boardWidthDp = SINGLE_BOARD_WIDTH,
                            boardHeightDp = wideCardHeightDp,
                            hasMultipleBoards = false,
                            isFirstBoard = true,
                            boardSession = morphWideBoardSession,
                            isDormant = isWideSliceDormant,
                            isSessionDriver = false,
                            suppressModeOverlays = true,
                        )
                    }
                    // Passive touch shield so background taps on the 780.dp card never fall through to the 1280.dp morph backdrop
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                }
                            },
                    )
                }
            }

            val isForegroundEmptyBoard = slice.board.selectedSymbols.isEmpty()
            val foregroundSizeModifier = if (needsWingHeightMorph && isForegroundEmptyBoard) {
                val nonNullGlide = requireNotNull(glideStateForDraw)
                // Lightweight empty placeholder (`0` charts): track live card height so `x` top bar & center icon stay centered
                Modifier
                    .width(fixedBoardWidthDp)
                    .layout { measurable, constraints ->
                        val rawT = nonNullGlide.value.coerceIn(0f, 1f)
                        val hDpVal = computeWingVisualCardHeightAt(
                            rawT = rawT,
                            mode = transitionMode,
                            ownVisualHeightVal = ownHVal,
                            wideVisualHeightVal = wideHVal,
                        ).coerceIn(SINGLE_STOCK_SHELL_HEIGHT.value, maxEnvHVal)
                        val hPx = hDpVal.dp.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
                        val placeable = measurable.measure(
                            constraints.copy(minHeight = hPx, maxHeight = hPx)
                        )
                        layout(placeable.width, hPx) {
                            placeable.placeRelative(0, 0)
                        }
                    }
            } else {
                // Any board carrying K-line charts keeps 100% immutable `(fixedBoardWidthDp, clampedOwnVisualHeightDp)` bounds!
                Modifier.size(width = fixedBoardWidthDp, height = clampedOwnVisualHeightDp)
            }

            val foregroundLayerBlock: GraphicsLayerScope.() -> Unit = if (activeMorphWide == null || glideStateForDraw == null) {
                StaticOpaqueGraphicsLayerBlock
            } else {
                val pinTopDuringHeightMorph = needsWingHeightMorph && !isForegroundEmptyBoard
                remember(
                    isDormantHidden,
                    glideStateForDraw,
                    transitionMode,
                    initialWideSliceAlpha,
                    pinTopDuringHeightMorph,
                    ownHVal,
                    wideHVal,
                    maxEnvHVal,
                    isForegroundEmptyBoard,
                ) {
                    val block: GraphicsLayerScope.() -> Unit = {
                        if (!isForegroundEmptyBoard) {
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                        val t = if (isDormantHidden) 1f else glideStateForDraw.value.coerceIn(0f, 1f)
                        val w = computeWideSliceAlphaAt(t, transitionMode, initialWideSliceAlpha)
                        alpha = (1f - w).coerceIn(0f, 1f)
                        translationY = if (pinTopDuringHeightMorph) {
                            val liveHDp = computeWingVisualCardHeightAt(
                                rawT = t,
                                mode = transitionMode,
                                ownVisualHeightVal = ownHVal,
                                wideVisualHeightVal = wideHVal,
                            ).coerceIn(SINGLE_STOCK_SHELL_HEIGHT.value, maxEnvHVal)
                            -((liveHDp - ownHVal) * 0.5f) * density
                        } else {
                            0f
                        }
                    }
                    block
                }
            }

            Box(
                modifier = foregroundSizeModifier
                    .graphicsLayer(foregroundLayerBlock),
            ) {
                MarketBoardCard(
                    board = slice.board,
                    isBoardActive = slice.isBoardActive,
                    canAddBoard = slice.canAddBoard,
                    benchmarks = if (isFirstBoard) slice.benchmarks else emptyList(),
                    maVisible = slice.maVisible,
                    initialized = slice.initialized,
                    loadingMarket = slice.loadingMarket,
                    boardWidthDp = fixedBoardWidthDp,
                    boardHeightDp = if (needsWingHeightMorph && isForegroundEmptyBoard) null else clampedOwnVisualHeightDp,
                    hasMultipleBoards = hasMultipleBoards,
                    isFirstBoard = isFirstBoard,
                    boardSession = boardSession,
                    isDormant = isDormantHidden,
                    isSessionDriver = isSessionDriver,
                )
            }

            if (!isDormantHidden) {
                val debateVeilState = LocalDebateDeckVeilState.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val v = debateVeilState.value.coerceIn(0f, 1f)
                            if (v > 0.002f) {
                                val topFadeY = (size.height - 352.dp.toPx()).coerceAtLeast(0f)
                                val solidStartY = (size.height - 290.dp.toPx()).coerceAtLeast(topFadeY + 1f)
                                val veilH = (size.height - topFadeY).coerceAtLeast(1f)
                                val midStop = ((solidStartY - topFadeY) / veilH).coerceIn(0.05f, 0.95f)
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to Color.Transparent,
                                            midStop to AppColors.bgCanvas.copy(alpha = 0.985f * v),
                                            1.0f to AppColors.bgCanvas.copy(alpha = 1.0f * v),
                                        ),
                                        startY = topFadeY,
                                        endY = size.height,
                                    ),
                                    topLeft = Offset(0f, topFadeY),
                                    size = Size(size.width, veilH),
                                )
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun IsolatedCockpitModalHost() {
    val state by WorkbenchStore.state.collectAsState()
    if (state.showSettingsModal) {
        CloudAndByokSettingsOverlay(
            state = state,
            onClose = { WorkbenchStore.setShowSettingsModal(false) },
            standaloneCardOnly = true,
        )
    } else {
        state.showTradeModalSymbol?.let { sym ->
            val allPanels = state.marketBoards.flatMap { it.marketPanels }
            val targetPanel = allPanels.firstOrNull { it.symbol == sym }
            val wlItem = state.watchlist.firstOrNull { it.symbol == sym }
            QuickTradeStepperOverlay(
                symbol = sym,
                stockName = targetPanel?.name ?: wlItem?.name ?: sym,
                minLot = targetPanel?.minLot ?: wlItem?.minLot ?: 100,
                currentPrice = targetPanel?.quote?.price ?: wlItem?.quote?.price ?: 0.0,
                sellableShares = targetPanel?.position?.sellableShares ?: wlItem?.position?.sellableShares ?: 0.0,
                onClose = { WorkbenchStore.openTradeModal(null) },
            )
        }
    }
}

@Composable
private fun IsolatedFloatingDebateDeckHost(navigator: SpatialNavigator) {
    val state by WorkbenchStore.state.collectAsState()
    val focusStockName = state.nearStage?.takeIf { it.symbol == state.focusSymbol }?.stockName
        ?: state.watchlist.firstOrNull { it.symbol == state.focusSymbol }?.name
        ?: state.focusSymbol
    SpatialDebateCarouselScreen(
        focusSymbol = state.focusSymbol,
        focusStockName = focusStockName,
        nearStage = state.nearStage?.takeIf { it.symbol == state.focusSymbol },
        activeRun = state.activeDebateRun?.takeIf { it.symbol == state.focusSymbol },
        busyActionLabel = state.busyActionLabel,
        selectedReportPredId = if (state.expandedCardKey != null && state.nearPopupMode == "REPORT") {
            state.nearStage?.selectedPredictionId
        } else null,
        onStartDebate = { customFocus ->
            WorkbenchStore.startWeeklyDebate(customFocus = customFocus)
        },
        onOpenPredictionReport = { predId ->
            WorkbenchStore.openNearReportPopup(predictionId = predId, sectionKey = "VERDICT")
        },
        onOpenLiveRunPopup = { runId ->
            WorkbenchStore.openNearLiveRunPopup(runId = runId)
        },
        onDismissFailedRun = { runId ->
            WorkbenchStore.dismissDebateRun(runId)
        },
        onTriggerMidweekCheck = { predId ->
            WorkbenchStore.selectPredictionVersion(predId)
            WorkbenchStore.runMidweekPatrol()
        },
        onTriggerWeekendReview = { predId ->
            WorkbenchStore.selectPredictionVersion(predId)
            WorkbenchStore.runWeekendReview()
        },
        onCloseWorkbench = {
            WorkbenchStore.switchToWatchlistTab(navigator)
        },
    )
}

@Composable
private fun IsolatedDebateReportOverlayHost() {
    val state by WorkbenchStore.state.collectAsState()
    if (state.nearPopupMode == "LIVE_LOG") {
        val targetRun = state.inspectingRunId?.let { rid ->
            state.activeDebateRun?.takeIf { it.id == rid }
                ?: state.nearStage?.failedRuns?.firstOrNull { it.id == rid }
        } ?: state.activeDebateRun ?: state.nearStage?.failedRuns?.firstOrNull()

        NearGroundLiveDebateProgressPopup(
            stockName = state.nearStage?.stockName ?: state.focusSymbol,
            symbol = state.focusSymbol,
            run = targetRun,
            onOpenCompletedReport = { predId ->
                WorkbenchStore.openNearReportPopup(predictionId = predId, sectionKey = "VERDICT")
            },
            onRetryDebate = {
                WorkbenchStore.startWeeklyDebate()
            },
            onClose = {
                WorkbenchStore.setExpandedNearCardExplicit(null)
            },
        )
    } else {
        NearGroundExpandedDetailPanel(
            nearStage = state.nearStage,
            expandedCardKey = state.expandedCardKey?.takeIf { it != "LIVE_LOG" } ?: "VERDICT",
            busyLabel = state.busyActionLabel,
            onSelectCardKey = { key -> WorkbenchStore.setExpandedNearCardExplicit(key) },
            onSelectVersion = { pid -> WorkbenchStore.selectPredictionVersion(pid) },
            onDeleteCurrentVersion = { pid -> WorkbenchStore.deletePredictionRecord(pid) },
            onRunMidweekCheck = { WorkbenchStore.runMidweekPatrol() },
            onRunMidweekRevise = { WorkbenchStore.runMidweekRevision() },
            onRunWeekendReview = { WorkbenchStore.runWeekendReview() },
            onClose = {
                WorkbenchStore.setExpandedNearCardExplicit(null)
            },
        )
    }
}

@Stable
private class BoardModeChoreographer(
    initialMode: String,
    initialSinglePanel: StockMarketPanel?,
) {
    var settledMode: String = initialMode
        private set
    var holdingMultiExit by mutableStateOf(false)
        private set
    var holdingSingleToEmptyExit by mutableStateOf(false)
        private set
    var holdingEmptyToSingleOverlay by mutableStateOf(false)
        private set
    var holdingSingleToMultiOverlay by mutableStateOf(false)
        private set
    var retainedSinglePanel by mutableStateOf(initialSinglePanel)
        private set
    var singleRevealFromEmpty by mutableStateOf(false)
        private set
    var singleRevealNonce by mutableIntStateOf(0)
        private set
    var singleRevealStartUptimeMs: Long = 0L
        private set
    var emptyRevealNonce by mutableIntStateOf(0)
        private set
    var emptyRevealStartUptimeMs: Long = 0L
        private set
    var holdSeq by mutableIntStateOf(0)
        private set
    var holdStartUptimeMs: Long = 0L
        private set
    var holdDurationMs: Long = 0L
        private set

    fun sync(rawMode: String, currentSinglePanel: StockMarketPanel?, nowUptimeMs: Long) {
        if (rawMode == "single" && currentSinglePanel != null) {
            retainedSinglePanel = currentSinglePanel
        } else if (rawMode == "multi" && currentSinglePanel != null && retainedSinglePanel == null) {
            retainedSinglePanel = currentSinglePanel
        }
        if (rawMode == settledMode) return

        val prev = settledMode
        settledMode = rawMode
        when {
            prev == "multi" && rawMode == "single" -> {
                holdingSingleToEmptyExit = false
                holdingEmptyToSingleOverlay = false
                holdingSingleToMultiOverlay = false
                holdingMultiExit = true
                holdStartUptimeMs = nowUptimeMs
                holdDurationMs = 560L
                holdSeq++
            }
            prev == "single" && rawMode == "empty" && retainedSinglePanel != null -> {
                holdingMultiExit = false
                holdingEmptyToSingleOverlay = false
                holdingSingleToMultiOverlay = false
                holdingSingleToEmptyExit = true
                holdStartUptimeMs = nowUptimeMs
                holdDurationMs = 330L
                holdSeq++
            }
            prev == "empty" && rawMode == "single" -> {
                holdingMultiExit = false
                holdingSingleToEmptyExit = false
                holdingSingleToMultiOverlay = false
                holdingEmptyToSingleOverlay = true
                singleRevealFromEmpty = true
                singleRevealStartUptimeMs = nowUptimeMs
                singleRevealNonce++
                holdStartUptimeMs = nowUptimeMs
                holdDurationMs = 240L
                holdSeq++
            }
            prev == "single" && rawMode == "multi" && retainedSinglePanel != null -> {
                holdingMultiExit = false
                holdingSingleToEmptyExit = false
                holdingEmptyToSingleOverlay = false
                holdingSingleToMultiOverlay = true
                holdStartUptimeMs = nowUptimeMs
                holdDurationMs = 240L
                holdSeq++
            }
            else -> {
                holdingMultiExit = false
                holdingSingleToEmptyExit = false
                holdingEmptyToSingleOverlay = false
                holdingSingleToMultiOverlay = false
                holdDurationMs = 0L
            }
        }
    }

    fun finishHold(expectedSeq: Int, nowUptimeMs: Long) {
        if (holdSeq != expectedSeq) return
        if (holdingMultiExit) {
            holdingMultiExit = false
            if (settledMode == "single") {
                singleRevealFromEmpty = false
                singleRevealStartUptimeMs = nowUptimeMs
                singleRevealNonce++
            }
        }
        if (holdingSingleToEmptyExit) {
            holdingSingleToEmptyExit = false
            retainedSinglePanel = null
            if (settledMode == "empty") {
                emptyRevealStartUptimeMs = nowUptimeMs
                emptyRevealNonce++
            }
        }
        if (holdingEmptyToSingleOverlay) {
            holdingEmptyToSingleOverlay = false
        }
        if (holdingSingleToMultiOverlay) {
            holdingSingleToMultiOverlay = false
        }
    }
}

@Stable
private class MultiStockSlotEntry(
    val symbol: String,
    initialPanel: StockMarketPanel,
    initialRank: Int,
    val initiallyEntered: Boolean,
) {
    var panel by mutableStateOf(initialPanel)
    var displayRank by mutableIntStateOf(initialRank)
    var isExiting by mutableStateOf(false)
    var slotFraction by mutableFloatStateOf(1f)
}

/**
 * Individual Centered Market Board (`看板 1 .. 看板 5`):
 * - Uses Morandi muted accent dot & soft active frame when multiple boards coexist.
 * - Adapts typography, padding, and control layout smoothly as board width scales from `1280.dp` down to `516.dp`.
 */
@Composable
private fun MarketBoardCard(
    board: MarketBoardState,
    isBoardActive: Boolean,
    canAddBoard: Boolean = true,
    benchmarks: List<BenchmarkIndexSnap>,
    maVisible: Map<String, Boolean>,
    initialized: Boolean,
    loadingMarket: Boolean,
    boardWidthDp: Dp,
    boardHeightDp: Dp?,
    hasMultipleBoards: Boolean,
    isFirstBoard: Boolean,
    boardSession: BoardVisualSession? = null,
    isDormant: Boolean = false,
    isSessionDriver: Boolean = true,
    suppressModeOverlays: Boolean = false,
) {
    val accentColor = marketScreenAccentColor(board.colorSlot)
    val shellBorderColor by animateColorAsState(
        targetValue = if (hasMultipleBoards && isBoardActive) {
            accentColor.copy(alpha = 0.44f)
        } else {
            AppColors.borderMedium
        },
        animationSpec = tween(durationMillis = 180),
        label = "boardShellBorder_${board.boardId}",
    )
    val isCompactBoard = boardWidthDp < 780.dp
    val horizontalPad = when {
        boardWidthDp >= 1280.dp -> 30.dp
        boardWidthDp >= 780.dp -> {
            val frac = ((boardWidthDp.value - 780f) / (1280f - 780f)).coerceIn(0f, 1f)
            (22f + 8f * frac).dp
        }
        else -> 15.dp
    }
    val latestHasMultiple by rememberUpdatedState(hasMultipleBoards)
    val latestIsActive by rememberUpdatedState(isBoardActive)
    val densityVal = LocalDensity.current.density

    Box(
        modifier = Modifier
            .width(boardWidthDp)
            .then(if (boardHeightDp != null) Modifier.height(boardHeightDp) else Modifier.fillMaxHeight())
            // Keep pointerInput key strictly constant (`board.boardId`) so flipping `isBoardActive` NEVER tears down
            // or cancels child clicks/drags mid-gesture; activate cleanly after all pointers lift!
            .pointerInput(board.boardId) {
                awaitEachGesture {
                    val boardDown = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                    // 子控件已在按下时处理（如「＋」按下即新增看板）则不再激活本看板，避免抢走新看板焦点
                    val consumedByChild = boardDown.isConsumed
                    // 记录按下时的激活看板；若本次手势内已有其他操作（如「＋」新增看板）改变了激活看板，
                    // 抬手后不再把焦点抢回当前看板。
                    val activeAtDown = WorkbenchStore.state.value.activeMarketScreenId
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Final)
                    } while (ev.changes.any { it.pressed })
                    val activeNow = WorkbenchStore.state.value.activeMarketScreenId
                    if (latestHasMultiple && !latestIsActive && !consumedByChild && activeNow == activeAtDown) {
                        WorkbenchStore.setActiveMarketScreen(board.boardId)
                    }
                }
            },
    ) {
        AppleDarkWindowShell(
            backgroundColor = AppColors.bgCanvas,
            borderColor = shellBorderColor,
            borderWidth = if (hasMultipleBoards && isBoardActive) 1.25.dp else 1.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                OriginalWindowTopBar(
                    benchmarks = benchmarks,
                    indicesExpanded = board.indicesExpanded,
                    showBenchmarkCapsule = isFirstBoard,
                    screenAccentColor = if (hasMultipleBoards) accentColor else null,
                    accentDotOnLeft = !isFirstBoard,
                    isScreenActive = isBoardActive,
                    onActivateScreen = { WorkbenchStore.setActiveMarketScreen(board.boardId) },
                    onToggleIndices = { WorkbenchStore.toggleIndicesExpanded(board.boardId) },
                    showAddBoardButton = true,
                    canAddBoard = canAddBoard,
                    onAddBoard = {
                        if (canAddBoard) {
                            WorkbenchStore.addMarketBoard(afterBoardId = board.boardId)
                        } else {
                            WorkbenchStore.showBanner("最多同时开启 5 个行情看板")
                        }
                    },
                    showCloseButton = hasMultipleBoards,
                    onCloseBoard = { WorkbenchStore.closeMarketBoard(board.boardId) },
                )

                val panels = board.marketPanels
                val rawModeKey = when {
                    !initialized -> "loading"
                    board.selectedSymbols.isEmpty() -> "empty"
                    loadingMarket && panels.isEmpty() -> "loading"
                    panels.isEmpty() -> "empty"
                    panels.size == 1 -> "single"
                    else -> "multi"
                }
                val modeChoreographer = boardSession?.getOrCreateModeChoreographer(rawModeKey, panels.firstOrNull())
                    ?: remember(board.boardId) {
                        BoardModeChoreographer(rawModeKey, panels.firstOrNull())
                    }
                // CRITICAL: Only the single foreground active shell (`isSessionDriver && !isDormant`) mutates
                // `BoardVisualSession` / `BoardModeChoreographer`; dormant shells read ZERO `modeChoreographer`
                // Snapshot states (`0` background Dialog wake-ups & `0` stale `"empty"` ping-pong resets!),
                // while warming/overlap standby shells read the shared session without mutating it (Skill 3 §2.1).
                val observeModeTransitions = !isDormant && !suppressModeOverlays
                if (isSessionDriver && observeModeTransitions) {
                    val nowMs = android.os.SystemClock.uptimeMillis()
                    boardSession?.syncSymbols(board.selectedSymbols, nowMs)
                    modeChoreographer.sync(rawModeKey, panels.firstOrNull(), nowMs)
                }

                val currentHoldSeq = if (isSessionDriver && observeModeTransitions) modeChoreographer.holdSeq else 0
                LaunchedEffect(modeChoreographer, currentHoldSeq) {
                    if (currentHoldSeq == 0) return@LaunchedEffect
                    val totalDurMs = modeChoreographer.holdDurationMs
                    if (totalDurMs > 0L) {
                        val elapsedMs = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                            .coerceAtLeast(0L)
                        val remainingMs = (totalDurMs - elapsedMs).coerceAtLeast(0L)
                        if (remainingMs > 0L) {
                            delay(remainingMs)
                        }
                        modeChoreographer.finishHold(currentHoldSeq, android.os.SystemClock.uptimeMillis())
                    }
                }

                val effectiveModeKey = if (!observeModeTransitions) {
                    rawModeKey
                } else when {
                    modeChoreographer.holdingMultiExit -> "multi"
                    modeChoreographer.holdingSingleToEmptyExit -> "single_exiting"
                    else -> rawModeKey
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad, vertical = 14.dp),
                ) {
                    when (effectiveModeKey) {
                        "loading" -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "正在同步 45 源盘面数据...",
                                    style = PicoTheme.typography.bodyMedium,
                                    color = AppColors.textSecondary,
                                )
                            }
                        }
                        "empty" -> {
                            val activeEmptyNonce = if (observeModeTransitions) modeChoreographer.emptyRevealNonce else 0
                            val emptyRevealAnim = remember(activeEmptyNonce) {
                                val elapsed = if (activeEmptyNonce > 0) {
                                    (android.os.SystemClock.uptimeMillis() - modeChoreographer.emptyRevealStartUptimeMs)
                                        .coerceAtLeast(0L)
                                } else 1_000L
                                val initVal = when {
                                    activeEmptyNonce == 0 || elapsed >= 240L -> 1f
                                    elapsed <= 0L -> 0f
                                    else -> SoftSpatialRevealEasing.transform((elapsed.toFloat() / 240f).coerceIn(0f, 1f))
                                }
                                Animatable(initVal)
                            }
                            LaunchedEffect(activeEmptyNonce) {
                                if (activeEmptyNonce > 0 && emptyRevealAnim.value < 0.999f) {
                                    val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.emptyRevealStartUptimeMs)
                                        .coerceAtLeast(0L)
                                    val remDur = (240 - elapsed.toInt()).coerceIn(16, 240)
                                    emptyRevealAnim.animateTo(
                                        targetValue = 1f,
                                        animationSpec = tween(durationMillis = remDur, easing = SoftSpatialRevealEasing),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = emptyRevealAnim.value },
                            ) {
                                EmptyMarketScreenPlaceholder(
                                    accentColor = if (hasMultipleBoards) accentColor else null,
                                    isActiveTarget = hasMultipleBoards && isBoardActive,
                                    onActivate = if (hasMultipleBoards && !isBoardActive) {
                                        { WorkbenchStore.setActiveMarketScreen(board.boardId) }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                        "single_exiting" -> {
                            val exitingPanel = if (observeModeTransitions) modeChoreographer.retainedSinglePanel else null
                            if (exitingPanel != null) {
                                val activeExitSeq = modeChoreographer.holdSeq
                                val exitAnim = remember(activeExitSeq) {
                                    val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                                        .coerceAtLeast(0L)
                                    val initVal = when {
                                        elapsed <= 0L -> 1f
                                        elapsed >= 320L -> 0f
                                        else -> 1f - SoftSpatialGlideEasing.transform((elapsed.toFloat() / 320f).coerceIn(0f, 1f))
                                    }
                                    Animatable(initVal)
                                }
                                LaunchedEffect(activeExitSeq) {
                                    if (exitAnim.value > 0.001f) {
                                        val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                                            .coerceAtLeast(0L)
                                        val remDur = (320 - elapsed.toInt()).coerceIn(16, 320)
                                        exitAnim.animateTo(
                                            targetValue = 0f,
                                            animationSpec = tween(durationMillis = remDur, easing = SoftSpatialGlideEasing),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val v = exitAnim.value
                                            alpha = v
                                            translationY = -(1f - v) * 14f * densityVal
                                            val sc = 0.985f + 0.015f * v
                                            scaleX = sc
                                            scaleY = sc
                                        },
                                ) {
                                    OriginalSingleStockDetailCanvas(
                                        panel = exitingPanel,
                                        chartPeriod = board.chartPeriod,
                                        chartAdjust = board.chartAdjust,
                                        maVisible = maVisible,
                                        compactLayout = isCompactBoard,
                                        onSelectPeriod = {},
                                        onSelectAdjust = {},
                                        onToggleMa = {},
                                        onRecordTrade = {},
                                    )
                                }
                            }
                        }
                        "single" -> {
                            val showEmptyOverlay = observeModeTransitions && modeChoreographer.holdingEmptyToSingleOverlay
                            if (showEmptyOverlay) {
                                val overlaySeq = modeChoreographer.holdSeq
                                val emptyFadeOut = remember(overlaySeq) {
                                    val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                                        .coerceAtLeast(0L)
                                    val initVal = when {
                                        elapsed <= 0L -> 1f
                                        elapsed >= 190L -> 0f
                                        else -> 1f - FastOutSlowInEasing.transform((elapsed.toFloat() / 190f).coerceIn(0f, 1f))
                                    }
                                    Animatable(initVal)
                                }
                                LaunchedEffect(overlaySeq) {
                                    if (emptyFadeOut.value > 0.001f) {
                                        val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                                            .coerceAtLeast(0L)
                                        val remDur = (190 - elapsed.toInt()).coerceIn(16, 190)
                                        emptyFadeOut.animateTo(
                                            targetValue = 0f,
                                            animationSpec = tween(durationMillis = remDur, easing = FastOutSlowInEasing),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clearAndSetSemantics {}
                                        .graphicsLayer { alpha = emptyFadeOut.value },
                                ) {
                                    EmptyMarketScreenPlaceholder(
                                        accentColor = if (hasMultipleBoards) accentColor else null,
                                        isActiveTarget = false,
                                        onActivate = null,
                                    )
                                }
                            }
                            val singlePanel = panels.firstOrNull()
                            if (singlePanel != null) {
                                val activeSingleNonce = if (observeModeTransitions) modeChoreographer.singleRevealNonce else 0
                                val fromEmpty = observeModeTransitions && modeChoreographer.singleRevealFromEmpty
                                val singleSettleAnim = remember(activeSingleNonce) {
                                    val baseStart = if (fromEmpty) 0f else 0.85f
                                    val elapsed = if (activeSingleNonce > 0) {
                                        (android.os.SystemClock.uptimeMillis() - modeChoreographer.singleRevealStartUptimeMs)
                                            .coerceAtLeast(0L)
                                    } else 1_000L
                                    val initVal = when {
                                        activeSingleNonce == 0 || elapsed >= 230L -> 1f
                                        elapsed <= 0L -> baseStart
                                        else -> lerpFloat(
                                            baseStart,
                                            1f,
                                            SoftSpatialRevealEasing.transform((elapsed.toFloat() / 230f).coerceIn(0f, 1f)),
                                        )
                                    }
                                    Animatable(initVal)
                                }
                                LaunchedEffect(activeSingleNonce) {
                                    if (activeSingleNonce > 0 && singleSettleAnim.value < 0.999f) {
                                        val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.singleRevealStartUptimeMs)
                                            .coerceAtLeast(0L)
                                        val remDur = (230 - elapsed.toInt()).coerceIn(16, 230)
                                        singleSettleAnim.animateTo(
                                            targetValue = 1f,
                                            animationSpec = tween(durationMillis = remDur, easing = SoftSpatialRevealEasing),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val v = singleSettleAnim.value
                                            alpha = v
                                            if (fromEmpty && v < 0.999f) {
                                                val sc = 0.988f + 0.012f * v
                                                scaleX = sc
                                                scaleY = sc
                                            }
                                        },
                                ) {
                                    OriginalSingleStockDetailCanvas(
                                        panel = singlePanel,
                                        chartPeriod = board.chartPeriod,
                                        chartAdjust = board.chartAdjust,
                                        maVisible = maVisible,
                                        compactLayout = isCompactBoard,
                                        onSelectPeriod = { WorkbenchStore.setChartPeriod(it, board.boardId) },
                                        onSelectAdjust = { WorkbenchStore.setChartAdjust(it, board.boardId) },
                                        onToggleMa = { WorkbenchStore.toggleMaVisible(it) },
                                        onRecordTrade = { WorkbenchStore.openTradeModal(singlePanel.symbol, board.boardId) },
                                    )
                                }
                            }
                        }
                        else -> {
                            val showSingleOverlay = observeModeTransitions && modeChoreographer.holdingSingleToMultiOverlay
                            val activeMultiHoldSeq = if (showSingleOverlay) modeChoreographer.holdSeq else 0
                            val multiRevealAnim = remember(showSingleOverlay, activeMultiHoldSeq) {
                                if (!showSingleOverlay) {
                                    Animatable(1f)
                                } else {
                                    val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                                        .coerceAtLeast(0L)
                                    val initVal = when {
                                        elapsed <= 0L -> 0f
                                        elapsed >= 230L -> 1f
                                        else -> SoftSpatialRevealEasing.transform((elapsed.toFloat() / 230f).coerceIn(0f, 1f))
                                    }
                                    Animatable(initVal)
                                }
                            }
                            LaunchedEffect(showSingleOverlay, activeMultiHoldSeq) {
                                if (showSingleOverlay && multiRevealAnim.value < 0.999f) {
                                    val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                                        .coerceAtLeast(0L)
                                    val remDur = (230 - elapsed.toInt()).coerceIn(16, 230)
                                    multiRevealAnim.animateTo(
                                        targetValue = 1f,
                                        animationSpec = tween(durationMillis = remDur, easing = SoftSpatialRevealEasing),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = multiRevealAnim.value },
                            ) {
                                MultiStockWorkspaceView(
                                    panels = panels,
                                    selectedSymbols = board.selectedSymbols,
                                    chartPeriod = board.chartPeriod,
                                    chartAdjust = board.chartAdjust,
                                    maVisible = maVisible,
                                    compactLayout = isCompactBoard,
                                    maxShellHeightDp = MAX_BOARD_SHELL_HEIGHT,
                                    boardSession = boardSession,
                                    isDormant = isDormant,
                                    isSessionDriver = isSessionDriver,
                                    onSelectPeriod = { WorkbenchStore.setChartPeriod(it, board.boardId) },
                                    onSelectAdjust = { WorkbenchStore.setChartAdjust(it, board.boardId) },
                                    onToggleMa = { WorkbenchStore.toggleMaVisible(it) },
                                    onRemoveSymbol = { WorkbenchStore.toggleMultiSelectStock(it) },
                                )
                            }
                            if (showSingleOverlay) {
                                val outgoingSingle = modeChoreographer.retainedSinglePanel
                                if (outgoingSingle != null) {
                                    val singleFadeOut = remember(activeMultiHoldSeq) {
                                        val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                                            .coerceAtLeast(0L)
                                        val initVal = when {
                                            elapsed <= 0L -> 1f
                                            elapsed >= 200L -> 0f
                                            else -> 1f - FastOutSlowInEasing.transform((elapsed.toFloat() / 200f).coerceIn(0f, 1f))
                                        }
                                        Animatable(initVal)
                                    }
                                    LaunchedEffect(activeMultiHoldSeq) {
                                        if (singleFadeOut.value > 0.001f) {
                                            val elapsed = (android.os.SystemClock.uptimeMillis() - modeChoreographer.holdStartUptimeMs)
                                                .coerceAtLeast(0L)
                                            val remDur = (200 - elapsed.toInt()).coerceIn(16, 200)
                                            singleFadeOut.animateTo(
                                                targetValue = 0f,
                                                animationSpec = tween(durationMillis = remDur, easing = FastOutSlowInEasing),
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clearAndSetSemantics {}
                                            .graphicsLayer { alpha = singleFadeOut.value },
                                    ) {
                                        OriginalSingleStockDetailCanvas(
                                            panel = outgoingSingle,
                                            chartPeriod = board.chartPeriod,
                                            chartAdjust = board.chartAdjust,
                                            maVisible = maVisible,
                                            compactLayout = isCompactBoard,
                                            onSelectPeriod = {},
                                            onSelectAdjust = {},
                                            onToggleMa = {},
                                            onRecordTrade = {},
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyMarketScreenPlaceholder(
    accentColor: Color? = null,
    isActiveTarget: Boolean = false,
    onActivate: (() -> Unit)? = null,
) {
    val lineTint = accentColor?.copy(alpha = 0.85f) ?: Color(0x88A1A1A6)
    val barTint = accentColor?.copy(alpha = 0.34f) ?: Color(0x44A1A1A6)
    val boxBorder = if (isActiveTarget && accentColor != null) accentColor.copy(alpha = 0.45f) else AppColors.borderSubtle
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (onActivate != null) {
                    Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .clickable(onClick = onActivate)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0x0DFFFFFF))
                    .border(1.dp, boxBorder, RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(44.dp)) {
                    val sw = 2.4.dp.toPx()
                    val barW = size.width * 0.14f
                    val baseY = size.height * 0.84f
                    drawRoundRect(
                        color = barTint,
                        topLeft = Offset(size.width * 0.14f, size.height * 0.54f),
                        size = Size(barW, baseY - size.height * 0.54f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    drawRoundRect(
                        color = barTint,
                        topLeft = Offset(size.width * 0.43f, size.height * 0.40f),
                        size = Size(barW, baseY - size.height * 0.40f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    drawRoundRect(
                        color = barTint,
                        topLeft = Offset(size.width * 0.72f, size.height * 0.26f),
                        size = Size(barW, baseY - size.height * 0.26f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    val trend = Path().apply {
                        moveTo(size.width * 0.12f, size.height * 0.44f)
                        lineTo(size.width * 0.42f, size.height * 0.30f)
                        lineTo(size.width * 0.62f, size.height * 0.38f)
                        lineTo(size.width * 0.88f, size.height * 0.16f)
                    }
                    drawPath(
                        path = trend,
                        color = lineTint,
                        style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (accentColor != null) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
                Text(
                    text = "未选择股票",
                    style = PicoTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = AppColors.textSecondary,
                )
            }
            Text(
                text = if (isActiveTarget) "点击左侧自选股票即可在此窗口展示走势" else "点击此窗口激活后，可从左侧自选投放股票",
                style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = AppColors.textMuted,
            )
        }
    }
}

/**
 * Top bar harmonized with PICO OS 6's `32.dp` window corner radius (concentric `20.dp` capsule geometry):
 * - Left: Concentric rounded `上证` benchmark capsule that expands smoothly to show all desktop indices
 *   (A股: 上证/沪深300/深成指/创业板 · 美股: 道指/纳指 · 港股: 恒生/恒生科技).
 * - Right: Single quiet `⚙` Settings trigger (side-window toggle, refresh, and left compute pill removed).
 */
@Composable
private fun MorandiBoardColorDotButton(
    accentColor: Color,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .subtleSpatialHover(scaleOnHover = 1.07f)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "激活此行情看板" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (isActive) accentColor.copy(alpha = 0.14f) else Color(0xFF232327))
                .border(
                    width = 1.dp,
                    color = if (isActive) accentColor.copy(alpha = 0.48f) else AppColors.borderSubtle,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (isActive) {
                Box(
                    modifier = Modifier
                        .size(17.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.19f))
                )
            }
            Box(
                modifier = Modifier
                    .size(8.5.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
        }
    }
}

@Composable
private fun OriginalWindowTopBar(
    benchmarks: List<BenchmarkIndexSnap>,
    indicesExpanded: Boolean,
    showBenchmarkCapsule: Boolean = true,
    screenAccentColor: Color? = null,
    accentDotOnLeft: Boolean = false,
    isScreenActive: Boolean = false,
    onActivateScreen: () -> Unit = {},
    onToggleIndices: () -> Unit,
    showAddBoardButton: Boolean = true,
    canAddBoard: Boolean = true,
    onAddBoard: () -> Unit = {},
    showCloseButton: Boolean = false,
    onCloseBoard: () -> Unit = {},
) {
    val sh = benchmarks.firstOrNull { it.code == "sh000001" } ?: benchmarks.firstOrNull()
    val otherBenchmarks = remember(benchmarks, sh) {
        benchmarks.filter { sh == null || it.code != sh.code }
    }
    // Outer window corner = 32.dp, top/left inset = 12.dp => concentric inner radius = 20.dp!
    val concentricPillShape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (accentDotOnLeft) 10.dp else 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (showBenchmarkCapsule) {
            // Primary Main Board: Concentric Benchmark Capsule (`上证` + smoothly expandable CN / US / HK indices strip)
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(concentricPillShape)
                    .background(Color(0xFF232327))
                    .border(1.dp, AppColors.borderSubtle, concentricPillShape)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val triggerShape = RoundedCornerShape(16.dp)
                Row(
                    modifier = Modifier
                        .clip(triggerShape)
                        .background(if (indicesExpanded) Color(0x16FFFFFF) else Color.Transparent)
                        .subtleSpatialHover()
                        .clickable(onClick = onToggleIndices)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.bearGreen)
                            )
                            Text(
                                text = sh?.name ?: "上证",
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = AppColors.textSecondary,
                            )
                            Text(
                                text = if (indicesExpanded) "‹" else "›",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.5.sp),
                                color = AppColors.textSecondary,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = fmt2(sh?.price),
                                style = PicoTheme.typography.labelMedium.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textPrimary,
                            )
                            Text(
                                text = fmt2(sh?.changePct, signed = true, suffix = "%"),
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.signedColor(sh?.changePct, AppColors.textSecondary),
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = indicesExpanded && otherBenchmarks.isNotEmpty(),
                    enter = fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                        expandHorizontally(
                            animationSpec = tween(250, easing = FastOutSlowInEasing),
                            expandFrom = Alignment.Start,
                        ),
                    exit = fadeOut(tween(130, easing = FastOutSlowInEasing)) +
                        shrinkHorizontally(
                            animationSpec = tween(210, easing = FastOutSlowInEasing),
                            shrinkTowards = Alignment.Start,
                        ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .width(1.dp)
                                .height(26.dp)
                                .background(AppColors.borderSubtle)
                        )
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            var prevRegion = "CN"
                            otherBenchmarks.forEach { idx ->
                                if (idx.region != prevRegion) {
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(22.dp)
                                            .background(AppColors.borderSubtle)
                                    )
                                    prevRegion = idx.region
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = idx.name,
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                                            color = AppColors.textMuted,
                                            maxLines = 1,
                                        )
                                        if (idx.region == "US" || idx.region == "HK") {
                                            Text(
                                                text = if (idx.region == "US") "美" else "港",
                                                style = PicoTheme.typography.bodyTiny.copy(
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = if (idx.region == "US") AppColors.accentBlueText else AppColors.amberEditorialTitle,
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text(
                                            text = fmt2(idx.price),
                                            style = PicoTheme.typography.bodyTiny.copy(
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = FontFamily.Monospace,
                                            ),
                                            color = AppColors.textPrimary,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = fmt2(idx.changePct, signed = true, suffix = "%"),
                                            style = PicoTheme.typography.bodyTiny.copy(
                                                fontSize = 11.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                            ),
                                            color = AppColors.signedColor(idx.changePct, AppColors.textSecondary),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (accentDotOnLeft && screenAccentColor != null) {
            // Newly Added Boards: No `上证` capsule on top-left — replaced directly by this board's Morandi color dot!
            MorandiBoardColorDotButton(
                accentColor = screenAccentColor,
                isActive = isScreenActive,
                onClick = onActivateScreen,
            )
        } else {
            Spacer(modifier = Modifier.width(4.dp))
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Right: Morandi Color Dot (only on Board 1 when multi-board) + Add Market Board (`＋` on Board 1) + Gaze-Friendly Close (`✕`)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (screenAccentColor != null && !accentDotOnLeft) {
                MorandiBoardColorDotButton(
                    accentColor = screenAccentColor,
                    isActive = isScreenActive,
                    onClick = onActivateScreen,
                )
            }

            if (showAddBoardButton) {
                val latestOnAddBoard by rememberUpdatedState(onAddBoard)
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .graphicsLayer { alpha = if (canAddBoard) 1f else 0.36f }
                        .clip(CircleShape)
                        .subtleSpatialHover(enabled = canAddBoard, scaleOnHover = 1.07f)
                        .clickable(onClick = latestOnAddBoard)
                        .semantics {
                            contentDescription = if (canAddBoard) "新增行情看板" else "已达 5 个行情看板上限"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(39.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF232327))
                            .border(1.dp, AppColors.borderSubtle, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(14.5.dp)) {
                            val sw = 1.95.dp.toPx()
                            val pad = size.minDimension * 0.12f
                            val mid = size.minDimension * 0.5f
                            drawLine(
                                color = AppColors.textPrimary,
                                start = Offset(pad, mid),
                                end = Offset(size.width - pad, mid),
                                strokeWidth = sw,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = AppColors.textPrimary,
                                start = Offset(mid, pad),
                                end = Offset(mid, size.height - pad),
                                strokeWidth = sw,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }

            if (showCloseButton) {
                Box(
                    modifier = Modifier
                        .size(width = 50.dp, height = 48.dp)
                        .clip(CircleShape)
                        .subtleSpatialHover(scaleOnHover = 1.09f)
                        .clickable(onClick = onCloseBoard)
                        .semantics { contentDescription = "关闭此行情看板" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF26262B))
                            .border(1.dp, Color(0x24FFFFFF), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(14.5.dp)) {
                            val sw = 2.0.dp.toPx()
                            val pad = size.minDimension * 0.15f
                            drawLine(
                                color = Color(0xFFD6D6DC),
                                start = Offset(pad, pad),
                                end = Offset(size.width - pad, size.height - pad),
                                strokeWidth = sw,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color(0xFFD6D6DC),
                                start = Offset(size.width - pad, pad),
                                end = Offset(pad, size.height - pad),
                                strokeWidth = sw,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Ported 1:1 from `#stock-detail-content` (`index.html` lines 222-396):
 * Hero Stock Header -> Big Price + PctPill + Capsule Seg Tabs -> OHLCV & MA Swatch Legend ->
 * Borderless Chart Stage -> Condensed `关键指标` & `我的持仓` Strips -> Bottom Playing-Card `推演` Deck.
 */
@Composable
private fun OriginalSingleStockDetailCanvas(
    panel: StockMarketPanel,
    chartPeriod: String,
    chartAdjust: String,
    maVisible: Map<String, Boolean>,
    compactLayout: Boolean = false,
    onSelectPeriod: (String) -> Unit,
    onSelectAdjust: (String) -> Unit,
    onToggleMa: (String) -> Unit,
    onRecordTrade: () -> Unit,
) {
    val q = panel.quote
    val periodOptions = listOf(
        "intraday" to "分时1",
        "intraday_5d" to "分时5",
        "day" to "日线",
        "week" to "周线",
        "month" to "月线",
    )
    val selectedPeriodIdx = periodOptions.indexOfFirst { it.first == chartPeriod }.coerceAtLeast(0)
    val adjustOptions = listOf("qfq" to "前复权", "hfq" to "后复权", "none" to "不复权")
    val selectedAdjustIdx = adjustOptions.indexOfFirst { it.first == chartAdjust }.coerceAtLeast(0)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. `.stock-hero`: Code + Name + Exchange subtitle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(if (compactLayout) 8.dp else 12.dp),
                ) {
                    Text(
                        text = panel.symbol,
                        style = PicoTheme.typography.headlineMedium.copy(
                            fontSize = if (compactLayout) 22.sp else 27.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = panel.name,
                        style = PicoTheme.typography.titleLarge.copy(
                            fontSize = if (compactLayout) 16.5.sp else 20.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = AppColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = exchangeLabelOf(panel.symbol, panel.market, panel.industry),
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                    color = AppColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val ccy = currencySymbolOf(panel.market, panel.symbol)
        // 2. `.price-bar`: Big Price + Signed Delta + PctPill + Capsule Period Selector (wraps cleanly onto 2nd row when board is narrowed!)
        if (compactLayout) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (q?.price != null) fmtPriceSmart(q.price, prefix = ccy) else "--",
                        style = PicoTheme.typography.displaySmall.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = fmtPriceSmart(q?.change, signed = true),
                        style = PicoTheme.typography.titleMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.signedColor(q?.change, AppColors.textSecondary),
                        maxLines = 1,
                    )
                    PctPill(pctValue = q?.changePct, compact = true)
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CapsuleSegGroup(
                        options = periodOptions.map { it.second },
                        selectedIndex = selectedPeriodIdx,
                        onSelect = { idx -> onSelectPeriod(periodOptions[idx].first) },
                    )
                    if (!isIntradayPeriod(chartPeriod)) {
                        CapsuleSegGroup(
                            options = adjustOptions.map { it.second },
                            selectedIndex = selectedAdjustIdx,
                            onSelect = { idx -> onSelectAdjust(adjustOptions[idx].first) },
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (q?.price != null) fmtPriceSmart(q.price, prefix = ccy) else "--",
                        style = PicoTheme.typography.displaySmall.copy(
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                    )
                    Text(
                        text = fmtPriceSmart(q?.change, signed = true),
                        style = PicoTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.signedColor(q?.change, AppColors.textSecondary),
                    )
                    PctPill(pctValue = q?.changePct)
                }

                // `.kline-controls`: Period Tabs (draggable/clickable) + Adjust Tabs (`前复权/后复权/不复权`)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CapsuleSegGroup(
                        options = periodOptions.map { it.second },
                        selectedIndex = selectedPeriodIdx,
                        onSelect = { idx -> onSelectPeriod(periodOptions[idx].first) },
                    )
                    if (!isIntradayPeriod(chartPeriod)) {
                        CapsuleSegGroup(
                            options = adjustOptions.map { it.second },
                            selectedIndex = selectedAdjustIdx,
                            onSelect = { idx -> onSelectAdjust(adjustOptions[idx].first) },
                        )
                    }
                }
            }
        }

        // 3 & 4. Full Web-Parity Interactive Chart + Live OHLCV/MA Bar + Bottom Draggable Range/Cycle Slider
        InteractiveWebStockChartStage(
            panel = panel,
            maVisible = maVisible,
            onToggleMa = onToggleMa,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        // 5. Condensed Single-Row Strips (`关键指标` + `我的持仓`)
        val amountYi = if (q?.amountWan != null && q.amountWan > 0.0) fmt2(q.amountWan / 10000.0, suffix = "亿") else "--"
        val chipRatio = if (panel.chips.available && panel.chips.profitRatioPct != null) {
            fmt2(panel.chips.profitRatioPct, suffix = "%")
        } else "--"
        val openText = q?.open?.takeIf { it > 0.0 }?.let { fmt2(it) } ?: "--"
        val highText = q?.high?.takeIf { it > 0.0 }?.let { fmt2(it) } ?: "--"
        val lowText = q?.low?.takeIf { it > 0.0 }?.let { fmt2(it) } ?: "--"
        CompactMetricStripRow(
            title = "关键指标",
            items = listOf(
                Triple("今开", openText, AppColors.textPrimary),
                Triple("最高", highText, AppColors.bullRed),
                Triple("最低", lowText, AppColors.bearGreen),
                Triple("换手", fmt2(q?.turnoverPct, suffix = "%"), AppColors.textPrimary),
                Triple("成交额", amountYi, AppColors.textPrimary),
                Triple("市盈(TTM)", fmt2(q?.peTtm), AppColors.textPrimary),
                Triple("市净", fmt2(q?.pb), AppColors.textPrimary),
                Triple("流通市值", fmt2(q?.circMvYi, suffix = "亿"), AppColors.textPrimary),
                Triple("获利筹码", chipRatio, AppColors.textSecondary),
            ),
        )

        val pos = panel.position
        val posItems = if (pos.shares > 0.0) {
            listOf(
                Triple("持仓", "${pos.shares.toInt()}股", AppColors.textPrimary),
                Triple("T+1可卖", "${pos.sellableShares.toInt()}股", AppColors.textPrimary),
                Triple("今日锁定", "${pos.t1LockedShares.toInt()}股", if (pos.t1LockedShares > 0) AppColors.warnAmber else AppColors.textSecondary),
                Triple("摊薄成本", fmt2(pos.dilutedCost), AppColors.textPrimary),
                Triple("市值", "¥${fmt2(pos.marketValue)}", AppColors.textPrimary),
                Triple(
                    "浮动盈亏",
                    "${fmt2(pos.unrealizedPnl, signed = true)} (${fmt2(pos.unrealizedPnlPct, signed = true, suffix = "%")})",
                    AppColors.signedColor(pos.unrealizedPnl),
                ),
            )
        } else {
            val isNeeq = (panel.symbol.startsWith("8") || panel.symbol.startsWith("4")) && !panel.symbol.startsWith("920")
            val limitLabel = when {
                isNeeq -> "+100% / -50% (新三板)"
                panel.limitPct <= 0 -> "无涨跌幅限制"
                else -> "±${panel.limitPct}%"
            }
            listOf(
                Triple("状态", "当前空仓", AppColors.textMuted),
                Triple("最小交易单位", "${panel.minLot}股", AppColors.textSecondary),
                Triple("涨跌幅限制", limitLabel, AppColors.textSecondary),
            )
        }
        CompactMetricStripRow(
            title = "我的持仓",
            items = posItems,
            bottomBorder = false,
            trailing = {
                IconSquareBtn(glyph = "✎", size = 26.dp, onClick = onRecordTrade)
            },
        )
    }
}

/**
 * Multi-Stock Top-to-Bottom Vertical Stack in Apple Stocks Charcoal Dark style:
 * - Selected stocks stack strictly from TOP (`#1`) to BOTTOM (`#2`, `#3`, ...) in selection order.
 * - Hovering any chart has ZERO card hover glow / ZERO selection frame.
 * - No per-stock `"尚无本周推演 / 记一笔 / 推演"` footer row and no duplicate per-stock sliders.
 * - All stacked stocks share ONE unified bottom timeline range/cycle slider (`StockTimelineRangeSlider`).
 * - Every stock card keeps a FIXED height (`312 dp`) while the window auto-grows up to `1800 dp`.
 */
@Composable
private fun MultiStockWorkspaceView(
    panels: List<StockMarketPanel>,
    selectedSymbols: List<String>,
    chartPeriod: String,
    chartAdjust: String,
    maVisible: Map<String, Boolean>,
    compactLayout: Boolean = false,
    maxShellHeightDp: androidx.compose.ui.unit.Dp,
    boardSession: BoardVisualSession? = null,
    isDormant: Boolean = false,
    isSessionDriver: Boolean = true,
    onSelectPeriod: (String) -> Unit,
    onSelectAdjust: (String) -> Unit,
    onToggleMa: (String) -> Unit,
    onRemoveSymbol: (String) -> Unit,
) {
    val wasDormantRef = remember { booleanArrayOf(isDormant) }
    val justWokeFromDormant = wasDormantRef[0] && !isDormant
    wasDormantRef[0] = isDormant
    var wakeGeneration by remember { mutableIntStateOf(0) }
    if (justWokeFromDormant) {
        wakeGeneration++
    }
    val periodOptions = listOf(
        "intraday" to "分时1",
        "intraday_5d" to "分时5",
        "day" to "日线",
        "week" to "周线",
        "month" to "月线",
    )
    val selectedPeriodIdx = periodOptions.indexOfFirst { it.first == chartPeriod }.coerceAtLeast(0)
    val bySymbol = remember(panels) { panels.associateBy { it.symbol } }
    val orderedPanels = remember(panels, selectedSymbols) {
        selectedSymbols.mapNotNull { bySymbol[it] }.ifEmpty { panels }
    }
    val totalSelected = orderedPanels.size
    val isIntraday = isIntradayPeriod(chartPeriod)

    // Build UNIFORM 5-minute chronological union master timeline across all stacked panels:
    // Every stock (`A-share`, `HKEX 00752 笔克远东`, `NEEQ 874660 小鸟科技`) is aggregated onto standard
    // 5-minute bars (`09:35..11:30/12:00`, `13:05..15:00/16:00`) via `buildUniform5mIntradaySeries`,
    // eliminating 1m/5m volume mixing, stray open-auction stubs (`09:30`/`13:00`), and resolution clashes!
    val masterKeys = remember(orderedPanels, isIntraday) {
        val set = java.util.TreeSet<String>()
        if (isIntraday) {
            orderedPanels.forEach { p ->
                buildUniform5mIntradaySeries(p).forEach { pt ->
                    if (pt.datetime.isNotBlank()) set.add(pt.datetime)
                }
            }
        } else {
            orderedPanels.forEach { p ->
                p.bars.forEach { b -> if (b.date.isNotBlank()) set.add(b.date) }
            }
        }
        set.toList()
    }
    val masterPointDates = remember(masterKeys, isIntraday) {
        if (isIntraday) masterKeys.map { it.take(10) } else emptyList()
    }
    val masterUniqueDates = remember(masterPointDates) {
        masterPointDates.distinct()
    }
    val masterMin1mDate = remember(orderedPanels, isIntraday) {
        if (!isIntraday) null
        else {
            val withIntra = orderedPanels.filter {
                it.intradayPoints1m.isNotEmpty() || it.intradayPoints5m.isNotEmpty() || it.intradayPoints.isNotEmpty()
            }
            if (withIntra.isNotEmpty() && withIntra.all { it.intradayPoints1m.isNotEmpty() }) {
                withIntra.maxOfOrNull { it.intradayPoints1m.first().date }
            } else {
                orderedPanels.mapNotNull { it.intradayDates1m.firstOrNull() }.minOrNull()
            }
        }
    }

    val masterSize = masterKeys.size
    val minMasterWindow = remember(masterSize, isIntraday) {
        if (masterSize <= 1) 1 else if (isIntraday) min(12, masterSize) else min(20, masterSize)
    }

    fun defaultMasterRange(): Pair<Int, Int> {
        if (masterSize <= 1) return 0 to max(0, masterSize - 1)
        if (isIntraday && masterUniqueDates.isNotEmpty()) {
            val defaultDays = intradayDefaultDaysOf(chartPeriod)
            val targetDate = masterUniqueDates[max(0, masterUniqueDates.size - defaultDays)]
            val idx = masterPointDates.indexOfFirst { it >= targetDate }
            return (if (idx >= 0) idx else 0) to (masterSize - 1)
        }
        val win = when (chartPeriod) {
            "week" -> 100
            "month" -> 80
            else -> 120
        }
        return max(0, masterSize - win) to (masterSize - 1)
    }

    fun clampMasterRange(rawS: Int, rawE: Int): Pair<Int, Int> {
        if (masterSize <= 1) return 0 to max(0, masterSize - 1)
        var s = rawS
        var e = rawE
        if (e - s + 1 < minMasterWindow) {
            val mid = (s + e) / 2
            s = mid - (minMasterWindow / 2)
            e = s + minMasterWindow - 1
        }
        if (s < 0) {
            e = min(masterSize - 1, e - s)
            s = 0
        }
        if (e > masterSize - 1) {
            s = max(0, s - (e - (masterSize - 1)))
            e = masterSize - 1
        }
        return s to e
    }

    val periodIdentity = "shared_${chartPeriod}_${chartAdjust}"
    var userCustomRangeKeys by remember(periodIdentity) {
        mutableStateOf(boardSession?.customRangeByPeriod?.get(periodIdentity))
    }
    val resolvedDefaultRange = remember(periodIdentity, masterKeys) {
        val custom = boardSession?.customRangeByPeriod?.get(periodIdentity)
        if (custom != null && masterKeys.size >= 2) {
            val (minK, maxK) = custom
            val rawS = masterKeys.indexOfFirst { it >= minK }.let { if (it >= 0) it else 0 }
            val rawE = masterKeys.indexOfLast { it <= maxK }.let { if (it >= rawS) it else masterKeys.lastIndex }
            clampMasterRange(rawS, rawE)
        } else {
            defaultMasterRange()
        }
    }
    var sharedStartIdx by remember(periodIdentity) { mutableIntStateOf(resolvedDefaultRange.first) }
    var sharedEndIdx by remember(periodIdentity) { mutableIntStateOf(resolvedDefaultRange.second) }

    // Synchronously align visible date/time range IN COMPOSITION whenever `masterKeys` changes OR a standby shell
    // wakes from dormancy (`justWokeFromDormant`) so cross-market additions or stunt-double / 1<->2 swaps NEVER
    // cause a 1-frame K-line horizontal jump before LaunchedEffect!
    val lastSyncedMasterKeysRef = remember(periodIdentity) { arrayOf<List<String>?>(masterKeys) }
    if (lastSyncedMasterKeysRef[0] != masterKeys || justWokeFromDormant) {
        lastSyncedMasterKeysRef[0] = masterKeys
        if (justWokeFromDormant) {
            userCustomRangeKeys = boardSession?.customRangeByPeriod?.get(periodIdentity)
        }
        if (masterKeys.size < 2) {
            sharedStartIdx = 0
            sharedEndIdx = max(0, masterKeys.size - 1)
        } else {
            val custom = userCustomRangeKeys
            if (custom == null) {
                val def = defaultMasterRange()
                sharedStartIdx = def.first
                sharedEndIdx = def.second
            } else {
                val (minK, maxK) = custom
                val rawS = masterKeys.indexOfFirst { it >= minK }.let { if (it >= 0) it else 0 }
                val rawE = masterKeys.indexOfLast { it <= maxK }.let { if (it >= rawS) it else masterKeys.lastIndex }
                val (cs, ce) = clampMasterRange(rawS, rawE)
                sharedStartIdx = cs
                sharedEndIdx = ce
            }
        }
    }

    val sharedKeyRange: Pair<String, String>? = remember(masterKeys, sharedStartIdx, sharedEndIdx) {
        if (masterKeys.size < 2) null
        else {
            val s = sharedStartIdx.coerceIn(0, masterKeys.lastIndex)
            val e = sharedEndIdx.coerceIn(s, masterKeys.lastIndex)
            masterKeys[s] to masterKeys[e]
        }
    }
    // Hybrid 1m / 5m Multi-Stock Resolution (matches Single-Stock & Web `app.js` 1:1!):
    // - Recent 1~5 trading days (`startDate >= masterMin1mDate`): full 1-MINUTE (`1m`) live watch granularity!
    // - Extended 6~30 trading days (`startDate < masterMin1mDate`): uniform 5-MINUTE (`5m`) historical granularity!
    val (visibleMasterKeys, activeMasterRes) = remember(
        masterKeys,
        orderedPanels,
        isIntraday,
        masterMin1mDate,
        sharedStartIdx,
        sharedEndIdx,
    ) {
        if (masterKeys.size < 2) {
            null to "5m"
        } else {
            val s = sharedStartIdx.coerceIn(0, masterKeys.lastIndex)
            val e = sharedEndIdx.coerceIn(s, masterKeys.lastIndex)
            val sKey = masterKeys[s]
            val eKey = masterKeys[e]
            val sDate = sKey.take(10)
            val eDate = eKey.take(10)
            val withIntra = if (isIntraday) {
                orderedPanels.filter {
                    it.intradayPoints1m.isNotEmpty() || it.intradayPoints5m.isNotEmpty() || it.intradayPoints.isNotEmpty()
                }
            } else emptyList()
            val canUse1m = isIntraday &&
                masterMin1mDate != null &&
                sDate >= masterMin1mDate &&
                withIntra.isNotEmpty() &&
                withIntra.all { it.intradayPoints1m.isNotEmpty() }

            if (canUse1m) {
                val isStartOfDay = s == 0 || masterKeys[s - 1].take(10) != sDate
                val isEndOfRightmost = e == masterKeys.lastIndex
                val isEndOfDay = isEndOfRightmost || masterKeys[e + 1].take(10) != eDate
                val min1mK = if (isStartOfDay) "$sDate 00:00" else sKey
                val max1mK = when {
                    isEndOfRightmost -> "9999-99-99"
                    isEndOfDay -> "$eDate 23:59"
                    else -> eKey
                }
                val set1m = java.util.TreeSet<String>()
                orderedPanels.forEach { p ->
                    p.intradayPoints1m.forEach { pt ->
                        val dt = pt.datetime
                        if (dt.isNotBlank() && dt >= min1mK && dt <= max1mK) {
                            set1m.add(dt)
                        }
                    }
                }
                if (set1m.size >= 2) {
                    set1m.toList() to "1m"
                } else {
                    masterKeys.subList(s, e + 1) to "5m"
                }
            } else {
                masterKeys.subList(s, e + 1) to "5m"
            }
        }
    }

    // Synchronously-reconciled slot list so:
    // - Adding stocks: first stock stays 100% steady (`initiallyEntered = true`); appended rows softly bloom in (`560ms`).
    // - Removing stocks (even when stacked height > 1800dp max panel length!): removed row stays in its exact slot with
    //   `isExiting = true`, softly dissolving (`alpha: 1 -> 0`, `-18dp` drift) while its clipped `312dp` slot & `12dp`
    //   gap smoothly fold to `0dp` over `560ms` (`SoftSpatialGlideEasing`) with ZERO K-line Canvas squashing or scroll snap!
    val nowMountUptimeMs = android.os.SystemClock.uptimeMillis()
    fun hasSymbolAlreadySettled(sym: String, fallbackIdx: Int): Boolean {
        val enterTs = boardSession?.symbolEnterUptimeMs?.get(sym)
        return if (enterTs != null) {
            (nowMountUptimeMs - enterTs) >= 650L
        } else {
            fallbackIdx == 0
        }
    }
    val renderedSlots = remember {
        mutableStateListOf<MultiStockSlotEntry>().apply {
            orderedPanels.forEachIndexed { idx, p ->
                add(
                    MultiStockSlotEntry(
                        symbol = p.symbol,
                        initialPanel = p,
                        initialRank = idx + 1,
                        initiallyEntered = hasSymbolAlreadySettled(p.symbol, idx),
                    )
                )
            }
        }
    }
    if (justWokeFromDormant || isDormant) {
        val matchesExact = renderedSlots.size == orderedPanels.size &&
            renderedSlots.indices.all { i ->
                !renderedSlots[i].isExiting && renderedSlots[i].symbol == orderedPanels[i].symbol
            }
        if (!matchesExact) {
            renderedSlots.clear()
            orderedPanels.forEachIndexed { idx, p ->
                renderedSlots.add(
                    MultiStockSlotEntry(
                        symbol = p.symbol,
                        initialPanel = p,
                        initialRank = idx + 1,
                        initiallyEntered = hasSymbolAlreadySettled(p.symbol, idx),
                    )
                )
            }
        } else {
            orderedPanels.forEachIndexed { idx, p ->
                val entry = renderedSlots[idx]
                if (entry.panel !== p) entry.panel = p
                if (entry.displayRank != idx + 1) entry.displayRank = idx + 1
            }
        }
    } else {
        val activeBySym = remember(orderedPanels) { orderedPanels.associateBy { it.symbol } }
        val activeRankBySym = remember(orderedPanels) {
            HashMap<String, Int>(orderedPanels.size * 2).apply {
                orderedPanels.forEachIndexed { idx, p -> put(p.symbol, idx + 1) }
            }
        }
        for (slot in renderedSlots) {
            val livePanel = activeBySym[slot.symbol]
            if (livePanel != null) {
                if (slot.panel !== livePanel) slot.panel = livePanel
                val nextRank = activeRankBySym[slot.symbol]
                if (nextRank != null && slot.displayRank != nextRank) slot.displayRank = nextRank
                if (slot.isExiting) slot.isExiting = false
            } else if (!slot.isExiting) {
                slot.isExiting = true
            }
        }
        val existingSlotSyms = HashSet<String>(renderedSlots.size + 4).apply {
            renderedSlots.forEach { add(it.symbol) }
        }
        orderedPanels.forEachIndexed { activeIdx, p ->
            if (p.symbol !in existingSlotSyms) {
                val prevSym = if (activeIdx > 0) orderedPanels[activeIdx - 1].symbol else null
                val insertAfterIdx = if (prevSym != null) renderedSlots.indexOfFirst { it.symbol == prevSym } else -1
                val entry = MultiStockSlotEntry(
                    symbol = p.symbol,
                    initialPanel = p,
                    initialRank = activeIdx + 1,
                    initiallyEntered = false,
                )
                if (insertAfterIdx >= 0 && insertAfterIdx + 1 <= renderedSlots.size) {
                    renderedSlots.add(insertAfterIdx + 1, entry)
                } else {
                    renderedSlots.add(entry)
                }
                existingSlotSyms.add(p.symbol)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Multi-stock toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compactLayout) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "多股纵向同屏",
                        style = PicoTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                        color = AppColors.textPrimary,
                    )
                }
            }
            val adjustOptions = listOf("qfq" to "前复权", "hfq" to "后复权", "none" to "不复权")
            val selectedAdjustIdx = adjustOptions.indexOfFirst { it.first == chartAdjust }.coerceAtLeast(0)
            Row(
                modifier = if (compactLayout) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CapsuleSegGroup(
                    options = periodOptions.map { it.second },
                    selectedIndex = selectedPeriodIdx,
                    onSelect = { idx -> onSelectPeriod(periodOptions[idx].first) },
                )
                if (!isIntraday) {
                    CapsuleSegGroup(
                        options = adjustOptions.map { it.second },
                        selectedIndex = selectedAdjustIdx,
                        onSelect = { idx -> onSelectAdjust(adjustOptions[idx].first) },
                    )
                }
            }
        }

        // Top-to-bottom vertical sequence (#1 at top -> #2 below -> #3 further down), each fixed at 312dp height.
        // Keep `allowVerticalScroll` active until collapsing exit slots finish reaching 0dp so scroll never snaps!
        val renderedSlotCount = max(totalSelected, renderedSlots.size)
        val totalRequiredHeightDp = MULTI_STOCK_CHROME_NO_BANNER +
            MULTI_STOCK_FIXED_CARD_HEIGHT * renderedSlotCount +
            MULTI_STOCK_CARD_GAP * (renderedSlotCount - 1).coerceAtLeast(0)
        val allowVerticalScroll = totalRequiredHeightDp > maxShellHeightDp
        val initialScrollPx = if (allowVerticalScroll) (boardSession?.lastScrollPx ?: 0) else 0
        val multiScrollState = remember(wakeGeneration) { ScrollState(initial = initialScrollPx) }
        var prevPanelCount by remember { mutableIntStateOf(totalSelected) }
        if (justWokeFromDormant || isDormant) {
            prevPanelCount = totalSelected
        }
        val densityVal = LocalDensity.current.density
        LaunchedEffect(multiScrollState.value, isSessionDriver, isDormant) {
            if (isSessionDriver && !isDormant) {
                boardSession?.lastScrollPx = multiScrollState.value
            }
        }
        LaunchedEffect(allowVerticalScroll, isDormant) {
            if (!isDormant && !allowVerticalScroll && multiScrollState.value != 0) {
                multiScrollState.scrollTo(0)
            }
        }
        // When adding a new stock beyond the max window height, gently glide existing stocks upward so the newly added stock appears at the bottom!
        LaunchedEffect(totalSelected, allowVerticalScroll, isSessionDriver, isDormant) {
            if (isSessionDriver && !isDormant && totalSelected > prevPanelCount && allowVerticalScroll) {
                delay(110L)
                multiScrollState.animateScrollTo(
                    value = multiScrollState.maxValue,
                    animationSpec = tween(durationMillis = 640, easing = SoftSpatialGlideEasing),
                )
            }
            prevPanelCount = totalSelected
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(state = multiScrollState, enabled = allowVerticalScroll),
        ) {
            var cumulativeVisibilityBefore = 0f
            renderedSlots.forEach { slot ->
                val curSlotVisibility = slot.slotFraction.coerceIn(0f, 1f)
                val topGapFactor = min(curSlotVisibility, cumulativeVisibilityBefore.coerceIn(0f, 1f))
                cumulativeVisibilityBefore = (cumulativeVisibilityBefore + curSlotVisibility).coerceAtMost(1f)

                key(slot.symbol) {
                    val enterUptime = boardSession?.symbolEnterUptimeMs?.get(slot.symbol)
                    val initialElapsedMs = if (enterUptime != null) {
                        (android.os.SystemClock.uptimeMillis() - enterUptime).coerceAtLeast(0L)
                    } else if (slot.initiallyEntered) {
                        1000L
                    } else {
                        0L
                    }
                    val initialEnterVal = when {
                        slot.initiallyEntered || initialElapsedMs >= 645L -> 1f
                        initialElapsedMs <= 85L -> 0f
                        else -> SoftSpatialRevealEasing.transform(((initialElapsedMs - 85L).toFloat() / 560f).coerceIn(0f, 1f))
                    }
                    val enterAnim = remember { Animatable(initialEnterVal) }
                    val exitSlotAnim = remember { Animatable(1f) }
                    LaunchedEffect(enterUptime) {
                        val liveElapsedMs = if (enterUptime != null) {
                            (android.os.SystemClock.uptimeMillis() - enterUptime).coerceAtLeast(0L)
                        } else if (slot.initiallyEntered) {
                            1000L
                        } else {
                            0L
                        }
                        if (!slot.initiallyEntered && liveElapsedMs <= 20L && enterAnim.value > 0.02f && enterAnim.value < 0.99f) {
                            enterAnim.snapTo(0f)
                        }
                        if (enterAnim.value < 0.999f) {
                            val preDelay = (85L - liveElapsedMs).coerceAtLeast(0L)
                            if (preDelay > 0L) delay(preDelay)
                            val remDur = (480 - (liveElapsedMs - 85L).coerceAtLeast(0L).toInt()).coerceIn(90, 480)
                            enterAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = remDur, easing = SoftSpatialRevealEasing),
                            )
                        }
                    }
                    LaunchedEffect(slot.isExiting) {
                        if (slot.isExiting) {
                            exitSlotAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 540, easing = SoftSpatialGlideEasing),
                            ) {
                                slot.slotFraction = value.coerceIn(0f, 1f)
                            }
                            slot.slotFraction = 0f
                            if (slot.isExiting) {
                                renderedSlots.remove(slot)
                            }
                        } else if (exitSlotAnim.value < 0.999f) {
                            exitSlotAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 380, easing = SoftSpatialRevealEasing),
                            ) {
                                slot.slotFraction = value.coerceIn(0f, 1f)
                            }
                            slot.slotFraction = 1f
                        }
                    }

                    val slotFrac = exitSlotAnim.value.coerceIn(0f, 1f)
                    if (topGapFactor > 0.001f) {
                        Spacer(modifier = Modifier.height(MULTI_STOCK_CARD_GAP * topGapFactor))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(MULTI_STOCK_FIXED_CARD_HEIGHT * slotFrac)
                            .clipToBounds(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        AppleMultiStockCell(
                            panel = slot.panel,
                            orderRank = slot.displayRank,
                            maVisible = maVisible,
                            compactLayout = compactLayout,
                            onToggleMa = onToggleMa,
                            sharedKeyRange = sharedKeyRange,
                            sharedMasterKeys = visibleMasterKeys,
                            sharedMasterRes = activeMasterRes,
                            onSharedPanByBars = { delta ->
                                val span = (sharedEndIdx - sharedStartIdx).coerceAtLeast(1)
                                val (ns, ne) = clampMasterRange(sharedStartIdx + delta, sharedStartIdx + delta + span)
                                if (ns != sharedStartIdx || ne != sharedEndIdx) {
                                    sharedStartIdx = ns
                                    sharedEndIdx = ne
                                    if (masterKeys.size >= 2) {
                                        val nextRange = masterKeys[ns] to masterKeys[ne]
                                        userCustomRangeKeys = nextRange
                                        boardSession?.customRangeByPeriod?.put(periodIdentity, nextRange)
                                    }
                                }
                            },
                            canRemove = !slot.isExiting,
                            onRemoveFromMulti = {
                                if (!slot.isExiting) {
                                    onRemoveSymbol(slot.symbol)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .requiredHeight(MULTI_STOCK_FIXED_CARD_HEIGHT)
                                .graphicsLayer {
                                    val enterV = enterAnim.value
                                    val exitVisual = ((slotFrac - 0.14f) / 0.86f).coerceIn(0f, 1f)
                                    alpha = enterV * exitVisual
                                    translationY = ((1f - enterV) * 20f - (1f - slotFrac) * 18f) * densityVal
                                    val sc = (0.982f + 0.018f * enterV) * (0.984f + 0.016f * slotFrac)
                                    scaleX = sc
                                    scaleY = sc
                                },
                        )
                    }
                }
            }
        }

        // Minimalist Shared Bottom Timeline Scrubber (track + handles only; zero extra labels or preset chips!)
        if (masterSize >= 2) {
            val s = sharedStartIdx.coerceIn(0, masterKeys.lastIndex)
            val e = sharedEndIdx.coerceIn(s, masterKeys.lastIndex)

            StockTimelineRangeSlider(
                sliderIdentity = "${periodIdentity}_$masterSize",
                totalCount = masterSize,
                startIdx = s,
                endIdx = e,
                minWindowBars = minMasterWindow,
                sparkValues = emptyList(),
                isIntraday = isIntraday,
                intradayPointDates = masterPointDates,
                min1mDate = masterMin1mDate,
                showDateLabels = false,
                padLDp = 54.dp,
                padRDp = if (isIntraday) 52.dp else 16.dp,
                onRangeChange = { rawS, rawE ->
                    val (cs, ce) = clampMasterRange(rawS, rawE)
                    if (cs != sharedStartIdx || ce != sharedEndIdx) {
                        sharedStartIdx = cs
                        sharedEndIdx = ce
                        if (masterKeys.size >= 2) {
                            val nextRange = masterKeys[cs] to masterKeys[ce]
                            userCustomRangeKeys = nextRange
                            boardSession?.customRangeByPeriod?.put(periodIdentity, nextRange)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun AppleMultiStockCell(
    panel: StockMarketPanel,
    orderRank: Int,
    maVisible: Map<String, Boolean>,
    compactLayout: Boolean = false,
    onToggleMa: (String) -> Unit,
    sharedKeyRange: Pair<String, String>?,
    sharedMasterKeys: List<String>?,
    sharedMasterRes: String = "5m",
    onSharedPanByBars: (Int) -> Unit,
    canRemove: Boolean,
    onRemoveFromMulti: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val q = panel.quote
    val ccy = currencySymbolOf(panel.market, panel.symbol)
    // Frameless canvas presentation matching single-stock view 1:1 (no card backing or box border!)
    Column(
        modifier = modifier
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactLayout) 7.dp else 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0x14FFFFFF))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "#$orderRank",
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textMuted,
                    )
                }
                Text(
                    text = panel.symbol,
                    style = PicoTheme.typography.titleMedium.copy(
                        fontSize = if (compactLayout) 16.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.textPrimary,
                    maxLines = 1,
                )
                Text(
                    text = panel.name,
                    style = PicoTheme.typography.bodyMedium.copy(
                        fontSize = if (compactLayout) 14.5.sp else 16.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = AppColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!compactLayout) {
                    Text(
                        text = exchangeLabelOf(panel.symbol, panel.market, panel.industry),
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                        color = AppColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compactLayout) 7.dp else 10.dp)) {
                if (!compactLayout) {
                    Text(
                        text = "换手 ${fmt2(q?.turnoverPct, suffix = "%")} · 额 ${if (q?.amountWan != null) fmt2(q.amountWan / 10000.0, suffix = "亿") else "--"}",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        color = AppColors.textMuted,
                    )
                }
                Text(
                    text = if (q?.price != null) fmtPriceSmart(q.price, prefix = ccy) else "--",
                    style = PicoTheme.typography.titleMedium.copy(
                        fontSize = if (compactLayout) 16.5.sp else 19.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.textPrimary,
                    maxLines = 1,
                )
                PctPill(pctValue = q?.changePct, compact = true)
                if (canRemove) {
                    SleekPillButton(
                        label = if (compactLayout) "移出" else "移出同屏",
                        small = true,
                        variant = PillVariant.Ghost,
                        onClick = onRemoveFromMulti,
                    )
                }
            }
        }

        // Fixed-height interactive chart synced to the unified shared bottom timeline slider
        InteractiveWebStockChartStage(
            panel = panel,
            maVisible = maVisible,
            onToggleMa = onToggleMa,
            showSlider = false,
            externalKeyRange = sharedKeyRange,
            externalMasterKeys = sharedMasterKeys,
            externalMasterRes = sharedMasterRes,
            onExternalPanByBars = onSharedPanByBars,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
    }
}

/**
 * Latest Desktop-Aligned Editorial Settings Sheet (`模型和费用`), shared 1:1 between
 * Shared Space (`CenterMarketScreen`) and Full Space (`FullSpaceDebateStageScreen`):
 * - Level-1 (`primary`): Gemini, ChatGPT, Claude + top-right `内测获Token` & `⋯` (`模型选择` / `交易费率`) + bottom-right `更多 →`
 * - Level-2 (`more`): `⊘ ADVISORY / TIER · 02` Harness-Debt warning + Kimi, 千问, DeepSeek, 智谱, 豆包
 * - Config (`config`): Single unified `模型` field + decoupled `API Key` save (does not hijack `主推理` when configuring a secondary provider)
 * - Role Routing (`role_routing`): Minimalist `模型选择` (`主推理` / `压力测试`)
 * - Fees (`fees`): 4 A-share fee rate fields (`交易费率`)
 * - Beta Token (`beta_token`): Register / Login + `启用内测 Token / 切回自备 Key`
 */
@Composable
fun CloudAndByokSettingsOverlay(
    state: WorkbenchUiState,
    onClose: () -> Unit,
    standaloneCardOnly: Boolean = false,
) {
    val clipboard = LocalClipboardManager.current

    // Navigation view: "primary" | "more" | "config" | "role_routing" | "fees" | "debate_style" | "beta_token"
    var settingsView by remember { mutableStateOf("primary") }
    var byokOriginView by remember { mutableStateOf("primary") }
    var debateStyleOriginView by remember { mutableStateOf("primary") }
    var showMoreMenu by remember { mutableStateOf(false) }
    var editingProviderId by remember { mutableStateOf(state.cloudAccount.resolvedProvider.ifBlank { "gemini" }) }

    val allProviders = state.cloudAccount.providers
    val primaryProviders = remember(allProviders) { allProviders.filter { it.tier == "primary" } }
    val moreProviders = remember(allProviders) { allProviders.filter { it.tier == "more" } }
    val editingSpec = remember(allProviders, editingProviderId) { state.cloudAccount.findProvider(editingProviderId) }

    // Single-model provider config state
    var apiKey by remember { mutableStateOf("") }
    var unifiedModel by remember { mutableStateOf("") }
    var customModelMode by remember { mutableStateOf(false) }
    var baseUrl by remember { mutableStateOf("") }
    var proxy by remember { mutableStateOf("") }
    var showAdvancedGateway by remember { mutableStateOf(false) }

    // Role routing (`模型选择`) state
    var selectedPrimaryId by remember { mutableStateOf("") }
    var selectedStressId by remember { mutableStateOf("") }
    var expandedRoleDropdown by remember { mutableStateOf<String?>(null) }

    // Trading fees (`交易费率`) state
    var feeCommission by remember { mutableStateOf("0.00025") }
    var feeMinCommission by remember { mutableStateOf("5.0") }
    var feeStampDuty by remember { mutableStateOf("0.0005") }
    var feeTransfer by remember { mutableStateOf("0.00001") }

    // Beta token (`内测获Token`) state: 0=注册内测, 1=账号登录
    var authTab by remember { mutableIntStateOf(0) }
    var regEmail by remember { mutableStateOf("") }
    var regPwd by remember { mutableStateOf("") }
    var regPwd2 by remember { mutableStateOf("") }
    var loginEmail by remember { mutableStateOf("") }
    var loginPwd by remember { mutableStateOf("") }
    var authMsg by remember { mutableStateOf<String?>(null) }
    var authBusy by remember { mutableStateOf(false) }

    fun openProviderConfig(spec: LlmProviderSpec, origin: String) {
        showMoreMenu = false
        WorkbenchStore.clearSettingsVerifyError()
        editingProviderId = spec.id
        byokOriginView = origin
        val vals = state.cloudAccount.settingsValues
        val configured = state.cloudAccount.isProviderConfigured(spec)
        apiKey = ""
        val unifiedOpts = spec.unifiedModels()
        val presetIds = unifiedOpts.map { it.id }.toSet()
        val savedM = vals[spec.reasoningModelField]?.trim().orEmpty()
            .ifEmpty { vals[spec.fastModelField]?.trim().orEmpty() }
        unifiedModel = if (savedM.isNotEmpty() && (savedM in presetIds || configured)) {
            savedM
        } else {
            unifiedOpts.firstOrNull()?.id.orEmpty()
        }
        customModelMode = unifiedModel.isNotBlank() && unifiedModel !in presetIds
        val savedBase = vals[spec.baseUrlField]?.takeIf { it.isNotBlank() } ?: spec.defaultBaseUrl
        baseUrl = savedBase
        proxy = vals[spec.proxyField]?.trim().orEmpty()
        showAdvancedGateway = savedBase != spec.defaultBaseUrl || proxy.isNotBlank()
        settingsView = "config"
    }

    fun openRoleRoutingView() {
        showMoreMenu = false
        expandedRoleDropdown = null
        WorkbenchStore.clearSettingsVerifyError()
        val configured = state.cloudAccount.configuredProviders()
        val curPrimary = state.cloudAccount.resolvedProvider
        val effPrimary = if (configured.any { it.id == curPrimary }) curPrimary else configured.firstOrNull()?.id.orEmpty()
        val curStress = state.cloudAccount.resolvedStressProvider.ifBlank { effPrimary }
        val effStress = if (configured.any { it.id == curStress }) curStress else effPrimary
        selectedPrimaryId = effPrimary
        selectedStressId = effStress
        settingsView = "role_routing"
    }

    fun openFeesView() {
        showMoreMenu = false
        WorkbenchStore.clearSettingsVerifyError()
        val vals = state.cloudAccount.settingsValues
        feeCommission = vals["default_commission_rate"]?.takeIf { it.isNotBlank() } ?: "0.00025"
        feeMinCommission = vals["min_commission"]?.takeIf { it.isNotBlank() } ?: "5.0"
        feeStampDuty = vals["stamp_duty_rate"]?.takeIf { it.isNotBlank() } ?: "0.0005"
        feeTransfer = vals["transfer_fee_rate"]?.takeIf { it.isNotBlank() } ?: "0.00001"
        settingsView = "fees"
    }

    fun openDebateStyleView(origin: String = "primary") {
        showMoreMenu = false
        expandedRoleDropdown = null
        WorkbenchStore.clearSettingsVerifyError()
        debateStyleOriginView = origin
        settingsView = "debate_style"
    }

    fun handleBack() {
        showMoreMenu = false
        expandedRoleDropdown = null
        WorkbenchStore.clearSettingsVerifyError()
        settingsView = when (settingsView) {
            "config" -> byokOriginView
            "debate_style" -> debateStyleOriginView
            else -> "primary"
        }
    }

    val headerTitle = when (settingsView) {
        "more" -> "更多模型"
        "config" -> editingSpec.name
        "role_routing" -> "模型选择"
        "fees" -> "交易费率"
        "debate_style" -> "推演样式"
        "beta_token" -> "内测获Token"
        else -> "模型和费用"
    }

    val modalCardContent: @Composable () -> Unit = {
        val modalShape = RoundedCornerShape(18.dp)
        Box(
            modifier = Modifier
                .width(460.dp)
                .heightIn(max = 720.dp)
                .clip(modalShape)
                .background(AppColors.bgModal)
                .border(1.dp, AppColors.borderStrong, modalShape)
                .clickable(enabled = false) {},
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Modal Header (`.ed-settings-masthead`)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (settingsView != "primary") {
                            IconSquareBtn(glyph = "‹", size = 30.dp, onClick = ::handleBack)
                        }
                        if (settingsView == "config") {
                            XrProviderBrandIcon(providerId = editingSpec.id, size = 18.dp)
                        } else if (settingsView == "beta_token") {
                            XrBetaGiftIcon(size = 15.dp, tint = Color(0xFFF6C467))
                        }
                        Text(
                            text = headerTitle,
                            style = PicoTheme.typography.titleMedium.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
                            color = AppColors.textPrimary,
                            maxLines = 1,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (settingsView == "primary") {
                            val isCloudActive = state.cloudAccount.computeMode == "cloud" && state.cloudAccount.loggedIn
                            val betaShape = RoundedCornerShape(999.dp)
                            Row(
                                modifier = Modifier
                                    .clip(betaShape)
                                    .background(
                                        Brush.linearGradient(
                                            colors = if (isCloudActive) {
                                                listOf(Color(0x42F5C469), Color(0x26E09A3E))
                                            } else {
                                                listOf(Color(0x33F5C469), Color(0x1AE09A3E))
                                            },
                                        ),
                                    )
                                    .border(
                                        1.dp,
                                        if (isCloudActive) Color(0xC7F8D48E) else Color(0x8AF2C16C),
                                        betaShape,
                                    )
                                    .subtleSpatialHover()
                                    .clickable {
                                        showMoreMenu = false
                                        authMsg = null
                                        settingsView = "beta_token"
                                    }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                XrBetaGiftIcon(
                                    size = 13.5.dp,
                                    tint = if (isCloudActive) Color(0xFFFFD88A) else Color(0xFFF6C467),
                                )
                                Text(
                                    text = "内测获Token",
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.8.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (isCloudActive) Color(0xFFFFF3D6) else Color(0xFFFAE3B4),
                                )
                            }

                            IconSquareBtn(
                                glyph = "⋯",
                                size = 30.dp,
                                active = showMoreMenu,
                                onClick = { showMoreMenu = !showMoreMenu },
                            )
                        }
                        IconSquareBtn(glyph = "✕", size = 30.dp, onClick = onClose)
                    }
                }
                EditorialHairline()

                val isCloudNow = state.cloudAccount.computeMode == "cloud" && state.cloudAccount.loggedIn
                val activePid = state.cloudAccount.resolvedProvider
                val stressPid = state.cloudAccount.resolvedStressProvider
                val isHetero = stressPid.isNotBlank() && stressPid != activePid

                fun resolveRoleBadge(spec: LlmProviderSpec, configured: Boolean): Pair<String, Color?>? = when {
                    !isCloudNow && activePid == spec.id && configured ->
                        (if (isHetero) "主推理" else "主模型") to Color(0xFFF4F4F8)
                    !isCloudNow && isHetero && stressPid == spec.id && configured ->
                        "压测官" to Color(0xFFF5C469)
                    configured ->
                        "已配置" to null
                    else -> null
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (settingsView) {
                        "primary" -> {
                            Column {
                                primaryProviders.forEach { spec ->
                                    val configured = state.cloudAccount.isProviderConfigured(spec)
                                    val badge = resolveRoleBadge(spec, configured)
                                    val isPrimaryActive = !isCloudNow && activePid == spec.id && configured
                                    XrProviderOptionCard(
                                        spec = spec,
                                        roleBadgeLabel = badge?.first,
                                        roleDotColor = badge?.second,
                                        isActive = isPrimaryActive,
                                        onClick = { openProviderConfig(spec, "primary") },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val activeSpec = state.cloudAccount.findProvider(activePid)
                                if (isCloudNow) {
                                    val cloudShape = RoundedCornerShape(999.dp)
                                    Row(
                                        modifier = Modifier
                                            .clip(cloudShape)
                                            .background(Color(0x1AF5C469))
                                            .border(1.dp, Color(0x52F5C469), cloudShape)
                                            .subtleSpatialHover()
                                            .clickable { settingsView = "beta_token" }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFF5C469)),
                                        )
                                        Text(
                                            text = "已启用内测 Token",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                            color = Color(0xFFFAE3B4),
                                        )
                                    }
                                } else if (activeSpec.tier == "more" && state.cloudAccount.isProviderConfigured(activeSpec)) {
                                    val hintShape = RoundedCornerShape(999.dp)
                                    Row(
                                        modifier = Modifier
                                            .clip(hintShape)
                                            .border(1.dp, Color(0x24FFFFFF), hintShape)
                                            .subtleSpatialHover()
                                            .clickable { openProviderConfig(activeSpec, "more") }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFF4F4F8)),
                                        )
                                        Text(
                                            text = "当前：${activeSpec.name}",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                            color = AppColors.textSecondary,
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.width(4.dp))
                                }

                                val moreShape = RoundedCornerShape(999.dp)
                                Row(
                                    modifier = Modifier
                                        .clip(moreShape)
                                        .border(1.dp, Color(0x22FFFFFF), moreShape)
                                        .subtleSpatialHover()
                                        .clickable {
                                            showMoreMenu = false
                                            WorkbenchStore.clearSettingsVerifyError()
                                            settingsView = "more"
                                        }
                                        .padding(horizontal = 11.dp, vertical = 4.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = "更多",
                                        style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                        color = Color(0xFFB4B4C0),
                                    )
                                    Text(
                                        text = "→",
                                        style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                        color = AppColors.textMuted,
                                    )
                                }
                            }
                        }

                        "more" -> {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                XrHarnessDebtWarningBanner(text = state.cloudAccount.unrecommendedWarning)
                                Column {
                                    moreProviders.forEachIndexed { idx, spec ->
                                        val configured = state.cloudAccount.isProviderConfigured(spec)
                                        val badge = resolveRoleBadge(spec, configured)
                                        val isPrimaryActive = !isCloudNow && activePid == spec.id && configured
                                        XrProviderOptionCard(
                                            spec = spec,
                                            roleBadgeLabel = badge?.first,
                                            roleDotColor = badge?.second,
                                            isActive = isPrimaryActive,
                                            showBottomDivider = idx < moreProviders.lastIndex,
                                            onClick = { openProviderConfig(spec, "more") },
                                        )
                                    }
                                }
                            }
                        }

                        "debate_style" -> {
                            XrDebateCardStyleSelectorView(
                                selectedLayout = state.debateCardLayout,
                                onSelectLayout = { WorkbenchStore.setDebateCardLayout(it) },
                            )
                        }

                        "config" -> {
                            val configured = state.cloudAccount.isProviderConfigured(editingSpec)
                            val unifiedOpts = remember(editingSpec) { editingSpec.unifiedModels() }
                            val presetIds = remember(unifiedOpts) { unifiedOpts.map { it.id }.toSet() }
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(13.dp),
                            ) {
                                // 1. API Key Box
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "API Key",
                                            style = PicoTheme.typography.bodyTiny.copy(
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = AppColors.textSecondary,
                                        )
                                        Text(
                                            text = if (configured) "已配置（留空不改）" else "未配置",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                                            color = if (configured) Color(0xFFD4D4DE) else AppColors.textMuted,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        XrDarkTextField(
                                            value = apiKey,
                                            onValueChange = { apiKey = it.replace(Regex("\\s"), "") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp),
                                            placeholderText = if (configured) {
                                                "已保存（${state.cloudAccount.settingsValues[editingSpec.apiKeyField].orEmpty()}）"
                                            } else {
                                                editingSpec.keyPlaceholder
                                            },
                                        )
                                        SleekPillButton(
                                            label = "粘贴",
                                            small = true,
                                            variant = PillVariant.Dark,
                                            modifier = Modifier.height(42.dp),
                                            onClick = {
                                                clipboard.getText()?.text?.trim()?.let { if (it.isNotEmpty()) apiKey = it }
                                            },
                                        )
                                    }
                                }

                                // 2. Single Unified `模型` Field (matching latest desktop `9ba599d`)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "模型",
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = AppColors.textSecondary,
                                    )
                                    if (unifiedOpts.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            unifiedOpts.forEach { opt ->
                                                val cleanLabel = opt.label.replace(Regex("\\s*[（(][^）)]*[）)]\\s*"), "").ifBlank { opt.id }
                                                XrPresetModelChip(
                                                    label = cleanLabel,
                                                    selected = !customModelMode && unifiedModel.trim() == opt.id,
                                                    onClick = {
                                                        customModelMode = false
                                                        unifiedModel = opt.id
                                                    },
                                                )
                                            }
                                            XrPresetModelChip(
                                                label = "自定义 ID...",
                                                selected = customModelMode || (unifiedModel.isNotBlank() && unifiedModel.trim() !in presetIds),
                                                onClick = { customModelMode = true },
                                            )
                                        }
                                    }
                                    if (customModelMode || unifiedOpts.isEmpty() || (unifiedModel.isNotBlank() && unifiedModel.trim() !in presetIds)) {
                                        XrDarkTextField(
                                            value = unifiedModel,
                                            onValueChange = { unifiedModel = it },
                                            modifier = Modifier.fillMaxWidth().height(44.dp),
                                            placeholderText = "输入模型 ID",
                                        )
                                    }
                                }

                                // 3. Collapsible 高级网关设置
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
                                        drawLine(
                                            color = Color(0x1CFFFFFF),
                                            start = Offset(0f, 0f),
                                            end = Offset(size.width, 0f),
                                            strokeWidth = size.height,
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { showAdvancedGateway = !showAdvancedGateway }
                                            .padding(vertical = 2.dp, horizontal = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = if (showAdvancedGateway) "▾" else "▸",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                            color = AppColors.textMuted,
                                        )
                                        Text(
                                            text = "高级网关设置",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                                            color = AppColors.textMuted,
                                        )
                                    }
                                    if (showAdvancedGateway) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("API Base URL", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                            XrDarkTextField(
                                                value = baseUrl,
                                                onValueChange = { baseUrl = it.replace(Regex("\\s"), "") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                                placeholderText = editingSpec.defaultBaseUrl,
                                            )
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("HTTP 代理（可选）", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                            XrDarkTextField(
                                                value = proxy,
                                                onValueChange = { proxy = it.replace(Regex("\\s"), "") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                                placeholderText = "例如 http://192.168.1.10:7897",
                                            )
                                            Text(
                                                text = "国内网络访问 Gemini / ChatGPT / Claude 需要代理：在电脑代理软件中开启「允许局域网连接」，填写「http://电脑局域网IP:端口」。留空为直连。",
                                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                                                color = AppColors.textMuted,
                                            )
                                        }
                                    }
                                }

                                if (!state.settingsVerifyError.isNullOrBlank()) {
                                    XrSettingsVerifyErrorBox(errorText = state.settingsVerifyError)
                                }

                                EditorialHairline()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SleekPillButton(
                                            label = "取消",
                                            small = true,
                                            variant = PillVariant.Ghost,
                                            enabled = !state.verifyingSettings,
                                            onClick = ::handleBack,
                                        )
                                        SleekPillButton(
                                            label = if (state.verifyingSettings) "验证连接中..." else "保存配置",
                                            small = true,
                                            variant = PillVariant.Primary,
                                            enabled = !state.verifyingSettings,
                                            onClick = {
                                                WorkbenchStore.verifyAndSaveProviderSettings(
                                                    spec = editingSpec,
                                                    apiKey = apiKey,
                                                    unifiedModel = unifiedModel,
                                                    baseUrl = baseUrl,
                                                    proxy = proxy,
                                                    onSaved = { settingsView = "primary" },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        "role_routing" -> {
                            val configuredSpecs = remember(allProviders, state.cloudAccount.configuredFlags, state.cloudAccount.hasGeminiKey) {
                                state.cloudAccount.configuredProviders()
                            }
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (configuredSpecs.isEmpty()) {
                                    val emptyShape = RoundedCornerShape(12.dp)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(emptyShape)
                                            .background(Color(0x0DFFFFFF))
                                            .border(1.dp, AppColors.borderSubtle, emptyShape)
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "请先配置 API Key",
                                            style = PicoTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                            color = AppColors.textPrimary,
                                        )
                                        Text(
                                            text = "在「模型和费用」列表中配置任意一个或多个模型 API Key 后，即可在此独立指定主推理与压力测试模型。",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.8.sp),
                                            color = AppColors.textMuted,
                                        )
                                    }
                                } else {
                                    // Field 1: 主推理
                                    XrRoleModelDropdownField(
                                        label = "主推理",
                                        options = configuredSpecs,
                                        selectedId = selectedPrimaryId,
                                        expanded = expandedRoleDropdown == "primary",
                                        formatOption = { state.cloudAccount.formatCleanProviderModelOption(it) },
                                        onToggleExpand = {
                                            expandedRoleDropdown = if (expandedRoleDropdown == "primary") null else "primary"
                                        },
                                        onSelect = { pid ->
                                            selectedPrimaryId = pid
                                            expandedRoleDropdown = null
                                        },
                                    )

                                    // Field 2: 压力测试
                                    XrRoleModelDropdownField(
                                        label = "压力测试",
                                        options = configuredSpecs,
                                        selectedId = selectedStressId,
                                        expanded = expandedRoleDropdown == "stress",
                                        formatOption = { state.cloudAccount.formatCleanProviderModelOption(it) },
                                        onToggleExpand = {
                                            expandedRoleDropdown = if (expandedRoleDropdown == "stress") null else "stress"
                                        },
                                        onSelect = { pid ->
                                            selectedStressId = pid
                                            expandedRoleDropdown = null
                                        },
                                    )
                                }

                                // Extra bottom breathing room below `压力测试` before footer divider (desktop commit `5fffeea`)
                                Spacer(modifier = Modifier.height(10.dp))

                                if (!state.settingsVerifyError.isNullOrBlank()) {
                                    XrSettingsVerifyErrorBox(errorText = state.settingsVerifyError)
                                }

                                EditorialHairline()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SleekPillButton(
                                            label = "取消",
                                            small = true,
                                            variant = PillVariant.Ghost,
                                            enabled = !state.verifyingSettings,
                                            onClick = { settingsView = "primary" },
                                        )
                                        SleekPillButton(
                                            label = if (state.verifyingSettings) "验证连接中..." else "保存",
                                            small = true,
                                            variant = PillVariant.Primary,
                                            enabled = !state.verifyingSettings && configuredSpecs.isNotEmpty() && selectedPrimaryId.isNotBlank(),
                                            onClick = {
                                                WorkbenchStore.verifyAndSaveRoleRouting(
                                                    primaryProviderId = selectedPrimaryId,
                                                    stressProviderId = selectedStressId.ifBlank { selectedPrimaryId },
                                                    onSaved = { settingsView = "primary" },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        "fees" -> {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("券商佣金费率（默认万2.5 = 0.00025）", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                    XrDarkTextField(
                                        value = feeCommission,
                                        onValueChange = { feeCommission = it },
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                        placeholderText = "0.00025",
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("最低佣金（元，标准 5 元）", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                    XrDarkTextField(
                                        value = feeMinCommission,
                                        onValueChange = { feeMinCommission = it },
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                        placeholderText = "5.0",
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("卖出印花税率（单边万5 = 0.0005）", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                    XrDarkTextField(
                                        value = feeStampDuty,
                                        onValueChange = { feeStampDuty = it },
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                        placeholderText = "0.0005",
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("过户费率（双边十万分之一 = 0.00001）", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                    XrDarkTextField(
                                        value = feeTransfer,
                                        onValueChange = { feeTransfer = it },
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                        placeholderText = "0.00001",
                                    )
                                }

                                Spacer(modifier = Modifier.height(4.dp))
                                EditorialHairline()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SleekPillButton(
                                            label = "取消",
                                            small = true,
                                            variant = PillVariant.Ghost,
                                            onClick = { settingsView = "primary" },
                                        )
                                        SleekPillButton(
                                            label = "保存",
                                            small = true,
                                            variant = PillVariant.Primary,
                                            onClick = {
                                                WorkbenchStore.saveTradingFees(
                                                    commissionRate = feeCommission,
                                                    minCommission = feeMinCommission,
                                                    stampDutyRate = feeStampDuty,
                                                    transferFeeRate = feeTransfer,
                                                    onSaved = { settingsView = "primary" },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        "beta_token" -> {
                            var showLogoutChoices by remember(state.cloudAccount.loggedIn) { mutableStateOf(false) }
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (state.cloudAccount.loggedIn) {
                                    val cardShape = RoundedCornerShape(14.dp)
                                    val isUsingCloud = state.cloudAccount.computeMode == "cloud"
                                    val bal = state.cloudAccount.balanceCredits
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(cardShape)
                                            .background(
                                                Brush.linearGradient(
                                                    colors = listOf(Color(0x1CF5C469), Color(0x0DE09A3E)),
                                                ),
                                            )
                                            .border(1.dp, Color(0x47F5C469), cardShape)
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "BETA CREDITS",
                                                style = PicoTheme.typography.bodyTiny.copy(
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = Color(0xFFE8C47C),
                                            )
                                            val pillShape = RoundedCornerShape(999.dp)
                                            Box(
                                                modifier = Modifier
                                                    .clip(pillShape)
                                                    .background(if (isUsingCloud) Color(0x33F5C469) else Color(0x14FFFFFF))
                                                    .border(
                                                        1.dp,
                                                        if (isUsingCloud) Color(0x88F5C469) else Color(0x28FFFFFF),
                                                        pillShape,
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                            ) {
                                                Text(
                                                    text = when {
                                                        isUsingCloud -> "使用中"
                                                        bal > 0 -> "已就绪"
                                                        else -> "待启用"
                                                    },
                                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                                    color = if (isUsingCloud) Color(0xFFFFF3D6) else AppColors.textSecondary,
                                                )
                                            }
                                        }
                                        Row(
                                            verticalAlignment = Alignment.Bottom,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Text(
                                                text = "$bal",
                                                style = PicoTheme.typography.headlineSmall.copy(
                                                    fontSize = 26.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = Color(0xFFFFF6E3),
                                            )
                                            Text(
                                                text = "点",
                                                style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                                color = Color(0xFFE8C47C),
                                            )
                                        }
                                        Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
                                            drawLine(
                                                color = Color(0x36F5C469),
                                                start = Offset(0f, 0f),
                                                end = Offset(size.width, 0f),
                                                strokeWidth = size.height,
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                                            )
                                        }
                                        Text(
                                            text = state.cloudAccount.email,
                                            style = PicoTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                            color = AppColors.textPrimary,
                                        )
                                        Text(
                                            text = when {
                                                bal <= 0 -> "已登记内测，未来一周请留意邮件邀请获取额度"
                                                isUsingCloud -> "当前推演与快检消耗内测 Token 额度（基于 Gemini 4）"
                                                else -> "内测额度可用，点击右下角可切换至内测 Token 模式"
                                            },
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                            color = AppColors.textMuted,
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SleekPillButton(
                                                label = "刷新",
                                                small = true,
                                                variant = PillVariant.Ghost,
                                                onClick = { WorkbenchStore.refreshCloudAccount() },
                                            )
                                            SleekPillButton(
                                                label = "退出",
                                                small = true,
                                                variant = PillVariant.Ghost,
                                                onClick = { showLogoutChoices = !showLogoutChoices },
                                            )
                                        }
                                        SleekPillButton(
                                            label = if (isUsingCloud) "切回自备 Key" else "启用内测 Token",
                                            small = true,
                                            variant = PillVariant.Primary,
                                            onClick = { WorkbenchStore.toggleCloudComputeMode() },
                                        )
                                    }

                                    if (showLogoutChoices) {
                                        val choiceShape = RoundedCornerShape(12.dp)
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(choiceShape)
                                                .background(Color(0x18FFFFFF))
                                                .border(1.dp, AppColors.borderSubtle, choiceShape)
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = "请选择退出后头显本地自选股、持仓与推演记录的处理方式：",
                                                style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                                color = AppColors.textPrimary,
                                            )
                                            Text(
                                                text = "清空个人数据并恢复默认展示可保护持仓与策略隐私，下次登录自动从服务器完整恢复；也可保留本地副本。",
                                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                                                color = AppColors.textMuted,
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                SleekPillButton(
                                                    label = "取消",
                                                    small = true,
                                                    variant = PillVariant.Ghost,
                                                    onClick = { showLogoutChoices = false },
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    SleekPillButton(
                                                        label = "保留本地副本",
                                                        small = true,
                                                        variant = PillVariant.Ghost,
                                                        onClick = {
                                                            showLogoutChoices = false
                                                            WorkbenchStore.logoutCloud(keepLocalData = true)
                                                        },
                                                    )
                                                    SleekPillButton(
                                                        label = "清空并恢复默认",
                                                        small = true,
                                                        variant = PillVariant.Primary,
                                                        onClick = {
                                                            showLogoutChoices = false
                                                            WorkbenchStore.logoutCloud(keepLocalData = false)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    // Guest Beta Card (`BETA ACCESS · GEMINI 4`)
                                    val warmShape = RoundedCornerShape(14.dp)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(warmShape)
                                            .background(
                                                Brush.linearGradient(
                                                    colors = listOf(Color(0x1AF5C469), Color(0x0CE09A3E)),
                                                ),
                                            )
                                            .border(1.dp, Color(0x42F5C469), warmShape)
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "BETA ACCESS",
                                                style = PicoTheme.typography.bodyTiny.copy(
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = Color(0xFFE8C47C),
                                            )
                                            Text(
                                                text = "GEMINI 4",
                                                style = PicoTheme.typography.bodyTiny.copy(
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = Color(0xCCBFA065),
                                            )
                                        }
                                        Text(
                                            text = "注册登录，自选股、持仓与推演报告默认绑定账户跨端同步，并可加入内测获得算力额度。",
                                            style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                            color = Color(0xFFF6EAD0),
                                        )
                                    }

                                    // Tabs: 注册内测 | 账号登录
                                    val tabBarShape = RoundedCornerShape(10.dp)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(tabBarShape)
                                            .background(Color(0x12FFFFFF))
                                            .border(1.dp, AppColors.borderSubtle, tabBarShape)
                                            .padding(3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        listOf("注册内测", "账号登录").forEachIndexed { idx, tLabel ->
                                            val active = authTab == idx
                                            val itemShape = RoundedCornerShape(8.dp)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(itemShape)
                                                    .background(if (active) Color(0x24FFFFFF) else Color.Transparent)
                                                    .clickable {
                                                        authTab = idx
                                                        authMsg = null
                                                    }
                                                    .padding(vertical = 6.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = tLabel,
                                                    style = PicoTheme.typography.bodyTiny.copy(
                                                        fontSize = 11.8.sp,
                                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                    ),
                                                    color = if (active) AppColors.textPrimary else AppColors.textMuted,
                                                )
                                            }
                                        }
                                    }

                                    when (authTab) {
                                        0 -> {
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text("邮箱", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                                    XrDarkTextField(
                                                        value = regEmail,
                                                        onValueChange = { regEmail = it },
                                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                                        placeholderText = "name@example.com",
                                                    )
                                                }
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text("设置密码", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                                    XrDarkTextField(
                                                        value = regPwd,
                                                        onValueChange = { regPwd = it },
                                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                                        placeholderText = "输入至少 6 位密码",
                                                        isPassword = true,
                                                    )
                                                }
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text("确认密码", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                                    XrDarkTextField(
                                                        value = regPwd2,
                                                        onValueChange = { regPwd2 = it },
                                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                                        placeholderText = "再次输入密码确认",
                                                        isPassword = true,
                                                    )
                                                }
                                                if (!authMsg.isNullOrBlank()) {
                                                    Text(authMsg!!, style = PicoTheme.typography.bodyTiny, color = AppColors.bullRed)
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = "已有账号？去登录 →",
                                                        modifier = Modifier.clickable {
                                                            authTab = 1
                                                            authMsg = null
                                                        },
                                                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                                        color = AppColors.textSecondary,
                                                    )
                                                    SleekPillButton(
                                                        label = if (authBusy) "提交中..." else "注册并登录",
                                                        small = true,
                                                        variant = PillVariant.Primary,
                                                        enabled = !authBusy,
                                                        onClick = {
                                                            when {
                                                                !regEmail.contains("@") -> authMsg = "请输入有效的邮箱地址"
                                                                regPwd.length < 6 -> authMsg = "密码长度至少为 6 位"
                                                                regPwd != regPwd2 -> authMsg = "两次输入的密码不一致"
                                                                else -> {
                                                                    authBusy = true
                                                                    authMsg = null
                                                                    WorkbenchStore.registerOrLoginCloudAccount(
                                                                        isRegister = true,
                                                                        email = regEmail,
                                                                        password = regPwd,
                                                                    ) { ok, err ->
                                                                        authBusy = false
                                                                        if (!ok) authMsg = err
                                                                    }
                                                                }
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }

                                        else -> {
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text("邮箱", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                                    XrDarkTextField(
                                                        value = loginEmail,
                                                        onValueChange = { loginEmail = it },
                                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                                        placeholderText = "输入已注册的邮箱",
                                                    )
                                                }
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text("密码", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                                    XrDarkTextField(
                                                        value = loginPwd,
                                                        onValueChange = { loginPwd = it },
                                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                                        placeholderText = "输入登录密码",
                                                        isPassword = true,
                                                    )
                                                }
                                                if (!authMsg.isNullOrBlank()) {
                                                    Text(authMsg!!, style = PicoTheme.typography.bodyTiny, color = AppColors.bullRed)
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = "还没有账号？注册内测 →",
                                                        modifier = Modifier.clickable {
                                                            authTab = 0
                                                            authMsg = null
                                                        },
                                                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                                        color = AppColors.textSecondary,
                                                    )
                                                    SleekPillButton(
                                                        label = if (authBusy) "登录中..." else "登录",
                                                        small = true,
                                                        variant = PillVariant.Primary,
                                                        enabled = !authBusy,
                                                        onClick = {
                                                            when {
                                                                !loginEmail.contains("@") -> authMsg = "请输入有效的邮箱地址"
                                                                loginPwd.length < 6 -> authMsg = "请输入至少 6 位登录密码"
                                                                else -> {
                                                                    authBusy = true
                                                                    authMsg = null
                                                                    WorkbenchStore.registerOrLoginCloudAccount(
                                                                        isRegister = false,
                                                                        email = loginEmail,
                                                                        password = loginPwd,
                                                                    ) { ok, err ->
                                                                        authBusy = false
                                                                        if (!ok) authMsg = err
                                                                    }
                                                                }
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Text(
                                        text = "注册或登录即代表同意：仅在使用内测云算力期间记录账号、访问 IP、基础终端环境与云端调用日志用于额度核算与防刷保护；本地自备 Key 模式不收集任何数据。",
                                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                                        color = Color(0x57FFFFFF),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Floating `⋯` Popover Menu (`模型选择` / `交易费率` / `推演样式`)
            if (showMoreMenu && settingsView == "primary") {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable { showMoreMenu = false },
                )
                val popShape = RoundedCornerShape(12.dp)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 50.dp, end = 48.dp)
                        .width(156.dp)
                        .clip(popShape)
                        .background(Color(0xFA222227))
                        .border(1.dp, Color(0x2EFFFFFF), popShape)
                        .padding(vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .subtleSpatialHover()
                            .clickable(onClick = ::openRoleRoutingView)
                            .padding(horizontal = 13.dp, vertical = 9.5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "模型选择",
                            style = PicoTheme.typography.bodySmall.copy(fontSize = 12.8.sp, fontWeight = FontWeight.Medium),
                            color = AppColors.textPrimary,
                        )
                        Text("→", style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp), color = AppColors.textMuted)
                    }
                    EditorialHairline()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .subtleSpatialHover()
                            .clickable(onClick = ::openFeesView)
                            .padding(horizontal = 13.dp, vertical = 9.5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "交易费率",
                            style = PicoTheme.typography.bodySmall.copy(fontSize = 12.8.sp, fontWeight = FontWeight.Medium),
                            color = AppColors.textPrimary,
                        )
                        Text("→", style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp), color = AppColors.textMuted)
                    }
                    EditorialHairline()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .subtleSpatialHover()
                            .clickable { openDebateStyleView(origin = "primary") }
                            .padding(horizontal = 13.dp, vertical = 9.5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "推演样式",
                            style = PicoTheme.typography.bodySmall.copy(fontSize = 12.8.sp, fontWeight = FontWeight.Medium),
                            color = AppColors.textPrimary,
                        )
                        Text("→", style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp), color = AppColors.textMuted)
                    }
                }
            }
        }
    }

    if (standaloneCardOnly) {
        modalCardContent()
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.bgModalBackdrop)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            modalCardContent()
        }
    }
}

private data class XrDebateCardStyleOption(
    val layoutId: Int,
    val codeTag: String,
    val title: String,
    val subtitle: String,
    val isDefault: Boolean = false,
)

@Composable
private fun XrDebateCardStyleSelectorView(
    selectedLayout: Int,
    onSelectLayout: (Int) -> Unit,
) {
    val morandiAccent = marketScreenAccentColor(0)
    val options = remember {
        listOf(
            XrDebateCardStyleOption(
                layoutId = 0,
                codeTag = "L1",
                title = "经典全景",
                subtitle = "顶部名称代码与现价涨跌并排，下方通透平滑周走势曲线",
                isDefault = true,
            ),
            XrDebateCardStyleOption(
                layoutId = 1,
                codeTag = "L2",
                title = "极简横条",
                subtitle = "左名码 · 中间悬浮微曲线 · 右现价与涨跌胶囊，纤薄轻盈",
            ),
            XrDebateCardStyleOption(
                layoutId = 2,
                codeTag = "L3",
                title = "海报方卡",
                subtitle = "大字报等宽现价醒目呈现，底部满出血波浪渐变曲线",
            ),
        )
    }

    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "选择推演空间中自选股票悬浮卡片的显示布局，点击即刻生效。",
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.8.sp),
            color = AppColors.textMuted,
        )

        options.forEach { opt ->
            val isSelected = selectedLayout.coerceIn(0, 2) == opt.layoutId
            val cardShape = RoundedCornerShape(13.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(if (isSelected) Color(0x1F8CA896) else Color(0x0DFFFFFF))
                    .border(
                        width = if (isSelected) 1.25.dp else 1.dp,
                        color = if (isSelected) morandiAccent.copy(alpha = 0.80f) else AppColors.borderSubtle,
                        shape = cardShape,
                    )
                    .subtleSpatialHover()
                    .clickable { onSelectLayout(opt.layoutId) }
                    .padding(horizontal = 13.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 左侧微型卡片骨架缩略图
                XrDebateStyleMiniPreview(
                    layoutId = opt.layoutId,
                    highlighted = isSelected,
                    accentColor = morandiAccent,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = opt.title,
                            style = PicoTheme.typography.titleSmall.copy(
                                fontSize = 13.8.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AppColors.textPrimary,
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0x1AFFFFFF))
                                .padding(horizontal = 5.5.dp, vertical = 1.5.dp),
                        ) {
                            Text(
                                text = opt.codeTag,
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = AppColors.textSecondary,
                            )
                        }
                        if (opt.isDefault) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0x1F8CA896))
                                    .border(0.8.dp, morandiAccent.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 5.5.dp, vertical = 1.5.dp),
                            ) {
                                Text(
                                    text = "默认",
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 9.8.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = Color(0xFFC5E3D0),
                                )
                            }
                        }
                    }
                    Text(
                        text = opt.subtitle,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.4.sp),
                        color = if (isSelected) AppColors.textSecondary else AppColors.textMuted,
                    )
                }

                // 右侧选中态圆点指示器
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) morandiAccent else Color.Transparent)
                        .border(
                            1.2.dp,
                            if (isSelected) morandiAccent else Color(0x38FFFFFF),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Text(
                            text = "✓",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = Color(0xFF131614),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun XrDebateStyleMiniPreview(
    layoutId: Int,
    highlighted: Boolean,
    accentColor: Color,
) {
    val frameShape = RoundedCornerShape(9.dp)
    val curveColor = if (highlighted) Color(0xFFFF6B74) else Color(0xB8FF6B74)
    val barColorPrimary = if (highlighted) Color(0xD9FFFFFF) else Color(0x8CFFFFFF)
    val barColorMuted = if (highlighted) Color(0x66FFFFFF) else Color(0x3DFFFFFF)

    Box(
        modifier = Modifier
            .size(width = 58.dp, height = 40.dp)
            .clip(frameShape)
            .background(Color(0x80131316))
            .border(
                1.dp,
                if (highlighted) accentColor.copy(alpha = 0.60f) else Color(0x28FFFFFF),
                frameShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            when (layoutId) {
                1 -> {
                    // L2 极简横条：上下留白纤薄横卡，左名码 + 中微曲线 + 右现价胶囊
                    val topY = h * 0.22f
                    val barH = h * 0.56f
                    drawRoundRect(
                        color = Color(0x18FFFFFF),
                        topLeft = Offset(w * 0.06f, topY),
                        size = Size(w * 0.88f, barH),
                        cornerRadius = CornerRadius(6f, 6f),
                    )
                    drawRoundRect(
                        color = barColorPrimary,
                        topLeft = Offset(w * 0.12f, h * 0.36f),
                        size = Size(w * 0.20f, 3.2f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    drawRoundRect(
                        color = barColorMuted,
                        topLeft = Offset(w * 0.12f, h * 0.54f),
                        size = Size(w * 0.14f, 2.4f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    val p = Path().apply {
                        moveTo(w * 0.38f, h * 0.58f)
                        cubicTo(w * 0.45f, h * 0.62f, w * 0.51f, h * 0.36f, w * 0.61f, h * 0.40f)
                    }
                    drawPath(p, color = curveColor, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
                    drawRoundRect(
                        color = curveColor.copy(alpha = 0.38f),
                        topLeft = Offset(w * 0.68f, h * 0.42f),
                        size = Size(w * 0.20f, h * 0.18f),
                        cornerRadius = CornerRadius(4f, 4f),
                    )
                }

                2 -> {
                    // L3 海报方卡：居中紧凑方卡，上方大字报价格条 + 底部满出血波浪
                    val leftX = w * 0.16f
                    val boxW = w * 0.68f
                    drawRoundRect(
                        color = Color(0x18FFFFFF),
                        topLeft = Offset(leftX, h * 0.08f),
                        size = Size(boxW, h * 0.84f),
                        cornerRadius = CornerRadius(7f, 7f),
                    )
                    drawRoundRect(
                        color = barColorMuted,
                        topLeft = Offset(leftX + boxW * 0.14f, h * 0.20f),
                        size = Size(boxW * 0.36f, 2.5f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    drawRoundRect(
                        color = barColorPrimary,
                        topLeft = Offset(leftX + boxW * 0.14f, h * 0.36f),
                        size = Size(boxW * 0.54f, 4.6f),
                        cornerRadius = CornerRadius(2.5f, 2.5f),
                    )
                    val p = Path().apply {
                        moveTo(leftX + 2f, h * 0.78f)
                        cubicTo(leftX + boxW * 0.34f, h * 0.82f, leftX + boxW * 0.62f, h * 0.56f, leftX + boxW - 2f, h * 0.60f)
                    }
                    drawPath(p, color = curveColor, style = Stroke(width = 2.3f, cap = StrokeCap.Round))
                }

                else -> {
                    // L1 经典全景：顶部左右双栏抬头 + 下方通透平滑曲线
                    drawRoundRect(
                        color = barColorPrimary,
                        topLeft = Offset(w * 0.13f, h * 0.20f),
                        size = Size(w * 0.28f, 3.4f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    drawRoundRect(
                        color = barColorMuted,
                        topLeft = Offset(w * 0.13f, h * 0.33f),
                        size = Size(w * 0.18f, 2.4f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    drawRoundRect(
                        color = curveColor.copy(alpha = 0.45f),
                        topLeft = Offset(w * 0.64f, h * 0.21f),
                        size = Size(w * 0.23f, 5.2f),
                        cornerRadius = CornerRadius(3f, 3f),
                    )
                    val p = Path().apply {
                        moveTo(w * 0.13f, h * 0.76f)
                        cubicTo(w * 0.36f, h * 0.82f, w * 0.58f, h * 0.48f, w * 0.87f, h * 0.54f)
                    }
                    drawPath(p, color = curveColor, style = Stroke(width = 2.4f, cap = StrokeCap.Round))
                }
            }
        }
    }
}

@Composable
private fun XrDarkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholderText: String = "",
    isPassword: Boolean = false,
    singleLine: Boolean = false,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = singleLine,
        cornerRadius = 10.dp,
        textStyle = PicoTheme.typography.bodySmall.copy(
            fontSize = 13.sp,
            color = AppColors.textPrimary,
        ),
        colors = TextFieldDefaults.textFieldColors(
            backgroundColor = AppColors.bgInput,
            focusedColor = Color(0xFF28282F),
            textColor = AppColors.textPrimary,
            placeholderColor = AppColors.textMuted,
            errorColor = AppColors.bullRed,
        ),
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        placeholder = if (placeholderText.isNotEmpty()) {
            {
                Text(
                    text = placeholderText,
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 12.2.sp),
                    color = AppColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else null,
    )
}

@Composable
private fun XrSettingsVerifyErrorBox(errorText: String) {
    val errShape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(errShape)
            .background(Color(0x22E25352))
            .border(1.dp, AppColors.bullRedBorder, errShape)
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "连接验证失败",
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = AppColors.bullRed,
        )
        Text(
            text = errorText,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
            color = AppColors.textPrimary,
        )
    }
}

@Composable
private fun XrRoleModelDropdownField(
    label: String,
    options: List<LlmProviderSpec>,
    selectedId: String,
    expanded: Boolean,
    formatOption: (LlmProviderSpec) -> String,
    onToggleExpand: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val selectedSpec = options.firstOrNull { it.id == selectedId } ?: options.first()
    val fieldShape = RoundedCornerShape(10.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = AppColors.textSecondary,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(fieldShape)
                .background(AppColors.bgInput)
                .border(1.dp, if (expanded) Color(0x47FFFFFF) else AppColors.borderSubtle, fieldShape)
                .subtleSpatialHover()
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 12.dp, vertical = 10.5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                XrProviderBrandIcon(providerId = selectedSpec.id, size = 15.dp)
                Text(
                    text = formatOption(selectedSpec),
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = AppColors.textPrimary,
                )
            }
            Text(
                text = if (expanded) "▴" else "▾",
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                color = AppColors.textMuted,
            )
        }
        if (expanded) {
            val listShape = RoundedCornerShape(10.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(listShape)
                    .background(Color(0xFF202025))
                    .border(1.dp, Color(0x2BFFFFFF), listShape)
                    .padding(vertical = 3.dp),
            ) {
                options.forEachIndexed { idx, sp ->
                    val isSel = sp.id == selectedSpec.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSel) Color(0x18FFFFFF) else Color.Transparent)
                            .clickable { onSelect(sp.id) }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            XrProviderBrandIcon(providerId = sp.id, size = 14.5.dp)
                            Text(
                                text = formatOption(sp),
                                style = PicoTheme.typography.bodySmall.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (isSel) Color.White else AppColors.textSecondary,
                            )
                        }
                        if (isSel) {
                            Text("✓", style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp), color = Color.White)
                        }
                    }
                    if (idx < options.lastIndex) {
                        EditorialHairline()
                    }
                }
            }
        }
    }
}

@Composable
private fun XrBetaGiftIcon(
    size: Dp = 14.dp,
    tint: Color = Color(0xFFF6C467),
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.092f
        // Gift lid
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.13f, h * 0.34f),
            size = Size(w * 0.74f, h * 0.17f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
            style = Stroke(width = sw),
        )
        // Gift body
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.20f, h * 0.51f),
            size = Size(w * 0.60f, h * 0.36f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = Stroke(width = sw),
        )
        // Vertical ribbon
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.34f),
            end = Offset(w * 0.50f, h * 0.87f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        // Twin ribbon bow loops on top
        drawCircle(
            color = tint,
            radius = w * 0.11f,
            center = Offset(w * 0.39f, h * 0.23f),
            style = Stroke(width = sw * 0.92f),
        )
        drawCircle(
            color = tint,
            radius = w * 0.11f,
            center = Offset(w * 0.61f, h * 0.23f),
            style = Stroke(width = sw * 0.92f),
        )
    }
}

@Composable
private fun XrHarnessDebtWarningBanner(
    text: String,
) {
    val shape = RoundedCornerShape(15.dp)
    val cleanProse = remember(text) { text.replace(Regex("^不建议[：:]\\s*"), "") }
    val pillShape = RoundedCornerShape(999.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0x0EE25E5C))
            .drawBehind {
                // Tactile -45° micro-pinstripe diagonal hatch texture
                val step = 9.dp.toPx()
                val diagSpan = size.width + size.height
                var x = -size.height
                while (x <= diagSpan) {
                    drawLine(
                        color = Color(0x0EEE807E),
                        start = Offset(x, size.height),
                        end = Offset(x + size.height, 0f),
                        strokeWidth = 1.dp.toPx(),
                    )
                    x += step
                }
            }
            .border(1.dp, Color(0x3DE87674), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "⊘ ADVISORY",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = Color(0xFFD88D8C),
            )
            Text(
                text = "TIER · 02",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = Color(0xBBD88D8C),
            )
        }

        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("高自主推演", "抗幻觉受限").forEach { tag ->
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(Color(0x56181213))
                        .border(1.dp, Color(0x57EC8684), pillShape)
                        .padding(horizontal = 9.dp, vertical = 2.5.dp),
                ) {
                    Text(
                        text = tag,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.8.sp, fontWeight = FontWeight.Medium),
                        color = Color(0xFFEFB2B1),
                    )
                }
            }
        }

        Text(
            text = "不建议",
            modifier = Modifier.padding(top = 10.dp),
            style = PicoTheme.typography.titleMedium.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = Color(0xFFFCE4E3),
        )

        Text(
            text = cleanProse,
            modifier = Modifier.padding(top = 5.dp),
            style = PicoTheme.typography.bodySmall.copy(
                fontSize = 12.2.sp,
                fontWeight = FontWeight.Normal,
            ),
            color = Color(0xFFE2A7A6),
        )

        Canvas(
            modifier = Modifier
                .padding(top = 11.dp)
                .fillMaxWidth()
                .height(1.dp),
        ) {
            drawLine(
                color = Color(0x38E87A78),
                start = Offset(0f, 0f),
                end = Offset(size.width, 0f),
                strokeWidth = size.height,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
            )
        }
    }
}

@Composable
private fun XrProviderBrandIcon(
    providerId: String,
    size: Dp = 18.dp,
    tint: Color = Color(0xFFE6E6EE),
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val sw = w * 0.085f
        when (providerId) {
            "gemini" -> {
                // 4-point concave Gemini sparkle star
                val p = Path().apply {
                    moveTo(cx, h * 0.08f)
                    cubicTo(cx, cy * 0.92f, w * 0.54f, cy, w * 0.92f, cy)
                    cubicTo(w * 0.54f, cy, cx, h * 0.54f, cx, h * 0.92f)
                    cubicTo(cx, h * 0.54f, cx * 0.92f, cy, w * 0.08f, cy)
                    cubicTo(cx * 0.92f, cy, cx, cy * 0.92f, cx, h * 0.08f)
                    close()
                }
                drawPath(p, color = tint)
            }
            "chatgpt" -> {
                // OpenAI 6-petal interwoven hexagonal knot
                val rOuter = w * 0.24f
                val rOrbit = w * 0.17f
                for (i in 0 until 6) {
                    val ang = Math.toRadians((i * 60.0) - 30.0)
                    val ox = cx + (cos(ang) * rOrbit).toFloat()
                    val oy = cy + (sin(ang) * rOrbit).toFloat()
                    drawCircle(
                        color = tint,
                        radius = rOuter,
                        center = Offset(ox, oy),
                        style = Stroke(width = sw * 0.92f),
                    )
                }
            }
            "claude" -> {
                // Anthropic 12-ray sunburst spark
                val rInner = w * 0.14f
                val rLong = w * 0.42f
                val rShort = w * 0.35f
                for (i in 0 until 12) {
                    val ang = Math.toRadians(i * 30.0)
                    val rEnd = if (i % 2 == 0) rLong else rShort
                    drawLine(
                        color = tint,
                        start = Offset(cx + (cos(ang) * rInner).toFloat(), cy + (sin(ang) * rInner).toFloat()),
                        end = Offset(cx + (cos(ang) * rEnd).toFloat(), cy + (sin(ang) * rEnd).toFloat()),
                        strokeWidth = sw,
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(color = tint, radius = w * 0.085f, center = Offset(cx, cy))
            }
            "deepseek" -> {
                // Whale arc + eye
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.56f)
                    cubicTo(w * 0.14f, h * 0.30f, w * 0.58f, h * 0.22f, w * 0.78f, h * 0.46f)
                    lineTo(w * 0.92f, h * 0.38f)
                    lineTo(w * 0.85f, h * 0.58f)
                    cubicTo(w * 0.82f, h * 0.74f, w * 0.58f, h * 0.78f, w * 0.34f, h * 0.76f)
                    cubicTo(w * 0.20f, h * 0.75f, w * 0.14f, h * 0.66f, w * 0.14f, h * 0.56f)
                    close()
                }
                drawPath(p, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
                drawCircle(color = tint, radius = w * 0.05f, center = Offset(w * 0.35f, h * 0.48f))
            }
            "qwen" -> {
                // Hexagon + inner triangle
                val hex = Path().apply {
                    for (i in 0 until 6) {
                        val a = Math.toRadians(i * 60.0 - 90.0)
                        val px = cx + (cos(a) * w * 0.40f).toFloat()
                        val py = cy + (sin(a) * h * 0.40f).toFloat()
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    close()
                }
                val tri = Path().apply {
                    moveTo(cx, h * 0.27f)
                    lineTo(w * 0.70f, h * 0.62f)
                    lineTo(w * 0.30f, h * 0.62f)
                    close()
                }
                drawPath(hex, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
                drawPath(tri, color = tint, style = Stroke(width = sw * 0.9f, join = StrokeJoin.Round))
            }
            "volcengine" -> {
                // Doubao minimalist rounded face + eyes + smile + sprout
                drawCircle(
                    color = tint,
                    radius = w * 0.35f,
                    center = Offset(cx, h * 0.52f),
                    style = Stroke(width = sw),
                )
                drawCircle(color = tint, radius = w * 0.045f, center = Offset(w * 0.39f, h * 0.47f))
                drawCircle(color = tint, radius = w * 0.045f, center = Offset(w * 0.61f, h * 0.47f))
                drawArc(
                    color = tint,
                    startAngle = 25f,
                    sweepAngle = 130f,
                    useCenter = false,
                    topLeft = Offset(w * 0.38f, h * 0.46f),
                    size = Size(w * 0.24f, h * 0.20f),
                    style = Stroke(width = sw * 0.9f, cap = StrokeCap.Round),
                )
                drawLine(
                    color = tint,
                    start = Offset(cx, h * 0.17f),
                    end = Offset(w * 0.63f, h * 0.10f),
                    strokeWidth = sw * 0.9f,
                    cap = StrokeCap.Round,
                )
            }
            "kimi" -> {
                // Crescent arc + orbit dot
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 250f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                )
                drawCircle(color = tint, radius = w * 0.065f, center = Offset(w * 0.73f, h * 0.28f))
            }
            else -> {
                // GLM rounded square + Z glyph
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                    style = Stroke(width = sw),
                )
                val z = Path().apply {
                    moveTo(w * 0.35f, h * 0.36f)
                    lineTo(w * 0.65f, h * 0.36f)
                    lineTo(w * 0.35f, h * 0.64f)
                    lineTo(w * 0.65f, h * 0.64f)
                }
                drawPath(z, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
private fun XrProviderOptionCard(
    spec: LlmProviderSpec,
    roleBadgeLabel: String?,
    roleDotColor: Color?,
    isActive: Boolean,
    showBottomDivider: Boolean = true,
    onClick: () -> Unit,
) {
    val isStressRole = roleBadgeLabel == "压测官"
    val hasRoleHighlight = isActive || isStressRole
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .subtleSpatialHover()
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                XrProviderBrandIcon(
                    providerId = spec.id,
                    size = 18.dp,
                    tint = if (hasRoleHighlight) Color.White else Color(0xFFD8D8E2),
                )
                Text(
                    text = spec.name,
                    style = PicoTheme.typography.titleSmall.copy(
                        fontSize = 15.5.sp,
                        fontWeight = if (hasRoleHighlight) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = if (hasRoleHighlight) Color.White else Color(0xFFEDEDF3),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!roleBadgeLabel.isNullOrBlank()) {
                    val pillShape = RoundedCornerShape(999.dp)
                    val borderCol = when {
                        isActive -> Color(0x47FFFFFF)
                        isStressRole -> Color(0x66F5C469)
                        else -> Color(0x21FFFFFF)
                    }
                    val bgCol = when {
                        isActive -> Color(0x0EFFFFFF)
                        isStressRole -> Color(0x16F5C469)
                        else -> Color.Transparent
                    }
                    val txtCol = when {
                        isActive -> Color(0xFFF4F4F8)
                        isStressRole -> Color(0xFFFAE3B4)
                        else -> Color(0xFF9E9EAA)
                    }
                    Row(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(bgCol)
                            .border(1.dp, borderCol, pillShape)
                            .padding(horizontal = 9.dp, vertical = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (roleDotColor != null) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(roleDotColor),
                            )
                        }
                        Text(
                            text = roleBadgeLabel,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = txtCol,
                        )
                    }
                }
                Text(
                    text = "→",
                    style = PicoTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = Color(0xFF7A7A86),
                )
            }
        }
        if (showBottomDivider) {
            EditorialHairline()
        }
    }
}

@Composable
private fun XrPresetModelChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) Color(0x22FFFFFF) else Color(0x0DFFFFFF))
            .border(1.dp, if (selected) Color(0x45FFFFFF) else AppColors.borderSubtle, shape)
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                fontFamily = FontFamily.Monospace,
            ),
            color = if (selected) AppColors.textPrimary else AppColors.textSecondary,
        )
    }
}

/**
 * Ported from `#modal-quick-trade` (`index.html` lines 730-775 & `styles.css` lines 1945-1986):
 * `.trade-type-tabs` (`买入` crimson soft / `卖出` emerald soft / `期初`) + board-aware lot steppers.
 */
@Composable
private fun QuickTradeStepperOverlay(
    symbol: String,
    stockName: String,
    minLot: Int,
    currentPrice: Double,
    sellableShares: Double,
    onClose: () -> Unit,
) {
    val tradeTypes = listOf("BUY" to "买入", "SELL" to "卖出", "INIT" to "期初")
    var typeIdx by remember { mutableIntStateOf(0) }
    var shares by remember { mutableIntStateOf(minLot) }
    var priceText by remember { mutableStateOf(if (currentPrice > 0) String.format(Locale.US, "%.2f", currentPrice) else "10.00") }

    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .width(500.dp)
            .clip(shape)
            .background(AppColors.bgModal)
            .border(1.dp, AppColors.borderStrong, shape)
            .clickable(enabled = false) {},
    ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "⚡ 极速记一笔 · $stockName ($symbol)",
                    style = PicoTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    color = AppColors.textPrimary,
                )
                IconSquareBtn(glyph = "✕", size = 28.dp, onClick = onClose)
            }
            EditorialHairline()

            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // `.trade-type-tabs`
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tradeTypes.forEachIndexed { idx, (code, lbl) ->
                        val active = typeIdx == idx
                        val tabShape = RoundedCornerShape(8.dp)
                        val bg = when {
                            active && code == "BUY" -> AppColors.bullRedSoft
                            active && code == "SELL" -> AppColors.bearGreenSoft
                            active -> AppColors.bgCardActive
                            else -> AppColors.bgInput
                        }
                        val bd = when {
                            active && code == "BUY" -> AppColors.bullRedBorder
                            active && code == "SELL" -> AppColors.bearGreenBorder
                            active -> AppColors.borderStrong
                            else -> AppColors.borderSubtle
                        }
                        val fg = when {
                            active && code == "BUY" -> AppColors.bullRed
                            active && code == "SELL" -> AppColors.bearGreen
                            active -> AppColors.textPrimary
                            else -> AppColors.textSecondary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(tabShape)
                                .background(bg)
                                .border(1.dp, bd, tabShape)
                                .subtleSpatialHover()
                                .clickable { typeIdx = idx }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = lbl,
                                style = PicoTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                color = fg,
                            )
                        }
                    }
                }

                Text(
                    text = "成交股数（最小单位 $minLot 股 · 当前 T+1 可卖 ${sellableShares.toInt()} 股）",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                    color = AppColors.textSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SleekPillButton(
                        label = "-$minLot",
                        small = true,
                        modifier = Modifier.height(40.dp),
                        onClick = { shares = (shares - minLot).coerceAtLeast(minLot) },
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AppColors.bgInput)
                            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$shares 股",
                            style = PicoTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                    }
                    SleekPillButton(label = "+$minLot", small = true, modifier = Modifier.height(40.dp), onClick = { shares += minLot })
                    SleekPillButton(label = "+${minLot * 5}", small = true, modifier = Modifier.height(40.dp), onClick = { shares += minLot * 5 })
                    if (tradeTypes[typeIdx].first == "SELL" && sellableShares >= minLot) {
                        SleekPillButton(
                            label = "全卖",
                            small = true,
                            variant = PillVariant.Ghost,
                            modifier = Modifier.height(40.dp),
                            onClick = { shares = sellableShares.toInt() },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "成交价格",
                        style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = AppColors.textSecondary,
                    )
                    SleekPillButton(
                        label = "-0.10",
                        small = true,
                        modifier = Modifier.height(44.dp),
                        onClick = {
                            val p = priceText.toDoubleOrNull() ?: currentPrice
                            priceText = String.format(Locale.US, "%.2f", (p - 0.10).coerceAtLeast(0.01))
                        },
                    )
                    XrDarkTextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        placeholderText = "输入成交价格",
                    )
                    SleekPillButton(
                        label = "+0.10",
                        small = true,
                        modifier = Modifier.height(44.dp),
                        onClick = {
                            val p = priceText.toDoubleOrNull() ?: currentPrice
                            priceText = String.format(Locale.US, "%.2f", p + 0.10)
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    SleekPillButton(label = "取消", small = true, variant = PillVariant.Ghost, onClick = onClose)
                    SleekPillButton(
                        label = "确认记入台账",
                        small = true,
                        variant = PillVariant.Primary,
                        onClick = {
                            val p = priceText.toDoubleOrNull() ?: currentPrice
                            WorkbenchStore.recordTrade(
                                symbol = symbol,
                                tradeType = tradeTypes[typeIdx].first,
                                shares = shares.toDouble(),
                                price = p,
                            )
                        },
                    )
                }
            }
        }
}
