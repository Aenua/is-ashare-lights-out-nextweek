package com.aenua.lightsout.xr.ui.stage

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aenua.lightsout.xr.model.CorridorOverlay
import com.aenua.lightsout.xr.model.DebateRunSnap
import com.aenua.lightsout.xr.model.QuoteSnap
import com.aenua.lightsout.xr.model.StockMarketPanel
import com.aenua.lightsout.xr.model.T1PositionSnap
import com.aenua.lightsout.xr.model.VersionMeta
import com.aenua.lightsout.xr.model.WatchlistItem
import com.aenua.lightsout.xr.model.WeeklyTrendSnap
import com.aenua.lightsout.xr.state.CockpitSpatialAnchorBridge
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.SpatialDarkTopTabBar
import com.aenua.lightsout.xr.ui.components.SpatialTopTab
import com.aenua.lightsout.xr.ui.components.marketScreenAccentColor
import com.aenua.lightsout.xr.ui.components.subtleSpatialHover
import com.aenua.lightsout.xr.ui.windows.CloudAndByokSettingsOverlay
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.AttachmentPanelStyle
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalAudioEffectPlayer
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.MaterialHighlight
import com.pico.spatial.ui.platform.SpatialSoundEffect
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val PERM_HAND_TRACKING = "com.picovr.permission.HAND_TRACKING"
private const val MAX_WATCHLIST_SLOTS = 99
private const val FRONT_ZONE_MAX_CARDS = 20
private const val MAX_NEAR_CARD_SLOTS = 14

private val STOCK_PANEL_ENVELOPE_WIDTH = 280.dp
private val STOCK_PANEL_ENVELOPE_HEIGHT = 180.dp
private val REPORT_PANEL_WIDTH = 1080.dp
private val REPORT_PANEL_HEIGHT = 660.dp
private val STAGE_EASE_OUT = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

/**
 * 4 套自选股空间卡片布局的基础逻辑宽高 (dp)：
 * - 0 (`L1 经典全景`): 268 × 148 dp（顶部双列金融抬头 + 下方通透平滑周曲线）
 * - 1 (`L2 极简横条`): 264 × 96 dp（左名码 · 中悬浮微曲线 · 右现价与涨跌胶囊，纤薄轻盈）
 * - 2 (`L3 海报方卡`): 216 × 168 dp（visionOS 小组件风大字报现价 + 底部满出血弧波曲线）
 * - 3 (`L4 投研精巧`): 260 × 136 dp（细分割线专业表头 + 走廊区间底纹与高低微刻度）
 */
private fun watchlistCardBaseDimensionsDp(layout: Int): Pair<Float, Float> = when (layout) {
    1 -> 264f to 96f
    2 -> 216f to 168f
    3 -> 260f to 136f
    else -> 268f to 148f
}

private data class FullRingCapacityStats(
    val colsPerRow: Int,
    val fullThreeRowCards: Int,
    val radiusMeters: Float,
    val stepDeg: Float,
)

private fun computeFullRingStats(
    layoutCfg: DebateStageLayoutConfig,
    dpM: Float,
    anchorDistMeters: Float,
): FullRingCapacityStats {
    val (baseW, _) = watchlistCardBaseDimensionsDp(layoutCfg.watchlistCardLayout)
    val cardScale = layoutCfg.watchlistCardScale.coerceIn(0.55f, 1.60f)
    val colPitchMeters = (baseW * cardScale + layoutCfg.watchlistColGapDp) * dpM
    val baseRadiusMeters = (anchorDistMeters - layoutCfg.watchlistOffsetZCm * 0.01f).coerceIn(0.95f, 3.60f)
    val stepDeg = Math.toDegrees(
        2.0 * atan((colPitchMeters / (2f * baseRadiusMeters)).toDouble())
    ).toFloat().coerceAtLeast(2.5f)
    val colsPerRow = floor(360.0 / stepDeg.toDouble()).toInt().coerceAtLeast(3)
    val totalCards = (colsPerRow * 3).coerceIn(9, MAX_WATCHLIST_SLOTS)
    return FullRingCapacityStats(
        colsPerRow = colsPerRow,
        fullThreeRowCards = totalCards,
        radiusMeters = baseRadiusMeters,
        stepDeg = stepDeg,
    )
}

@Immutable
private data class WatchlistLayoutCacheKey(
    val totalStocks: Int,
    val cardLayout: Int,
    val frontMaxCols: Int,
    val cardScaleMilli: Int,
    val colGapHalfDp: Int,
    val rowGapHalfDp: Int,
    val offsetYHalfDp: Int,
    val offsetZMm: Int,
    val topYHalfDp: Int,
    val dpMicroM: Int,
    val anchorDistMm: Int,
)

private class WatchlistSlotTargetPose(
    val baseRadiusMeters: Float,
    val localY: Float,
    val angleDeg: Float,
    val angleRadSin: Float,
    val angleRadCos: Float,
)

@Immutable
private data class DisplayWatchlistSlot(
    val slotKey: String,
    val targetRealSymbol: String,
    val item: WatchlistItem,
    val chart: WeeklyCardChartData?,
)

@Immutable
private sealed class NearDebateCardItem(val stableKey: String) {
    data class Launch(
        val symbol: String,
        val isRunning: Boolean,
    ) : NearDebateCardItem("launch_$symbol")

    data class Running(
        val run: DebateRunSnap,
        val doneTone: String?,
    ) : NearDebateCardItem("run_${run.symbol}_${run.id}")

    data class Failed(
        val run: DebateRunSnap,
    ) : NearDebateCardItem("failed_${run.id}")

    data class History(
        val symbol: String,
        val ver: VersionMeta,
        val isDemoPreview: Boolean,
    ) : NearDebateCardItem("hist_${symbol}_${ver.id}")
}

@Immutable
private data class WeeklyCardChartData(
    val points: List<Float>,
    val dayBreaks: List<Int>,
    val preClose: Float?,
    val isTrueWeeklySeries: Boolean = true,
)

private class FullSpaceDebateSceneHolder {
    var sceneRoot: Entity? = null
    var galleryRoot: Entity? = null
    var cardsRingRoot: Entity? = null
    var nearDeckRoot: Entity? = null

    // 1. 原位置锁定的顶部 [ 自选 | 推演 ] 导航栏（与外部 Shared Space CenterMarketScreen 坐标 1:1 对齐，绝不跳动）
    var topHudEntity: Entity? = null
    var topHudAttached: Boolean = false
    var topBarYMeters: Float = 0.335f

    // 右侧独立设置按钮（⚙，与自选看板同款，独立实体绝不挤压居中导航栏）
    var utilityHudEntity: Entity? = null
    var utilityHudAttached: Boolean = false

    // Full Space 空间设置弹窗面板（与自选看板 1:1 共用最新桌面端设置）
    var settingsModalEntity: Entity? = null
    var settingsModalAttached: Boolean = false
    var showSettingsModalFlag: Boolean = false
    @Volatile
    var tapOutlineVisibleUntilMs: Long = 0L

    fun triggerTapOutlinePreview(durationMs: Long = 3500L) {
        tapOutlineVisibleUntilMs = System.currentTimeMillis() + durationMs
    }

    var nearHeaderEntity: Entity? = null
    var nearHeaderAttached: Boolean = false

    var reportEntity: Entity? = null
    var reportAttached: Boolean = false

    val watchlistSlotWrappers = Array(MAX_WATCHLIST_SLOTS) { Entity() }
    val watchlistSlotPanelAttached = BooleanArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotInScene = BooleanArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotCurAngleDeg = FloatArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotCurRadius = FloatArray(MAX_WATCHLIST_SLOTS) { CockpitSpatialAnchorBridge.FALLBACK_GALLERY_DISTANCE_METERS }
    val watchlistSlotCurY = FloatArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotPosInit = BooleanArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotScale = FloatArray(MAX_WATCHLIST_SLOTS) { 1f }
    val watchlistSlotDragOffset = Array(MAX_WATCHLIST_SLOTS) { Vector3.ZERO }

    // 性能：记录每张卡片最近一次实际写入引擎的变换，卡片静止到位后不再每帧重复写入
    val watchlistSlotAppliedX = FloatArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotAppliedY = FloatArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotAppliedZ = FloatArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotAppliedAngle = FloatArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotAppliedPitch = FloatArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotAppliedScale = FloatArray(MAX_WATCHLIST_SLOTS)
    val watchlistSlotNeedsApply = BooleanArray(MAX_WATCHLIST_SLOTS) { true }

    // 低耗动效：入场波浪（从正前方向两侧依次浮现）与点选轻弹，均为一次性，到位后零开销
    val watchlistSlotRevealAtSec = FloatArray(MAX_WATCHLIST_SLOTS)
    var lastPopSlotKey: String? = null
    var allocatedWatchlistSlotsCount: Int = 9
    var cachedWatchlistLayoutKey: WatchlistLayoutCacheKey? = null
    var cachedWatchlistPoses: Array<WatchlistSlotTargetPose> = emptyArray()

    val cardSlotWrappers = Array(MAX_NEAR_CARD_SLOTS) { Entity() }
    val cardSlotPanelAttached = BooleanArray(MAX_NEAR_CARD_SLOTS)
    val cardSlotInScene = BooleanArray(MAX_NEAR_CARD_SLOTS)
    val cardSlotAlphaStates = Array(MAX_NEAR_CARD_SLOTS) { mutableFloatStateOf(1f) }

    // 全局暗场 VST 柔和压暗穹顶（默认 82% 深暗，无碰撞体，绝不拦截任何射线/手势）
    var vstDimDomeEntity: ModelEntity? = null
    var vstDimDomeMat: UnlitMaterial? = null
    var vstDimDomeAttached: Boolean = false
    var targetVstDimOpacity: Float = 0.82f
    var currentVstDimOpacity: Float = 0f

    // A. 近场「挥手翻页」感应包围盒 3D 线框（默认 52×28×12cm，仅在调节挥手/位置参数时短暂浮现 3.5 秒）
    var hotzoneWireRoot: Entity? = null
    var hotzoneWireEdges: Array<ModelEntity>? = null
    var hotzoneWireMat: UnlitMaterial? = null
    var hotzoneWireAttached: Boolean = false
    @Volatile
    var boxOutlineVisibleUntilMs: Long = 0L

    fun triggerBoxOutlinePreview(durationMs: Long = 3500L) {
        boxOutlineVisibleUntilMs = System.currentTimeMillis() + durationMs
    }

    // B. 中心焦点卡「食指下压触发」持久 3D 包围盒线框 + 3D 食指尖追踪光点 + 下压目标触发横线
    var tapWireRoot: Entity? = null
    var tapWireEdges: Array<ModelEntity>? = null
    var tapWireMat: UnlitMaterial? = null
    var tapWireAttached: Boolean = false

    var tapFingerDotEntity: ModelEntity? = null
    var tapFingerDotMat: UnlitMaterial? = null
    var tapFingerDotAttached: Boolean = false

    var tapTargetBarEntity: ModelEntity? = null
    var tapTargetBarMat: UnlitMaterial? = null
    var tapTargetBarAttached: Boolean = false

    // 90Hz 追踪快照（避免触发 Compose 高频重组）
    @Volatile
    var latestHmdData: HMDTrackingData? = null
    @Volatile
    var latestHandData: HandTrackingData? = null
    @Volatile
    var latestControllerAction: ControllerActionData? = null

    var hasValidHmd: Boolean = false
    var lastEyeScenePos: Vector3 = Vector3(0f, 1.35f, 0f)
    var lastEyeSceneRot: Quat = Quat.identity()
    var lastEyeWorldPos: Vector3 = Vector3(0f, 1.35f, 0f)
    var lastEyeWorldRot: Quat = Quat.identity()
    var lastHmdYawDeg: Float = 0f
    var lastGazeForwardY: Float = 0f

    var galleryAnchored: Boolean = false
    var exactWindowLocked: Boolean = false
    var pendingDirectCandidate: CockpitSpatialAnchorBridge.StageWindowCalibration? = null
    var directLockAttempts: Int = 0
    var lastDirectLockTryMs: Long = 0L
    var userRecenteredManually: Boolean = false
    var galleryOriginPos: Vector3 = Vector3(
        0f,
        1.35f - 0.18f,
        -CockpitSpatialAnchorBridge.FALLBACK_GALLERY_DISTANCE_METERS,
    )
    var galleryRot: Quat = Quat.identity()
    var galleryYawDeg: Float = 0f
    var userDistanceToGalleryMeters: Float = CockpitSpatialAnchorBridge.FALLBACK_GALLERY_DISTANCE_METERS
    var stageLocalDpMeters: Float = 0.000727f
    var windowDpMetersInStage: Float = CockpitSpatialAnchorBridge.dpMetersForGalleryDistance()

    var deckTargetPos: Vector3 = Vector3(0f, 1.02f, -0.382f)
    var deckCurrentPos: Vector3 = Vector3(0f, 1.02f, -0.382f)
    var deckTargetYawDeg: Float = 0f
    var deckCurrentYawDeg: Float = 0f
    var deckRevealProgress: Float = 0f
    var lastAppliedBaseDist: Float = AirFlickTuningDefaults.DECK_BASE_DISTANCE_METERS
    var lastAppliedBelowEye: Float = AirFlickTuningDefaults.DECK_BELOW_EYE_METERS

    var stockBaseScale: Float = 1f
    var nearCardBaseScale: Float = 0.90f
    var reportBaseScale: Float = 0.84f
    var activeCardCount: Int = 0
    var activeWatchlistSlotKeys: List<String> = emptyList()
    var selectedSlotKey: String? = null
    var selectedSymbol: String? = null
    var hasReportOpen: Boolean = false
    var elapsedSec: Float = 0f
    var lastFrameNs: Long = 0L

    val airFlickEngine = OpenHandAirFlickEngine()
    val downPressEngine = IndexFingerDownPressEngine()

    val focusedSlotIndexState = mutableIntStateOf(0)
    val handInHotzoneState = mutableStateOf(false)

    // 低频量化同步的点击包围盒 UI 遥测状态（仅在毫米档位或布尔跳变时更新）
    val tapFingerInBoxState = mutableStateOf(false)
    val tapTriggerFlashState = mutableStateOf(false)
    val tapDownTravelMmState = mutableIntStateOf(0)
    val tapTriggerCountState = mutableIntStateOf(0)
    val tapLastTriggerTravelMmState = mutableIntStateOf(0)

    // 低频量化同步的实机世界尺度，供卡片精调台实时计算「当前尺寸满一圈张数」
    val liveDpMicroMState = mutableIntStateOf(1430)
    val liveAnchorDistMmState = mutableIntStateOf(1750)

    var stockDragDispatcher: ((Entity?, Offset3D) -> Unit)? = null
    var updateSub: Cancellable? = null

    fun findWatchlistSlotOwning(hit: Entity?): Int? {
        var cur = hit
        while (cur != null) {
            for (i in 0 until MAX_WATCHLIST_SLOTS) {
                if (watchlistSlotInScene[i] && watchlistSlotWrappers[i].id == cur.id) return i
            }
            cur = cur.getParent()
        }
        return null
    }

    fun areAllExpectedPanelsAttached(): Boolean {
        if (galleryRoot == null || cardsRingRoot == null) return false
        if (!topHudAttached || !utilityHudAttached) return false
        if (settingsModalEntity == null || nearHeaderEntity == null || reportEntity == null) return false
        val expectedWlSlots = allocatedWatchlistSlotsCount.coerceIn(0, MAX_WATCHLIST_SLOTS)
        for (i in 0 until expectedWlSlots) {
            if (!watchlistSlotPanelAttached[i]) return false
        }
        for (i in 0 until MAX_NEAR_CARD_SLOTS) {
            if (!cardSlotPanelAttached[i]) return false
        }
        return true
    }

    fun updateUserDistanceToGallery(eyePos: Vector3, galleryCenter: Vector3) {
        val horizDist = hypot(eyePos.x - galleryCenter.x, eyePos.z - galleryCenter.z)
        if (horizDist in 0.75f..3.80f) {
            userDistanceToGalleryMeters = horizDist.coerceIn(1.15f, 2.85f)
        }
    }

    fun recenterToCurrentGaze() {
        val cal = CockpitSpatialAnchorBridge.resolveFallbackWindowFromGaze(
            stageEyePos = lastEyeScenePos,
            stageHmdYawDeg = lastHmdYawDeg,
            stageGazeForwardY = lastGazeForwardY,
            fallbackStageDpMeters = stageLocalDpMeters,
        )
        galleryOriginPos = cal.windowCenterInStage
        galleryYawDeg = cal.windowHorizontalYawDeg
        galleryRot = cal.windowRotInStage
        windowDpMetersInStage = cal.dpMetersInStage
        updateUserDistanceToGallery(lastEyeScenePos, cal.windowCenterInStage)
        userRecenteredManually = true
        exactWindowLocked = true
        galleryAnchored = true
        for (i in 0 until MAX_WATCHLIST_SLOTS) {
            watchlistSlotDragOffset[i] = Vector3.ZERO
        }
        if (selectedSymbol != null) {
            updateNearDeckAnchorCentered(snapImmediately = false)
        }
    }

    /**
     * 推演卡片空间位置默认严格与舞台中轴线居中对齐（在正前方视野内点选左右任意自选股时绝不偏斜；
     * 若在 >20 张环绕模式下用户转身超过 ±58° 点选侧后方环绕卡片，则自动在用户当前正前方居中展开）。
     */
    fun updateNearDeckAnchorCentered(snapImmediately: Boolean) {
        val eye = if (hasValidHmd) lastEyeScenePos else Vector3(0f, 1.35f, 0f)
        val facingFrontSector = galleryAnchored &&
            abs(shortestAngleDeltaDeg(galleryYawDeg, lastHmdYawDeg)) <= 58f
        val centerYaw = if (facingFrontSector) galleryYawDeg else lastHmdYawDeg
        val yawRad = Math.toRadians(centerYaw.toDouble())
        val fwdX = (-sin(yawRad)).toFloat()
        val fwdZ = (-cos(yawRad)).toFloat()
        val rightX = cos(yawRad).toFloat()
        val rightZ = (-sin(yawRad)).toFloat()

        // 正前方扇区内沿舞台中轴横向对齐至画廊正中（限幅 ±22cm）；侧后方环绕点选时直接在用户胸前正中展开
        val lateralToStageCenter = if (facingFrontSector && hasValidHmd) {
            val dx = galleryOriginPos.x - eye.x
            val dz = galleryOriginPos.z - eye.z
            (dx * rightX + dz * rightZ).coerceIn(-0.22f, 0.22f)
        } else {
            0f
        }

        val cfg = AirFlickLiveTuning.config
        val baseDist = cfg.deckBaseDistanceMeters
        val belowEye = cfg.deckBelowEyeMeters
        lastAppliedBaseDist = baseDist
        lastAppliedBelowEye = belowEye
        deckTargetPos = Vector3(
            eye.x + fwdX * baseDist + rightX * lateralToStageCenter,
            eye.y + belowEye,
            eye.z + fwdZ * baseDist + rightZ * lateralToStageCenter,
        )
        deckTargetYawDeg = centerYaw
        if (snapImmediately) {
            deckCurrentPos = deckTargetPos
            deckCurrentYawDeg = deckTargetYawDeg
        }
    }

    fun disposeAll() {
        updateSub?.cancel()
        updateSub = null
        stockDragDispatcher = null
        for (i in 0 until MAX_WATCHLIST_SLOTS) {
            watchlistSlotPanelAttached[i] = false
            watchlistSlotInScene[i] = false
            watchlistSlotPosInit[i] = false
            watchlistSlotNeedsApply[i] = true
            watchlistSlotDragOffset[i] = Vector3.ZERO
        }
        lastPopSlotKey = null
        topHudEntity = null
        topHudAttached = false
        utilityHudEntity = null
        utilityHudAttached = false
        settingsModalEntity = null
        settingsModalAttached = false
        nearHeaderEntity = null
        nearHeaderAttached = false
        reportEntity = null
        reportAttached = false
        vstDimDomeAttached = false
        vstDimDomeEntity = null
        vstDimDomeMat = null
        hotzoneWireAttached = false
        hotzoneWireRoot = null
        hotzoneWireEdges = null
        hotzoneWireMat = null
        boxOutlineVisibleUntilMs = 0L
        tapOutlineVisibleUntilMs = 0L
        tapWireAttached = false
        tapWireRoot = null
        tapWireEdges = null
        tapWireMat = null
        tapFingerDotAttached = false
        tapFingerDotEntity = null
        tapFingerDotMat = null
        tapTargetBarAttached = false
        tapTargetBarEntity = null
        tapTargetBarMat = null
        cachedWatchlistLayoutKey = null
        cachedWatchlistPoses = emptyArray()
        sceneRoot?.destroy(true)
        sceneRoot = null
        galleryRoot = null
        cardsRingRoot = null
        nearDeckRoot = null
    }
}

