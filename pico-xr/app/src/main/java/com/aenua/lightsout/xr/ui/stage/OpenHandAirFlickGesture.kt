package com.aenua.lightsout.xr.ui.stage

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// 【调参常量区】Open-Hand Air Flick (免捏合开掌悬空轻拂 · 幅度惯性多页 + 三卡紧凑视窗)
// ============================================================================
object AirFlickTuningDefaults {
    // 1. 输入平滑与开掌过滤
    const val EMA_ALPHA: Float = 0.44f                      // 关节位置指数移动平均系数
    const val MIN_OPEN_HAND_RADIUS_METERS: Float = 0.054f   // 指尖距掌心平均距离下限，仅过滤紧握拳 (免捏合)

    // 2. 绑定三张卡片局部系的 3D 近场挥手感应包围盒 (用户实机标定值：52cm · 28cm · 12cm)
    const val HOTZONE_BOX_WIDTH_METERS: Float = 0.52f       // 挥手感应盒总宽度 52cm (中心左右 ±26cm)
    const val HOTZONE_BOX_HEIGHT_METERS: Float = 0.28f      // 挥手感应盒总高度 28cm
    const val HOTZONE_BOX_DEPTH_METERS: Float = 0.12f       // 挥手感应盒前后总厚度 12cm
    const val HOTZONE_BOX_CENTER_Y_METERS: Float = -0.02f   // 感应盒中心相对卡心的垂直微偏置 (m)

    // 3. 轻挥单页 + 大幅度惯性多页触发阈值与防回弹 (用户实机标定值：0.52 m/s · 6.0 cm)
    const val TRIGGER_VELOCITY: Float = 0.52f               // 轻挥起跳水平速度阈值 |vx| (m/s)
    const val AXIS_DOMINANCE_RATIO: Float = 1.6f            // 水平主导比：|vx| > ratio * max(|vy|, |vz|)
    const val STROKE_CONTINUE_SPEED: Float = 0.22f          // 单次挥手冲程延续速度下限 (m/s)
    const val MAX_STROKE_DURATION_MS: Long = 260L           // 单次挥手幅度采样窗口上限 (ms)
    const val SINGLE_PAGE_AMP_METERS: Float = 0.060f        // <= 6.0cm 硬性锁定只翻 1 页；超出后按幅度叠加多页惯性
    const val EXTRA_PAGE_AMP_STEP_METERS: Float = 0.068f    // 超出单页阈值后每增加 ~6.8cm 挥手幅度追加惯性翻页
    const val MAX_PAGES_PER_SWEEP: Int = 5                  // 单次大幅度挥手最多连翻页数
    const val COOLDOWN_MS: Long = 240L                      // 冲程结束后全局冷却锁时长 (ms)
    const val RESET_VELOCITY_THRESHOLD: Float = 0.15f       // 反向解锁所需的低速停顿阈值 |vx| (m/s)
    const val RESET_DWELL_MS: Long = 80L                    // 反向解锁所需的连续低速停顿蓄力时长 (ms)

    // 4. 惯性滑行 + 阻尼弹簧吸附动力学
    const val SPRING_STIFFNESS: Float = 280f                // 单页/收尾磁吸刚度 k
    const val SPRING_DAMPING: Float = 29f                   // 单页/收尾磁吸阻尼 c
    const val MULTI_PAGE_GLIDE_STIFFNESS: Float = 115f      // 多页惯性滑行阶段柔和刚度（营造飞轮惯性滑过感）
    const val MULTI_PAGE_GLIDE_DAMPING: Float = 16.5f       // 多页惯性滑行阶段空气阻尼
    const val IMPULSE_VELOCITY_GAIN: Float = 2.8f           // 挥手速度注入弹簧的初始冲量系数
    const val BOUNDARY_IMPULSE_GAIN: Float = 0.85f          // 首尾边界处挥拂的微弹性反馈冲量系数
    const val MAX_IMPULSE_CARDS_PER_SEC: Float = 13.5f      // 大幅度挥手惯性初速度上限 (cards/s)

    // 5. 三卡紧凑弧形景深排布 + 用户实机标定低位近身位姿 (距眼 34cm · 眼下 -23cm)
    const val DECK_BASE_DISTANCE_METERS: Float = 0.382f     // 弧面基准前距 0.382m，减去前突 0.042m 后中心卡距眼精确 34.0cm
    const val DECK_BELOW_EYE_METERS: Float = -0.23f         // 相对人眼高度下沉 -23.0cm，免抬肩免抬臂
    const val FOCUS_FORWARD_POP_METERS: Float = 0.042f      // 中心焦点项 (offset=0) 向用户适度前移 +Z (m)
    const val ARC_LATERAL_SPACING_METERS: Float = 0.114f    // 相邻卡片紧凑横向间距 (m)，透视下卡间仅留 ~0.8cm 精致间隙
    const val SIDE_CARD_SCALE_AT_ONE: Float = 0.84f         // 左右邻卡 (offset=±1) 缩放比例
    const val OUTER_CARD_MIN_SCALE: Float = 0.70f           // 两侧边缘淡出时的收缩比例
    const val THREE_CARD_FADE_START_OFFSET: Float = 1.02f   // 超过 ±1 张卡位立即开始向两侧隐藏
    const val THREE_CARD_HIDE_CUTOFF_OFFSET: Float = 1.48f  // >= 1.48 卡位完全隐藏 (静止时严格仅显示 3 张卡)
    const val SIDE_INWARD_YAW_DEG: Float = 11.0f            // 左右邻卡向内微偏航角 (deg)
    const val MAX_INWARD_YAW_DEG: Float = 18.0f             // 最大向内偏航角 (deg)
    const val BANKING_TILT_GAIN_DEG: Float = 1.25f          // 运动瞬时速度对应的惯性倾角增益
    const val MAX_BANKING_TILT_DEG: Float = 6.5f            // 惯性微倾角上限 (deg)

    // 6. 中心焦点卡「食指下压触发」标定包围盒与动力学参数 (用户实机固化值：1.6cm · 0.10m/s · 1.15x · 9×13×5cm · 0 · 0)
    const val TAP_BOX_PERSISTENT_VISIBLE: Boolean = false   // 默认隐藏调试线框（打开调参抽屉或开启常显时呈现 3D 点击盒）
    const val TAP_BOX_WIDTH_METERS: Float = 0.09f           // 点击盒宽度 9cm (实机标定值)
    const val TAP_BOX_HEIGHT_METERS: Float = 0.13f          // 点击盒高度 13cm (实机标定值)
    const val TAP_BOX_DEPTH_METERS: Float = 0.05f           // 点击盒厚度 5cm (实机标定值)
    const val TAP_BOX_CENTER_Y_METERS: Float = 0.00f        // 点击盒相对中心卡的上下偏移 0cm
    const val TAP_BOX_OFFSET_Z_METERS: Float = 0.00f        // 点击盒相对中心卡面的前后偏移 0cm
    const val TAP_DOWN_TRAVEL_METERS: Float = 0.016f        // 食指在盒内向下按压的触发行程 1.6cm (实机标定值)
    const val TAP_MIN_DOWN_VELOCITY: Float = 0.10f          // 食指向下按压的最小下压速度 0.10 m/s (实机标定值)
    const val TAP_VERTICAL_DOMINANCE_RATIO: Float = 1.15f   // 下压主导比 1.15x：|vy| >= ratio * |vx| (实机标定值)
    const val TAP_COOLDOWN_MS: Long = 420L                  // 点击触发后防连发冷却时长 (ms)
}