/**
 * Full Space【推演】沉浸暗场舞台：
 * 1. 顶部 [ 自选 | 推演 ] 导航面板 1:1 保留在外部看板原位置（居中不跳动），右侧独立悬挂轻量舞台工具胶囊；
 * 2. 进入 Full Space 后整体 VST 默认压暗至 82%，空间中环形悬浮每只自选股票空间组件，展示近一周连续走势并在本周有推演时叠加红虚线压力线与绿虚线支撑线；
 * 3. 点击任意自选股后，在近身低位（34cm / -23cm）展开三卡紧凑推演队列：
 *    - 挥手包围盒（默认 52×28×12 cm）负责水平开掌轻拂单页/大挥多页惯性翻页；
 *    - 中心焦点卡持久显示 3D 点击包围盒与食指尖追踪反馈，仅在食指入盒向下 (-Y) 按压达行程时触发卡片动作。
 */
@Composable
fun FullSpaceDebateStageScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val navigator = LocalSpatialNavigator.current
    val audioPlayer = LocalAudioEffectPlayer.current
    val lengthConverter = LocalPhysicalLengthConverter.current
    val stageDensity = LocalDensity.current.density
    val holder = remember { FullSpaceDebateSceneHolder() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun runOnUi(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    var selectedStockSymbol by remember { mutableStateOf<String?>(null) }
    var selectedWatchlistSlotKey by remember { mutableStateOf<String?>(null) }
    var customFocusTag by remember(selectedStockSymbol) { mutableStateOf("") }
    var demoPreviewEnabled by remember { mutableStateOf(false) }

    // 静默生效已固化的 82% 深暗 VST 环境压暗，并同步设置弹窗显隐与推演卡片样式选择
    holder.targetVstDimOpacity = 0.82f
    holder.showSettingsModalFlag = state.showSettingsModal
    LaunchedEffect(state.debateCardLayout) {
        DebateStageLayoutTuning.setWatchlistCardLayout(state.debateCardLayout)
    }

    // 确保自选股实时盘口与近一周走势数据在进入推演页时 100% 补齐（覆盖最多 99 只全部卡片）
    LaunchedEffect(state.watchlist.size, state.watchlistWeeklyTrends.size) {
        if (state.watchlist.isNotEmpty()) {
            if (state.watchlist.any { it.quote?.price == null || it.quote.changePct == null }) {
                WorkbenchStore.refreshWatchlist(initialBoot = false, silent = true)
            }
            if (!state.hasAllWeeklyTrends()) {
                WorkbenchStore.refreshWatchlistWeeklyTrends(forceFresh = false)
            }
        }
    }

    val fallbackStageDpMeters = remember(lengthConverter) {
        runCatching { lengthConverter.dpToLength(1000.dp, LengthUnit.Meters) / 1000f }
            .getOrDefault(0.000727f)
            .coerceIn(0.00035f, 0.0025f)
    }
    LaunchedEffect(fallbackStageDpMeters) {
        holder.stageLocalDpMeters = fallbackStageDpMeters
    }

    // 用物理长度转换器精确标定 3D 卡片与研报窗口物理米制尺寸
    val calibratedNearCardScale = remember(lengthConverter) {
        val rawW = runCatching { lengthConverter.dpToLength(DESKTOP_CARD_WIDTH, LengthUnit.Meters) }
            .getOrDefault(0.176f)
            .coerceIn(0.08f, 0.40f)
        // 中心焦点卡 (1.0x) 在 34cm 低位处物理宽度标定为 10.8cm（高 ~14.1cm）
        (0.108f / rawW).coerceIn(0.35f, 1.15f)
    }
    val calibratedReportScale = remember(lengthConverter) {
        val rawReportW = runCatching { lengthConverter.dpToLength(REPORT_PANEL_WIDTH, LengthUnit.Meters) }
            .getOrDefault(0.785f)
            .coerceIn(0.45f, 1.40f)
        // 研报窗口在 ~80cm 舒适阅读位物理宽度放大至 ~65.5cm（高 ~40cm），无需仰头轻松平视微俯阅读
        (0.655f / rawReportW).coerceIn(0.58f, 1.20f)
    }
    holder.nearCardBaseScale = calibratedNearCardScale
    holder.reportBaseScale = calibratedReportScale

    // 为每只自选股准备近一周走势序列（优先使用后端 5 日连续走势，并用实时最新价刷新尾点；首帧未就绪前平滑回退）
    val panelBySymbol = remember(state.marketBoards) {
        val map = HashMap<String, StockMarketPanel>()
        state.marketBoards.forEach { b ->
            b.marketPanels.forEach { p -> map[p.symbol] = p }
        }
        map
    }
    val weeklyChartBySymbol = remember(state.watchlist, state.watchlistWeeklyTrends, panelBySymbol) {
        val out = HashMap<String, WeeklyCardChartData>(state.watchlist.size * 2)
        state.watchlist.forEach { wl ->
            out[wl.symbol] = resolveWeeklyCardChartData(
                item = wl,
                weeklySnap = state.watchlistWeeklyTrends[wl.symbol],
                panel = panelBySymbol[wl.symbol],
            )
        }
        out
    }

    // 支持 1..99 张自选卡片数量实时增减预览（<=20 张仅正前方交错排布，>20 张以用户为中心 360° 环绕交错排布）
    val layoutTuningCfg = DebateStageLayoutTuning.config
    val displayWatchlistSlots = remember(state.watchlist, weeklyChartBySymbol, layoutTuningCfg.overrideCardCount) {
        buildDisplayWatchlistSlots(
            realWatchlist = state.watchlist,
            weeklyChartBySymbol = weeklyChartBySymbol,
            overrideCount = layoutTuningCfg.overrideCardCount,
        )
    }

    // 按需高水位流式槽位池：常规 9 张自选零冗余开销；调参增至 99 张时以每帧 12 张流式挂载，90FPS 丝滑展开不卡帧
    var allocatedWatchlistSlots by remember {
        mutableIntStateOf(state.watchlist.size.coerceAtLeast(9).coerceAtMost(MAX_WATCHLIST_SLOTS))
    }
    LaunchedEffect(displayWatchlistSlots.size) {
        val targetSlots = displayWatchlistSlots.size.coerceIn(1, MAX_WATCHLIST_SLOTS)
        while (allocatedWatchlistSlots < targetSlots) {
            allocatedWatchlistSlots = min(targetSlots, allocatedWatchlistSlots + 6)
            if (allocatedWatchlistSlots < targetSlots) {
                delay(16L)
            }
        }
    }
    holder.allocatedWatchlistSlotsCount = allocatedWatchlistSlots

    // 构建当前选中股票的扁平单层推演卡片队列（[+ 发起推演] + [推演中/中断] + [平铺历史记录]）
    val activeWatchlistItem = remember(state.watchlist, selectedStockSymbol) {
        selectedStockSymbol?.let { sym -> state.watchlist.firstOrNull { it.symbol == sym } }
    }
    val nearStageForSelected = remember(state.nearStage, selectedStockSymbol) {
        selectedStockSymbol?.let { sym -> state.nearStage?.takeIf { it.symbol == sym } }
    }
    val activeRunForSelected = remember(state.activeDebateRun, selectedStockSymbol) {
        selectedStockSymbol?.let { sym -> state.activeDebateRun?.takeIf { it.symbol == sym } }
    }

    val nearCardItems: List<NearDebateCardItem> = remember(
        selectedStockSymbol,
        nearStageForSelected,
        activeRunForSelected,
        demoPreviewEnabled,
    ) {
        val sym = selectedStockSymbol ?: return@remember emptyList()
        val list = ArrayList<NearDebateCardItem>(MAX_NEAR_CARD_SLOTS)
        val isRunning = activeRunForSelected?.status == "RUNNING"
        list += NearDebateCardItem.Launch(symbol = sym, isRunning = isRunning)

        if (activeRunForSelected != null) {
            list += NearDebateCardItem.Running(
                run = activeRunForSelected,
                doneTone = nearStageForSelected?.lightsRating?.let { AppColors.ratingTone(it) },
            )
        }
        nearStageForSelected?.failedRuns.orEmpty()
            .filterNot { activeRunForSelected != null && activeRunForSelected.id == it.id }
            .take(2)
            .forEach { fr ->
                list += NearDebateCardItem.Failed(run = fr)
            }

        nearStageForSelected?.versions.orEmpty()
            .filter { ver -> ver.id > 0 || (demoPreviewEnabled && activeRunForSelected == null) }
            .forEach { ver ->
                if (list.size < MAX_NEAR_CARD_SLOTS) {
                    list += NearDebateCardItem.History(
                        symbol = sym,
                        ver = ver,
                        isDemoPreview = ver.id < 0,
                    )
                }
            }
        list
    }

    val anyReportOpen = selectedStockSymbol != null && state.expandedCardKey != null
    holder.hasReportOpen = anyReportOpen

    // 绑定轻拂切页音效 + 中心焦点卡「食指下压触发」动作回调（全程保持最新状态快照并在主线程安全执行）
    val latestAudioPlayer by rememberUpdatedState(audioPlayer)
    val latestNearCardItems by rememberUpdatedState(nearCardItems)
    val latestAnyReportOpen by rememberUpdatedState(anyReportOpen)
    val latestNearPopupMode by rememberUpdatedState(state.nearPopupMode)
    val latestSelectedPredId by rememberUpdatedState(nearStageForSelected?.selectedPredictionId)
    val latestActiveRun by rememberUpdatedState(activeRunForSelected)
    val latestCustomFocusTag by rememberUpdatedState(customFocusTag)

    DisposableEffect(holder) {
        holder.airFlickEngine.onFlickTriggered = { _, newIdx ->
            runOnUi {
                holder.focusedSlotIndexState.intValue = newIdx
                runCatching { latestAudioPlayer.playSystem(SpatialSoundEffect.OpClick) }
            }
        }
        holder.airFlickEngine.onItemSnapped = { snappedIdx ->
            runOnUi {
                holder.focusedSlotIndexState.intValue = snappedIdx
                runCatching { latestAudioPlayer.playSystem(SpatialSoundEffect.StateSelected) }
            }
        }
        holder.downPressEngine.onCardDownPressed = { cardIdx, downTravelMeters ->
            runOnUi {
                holder.tapTriggerCountState.intValue = holder.downPressEngine.triggerCount
                holder.tapLastTriggerTravelMmState.intValue = (downTravelMeters * 1000f).roundToInt()
                runCatching { latestAudioPlayer.playSystem(SpatialSoundEffect.StateSelected) }

                val targetCard = latestNearCardItems.getOrNull(cardIdx)
                when (targetCard) {
                    is NearDebateCardItem.History -> {
                        val verId = targetCard.ver.id
                        val alreadyShowingThis = latestAnyReportOpen &&
                            latestNearPopupMode == "REPORT" &&
                            latestSelectedPredId == verId
                        if (alreadyShowingThis) {
                            WorkbenchStore.setExpandedNearCardExplicit(null)
                        } else {
                            WorkbenchStore.openNearReportPopup(predictionId = verId, sectionKey = "VERDICT")
                        }
                    }

                    is NearDebateCardItem.Launch -> {
                        if (targetCard.isRunning) {
                            if (latestAnyReportOpen && latestNearPopupMode == "LIVE_LOG") {
                                WorkbenchStore.setExpandedNearCardExplicit(null)
                            } else {
                                WorkbenchStore.openNearLiveRunPopup(latestActiveRun?.id)
                            }
                        } else {
                            WorkbenchStore.startWeeklyDebate(customFocus = latestCustomFocusTag)
                        }
                    }

                    is NearDebateCardItem.Running -> {
                        if (latestAnyReportOpen && latestNearPopupMode == "LIVE_LOG") {
                            WorkbenchStore.setExpandedNearCardExplicit(null)
                        } else {
                            WorkbenchStore.openNearLiveRunPopup(targetCard.run.id)
                        }
                    }

                    is NearDebateCardItem.Failed -> {
                        if (latestAnyReportOpen && latestNearPopupMode == "LIVE_LOG") {
                            WorkbenchStore.setExpandedNearCardExplicit(null)
                        } else {
                            WorkbenchStore.openNearLiveRunPopup(targetCard.run.id)
                        }
                    }

                    null -> Unit
                }
            }
        }
        onDispose {
            holder.airFlickEngine.onFlickTriggered = null
            holder.airFlickEngine.onItemSnapped = null
            holder.downPressEngine.onCardDownPressed = null
        }
    }

    // 启动 HMD / Hand / Controller 追踪
    val hmdProvider = remember { runCatching { HMDTrackingProvider() }.getOrNull() }
    val handProvider = remember { runCatching { HandTrackingProvider() }.getOrNull() }
    val controllerProvider = remember { runCatching { ControllerTrackingProvider() }.getOrNull() }

    fun startTrackingProviders() {
        runCatching { hmdProvider?.start() }
        runCatching { controllerProvider?.start() }
        if (ContextCompat.checkSelfPermission(context, PERM_HAND_TRACKING) == PackageManager.PERMISSION_GRANTED) {
            runCatching { handProvider?.start() }
        }
    }

    LaunchedEffect(hmdProvider) {
        hmdProvider?.dataFlow?.collect { data ->
            holder.latestHmdData = data
        }
    }
    LaunchedEffect(handProvider) {
        handProvider?.dataFlow?.collect { data ->
            holder.latestHandData = data
        }
    }

    DisposableEffect(activity) {
        // 关键防遮挡：SpatialStubActivity 默认自带一块 2560×1440 的空白 2D 宿主 Window（位于 Z≈-1.50m），
        // 若不设为 FLAG_NOT_TOUCHABLE，会悬在后方顶部导航栏 stage_top_hud（Z≈-1.76m）正前方拦截视线捏合射线！
        // 严格仅设置 FLAG_NOT_TOUCHABLE（不触碰 FLAG_NOT_FOCUSABLE），各独立 AttachmentPanel 子表面触控 100% 正常。
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)

        // 注意：绝不在 Full Space SpatialStubActivity 内调用 requestPermissions，
        // 避免新设备弹出 Shared Space 系统权限框时把 Stage 挂起到 background 且不触发 onDispose！
        startTrackingProviders()

        val ctrlListener = ControllerTrackingProvider.ControllerActionListener { actionData ->
            holder.latestControllerAction = actionData
        }
        runCatching { controllerProvider?.addControllerActionListener(ctrlListener) }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                    startTrackingProviders()
                    WorkbenchStore.onHeadsetResumed()
                }

                Lifecycle.Event.ON_STOP -> {
                    // 若头显仍处于亮屏交互态（非摘下头显休眠）而 Stage 被系统切入后台（如系统弹窗、Home 键），
                    // 立即恢复外部 Shared Space 看板的可见性与可触控性，彻底杜绝空场景假死
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    val interactive = pm?.isInteractive ?: true
                    if (interactive && activity?.isChangingConfigurations != true) {
                        WorkbenchStore.onStageBackgrounded(SpatialTopTab.DEBATE, navigator)
                    }
                }

                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(lifecycleObserver)

        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            activity?.lifecycle?.removeObserver(lifecycleObserver)
            runCatching { controllerProvider?.removeControllerActionListener(ctrlListener) }
            runCatching { hmdProvider?.stop() }
            runCatching { handProvider?.stop() }
            runCatching { controllerProvider?.stop() }
            holder.disposeAll()
            WorkbenchStore.onStageDisposedExternally(SpatialTopTab.DEBATE, navigator)
        }
    }

    // 同步卡片列表与焦点重置到 90Hz 轻拂引擎与下压点击引擎
    var prevSyncedSymbol by remember { mutableStateOf<String?>(null) }
    var pendingThreeCardCenterSymbol by remember { mutableStateOf<String?>(null) }
    var prevWasRunning by remember { mutableStateOf(false) }
    LaunchedEffect(selectedStockSymbol, nearCardItems.size, activeRunForSelected?.status) {
        val symbolChanged = selectedStockSymbol != prevSyncedSymbol
        prevSyncedSymbol = selectedStockSymbol
        holder.selectedSymbol = selectedStockSymbol
        holder.activeCardCount = nearCardItems.size

        if (selectedStockSymbol == null) {
            pendingThreeCardCenterSymbol = null
            holder.airFlickEngine.syncItemCount(0, resetToZero = true, initialIndex = 0)
            holder.downPressEngine.resetAll()
            holder.focusedSlotIndexState.intValue = 0
            prevWasRunning = false
        } else {
            if (symbolChanged) {
                pendingThreeCardCenterSymbol = selectedStockSymbol
                holder.downPressEngine.resetAll()
                holder.updateNearDeckAnchorCentered(snapImmediately = holder.deckRevealProgress < 0.05f)
            }
            val shouldSnapToThreeCardCenter = symbolChanged ||
                (pendingThreeCardCenterSymbol == selectedStockSymbol && nearCardItems.size >= 2)
            // 默认将最新真实推演记录卡（index = 1）置于正中焦点位；仅当尚无任何历史推演（size == 1）时居中显示「＋」卡
            val defaultStartIndex = if (nearCardItems.size >= 2) 1 else 0
            holder.airFlickEngine.syncItemCount(
                count = nearCardItems.size,
                resetToZero = shouldSnapToThreeCardCenter,
                initialIndex = defaultStartIndex,
            )
            if (shouldSnapToThreeCardCenter) {
                holder.focusedSlotIndexState.intValue = defaultStartIndex
                if (nearCardItems.size >= 2) {
                    pendingThreeCardCenterSymbol = null
                }
            }
            val nowRunning = activeRunForSelected?.status == "RUNNING"
            if (nowRunning && !prevWasRunning && nearCardItems.size > 1) {
                holder.airFlickEngine.jumpToIndex(1, impulseHint = 2.4f)
                holder.focusedSlotIndexState.intValue = 1
            }
            prevWasRunning = nowRunning
        }
    }

    LaunchedEffect(displayWatchlistSlots, allocatedWatchlistSlots) {
        holder.activeWatchlistSlotKeys = displayWatchlistSlots.map { it.slotKey }
        if (selectedWatchlistSlotKey != null && displayWatchlistSlots.none { it.slotKey == selectedWatchlistSlotKey }) {
            selectedWatchlistSlotKey = null
            selectedStockSymbol = null
            holder.selectedSlotKey = null
            holder.selectedSymbol = null
        }
    }

    // 关键保障：当首次进入或动态扩容至最多 99 张卡片时，以 32ms 脉冲驱动 update 重试直至所有已分配槽位 100% 挂载完成，完成后零开销休眠。
    var attachmentBindTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(allocatedWatchlistSlots) {
        var attempts = 0
        while (attempts < 60 && !holder.areAllExpectedPanelsAttached()) {
            delay(32L)
            attachmentBindTick++
            attempts++
        }
    }

    fun closeNearDebateCards() {
        val prevSym = selectedStockSymbol
        holder.boxOutlineVisibleUntilMs = 0L
        holder.downPressEngine.resetAll()
        WorkbenchStore.setExpandedNearCardExplicit(null)
        WorkbenchStore.clearFailedDebateRuns(prevSym)
        selectedStockSymbol = null
        selectedWatchlistSlotKey = null
        holder.selectedSymbol = null
        holder.selectedSlotKey = null
        runCatching { audioPlayer.playSystem(SpatialSoundEffect.OpClose) }
    }

    fun selectStockInFullSpace(realSymbol: String, slotKey: String = realSymbol) {
        if (selectedWatchlistSlotKey == slotKey && selectedStockSymbol == realSymbol) {
            closeNearDebateCards()
            return
        }
        val prevSym = selectedStockSymbol
        val wasOpen = prevSym != null
        val sameStock = prevSym == realSymbol
        if (prevSym != null && !sameStock) {
            WorkbenchStore.clearFailedDebateRuns(prevSym)
        }
        WorkbenchStore.setExpandedNearCardExplicit(null)
        selectedStockSymbol = realSymbol
        selectedWatchlistSlotKey = slotKey
        holder.selectedSymbol = realSymbol
        holder.selectedSlotKey = slotKey
        holder.updateNearDeckAnchorCentered(snapImmediately = !wasOpen)
        if (!sameStock || nearStageForSelected == null) {
            WorkbenchStore.selectDebateFocusStock(realSymbol)
        }
        runCatching { audioPlayer.playSystem(SpatialSoundEffect.StateSelected) }
    }
    val latestSelectStock = rememberUpdatedState<(String, String) -> Unit> { sym, key ->
        selectStockInFullSpace(realSymbol = sym, slotKey = key)
    }

    val pendingDeepLink by WorkbenchStore.pendingDeepLink.collectAsState()
    LaunchedEffect(pendingDeepLink?.nonce, state.watchlist.size, nearStageForSelected?.versions?.size) {
        val req = pendingDeepLink ?: return@LaunchedEffect
        val targetSym = req.stockSymbol ?: return@LaunchedEffect
        if (state.watchlist.isEmpty()) return@LaunchedEffect
        if (selectedStockSymbol != targetSym) {
            selectStockInFullSpace(targetSym)
        }
        if (!req.openLatestReport) {
            WorkbenchStore.clearPendingDeepLink(req.nonce)
        } else {
            val firstVer = nearStageForSelected?.versions?.firstOrNull { it.id > 0 }
            if (firstVer != null) {
                WorkbenchStore.openNearReportPopup(predictionId = firstVer.id, sectionKey = "VERDICT")
                WorkbenchStore.clearPendingDeepLink(req.nonce)
            }
        }
    }

    var pendingAutoOpenReportForTuning by remember { mutableStateOf(false) }
    LaunchedEffect(pendingAutoOpenReportForTuning, nearStageForSelected?.versions?.size) {
        if (!pendingAutoOpenReportForTuning) return@LaunchedEffect
        val firstVer = nearStageForSelected?.versions?.firstOrNull { it.id > 0 }
        if (firstVer != null) {
            WorkbenchStore.openNearReportPopup(predictionId = firstVer.id, sectionKey = "VERDICT")
            pendingAutoOpenReportForTuning = false
        }
    }

    fun ensureReportVisibleForTuning() {
        if (selectedStockSymbol == null) {
            val preferred = state.focusSymbol.takeIf { f -> state.watchlist.any { it.symbol == f } }
                ?: state.watchlist.firstOrNull()?.symbol
            if (preferred != null) {
                selectStockInFullSpace(preferred, preferred)
            }
        }
        val firstVer = nearStageForSelected?.versions?.firstOrNull { it.id > 0 }
        if (!anyReportOpen) {
            if (firstVer != null) {
                WorkbenchStore.openNearReportPopup(predictionId = firstVer.id, sectionKey = "VERDICT")
            } else {
                pendingAutoOpenReportForTuning = true
            }
        }
    }

    val stockPanelStyle = remember {
        AttachmentPanelStyle(
            backgroundMaterial = Material.None,
            cornerRadius = 0.dp,
        )
    }
    val topTabBarPanelStyle = remember {
        AttachmentPanelStyle(
            backgroundMaterial = Material.None,
            cornerRadius = 32.dp,
        )
    }
    val framelessStyle = remember {
        AttachmentPanelStyle(
            backgroundMaterial = Material.None,
            cornerRadius = 16.dp,
        )
    }
    // 近景推演卡面板裁切圆角与卡片本身圆角 (14dp) 严格一致，避免 16dp 裁切削掉卡片四角描边
    val nearCardPanelStyle = remember {
        AttachmentPanelStyle(
            backgroundMaterial = Material.None,
            cornerRadius = DESKTOP_CARD_RADIUS,
        )
    }
    val reportPanelStyle = remember {
        AttachmentPanelStyle(
            backgroundMaterial = Material.Thick,
            cornerRadius = 32.dp,
            highlight = MaterialHighlight.Visible,
        )
    }

    val stockPanelSize = panelSize(STOCK_PANEL_ENVELOPE_WIDTH, STOCK_PANEL_ENVELOPE_HEIGHT)
    val nearCardPanelSize = panelSize(DESKTOP_CARD_WIDTH, DESKTOP_CARD_HEIGHT)
    val reportPanelSize = panelSize(REPORT_PANEL_WIDTH, REPORT_PANEL_HEIGHT)

    // 性能：翻页焦点 / 食指下压行程等高频状态不在此处读取，仅在近景卡片与标题栏面板内部读取，
    // 避免每 2mm 行程变化都连带 39+ 张自选股卡片整体重组。

    fun exitFullSpaceToWatchlist() {
        holder.boxOutlineVisibleUntilMs = 0L
        holder.downPressEngine.resetAll()
        selectedStockSymbol = null
        selectedWatchlistSlotKey = null
        holder.selectedSymbol = null
        holder.selectedSlotKey = null
        runCatching { audioPlayer.playSystem(SpatialSoundEffect.OpClick) }
        WorkbenchStore.switchToWatchlistTab(navigator)
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            // 1A. 原位置保留的顶部 [ 自选 | 推演 ] 导航面板（与外部 CenterMarketScreen 1:1 同款同位置）
            //     开启 triggerOnPressDown = true：即使先前点选过卡片使焦点停在卡片子窗口，首次捏合按下瞬间即可靠退出，
            //     绝不受 WindowManager 跨子表面焦点转移（SPR-Page: rebuild page）影响；点「自选」或再点「推演」均可退出。
            AttachmentPanel(
                id = "stage_top_hud",
                style = topTabBarPanelStyle,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                SpatialDarkTopTabBar(
                    activeTab = SpatialTopTab.DEBATE,
                    isDebateRunning = state.activeDebateRun?.status == "RUNNING",
                    triggerOnPressDown = true,
                    onSelectTab = { tab ->
                        when (tab) {
                            SpatialTopTab.WATCHLIST -> exitFullSpaceToWatchlist()
                            SpatialTopTab.DEBATE -> exitFullSpaceToWatchlist()
                        }
                    },
                )
            }

            // 1B. 顶部导航栏右侧独立设置按钮（⚙，与自选看板同款，不挤占顶部居中导航栏位置）
            AttachmentPanel(
                id = "stage_utility_hud",
                style = framelessStyle,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                FullSpaceStageSettingsButton(
                    active = state.showSettingsModal,
                    onClick = { WorkbenchStore.setShowSettingsModal(!state.showSettingsModal) },
                )
            }

            // 1C. Full Space 空间设置弹窗（与自选页 1:1 共用最新桌面端「模型和费用」设置面板）
            AttachmentPanel(
                id = "stage_settings_modal",
                style = framelessStyle,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                if (state.showSettingsModal) {
                    CloudAndByokSettingsOverlay(
                        state = state,
                        onClose = { WorkbenchStore.setShowSettingsModal(false) },
                        standaloneCardOnly = true,
                    )
                } else {
                    Spacer(modifier = Modifier.size(1.dp))
                }
            }

            // 2. 自选股票 3D 空间卡片流式高水位池（支持 1..99 张：<=20 正前方交错，>20 环绕用户交错）
            for (slotIdx in 0 until allocatedWatchlistSlots) {
                AttachmentPanel(
                    id = "wl_slot_$slotIdx",
                    style = stockPanelStyle,
                    size = stockPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    val slotData = displayWatchlistSlots.getOrNull(slotIdx)
                    if (slotData != null) {
                        val item = slotData.item
                        val isSelected = selectedWatchlistSlotKey == slotData.slotKey
                        val dimmedByOther = selectedWatchlistSlotKey != null && !isSelected
                        val itemRun = state.activeDebateRun?.takeIf { it.symbol == item.symbol }
                        // 稳定的点击回调：同一槽位始终是同一个实例，数据未变的卡片可直接跳过重组
                        val onCardClick = remember(slotData.slotKey, slotData.targetRealSymbol) {
                            { latestSelectStock.value(slotData.targetRealSymbol, slotData.slotKey) }
                        }
                        FloatingWatchlistStockSpatialCard(
                            item = item,
                            weeklyChart = slotData.chart,
                            layoutCfg = layoutTuningCfg,
                            isSelected = isSelected,
                            isBackgrounded = dimmedByOther,
                            isBehindReport = anyReportOpen,
                            activeRun = itemRun,
                            onClick = onCardClick,
                        )
                    } else {
                        Spacer(modifier = Modifier.size(1.dp))
                    }
                }
            }

            // 3. 近景推演卡组上方悬浮胶囊栏（含股票页码、食指下压盒实时行程遥测与 ✕ 关闭按钮）
            AttachmentPanel(
                id = "near_deck_header",
                style = framelessStyle,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                if (selectedStockSymbol != null && nearCardItems.isNotEmpty()) {
                    val focusedSlotIdx = holder.focusedSlotIndexState.intValue
                    NearFieldFloatingDeckHeader(
                        stockName = activeWatchlistItem?.name ?: selectedStockSymbol.orEmpty(),
                        symbol = selectedStockSymbol.orEmpty(),
                        isRunning = activeRunForSelected?.status == "RUNNING",
                        currentIndex = focusedSlotIdx.coerceIn(0, (nearCardItems.size - 1).coerceAtLeast(0)),
                        totalCount = nearCardItems.size,
                        handInHotzone = holder.handInHotzoneState.value,
                        tapBoxVisible = AirFlickLiveTuning.config.tapBoxPersistentVisible,
                        tapFingerInBox = holder.tapFingerInBoxState.value,
                        tapTriggerFlash = holder.tapTriggerFlashState.value,
                        tapDownTravelMm = holder.tapDownTravelMmState.intValue,
                        tapRequiredTravelMm = (AirFlickLiveTuning.config.tapDownTravelMeters * 1000f).roundToInt(),
                        tapTriggerCount = holder.tapTriggerCountState.intValue,
                        tapLastTriggerTravelMm = holder.tapLastTriggerTravelMmState.intValue,
                        onCloseDeck = { closeNearDebateCards() },
                    )
                } else {
                    Spacer(modifier = Modifier.size(1.dp))
                }
            }

            // 4. 近景 3D 紧凑三卡池（禁用 Compose 射线/捏合点击防误触，统一由食指入盒下压状态机精确触发中心卡）
            for (slotIdx in 0 until MAX_NEAR_CARD_SLOTS) {
                val alphaState = holder.cardSlotAlphaStates[slotIdx]
                val cardItem = nearCardItems.getOrNull(slotIdx)
                AttachmentPanel(
                    id = "near_card_slot_$slotIdx",
                    style = nearCardPanelStyle,
                    size = nearCardPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    val isCenterCard = slotIdx == holder.focusedSlotIndexState.intValue
                    if (cardItem != null) {
                        Box(
                            modifier = Modifier
                                .size(width = DESKTOP_CARD_WIDTH, height = DESKTOP_CARD_HEIGHT)
                                .graphicsLayer {
                                    alpha = alphaState.floatValue.coerceIn(0f, 1f)
                                },
                        ) {
                            when (cardItem) {
                                is NearDebateCardItem.Launch -> {
                                    FlatDesktopLaunchCard(
                                        isRunning = cardItem.isRunning,
                                        focusTag = customFocusTag,
                                        isCenterFocus = isCenterCard,
                                        interactive = false,
                                        onStartDebate = {},
                                        onToggleFocusPresets = {},
                                    )
                                }

                                is NearDebateCardItem.Running -> {
                                    FlatDesktopRunningCard(
                                        run = cardItem.run,
                                        doneRatingTone = cardItem.doneTone,
                                        isCenterFocus = isCenterCard,
                                        interactive = false,
                                        onClick = {},
                                        onDismiss = null,
                                    )
                                }

                                is NearDebateCardItem.Failed -> {
                                    FlatDesktopRunningCard(
                                        run = cardItem.run,
                                        doneRatingTone = null,
                                        isCenterFocus = isCenterCard,
                                        interactive = false,
                                        onClick = {},
                                        onDismiss = null,
                                    )
                                }

                                is NearDebateCardItem.History -> {
                                    val ver = cardItem.ver
                                    val isReportActive = anyReportOpen &&
                                        state.nearPopupMode == "REPORT" &&
                                        nearStageForSelected?.selectedPredictionId == ver.id
                                    val isScanningThis = !cardItem.isDemoPreview &&
                                        !state.busyActionLabel.isNullOrBlank() &&
                                        nearStageForSelected?.selectedPredictionId == ver.id

                                    FlatDesktopHistoryCard(
                                        symbol = cardItem.symbol,
                                        ver = ver,
                                        isSelectedReport = isReportActive,
                                        isScanning = isScanningThis,
                                        scanningLabel = state.busyActionLabel.orEmpty(),
                                        isCenterFocus = isCenterCard,
                                        isDemoPreview = cardItem.isDemoPreview,
                                        interactive = false,
                                        onOpenReport = {},
                                        onQuickMidweekCheck = {},
                                        onQuickReviseDebate = {},
                                        onQuickWeekendReview = {},
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.size(1.dp))
                    }
                }
            }

            // 5. 近景上方（已下移并适度放大）的 3D 深度研报 / 推演实时日志空间卷宗（布局与线上 #prediction-report-view 1:1 一致）
            AttachmentPanel(
                id = "debate_stage_report",
                style = reportPanelStyle,
                size = reportPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                if (anyReportOpen) {
                    Box(modifier = Modifier.size(width = REPORT_PANEL_WIDTH, height = REPORT_PANEL_HEIGHT)) {
                        if (state.nearPopupMode == "LIVE_LOG") {
                            val targetRun = state.inspectingRunId?.let { rid ->
                                activeRunForSelected?.takeIf { it.id == rid }
                                    ?: nearStageForSelected?.failedRuns?.firstOrNull { it.id == rid }
                            } ?: activeRunForSelected ?: nearStageForSelected?.failedRuns?.firstOrNull()
                            NearGroundLiveDebateProgressPopup(
                                stockName = activeWatchlistItem?.name ?: selectedStockSymbol.orEmpty(),
                                symbol = selectedStockSymbol.orEmpty(),
                                run = targetRun,
                                onOpenCompletedReport = { predId ->
                                    WorkbenchStore.openNearReportPopup(predictionId = predId, sectionKey = "VERDICT")
                                },
                                onRetryDebate = {
                                    WorkbenchStore.startWeeklyDebate(customFocus = customFocusTag)
                                },
                                onClose = { WorkbenchStore.setExpandedNearCardExplicit(null) },
                            )
                        } else {
                            val isViewingMock = (nearStageForSelected?.selectedPredictionId ?: 0) < 0
                            NearGroundExpandedDetailPanel(
                                nearStage = nearStageForSelected,
                                expandedCardKey = state.expandedCardKey,
                                busyLabel = state.busyActionLabel
                                    ?: if (isViewingMock) "临时预览卷宗 · 食指下压首张「＋」卡可生成真实推演" else null,
                                onSelectCardKey = { key -> WorkbenchStore.setExpandedNearCardExplicit(key) },
                                onSelectVersion = { predId -> WorkbenchStore.selectPredictionVersion(predId) },
                                onDeleteCurrentVersion = { predId -> WorkbenchStore.deletePredictionRecord(predId) },
                                onRunMidweekCheck = {
                                    if (isViewingMock) {
                                        WorkbenchStore.showBanner("预览卷宗不支持快检，请先下压首张「＋」卡生成真实推演")
                                    } else {
                                        WorkbenchStore.runMidweekPatrol()
                                    }
                                },
                                onRunMidweekRevise = {
                                    if (isViewingMock) {
                                        WorkbenchStore.showBanner("预览卷宗不支持更新推演，请先下压首张「＋」卡生成真实推演")
                                    } else {
                                        WorkbenchStore.runMidweekRevision()
                                    }
                                },
                                onRunWeekendReview = {
                                    if (isViewingMock) {
                                        WorkbenchStore.showBanner("预览卷宗不支持复盘，请先下压首张「＋」卡生成真实推演")
                                    } else {
                                        WorkbenchStore.runWeekendReview()
                                    }
                                },
                                onClose = { WorkbenchStore.setExpandedNearCardExplicit(null) },
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(1.dp))
                }
            }
        },
        initial = { content, _ ->
            val sceneRoot = Entity()
            val galleryRoot = Entity()
            val cardsRingRoot = Entity()
            val nearDeckRoot = Entity()
            sceneRoot.addChild(galleryRoot)
            sceneRoot.addChild(cardsRingRoot)
            sceneRoot.addChild(nearDeckRoot)
            content.addEntity(sceneRoot)

            holder.sceneRoot = sceneRoot
            holder.galleryRoot = galleryRoot
            holder.cardsRingRoot = cardsRingRoot
            holder.nearDeckRoot = nearDeckRoot

            runCatching {
                val s0 = content.convertPosition(
                    Vector3.ZERO,
                    ViewCoordinateSpace.Local,
                    content.localSpatialCoordinateSpace,
                )
                val s1 = content.convertPosition(
                    Vector3(1000f * stageDensity, 0f, 0f),
                    ViewCoordinateSpace.Local,
                    content.localSpatialCoordinateSpace,
                )
                val sdx = s1.x - s0.x
                val sdy = s1.y - s0.y
                val sdz = s1.z - s0.z
                val measuredStageDpM = sqrt(sdx * sdx + sdy * sdy + sdz * sdz) / 1000f
                if (measuredStageDpM in 0.00025f..0.0035f) {
                    holder.stageLocalDpMeters = measuredStageDpM
                }
            }

            // 1. 初始化全局 VST 柔和压暗穹顶（默认过渡到 82%，挂载 SortAsUIElementComponent(distanceBias = -10f) 仅压暗真实环境）
            val domeMesh = MeshResource.createSphere(6.2f)
            val domeMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setCullingMode(MaterialCullingMode.FRONT)
                setDepthWrite(false)
                setApplyToneMapping(false)
                setBaseColor(Color4(0.010f, 0.013f, 0.020f, 1f))
                setOpacity(0f)
            }
            val domeEntity = ModelEntity(domeMesh, domeMat).apply {
                runCatching {
                    components[SortAsUIElementComponent::class.java] = SortAsUIElementComponent(distanceBias = -10f)
                }
            }
            holder.vstDimDomeEntity = domeEntity
            holder.vstDimDomeMat = domeMat
            holder.vstDimDomeAttached = false
            holder.currentVstDimOpacity = 0f

            // 1.5 初始化挥手包围盒 12 棱边 3D 线框（默认 52×28×12cm，仅调节挥手参数时短暂浮现）
            val unitEdgeMesh = MeshResource.createBox(size = Vector3(1f, 1f, 1f), cornerRadius = 0f)
            val wireMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setDepthWrite(false)
                setApplyToneMapping(false)
                setBaseColor(Color4(0.55f, 0.70f, 0.62f, 1f))
                setOpacity(0f)
            }
            val wireRoot = Entity()
            val wireEdges = Array(12) {
                ModelEntity(unitEdgeMesh, wireMat).also { edgeEnt ->
                    wireRoot.addChild(edgeEnt)
                }
            }
            holder.hotzoneWireRoot = wireRoot
            holder.hotzoneWireEdges = wireEdges
            holder.hotzoneWireMat = wireMat
            holder.hotzoneWireAttached = false

            // 1.6 初始化中心焦点卡「食指下压触发」持久 3D 包围盒线框 + 3D 指尖光点 + 下压目标触发横线
            val tapMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setDepthWrite(false)
                setApplyToneMapping(false)
                setBaseColor(Color4(0.96f, 0.70f, 0.22f, 1f))
                setOpacity(0.62f)
            }
            val tapRoot = Entity()
            val tapEdges = Array(12) {
                ModelEntity(unitEdgeMesh, tapMat).also { edgeEnt ->
                    tapRoot.addChild(edgeEnt)
                }
            }
            holder.tapWireRoot = tapRoot
            holder.tapWireEdges = tapEdges
            holder.tapWireMat = tapMat
            holder.tapWireAttached = false

            val dotMesh = MeshResource.createSphere(0.0055f)
            val dotMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setDepthWrite(false)
                setApplyToneMapping(false)
                setBaseColor(Color4(0.18f, 0.82f, 1.00f, 1f))
                setOpacity(0.92f)
            }
            holder.tapFingerDotEntity = ModelEntity(dotMesh, dotMat)
            holder.tapFingerDotMat = dotMat
            holder.tapFingerDotAttached = false

            val barMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setDepthWrite(false)
                setApplyToneMapping(false)
                setBaseColor(Color4(1.00f, 0.56f, 0.24f, 1f))
                setOpacity(0.90f)
            }
            holder.tapTargetBarEntity = ModelEntity(unitEdgeMesh, barMat)
            holder.tapTargetBarMat = barMat
            holder.tapTargetBarAttached = false

            // 2. 支持用户按住任意悬浮自选股空间组件自由拖拽微调空间位置
            holder.stockDragDispatcher = { hitEnt, dragPixels ->
                val slotIdx = holder.findWatchlistSlotOwning(hitEnt)
                if (slotIdx != null && slotIdx in 0 until MAX_WATCHLIST_SLOTS) {
                    val p0 = content.convertPosition(
                        Vector3.ZERO,
                        ViewCoordinateSpace.Local,
                        content.localSpatialCoordinateSpace,
                    )
                    val p1 = content.convertPosition(
                        Vector3(dragPixels.x, dragPixels.y, dragPixels.z),
                        ViewCoordinateSpace.Local,
                        content.localSpatialCoordinateSpace,
                    )
                    val deltaWorld = Vector3(p1.x - p0.x, p1.y - p0.y, p1.z - p0.z)
                    val invGalleryQuat = EulerAngles(0f, -holder.galleryYawDeg, 0f).toQuat()
                    val deltaLocal = rotateVecByQuat(invGalleryQuat, deltaWorld.x, deltaWorld.y, deltaWorld.z)
                    val prevOff = holder.watchlistSlotDragOffset[slotIdx]
                    holder.watchlistSlotDragOffset[slotIdx] = Vector3(
                        (prevOff.x + deltaLocal.x).coerceIn(-4.8f, 4.8f),
                        (prevOff.y + deltaLocal.y).coerceIn(-0.95f, 1.15f),
                        (prevOff.z + deltaLocal.z).coerceIn(-4.8f, 4.8f),
                    )
                }
            }

            // 3. 90Hz ECS 物理主循环
            holder.lastFrameNs = System.nanoTime()
            holder.updateSub = content.subscribe(SceneEvents.Update::class.java) {
                val nowNs = System.nanoTime()
                val dt = ((nowNs - holder.lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0.002f, 0.050f)
                holder.lastFrameNs = nowNs
                holder.elapsedSec += dt
                val nowMs = System.currentTimeMillis()

                // A. 读取最新 HMD 位姿
                val hmdSnap = runCatching { hmdProvider?.latestData }.getOrNull() ?: holder.latestHmdData
                if (hmdSnap != null && hmdSnap.hmdPose.position != Vector3.ZERO) {
                    val worldPos = hmdSnap.hmdPose.position
                    val worldRot = hmdSnap.hmdPose.rotation
                    val localEye = sceneRoot.convertPositionFrom(worldPos, null)
                    val localRot = sceneRoot.convertRotationFrom(worldRot, null)
                    val fwd = rotateVecByQuat(localRot, 0f, 0f, -1f)
                    val hLen = hypot(fwd.x, fwd.z)
                    val yawDeg = if (hLen > 1e-3f) {
                        Math.toDegrees(atan2((-fwd.x / hLen).toDouble(), (-fwd.z / hLen).toDouble())).toFloat()
                    } else 0f

                    holder.hasValidHmd = true
                    holder.lastEyeWorldPos = worldPos
                    holder.lastEyeWorldRot = worldRot
                    holder.lastEyeScenePos = localEye
                    holder.lastEyeSceneRot = localRot
                    holder.lastHmdYawDeg = yawDeg
                    holder.lastGazeForwardY = fwd.y

                    if (!holder.galleryAnchored) {
                        val fallbackCal = CockpitSpatialAnchorBridge.resolveFallbackWindowFromGaze(
                            stageEyePos = localEye,
                            stageHmdYawDeg = yawDeg,
                            stageGazeForwardY = fwd.y,
                            fallbackStageDpMeters = holder.stageLocalDpMeters,
                        )
                        holder.galleryOriginPos = fallbackCal.windowCenterInStage
                        holder.galleryRot = fallbackCal.windowRotInStage
                        holder.galleryYawDeg = fallbackCal.windowHorizontalYawDeg
                        holder.windowDpMetersInStage = fallbackCal.dpMetersInStage
                        holder.updateUserDistanceToGallery(localEye, fallbackCal.windowCenterInStage)
                        holder.userRecenteredManually = false
                        holder.galleryAnchored = true
                    }
                }

                // A2. 待 Stage 进入 Full Space 满 320ms 且 HMD 6DoF 就绪后，连续两次采样一致即锁定看板真实三维位姿（0.0mm 误差！）
                if (!holder.exactWindowLocked &&
                    !holder.userRecenteredManually &&
                    holder.hasValidHmd &&
                    holder.elapsedSec >= 0.32f &&
                    holder.directLockAttempts < 28 &&
                    (nowMs - holder.lastDirectLockTryMs) >= 75L
                ) {
                    holder.lastDirectLockTryMs = nowMs
                    holder.directLockAttempts++
                    val directCal = CockpitSpatialAnchorBridge.tryResolveDirectWindowInStage(
                        sceneRoot = sceneRoot,
                        stageEyePos = holder.lastEyeScenePos,
                        hasValidHmd = holder.hasValidHmd,
                        stageHmdYawDeg = holder.lastHmdYawDeg,
                        fallbackStageDpMeters = holder.stageLocalDpMeters,
                    )
                    if (directCal != null) {
                        val prev = holder.pendingDirectCandidate
                        holder.galleryOriginPos = directCal.windowCenterInStage
                        holder.galleryRot = directCal.windowRotInStage
                        holder.galleryYawDeg = directCal.windowHorizontalYawDeg
                        holder.windowDpMetersInStage = directCal.dpMetersInStage
                        holder.updateUserDistanceToGallery(holder.lastEyeScenePos, directCal.windowCenterInStage)
                        holder.galleryAnchored = true
                        if (holder.selectedSymbol != null) {
                            holder.updateNearDeckAnchorCentered(snapImmediately = false)
                        }

                        if (prev != null) {
                            val ddx = directCal.windowCenterInStage.x - prev.windowCenterInStage.x
                            val ddy = directCal.windowCenterInStage.y - prev.windowCenterInStage.y
                            val ddz = directCal.windowCenterInStage.z - prev.windowCenterInStage.z
                            if (sqrt(ddx * ddx + ddy * ddy + ddz * ddz) < 0.015f) {
                                holder.exactWindowLocked = true
                            }
                        }
                        holder.pendingDirectCandidate = directCal
                    }
                }

                // B. 全局 VST 82% 深暗穹顶跟随人眼中心平滑过渡
                val goalDim = holder.targetVstDimOpacity.coerceIn(0f, 0.90f)
                holder.currentVstDimOpacity += (goalDim - holder.currentVstDimOpacity) * (dt * 4.5f).coerceAtMost(1f)
                val dome = holder.vstDimDomeEntity
                if (dome != null) {
                    if (holder.currentVstDimOpacity > 0.005f) {
                        if (!holder.vstDimDomeAttached) {
                            sceneRoot.addChild(dome)
                            holder.vstDimDomeAttached = true
                        }
                        dome.components[TransformComponent::class.java]?.setPosition(holder.lastEyeScenePos)
                        holder.vstDimDomeMat?.setOpacity(holder.currentVstDimOpacity)
                    } else if (holder.vstDimDomeAttached) {
                        sceneRoot.removeChild(dome)
                        holder.vstDimDomeAttached = false
                    }
                }

                // C. 将 galleryRoot 锚定到外部 CenterMarketWindow 的精确 3D (0.5, 0.5, 0) 平面中心与旋转，并按 WorldScale.Dynamic 1:1 匹配尺寸！
                galleryRoot.components[TransformComponent::class.java]?.apply {
                    setPosition(holder.galleryOriginPos)
                    val targetGalleryRot = if (holder.userRecenteredManually) {
                        EulerAngles(0f, holder.galleryYawDeg, 0f).toQuat()
                    } else {
                        holder.galleryRot
                    }
                    setQuaternion(targetGalleryRot)
                }

                val dpM = holder.windowDpMetersInStage.coerceIn(0.00035f, 0.0035f)
                val stageDpM = holder.stageLocalDpMeters.coerceIn(0.00035f, 0.0025f)
                val boardMatchedScale = (dpM / stageDpM).coerceIn(0.60f, 2.80f)
                holder.stockBaseScale = boardMatchedScale

                val slotKeys = holder.activeWatchlistSlotKeys
                val totalStocks = slotKeys.size
                val hasDeckOpen = holder.selectedSymbol != null
                val layoutCfg = DebateStageLayoutTuning.config

                // 顶部 [ 自选 | 推演 ] 严格复刻外部看板 IsolatedFloatingTopTabHost 的精确三维坐标、角度与视觉大小（0 跳动、0 缩放差）
                val topXDp = if (holder.userRecenteredManually) 0f else CockpitSpatialAnchorBridge.topTabXDp
                val topYUpDp = CockpitSpatialAnchorBridge.topTabYUpDp.coerceIn(455f, 520f)
                val topZDp = CockpitSpatialAnchorBridge.topTabZDp
                val topYawDeg = if (holder.userRecenteredManually) 0f else CockpitSpatialAnchorBridge.topTabYawDeg

                holder.topHudEntity?.components?.get(TransformComponent::class.java)?.apply {
                    setPosition(Vector3(topXDp * dpM, topYUpDp * dpM, topZDp * dpM))
                    setQuaternion(EulerAngles(0f, topYawDeg, 0f).toQuat())
                    scaleVector = Vector3(boardMatchedScale, boardMatchedScale, boardMatchedScale)
                }
                // 顶部导航栏右侧设置按钮（⚙）沿同一偏航角切线方向静置在同高度右侧，与自选看板页 1:1 零跳动对齐
                val topYawRad = Math.toRadians(topYawDeg.toDouble())
                val utilRightX = cos(topYawRad).toFloat()
                val utilRightZ = (-sin(topYawRad)).toFloat()
                holder.utilityHudEntity?.components?.get(TransformComponent::class.java)?.apply {
                    setPosition(
                        Vector3(
                            (topXDp + utilRightX * 156f) * dpM,
                            topYUpDp * dpM,
                            (topZDp + utilRightZ * 156f) * dpM,
                        )
                    )
                    setQuaternion(EulerAngles(0f, topYawDeg, 0f).toQuat())
                    scaleVector = Vector3(boardMatchedScale, boardMatchedScale, boardMatchedScale)
                }

                // Full Space 设置弹窗按需挂载在前方自选卡片与研报窗口之前（零遮挡、零 Z 冲突）
                val modalEnt = holder.settingsModalEntity
                if (modalEnt != null) {
                    if (holder.showSettingsModalFlag) {
                        if (!holder.settingsModalAttached) {
                            galleryRoot.addChild(modalEnt)
                            holder.settingsModalAttached = true
                        }
                        val curAnchorDist = holder.userDistanceToGalleryMeters.coerceIn(1.15f, 2.85f)
                        val modalForwardMeters = if (holder.hasReportOpen) {
                            (curAnchorDist - 0.74f).coerceIn(0.42f, 1.50f)
                        } else {
                            0.44f
                        }
                        val modalScale = if (holder.hasReportOpen) {
                            boardMatchedScale * 0.74f
                        } else {
                            boardMatchedScale * 0.84f
                        }
                        modalEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(topXDp * dpM, 36f * dpM, modalForwardMeters))
                            setQuaternion(EulerAngles(0f, topYawDeg, 0f).toQuat())
                            scaleVector = Vector3(modalScale, modalScale, modalScale)
                        }
                    } else if (holder.settingsModalAttached) {
                        galleryRoot.removeChild(modalEnt)
                        holder.settingsModalAttached = false
                    }
                }

                // C2. 以用户水平锚点为中心、严格重力水平的 360° 空间卡片环绕基准系（θ=0° 处恰好与前方 galleryOriginPos 重合，>20 张时等距环绕用户四周）
                val anchorDistMeters = holder.userDistanceToGalleryMeters.coerceIn(1.15f, 2.85f)
                val qDpMicro = (dpM * 1_000_000f).roundToInt()
                if (abs(holder.liveDpMicroMState.intValue - qDpMicro) >= 12) {
                    holder.liveDpMicroMState.intValue = qDpMicro
                }
                val qDistMm = (anchorDistMeters * 1000f).roundToInt()
                if (abs(holder.liveAnchorDistMmState.intValue - qDistMm) >= 15) {
                    holder.liveAnchorDistMmState.intValue = qDistMm
                }
                val galleryYawRad = Math.toRadians(holder.galleryYawDeg.toDouble())
                val ringCenterPos = Vector3(
                    holder.galleryOriginPos.x + sin(galleryYawRad).toFloat() * anchorDistMeters,
                    holder.galleryOriginPos.y,
                    holder.galleryOriginPos.z + cos(galleryYawRad).toFloat() * anchorDistMeters,
                )
                cardsRingRoot.components[TransformComponent::class.java]?.apply {
                    setPosition(ringCenterPos)
                    setQuaternion(EulerAngles(0f, holder.galleryYawDeg, 0f).toQuat())
                }

                // 自选股 1..126 张交错空间排布：
                // - <= 20 张：严格锁定在正前方扇区内错缝交错排布（不向两侧/背后溢出）；
                // - > 20 张：自动以用户所在位置为圆心向左右及背后平滑扩展，形成等距错缝交错的环绕画廊。
                val cardUserScale = layoutCfg.watchlistCardScale.coerceIn(0.55f, 1.60f)
                val frontMaxCols = layoutCfg.watchlistMaxCols.coerceIn(3, 7)
                val layoutCacheKey = WatchlistLayoutCacheKey(
                    totalStocks = totalStocks,
                    cardLayout = layoutCfg.watchlistCardLayout,
                    frontMaxCols = frontMaxCols,
                    cardScaleMilli = (cardUserScale * 1000f).roundToInt(),
                    colGapHalfDp = (layoutCfg.watchlistColGapDp * 2f).roundToInt(),
                    rowGapHalfDp = (layoutCfg.watchlistRowGapDp * 2f).roundToInt(),
                    offsetYHalfDp = (layoutCfg.watchlistOffsetYDp * 2f).roundToInt(),
                    offsetZMm = (layoutCfg.watchlistOffsetZCm * 10f).roundToInt(),
                    topYHalfDp = (topYUpDp * 2f).roundToInt(),
                    dpMicroM = (dpM * 1_000_000f).roundToInt(),
                    anchorDistMm = (anchorDistMeters * 1000f).roundToInt(),
                )
                if (holder.cachedWatchlistLayoutKey != layoutCacheKey) {
                    holder.cachedWatchlistPoses = computeWatchlistSpatialLayout(
                        totalStocks = totalStocks,
                        layoutCfg = layoutCfg,
                        topYUpDp = topYUpDp,
                        dpM = dpM,
                        anchorDistMeters = anchorDistMeters,
                    )
                    holder.cachedWatchlistLayoutKey = layoutCacheKey
                }

                val poses = holder.cachedWatchlistPoses
                val attachReadyLimit = min(
                    min(totalStocks, poses.size),
                    holder.allocatedWatchlistSlotsCount.coerceIn(0, MAX_WATCHLIST_SLOTS),
                )
                val eyeYInRing = (holder.lastEyeScenePos.y - holder.galleryOriginPos.y).coerceIn(-0.40f, 0.65f)

                for (slotIdx in 0 until MAX_WATCHLIST_SLOTS) {
                    val wrapEnt = holder.watchlistSlotWrappers[slotIdx]
                    if (slotIdx >= attachReadyLimit || !holder.watchlistSlotPanelAttached[slotIdx]) {
                        if (holder.watchlistSlotInScene[slotIdx]) {
                            cardsRingRoot.removeChild(wrapEnt)
                            holder.watchlistSlotInScene[slotIdx] = false
                            holder.watchlistSlotPosInit[slotIdx] = false
                        }
                        continue
                    }
                    if (!holder.watchlistSlotInScene[slotIdx]) {
                        cardsRingRoot.addChild(wrapEnt)
                        holder.watchlistSlotInScene[slotIdx] = true
                        holder.watchlistSlotNeedsApply[slotIdx] = true
                    }

                    val pose = poses[slotIdx]
                    val slotKey = slotKeys[slotIdx]
                    val isFocusedStock = holder.selectedSlotKey == slotKey
                    val inFrontReportCone = abs(pose.angleDeg) < 54f
                    val radialPullCloserDp = when {
                        holder.hasReportOpen && inFrontReportCone && !isFocusedStock -> -95f
                        holder.hasReportOpen && inFrontReportCone && isFocusedStock -> -55f
                        isFocusedStock -> +34f
                        hasDeckOpen && inFrontReportCone -> -30f
                        else -> 0f
                    }
                    val slotRadius = (pose.baseRadiusMeters - radialPullCloserDp * dpM).coerceAtLeast(0.75f)
                    val dragOff = holder.watchlistSlotDragOffset[slotIdx]
                    val targetY = pose.localY
                    val targetScale = holder.stockBaseScale * cardUserScale * when {
                        holder.hasReportOpen && inFrontReportCone -> 0.94f
                        isFocusedStock -> 1.04f
                        hasDeckOpen && inFrontReportCone -> 0.96f
                        else -> 1.0f
                    }

                    // 沿柱面极坐标 (angle, radius, y) 插值滑行，切换 20->99 环绕时卡片沿圆周丝滑环绕展开，绝不穿脸横切
                    val lerpT = (dt * 11f).coerceAtMost(1f)
                    if (!holder.watchlistSlotPosInit[slotIdx]) {
                        // 入场波浪：从稍远处、极小尺寸起始，按偏离正前方的角度依次浮现
                        holder.watchlistSlotCurAngleDeg[slotIdx] = pose.angleDeg
                        holder.watchlistSlotCurRadius[slotIdx] = slotRadius + 0.10f
                        holder.watchlistSlotCurY[slotIdx] = targetY - 0.02f
                        holder.watchlistSlotScale[slotIdx] = targetScale * 0.001f
                        holder.watchlistSlotRevealAtSec[slotIdx] = holder.elapsedSec +
                            (min(abs(pose.angleDeg), 180f) / 180f) * 0.45f + (slotIdx % 3) * 0.03f
                        holder.watchlistSlotPosInit[slotIdx] = true
                        holder.watchlistSlotNeedsApply[slotIdx] = true
                    } else if (holder.elapsedSec >= holder.watchlistSlotRevealAtSec[slotIdx]) {
                        // 点选轻弹：选中瞬间放大到 1.08 倍后自然回落到选中尺寸
                        if (isFocusedStock && holder.lastPopSlotKey != slotKey) {
                            holder.lastPopSlotKey = slotKey
                            holder.watchlistSlotScale[slotIdx] = targetScale * 1.08f
                        }
                        val curAng = holder.watchlistSlotCurAngleDeg[slotIdx]
                        holder.watchlistSlotCurAngleDeg[slotIdx] = wrapSignedDeg180(
                            curAng + shortestAngleDeltaDeg(curAng, pose.angleDeg) * lerpT
                        )
                        holder.watchlistSlotCurRadius[slotIdx] += (slotRadius - holder.watchlistSlotCurRadius[slotIdx]) * lerpT
                        holder.watchlistSlotCurY[slotIdx] += (targetY - holder.watchlistSlotCurY[slotIdx]) * lerpT
                        holder.watchlistSlotScale[slotIdx] += (targetScale - holder.watchlistSlotScale[slotIdx]) * lerpT
                    }

                    val curAngDeg = holder.watchlistSlotCurAngleDeg[slotIdx]
                    val curAngRad = Math.toRadians(curAngDeg.toDouble())
                    val curRad = holder.watchlistSlotCurRadius[slotIdx]
                    val curY = holder.watchlistSlotCurY[slotIdx]
                    val fx = curRad * sin(curAngRad).toFloat() + dragOff.x
                    val fy = curY + dragOff.y
                    val fz = -curRad * cos(curAngRad).toFloat() + dragOff.z

                    val dyFromEye = curY - eyeYInRing
                    val localPitchDeg = (
                        Math.toDegrees(atan2(dyFromEye.toDouble(), curRad.toDouble())).toFloat() * 0.34f
                    ).coerceIn(-13f, 9f)
                    val finalScale = holder.watchlistSlotScale[slotIdx]

                    // 卡片已静止到位（位移 < 0.4mm、角度 < 0.05°、俯仰 < 0.25°、缩放 < 0.08%）时跳过写入
                    val needApply = holder.watchlistSlotNeedsApply[slotIdx] ||
                        abs(fx - holder.watchlistSlotAppliedX[slotIdx]) > 0.0004f ||
                        abs(fy - holder.watchlistSlotAppliedY[slotIdx]) > 0.0004f ||
                        abs(fz - holder.watchlistSlotAppliedZ[slotIdx]) > 0.0004f ||
                        abs(curAngDeg - holder.watchlistSlotAppliedAngle[slotIdx]) > 0.05f ||
                        abs(localPitchDeg - holder.watchlistSlotAppliedPitch[slotIdx]) > 0.25f ||
                        abs(finalScale - holder.watchlistSlotAppliedScale[slotIdx]) > 0.0008f
                    if (needApply) {
                        val yawQuat = EulerAngles(0f, -curAngDeg, 0f).toQuat()
                        val pitchQuat = EulerAngles(localPitchDeg, 0f, 0f).toQuat()
                        val finalQuat = mulQuat(yawQuat, pitchQuat)
                        wrapEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(fx, fy, fz))
                            setQuaternion(finalQuat)
                            scaleVector = Vector3(finalScale, finalScale, finalScale)
                        }
                        holder.watchlistSlotAppliedX[slotIdx] = fx
                        holder.watchlistSlotAppliedY[slotIdx] = fy
                        holder.watchlistSlotAppliedZ[slotIdx] = fz
                        holder.watchlistSlotAppliedAngle[slotIdx] = curAngDeg
                        holder.watchlistSlotAppliedPitch[slotIdx] = localPitchDeg
                        holder.watchlistSlotAppliedScale[slotIdx] = finalScale
                        holder.watchlistSlotNeedsApply[slotIdx] = false
                    }
                }
                if (holder.selectedSlotKey == null) {
                    holder.lastPopSlotKey = null
                }

                // D. 推进「开掌悬空轻拂」翻页引擎 + 「食指入盒下压触发」状态机 + 点击包围盒渲染
                val cfg = AirFlickLiveTuning.config
                if (hasDeckOpen &&
                    (abs(cfg.deckBaseDistanceMeters - holder.lastAppliedBaseDist) > 0.002f ||
                        abs(cfg.deckBelowEyeMeters - holder.lastAppliedBelowEye) > 0.002f)
                ) {
                    holder.updateNearDeckAnchorCentered(snapImmediately = false)
                }
                val deckGoalReveal = if (hasDeckOpen && holder.activeCardCount > 0) 1f else 0f
                holder.deckRevealProgress += (deckGoalReveal - holder.deckRevealProgress) * (dt * 12f).coerceAtMost(1f)

                if (holder.deckRevealProgress > 0.01f && holder.activeCardCount > 0) {
                    val deckLerp = (dt * 10f).coerceAtMost(1f)
                    holder.deckCurrentPos = Vector3(
                        holder.deckCurrentPos.x + (holder.deckTargetPos.x - holder.deckCurrentPos.x) * deckLerp,
                        holder.deckCurrentPos.y + (holder.deckTargetPos.y - holder.deckCurrentPos.y) * deckLerp,
                        holder.deckCurrentPos.z + (holder.deckTargetPos.z - holder.deckCurrentPos.z) * deckLerp,
                    )
                    holder.deckCurrentYawDeg += shortestAngleDeltaDeg(holder.deckCurrentYawDeg, holder.deckTargetYawDeg) * deckLerp

                    nearDeckRoot.components[TransformComponent::class.java]?.apply {
                        setPosition(holder.deckCurrentPos)
                        setQuaternion(EulerAngles(0f, holder.deckCurrentYawDeg, 0f).toQuat())
                    }

                    val liveHandSnap = runCatching { handProvider?.latestData }.getOrNull() ?: holder.latestHandData
                    val deckLocalConverter: ((Vector3) -> Vector3)? = if (holder.hasValidHmd) {
                        { worldPt -> nearDeckRoot.convertPositionFrom(worldPt, null) }
                    } else null

                    holder.airFlickEngine.step(
                        dtRaw = dt,
                        nowMs = nowMs,
                        worldToDeckLocal = deckLocalConverter,
                        handData = liveHandSnap,
                        cfg = cfg,
                    )
                    val ctrlAct = holder.latestControllerAction
                    if (ctrlAct != null) {
                        val rStickX = ctrlAct.right?.thumbstickValue?.x ?: 0f
                        val lStickX = ctrlAct.left?.thumbstickValue?.x ?: 0f
                        val stickX = if (abs(rStickX) >= abs(lStickX)) rStickX else lStickX
                        holder.airFlickEngine.stepControllerThumbstick(stickX, nowMs, cfg)
                    }

                    val isCarouselBusy = holder.airFlickEngine.phase == OpenHandAirFlickEngine.ClutchPhase.STROKE_ACTIVE ||
                        abs(holder.airFlickEngine.currentVelocity) > 0.35f ||
                        abs(holder.airFlickEngine.currentPos - holder.airFlickEngine.targetIndex.toFloat()) > 0.16f

                    val focusedIdx = holder.airFlickEngine.targetIndex.coerceIn(0, holder.activeCardCount - 1)
                    holder.downPressEngine.step(
                        dtRaw = dt,
                        nowMs = nowMs,
                        worldToDeckLocal = deckLocalConverter,
                        handData = liveHandSnap,
                        focusedCardIndex = focusedIdx,
                        isCarouselBusy = isCarouselBusy,
                        cfg = cfg,
                    )

                    if (holder.handInHotzoneState.value != holder.airFlickEngine.anyHandInHotzone) {
                        holder.handInHotzoneState.value = holder.airFlickEngine.anyHandInHotzone
                    }
                    if (holder.focusedSlotIndexState.intValue != focusedIdx) {
                        holder.focusedSlotIndexState.intValue = focusedIdx
                    }

                    val fingerInTap = holder.downPressEngine.anyFingerInTapBox
                    if (holder.tapFingerInBoxState.value != fingerInTap) {
                        holder.tapFingerInBoxState.value = fingerInTap
                    }
                    val flashOn = holder.downPressEngine.isTriggerFlashActive(nowMs)
                    if (holder.tapTriggerFlashState.value != flashOn) {
                        holder.tapTriggerFlashState.value = flashOn
                    }
                    val quantizedTravelMm = (holder.downPressEngine.activeDownTravelMeters * 500f).roundToInt() * 2
                    if (holder.tapDownTravelMmState.intValue != quantizedTravelMm) {
                        holder.tapDownTravelMmState.intValue = quantizedTravelMm
                    }

                    val reveal = holder.deckRevealProgress.coerceIn(0f, 1f)
                    val centerDist = (cfg.deckBaseDistanceMeters - cfg.focusForwardPopMeters).coerceAtLeast(0.18f)
                    val gazePitchDeg = Math.toDegrees(atan2(cfg.deckBelowEyeMeters.toDouble(), centerDist.toDouble())).toFloat()
                    val deckPitchDeg = (gazePitchDeg * 0.70f).coerceIn(-28f, -8f)
                    val pitchUpRad = Math.toRadians((-deckPitchDeg).toDouble())
                    val hdrPlaneOffset = 0.106
                    val hdrY = (hdrPlaneOffset * cos(pitchUpRad)).toFloat()
                    val hdrZ = cfg.focusForwardPopMeters - (hdrPlaneOffset * sin(pitchUpRad)).toFloat()
                    val hdrPitchDeg = (deckPitchDeg * 0.50f).coerceIn(-14f, -4f)

                    holder.nearHeaderEntity?.let { hdrEnt ->
                        if (!holder.nearHeaderAttached) {
                            nearDeckRoot.addChild(hdrEnt)
                            holder.nearHeaderAttached = true
                        }
                        val hdrScale = (holder.nearCardBaseScale * 0.74f * (0.90f + 0.10f * reveal)).coerceAtLeast(0.01f)
                        hdrEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(0f, hdrY, hdrZ))
                            setQuaternion(EulerAngles(hdrPitchDeg, 0f, 0f).toQuat())
                            scaleVector = Vector3(hdrScale, hdrScale, hdrScale)
                        }
                    }

                    // D1. 挥手翻页包围盒（52×28×12cm，仅调节挥手参数后的 3.5 秒预览期内显示）
                    val remOutlineMs = holder.boxOutlineVisibleUntilMs - nowMs
                    val wireRoot = holder.hotzoneWireRoot
                    val wireEdges = holder.hotzoneWireEdges
                    if (remOutlineMs > 0L && wireRoot != null && wireEdges != null) {
                        if (!holder.hotzoneWireAttached) {
                            nearDeckRoot.addChild(wireRoot)
                            holder.hotzoneWireAttached = true
                        }
                        val b = cfg.computeHotzoneLocalBounds()
                        updateWireframeBoxEdges(wireEdges, b, 0.0022f)
                        val fadeFactor = (remOutlineMs.toFloat() / 450f).coerceIn(0f, 1f) * reveal
                        val handInside = holder.airFlickEngine.anyHandInHotzone
                        holder.hotzoneWireMat?.apply {
                            if (handInside) {
                                setBaseColor(Color4(0.32f, 0.84f, 1.00f, 1f))
                                setOpacity((0.95f * fadeFactor).coerceIn(0f, 1f))
                            } else {
                                setBaseColor(Color4(0.55f, 0.70f, 0.62f, 1f))
                                setOpacity((0.64f * fadeFactor).coerceIn(0f, 1f))
                            }
                        }
                    } else if (holder.hotzoneWireAttached && wireRoot != null) {
                        nearDeckRoot.removeChild(wireRoot)
                        holder.hotzoneWireAttached = false
                    }

                    // D2. 中心焦点卡「食指下压触发」3D 包围盒（默认已固化隐藏，仅开启常显时渲染）
                    val tapRootEnt = holder.tapWireRoot
                    val tapEdgesArr = holder.tapWireEdges
                    val showTapWire = cfg.tapBoxPersistentVisible || (holder.tapOutlineVisibleUntilMs > nowMs)
                    if (showTapWire && tapRootEnt != null && tapEdgesArr != null) {
                        if (!holder.tapWireAttached) {
                            nearDeckRoot.addChild(tapRootEnt)
                            holder.tapWireAttached = true
                        }
                        val tb = cfg.computeCenterTapLocalBounds()
                        val tapEdgeThickness = when {
                            flashOn -> 0.0032f
                            fingerInTap -> 0.0024f
                            else -> 0.0020f
                        }
                        updateWireframeBoxEdges(tapEdgesArr, tb, tapEdgeThickness)
                        holder.tapWireMat?.apply {
                            when {
                                flashOn -> {
                                    // 触发成功瞬间：高亮翡翠绿闪烁
                                    setBaseColor(Color4(0.12f, 0.98f, 0.54f, 1f))
                                    setOpacity((1.0f * reveal).coerceIn(0f, 1f))
                                }
                                holder.downPressEngine.anyFingerArmedInBox -> {
                                    // 食指已入盒（上膛下压态）：清透天青色
                                    setBaseColor(Color4(0.18f, 0.82f, 1.00f, 1f))
                                    setOpacity((0.94f * reveal).coerceIn(0f, 1f))
                                }
                                fingerInTap -> {
                                    // 已触底保持态（抬指复位后重新上膛）：柔和薄荷青
                                    setBaseColor(Color4(0.32f, 0.86f, 0.70f, 1f))
                                    setOpacity((0.78f * reveal).coerceIn(0f, 1f))
                                }
                                else -> {
                                    // 待命常显态：琥珀暖金轮廓
                                    setBaseColor(Color4(0.96f, 0.70f, 0.22f, 1f))
                                    setOpacity((0.62f * reveal).coerceIn(0f, 1f))
                                }
                            }
                        }

                        // 实时 3D 食指尖光球（靠近或进入点击盒时显现，直观反馈指尖与盒面相对位置）
                        val fingerPos = holder.downPressEngine.activeFingerDeckPos
                        val dotEnt = holder.tapFingerDotEntity
                        if (fingerPos != null && dotEnt != null) {
                            if (!holder.tapFingerDotAttached) {
                                nearDeckRoot.addChild(dotEnt)
                                holder.tapFingerDotAttached = true
                            }
                            dotEnt.components[TransformComponent::class.java]?.setPosition(fingerPos)
                            holder.tapFingerDotMat?.apply {
                                when {
                                    flashOn -> {
                                        setBaseColor(Color4(0.12f, 0.98f, 0.54f, 1f))
                                        setOpacity(1.0f * reveal)
                                    }
                                    fingerInTap -> {
                                        setBaseColor(Color4(0.18f, 0.82f, 1.00f, 1f))
                                        setOpacity(0.96f * reveal)
                                    }
                                    else -> {
                                        setBaseColor(Color4(0.96f, 0.70f, 0.22f, 1f))
                                        setOpacity(0.72f * reveal)
                                    }
                                }
                            }
                        } else if (holder.tapFingerDotAttached && dotEnt != null) {
                            nearDeckRoot.removeChild(dotEnt)
                            holder.tapFingerDotAttached = false
                        }

                        // 食指入盒后，在点击盒前表面实时标出向下触发横线（指尖光点压过该横线即触发！）
                        val triggerY = holder.downPressEngine.activeTriggerPlaneY
                        val barEnt = holder.tapTargetBarEntity
                        if (triggerY != null && barEnt != null) {
                            if (!holder.tapTargetBarAttached) {
                                nearDeckRoot.addChild(barEnt)
                                holder.tapTargetBarAttached = true
                            }
                            barEnt.components[TransformComponent::class.java]?.apply {
                                setPosition(Vector3(tb.centerX, triggerY, tb.maxZ))
                                scaleVector = Vector3(
                                    (tb.sizeX - 0.008f).coerceAtLeast(0.03f),
                                    0.0025f,
                                    0.0025f,
                                )
                            }
                            holder.tapTargetBarMat?.apply {
                                if (flashOn || !holder.downPressEngine.anyFingerArmedInBox) {
                                    setBaseColor(Color4(0.12f, 0.98f, 0.54f, 1f))
                                    setOpacity(0.98f * reveal)
                                } else {
                                    setBaseColor(Color4(1.00f, 0.56f, 0.24f, 1f))
                                    setOpacity(0.90f * reveal)
                                }
                            }
                        } else if (holder.tapTargetBarAttached && barEnt != null) {
                            nearDeckRoot.removeChild(barEnt)
                            holder.tapTargetBarAttached = false
                        }
                    } else {
                        if (holder.tapWireAttached && tapRootEnt != null) {
                            nearDeckRoot.removeChild(tapRootEnt)
                            holder.tapWireAttached = false
                        }
                        if (holder.tapFingerDotAttached) {
                            holder.tapFingerDotEntity?.let { nearDeckRoot.removeChild(it) }
                            holder.tapFingerDotAttached = false
                        }
                        if (holder.tapTargetBarAttached) {
                            holder.tapTargetBarEntity?.let { nearDeckRoot.removeChild(it) }
                            holder.tapTargetBarAttached = false
                        }
                    }

                    // D3. 更新三卡空间变换（中心卡叠加物理机械键程下沉 pressSinkY）
                    for (i in 0 until MAX_NEAR_CARD_SLOTS) {
                        val slotEnt = holder.cardSlotWrappers[i]
                        if (i >= holder.activeCardCount) {
                            if (holder.cardSlotInScene[i]) {
                                nearDeckRoot.removeChild(slotEnt)
                                holder.cardSlotInScene[i] = false
                            }
                            continue
                        }
                        val arcPose = holder.airFlickEngine.computeArcCardPose(
                            index = i,
                            baseScale = holder.nearCardBaseScale,
                            deckTiltPitchDeg = deckPitchDeg,
                            cfg = cfg,
                        )
                        if (!arcPose.isVisible) {
                            if (holder.cardSlotInScene[i]) {
                                nearDeckRoot.removeChild(slotEnt)
                                holder.cardSlotInScene[i] = false
                            }
                            continue
                        }
                        if (!holder.cardSlotInScene[i]) {
                            nearDeckRoot.addChild(slotEnt)
                            holder.cardSlotInScene[i] = true
                        }
                        val effScale = (arcPose.scaleFactor * (0.90f + 0.10f * reveal)).coerceAtLeast(0.001f)
                        val dropY = (1f - reveal) * -0.045f
                        val pressSinkY = if (i == focusedIdx) {
                            -(holder.downPressEngine.pressProgress * 0.012f)
                        } else {
                            0f
                        }
                        slotEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(
                                Vector3(
                                    arcPose.localPosition.x,
                                    arcPose.localPosition.y + dropY + pressSinkY,
                                    arcPose.localPosition.z,
                                )
                            )
                            setQuaternion(arcPose.localRotation)
                            scaleVector = Vector3(effScale, effScale, effScale)
                        }
                        val nextAlpha = (arcPose.visualAlpha * reveal).coerceIn(0f, 1f)
                        if (abs(holder.cardSlotAlphaStates[i].floatValue - nextAlpha) > 0.012f) {
                            holder.cardSlotAlphaStates[i].floatValue = nextAlpha
                        }
                    }
                } else {
                    if (holder.handInHotzoneState.value) holder.handInHotzoneState.value = false
                    if (holder.tapFingerInBoxState.value) holder.tapFingerInBoxState.value = false
                    if (holder.tapTriggerFlashState.value) holder.tapTriggerFlashState.value = false
                    if (holder.tapDownTravelMmState.intValue != 0) holder.tapDownTravelMmState.intValue = 0

                    if (holder.nearHeaderAttached) {
                        holder.nearHeaderEntity?.let { nearDeckRoot.removeChild(it) }
                        holder.nearHeaderAttached = false
                    }
                    if (holder.hotzoneWireAttached) {
                        holder.hotzoneWireRoot?.let { nearDeckRoot.removeChild(it) }
                        holder.hotzoneWireAttached = false
                    }
                    if (holder.tapWireAttached) {
                        holder.tapWireRoot?.let { nearDeckRoot.removeChild(it) }
                        holder.tapWireAttached = false
                    }
                    if (holder.tapFingerDotAttached) {
                        holder.tapFingerDotEntity?.let { nearDeckRoot.removeChild(it) }
                        holder.tapFingerDotAttached = false
                    }
                    if (holder.tapTargetBarAttached) {
                        holder.tapTargetBarEntity?.let { nearDeckRoot.removeChild(it) }
                        holder.tapTargetBarAttached = false
                    }
                    for (i in 0 until MAX_NEAR_CARD_SLOTS) {
                        if (holder.cardSlotInScene[i]) {
                            nearDeckRoot.removeChild(holder.cardSlotWrappers[i])
                            holder.cardSlotInScene[i] = false
                        }
                    }
                }

                // E. 深度推演研报卷宗：支持实时调节大小、远近距离、上下高度、俯仰倾角与左右微偏
                val repEnt = holder.reportEntity
                if (repEnt != null) {
                    if (holder.hasReportOpen) {
                        if (!holder.reportAttached) {
                            nearDeckRoot.addChild(repEnt)
                            holder.reportAttached = true
                        }
                        val repScale = holder.reportBaseScale * layoutCfg.reportScale.coerceIn(0.50f, 1.75f)
                        val localRepX = layoutCfg.reportOffsetXMeters
                        val localRepY = layoutCfg.reportEyeOffsetYMeters - cfg.deckBelowEyeMeters
                        val localRepZ = cfg.deckBaseDistanceMeters - layoutCfg.reportDistanceMeters
                        repEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(localRepX, localRepY, localRepZ))
                            setQuaternion(EulerAngles(layoutCfg.reportPitchDeg, 0f, 0f).toQuat())
                            scaleVector = Vector3(repScale, repScale, repScale)
                        }
                    } else if (holder.reportAttached) {
                        nearDeckRoot.removeChild(repEnt)
                        holder.reportAttached = false
                    }
                }
            }
        },
        update = { _, attachments ->
            // 显式订阅 attachmentBindTick，确保首帧 AttachmentPanel 子组合就绪后必定触发 update 完成实体挂载
            @Suppress("UNUSED_VARIABLE")
            val bindPulse = attachmentBindTick
            val galleryRoot = holder.galleryRoot ?: return@SpatialView

            // 1. 绑定原位置顶部 [ 自选 | 推演 ] 导航面板、右侧轻量工具胶囊及调参抽屉实体
            if (!holder.topHudAttached) {
                attachments.entity("stage_top_hud")?.let { hudEnt ->
                    galleryRoot.addChild(hudEnt)
                    holder.topHudEntity = hudEnt
                    holder.topHudAttached = true
                }
            }
            if (!holder.utilityHudAttached) {
                attachments.entity("stage_utility_hud")?.let { utilEnt ->
                    galleryRoot.addChild(utilEnt)
                    holder.utilityHudEntity = utilEnt
                    holder.utilityHudAttached = true
                }
            }
            if (holder.settingsModalEntity == null) {
                holder.settingsModalEntity = attachments.entity("stage_settings_modal")
            }

            // 2. 按需绑定高水位池内已分配的自选股悬浮空间组件实体（最高支持 99 张）
            val allocCount = holder.allocatedWatchlistSlotsCount.coerceIn(0, MAX_WATCHLIST_SLOTS)
            for (i in 0 until allocCount) {
                if (!holder.watchlistSlotPanelAttached[i]) {
                    attachments.entity("wl_slot_$i")?.let { panelEnt ->
                        holder.watchlistSlotWrappers[i].addChild(panelEnt)
                        holder.watchlistSlotPanelAttached[i] = true
                    }
                }
            }

            // 3. 绑定近景推演卡微标题与卡片槽位实体
            if (holder.nearHeaderEntity == null) {
                holder.nearHeaderEntity = attachments.entity("near_deck_header")
            }
            for (i in 0 until MAX_NEAR_CARD_SLOTS) {
                if (!holder.cardSlotPanelAttached[i]) {
                    attachments.entity("near_card_slot_$i")?.let { cardPanelEnt ->
                        holder.cardSlotWrappers[i].addChild(cardPanelEnt)
                        holder.cardSlotPanelAttached[i] = true
                    }
                }
            }

            // 4. 绑定 3D 研报卷宗实体
            if (holder.reportEntity == null) {
                holder.reportEntity = attachments.entity("debate_stage_report")
            }
        },
    )
}

@Composable
private fun FullSpaceStageSettingsButton(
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
private fun StageLayoutLiveTuningBar(
    activeTuningTab: Int,
    realWatchlistCount: Int,
    displayedCardCount: Int,
    onSelectTuningTab: (Int) -> Unit,
    onEnsureReportVisible: () -> Unit,
) {
    val cfg = DebateStageLayoutTuning.config

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xF522232A))
            .border(1.dp, Color(0x36FFFFFF), RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        // 顶部简洁模式切换栏（已隐去先前标定完成的挥手与点击盒参数，仅展示当前布局调参）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HudActionCapsule(
                label = "🗂 自选卡片排布",
                active = activeTuningTab == 0,
                onClick = { onSelectTuningTab(0) },
            )
            HudActionCapsule(
                label = "📄 推演内容页面",
                active = activeTuningTab == 1,
                onClick = { onSelectTuningTab(1) },
            )

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(AppColors.borderStrong)
            )

            val summaryText = if (activeTuningTab == 0) {
                val zoneTag = if (displayedCardCount <= FRONT_ZONE_MAX_CARDS) "正前方≤3排交错" else "360°环绕3排交错"
                "当前 $displayedCardCount/99 张 ($zoneTag) · 缩放 ${String.format(Locale.US, "%.2fx", cfg.watchlistCardScale)} · 间距 ${cfg.watchlistColGapDp.roundToInt()}×${cfg.watchlistRowGapDp.roundToInt()} dp"
            } else {
                val physWidthCm = (65.5f * cfg.reportScale).roundToInt()
                "报告宽 ~${physWidthCm}cm · 距眼 ${(cfg.reportDistanceMeters * 100f).roundToInt()}cm · 高度 ${String.format(Locale.US, "%+.1fcm", cfg.reportEyeOffsetYMeters * 100f)}"
            }
            Text(
                text = summaryText,
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                ),
                color = Color(0xFFD0D2DC),
                maxLines = 1,
            )
        }

        if (activeTuningTab == 0) {
            val baseCount = (cfg.overrideCardCount ?: realWatchlistCount.coerceAtLeast(1)).coerceIn(1, MAX_WATCHLIST_SLOTS)
            val bgLabel = when (cfg.watchlistCardBgStyle) {
                1 -> "底色: 微透顶栏"
                2 -> "底色: 深灰炭"
                else -> "底色: 同顶栏"
            }
            // 【自选卡片排布 · 第 1 行】1..99 数量步进（含 ±10 快调 + 一键档位）、底色切换与重置
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CardCountFastStepper(
                    count = baseCount,
                    onChange = { next ->
                        DebateStageLayoutTuning.config = cfg.copy(
                            overrideCardCount = next.coerceIn(1, MAX_WATCHLIST_SLOTS)
                        )
                    },
                )
                listOf(9, 20, 36, 60, 99).forEach { preset ->
                    HudActionCapsule(
                        label = "${preset}张",
                        active = baseCount == preset && cfg.overrideCardCount != null,
                        onClick = {
                            DebateStageLayoutTuning.config = cfg.copy(overrideCardCount = preset)
                        },
                    )
                }
                HudActionCapsule(
                    label = bgLabel,
                    emphasized = cfg.watchlistCardBgStyle == 0,
                    onClick = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistCardBgStyle = (cfg.watchlistCardBgStyle + 1) % 3
                        )
                    },
                )
                if (cfg.overrideCardCount != null) {
                    HudActionCapsule(
                        label = "真实($realWatchlistCount)",
                        onClick = {
                            DebateStageLayoutTuning.config = cfg.copy(overrideCardCount = null)
                        },
                    )
                }
                HudActionCapsule(
                    label = "重置",
                    onClick = { DebateStageLayoutTuning.resetWatchlistLayout() },
                )
            }

            // 【自选卡片排布 · 第 2 行】卡片大小、前方单排上限、整体高度、横向间距、纵向行距与前后远近
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TuningStepperItem(
                    title = "卡片大小",
                    valueText = String.format(Locale.US, "%.2fx", cfg.watchlistCardScale),
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistCardScale = (cfg.watchlistCardScale - 0.05f).coerceIn(0.55f, 1.50f)
                        )
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistCardScale = (cfg.watchlistCardScale + 0.05f).coerceIn(0.55f, 1.50f)
                        )
                    },
                )
                if (baseCount <= FRONT_ZONE_MAX_CARDS) {
                    TuningStepperItem(
                        title = "前方单排",
                        valueText = "${cfg.watchlistMaxCols} 张",
                        onMinus = {
                            DebateStageLayoutTuning.config = cfg.copy(
                                watchlistMaxCols = (cfg.watchlistMaxCols - 1).coerceIn(3, 6)
                            )
                        },
                        onPlus = {
                            DebateStageLayoutTuning.config = cfg.copy(
                                watchlistMaxCols = (cfg.watchlistMaxCols + 1).coerceIn(3, 6)
                            )
                        },
                    )
                }
                TuningStepperItem(
                    title = "高度",
                    valueText = String.format(Locale.US, "%+.0f dp", cfg.watchlistOffsetYDp),
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistOffsetYDp = (cfg.watchlistOffsetYDp - 14f).coerceIn(-260f, 180f)
                        )
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistOffsetYDp = (cfg.watchlistOffsetYDp + 14f).coerceIn(-260f, 180f)
                        )
                    },
                )
                TuningStepperItem(
                    title = "横距",
                    valueText = "${cfg.watchlistColGapDp.roundToInt()} dp",
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistColGapDp = (cfg.watchlistColGapDp - 8f).coerceIn(8f, 168f)
                        )
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistColGapDp = (cfg.watchlistColGapDp + 8f).coerceIn(8f, 168f)
                        )
                    },
                )
                TuningStepperItem(
                    title = "行距",
                    valueText = "${cfg.watchlistRowGapDp.roundToInt()} dp",
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistRowGapDp = (cfg.watchlistRowGapDp - 8f).coerceIn(8f, 152f)
                        )
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistRowGapDp = (cfg.watchlistRowGapDp + 8f).coerceIn(8f, 152f)
                        )
                    },
                )
                TuningStepperItem(
                    title = "远近",
                    valueText = String.format(Locale.US, "%+.0f cm", cfg.watchlistOffsetZCm),
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistOffsetZCm = (cfg.watchlistOffsetZCm - 5f).coerceIn(-55f, 55f)
                        )
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            watchlistOffsetZCm = (cfg.watchlistOffsetZCm + 5f).coerceIn(-55f, 55f)
                        )
                    },
                )
            }
        } else {
            // 【推演内容报告页面 · 第 1 行】页面大小、远近距离、上下高度
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TuningStepperItem(
                    title = "页面大小",
                    valueText = String.format(
                        Locale.US,
                        "%.2fx (%dcm)",
                        cfg.reportScale,
                        (65.5f * cfg.reportScale).roundToInt(),
                    ),
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportScale = (cfg.reportScale - 0.05f).coerceIn(0.55f, 1.70f)
                        )
                        onEnsureReportVisible()
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportScale = (cfg.reportScale + 0.05f).coerceIn(0.55f, 1.70f)
                        )
                        onEnsureReportVisible()
                    },
                )
                TuningStepperItem(
                    title = "远近距离",
                    valueText = "${(cfg.reportDistanceMeters * 100f).roundToInt()} cm",
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportDistanceMeters = (cfg.reportDistanceMeters - 0.04f).coerceIn(0.42f, 1.65f)
                        )
                        onEnsureReportVisible()
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportDistanceMeters = (cfg.reportDistanceMeters + 0.04f).coerceIn(0.42f, 1.65f)
                        )
                        onEnsureReportVisible()
                    },
                )
                TuningStepperItem(
                    title = "上下高度",
                    valueText = String.format(Locale.US, "%+.1f cm", cfg.reportEyeOffsetYMeters * 100f),
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportEyeOffsetYMeters = (cfg.reportEyeOffsetYMeters - 0.02f).coerceIn(-0.46f, 0.36f)
                        )
                        onEnsureReportVisible()
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportEyeOffsetYMeters = (cfg.reportEyeOffsetYMeters + 0.02f).coerceIn(-0.46f, 0.36f)
                        )
                        onEnsureReportVisible()
                    },
                )
            }

            // 【推演内容报告页面 · 第 2 行】俯仰倾角、水平左右微调与重置
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TuningStepperItem(
                    title = "俯仰倾角",
                    valueText = String.format(Locale.US, "%+.1f°", cfg.reportPitchDeg),
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportPitchDeg = (cfg.reportPitchDeg - 1.5f).coerceIn(-24f, 14f)
                        )
                        onEnsureReportVisible()
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportPitchDeg = (cfg.reportPitchDeg + 1.5f).coerceIn(-24f, 14f)
                        )
                        onEnsureReportVisible()
                    },
                )
                TuningStepperItem(
                    title = "左右位置",
                    valueText = String.format(Locale.US, "%+.1f cm", cfg.reportOffsetXMeters * 100f),
                    onMinus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportOffsetXMeters = (cfg.reportOffsetXMeters - 0.02f).coerceIn(-0.42f, 0.42f)
                        )
                        onEnsureReportVisible()
                    },
                    onPlus = {
                        DebateStageLayoutTuning.config = cfg.copy(
                            reportOffsetXMeters = (cfg.reportOffsetXMeters + 0.02f).coerceIn(-0.42f, 0.42f)
                        )
                        onEnsureReportVisible()
                    },
                )
                HudActionCapsule(
                    label = "重置报告页面",
                    onClick = {
                        DebateStageLayoutTuning.resetReportLayout()
                        onEnsureReportVisible()
                    },
                )
            }
        }
    }
}