@Immutable
data class CardHotzoneLocalBounds(
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val minZ: Float,
    val maxZ: Float,
) {
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
    val sizeX: Float get() = (maxX - minX).coerceAtLeast(0.02f)
    val sizeY: Float get() = (maxY - minY).coerceAtLeast(0.02f)
    val sizeZ: Float get() = (maxZ - minZ).coerceAtLeast(0.02f)

    fun contains(pt: Vector3): Boolean =
        pt.x in minX..maxX && pt.y in minY..maxY && pt.z in minZ..maxZ

    /**
     * 起手必须在包围盒内；但一旦已在盒内成功起手触发，单次前挥冲程 (<=260ms) 允许手掌顺势向外挥出继续采样完整幅度。
     */
    fun containsFollowThrough(pt: Vector3): Boolean {
        val followHalfW = max(sizeX * 0.5f + 0.26f, 0.48f)
        return pt.x in (centerX - followHalfW)..(centerX + followHalfW) &&
            pt.y in (minY - 0.12f)..(maxY + 0.12f) &&
            pt.z in (minZ - 0.12f)..(maxZ + 0.16f)
    }
}

@Immutable
data class OpenHandAirFlickConfig(
    val emaAlpha: Float = AirFlickTuningDefaults.EMA_ALPHA,
    val minOpenHandRadiusMeters: Float = AirFlickTuningDefaults.MIN_OPEN_HAND_RADIUS_METERS,
    val hotzoneBoxWidthMeters: Float = AirFlickTuningDefaults.HOTZONE_BOX_WIDTH_METERS,
    val hotzoneBoxHeightMeters: Float = AirFlickTuningDefaults.HOTZONE_BOX_HEIGHT_METERS,
    val hotzoneBoxDepthMeters: Float = AirFlickTuningDefaults.HOTZONE_BOX_DEPTH_METERS,
    val hotzoneBoxCenterYMeters: Float = AirFlickTuningDefaults.HOTZONE_BOX_CENTER_Y_METERS,
    val triggerVelocity: Float = AirFlickTuningDefaults.TRIGGER_VELOCITY,
    val axisDominanceRatio: Float = AirFlickTuningDefaults.AXIS_DOMINANCE_RATIO,
    val strokeContinueSpeed: Float = AirFlickTuningDefaults.STROKE_CONTINUE_SPEED,
    val maxStrokeDurationMs: Long = AirFlickTuningDefaults.MAX_STROKE_DURATION_MS,
    val singlePageAmpMeters: Float = AirFlickTuningDefaults.SINGLE_PAGE_AMP_METERS,
    val extraPageAmpStepMeters: Float = AirFlickTuningDefaults.EXTRA_PAGE_AMP_STEP_METERS,
    val maxPagesPerSweep: Int = AirFlickTuningDefaults.MAX_PAGES_PER_SWEEP,
    val cooldownMs: Long = AirFlickTuningDefaults.COOLDOWN_MS,
    val resetVelocityThreshold: Float = AirFlickTuningDefaults.RESET_VELOCITY_THRESHOLD,
    val resetDwellMs: Long = AirFlickTuningDefaults.RESET_DWELL_MS,
    val springStiffness: Float = AirFlickTuningDefaults.SPRING_STIFFNESS,
    val springDamping: Float = AirFlickTuningDefaults.SPRING_DAMPING,
    val multiPageGlideStiffness: Float = AirFlickTuningDefaults.MULTI_PAGE_GLIDE_STIFFNESS,
    val multiPageGlideDamping: Float = AirFlickTuningDefaults.MULTI_PAGE_GLIDE_DAMPING,
    val impulseVelocityGain: Float = AirFlickTuningDefaults.IMPULSE_VELOCITY_GAIN,
    val boundaryImpulseGain: Float = AirFlickTuningDefaults.BOUNDARY_IMPULSE_GAIN,
    val maxImpulseCardsPerSec: Float = AirFlickTuningDefaults.MAX_IMPULSE_CARDS_PER_SEC,
    val deckBaseDistanceMeters: Float = AirFlickTuningDefaults.DECK_BASE_DISTANCE_METERS,
    val deckBelowEyeMeters: Float = AirFlickTuningDefaults.DECK_BELOW_EYE_METERS,
    val focusForwardPopMeters: Float = AirFlickTuningDefaults.FOCUS_FORWARD_POP_METERS,
    val arcLateralSpacingMeters: Float = AirFlickTuningDefaults.ARC_LATERAL_SPACING_METERS,
    val sideCardScaleAtOne: Float = AirFlickTuningDefaults.SIDE_CARD_SCALE_AT_ONE,
    val outerCardMinScale: Float = AirFlickTuningDefaults.OUTER_CARD_MIN_SCALE,
    val threeCardFadeStartOffset: Float = AirFlickTuningDefaults.THREE_CARD_FADE_START_OFFSET,
    val threeCardHideCutoffOffset: Float = AirFlickTuningDefaults.THREE_CARD_HIDE_CUTOFF_OFFSET,
    val sideInwardYawDeg: Float = AirFlickTuningDefaults.SIDE_INWARD_YAW_DEG,
    val maxInwardYawDeg: Float = AirFlickTuningDefaults.MAX_INWARD_YAW_DEG,
    val bankingTiltGainDeg: Float = AirFlickTuningDefaults.BANKING_TILT_GAIN_DEG,
    val maxBankingTiltDeg: Float = AirFlickTuningDefaults.MAX_BANKING_TILT_DEG,
    val tapBoxPersistentVisible: Boolean = AirFlickTuningDefaults.TAP_BOX_PERSISTENT_VISIBLE,
    val tapBoxWidthMeters: Float = AirFlickTuningDefaults.TAP_BOX_WIDTH_METERS,
    val tapBoxHeightMeters: Float = AirFlickTuningDefaults.TAP_BOX_HEIGHT_METERS,
    val tapBoxDepthMeters: Float = AirFlickTuningDefaults.TAP_BOX_DEPTH_METERS,
    val tapBoxCenterYMeters: Float = AirFlickTuningDefaults.TAP_BOX_CENTER_Y_METERS,
    val tapBoxOffsetZMeters: Float = AirFlickTuningDefaults.TAP_BOX_OFFSET_Z_METERS,
    val tapDownTravelMeters: Float = AirFlickTuningDefaults.TAP_DOWN_TRAVEL_METERS,
    val tapMinDownVelocity: Float = AirFlickTuningDefaults.TAP_MIN_DOWN_VELOCITY,
    val tapVerticalDominanceRatio: Float = AirFlickTuningDefaults.TAP_VERTICAL_DOMINANCE_RATIO,
    val tapCooldownMs: Long = AirFlickTuningDefaults.TAP_COOLDOWN_MS,
) {
    /**
     * 计算与 3D 线框完全共用的卡片组局部系 (nearDeckRoot) 挥手包围盒边界。
     */
    fun computeHotzoneLocalBounds(): CardHotzoneLocalBounds {
        val halfW = (hotzoneBoxWidthMeters * 0.5f).coerceAtLeast(0.08f)
        val halfH = (hotzoneBoxHeightMeters * 0.5f).coerceAtLeast(0.06f)
        val depth = hotzoneBoxDepthMeters.coerceAtLeast(0.05f)
        val cardPlaneZ = focusForwardPopMeters
        return CardHotzoneLocalBounds(
            minX = -halfW,
            maxX = halfW,
            minY = hotzoneBoxCenterYMeters - halfH,
            maxY = hotzoneBoxCenterYMeters + halfH,
            minZ = cardPlaneZ - 0.25f * depth,
            maxZ = cardPlaneZ + 0.75f * depth,
        )
    }

    /**
     * 计算中心焦点卡「食指下压触发」持久包围盒边界 (nearDeckRoot 局部系)：
     * 完整包裹 -24° 仰角倾斜的中心卡 (Z 跨度约 +1.3cm ~ +7.1cm)，并与持久 3D 线框 1:1 重合。
     */
    fun computeCenterTapLocalBounds(): CardHotzoneLocalBounds {
        val halfW = (tapBoxWidthMeters * 0.5f).coerceAtLeast(0.03f)
        val halfH = (tapBoxHeightMeters * 0.5f).coerceAtLeast(0.03f)
        val depth = tapBoxDepthMeters.coerceAtLeast(0.03f)
        val refZ = focusForwardPopMeters + tapBoxOffsetZMeters
        return CardHotzoneLocalBounds(
            minX = -halfW,
            maxX = halfW,
            minY = tapBoxCenterYMeters - halfH,
            maxY = tapBoxCenterYMeters + halfH,
            minZ = refZ - 0.42f * depth,
            maxZ = refZ + 0.58f * depth,
        )
    }

    fun resetTapToDefaults(): OpenHandAirFlickConfig = copy(
        tapBoxPersistentVisible = AirFlickTuningDefaults.TAP_BOX_PERSISTENT_VISIBLE,
        tapBoxWidthMeters = AirFlickTuningDefaults.TAP_BOX_WIDTH_METERS,
        tapBoxHeightMeters = AirFlickTuningDefaults.TAP_BOX_HEIGHT_METERS,
        tapBoxDepthMeters = AirFlickTuningDefaults.TAP_BOX_DEPTH_METERS,
        tapBoxCenterYMeters = AirFlickTuningDefaults.TAP_BOX_CENTER_Y_METERS,
        tapBoxOffsetZMeters = AirFlickTuningDefaults.TAP_BOX_OFFSET_Z_METERS,
        tapDownTravelMeters = AirFlickTuningDefaults.TAP_DOWN_TRAVEL_METERS,
        tapMinDownVelocity = AirFlickTuningDefaults.TAP_MIN_DOWN_VELOCITY,
        tapVerticalDominanceRatio = AirFlickTuningDefaults.TAP_VERTICAL_DOMINANCE_RATIO,
    )
}