@Composable
private fun CardCountFastStepper(
    count: Int,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.bgStockCard)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = "数量",
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
            color = AppColors.textSecondary,
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x1FFFFFFF))
                .clickable { onChange((count - 10).coerceIn(1, MAX_WATCHLIST_SLOTS)) }
                .padding(horizontal = 5.5.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "-10", style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold), color = Color(0xFFD0D2DC))
        }
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(0x24FFFFFF))
                .clickable { onChange((count - 1).coerceIn(1, MAX_WATCHLIST_SLOTS)) },
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "−", style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = Color.White)
        }
        Text(
            text = "${count}张",
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            ),
            color = Color.White,
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(0x24FFFFFF))
                .clickable { onChange((count + 1).coerceIn(1, MAX_WATCHLIST_SLOTS)) },
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "+", style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = Color.White)
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x1FFFFFFF))
                .clickable { onChange((count + 10).coerceIn(1, MAX_WATCHLIST_SLOTS)) }
                .padding(horizontal = 5.5.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "+10", style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold), color = Color(0xFFD0D2DC))
        }
    }
}

@Composable
private fun TuningStepperItem(
    title: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.bgStockCard)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
            color = AppColors.textSecondary,
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(0x22FFFFFF))
                .clickable(onClick = onMinus),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "−", style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = Color.White)
        }
        Text(
            text = valueText,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
            ),
            color = Color(0xFFECECEF),
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(0x22FFFFFF))
                .clickable(onClick = onPlus),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "+", style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = Color.White)
        }
    }
}

@Composable
private fun HudActionCapsule(
    label: String,
    emphasized: Boolean = false,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val shape = RoundedCornerShape(999.dp)
    val morandiAccent = marketScreenAccentColor(0)

    val bg = when {
        emphasized -> if (hovered || pressed) Color(0xFF4C5057) else AppColors.bgStockCardActive
        active -> morandiAccent.copy(alpha = 0.28f)
        hovered || pressed -> Color(0xFF424247)
        else -> AppColors.bgStockCard
    }
    val border = when {
        emphasized || active -> morandiAccent.copy(alpha = 0.68f)
        hovered -> AppColors.borderStrong
        else -> AppColors.borderSubtle
    }

    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.5.sp,
                fontWeight = if (emphasized || active) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = Color(0xFFECECEF),
            maxLines = 1,
        )
    }
}

/**
 * 支持 3 套可选精致空间布局 (`L1 经典全景` / `L2 极简横条` / `L3 海报方卡`) 的自选股票空间卡片：
 * 固定挂载于 `280 × 180 dp` 无框透明宿主画布中心，切换布局时触发 `0` 次底层 Swapchain Resize。
 */
@Composable
private fun FloatingWatchlistStockSpatialCard(
    item: WatchlistItem,
    weeklyChart: WeeklyCardChartData?,
    layoutCfg: DebateStageLayoutConfig,
    isSelected: Boolean,
    isBackgrounded: Boolean,
    isBehindReport: Boolean = false,
    activeRun: DebateRunSnap?,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isPressed by interactionSource.collectIsPressedAsState()

    val contentAlpha by animateFloatAsState(
        targetValue = when {
            isBehindReport && !isHovered -> 0.28f
            isBackgrounded && !isHovered -> 0.82f
            else -> 1.0f
        },
        animationSpec = tween(180, easing = STAGE_EASE_OUT),
        label = "stockCardAlpha",
    )
    val pressScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.975f
            isHovered -> 1.024f
            else -> 1.0f
        },
        animationSpec = tween(140, easing = STAGE_EASE_OUT),
        label = "stockCardScale",
    )

    // 低耗动效：行情刷新且价格变动时，卡片底色轻闪一下（涨红 / 跌绿，1.1 秒淡出）。
    // 闪光只在绘制阶段读取，不触发重组；价格不变的卡片零开销。
    val priceNow = item.quote?.price
    val lastPriceRef = remember { doubleArrayOf(Double.NaN) }
    val flashUpRef = remember { booleanArrayOf(true) }
    val priceFlash = remember { Animatable(0f) }
    LaunchedEffect(priceNow) {
        val prev = lastPriceRef[0]
        if (priceNow != null) lastPriceRef[0] = priceNow
        if (priceNow != null && !prev.isNaN() && abs(priceNow - prev) > 1e-6) {
            flashUpRef[0] = priceNow > prev
            priceFlash.snapTo(1f)
            priceFlash.animateTo(0f, tween(1100, easing = STAGE_EASE_OUT))
        }
    }

    val morandiAccent = marketScreenAccentColor(0)
    val weekPred: CorridorOverlay? = item.currentWeekPrediction
    val resPrice = weekPred?.resistancePrice?.takeIf { it > 0.0 }?.toFloat()
    val supPrice = weekPred?.supportPrice?.takeIf { it > 0.0 }?.toFloat()
    val hasWeekSrOverlay = weekPred != null && (resPrice != null || supPrice != null)

    val pts = weeklyChart?.points.orEmpty()
    val hasTrueWeekly = weeklyChart?.isTrueWeeklySeries == true
    val weekBasePrice = weeklyChart?.preClose?.takeIf { it > 0f } ?: pts.firstOrNull()?.takeIf { it > 0f }
    val weekLatestPrice = item.quote?.price?.takeIf { it > 0.0 }?.toFloat() ?: pts.lastOrNull()?.takeIf { it > 0f }
    val weeklyChangePct: Double? = if (hasTrueWeekly && weekBasePrice != null && weekLatestPrice != null && weekBasePrice > 0f) {
        ((weekLatestPrice - weekBasePrice) / weekBasePrice * 100.0f).toDouble()
    } else if (item.quote?.changePct != null) {
        item.quote.changePct
    } else if (weekBasePrice != null && weekLatestPrice != null && weekBasePrice > 0f) {
        ((weekLatestPrice - weekBasePrice) / weekBasePrice * 100.0f).toDouble()
    } else {
        null
    }

    val pctVal = weeklyChangePct ?: 0.0
    val trendColor = when {
        pctVal > 0.005 -> Color(0xFFFF5E68)
        pctVal < -0.005 -> Color(0xFF32DF8D)
        else -> Color(0xFFB4B6C2)
    }

    val baseRgb = when (layoutCfg.watchlistCardBgStyle) {
        1 -> {
            // T2 炭灰磨砂 (#1C1C1E 经典顶栏同色)
            when {
                isSelected -> Color(0xFF282B34)
                isHovered -> Color(0xFF242429)
                else -> Color(0xFF1C1C1E)
            }
        }
        2 -> {
            // T3 冷钢深蓝 (#171B24 空间微冷金属玻璃)
            when {
                isSelected -> Color(0xFF232938)
                isHovered -> Color(0xFF1E2330)
                else -> Color(0xFF171B24)
            }
        }
        3 -> {
            // T4 暖调石墨 (#232327 柔和暖灰)
            when {
                isSelected -> Color(0xFF30313A)
                isHovered -> Color(0xFF2A2A30)
                else -> Color(0xFF232327)
            }
        }
        else -> {
            // T1 曜石纯黑 (#131316 visionOS 高对比通透深黑玻璃)
            when {
                isSelected -> Color(0xFF20232C)
                isHovered -> Color(0xFF1B1C22)
                else -> Color(0xFF131316)
            }
        }
    }
    val userOpacity = layoutCfg.watchlistCardOpacity.coerceIn(0.15f, 1.00f)
    val effectiveBgAlpha = when {
        isSelected -> (userOpacity + 0.08f).coerceAtMost(1.0f)
        isHovered -> (userOpacity + 0.04f).coerceAtMost(1.0f)
        else -> userOpacity
    }
    val cardBgColor = baseRgb.copy(alpha = effectiveBgAlpha)

    val cornerDp = layoutCfg.watchlistCardCornerDp.coerceIn(10f, 28f).dp
    val shape = RoundedCornerShape(cornerDp)
    val borderStyle = layoutCfg.watchlistCardBorderStyle
    val borderBrush: Brush? = when {
        isSelected -> Brush.verticalGradient(
            colors = listOf(morandiAccent.copy(alpha = 0.95f), morandiAccent.copy(alpha = 0.55f))
        )
        isHovered -> Brush.verticalGradient(
            colors = listOf(Color(0x66FFFFFF), Color(0x28FFFFFF))
        )
        borderStyle == 0 -> Brush.verticalGradient(
            // B1 顶部玻璃微高光边：上缘清亮细高光，向下自然渐隐，赋予卡片立体玻璃厚度感
            colors = listOf(Color(0x45FFFFFF), Color(0x18FFFFFF), Color(0x0DFFFFFF))
        )
        borderStyle == 1 -> Brush.verticalGradient(
            colors = listOf(AppColors.borderStrong, AppColors.borderStrong)
        )
        else -> null
    }
    val borderWidth = when {
        isSelected -> 1.5.dp
        borderStyle == 0 -> 1.dp
        borderStyle == 1 -> 0.85.dp
        else -> 0.dp
    }

    val livePriceText = (item.quote?.price ?: weekLatestPrice?.toDouble())?.let { p ->
        String.format(Locale.US, "%.2f", p)
    } ?: "--"
    val isRunning = activeRun != null && activeRun.status == "RUNNING"
    val (layoutWVal, layoutHVal) = watchlistCardBaseDimensionsDp(layoutCfg.watchlistCardLayout)

    Box(
        modifier = Modifier.size(width = STOCK_PANEL_ENVELOPE_WIDTH, height = STOCK_PANEL_ENVELOPE_HEIGHT),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = layoutWVal.dp, height = layoutHVal.dp)
                .graphicsLayer {
                    alpha = contentAlpha
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(shape)
                .background(cardBgColor)
                .drawBehind {
                    val flashA = priceFlash.value
                    if (flashA > 0.01f) {
                        drawRect(
                            color = (if (flashUpRef[0]) Color(0xFFFF5E68) else Color(0xFF32DF8D))
                                .copy(alpha = 0.20f * flashA),
                        )
                    }
                    // 极克制的顶部微弧柱面高光晕染（提升暗场玻璃精致感，绝不干扰曲线读数）
                    if (borderStyle == 0) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color(0x12FFFFFF), Color.Transparent),
                                startY = 0f,
                                endY = size.height * 0.36f,
                            )
                        )
                    }
                }
                .then(
                    if (borderBrush != null && borderWidth > 0.dp) {
                        Modifier.border(borderWidth, borderBrush, shape)
                    } else {
                        Modifier
                    }
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                )
                .semantics { contentDescription = "自选空间组件 ${item.name} ${item.symbol}" },
        ) {
            when (layoutCfg.watchlistCardLayout) {
                // =========================================================================
                // L2 · 极简横条 (264 × 96 dp)：左名码 · 中悬浮微曲线 · 右现价叠胶囊（纤薄轻盈）
                // =========================================================================
                1 -> {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 15.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(0.37f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = item.name,
                                    style = PicoTheme.typography.titleSmall.copy(
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = AppColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isRunning) {
                                    Box(
                                        modifier = Modifier
                                            .size(5.5.dp)
                                            .clip(CircleShape)
                                            .background(AppColors.accentBlue)
                                    )
                                }
                            }
                            Text(
                                text = item.symbol,
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textMuted,
                                maxLines = 1,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(0.31f)
                                .height(42.dp)
                                .padding(horizontal = 6.dp),
                        ) {
                            RefinedWeeklyCurveCanvas(
                                pts = pts,
                                preClose = weekBasePrice,
                                trendColor = trendColor,
                                hasWeekSrOverlay = hasWeekSrOverlay,
                                resPrice = resPrice,
                                supPrice = supPrice,
                                showEndpointDot = false,
                                compactStroke = true,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        Column(
                            modifier = Modifier.weight(0.32f),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = livePriceText,
                                style = PicoTheme.typography.labelLarge.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textPrimary,
                                maxLines = 1,
                            )
                            WeeklyChangePill(pctValue = weeklyChangePct, showWeekPrefix = false)
                        }
                    }
                }

                // =========================================================================
                // L3 · 海报方卡 (216 × 168 dp)：visionOS 小组件大字现价 + 底部满出血柔和波浪曲线
                // =========================================================================
                2 -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 15.dp, end = 14.dp, top = 13.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = item.name,
                                            style = PicoTheme.typography.titleSmall.copy(
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = AppColors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (isRunning) {
                                            Box(
                                                modifier = Modifier
                                                    .size(5.5.dp)
                                                    .clip(CircleShape)
                                                    .background(AppColors.accentBlue)
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.symbol,
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = AppColors.textMuted,
                                        maxLines = 1,
                                    )
                                }
                                WeeklyChangePill(pctValue = weeklyChangePct, showWeekPrefix = false)
                            }

                            Text(
                                text = livePriceText,
                                style = PicoTheme.typography.headlineSmall.copy(
                                    fontSize = 22.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textPrimary,
                                maxLines = 1,
                            )
                        }

                        RefinedWeeklyCurveCanvas(
                            pts = pts,
                            preClose = weekBasePrice,
                            trendColor = trendColor,
                            hasWeekSrOverlay = hasWeekSrOverlay,
                            resPrice = resPrice,
                            supPrice = supPrice,
                            showEndpointDot = false,
                            edgeToEdgeBleed = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp),
                        )
                    }
                }

                // =========================================================================
                // L4 · 投研精巧 (260 × 136 dp)：细分割线专业表头 + 推演走廊底纹与右缘高低微刻度
                // =========================================================================
                3 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = item.name,
                                    style = PicoTheme.typography.titleSmall.copy(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = AppColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0x16FFFFFF))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = item.symbol,
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 9.8.sp,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = AppColors.textSecondary,
                                    )
                                }
                            }

                            val pctTxt = if (weeklyChangePct == null) "--" else String.format(Locale.US, "%+.2f%%", weeklyChangePct)
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = livePriceText,
                                    style = PicoTheme.typography.labelLarge.copy(
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = AppColors.textPrimary,
                                )
                                Text(
                                    text = pctTxt,
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = trendColor,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.6.dp)
                                .background(Color(0x1AFFFFFF))
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RefinedWeeklyCurveCanvas(
                                pts = pts,
                                preClose = weekBasePrice,
                                trendColor = trendColor,
                                hasWeekSrOverlay = hasWeekSrOverlay,
                                resPrice = resPrice,
                                supPrice = supPrice,
                                drawCorridorBand = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            if (pts.size >= 2) {
                                val hiVal = resPrice ?: pts.maxOrNull()
                                val loVal = supPrice ?: pts.minOrNull()
                                Column(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(start = 8.dp),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                    horizontalAlignment = Alignment.End,
                                ) {
                                    Text(
                                        text = hiVal?.let { String.format(Locale.US, "%.2f", it) } ?: "--",
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 9.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = if (resPrice != null) Color(0xB3FF9EA3) else AppColors.textMuted,
                                    )
                                    Text(
                                        text = loVal?.let { String.format(Locale.US, "%.2f", it) } ?: "--",
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 9.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = if (supPrice != null) Color(0xB38AE6B8) else AppColors.textMuted,
                                    )
                                }
                            }
                        }
                    }
                }

                // =========================================================================
                // L1 · 经典全景 (268 × 148 dp)：精致升级版全景卡（微基准点线 + 顶部玻璃高光 + 柔光尾珠）
                // =========================================================================
                else -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .padding(start = 16.dp, end = 14.dp, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(1.5.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = item.name,
                                    style = PicoTheme.typography.titleSmall.copy(
                                        fontSize = 14.8.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = AppColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isRunning) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(AppColors.accentBlue)
                                    )
                                }
                            }
                            Text(
                                text = item.symbol,
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 10.2.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textMuted,
                                maxLines = 1,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Text(
                                text = livePriceText,
                                style = PicoTheme.typography.labelLarge.copy(
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textPrimary,
                                maxLines = 1,
                            )
                            WeeklyChangePill(pctValue = weeklyChangePct, showWeekPrefix = hasTrueWeekly)
                        }
                    }

                    RefinedWeeklyCurveCanvas(
                        pts = pts,
                        preClose = weekBasePrice,
                        trendColor = trendColor,
                        hasWeekSrOverlay = hasWeekSrOverlay,
                        resPrice = resPrice,
                        supPrice = supPrice,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, end = 16.dp, top = 50.dp, bottom = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RefinedWeeklyCurveCanvas(
    pts: List<Float>,
    preClose: Float?,
    trendColor: Color,
    hasWeekSrOverlay: Boolean,
    resPrice: Float?,
    supPrice: Float?,
    modifier: Modifier = Modifier,
    showEndpointDot: Boolean = true,
    compactStroke: Boolean = false,
    edgeToEdgeBleed: Boolean = false,
    drawCorridorBand: Boolean = false,
) {
    if (pts.size < 2) return
    // 性能：平滑序列只在数据变化时计算一次；路径/画笔在 drawWithCache 中按尺寸缓存，
    // 悬停、透明度动画或无关重组触发的重绘直接复用，不再重复抽样与贝塞尔建模。
    val smoothPts = remember(pts) { smoothWeeklySeriesForCard(pts) }
    val cachedModifier = remember(
        modifier, smoothPts, preClose, trendColor, hasWeekSrOverlay, resPrice, supPrice,
        showEndpointDot, compactStroke, edgeToEdgeBleed, drawCorridorBand,
    ) {
        modifier.drawWithCache {
            var rawMin = smoothPts.minOrNull() ?: 0f
            var rawMax = smoothPts.maxOrNull() ?: 1f
            if (preClose != null && preClose > 0f) {
                rawMin = min(rawMin, preClose)
                rawMax = max(rawMax, preClose)
            }
            if (hasWeekSrOverlay) {
                if (supPrice != null) rawMin = min(rawMin, supPrice)
                if (resPrice != null) rawMax = max(rawMax, resPrice)
            }
            val baseSpan = (rawMax - rawMin).takeIf { it > 1e-4f } ?: (max(abs(rawMax) * 0.02f, 0.1f))
            val pad = baseSpan * if (edgeToEdgeBleed) 0.22f else 0.16f
            val yMin = rawMin - pad
            val yMax = rawMax + pad
            val ySpan = (yMax - yMin).coerceAtLeast(1e-4f)
            val h = size.height
            val w = size.width

            fun mapY(priceVal: Float): Float {
                val norm = ((priceVal - yMin) / ySpan).coerceIn(0f, 1f)
                return h * (1f - norm)
            }

            // 0. L4 投研走廊微淡区间底纹 + 基准昨收细微点线
            val corridorTop: Float?
            val corridorBot: Float?
            if (drawCorridorBand && hasWeekSrOverlay && resPrice != null && supPrice != null && resPrice > supPrice) {
                corridorTop = mapY(resPrice)
                corridorBot = mapY(supPrice)
            } else {
                corridorTop = null
                corridorBot = null
            }
            val yZero = if (preClose != null && preClose > 0f && !edgeToEdgeBleed) mapY(preClose) else null
            val zeroStroke = 0.75.dp.toPx()
            val zeroDash = PathEffect.dashPathEffect(floatArrayOf(3f, 5f), 0f)

            // 1. 两根克制极淡的细虚线（压力线 / 支撑线）
            val yRes = if (hasWeekSrOverlay) resPrice?.let { mapY(it) } else null
            val ySup = if (hasWeekSrOverlay) supPrice?.let { mapY(it) } else null
            val srStroke = 0.9.dp.toPx()
            val softDash = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
            val resColor = Color(0xFFFF9EA3).copy(alpha = 0.24f)
            val supColor = Color(0xFF8AE6B8).copy(alpha = 0.24f)

            // 2. 保形单调三次平滑曲线 + 柔和渐隐面积填充
            val nPts = smoothPts.size
            val stepX = w / (nPts - 1).toFloat()
            val xs = FloatArray(nPts) { i -> i * stepX }
            val ys = FloatArray(nPts) { i -> mapY(smoothPts[i]) }
            val (strokePath, fillPath) = buildMonotoneCubicPaths(xs, ys, h)
            val lastX = xs[nPts - 1]
            val lastY = ys[nPts - 1]
            val peakY = ys.minOrNull() ?: 0f
            val fillBrush = Brush.verticalGradient(
                colors = listOf(
                    trendColor.copy(alpha = if (edgeToEdgeBleed) 0.25f else 0.19f),
                    trendColor.copy(alpha = 0.04f),
                    Color.Transparent,
                ),
                startY = peakY,
                endY = h,
            )
            val mainStroke = if (compactStroke) 1.55.dp.toPx() else 1.75.dp.toPx()
            val glowStyle = Stroke(width = mainStroke * 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val lineStyle = Stroke(width = mainStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val glowColor = trendColor.copy(alpha = 0.14f)
            val dotHaloColor = trendColor.copy(alpha = 0.24f)
            val dotHaloR = 3.8.dp.toPx()
            val dotR = 1.95.dp.toPx()

            onDrawBehind {
                if (corridorTop != null && corridorBot != null) {
                    drawRect(
                        color = Color(0x0DFFFFFF),
                        topLeft = Offset(0f, corridorTop),
                        size = Size(w, (corridorBot - corridorTop).coerceAtLeast(1f)),
                    )
                }
                if (yZero != null) {
                    drawLine(
                        color = Color(0x22FFFFFF),
                        start = Offset(0f, yZero),
                        end = Offset(w, yZero),
                        strokeWidth = zeroStroke,
                        pathEffect = zeroDash,
                    )
                }
                if (yRes != null) {
                    drawLine(
                        color = resColor,
                        start = Offset(0f, yRes),
                        end = Offset(w, yRes),
                        strokeWidth = srStroke,
                        pathEffect = softDash,
                    )
                }
                if (ySup != null) {
                    drawLine(
                        color = supColor,
                        start = Offset(0f, ySup),
                        end = Offset(w, ySup),
                        strokeWidth = srStroke,
                        pathEffect = softDash,
                    )
                }
                drawPath(path = fillPath, brush = fillBrush)
                drawPath(path = strokePath, color = glowColor, style = glowStyle)
                drawPath(path = strokePath, color = trendColor, style = lineStyle)
                if (showEndpointDot) {
                    drawCircle(color = dotHaloColor, radius = dotHaloR, center = Offset(lastX, lastY))
                    drawCircle(color = trendColor, radius = dotR, center = Offset(lastX, lastY))
                }
            }
        }
    }
    Spacer(modifier = cachedModifier)
}

/**
 * 延续初版清透质感的半透明微光「周」涨跌幅胶囊（如：`周 +2.70%` / `周 -1.71%`）：
 * 在纯黑底上以半透红/绿柔光托起高亮等宽数字，通透干净、不压迫曲线视觉重心。
 */
@Composable
private fun WeeklyChangePill(
    pctValue: Double?,
    showWeekPrefix: Boolean = true,
) {
    val numText = if (pctValue == null) "--" else String.format(Locale.US, "%+.2f%%", pctValue)
    val pillShape = RoundedCornerShape(6.dp)
    val v = pctValue ?: 0.0
    val bgCol = when {
        v > 0.005 -> Color(0x2BFF4D57)
        v < -0.005 -> Color(0x262CE08B)
        else -> Color(0x1CFFFFFF)
    }
    val borderCol = when {
        v > 0.005 -> Color(0x3EFF6670)
        v < -0.005 -> Color(0x3A36E894)
        else -> Color(0x24FFFFFF)
    }
    val textCol = when {
        v > 0.005 -> Color(0xFFFF6B74)
        v < -0.005 -> Color(0xFF38E896)
        else -> Color(0xFFD4D6E0)
    }

    Row(
        modifier = Modifier
            .clip(pillShape)
            .background(bgCol)
            .border(0.75.dp, borderCol, pillShape)
            .padding(horizontal = if (showWeekPrefix) 7.dp else 6.5.dp, vertical = 2.6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (showWeekPrefix) {
            Text(
                text = "周",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 9.8.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = textCol.copy(alpha = 0.86f),
                maxLines = 1,
            )
        }
        Text(
            text = numText,
            style = PicoTheme.typography.labelMedium.copy(
                fontSize = 11.4.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            ),
            color = textCol,
            maxLines = 1,
        )
    }
}

/**
 * 对密集采样点做轻量去毛刺（严格保留首点、尾点实时现价与极值轮廓），消除折线锯齿感。
 */
private fun smoothWeeklySeriesForCard(rawPts: List<Float>): List<Float> {
    if (rawPts.size <= 6) return rawPts
    // 若采样点过多（>28），先等步长保留首尾与局部拐点至 ~24 点，令贝塞尔弧线舒展流畅
    val decimated = if (rawPts.size > 28) {
        val targetN = 24
        val out = ArrayList<Float>(targetN + 2)
        val lastIdx = rawPts.lastIndex
        for (k in 0 until targetN) {
            val idx = ((k.toFloat() / (targetN - 1).toFloat()) * lastIdx).roundToInt().coerceIn(0, lastIdx)
            out.add(rawPts[idx])
        }
        out[0] = rawPts.first()
        out[out.lastIndex] = rawPts.last()
        out
    } else {
        rawPts
    }

    val n = decimated.size
    val smoothed = ArrayList<Float>(n)
    smoothed.add(decimated[0])
    for (i in 1 until n - 1) {
        val prev = decimated[i - 1]
        val cur = decimated[i]
        val next = decimated[i + 1]
        smoothed.add(prev * 0.20f + cur * 0.60f + next * 0.20f)
    }
    smoothed.add(decimated[n - 1])
    return smoothed
}

/**
 * Fritsch-Carlson 保形单调三次埃尔米特（Monotone Cubic Hermite）贝塞尔路径生成：
 * 100% C1 连续丝滑曲线，同时在数学上严格保证绝不越过真实高低点产生虚假过冲。
 */
private fun buildMonotoneCubicPaths(
    xs: FloatArray,
    ys: FloatArray,
    canvasHeight: Float,
): Pair<Path, Path> {
    val n = xs.size
    val stroke = Path()
    val fill = Path()
    if (n == 0) return stroke to fill
    stroke.moveTo(xs[0], ys[0])
    fill.moveTo(xs[0], canvasHeight)
    fill.lineTo(xs[0], ys[0])
    if (n == 1) {
        fill.lineTo(xs[0], canvasHeight)
        fill.close()
        return stroke to fill
    }
    if (n == 2) {
        stroke.lineTo(xs[1], ys[1])
        fill.lineTo(xs[1], ys[1])
        fill.lineTo(xs[1], canvasHeight)
        fill.close()
        return stroke to fill
    }

    val dxs = FloatArray(n - 1)
    val slopes = FloatArray(n - 1)
    for (i in 0 until n - 1) {
        val dx = (xs[i + 1] - xs[i]).coerceAtLeast(1e-4f)
        dxs[i] = dx
        slopes[i] = (ys[i + 1] - ys[i]) / dx
    }

    val tangents = FloatArray(n)
    tangents[0] = slopes[0]
    tangents[n - 1] = slopes[n - 2]
    for (i in 1 until n - 1) {
        val s0 = slopes[i - 1]
        val s1 = slopes[i]
        if (s0 * s1 <= 0f) {
            tangents[i] = 0f
        } else {
            tangents[i] = (s0 + s1) * 0.5f
        }
    }

    for (i in 0 until n - 1) {
        val s = slopes[i]
        if (abs(s) < 1e-5f) {
            tangents[i] = 0f
            tangents[i + 1] = 0f
        } else {
            val a = tangents[i] / s
            val b = tangents[i + 1] / s
            val h = hypot(a, b)
            if (h > 3f) {
                val t = 3f / h
                tangents[i] = t * a * s
                tangents[i + 1] = t * b * s
            }
        }
    }

    for (i in 0 until n - 1) {
        val dxThird = dxs[i] / 3f
        val c1x = xs[i] + dxThird
        val c1y = ys[i] + tangents[i] * dxThird
        val c2x = xs[i + 1] - dxThird
        val c2y = ys[i + 1] - tangents[i + 1] * dxThird
        stroke.cubicTo(c1x, c1y, c2x, c2y, xs[i + 1], ys[i + 1])
        fill.cubicTo(c1x, c1y, c2x, c2y, xs[i + 1], ys[i + 1])
    }
    fill.lineTo(xs[n - 1], canvasHeight)
    fill.close()
    return stroke to fill
}

private data class ExtraPreviewStockSpec(
    val code: String,
    val name: String,
    val basePrice: Float,
    val weekGainPct: Float,
    val wavePattern: FloatArray,
)

private val EXTRA_PREVIEW_SPECS = listOf(
    ExtraPreviewStockSpec("002241", "歌尔股份", 24.68f, +3.42f, floatArrayOf(0.0f, 0.25f, 0.12f, 0.48f, 0.36f, 0.72f, 0.65f, 0.92f, 0.84f, 1.0f)),
    ExtraPreviewStockSpec("002475", "立讯精密", 41.35f, -1.85f, floatArrayOf(1.0f, 0.82f, 0.90f, 0.58f, 0.64f, 0.38f, 0.46f, 0.18f, 0.24f, 0.05f)),
    ExtraPreviewStockSpec("002371", "北方华创", 386.20f, +4.16f, floatArrayOf(0.08f, 0.0f, 0.28f, 0.42f, 0.34f, 0.62f, 0.78f, 0.70f, 0.94f, 1.0f)),
    ExtraPreviewStockSpec("601899", "紫金矿业", 17.85f, +1.64f, floatArrayOf(0.20f, 0.38f, 0.15f, 0.45f, 0.62f, 0.50f, 0.75f, 0.68f, 0.88f, 0.82f)),
    ExtraPreviewStockSpec("002594", "比亚迪", 278.60f, -2.28f, floatArrayOf(0.95f, 1.0f, 0.76f, 0.68f, 0.74f, 0.48f, 0.32f, 0.38f, 0.12f, 0.04f)),
    ExtraPreviewStockSpec("300750", "宁德时代", 256.40f, +2.95f, floatArrayOf(0.05f, 0.22f, 0.36f, 0.24f, 0.54f, 0.68f, 0.60f, 0.85f, 0.96f, 0.92f)),
    ExtraPreviewStockSpec("688256", "寒武纪", 518.00f, +6.35f, floatArrayOf(0.02f, 0.18f, 0.14f, 0.38f, 0.55f, 0.49f, 0.74f, 0.86f, 0.80f, 1.0f)),
    ExtraPreviewStockSpec("688981", "中芯国际", 92.40f, -1.42f, floatArrayOf(0.88f, 0.96f, 0.74f, 0.80f, 0.52f, 0.58f, 0.34f, 0.26f, 0.30f, 0.10f)),
    ExtraPreviewStockSpec("688041", "海光信息", 136.80f, +3.88f, floatArrayOf(0.10f, 0.04f, 0.26f, 0.35f, 0.52f, 0.46f, 0.70f, 0.84f, 0.92f, 0.98f)),
    ExtraPreviewStockSpec("600519", "贵州茅台", 1528.00f, +1.12f, floatArrayOf(0.18f, 0.28f, 0.22f, 0.40f, 0.52f, 0.48f, 0.66f, 0.74f, 0.70f, 0.84f)),
    ExtraPreviewStockSpec("600036", "招商银行", 39.26f, -0.94f, floatArrayOf(0.82f, 0.76f, 0.86f, 0.64f, 0.58f, 0.62f, 0.42f, 0.35f, 0.28f, 0.20f)),
    ExtraPreviewStockSpec("300308", "中际旭创", 142.50f, +5.14f, floatArrayOf(0.0f, 0.16f, 0.30f, 0.24f, 0.52f, 0.68f, 0.62f, 0.86f, 0.95f, 1.0f)),
    ExtraPreviewStockSpec("300502", "新易盛", 118.90f, +4.62f, floatArrayOf(0.06f, 0.14f, 0.08f, 0.36f, 0.58f, 0.50f, 0.76f, 0.82f, 0.96f, 0.94f)),
    ExtraPreviewStockSpec("601138", "工业富联", 23.74f, -2.64f, floatArrayOf(1.0f, 0.90f, 0.84f, 0.72f, 0.60f, 0.66f, 0.40f, 0.24f, 0.16f, 0.02f)),
    ExtraPreviewStockSpec("300274", "阳光电源", 84.15f, +2.18f, floatArrayOf(0.14f, 0.26f, 0.20f, 0.44f, 0.38f, 0.62f, 0.74f, 0.68f, 0.86f, 0.90f)),
    ExtraPreviewStockSpec("300760", "迈瑞医疗", 262.30f, -1.16f, floatArrayOf(0.84f, 0.90f, 0.70f, 0.64f, 0.54f, 0.58f, 0.36f, 0.30f, 0.22f, 0.16f)),
    ExtraPreviewStockSpec("600900", "长江电力", 28.92f, +0.86f, floatArrayOf(0.24f, 0.30f, 0.38f, 0.34f, 0.50f, 0.58f, 0.54f, 0.68f, 0.74f, 0.78f)),
    ExtraPreviewStockSpec("000333", "美的集团", 71.48f, +1.95f, floatArrayOf(0.12f, 0.20f, 0.32f, 0.28f, 0.48f, 0.60f, 0.56f, 0.78f, 0.84f, 0.88f)),
    ExtraPreviewStockSpec("600276", "恒瑞医药", 48.62f, -1.58f, floatArrayOf(0.92f, 0.80f, 0.85f, 0.66f, 0.52f, 0.56f, 0.38f, 0.28f, 0.22f, 0.12f)),
    ExtraPreviewStockSpec("002230", "科大讯飞", 51.20f, +3.08f, floatArrayOf(0.04f, 0.22f, 0.18f, 0.42f, 0.56f, 0.50f, 0.74f, 0.80f, 0.92f, 0.96f)),
    ExtraPreviewStockSpec("300124", "汇川技术", 63.85f, -2.05f, floatArrayOf(0.96f, 0.88f, 0.72f, 0.78f, 0.54f, 0.42f, 0.46f, 0.24f, 0.14f, 0.06f)),
    ExtraPreviewStockSpec("603501", "韦尔股份", 106.70f, +2.76f, floatArrayOf(0.08f, 0.18f, 0.34f, 0.28f, 0.50f, 0.64f, 0.58f, 0.82f, 0.88f, 0.94f)),
    ExtraPreviewStockSpec("300059", "东方财富", 23.18f, +4.35f, floatArrayOf(0.0f, 0.14f, 0.28f, 0.22f, 0.48f, 0.66f, 0.74f, 0.70f, 0.92f, 1.0f)),
    ExtraPreviewStockSpec("601318", "中国平安", 53.90f, -0.78f, floatArrayOf(0.78f, 0.84f, 0.68f, 0.72f, 0.56f, 0.48f, 0.52f, 0.36f, 0.30f, 0.24f)),
)

/**
 * 1..99 张自选空间卡片的几何交错布局规划器：
 * 1. <= 20 张：严格锁定在用户正前方扇区内排布（绝不溢出到两侧与背后），且每相邻两排强制相差 0.5 列距错缝交错；
 * 2. > 20 张（21..99 张）：以用户自身位置为圆心展开 4 层等距错缝交错环绕柱面，优先将真实自选留在用户正前方，
 *    其余卡片向左右两侧直至背后 ±180° 对称环绕闭合，背缝处同样保持严格 0.5 角距交错与零重叠。
 */
private fun computeWatchlistSpatialLayout(
    totalStocks: Int,
    layoutCfg: DebateStageLayoutConfig,
    topYUpDp: Float,
    dpM: Float,
    anchorDistMeters: Float,
): Array<WatchlistSlotTargetPose> {
    if (totalStocks <= 0) return emptyArray()

    val isSurroundMode = totalStocks > FRONT_ZONE_MAX_CARDS
    val frontColsCap = layoutCfg.watchlistMaxCols.coerceIn(3, 7)
    // 严格锁定最多 3 排（<=20 张正前方最多 3 排交错，>20 张以用户为中心 3 排 360° 环绕交错，最高 3×33=99 张）
    val totalRows = when {
        totalStocks <= 2 -> 1
        !isSurroundMode -> min(3, max(2, (totalStocks + frontColsCap - 1) / frontColsCap))
        else -> 3
    }

    // 奇偶排优先分配余数，使 11->[4,3,4]、14->[5,4,5]、18->[5,4,5,4] 天然上下对称且奇偶错位
    val baseCols = totalStocks / totalRows
    val remCols = totalStocks % totalRows
    val rowCounts = IntArray(totalRows) { baseCols }
    var leftRem = remCols
    for (r in 0 until totalRows step 2) {
        if (leftRem <= 0) break
        rowCounts[r]++
        leftRem--
    }
    for (r in 1 until totalRows step 2) {
        if (leftRem <= 0) break
        rowCounts[r]++
        leftRem--
    }

    val (baseCardWDp, baseCardHDp) = watchlistCardBaseDimensionsDp(layoutCfg.watchlistCardLayout)
    val cardUserScale = layoutCfg.watchlistCardScale.coerceIn(0.55f, 1.60f)
    val scaledCardWDp = baseCardWDp * cardUserScale
    val scaledCardHDp = baseCardHDp * cardUserScale
    val colPitchMeters = (scaledCardWDp + layoutCfg.watchlistColGapDp) * dpM
    val rowPitchDp = scaledCardHDp + layoutCfg.watchlistRowGapDp
    val row0CenterDp = topYUpDp - 29f - 54f - (scaledCardHDp * 0.5f) + layoutCfg.watchlistOffsetYDp

    val zOffsetMeters = layoutCfg.watchlistOffsetZCm * 0.01f
    val baseRadiusMeters = (anchorDistMeters - zOffsetMeters).coerceIn(0.95f, 3.60f)
    val maxColsInAnyRow = rowCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
    val naturalStepDeg = Math.toDegrees(
        2.0 * atan((colPitchMeters / (2f * baseRadiusMeters)).toDouble())
    ).toFloat().coerceAtLeast(2.5f)

    val colsPerFullRing = floor(360.0 / naturalStepDeg.toDouble()).toInt().coerceAtLeast(3)
    val isClosed360 = isSurroundMode && (maxColsInAnyRow >= colsPerFullRing || maxColsInAnyRow * naturalStepDeg >= 348f)
    val effectiveRadiusMeters: Float
    val commonStepDeg: Float
    if (isClosed360) {
        val minCircumferenceRadius = ((maxColsInAnyRow * colPitchMeters) / (2.0 * Math.PI)).toFloat()
        effectiveRadiusMeters = max(baseRadiusMeters, minCircumferenceRadius)
        commonStepDeg = 360f / maxColsInAnyRow.toFloat()
    } else {
        effectiveRadiusMeters = baseRadiusMeters
        commonStepDeg = naturalStepDeg
    }

    // 强制半格错缝相位锁：确保任意相邻两排 (r 与 r-1) 在水平角坐标上严格错开 0.5 * commonStepDeg（工字交错，绝不直列对齐）
    val allSameParity = rowCounts.all { (it % 2) == (rowCounts[0] % 2) }
    val rowShifts = FloatArray(totalRows)
    if (totalRows >= 2) {
        if (isClosed360 || allSameParity) {
            val topIsOdd = (rowCounts[0] % 2) == 1
            for (r in 0 until totalRows) {
                val targetPhase = if (topIsOdd) {
                    if (r % 2 == 0) 0.75f else 0.25f
                } else {
                    if (r % 2 == 0) 0.25f else 0.75f
                }
                val natPhase = if (rowCounts[r] % 2 == 1) 0.0f else 0.5f
                var diff = targetPhase - natPhase
                while (diff > 0.5f) diff -= 1f
                while (diff < -0.5f) diff += 1f
                rowShifts[r] = diff
            }
        } else {
            val p0 = if (rowCounts[0] % 2 == 1) 0.0f else 0.5f
            var halfFlipToggle = 1f
            for (r in 0 until totalRows) {
                val targetPhase = if (r % 2 == 0) p0 else (0.5f - p0)
                val natPhase = if (rowCounts[r] % 2 == 1) 0.0f else 0.5f
                var diff = targetPhase - natPhase
                while (diff > 0.5f) diff -= 1f
                while (diff < -0.5f) diff += 1f
                if (abs(abs(diff) - 0.5f) < 1e-3f) {
                    diff = 0.5f * halfFlipToggle
                    halfFlipToggle = -halfFlipToggle
                }
                rowShifts[r] = diff
            }
        }
    }

    data class LatticeCandidate(
        val row: Int,
        val col: Int,
        val angleDeg: Float,
        val localY: Float,
    )

    val candidates = ArrayList<LatticeCandidate>(totalStocks)
    for (r in 0 until totalRows) {
        val cols = rowCounts[r]
        val shift = rowShifts[r]
        for (c in 0 until cols) {
            val colCoord = (c.toFloat() - (cols - 1) * 0.5f) + shift
            val rawAngle = colCoord * commonStepDeg
            val wrappedAngle = shortestAngleDeltaDeg(0f, rawAngle)
            // 仅 2 张卡片时也施加轻量高低错落，确保 2..99 张全量程皆呈错落交错感
            val twoCardStaggerDp = if (totalStocks == 2) {
                if (c == 0) +rowPitchDp * 0.14f else -rowPitchDp * 0.14f
            } else {
                0f
            }
            val yMeters = (row0CenterDp - r.toFloat() * rowPitchDp + twoCardStaggerDp) * dpM
            candidates.add(
                LatticeCandidate(
                    row = r,
                    col = c,
                    angleDeg = wrappedAngle,
                    localY = yMeters,
                )
            )
        }
    }

    // >20 张环绕模式下：前 9..20 张真实自选始终优先占据正前方核心扇区 (|angle| <= 40°)，新增卡片向左右两翼直至背后对称环绕铺开
    val ordered = if (!isSurroundMode) {
        candidates
    } else {
        val bandStep = max(commonStepDeg * 0.85f, 8f)
        candidates.sortedWith(
            Comparator { a, b ->
                val aInFront = abs(a.angleDeg) <= 40f
                val bInFront = abs(b.angleDeg) <= 40f
                if (aInFront != bInFront) {
                    if (aInFront) -1 else 1
                } else if (aInFront) {
                    val rCmp = a.row.compareTo(b.row)
                    if (rCmp != 0) rCmp else a.angleDeg.compareTo(b.angleDeg)
                } else {
                    val bandA = (abs(a.angleDeg) / bandStep).roundToInt()
                    val bandB = (abs(b.angleDeg) / bandStep).roundToInt()
                    if (bandA != bandB) {
                        bandA.compareTo(bandB)
                    } else {
                        val rCmp = a.row.compareTo(b.row)
                        if (rCmp != 0) rCmp else a.angleDeg.compareTo(b.angleDeg)
                    }
                }
            }
        )
    }

    return Array(ordered.size) { idx ->
        val cand = ordered[idx]
        val rad = Math.toRadians(cand.angleDeg.toDouble())
        WatchlistSlotTargetPose(
            baseRadiusMeters = effectiveRadiusMeters,
            localY = cand.localY,
            angleDeg = cand.angleDeg,
            angleRadSin = sin(rad).toFloat(),
            angleRadCos = cos(rad).toFloat(),
        )
    }
}

private fun buildDisplayWatchlistSlots(
    realWatchlist: List<WatchlistItem>,
    weeklyChartBySymbol: Map<String, WeeklyCardChartData>,
    overrideCount: Int?,
): List<DisplayWatchlistSlot> {
    if (realWatchlist.isEmpty()) return emptyList()
    val targetCount = (overrideCount ?: realWatchlist.size).coerceIn(1, MAX_WATCHLIST_SLOTS)
    val out = ArrayList<DisplayWatchlistSlot>(targetCount)
    val realTake = min(targetCount, realWatchlist.size)
    for (i in 0 until realTake) {
        val wl = realWatchlist[i]
        out.add(
            DisplayWatchlistSlot(
                slotKey = wl.symbol,
                targetRealSymbol = wl.symbol,
                item = wl,
                chart = weeklyChartBySymbol[wl.symbol],
            )
        )
    }
    if (targetCount > realWatchlist.size) {
        val emptyPos = T1PositionSnap(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, "")
        for (extraIdx in 0 until (targetCount - realWatchlist.size)) {
            val spec = EXTRA_PREVIEW_SPECS[extraIdx % EXTRA_PREVIEW_SPECS.size]
            val delegateReal = realWatchlist[extraIdx % realWatchlist.size]
            val preClose = spec.basePrice / (1f + spec.weekGainPct / 100f)
            val span = abs(spec.basePrice - preClose).coerceAtLeast(spec.basePrice * 0.018f)
            val lowBound = min(preClose, spec.basePrice) - span * 0.22f
            val highBound = max(preClose, spec.basePrice) + span * 0.22f
            val synthPts = spec.wavePattern.mapIndexed { k, u ->
                if (k == spec.wavePattern.lastIndex) spec.basePrice
                else lowBound + u * (highBound - lowBound)
            }
            val synthCorridor = CorridorOverlay(
                predictionId = 9900 + extraIdx,
                weekLabel = "预览",
                version = 1,
                lightsRating = "震荡磨人",
                expectedDirection = "震荡",
                expectedLowPct = -2.5,
                expectedHighPct = 2.8,
                supportPrice = (lowBound - span * 0.12f).toDouble(),
                resistancePrice = (highBound + span * 0.12f).toDouble(),
                confidence = 72,
                invalidationTriggers = emptyList(),
            )
            val synthQuote = QuoteSnap(
                price = spec.basePrice.toDouble(),
                change = (spec.basePrice - preClose).toDouble(),
                changePct = spec.weekGainPct.toDouble(),
                open = preClose.toDouble(),
                high = highBound.toDouble(),
                low = lowBound.toDouble(),
                preClose = preClose.toDouble(),
                turnoverPct = null,
                amountWan = null,
                peTtm = null,
                pb = null,
                totalMvYi = null,
                circMvYi = null,
                quoteTime = "",
            )
            val synthItem = WatchlistItem(
                symbol = spec.code,
                name = spec.name,
                market = "sz",
                industry = "",
                minLot = 100,
                limitPct = 10,
                quote = synthQuote,
                position = emptyPos,
                latestPrediction = synthCorridor,
                currentWeekPrediction = synthCorridor,
                supportBroken = false,
            )
            out.add(
                DisplayWatchlistSlot(
                    slotKey = "preview_${extraIdx}_${spec.code}",
                    targetRealSymbol = delegateReal.symbol,
                    item = synthItem,
                    chart = WeeklyCardChartData(
                        points = synthPts,
                        dayBreaks = emptyList(),
                        preClose = preClose,
                    ),
                )
            )
        }
    }
    return out
}

/**
 * 近景三卡上方悬浮胶囊栏（展示股票名/页码、点击包围盒实时下压遥测与 ✕ 关闭按钮）。
 */
@Composable
private fun NearFieldFloatingDeckHeader(
    stockName: String,
    symbol: String,
    isRunning: Boolean,
    currentIndex: Int,
    totalCount: Int,
    handInHotzone: Boolean,
    tapBoxVisible: Boolean,
    tapFingerInBox: Boolean,
    tapTriggerFlash: Boolean,
    tapDownTravelMm: Int,
    tapRequiredTravelMm: Int,
    tapTriggerCount: Int,
    tapLastTriggerTravelMm: Int,
    onCloseDeck: () -> Unit,
) {
    val morandiAccent = marketScreenAccentColor(0)
    val latestOnCloseDeck by rememberUpdatedState(onCloseDeck)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(AppColors.bgRail)
                .border(
                    1.dp,
                    when {
                        tapTriggerFlash -> Color(0xFF1FF889)
                        tapFingerInBox || handInHotzone -> Color(0xFF64D2FF)
                        else -> AppColors.borderStrong
                    },
                    RoundedCornerShape(999.dp),
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.5.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            tapTriggerFlash -> Color(0xFF1FF889)
                            tapFingerInBox || handInHotzone -> Color(0xFF64D2FF)
                            isRunning -> AppColors.accentBlue
                            else -> morandiAccent
                        }
                    )
            )
            Text(
                text = "$stockName · $symbol",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = Color(0xFFECECEF),
                maxLines = 1,
            )
            Text(
                text = "${currentIndex + 1}/$totalCount",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                ),
                color = morandiAccent,
            )

            if (tapBoxVisible) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(12.dp)
                        .background(AppColors.borderStrong)
                )
                val tapHint = when {
                    tapTriggerFlash -> String.format(
                        Locale.US,
                        "✓ 下压触发 #%d (-%.1fcm)",
                        tapTriggerCount,
                        tapLastTriggerTravelMm / 10f,
                    )
                    tapFingerInBox -> String.format(
                        Locale.US,
                        "下压 %.1f/%.1fcm",
                        tapDownTravelMm / 10f,
                        tapRequiredTravelMm / 10f,
                    )
                    else -> String.format(
                        Locale.US,
                        "食指下压 %.1fcm",
                        tapRequiredTravelMm / 10f,
                    )
                }
                val tapHintColor = when {
                    tapTriggerFlash -> Color(0xFF1FF889)
                    tapFingerInBox -> Color(0xFF64D2FF)
                    else -> Color(0xFFF5B43B)
                }
                Text(
                    text = tapHint,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = tapHintColor,
                    maxLines = 1,
                )
            }
        }

        Row(
            modifier = Modifier
                .height(42.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xF62B2C33))
                .border(1.dp, Color(0x4DFFFFFF), RoundedCornerShape(999.dp))
                .subtleSpatialHover(scaleOnHover = 1.07f)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        latestOnCloseDeck()
                        waitForUpOrCancellation()?.consume()
                    }
                }
                .padding(horizontal = 16.dp)
                .semantics { contentDescription = "关闭推演卡片" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "✕",
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Color.White,
            )
            Text(
                text = "关闭",
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = Color(0xFFF2F2F7),
                maxLines = 1,
            )
        }
    }
}