object AirFlickLiveTuning {
    var config by mutableStateOf(OpenHandAirFlickConfig())

    fun resetToDefaults() {
        config = OpenHandAirFlickConfig()
    }

    fun resetTapToDefaults() {
        config = config.resetTapToDefaults()
    }
}

/**
 * 推演舞台布局实时调参配置（仅暴露当前需要微调的「自选卡片数量/大小/高度/间距」与「推演内容页面大小/远近/高度」；
 * 先前已实机标定固化的挥手翻页与食指下压点击盒参数保持在 AirFlickTuningDefaults 中静默生效，不再占用调参面板）。
 */
@Immutable
data class DebateStageLayoutConfig(
    // A. 自选卡片画廊排布与精致度参数（实机标定固化默认值：L1 / T1 / B1 / 0.75x / 25% / 20dp / 72×52dp / -36dp / +5cm）
    val overrideCardCount: Int? = null,         // null = 跟随真实自选数量
    val watchlistCardLayout: Int = 0,           // 0=L1经典全景(268×148，默认), 1=L2极简横条(264×96), 2=L3海报方卡(216×168)
    val watchlistMaxCols: Int = 5,              // 正前方模式单排参考列数（整体行数严格封顶 3 排）
    val watchlistCardScale: Float = 0.75f,      // 自选卡片整体大小缩放 (实机标定 0.75x)
    val watchlistCardOpacity: Float = 0.25f,    // 自选卡片背景不透明度 (实机标定 25%)
    val watchlistCardBgStyle: Int = 0,          // 底色材质：0=T1曜石纯黑 (#131316)
    val watchlistCardBorderStyle: Int = 0,      // 描边质感：0=B1顶部玻璃微高光边
    val watchlistCardCornerDp: Float = 20f,     // 卡片圆角半径 (20dp)
    val watchlistOffsetYDp: Float = -36f,       // 自选卡片整体上下高度偏移 (-36dp)
    val watchlistColGapDp: Float = 72f,         // 自选卡片横向边缘净间距 (72dp)
    val watchlistRowGapDp: Float = 52f,         // 自选卡片纵向行间净间距 (52dp)
    val watchlistOffsetZCm: Float = 5f,         // 自选卡片整体距离微调 (+5cm)

    // B. 点击推演卡片后弹出的「推演内容报告页面」空间参数
    val reportScale: Float = 1.00f,             // 推演报告页面大小缩放 (1.00x ≈ 65.5cm 物理宽)
    val reportDistanceMeters: Float = 0.80f,    // 推演报告距人眼远近距离 (m，默认 80cm)
    val reportEyeOffsetYMeters: Float = -0.065f,// 推演报告中心相对人眼平视高度 (m，默认眼下 -6.5cm)
    val reportOffsetXMeters: Float = 0.00f,     // 推演报告水平左右微调 (m，默认 0.0cm 严格居中)
    val reportPitchDeg: Float = -5.5f,          // 推演报告微俯仰倾角 (deg)
)

object DebateStageLayoutTuning {
    var config by mutableStateOf(DebateStageLayoutConfig())

    fun setWatchlistCardLayout(layout: Int) {
        val clamped = layout.coerceIn(0, 2)
        if (config.watchlistCardLayout != clamped || config.overrideCardCount != null) {
            config = config.copy(
                overrideCardCount = null,
                watchlistCardLayout = clamped,
            )
        }
    }

    fun resetWatchlistLayout() {
        config = config.copy(
            overrideCardCount = null,
            watchlistCardLayout = 0,
            watchlistMaxCols = 5,
            watchlistCardScale = 0.75f,
            watchlistCardOpacity = 0.25f,
            watchlistCardBgStyle = 0,
            watchlistCardBorderStyle = 0,
            watchlistCardCornerDp = 20f,
            watchlistOffsetYDp = -36f,
            watchlistColGapDp = 72f,
            watchlistRowGapDp = 52f,
            watchlistOffsetZCm = 5f,
        )
    }

    fun resetReportLayout() {
        config = config.copy(
            reportScale = 1.00f,
            reportDistanceMeters = 0.80f,
            reportEyeOffsetYMeters = -0.065f,
            reportOffsetXMeters = 0.00f,
            reportPitchDeg = -5.5f,
        )
    }
}

data class ArcCardSpatialPose(
    val localPosition: Vector3,
    val localRotation: Quat,
    val scaleFactor: Float,
    val visualAlpha: Float,
    val isVisible: Boolean,
)

/**
 * 免捏合开掌悬空轻拂（Open-Hand Air Flick）状态机 + 幅度惯性多页滑行引擎：
 * - 轻挥（小幅度/轻手速）：瞬发步进 1 页并干脆磁吸落位；
 * - 大挥（大幅度/高动量）：在同次前挥冲程内实时按挥手物理幅度 ΔX 与峰值手速追加目标页数（最多连滑 5 页），
 *   并自动切入低阻尼飞轮惯性滑行态，逐张滑过中心并在终点平滑磁吸落位；
 * - 收手防回弹：回手方向必须完成低速停顿蓄力复位（|vx| < 0.15m/s 持续 >= 80ms 或离开热区）才解锁，绝不把页面带回。
 */
class OpenHandAirFlickEngine(
    var onFlickTriggered: ((direction: Int, newIndex: Int) -> Unit)? = null,
    var onItemSnapped: ((index: Int) -> Unit)? = null,
) {
    enum class ClutchPhase {
        IDLE,
        STROKE_ACTIVE,
        COOLDOWN,
        ANTI_REBOUND,
    }

    private enum class HandSide {
        LEFT,
        RIGHT,
    }

    private class SingleHandTracker {
        var initialized: Boolean = false
        var emaWorldPos: Vector3 = Vector3.ZERO
        var localPosDeck: Vector3 = Vector3.ZERO
        var localVelDeck: Vector3 = Vector3.ZERO
        var inHotzone: Boolean = false
        var inFollowThrough: Boolean = false
        var isOpenHand: Boolean = false
        var lowSpeedDwellAccumMs: Float = 0f

        // 记录当前单向起手起点 X，使触发瞬间即可精确计量完整挥手物理幅度 |localX - waveOriginX|
        var waveDirSign: Int = 0 // +1: 向左挥(vx<0), -1: 向右挥(vx>0)
        var waveOriginX: Float = 0f

        fun reset() {
            initialized = false
            emaWorldPos = Vector3.ZERO
            localPosDeck = Vector3.ZERO
            localVelDeck = Vector3.ZERO
            inHotzone = false
            inFollowThrough = false
            isOpenHand = false
            lowSpeedDwellAccumMs = 0f
            waveDirSign = 0
            waveOriginX = 0f
        }
    }

    private val leftTracker = SingleHandTracker()
    private val rightTracker = SingleHandTracker()

    var itemCount: Int = 0
        private set
    var targetIndex: Int = 0
        private set
    var currentPos: Float = 0f
        private set
    var currentVelocity: Float = 0f
        private set

    var phase: ClutchPhase = ClutchPhase.IDLE
        private set
    var anyHandInHotzone: Boolean = false
        private set

    // 当前活跃前挥冲程（用于按挥手幅度追加惯性多页）
    private var activeStrokeSide: HandSide? = null
    private var activeStrokeStartMs: Long = 0L
    private var activeStrokeOriginX: Float = 0f
    private var activeStrokeBaseIndex: Int = 0
    private var activeStrokeCommittedSteps: Int = 0
    private var activeStrokePeakSpeed: Float = 0f

    private var cooldownUntilMs: Long = 0L
    private var lastDir: Int = 0 // +1: 向左挥(下一页), -1: 向右挥(上一页)
    private var lastTriggerSide: HandSide? = null
    private var reverseUnlocked: Boolean = true
    private var pendingSnapNotification: Boolean = false
    private var lastNotifiedSnapIndex: Int = 0
    private var lastPassingTickSlot: Int = 0
    private var lastStickStepMs: Long = 0L

    fun syncItemCount(count: Int, resetToZero: Boolean = false, initialIndex: Int = 0) {
        val safeCount = count.coerceAtLeast(0)
        itemCount = safeCount
        if (safeCount == 0) {
            targetIndex = 0
            currentPos = 0f
            currentVelocity = 0f
            pendingSnapNotification = false
            return
        }
        val maxIdx = safeCount - 1
        if (resetToZero) {
            val startIdx = initialIndex.coerceIn(0, maxIdx)
            targetIndex = startIdx
            currentPos = startIdx.toFloat()
            currentVelocity = 0f
            phase = ClutchPhase.IDLE
            activeStrokeSide = null
            lastDir = 0
            reverseUnlocked = true
            pendingSnapNotification = false
            lastNotifiedSnapIndex = startIdx
            lastPassingTickSlot = startIdx
            leftTracker.reset()
            rightTracker.reset()
        } else if (targetIndex > maxIdx) {
            targetIndex = maxIdx
            currentPos = currentPos.coerceIn(0f, maxIdx.toFloat())
            pendingSnapNotification = true
        }
    }

    fun jumpToIndex(index: Int, impulseHint: Float = 0f) {
        if (itemCount <= 0) return
        val clamped = index.coerceIn(0, itemCount - 1)
        if (clamped == targetIndex && abs(currentPos - clamped) < 0.005f) return
        targetIndex = clamped
        if (impulseHint != 0f) {
            currentVelocity = (currentVelocity + impulseHint).coerceIn(-9f, 9f)
        }
        pendingSnapNotification = true
    }

    fun stepControllerThumbstick(stickX: Float, nowMs: Long, cfg: OpenHandAirFlickConfig) {
        if (itemCount <= 1) return
        if (abs(stickX) < 0.62f || nowMs - lastStickStepMs < cfg.cooldownMs) return
        lastStickStepMs = nowMs
        val dir = if (stickX > 0f) +1 else -1
        val next = (targetIndex + dir).coerceIn(0, itemCount - 1)
        if (next != targetIndex) {
            targetIndex = next
            currentVelocity = dir * 3.2f
            pendingSnapNotification = true
            onFlickTriggered?.invoke(dir, next)
        }
    }

    fun step(
        dtRaw: Float,
        nowMs: Long,
        worldToDeckLocal: ((Vector3) -> Vector3)?,
        handData: HandTrackingData?,
        cfg: OpenHandAirFlickConfig = AirFlickLiveTuning.config,
    ) {
        val dt = dtRaw.coerceIn(0.002f, 0.050f)

        if (worldToDeckLocal != null && itemCount > 0) {
            val bounds = cfg.computeHotzoneLocalBounds()
            updateSingleHand(
                pose = handData?.left,
                tracker = leftTracker,
                dt = dt,
                worldToDeckLocal = worldToDeckLocal,
                bounds = bounds,
                cfg = cfg,
            )
            updateSingleHand(
                pose = handData?.right,
                tracker = rightTracker,
                dt = dt,
                worldToDeckLocal = worldToDeckLocal,
                bounds = bounds,
                cfg = cfg,
            )
            anyHandInHotzone = (leftTracker.inHotzone && leftTracker.isOpenHand) ||
                (rightTracker.inHotzone && rightTracker.isOpenHand)

            evaluateAmplitudeInertiaClutch(nowMs = nowMs, cfg = cfg)
        } else {
            leftTracker.reset()
            rightTracker.reset()
            activeStrokeSide = null
            anyHandInHotzone = false
        }

        // 自适应惯性滑行 + 终点磁吸弹簧积分：
        // - 当剩余距离 > 1.15 页（大幅度多页连翻途中）采用低阻尼惯性滑行参数，呈现顺滑惯性飞轮感；
        // - 当接近目标页 <= 1.15 页时平滑切回高刚度临界阻尼弹簧，干脆磁吸停稳！
        if (itemCount > 0) {
            val subSteps = 2
            val subDt = dt / subSteps.toFloat()
            val goal = targetIndex.toFloat()
            repeat(subSteps) {
                val displacement = goal - currentPos
                val remDist = abs(displacement)
                val glideBlend = ((remDist - 0.85f) / 1.15f).coerceIn(0f, 1f)
                val effK = cfg.springStiffness + (cfg.multiPageGlideStiffness - cfg.springStiffness) * glideBlend
                val effC = cfg.springDamping + (cfg.multiPageGlideDamping - cfg.springDamping) * glideBlend
                val accel = effK * displacement - effC * currentVelocity
                currentVelocity += accel * subDt
                currentPos += currentVelocity * subDt
            }

            // 多页惯性滑行途中，每跨过一张中间卡片触发一次刻度轻响反馈
            val nearestSlot = currentPos.roundToInt().coerceIn(0, itemCount - 1)
            if (nearestSlot != lastPassingTickSlot) {
                lastPassingTickSlot = nearestSlot
                if (nearestSlot != targetIndex) {
                    onFlickTriggered?.invoke(lastDir, nearestSlot)
                }
            }

            if (abs(goal - currentPos) < 0.0025f && abs(currentVelocity) < 0.015f) {
                currentPos = goal
                currentVelocity = 0f
                lastPassingTickSlot = targetIndex
                if (pendingSnapNotification || lastNotifiedSnapIndex != targetIndex) {
                    pendingSnapNotification = false
                    lastNotifiedSnapIndex = targetIndex
                    onItemSnapped?.invoke(targetIndex)
                }
            }
        }
    }

    /**
     * 三卡紧凑弧形排布：
     * - 静止时严格只显示 3 张卡片（offset = -1, 0, +1），offset = ±2 及以外 100% 自动隐藏；
     * - 翻页滚动途中，离开 ±1 的旧卡在 [1.02, 1.56] 区间平滑渐隐，进入 ±1 的新卡平滑渐显。
     */
    fun computeArcCardPose(
        index: Int,
        baseScale: Float,
        deckTiltPitchDeg: Float = -22f,
        cfg: OpenHandAirFlickConfig = AirFlickLiveTuning.config,
    ): ArcCardSpatialPose {
        val offset = index.toFloat() - currentPos
        val absOff = abs(offset)
        if (absOff >= cfg.threeCardHideCutoffOffset) {
            return ArcCardSpatialPose(
                localPosition = Vector3(offset * cfg.arcLateralSpacingMeters, 0f, -0.15f),
                localRotation = Quat.identity(),
                scaleFactor = baseScale * cfg.outerCardMinScale,
                visualAlpha = 0f,
                isVisible = false,
            )
        }

        val tFocus = (1f - absOff.coerceIn(0f, 1f))
        val focusSmooth = tFocus * tFocus * (3f - 2f * tFocus)

        // 紧凑浅弧横向间距（卡片之间仅保留约 1cm 精致间隙）
        val arcAngleRad = (offset * 0.19f).coerceIn(-0.42f, 0.42f)
        val radius = cfg.arcLateralSpacingMeters / 0.19f
        val posX = sin(arcAngleRad) * radius
        val shallowArcDropZ = (1f - cos(arcAngleRad)) * radius * 0.45f
        val extraEdgeDropZ = (absOff - 1f).coerceAtLeast(0f) * 0.035f
        val posZ = (cfg.focusForwardPopMeters * focusSmooth) - shallowArcDropZ - extraEdgeDropZ
        val posY = -absOff.coerceAtMost(1.5f) * 0.004f

        val relativeScale = if (absOff <= 1f) {
            cfg.sideCardScaleAtOne + (1f - cfg.sideCardScaleAtOne) * focusSmooth
        } else {
            val edgeFrac = ((absOff - 1f) / (cfg.threeCardHideCutoffOffset - 1f).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
            cfg.sideCardScaleAtOne + (cfg.outerCardMinScale - cfg.sideCardScaleAtOne) * edgeFrac
        }

        val inwardYawDeg = (-offset * cfg.sideInwardYawDeg)
            .coerceIn(-cfg.maxInwardYawDeg, cfg.maxInwardYawDeg) * (1f - 0.70f * focusSmooth)
        val bankingDeg = (-currentVelocity * cfg.bankingTiltGainDeg)
            .coerceIn(-cfg.maxBankingTiltDeg, cfg.maxBankingTiltDeg)
        val dynamicYawDeg = inwardYawDeg + bankingDeg * 0.45f
        val dynamicRollDeg = bankingDeg * (0.60f + 0.40f * focusSmooth)

        val localRot = EulerAngles(
            deckTiltPitchDeg,
            dynamicYawDeg,
            dynamicRollDeg,
        ).toQuat()

        // 三卡严格显隐包络：|offset| <= 1.02 清晰展示三张卡，1.02 -> 1.56 余弦平滑隐去
        val alpha = when {
            absOff <= 0.20f -> 1.0f
            absOff <= cfg.threeCardFadeStartOffset -> {
                val sideT = ((absOff - 0.20f) / (cfg.threeCardFadeStartOffset - 0.20f).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
                1.0f - 0.12f * sideT
            }
            else -> {
                val fadeSpan = (cfg.threeCardHideCutoffOffset - cfg.threeCardFadeStartOffset).coerceAtLeast(0.08f)
                val u = ((absOff - cfg.threeCardFadeStartOffset) / fadeSpan).coerceIn(0f, 1f)
                val cosineOut = 0.5f * (1f + cos(PI.toFloat() * u))
                (0.88f * cosineOut).coerceIn(0f, 0.88f)
            }
        }

        return ArcCardSpatialPose(
            localPosition = Vector3(posX, posY, posZ),
            localRotation = localRot,
            scaleFactor = baseScale * relativeScale,
            visualAlpha = alpha,
            isVisible = alpha > 0.02f,
        )
    }

    private fun updateSingleHand(
        pose: HandPose?,
        tracker: SingleHandTracker,
        dt: Float,
        worldToDeckLocal: (Vector3) -> Vector3,
        bounds: CardHotzoneLocalBounds,
        cfg: OpenHandAirFlickConfig,
    ) {
        if (pose == null) {
            tracker.reset()
            return
        }
        val palmPos = pose[HandJoint.Index.PALM].position
        val wristPos = pose[HandJoint.Index.WRIST].position
        val anchorRaw = when {
            palmPos != Vector3.ZERO -> palmPos
            wristPos != Vector3.ZERO -> wristPos
            else -> {
                tracker.reset()
                return
            }
        }

        val palmRef = if (palmPos != Vector3.ZERO) palmPos else wristPos
        var tipDistSum = 0f
        var tipCount = 0
        val tipIndices = arrayOf(
            HandJoint.Index.INDEX_TIP,
            HandJoint.Index.MIDDLE_TIP,
            HandJoint.Index.RING_TIP,
            HandJoint.Index.LITTLE_TIP,
        )
        for (ti in tipIndices) {
            val tp = pose[ti].position
            if (tp != Vector3.ZERO) {
                tipDistSum += dist3(tp, palmRef)
                tipCount++
            }
        }
        val openThreshold = if (palmPos != Vector3.ZERO) {
            cfg.minOpenHandRadiusMeters
        } else {
            cfg.minOpenHandRadiusMeters * 1.25f
        }
        tracker.isOpenHand = tipCount == 0 || (tipDistSum / tipCount.toFloat()) >= openThreshold

        val alpha = cfg.emaAlpha.coerceIn(0.15f, 0.85f)
        val prevEma = if (tracker.initialized) tracker.emaWorldPos else anchorRaw
        val nextEma = if (!tracker.initialized) {
            tracker.initialized = true
            anchorRaw
        } else {
            Vector3(
                prevEma.x + alpha * (anchorRaw.x - prevEma.x),
                prevEma.y + alpha * (anchorRaw.y - prevEma.y),
                prevEma.z + alpha * (anchorRaw.z - prevEma.z),
            )
        }
        tracker.emaWorldPos = nextEma

        // 统一转换到 nearDeckRoot 局部坐标系：
        // - 速度与位移全程只用平滑后的掌心质心 (nextEma / prevEma 同帧局部差商)，彻底隔绝手指屈伸伪速度尖峰；
        // - 入盒激活同时检测掌心或食指指尖，伸手指尖入盒即可灵敏点亮感应区。
        val curDeckPos = worldToDeckLocal(nextEma)
        val localVel = if (prevEma === anchorRaw) {
            Vector3.ZERO
        } else {
            val prevDeckPos = worldToDeckLocal(prevEma)
            Vector3(
                (curDeckPos.x - prevDeckPos.x) / dt,
                (curDeckPos.y - prevDeckPos.y) / dt,
                (curDeckPos.z - prevDeckPos.z) / dt,
            )
        }

        val indexTipWorld = pose[HandJoint.Index.INDEX_TIP].position
        val indexTipDeckPos = if (indexTipWorld != Vector3.ZERO) worldToDeckLocal(indexTipWorld) else null
        val palmInBox = bounds.contains(curDeckPos)
        val indexInBox = indexTipDeckPos != null && bounds.contains(indexTipDeckPos)

        tracker.localPosDeck = curDeckPos
        tracker.localVelDeck = localVel
        tracker.inHotzone = palmInBox || indexInBox
        tracker.inFollowThrough = tracker.inHotzone ||
            bounds.containsFollowThrough(curDeckPos) ||
            (indexTipDeckPos != null && bounds.containsFollowThrough(indexTipDeckPos))

        val vx = localVel.x
        val localX = curDeckPos.x

        // 实时锚定单向挥手起点 X（在盒内或顺势挥出采样期内保持起点不丢失）
        val moveSign = when {
            vx < -0.16f -> +1
            vx > 0.16f -> -1
            else -> 0
        }
        if (!tracker.inFollowThrough || moveSign == 0) {
            tracker.waveDirSign = 0
            tracker.waveOriginX = localX
        } else if (moveSign != tracker.waveDirSign) {
            tracker.waveDirSign = moveSign
            tracker.waveOriginX = localX
        }

        if (!tracker.inHotzone) {
            tracker.lowSpeedDwellAccumMs = cfg.resetDwellMs.toFloat()
        } else if (abs(vx) < cfg.resetVelocityThreshold) {
            tracker.lowSpeedDwellAccumMs = (tracker.lowSpeedDwellAccumMs + dt * 1000f)
                .coerceAtMost(1000f)
        } else {
            tracker.lowSpeedDwellAccumMs = 0f
        }
    }

    private fun trackerFor(side: HandSide): SingleHandTracker =
        if (side == HandSide.LEFT) leftTracker else rightTracker

    private fun computeStepsFromAmplitudeAndSpeed(
        strokeAmpMeters: Float,
        peakSpeed: Float,
        cfg: OpenHandAirFlickConfig,
    ): Int {
        // 硬性幅度门控：只要实际挥手位移 <= singlePageAmpMeters (6.0cm)，无论手腕抖得多快都 100% 锁定只翻 1 页
        if (strokeAmpMeters <= cfg.singlePageAmpMeters) {
            return 1
        }
        val ampExtra = ((strokeAmpMeters - cfg.singlePageAmpMeters) / cfg.extraPageAmpStepMeters.coerceAtLeast(0.03f))
            .coerceAtLeast(0f)
        val speedExtra = ((peakSpeed - (cfg.triggerVelocity + 0.58f)) / 0.55f)
            .coerceAtLeast(0f)
        return (1f + 0.85f * ampExtra + 0.35f * speedExtra)
            .roundToInt()
            .coerceIn(1, cfg.maxPagesPerSweep.coerceAtLeast(1))
    }

    private fun evaluateAmplitudeInertiaClutch(nowMs: Long, cfg: OpenHandAirFlickConfig) {
        // A. 若已在卡片包围盒内起手触发，单次前挥冲程内允许顺势向外挥出 (inFollowThrough) 完整采样挥手幅度！
        val strokeSide = activeStrokeSide
        if (strokeSide != null) {
            val tr = trackerFor(strokeSide)
            val elapsedStrokeMs = nowMs - activeStrokeStartMs
            val vx = tr.localVelDeck.x
            // lastDir = +1 对应向左挥 (vx < 0)，sameDirSpeed > 0 表示仍在继续顺向挥动
            val sameDirSpeed = if (lastDir > 0) -vx else vx

            if (tr.initialized &&
                tr.inFollowThrough &&
                tr.isOpenHand &&
                elapsedStrokeMs <= cfg.maxStrokeDurationMs &&
                sameDirSpeed >= cfg.strokeContinueSpeed
            ) {
                phase = ClutchPhase.STROKE_ACTIVE
                activeStrokePeakSpeed = max(activeStrokePeakSpeed, sameDirSpeed)
                val strokeAmpMeters = abs(tr.localPosDeck.x - activeStrokeOriginX)
                val desiredTotalSteps = computeStepsFromAmplitudeAndSpeed(
                    strokeAmpMeters = strokeAmpMeters,
                    peakSpeed = activeStrokePeakSpeed,
                    cfg = cfg,
                )

                if (desiredTotalSteps > activeStrokeCommittedSteps) {
                    val prevTarget = targetIndex
                    activeStrokeCommittedSteps = desiredTotalSteps
                    val nextTarget = (activeStrokeBaseIndex + lastDir * desiredTotalSteps)
                        .coerceIn(0, (itemCount - 1).coerceAtLeast(0))
                    targetIndex = nextTarget
                    if (nextTarget != prevTarget) {
                        val boostSpeed = (lastDir.toFloat() * (activeStrokePeakSpeed * cfg.impulseVelocityGain + desiredTotalSteps * 1.15f))
                            .coerceIn(-cfg.maxImpulseCardsPerSec, cfg.maxImpulseCardsPerSec)
                        currentVelocity = if (lastDir > 0) {
                            max(currentVelocity, boostSpeed)
                        } else {
                            min(currentVelocity, boostSpeed)
                        }
                        pendingSnapNotification = true
                    }
                }
                return
            } else {
                // 前挥冲程自然结束，转入冷却锁与反向收手防回弹锁
                activeStrokeSide = null
                cooldownUntilMs = nowMs + cfg.cooldownMs
                reverseUnlocked = false
                tr.lowSpeedDwellAccumMs = 0f
                phase = ClutchPhase.COOLDOWN
                return
            }
        }

        // B. 检测触发手是否已完成“停顿蓄力复位” (|vx| < 0.15 m/s 持续 >= 80ms) 或已离开包围盒
        if (!reverseUnlocked) {
            val triggerTracker = lastTriggerSide?.let { trackerFor(it) }
            val resetSatisfied = if (triggerTracker != null) {
                !triggerTracker.initialized ||
                    !triggerTracker.inHotzone ||
                    triggerTracker.lowSpeedDwellAccumMs >= cfg.resetDwellMs.toFloat()
            } else {
                (!leftTracker.inHotzone || leftTracker.lowSpeedDwellAccumMs >= cfg.resetDwellMs.toFloat()) &&
                    (!rightTracker.inHotzone || rightTracker.lowSpeedDwellAccumMs >= cfg.resetDwellMs.toFloat())
            }
            if (resetSatisfied) {
                reverseUnlocked = true
            }
        }

        if (nowMs < cooldownUntilMs) {
            phase = ClutchPhase.COOLDOWN
            return
        }

        phase = if (reverseUnlocked) ClutchPhase.IDLE else ClutchPhase.ANTI_REBOUND

        // C. 寻找新的起手轻拂触发 —— 严格要求手必须位于卡片近场包围盒内 (tracker.inHotzone == true)！
        var bestSide: HandSide? = null
        var bestVx = 0f

        fun inspectCandidate(side: HandSide, tracker: SingleHandTracker) {
            if (!tracker.initialized || !tracker.inHotzone || !tracker.isOpenHand) return
            val vx = tracker.localVelDeck.x
            val vy = tracker.localVelDeck.y
            val vz = tracker.localVelDeck.z
            val speedX = abs(vx)
            val orthoMax = max(abs(vy), abs(vz))
            if (speedX >= cfg.triggerVelocity && speedX > cfg.axisDominanceRatio * orthoMax) {
                if (speedX > abs(bestVx)) {
                    bestVx = vx
                    bestSide = side
                }
            }
        }

        inspectCandidate(HandSide.RIGHT, rightTracker)
        inspectCandidate(HandSide.LEFT, leftTracker)

        val chosenSide = bestSide ?: return
        val candidateDir = if (bestVx < 0f) +1 else -1

        if (lastDir != 0 && candidateDir != lastDir && !reverseUnlocked) {
            return
        }

        // D. 起手第 0 帧即刻响应第 1 页（零延迟快起），同时开启 STROKE_ACTIVE 监测后续挥手幅度！
        val chosenTracker = trackerFor(chosenSide)
        lastDir = candidateDir
        lastTriggerSide = chosenSide
        reverseUnlocked = false
        chosenTracker.lowSpeedDwellAccumMs = 0f

        activeStrokeSide = chosenSide
        activeStrokeStartMs = nowMs
        activeStrokeOriginX = if (chosenTracker.waveDirSign == candidateDir) {
            chosenTracker.waveOriginX
        } else {
            chosenTracker.localPosDeck.x
        }
        activeStrokeBaseIndex = targetIndex
        activeStrokePeakSpeed = abs(bestVx)
        val initAmpMeters = abs(chosenTracker.localPosDeck.x - activeStrokeOriginX)
        val initSteps = computeStepsFromAmplitudeAndSpeed(
            strokeAmpMeters = initAmpMeters,
            peakSpeed = activeStrokePeakSpeed,
            cfg = cfg,
        )
        activeStrokeCommittedSteps = initSteps
        phase = ClutchPhase.STROKE_ACTIVE

        val prevTarget = targetIndex
        val nextTarget = (prevTarget + candidateDir * initSteps).coerceIn(0, (itemCount - 1).coerceAtLeast(0))
        targetIndex = nextTarget
        lastPassingTickSlot = prevTarget

        val signedSpeed = candidateDir.toFloat() * abs(bestVx)
        if (nextTarget != prevTarget) {
            val impulse = (candidateDir.toFloat() * (abs(bestVx) * cfg.impulseVelocityGain + (initSteps - 1) * 1.15f))
                .coerceIn(-cfg.maxImpulseCardsPerSec, cfg.maxImpulseCardsPerSec)
            currentVelocity = if (candidateDir > 0) {
                max(currentVelocity, impulse)
            } else {
                min(currentVelocity, impulse)
            }
            pendingSnapNotification = true
            onFlickTriggered?.invoke(candidateDir, nextTarget)
        } else {
            currentVelocity = (signedSpeed * cfg.boundaryImpulseGain).coerceIn(-2.8f, 2.8f)
            pendingSnapNotification = true
        }
    }
}

internal fun rotateVecByQuat(q: Quat, vx: Float, vy: Float, vz: Float): Vector3 {
    val tx = 2f * (q.y * vz - q.z * vy)
    val ty = 2f * (q.z * vx - q.x * vz)
    val tz = 2f * (q.x * vy - q.y * vx)
    return Vector3(
        vx + q.w * tx + (q.y * tz - q.z * ty),
        vy + q.w * ty + (q.z * tx - q.x * tz),
        vz + q.w * tz + (q.x * ty - q.y * tx),
    )
}

internal fun mulQuat(a: Quat, b: Quat): Quat = Quat(
    a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
    a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
    a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
    a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
)

private fun dist3(a: Vector3, b: Vector3): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    val dz = a.z - b.z
    return sqrt(dx * dx + dy * dy + dz * dz)
}

/**
 * 中心焦点卡「食指下压触发」机械键程状态机 (Index-Finger Downward Press Engine)：
 * 1. 仅跟踪左手或右手食指尖 (INDEX_TIP) 在中心卡持久包围盒内的三维运动；
 * 2. 只有当食指在点击包围盒内【向下 (-Y)】按压行程 >= tapDownTravelMeters，且下压速度 vy <= -tapMinDownVelocity、
 *    竖直下压分量占主导 (|vy| >= ratio * |vx|) 时才触发生效——向上抬指、悬停或左右挥手翻页均绝不误触；
 * 3. 触发后进入键程锁死态 (armed = false)，需食指向上回抬一定回程或离开点击盒后才重新上膛，模拟真实机械按键手感。
 */
class IndexFingerDownPressEngine(
    var onCardDownPressed: ((cardIndex: Int, downTravelMeters: Float) -> Unit)? = null,
) {
    private class SingleFingerTapTracker {
        var initialized: Boolean = false
        var emaWorldPos: Vector3 = Vector3.ZERO
        var prevDeckPos: Vector3 = Vector3.ZERO
        var curDeckPos: Vector3 = Vector3.ZERO
        var localVelDeck: Vector3 = Vector3.ZERO
        var inTapBox: Boolean = false
        var nearTapApproach: Boolean = false
        var armed: Boolean = true
        var peakYInBox: Float = 0f
        var downTravelMeters: Float = 0f
        var triggerLatchedY: Float = 0f

        fun reset() {
            initialized = false
            emaWorldPos = Vector3.ZERO
            prevDeckPos = Vector3.ZERO
            curDeckPos = Vector3.ZERO
            localVelDeck = Vector3.ZERO
            inTapBox = false
            nearTapApproach = false
            armed = true
            peakYInBox = 0f
            downTravelMeters = 0f
            triggerLatchedY = 0f
        }
    }

    private val leftFinger = SingleFingerTapTracker()
    private val rightFinger = SingleFingerTapTracker()

    var anyFingerInTapBox: Boolean = false
        private set
    var anyFingerArmedInBox: Boolean = false
        private set
    var activeDownTravelMeters: Float = 0f
        private set
    var pressProgress: Float = 0f
        private set
    var activeFingerDeckPos: Vector3? = null
        private set
    var activeTriggerPlaneY: Float? = null
        private set

    var triggerCount: Int = 0
        private set
    var lastTriggeredAtMs: Long = 0L
        private set
    var lastTriggeredTravelCm: Float = 0f
        private set
    private var cooldownUntilMs: Long = 0L

    fun isTriggerFlashActive(nowMs: Long, flashDurationMs: Long = 420L): Boolean =
        lastTriggeredAtMs > 0L && (nowMs - lastTriggeredAtMs) in 0L..flashDurationMs

    fun resetAll() {
        leftFinger.reset()
        rightFinger.reset()
        anyFingerInTapBox = false
        anyFingerArmedInBox = false
        activeDownTravelMeters = 0f
        pressProgress = 0f
        activeFingerDeckPos = null
        activeTriggerPlaneY = null
    }

    fun step(
        dtRaw: Float,
        nowMs: Long,
        worldToDeckLocal: ((Vector3) -> Vector3)?,
        handData: HandTrackingData?,
        focusedCardIndex: Int,
        isCarouselBusy: Boolean,
        cfg: OpenHandAirFlickConfig = AirFlickLiveTuning.config,
    ) {
        val dt = dtRaw.coerceIn(0.002f, 0.050f)
        if (worldToDeckLocal == null || focusedCardIndex < 0) {
            resetAll()
            return
        }

        val bounds = cfg.computeCenterTapLocalBounds()
        val firedRight = stepSingleFinger(
            pose = handData?.right,
            tr = rightFinger,
            dt = dt,
            nowMs = nowMs,
            worldToDeckLocal = worldToDeckLocal,
            bounds = bounds,
            isCarouselBusy = isCarouselBusy,
            cfg = cfg,
        )
        val firedLeft = if (!firedRight) {
            stepSingleFinger(
                pose = handData?.left,
                tr = leftFinger,
                dt = dt,
                nowMs = nowMs,
                worldToDeckLocal = worldToDeckLocal,
                bounds = bounds,
                isCarouselBusy = isCarouselBusy,
                cfg = cfg,
            )
        } else {
            false
        }

        if (firedRight || firedLeft) {
            val winner = if (firedRight) rightFinger else leftFinger
            onCardDownPressed?.invoke(focusedCardIndex, winner.downTravelMeters)
        }

        anyFingerInTapBox = leftFinger.inTapBox || rightFinger.inTapBox
        anyFingerArmedInBox = (leftFinger.inTapBox && leftFinger.armed) || (rightFinger.inTapBox && rightFinger.armed)

        // 选取当前最活跃的食指用于渲染 3D 指尖光点、下压进度与目标触发横线
        val primary = when {
            rightFinger.inTapBox && leftFinger.inTapBox ->
                if (rightFinger.downTravelMeters >= leftFinger.downTravelMeters) rightFinger else leftFinger
            rightFinger.inTapBox -> rightFinger
            leftFinger.inTapBox -> leftFinger
            rightFinger.nearTapApproach && leftFinger.nearTapApproach ->
                if (abs(rightFinger.curDeckPos.z - bounds.centerZ) <= abs(leftFinger.curDeckPos.z - bounds.centerZ)) rightFinger else leftFinger
            rightFinger.nearTapApproach -> rightFinger
            leftFinger.nearTapApproach -> leftFinger
            else -> null
        }

        val reqTravel = cfg.tapDownTravelMeters.coerceAtLeast(0.005f)
        if (primary != null && primary.inTapBox) {
            activeDownTravelMeters = primary.downTravelMeters
            val rawProg = (primary.downTravelMeters / reqTravel).coerceIn(0f, 1f)
            pressProgress += (rawProg - pressProgress) * (dt * 24f).coerceAtMost(1f)
            activeFingerDeckPos = primary.curDeckPos
            activeTriggerPlaneY = if (primary.armed) {
                (primary.peakYInBox - reqTravel).coerceIn(bounds.minY, bounds.maxY)
            } else {
                primary.triggerLatchedY.coerceIn(bounds.minY, bounds.maxY)
            }
        } else {
            activeDownTravelMeters = 0f
            pressProgress += (0f - pressProgress) * (dt * 18f).coerceAtMost(1f)
            if (pressProgress < 0.005f) pressProgress = 0f
            activeFingerDeckPos = primary?.curDeckPos
            activeTriggerPlaneY = null
        }
    }

    private fun stepSingleFinger(
        pose: HandPose?,
        tr: SingleFingerTapTracker,
        dt: Float,
        nowMs: Long,
        worldToDeckLocal: (Vector3) -> Vector3,
        bounds: CardHotzoneLocalBounds,
        isCarouselBusy: Boolean,
        cfg: OpenHandAirFlickConfig,
    ): Boolean {
        if (pose == null) {
            tr.reset()
            return false
        }
        val tipWorld = pose[HandJoint.Index.INDEX_TIP].position
        if (tipWorld == Vector3.ZERO) {
            tr.reset()
            return false
        }

        val emaAlpha = 0.54f
        val wasInit = tr.initialized
        val prevEma = if (wasInit) tr.emaWorldPos else tipWorld
        val nextEma = if (!wasInit) {
            tr.initialized = true
            tipWorld
        } else {
            Vector3(
                prevEma.x + emaAlpha * (tipWorld.x - prevEma.x),
                prevEma.y + emaAlpha * (tipWorld.y - prevEma.y),
                prevEma.z + emaAlpha * (tipWorld.z - prevEma.z),
            )
        }
        tr.emaWorldPos = nextEma

        val curDeck = worldToDeckLocal(nextEma)
        val velDeck = if (!wasInit) {
            Vector3.ZERO
        } else {
            val prevDeckSameFrame = worldToDeckLocal(prevEma)
            Vector3(
                (curDeck.x - prevDeckSameFrame.x) / dt,
                (curDeck.y - prevDeckSameFrame.y) / dt,
                (curDeck.z - prevDeckSameFrame.z) / dt,
            )
        }

        val prevWasInBox = tr.inTapBox
        val prevY = tr.curDeckPos.y
        tr.prevDeckPos = tr.curDeckPos
        tr.curDeckPos = curDeck
        tr.localVelDeck = velDeck

        val inside = bounds.contains(curDeck)
        val nearMargin = 0.085f
        tr.nearTapApproach = inside || (
            curDeck.x in (bounds.minX - nearMargin)..(bounds.maxX + nearMargin) &&
                curDeck.y in (bounds.minY - nearMargin)..(bounds.maxY + nearMargin) &&
                curDeck.z in (bounds.minZ - nearMargin)..(bounds.maxZ + nearMargin)
            )

        if (!inside) {
            tr.inTapBox = false
            tr.armed = true
            tr.downTravelMeters = 0f
            return false
        }

        tr.inTapBox = true
        if (!prevWasInBox) {
            tr.armed = true
            // 若食指从顶面 (maxY) 向下刺入盒内，直接以顶面 maxY 为起压基准点，快速下戳不丢行程
            tr.peakYInBox = if (wasInit && prevY > bounds.maxY) bounds.maxY else curDeck.y
            tr.downTravelMeters = (tr.peakYInBox - curDeck.y).coerceAtLeast(0f)
        }

        val reqTravel = cfg.tapDownTravelMeters.coerceAtLeast(0.005f)
        if (!tr.armed) {
            tr.downTravelMeters = reqTravel
            val releaseLift = max(0.010f, reqTravel * 0.48f)
            if (curDeck.y >= tr.triggerLatchedY + releaseLift) {
                tr.armed = true
                tr.peakYInBox = curDeck.y
                tr.downTravelMeters = 0f
            }
            return false
        }

        if (curDeck.y > tr.peakYInBox) {
            tr.peakYInBox = curDeck.y
        }
        tr.downTravelMeters = (tr.peakYInBox - curDeck.y).coerceAtLeast(0f)

        val vy = velDeck.y
        val vx = velDeck.x
        // 严格要求：卡片静止非翻页途中 + 冷却已过 + 向下位移达标 + 正在向下运动 (vy < 0) + 竖直下压主导于水平挥动
        if (!isCarouselBusy &&
            nowMs >= cooldownUntilMs &&
            tr.downTravelMeters >= reqTravel &&
            vy <= -cfg.tapMinDownVelocity &&
            abs(vy) >= cfg.tapVerticalDominanceRatio * abs(vx)
        ) {
            tr.armed = false
            tr.triggerLatchedY = curDeck.y
            cooldownUntilMs = nowMs + cfg.tapCooldownMs
            lastTriggeredAtMs = nowMs
            lastTriggeredTravelCm = tr.downTravelMeters * 100f
            triggerCount += 1
            return true
        }
        return false
    }
}