private fun resolveWeeklyCardChartData(
    item: WatchlistItem,
    weeklySnap: WeeklyTrendSnap?,
    panel: StockMarketPanel?,
): WeeklyCardChartData {
    val livePrice = item.quote?.price?.takeIf { it > 0.0 }?.toFloat()
    if (weeklySnap != null && weeklySnap.points.size >= 2) {
        val pts = if (livePrice != null) {
            val copy = ArrayList<Float>(weeklySnap.points.size)
            copy.addAll(weeklySnap.points)
            copy[copy.lastIndex] = livePrice
            copy
        } else {
            weeklySnap.points
        }
        return WeeklyCardChartData(
            points = pts,
            dayBreaks = weeklySnap.dayBreaks,
            preClose = weeklySnap.preClose ?: pts.firstOrNull(),
        )
    }

    if (panel != null && panel.bars.size >= 2) {
        val last5 = panel.bars.takeLast(5)
        val pts = ArrayList<Float>(last5.size * 3 + 1)
        val breaks = ArrayList<Int>(last5.size)
        val preClose = if (panel.bars.size > 5) {
            panel.bars[panel.bars.size - 6].close.toFloat()
        } else {
            last5.first().open.toFloat()
        }
        last5.forEachIndexed { idx, bar ->
            if (idx > 0) breaks.add(pts.size)
            val o = bar.open.toFloat()
            val h = bar.high.toFloat()
            val l = bar.low.toFloat()
            val c = if (idx == last5.lastIndex && livePrice != null) livePrice else bar.close.toFloat()
            pts.add(o)
            if (c >= o) {
                pts.add(l)
                pts.add(h)
            } else {
                pts.add(h)
                pts.add(l)
            }
            pts.add(c)
        }
        return WeeklyCardChartData(
            points = pts,
            dayBreaks = breaks,
            preClose = preClose,
        )
    }

    val fallback = extractMiniSparkline(item, panel)
    return WeeklyCardChartData(
        points = fallback,
        dayBreaks = emptyList(),
        preClose = item.quote?.preClose?.toFloat() ?: fallback.firstOrNull(),
        isTrueWeeklySeries = false,
    )
}

private fun extractMiniSparkline(item: WatchlistItem, panel: StockMarketPanel?): List<Float> {
    if (panel != null) {
        when {
            panel.intradayPoints5m.size >= 4 -> {
                val pts = panel.intradayPoints5m
                val stride = max(1, pts.size / 24)
                return pts.filterIndexed { i, _ -> i % stride == 0 || i == pts.lastIndex }
                    .map { it.price.toFloat() }
            }
            panel.bars.size >= 4 -> {
                return panel.bars.takeLast(22).map { it.close.toFloat() }
            }
        }
    }
    val q = item.quote ?: return emptyList()
    val price = q.price?.toFloat() ?: return emptyList()
    val pre = (q.preClose ?: q.price).toFloat()
    val open = (q.open ?: q.preClose ?: q.price).toFloat()
    val low = (q.low ?: min(open.toDouble(), price.toDouble())).toFloat()
    val high = (q.high ?: max(open.toDouble(), price.toDouble())).toFloat()
    return if (price >= open) {
        listOf(pre, open, low, (open + high) * 0.5f, high, (high + price) * 0.5f, price)
    } else {
        listOf(pre, open, high, (open + low) * 0.5f, low, (low + price) * 0.5f, price)
    }
}

private fun updateWireframeBoxEdges(
    edges: Array<ModelEntity>,
    b: CardHotzoneLocalBounds,
    thickness: Float,
) {
    if (edges.size < 12) return
    val cx = b.centerX
    val cy = b.centerY
    val cz = b.centerZ
    val sx = b.sizeX
    val sy = b.sizeY
    val sz = b.sizeZ
    val t = thickness

    fun placeEdge(idx: Int, px: Float, py: Float, pz: Float, lx: Float, ly: Float, lz: Float) {
        edges[idx].components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(px, py, pz))
            scaleVector = Vector3(lx, ly, lz)
        }
    }

    // 4 根 X 方向横棱
    placeEdge(0, cx, b.minY, b.minZ, sx, t, t)
    placeEdge(1, cx, b.minY, b.maxZ, sx, t, t)
    placeEdge(2, cx, b.maxY, b.minZ, sx, t, t)
    placeEdge(3, cx, b.maxY, b.maxZ, sx, t, t)

    // 4 根 Y 方向竖棱
    placeEdge(4, b.minX, cy, b.minZ, t, sy, t)
    placeEdge(5, b.maxX, cy, b.minZ, t, sy, t)
    placeEdge(6, b.minX, cy, b.maxZ, t, sy, t)
    placeEdge(7, b.maxX, cy, b.maxZ, t, sy, t)

    // 4 根 Z 方向纵深棱
    placeEdge(8, b.minX, b.minY, cz, t, t, sz)
    placeEdge(9, b.maxX, b.minY, cz, t, t, sz)
    placeEdge(10, b.minX, b.maxY, cz, t, t, sz)
    placeEdge(11, b.maxX, b.maxY, cz, t, t, sz)
}

private fun wrapSignedDeg180(deg: Float): Float {
    var d = deg % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}

private fun shortestAngleDeltaDeg(fromDeg: Float, toDeg: Float): Float {
    var diff = (toDeg - fromDeg) % 360f
    if (diff > 180f) diff -= 360f
    if (diff < -180f) diff += 360f
    return diff
}
