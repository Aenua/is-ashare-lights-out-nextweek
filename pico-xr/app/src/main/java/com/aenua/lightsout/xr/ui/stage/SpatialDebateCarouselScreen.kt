package com.aenua.lightsout.xr.ui.stage

import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aenua.lightsout.xr.model.DebateRunSnap
import com.aenua.lightsout.xr.model.NearStageState
import com.aenua.lightsout.xr.model.VersionMeta
import com.aenua.lightsout.xr.model.WeekPredictionGroup
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

private const val HAND_TRACKING_PERMISSION = "com.picovr.permission.HAND_TRACKING"
private const val REQ_HAND_TRACKING = 6021
private const val UNSCALED_DP_PER_METER = 1250f
private const val TARGET_CARD_PHYS_WIDTH_M = 0.116f // ~11.6cm x 14.6cm physical card at 36cm reach (~18.3° angular width)
private const val TARGET_DECK_FORWARD_FROM_EYE_M = 0.36f // ~36cm from HMD eyes (~27cm right in front of chest)
private const val TARGET_DECK_BELOW_EYE_M = 0.135f // ~13.5cm below eye horizon (~20.5° down -> visible in lower FOV, 0% K-line occlusion)
private const val DEFAULT_DECK_PITCH_DEG = 20f // +20° tilts bottom closer to hand & face upward toward eyes
private const val PLUS_HOVER_REST_M = 0.035f // +3.5cm stereoscopic hover above Launch card face
private const val PLUS_HOVER_BOTTOM_M = 0.004f // +0.4cm flush contact at 100% depression

private sealed class DebateCarouselSlot(val slotKey: String) {
    data object Launch : DebateCarouselSlot("slot-launch")
    data class Running(val run: DebateRunSnap) : DebateCarouselSlot("slot-running-${run.id.coerceAtLeast(0)}")
    data class Failed(val run: DebateRunSnap) : DebateCarouselSlot("slot-failed-${run.id}")
    data class Week(val group: WeekPredictionGroup) : DebateCarouselSlot("slot-week-${group.weekLabel}")
}

/**
 * 1€ (One-Euro) Speed-Adaptive Low-Pass Filter eliminating ±3mm stationary optical hand tremor
 * while preserving near-zero latency during brisk Unplugged-style fanning strokes.
 */
private class OneEuroFilter1D(
    private val minCutoff: Float = 1.55f,
    private val beta: Float = 16.0f,
    private val dCutoff: Float = 1.0f,
) {
    private var initialized = false
    private var xPrev = 0f
    private var dxPrev = 0f

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = (1.0f / (2.0f * PI.toFloat() * cutoff.coerceAtLeast(0.05f)))
        return 1.0f / (1.0f + tau / dt.coerceAtLeast(0.001f))
    }

    fun reset() {
        initialized = false
        dxPrev = 0f
    }

    fun filter(x: Float, dt: Float): Float {
        if (!initialized) {
            initialized = true
            xPrev = x
            dxPrev = 0f
            return x
        }
        val dx = (x - xPrev) / dt.coerceAtLeast(0.004f)
        val aD = alpha(dCutoff, dt)
        val edx = aD * dx + (1f - aD) * dxPrev
        dxPrev = edx
        val cutoff = minCutoff + beta * abs(edx)
        val aX = alpha(cutoff, dt)
        val hatX = aX * x + (1f - aX) * xPrev
        xPrev = hatX
        return hatX
    }

    val velocity: Float
        get() = dxPrev
}

private class OneEuroFilter3D(
    minCutoff: Float = 1.55f,
    beta: Float = 16.0f,
) {
    private val fx = OneEuroFilter1D(minCutoff, beta)
    private val fy = OneEuroFilter1D(minCutoff, beta)
    private val fz = OneEuroFilter1D(minCutoff, beta)
    var lastTimeMs: Long = 0L

    fun reset() {
        fx.reset()
        fy.reset()
        fz.reset()
        lastTimeMs = 0L
    }

    fun filter(v: Vector3, nowMs: Long): Vector3 {
        val dt = if (lastTimeMs <= 0L) 0.011f else ((nowMs - lastTimeMs) / 1000f).coerceIn(0.005f, 0.10f)
        lastTimeMs = nowMs
        return Vector3(
            fx.filter(v.x, dt),
            fy.filter(v.y, dt),
            fz.filter(v.z, dt),
        )
    }

    fun velocityVec(): Vector3 = Vector3(fx.velocity, fy.velocity, fz.velocity)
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

internal fun rotateVecByInverseQuat(q: Quat, v: Vector3): Vector3 {
    val ux = -q.x
    val uy = -q.y
    val uz = -q.z
    val tx = 2f * (uy * v.z - uz * v.y)
    val ty = 2f * (uz * v.x - ux * v.z)
    val tz = 2f * (ux * v.y - uy * v.x)
    return Vector3(
        v.x + q.w * tx + (uy * tz - uz * ty),
        v.y + q.w * ty + (uz * tx - ux * tz),
        v.z + q.w * tz + (ux * ty - uy * tx),
    )
}

/**
 * Live reference to `STAGE_IMMERSIVE_DEBATE`'s root `Stage` Entity (`(0,0,0)` on physical ground in Stage space),
 * allowing `CenterMarketWindow`'s `1.dp` `SpatialView` probe to call `probeEntity.convertPositionTo(..., stageRoot)`
 * across containers directly into `HMDTrackingProvider` / `HandTrackingProvider` Stage meters!
 */
object DebateStageCoordinateRegistry {
    var stageOriginEntity by mutableStateOf<Entity?>(null)
    // OpenXR LOCAL_FLOOR (Stage/HMD/Hands) minus OpenXR LOCAL (WindowContainer) vertical floor height in meters
    var sessionFloorOffsetY: Float? = null
}

/**
 * Shared 90Hz Spatial Pose & Stereoscopic Floating-Plus Bridge between `CenterMarketScreen`'s
 * `1.dp` `SpatialView` coordinate probe, the main Card Deck `Augment`, and the foreground `+` Disc `Augment`.
 */
@Stable
class DebateSpatialPoseBridge {
    // Live CenterMarketWindow back-plane center & dynamic scale in World Meters
    var windowOriginWorld by mutableStateOf(Vector3.ZERO)
        private set
    var windowRotWorld by mutableStateOf(Quat.identity())
        private set
    var windowDynamicScale by mutableFloatStateOf(1.0f)
        private set
    var hasWindowCalibration by mutableStateOf(false)
        private set

    // Anchored Near-Chest Card Deck Pose (snaps cleanly to 33cm in front of user's body on entry / re-anchor)
    var deckAnchored by mutableStateOf(false)
        private set
    var deckCenterWorld by mutableStateOf(Vector3(0f, 1.03f, -0.33f))
        private set
    var deckOffsetDp by mutableStateOf(DpOffset3D(0.dp, 232.dp, 900.dp))
        private set
    var deckYawDeg by mutableFloatStateOf(0f)
        private set
    var deckPitchDeg by mutableFloatStateOf(DEFAULT_DECK_PITCH_DEG)
        private set
    var cardPhysicalScale by mutableFloatStateOf(0.60f)
        private set

    // Orthonormal card-plane basis in Window Space & World Space (+R right, +U up card face, +N out of card face)
    private var rWin = Vector3(1f, 0f, 0f)
    private var uWin = Vector3(0f, 0.940f, -0.342f)
    private var nWin = Vector3(0f, 0.342f, 0.940f)
    private var rWorld = rWin
    private var uWorld = uWin
    private var nWorld = nWin

    // Stereoscopic Floating `+` Disc State (read by foreground 72x72.dp circular Augment)
    var floatingPlusVisible by mutableStateOf(true)
    var plusPressProgress by mutableFloatStateOf(0f)
    var plusHandNear by mutableStateOf(false)
    var plusSocketLocalXDp by mutableFloatStateOf(0f)
    var plusSocketLocalYDp by mutableFloatStateOf(-17f)
    var triggerDebateCallback: (() -> Unit)? = null

    fun resetAnchorForFreshEntry() {
        deckAnchored = false
        plusPressProgress = 0f
        plusHandNear = false
    }

    fun updateWindowWorldTransform(origin: Vector3, rot: Quat, scaleMetersPerUnit: Float) {
        val cleanScale = scaleMetersPerUnit.takeIf { it.isFinite() && it in 0.25f..4.5f } ?: 1.0f
        if (
            !hasWindowCalibration ||
            abs(origin.x - windowOriginWorld.x) > 0.004f ||
            abs(origin.y - windowOriginWorld.y) > 0.004f ||
            abs(origin.z - windowOriginWorld.z) > 0.004f ||
            abs(cleanScale - windowDynamicScale) > 0.01f
        ) {
            windowOriginWorld = origin
            windowRotWorld = rot
            windowDynamicScale = cleanScale
            hasWindowCalibration = true
            cardPhysicalScale = (TARGET_CARD_PHYS_WIDTH_M / (224f * 0.0008f * cleanScale)).coerceIn(0.32f, 0.72f)
            if (!deckAnchored) {
                // Pre-position relative to Stage origin eye estimate (0, origin.y, 0) if HMD hasn't emitted yet;
                // `deckAnchored` stays false so the first real `hmdPose` immediately locks onto the wearer's exact head pose.
                val estRelWorld = Vector3(
                    0f - origin.x,
                    (origin.y - TARGET_DECK_BELOW_EYE_M) - origin.y,
                    (-TARGET_DECK_FORWARD_FROM_EYE_M) - origin.z,
                )
                val relWinM = rotateVecByInverseQuat(rot, estRelWorld)
                val safeZWinM = relWinM.z.coerceIn(0.18f * cleanScale, 2.45f * cleanScale)
                val safeXWinM = relWinM.x.coerceIn(-1.35f * cleanScale, 1.35f * cleanScale)
                val safeYWinM = relWinM.y.coerceIn(-0.85f * cleanScale, 0.35f * cleanScale)
                deckOffsetDp = DpOffset3D(
                    ((safeXWinM / cleanScale) * UNSCALED_DP_PER_METER).dp,
                    (-(safeYWinM / cleanScale) * UNSCALED_DP_PER_METER).dp,
                    ((safeZWinM / cleanScale) * UNSCALED_DP_PER_METER).dp,
                )
            }
            // Re-project world basis
            rebuildBasisVectors()
        }
    }

    private fun rebuildBasisVectors() {
        val psi = Math.toRadians(deckYawDeg.toDouble())
        val theta = Math.toRadians(deckPitchDeg.toDouble())
        val sinPsi = sin(psi).toFloat()
        val cosPsi = cos(psi).toFloat()
        val sinTheta = sin(theta).toFloat()
        val cosTheta = cos(theta).toFloat()

        rWin = Vector3(cosPsi, 0f, -sinPsi)
        uWin = Vector3(-sinTheta * sinPsi, cosTheta, -sinTheta * cosPsi)
        nWin = Vector3(cosTheta * sinPsi, sinTheta, cosTheta * cosPsi)

        rWorld = rotateVecByQuat(windowRotWorld, rWin.x, rWin.y, rWin.z)
        uWorld = rotateVecByQuat(windowRotWorld, uWin.x, uWin.y, uWin.z)
        nWorld = rotateVecByQuat(windowRotWorld, nWin.x, nWin.y, nWin.z)
    }

    fun syncDeckPoseToUserHmd(hmdPose: HMDPose, stageRoot: Entity?, forceReanchor: Boolean = false) {
        if (hmdPose.position == Vector3.ZERO || !hasWindowCalibration || stageRoot == null) return
        val hmdPosInStage = runCatching { stageRoot.convertPositionFrom(hmdPose.position, null) }.getOrNull() ?: return
        val hmdRotInStage = runCatching { stageRoot.convertRotationFrom(hmdPose.rotation, null) }.getOrNull() ?: return
        // Capture OpenXR LOCAL -> LOCAL_FLOOR vertical floor height (and refresh if user performed a System Recenter near LOCAL origin)
        val nearLocalRecenterOrigin = abs(hmdPosInStage.x) < 0.06f && abs(hmdPosInStage.z + 0.256f) < 0.06f
        if (DebateStageCoordinateRegistry.sessionFloorOffsetY == null || nearLocalRecenterOrigin) {
            DebateStageCoordinateRegistry.sessionFloorOffsetY = hmdPosInStage.y
        }
        val floorOffsetY = DebateStageCoordinateRegistry.sessionFloorOffsetY ?: hmdPosInStage.y
        val winOrigInFloorStage = Vector3(
            windowOriginWorld.x,
            windowOriginWorld.y + floorOffsetY,
            windowOriginWorld.z,
        )

        val fwdRaw = rotateVecByQuat(hmdRotInStage, 0f, 0f, -1f)
        val horizLen = hypot(fwdRaw.x, fwdRaw.z)
        if (horizLen < 1e-3f) return
        val hfx = fwdRaw.x / horizLen
        val hfz = fwdRaw.z / horizLen

        val idealWorld = Vector3(
            hmdPosInStage.x + hfx * TARGET_DECK_FORWARD_FROM_EYE_M,
            hmdPosInStage.y - TARGET_DECK_BELOW_EYE_M,
            hmdPosInStage.z + hfz * TARGET_DECK_FORWARD_FROM_EYE_M,
        )

        // Re-anchor automatically on first entry OR if user walked/scooted > 42cm away from current anchored deck
        val driftFromIdeal = hypot(
            idealWorld.x - deckCenterWorld.x,
            idealWorld.z - deckCenterWorld.z,
        )
        val verticalDrift = abs(idealWorld.y - deckCenterWorld.y)
        if (deckAnchored && !forceReanchor && driftFromIdeal < 0.42f && verticalDrift < 0.28f) {
            return
        }

        val s = windowDynamicScale.coerceAtLeast(0.25f)
        val relWorld = Vector3(
            idealWorld.x - winOrigInFloorStage.x,
            idealWorld.y - winOrigInFloorStage.y,
            idealWorld.z - winOrigInFloorStage.z,
        )
        val relWinM = rotateVecByInverseQuat(windowRotWorld, relWorld)
        val safeZWinM = relWinM.z.coerceIn(0.18f * s, 2.35f * s)
        val safeXWinM = relWinM.x.coerceIn(-1.35f * s, 1.35f * s)
        val safeYWinM = relWinM.y.coerceIn(-0.85f * s, 0.35f * s)

        // Convert clamped window-local meters back to exact LOCAL_FLOOR+sceneRoot center so hand projection matches 1:1!
        val clampedWorldOff = rotateVecByQuat(windowRotWorld, safeXWinM, safeYWinM, safeZWinM)
        deckCenterWorld = Vector3(
            winOrigInFloorStage.x + clampedWorldOff.x,
            winOrigInFloorStage.y + clampedWorldOff.y,
            winOrigInFloorStage.z + clampedWorldOff.z,
        )

        val dxDp = ((safeXWinM / s) * UNSCALED_DP_PER_METER).dp
        val dyDp = (-(safeYWinM / s) * UNSCALED_DP_PER_METER).dp // +Y_world (UP) -> -Y_dp (UP)
        val dzDp = ((safeZWinM / s) * UNSCALED_DP_PER_METER).dp
        deckOffsetDp = DpOffset3D(dxDp, dyDp, dzDp)

        // Face the user's horizontal gaze cleanly
        val fwdInWin = rotateVecByInverseQuat(windowRotWorld, Vector3(hfx, 0f, hfz))
        val rawYaw = Math.toDegrees(atan2((-fwdInWin.x).toDouble(), (-fwdInWin.z).toDouble())).toFloat()
        deckYawDeg = if (abs(rawYaw) < 2.5f) 0f else rawYaw.coerceIn(-52f, 52f)
        deckPitchDeg = DEFAULT_DECK_PITCH_DEG
        cardPhysicalScale = (TARGET_CARD_PHYS_WIDTH_M / (224f * 0.0008f * s)).coerceIn(0.32f, 0.72f)
        rebuildBasisVectors()
        deckAnchored = true
        Log.i(
            "LightsOutAugment",
            "Anchored near-chest Debate deck: hmdInStage=$hmdPosInStage winOrigFloor=$winOrigInFloorStage floorY=$floorOffsetY sWin=$s " +
                "deckWorld=$deckCenterWorld offsetDp=(${dxDp.value}, ${dyDp.value}, ${dzDp.value}) " +
                "yaw=$deckYawDeg pitch=$deckPitchDeg cardScale=$cardPhysicalScale",
        )
    }

    /**
     * Projects any world-space hand joint into the tilted Card Deck's local physical meter frame:
     * - `x`: Right along card face (meters)
     * - `y`: Up along tilted card face (meters)
     * - `z`: Out along tilted card normal toward user's chest (meters; 0 = card surface, +0.035 = resting `+` cap)
     */
    fun worldToCardMeters(rawTrackingWorldPt: Vector3, hmdFallback: HMDPose, stageRoot: Entity?): Vector3 {
        if (hasWindowCalibration && deckAnchored && stageRoot != null) {
            val worldPt = runCatching { stageRoot.convertPositionFrom(rawTrackingWorldPt, null) }
                .getOrDefault(rawTrackingWorldPt)
            val dx = worldPt.x - deckCenterWorld.x
            val dy = worldPt.y - deckCenterWorld.y
            val dz = worldPt.z - deckCenterWorld.z
            return Vector3(
                dx * rWorld.x + dy * rWorld.y + dz * rWorld.z,
                dx * uWorld.x + dy * uWorld.y + dz * uWorld.z,
                dx * nWorld.x + dy * nWorld.y + dz * nWorld.z,
            )
        }
        // Frame-0 fallback before SpatialView probe emits: project relative to HMD chest anchor
        val fwd = rotateVecByQuat(hmdFallback.rotation, 0f, 0f, -1f)
        val hLen = hypot(fwd.x, fwd.z).coerceAtLeast(1e-3f)
        val hfx = fwd.x / hLen
        val hfz = fwd.z / hLen
        val rx = -hfz
        val rz = hfx
        val anchorX = hmdFallback.position.x + hfx * TARGET_DECK_FORWARD_FROM_EYE_M
        val anchorY = hmdFallback.position.y - TARGET_DECK_BELOW_EYE_M
        val anchorZ = hmdFallback.position.z + hfz * TARGET_DECK_FORWARD_FROM_EYE_M
        val dx = rawTrackingWorldPt.x - anchorX
        val dy = rawTrackingWorldPt.y - anchorY
        val dz = rawTrackingWorldPt.z - anchorZ
        val horizBack = -(dx * hfx + dz * hfz)
        val th = Math.toRadians(DEFAULT_DECK_PITCH_DEG.toDouble())
        val st = sin(th).toFloat()
        val ct = cos(th).toFloat()
        return Vector3(
            dx * rx + dz * rz,
            dy * ct - horizBack * st,
            dy * st + horizBack * ct,
        )
    }

    fun deckRotation3D(): Rotation3D {
        val pitchRot = Rotation3D(degree = deckPitchDeg, axis = RotationAxis3D.X)
        return if (abs(deckYawDeg) < 0.2f) {
            pitchRot
        } else {
            pitchRot.rotateBy(Rotation3D(degree = deckYawDeg, axis = RotationAxis3D.Y))
        }
    }

    fun floatingPlusOffsetDp(parkedDormant: Boolean): DpOffset3D {
        if (parkedDormant) {
            return DpOffset3D(deckOffsetDp.x, deckOffsetDp.y, 6.dp)
        }
        val s = windowDynamicScale.coerceAtLeast(0.25f)
        val hoverPhysM = PLUS_HOVER_REST_M + (PLUS_HOVER_BOTTOM_M - PLUS_HOVER_REST_M) * plusPressProgress.coerceIn(0f, 1f)
        val uRightM = plusSocketLocalXDp / UNSCALED_DP_PER_METER
        val uUpM = -plusSocketLocalYDp / UNSCALED_DP_PER_METER
        val uNormM = hoverPhysM / s

        val dWinX = uRightM * rWin.x + uUpM * uWin.x + uNormM * nWin.x
        val dWinY = uRightM * rWin.y + uUpM * uWin.y + uNormM * nWin.y
        val dWinZ = uRightM * rWin.z + uUpM * uWin.z + uNormM * nWin.z

        return DpOffset3D(
            x = deckOffsetDp.x + (dWinX * UNSCALED_DP_PER_METER).dp,
            y = deckOffsetDp.y - (dWinY * UNSCALED_DP_PER_METER).dp,
            z = deckOffsetDp.z + (dWinZ * UNSCALED_DP_PER_METER).dp,
        )
    }
}

private enum class HandArbiterMode {
    IDLE,
    PRESSING_PLUS,
    FANNING_CAROUSEL,
    LIFTING_CARD,
}

private class FilteredHandChannel {
    val palmFilter = OneEuroFilter3D(minCutoff = 1.6f, beta = 18.0f)
    val indexTipFilter = OneEuroFilter3D(minCutoff = 1.5f, beta = 15.0f)
    val thumbTipFilter = OneEuroFilter3D(minCutoff = 1.5f, beta = 15.0f)
    var prevPalmCardX: Float? = null
}

/**
 * Unplugged: Air Guitar Inspired Near-Chest 3D Debate Carousel & Vinyl Crate:
 * 1) Near-Chest 1:1 Analog Hand-Fanning Cover-Flow + Return-Stroke Clutch (Video 1);
 * 2) Stereoscopic +3.5cm Floating `+` Push-Button with 3.0cm Physical Stroke Trigger;
 * 3) Multi-Version Week Vinyl Crate with Reach-In Front-Card Ducking & 1:1 Upward Lift-to-Inspect (Video 2).
 */
@Composable
fun SpatialDebateCarouselScreen(
    focusSymbol: String,
    focusStockName: String,
    nearStage: NearStageState?,
    activeRun: DebateRunSnap?,
    busyActionLabel: String?,
    selectedReportPredId: Int?,
    poseBridge: DebateSpatialPoseBridge? = null,
    anchoredWidgetCount: Int = 0,
    lightsOutDimmingActive: Boolean = false,
    onClearLightsOutDimming: () -> Unit = {},
    onStartDebate: (String) -> Unit,
    onOpenPredictionReport: (Int) -> Unit,
    onOpenLiveRunPopup: (Int?) -> Unit,
    onDismissFailedRun: (Int) -> Unit,
    onTriggerMidweekCheck: (Int) -> Unit,
    onTriggerWeekendReview: (Int) -> Unit,
    onOpenWidgetPicker: () -> Unit = {},
    onCloseWorkbench: () -> Unit = {},
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val density = LocalDensity.current.density

    var handPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, HAND_TRACKING_PERMISSION) == PackageManager.PERMISSION_GRANTED
        )
    }
    LaunchedEffect(activity) {
        if (!handPermissionGranted && activity != null) {
            runCatching {
                ActivityCompat.requestPermissions(activity, arrayOf(HAND_TRACKING_PERMISSION), REQ_HAND_TRACKING)
            }
        }
    }

    val handProvider = remember { runCatching { HandTrackingProvider() }.getOrNull() }
    val hmdProvider = remember { runCatching { HMDTrackingProvider() }.getOrNull() }

    val handData by if (handProvider != null && handPermissionGranted) {
        handProvider.dataFlow.collectAsState(initial = HandTrackingData(null, null, 0L))
    } else {
        remember { mutableStateOf(HandTrackingData(null, null, 0L)) }
    }
    val hmdData by if (hmdProvider != null) {
        hmdProvider.dataFlow.collectAsState(
            initial = HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L)
        )
    } else {
        remember { mutableStateOf(HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L)) }
    }

    DisposableEffect(handProvider, handPermissionGranted) {
        val grantedNow = ContextCompat.checkSelfPermission(context, HAND_TRACKING_PERMISSION) == PackageManager.PERMISSION_GRANTED
        if (grantedNow && !handPermissionGranted) handPermissionGranted = true
        if (grantedNow) runCatching { handProvider?.start() }
        onDispose { runCatching { handProvider?.stop() } }
    }
    DisposableEffect(hmdProvider) {
        runCatching { hmdProvider?.start() }
        onDispose { runCatching { hmdProvider?.stop() } }
    }

    val liveStageRoot = DebateStageCoordinateRegistry.stageOriginEntity

    // Snap deck to 33cm in front of user's real HMD pose on entry (and auto-recover if user walks > 42cm away)
    LaunchedEffect(hmdData.hmdPose, poseBridge?.hasWindowCalibration, liveStageRoot) {
        poseBridge?.syncDeckPoseToUserHmd(hmdData.hmdPose, liveStageRoot)
    }

    var customFocusTag by remember(focusSymbol) { mutableStateOf("") }
    val focusPresetCycle = remember { listOf("", "业绩催化", "主力资金", "解禁排雷", "技术突破") }

    val isRunning = activeRun?.status == "RUNNING"
    val failedRuns = remember(nearStage?.failedRuns, activeRun) {
        nearStage?.failedRuns.orEmpty()
            .filterNot { activeRun != null && activeRun.id == it.id }
            .take(1)
    }
    val weekGroups = remember(nearStage?.weekGroups, nearStage?.versions) {
        val raw = nearStage?.weekGroups.orEmpty()
        if (raw.isNotEmpty()) {
            raw.take(8)
        } else {
            val grouped = LinkedHashMap<String, MutableList<VersionMeta>>()
            nearStage?.versions.orEmpty().forEach { v ->
                grouped.getOrPut(v.weekLabel.ifBlank { "本周推演" }) { ArrayList() }.add(v)
            }
            grouped.entries.take(8).map { (wk, list) ->
                WeekPredictionGroup(
                    weekLabel = wk,
                    versions = list.sortedWith(compareByDescending<VersionMeta> { it.version }.thenByDescending { it.id }),
                )
            }
        }
    }

    val orderedSlots = remember(focusSymbol, activeRun?.id, activeRun?.status, failedRuns, weekGroups) {
        buildList<DebateCarouselSlot> {
            add(DebateCarouselSlot.Launch)
            if (activeRun != null) add(DebateCarouselSlot.Running(activeRun))
            failedRuns.forEach { add(DebateCarouselSlot.Failed(it)) }
            weekGroups.forEach { add(DebateCarouselSlot.Week(it)) }
        }
    }

    var centeredSlotIdx by remember(focusSymbol) { mutableIntStateOf(0) }
    var carouselPos by remember(focusSymbol) { mutableFloatStateOf(0f) }
    var carouselVel by remember(focusSymbol) { mutableFloatStateOf(0f) }
    var isDraggingPointerHoriz by remember(focusSymbol) { mutableStateOf(false) }
    var isHandFanningHoriz by remember(focusSymbol) { mutableStateOf(false) }
    val selectedRankByWeek = remember(focusSymbol) { mutableStateMapOf<String, Int>() }

    // Live 3D hand interaction states
    var localPlusPress by remember(focusSymbol) { mutableFloatStateOf(0f) }
    var localPlusNear by remember(focusSymbol) { mutableStateOf(false) }
    var plusLatchedInStroke by remember(focusSymbol) { mutableStateOf(false) }

    var activeLiftWeekLabel by remember(focusSymbol) { mutableStateOf<String?>(null) }
    var activeLiftMeters by remember(focusSymbol) { mutableFloatStateOf(0f) }
    var liftLatchedInStroke by remember(focusSymbol) { mutableStateOf(false) }
    var handInProximitySlab by remember(focusSymbol) { mutableStateOf(false) }

    val latestStartDebate by rememberUpdatedState(onStartDebate)
    val latestOpenReport by rememberUpdatedState(onOpenPredictionReport)

    // Wire controller-ray press fallback on the foreground floating `+` Augment
    SideEffect {
        poseBridge?.triggerDebateCallback = {
            if (!isRunning && centeredSlotIdx == 0) {
                latestStartDebate(customFocusTag)
            }
        }
    }

    // Auto-focus running card when launched
    var prevRunningId by remember(focusSymbol) { mutableStateOf<Int?>(null) }
    LaunchedEffect(activeRun?.id, activeRun?.status, orderedSlots.size) {
        val clamped = centeredSlotIdx.coerceIn(0, (orderedSlots.size - 1).coerceAtLeast(0))
        if (clamped != centeredSlotIdx) centeredSlotIdx = clamped
        val runIdNow = activeRun?.takeIf { it.status == "RUNNING" }?.id
        if (runIdNow != null && runIdNow != prevRunningId) {
            val runSlot = orderedSlots.indexOfFirst { it is DebateCarouselSlot.Running }
            if (runSlot >= 0) centeredSlotIdx = runSlot
        }
        prevRunningId = runIdNow
    }

    // Keep poseBridge floating `+` visibility synced with Cover-Flow position
    val showExternalFloatingPlus = poseBridge != null && !isRunning && abs(carouselPos) < 0.42f
    SideEffect {
        if (poseBridge != null) {
            poseBridge.floatingPlusVisible = showExternalFloatingPlus
            poseBridge.plusPressProgress = if (showExternalFloatingPlus) localPlusPress else 0f
            poseBridge.plusHandNear = showExternalFloatingPlus && localPlusNear
        }
    }

    // 90fps Spring-Damper Physics Loop for Cover-Flow & Smooth Spring Rebound of `+` / Lift when released
    LaunchedEffect(focusSymbol) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs != 0L) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    if (!isDraggingPointerHoriz && !isHandFanningHoriz) {
                        val goal = centeredSlotIdx.toFloat()
                        val diff = goal - carouselPos
                        if (abs(diff) > 0.0012f || abs(carouselVel) > 0.006f) {
                            val accel = diff * 142f - carouselVel * 20f
                            carouselVel += accel * dt
                            carouselPos += carouselVel * dt
                        } else {
                            carouselPos = goal
                            carouselVel = 0f
                        }
                    }
                    if (!localPlusNear && localPlusPress > 0.002f) {
                        localPlusPress = (localPlusPress - dt * 5.2f).coerceAtLeast(0f)
                    }
                    if (activeLiftWeekLabel == null && activeLiftMeters > 0.0005f) {
                        activeLiftMeters = (activeLiftMeters - dt * 0.42f).coerceAtLeast(0f)
                    }
                }
                lastNs = nowNs
            }
        }
    }

    // 4-State Exclusive 90Hz Bare-Hand Engine (1€ Filter + Unplugged Fan Clutch + 3cm `+` Push + Crate Riffle/Lift)
    val leftChannel = remember { FilteredHandChannel() }
    val rightChannel = remember { FilteredHandChannel() }
    var arbiterMode by remember { mutableStateOf(HandArbiterMode.IDLE) }
    var activeHandIsRight by remember { mutableStateOf(true) }
    var fanStrokeDir by remember { mutableIntStateOf(0) } // +1 = advancing right slots (leftward hand sweep), -1 = opposite
    var fanStrokeStartSlot by remember { mutableFloatStateOf(0f) }
    var lastFanCommitMs by remember { mutableLongStateOf(0L) }
    var lastFanCommitDir by remember { mutableIntStateOf(0) }
    var lastFanActiveMs by remember { mutableLongStateOf(0L) }
    var liftStartHandY by remember { mutableFloatStateOf(0f) }
    var lastAnyWaveOrLiftMs by remember { mutableLongStateOf(0L) }

    val curSlots by rememberUpdatedState(orderedSlots)
    val curCentered by rememberUpdatedState(centeredSlotIdx)
    val curFocusTag by rememberUpdatedState(customFocusTag)
    val curIsRunning by rememberUpdatedState(isRunning)

    LaunchedEffect(handData) {
        val hd = handData
        val hmd = hmdData.hmdPose
        val nowMs = System.currentTimeMillis()
        val bridge = poseBridge

        data class HandSample(
            val isRight: Boolean,
            val palmCard: Vector3,
            val palmVelCard: Vector3,
            val indexCard: Vector3,
            val indexVelCard: Vector3,
            val pinchDistM: Float,
            val deltaPalmX: Float,
        )

        fun sampleHand(
            joints: HandPose?,
            ch: FilteredHandChannel,
            isRight: Boolean,
        ): HandSample? {
            if (joints == null) {
                ch.palmFilter.reset()
                ch.indexTipFilter.reset()
                ch.thumbTipFilter.reset()
                ch.prevPalmCardX = null
                return null
            }
            val palmPos = joints[HandJoint.Index.PALM].position
            val rawPalm = if (palmPos != Vector3.ZERO) palmPos else joints[HandJoint.Index.WRIST].position
            val idxPos = joints[HandJoint.Index.INDEX_TIP].position
            val rawIdx = if (idxPos != Vector3.ZERO) idxPos else rawPalm
            val rawThumb = joints[HandJoint.Index.THUMB_TIP].position.takeIf { it != Vector3.ZERO }
            if (rawPalm == Vector3.ZERO || rawIdx == Vector3.ZERO) {
                ch.palmFilter.reset()
                ch.indexTipFilter.reset()
                ch.thumbTipFilter.reset()
                ch.prevPalmCardX = null
                return null
            }

            val stRoot = DebateStageCoordinateRegistry.stageOriginEntity
            val palmCardRaw = bridge?.worldToCardMeters(rawPalm, hmd, stRoot) ?: rawPalm
            val idxCardRaw = bridge?.worldToCardMeters(rawIdx, hmd, stRoot) ?: rawIdx
            val palmCard = ch.palmFilter.filter(palmCardRaw, nowMs)
            val palmVel = ch.palmFilter.velocityVec()
            val idxCard = ch.indexTipFilter.filter(idxCardRaw, nowMs)
            val idxVel = ch.indexTipFilter.velocityVec()

            val pinchDist = if (rawThumb != null) {
                val thumbCard = ch.thumbTipFilter.filter(bridge?.worldToCardMeters(rawThumb, hmd, stRoot) ?: rawThumb, nowMs)
                val dx = idxCard.x - thumbCard.x
                val dy = idxCard.y - thumbCard.y
                val dz = idxCard.z - thumbCard.z
                sqrt(dx * dx + dy * dy + dz * dz)
            } else {
                0.09f
            }

            val prevX = ch.prevPalmCardX
            ch.prevPalmCardX = palmCard.x
            val dpx = if (prevX != null) (palmCard.x - prevX).coerceIn(-0.045f, 0.045f) else 0f
            return HandSample(isRight, palmCard, palmVel, idxCard, idxVel, pinchDist, dpx)
        }

        val rSample = runCatching { sampleHand(hd.right, rightChannel, true) }.getOrNull()
        val lSample = runCatching { sampleHand(hd.left, leftChannel, false) }.getOrNull()
        val candidates = listOfNotNull(rSample, lSample)

        if (candidates.isEmpty()) {
            isHandFanningHoriz = false
            localPlusNear = false
            handInProximitySlab = false
            if (arbiterMode == HandArbiterMode.LIFTING_CARD) {
                activeLiftWeekLabel = null
            }
            arbiterMode = HandArbiterMode.IDLE
            return@LaunchedEffect
        }

        // Check if either hand is in the general near-deck volume
        val nearAny = candidates.any { s ->
            abs(s.palmCard.x) < 0.28f && s.palmCard.y in -0.18f..0.20f && s.palmCard.z in -0.09f..0.16f
        }
        handInProximitySlab = nearAny

        // -------------------------------------------------------------------------
        // 1. PRIORITY MODE A: Stereoscopic Floating `+` Physical Push-Button
        // -------------------------------------------------------------------------
        val canPressPlus = !curIsRunning && curCentered == 0 && abs(carouselPos) < 0.26f && arbiterMode != HandArbiterMode.FANNING_CAROUSEL
        if (canPressPlus) {
            val sWin = bridge?.windowDynamicScale?.coerceAtLeast(0.25f) ?: 1.0f
            val socketXCardM = ((bridge?.plusSocketLocalXDp ?: 0f) / UNSCALED_DP_PER_METER) * sWin
            val socketYCardM = (-(bridge?.plusSocketLocalYDp ?: -17f) / UNSCALED_DP_PER_METER) * sWin
            val plusHand = candidates
                .filter { s ->
                    hypot(s.indexCard.x - socketXCardM, s.indexCard.y - socketYCardM) < 0.048f &&
                        s.indexCard.z in -0.032f..0.058f &&
                        abs(s.palmVelCard.x) < 0.34f
                }
                .minByOrNull { s -> hypot(s.indexCard.x - socketXCardM, s.indexCard.y - socketYCardM) }

            if (plusHand != null) {
                localPlusNear = true
                val rawDepress = ((0.038f - plusHand.indexCard.z) / 0.030f).coerceIn(0f, 1f)
                localPlusPress = localPlusPress * 0.35f + rawDepress * 0.65f
                if (plusHand.indexCard.z > 0.027f) {
                    plusLatchedInStroke = false
                }
                if (localPlusPress > 0.10f) {
                    arbiterMode = HandArbiterMode.PRESSING_PLUS
                    isHandFanningHoriz = false
                }
                if (localPlusPress >= 0.96f && !plusLatchedInStroke) {
                    plusLatchedInStroke = true
                    lastAnyWaveOrLiftMs = nowMs
                    latestStartDebate(curFocusTag)
                }
                if (arbiterMode == HandArbiterMode.PRESSING_PLUS) {
                    return@LaunchedEffect
                }
            } else {
                localPlusNear = false
                plusLatchedInStroke = false
                if (arbiterMode == HandArbiterMode.PRESSING_PLUS) {
                    arbiterMode = HandArbiterMode.IDLE
                }
            }
        } else {
            localPlusNear = false
            if (arbiterMode == HandArbiterMode.PRESSING_PLUS) {
                arbiterMode = HandArbiterMode.IDLE
            }
        }

        // -------------------------------------------------------------------------
        // 2. MODE B: Active Card Lifting (Video 2 — Pull Record Out of Crate to View)
        // -------------------------------------------------------------------------
        val centeredSlot = curSlots.getOrNull(curCentered)
        if (arbiterMode == HandArbiterMode.LIFTING_CARD) {
            val activeSample = candidates.firstOrNull { it.isRight == activeHandIsRight } ?: candidates.first()
            val wkSlot = centeredSlot as? DebateCarouselSlot.Week
            val stillHolding = wkSlot != null &&
                abs(activeSample.indexCard.x) < 0.14f &&
                activeSample.indexCard.z in -0.14f..0.11f &&
                (activeSample.pinchDistM < 0.048f || activeSample.indexVelCard.y > -0.06f) &&
                (activeSample.indexCard.y - liftStartHandY) > -0.015f

            if (!stillHolding || wkSlot == null) {
                activeLiftWeekLabel = null
                liftLatchedInStroke = false
                arbiterMode = HandArbiterMode.IDLE
            } else {
                val liftM = (activeSample.indexCard.y - liftStartHandY).coerceIn(0f, 0.105f)
                activeLiftMeters = activeLiftMeters * 0.30f + liftM * 0.70f
                if (activeLiftMeters >= 0.072f && !liftLatchedInStroke) {
                    liftLatchedInStroke = true
                    lastAnyWaveOrLiftMs = nowMs
                    val stack = wkSlot.group.versions.take(4)
                    val rank = (selectedRankByWeek[wkSlot.group.weekLabel] ?: 0).coerceIn(0, (stack.size - 1).coerceAtLeast(0))
                    stack.getOrNull(rank)?.let { latestOpenReport(it.id) }
                }
                return@LaunchedEffect
            }
        }

        // -------------------------------------------------------------------------
        // 3. MODE C: Unplugged Continuous Cover-Flow Fanning + Return-Stroke Clutch (Video 1)
        // -------------------------------------------------------------------------
        if (curSlots.size > 1) {
            if (arbiterMode == HandArbiterMode.FANNING_CAROUSEL) {
                val fanHand = candidates.firstOrNull { it.isRight == activeHandIsRight }
                val inFanEnvelope = fanHand != null &&
                    abs(fanHand.palmCard.x) < 0.29f &&
                    fanHand.palmCard.y in -0.18f..0.21f &&
                    fanHand.palmCard.z in -0.07f..0.135f // Pulling hand back > +13.5cm toward chest cleanly releases clutch!

                if (fanHand == null || !inFanEnvelope) {
                    isHandFanningHoriz = false
                    val targetIdx = when {
                        carouselPos - fanStrokeStartSlot > 0.24f -> min(curSlots.lastIndex, fanStrokeStartSlot.roundToInt() + 1)
                        carouselPos - fanStrokeStartSlot < -0.24f -> max(0, fanStrokeStartSlot.roundToInt() - 1)
                        else -> carouselPos.roundToInt().coerceIn(0, curSlots.lastIndex)
                    }
                    if (targetIdx != fanStrokeStartSlot.roundToInt()) {
                        lastFanCommitMs = nowMs
                        lastFanCommitDir = if (targetIdx > fanStrokeStartSlot.roundToInt()) 1 else -1
                    }
                    centeredSlotIdx = targetIdx
                    arbiterMode = HandArbiterMode.IDLE
                } else {
                    val vx = fanHand.palmVelCard.x
                    val currentDir = if (vx < -0.05f) 1 else if (vx > 0.05f) -1 else 0
                    // Immediate return-stroke release: if user already fanned >= 0.35 card in `fanStrokeDir` and now reverses hand back!
                    val progressed = (carouselPos - fanStrokeStartSlot) * fanStrokeDir
                    if (currentDir != 0 && currentDir == -fanStrokeDir && progressed >= 0.28f) {
                        isHandFanningHoriz = false
                        val committed = (fanStrokeStartSlot.roundToInt() + fanStrokeDir).coerceIn(0, curSlots.lastIndex)
                        centeredSlotIdx = committed
                        carouselVel = fanStrokeDir * 1.8f
                        lastFanCommitMs = nowMs
                        lastFanCommitDir = fanStrokeDir
                        arbiterMode = HandArbiterMode.IDLE
                        return@LaunchedEffect
                    }

                    if (abs(vx) > 0.07f) lastFanActiveMs = nowMs
                    if (nowMs - lastFanActiveMs > 120L) {
                        isHandFanningHoriz = false
                        val snapped = when {
                            carouselPos - fanStrokeStartSlot > 0.26f -> min(curSlots.lastIndex, fanStrokeStartSlot.roundToInt() + 1)
                            carouselPos - fanStrokeStartSlot < -0.26f -> max(0, fanStrokeStartSlot.roundToInt() - 1)
                            else -> carouselPos.roundToInt().coerceIn(0, curSlots.lastIndex)
                        }
                        if (snapped != fanStrokeStartSlot.roundToInt()) {
                            lastFanCommitMs = nowMs
                            lastFanCommitDir = if (snapped > fanStrokeStartSlot.roundToInt()) 1 else -1
                        }
                        centeredSlotIdx = snapped
                        arbiterMode = HandArbiterMode.IDLE
                    } else {
                        // 1:1 Analog Cover-Flow Coupling: ~9.6cm lateral hand fan = 1.0 card slot!
                        val slotDelta = -fanHand.deltaPalmX / 0.096f
                        val maxIdx = curSlots.lastIndex.toFloat()
                        carouselPos = (carouselPos + slotDelta).coerceIn(-0.32f, maxIdx + 0.32f)
                        carouselVel = (-vx / 0.096f).coerceIn(-6.5f, 6.5f)
                        lastAnyWaveOrLiftMs = nowMs
                    }
                    return@LaunchedEffect
                }
            } else {
                // Check if a hand inside the fanning cushion initiates a horizontal fanning stroke
                val starter = candidates.firstOrNull { s ->
                    val inSlab = abs(s.palmCard.x) < 0.25f &&
                        s.palmCard.y in -0.16f..0.18f &&
                        s.palmCard.z in -0.05f..0.125f
                    if (!inSlab) return@firstOrNull false
                    val avx = abs(s.palmVelCard.x)
                    val avy = abs(s.palmVelCard.y)
                    val avz = abs(s.palmVelCard.z)
                    val horizDominant = avx > 0.16f && avx > avy * 1.32f && avx > avz * 1.18f
                    if (!horizDominant) return@firstOrNull false
                    val proposedDir = if (s.palmVelCard.x < 0f) 1 else -1 // Hand left (vx < 0) -> page slides left (+1)
                    val blockedByReturnRatchet = (nowMs - lastFanCommitMs) < 340L && proposedDir == -lastFanCommitDir
                    !blockedByReturnRatchet
                }
                if (starter != null) {
                    arbiterMode = HandArbiterMode.FANNING_CAROUSEL
                    activeHandIsRight = starter.isRight
                    isHandFanningHoriz = true
                    fanStrokeDir = if (starter.palmVelCard.x < 0f) 1 else -1
                    fanStrokeStartSlot = carouselPos
                    lastFanActiveMs = nowMs
                    lastAnyWaveOrLiftMs = nowMs
                    return@LaunchedEffect
                }
            }
        }

        // -------------------------------------------------------------------------
        // 4. MODE D: Multi-Version Week Crate Reach-In Riffling & Lift Initiation (Video 2)
        // -------------------------------------------------------------------------
        if (centeredSlot is DebateCarouselSlot.Week && abs(curCentered - carouselPos) < 0.28f) {
            val wg = centeredSlot.group
            val stack = wg.versions.take(4)
            val crateHand = candidates
                .filter { s ->
                    abs(s.indexCard.x) < 0.088f &&
                        s.indexCard.y in -0.075f..0.135f &&
                        s.indexCard.z in -0.115f..0.055f &&
                        abs(s.palmVelCard.x) < 0.22f
                }
                .minByOrNull { s -> abs(s.indexCard.x) }

            if (crateHand != null) {
                // 4a. Check upward Lift engagement (Pinch + upward lift OR direct card-surface upward scoop)
                val pinchLift = crateHand.pinchDistM < 0.034f && crateHand.indexVelCard.y > 0.08f
                val contactScoopLift = crateHand.indexCard.z in -0.085f..0.028f &&
                    crateHand.indexVelCard.y > 0.14f &&
                    crateHand.indexVelCard.y > abs(crateHand.indexVelCard.x) * 1.65f

                if (pinchLift || contactScoopLift) {
                    arbiterMode = HandArbiterMode.LIFTING_CARD
                    activeHandIsRight = crateHand.isRight
                    activeLiftWeekLabel = wg.weekLabel
                    liftStartHandY = crateHand.indexCard.y
                    activeLiftMeters = 0.008f
                    liftLatchedInStroke = false
                    lastAnyWaveOrLiftMs = nowMs
                    return@LaunchedEffect
                }

                // 4b. Reach-In Crate Riffling across stepped V3 / V2 / V1 versions (with 6mm hysteresis deadband)
                if (stack.size > 1) {
                    val curRank = (selectedRankByWeek[wg.weekLabel] ?: 0).coerceIn(0, stack.lastIndex)
                    // Deeper (-Z) and higher (+Y onto stepped tabs) smoothly advances rank 0 -> 1 -> 2 -> 3
                    val riffleMetricM = (-crateHand.indexCard.z * 0.72f) + ((crateHand.indexCard.y - 0.012f).coerceAtLeast(-0.02f) * 0.58f)
                    val stepPitchM = 0.024f // 2.4cm per version slot in the crate
                    val rawDesired = (riffleMetricM / stepPitchM).roundToInt().coerceIn(0, stack.lastIndex)
                    if (rawDesired != curRank) {
                        val boundaryM = (min(curRank, rawDesired) + 0.5f) * stepPitchM
                        val distPastBoundary = if (rawDesired > curRank) {
                            riffleMetricM - boundaryM
                        } else {
                            boundaryM - riffleMetricM
                        }
                        if (distPastBoundary > 0.0055f) { // 5.5mm hysteresis prevents boundary flicker
                            selectedRankByWeek[wg.weekLabel] = rawDesired
                        }
                    }
                }
            }
        }
    }

    fun isPointerTapAllowed(): Boolean =
        (System.currentTimeMillis() - lastAnyWaveOrLiftMs) > 280L && !isHandFanningHoriz

    // Pointer / Direct-Touch Fallback Gesture Wrapper (Horizontal Swipe = Cover-Flow, Upward Drag on Week = Lift Card!)
    fun Modifier.cardPointerGesture(
        canSwipeHoriz: Boolean,
        weekGroupForLift: WeekPredictionGroup? = null,
        onSafeTap: (() -> Unit)? = null,
    ): Modifier = this.pointerInput(canSwipeHoriz, orderedSlots.size, weekGroupForLift?.weekLabel) {
        val slopPx = 18f * density
        val maxTapPx = 20f * density
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (onSafeTap == null && down.isConsumed) return@awaitEachGesture
            val downPos = down.position
            var prevX = downPos.x
            var maxDist = 0f
            var mode = 0 // 0=undecided, 1=horiz_swipe, 2=vert_lift
            var totalDragX = 0f

            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                if (onSafeTap == null && mode == 0 && ch.isConsumed) break
                val dxTotal = ch.position.x - downPos.x
                val dyTotal = ch.position.y - downPos.y
                val dist = hypot(dxTotal, dyTotal)
                if (dist > maxDist) maxDist = dist

                if (!ch.pressed) {
                    when (mode) {
                        1 -> {
                            isDraggingPointerHoriz = false
                            val snapped = when {
                                totalDragX < -22f * density -> (centeredSlotIdx + 1).coerceAtMost(orderedSlots.lastIndex)
                                totalDragX > 22f * density -> (centeredSlotIdx - 1).coerceAtLeast(0)
                                else -> carouselPos.roundToInt().coerceIn(0, (orderedSlots.size - 1).coerceAtLeast(0))
                            }
                            centeredSlotIdx = snapped
                            lastAnyWaveOrLiftMs = System.currentTimeMillis()
                        }
                        2 -> {
                            if (weekGroupForLift != null && activeLiftMeters >= 0.068f && !liftLatchedInStroke) {
                                val stack = weekGroupForLift.versions.take(4)
                                val r = (selectedRankByWeek[weekGroupForLift.weekLabel] ?: 0).coerceIn(0, (stack.size - 1).coerceAtLeast(0))
                                stack.getOrNull(r)?.let { latestOpenReport(it.id) }
                            }
                            activeLiftWeekLabel = null
                            liftLatchedInStroke = false
                        }
                        else -> {
                            if (onSafeTap != null && !ch.isConsumed && maxDist <= maxTapPx && isPointerTapAllowed()) {
                                ch.consume()
                                onSafeTap()
                            }
                        }
                    }
                    break
                }

                val dx = ch.position.x - prevX
                prevX = ch.position.x
                totalDragX += dx

                if (mode == 0) {
                    if (canSwipeHoriz && abs(dxTotal) > slopPx && abs(dxTotal) > abs(dyTotal) * 1.15f) {
                        mode = 1
                        isDraggingPointerHoriz = true
                    } else if (weekGroupForLift != null && dyTotal < -slopPx && abs(dyTotal) > abs(dxTotal) * 1.25f) {
                        mode = 2
                        activeLiftWeekLabel = weekGroupForLift.weekLabel
                        liftLatchedInStroke = false
                    }
                }

                if (mode == 1) {
                    ch.consume()
                    val slotDelta = -dx / (118f * density)
                    val maxIdx = (orderedSlots.size - 1).coerceAtLeast(0).toFloat()
                    carouselPos = (carouselPos + slotDelta).coerceIn(-0.32f, maxIdx + 0.32f)
                    carouselVel = slotDelta * 12f
                } else if (mode == 2 && weekGroupForLift != null) {
                    ch.consume()
                    val liftM = ((-dyTotal / density) / 145f * 0.085f).coerceIn(0f, 0.10f)
                    activeLiftMeters = liftM
                    if (liftM >= 0.072f && !liftLatchedInStroke) {
                        liftLatchedInStroke = true
                        val stack = weekGroupForLift.versions.take(4)
                        val r = (selectedRankByWeek[weekGroupForLift.weekLabel] ?: 0).coerceIn(0, (stack.size - 1).coerceAtLeast(0))
                        stack.getOrNull(r)?.let { latestOpenReport(it.id) }
                    }
                }
            }
        }
    }

    val cardW = 224.dp
    val cardH = 282.dp
    val nearScale = poseBridge?.cardPhysicalScale ?: 0.60f
    val scaleRatio = (nearScale / 0.60f).coerceIn(0.55f, 1.20f)
    val canSwipeSlots = orderedSlots.size > 1
    val deckCenterOffsetYPx = if (canSwipeSlots) -13f * density else 0f
    var rootBoxCenterInRoot by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .size(width = 560.dp, height = 344.dp)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    val p = coords.positionInRoot()
                    rootBoxCenterInRoot = Offset(p.x + coords.size.width * 0.5f, p.y + coords.size.height * 0.5f)
                }
            }
            .cardPointerGesture(canSwipeHoriz = canSwipeSlots, onSafeTap = null),
        contentAlignment = Alignment.Center,
    ) {
        orderedSlots.forEachIndexed { slotIdx, slot ->
            val rel = slotIdx - carouselPos
            val absRel = abs(rel)
            if (absRel <= 3.0f) {
                val visAlpha = if (absRel > 2.2f) (1f - (absRel - 2.2f) / 0.8f).coerceIn(0f, 1f) else 1f
                val transXPx = sin(rel * 0.58f) * 168f * scaleRatio * density
                val baseScale = nearScale * (1.0f - absRel * 0.13f).coerceIn(0.66f, 1.0f)
                val rotY = (-rel * 15f).coerceIn(-30f, 30f)
                val baseZIndex = 100f - absRel * 15f
                val heroLiftYPx = deckCenterOffsetYPx + (1f - absRel.coerceIn(0f, 1f)) * (-4f * density)

                when (slot) {
                    DebateCarouselSlot.Launch -> {
                        Box(
                            modifier = Modifier
                                .zIndex(baseZIndex)
                                .size(width = cardW, height = cardH)
                                .graphicsLayer {
                                    translationX = transXPx
                                    translationY = heroLiftYPx
                                    rotationY = rotY
                                    scaleX = baseScale
                                    scaleY = baseScale
                                    alpha = visAlpha
                                    cameraDistance = 32f * density
                                }
                                .cardPointerGesture(canSwipeHoriz = canSwipeSlots) {
                                    if (centeredSlotIdx != 0) {
                                        centeredSlotIdx = 0
                                    } else if (!isRunning && !showExternalFloatingPlus) {
                                        onStartDebate(customFocusTag)
                                    }
                                },
                        ) {
                            DesktopLaunchPlayingCard(
                                isRunning = isRunning,
                                focusTag = customFocusTag,
                                standaloneDarkCard = true,
                                stockBadgeText = "$focusStockName · $focusSymbol",
                                enableRootClick = false,
                                externalFloatingPlusActive = showExternalFloatingPlus,
                                plusPressProgress = localPlusPress,
                                plusHovered = localPlusNear,
                                onPlusSocketRootCenter = if (poseBridge != null) {
                                    { socketRootCenter ->
                                        if (rootBoxCenterInRoot != Offset.Zero) {
                                            poseBridge.plusSocketLocalXDp = (socketRootCenter.x - rootBoxCenterInRoot.x) / density
                                            poseBridge.plusSocketLocalYDp = (socketRootCenter.y - rootBoxCenterInRoot.y) / density
                                        }
                                    }
                                } else null,
                                modifier = Modifier.fillMaxSize(),
                                onStartDebate = {},
                                onToggleFocusMenu = {
                                    if (isPointerTapAllowed()) {
                                        val idx = focusPresetCycle.indexOf(customFocusTag)
                                        customFocusTag = focusPresetCycle[(idx + 1) % focusPresetCycle.size]
                                    }
                                },
                            )
                        }
                    }

                    is DebateCarouselSlot.Running -> {
                        Box(
                            modifier = Modifier
                                .zIndex(baseZIndex)
                                .size(width = cardW, height = cardH)
                                .graphicsLayer {
                                    translationX = transXPx
                                    translationY = heroLiftYPx
                                    rotationY = rotY
                                    scaleX = baseScale
                                    scaleY = baseScale
                                    alpha = visAlpha
                                    cameraDistance = 32f * density
                                }
                                .cardPointerGesture(canSwipeHoriz = canSwipeSlots) {
                                    if (centeredSlotIdx != slotIdx) {
                                        centeredSlotIdx = slotIdx
                                    } else {
                                        onOpenLiveRunPopup(slot.run.id.takeIf { it > 0 })
                                    }
                                },
                        ) {
                            DesktopLiquidRunningPlayingCard(
                                run = slot.run,
                                doneRatingTone = nearStage?.lightsRating?.let { AppColors.ratingTone(it) },
                                enableRootClick = false,
                                modifier = Modifier.fillMaxSize(),
                                onClick = {},
                                onDismiss = if (slot.run.status == "FAILED") {
                                    { if (isPointerTapAllowed()) onDismissFailedRun(slot.run.id) }
                                } else null,
                            )
                        }
                    }

                    is DebateCarouselSlot.Failed -> {
                        Box(
                            modifier = Modifier
                                .zIndex(baseZIndex)
                                .size(width = cardW, height = cardH)
                                .graphicsLayer {
                                    translationX = transXPx
                                    translationY = heroLiftYPx
                                    rotationY = rotY
                                    scaleX = baseScale
                                    scaleY = baseScale
                                    alpha = visAlpha
                                    cameraDistance = 32f * density
                                }
                                .cardPointerGesture(canSwipeHoriz = canSwipeSlots) {
                                    if (centeredSlotIdx != slotIdx) {
                                        centeredSlotIdx = slotIdx
                                    } else {
                                        onOpenLiveRunPopup(slot.run.id)
                                    }
                                },
                        ) {
                            DesktopLiquidRunningPlayingCard(
                                run = slot.run,
                                doneRatingTone = null,
                                enableRootClick = false,
                                modifier = Modifier.fillMaxSize(),
                                onClick = {},
                                onDismiss = { if (isPointerTapAllowed()) onDismissFailedRun(slot.run.id) },
                            )
                        }
                    }

                    is DebateCarouselSlot.Week -> {
                        val stack = slot.group.versions.take(4)
                        val selectedRank = (selectedRankByWeek[slot.group.weekLabel] ?: 0)
                            .coerceIn(0, (stack.size - 1).coerceAtLeast(0))
                        val isThisWeekLifting = activeLiftWeekLabel == slot.group.weekLabel

                        // Physical front-to-back vinyl crate order (rank 0 = newest front card, rank 1..3 = stepped back cards):
                        // - Cards behind `selectedRank` (`rank > selectedRank`) peek cleanly above as stepped vinyl tabs;
                        // - Cards in front of `selectedRank` (`rank < selectedRank`) duck/fold forward-down out of the way (Video 2!);
                        // - `rank == selectedRank` displays its full unobstructed face and extracts upward 1:1 when lifted!
                        for (rank in stack.lastIndex downTo 0) {
                            val ver = stack[rank]
                            key("crate-${ver.id}") {
                                val isSelected = rank == selectedRank
                                val isInFrontDucked = rank < selectedRank
                                val duckTarget = if (isInFrontDucked) 1f else 0f
                                val duckFrac by animateFloatAsState(
                                    targetValue = duckTarget,
                                    animationSpec = tween(durationMillis = 210),
                                    label = "crateDuck",
                                )

                                val stepBackCount = (rank - selectedRank).coerceAtLeast(0)
                                val liftFrac = if (isSelected && (isThisWeekLifting || activeLiftMeters > 0.002f) && centeredSlotIdx == slotIdx) {
                                    (activeLiftMeters / 0.072f).coerceIn(0f, 1.25f)
                                } else {
                                    0f
                                }

                                val stepUpPx = -stepBackCount * 18.5f * scaleRatio * density
                                val duckDownPx = duckFrac * (104f * scaleRatio * density)
                                val liftUpPx = -liftFrac * (64f * scaleRatio * density)
                                val cardScale = baseScale *
                                    (1f - stepBackCount * 0.042f).coerceAtLeast(0.80f) *
                                    (1f - duckFrac * 0.07f) *
                                    (1f + min(liftFrac, 1f) * 0.13f)
                                val cardRotX = -duckFrac * 34f
                                val cardAlpha = visAlpha * (1f - duckFrac * 0.58f) * (1f - stepBackCount * 0.06f).coerceAtLeast(0.75f)
                                // Selected/lifted card rises to top Z within the week slot; ducked front cards stay below full view
                                val zLayer = when {
                                    isSelected -> baseZIndex + 4f + liftFrac * 8f
                                    isInFrontDucked -> baseZIndex + 2f - rank * 0.3f
                                    else -> baseZIndex - stepBackCount * 1.8f
                                }

                                Box(
                                    modifier = Modifier
                                        .zIndex(zLayer)
                                        .size(width = cardW, height = cardH)
                                        .graphicsLayer {
                                            // Keep TransformOrigin.Center here so Week cards sit on the EXACT same
                                            // horizontal centerline as Launch/Running cards!
                                            translationX = transXPx
                                            translationY = heroLiftYPx + stepUpPx + duckDownPx + liftUpPx
                                            rotationY = rotY
                                            scaleX = cardScale
                                            scaleY = cardScale
                                            alpha = cardAlpha
                                            cameraDistance = 32f * density
                                        }
                                        .graphicsLayer {
                                            // Apply bottom-edge hinge ONLY for forward record-crate ducking (scale = 1.0f -> 0 Y drift!)
                                            if (abs(cardRotX) > 0.05f) {
                                                transformOrigin = TransformOrigin(0.5f, 1.0f)
                                                rotationX = cardRotX
                                                cameraDistance = 24f * density
                                            }
                                        }
                                        .cardPointerGesture(
                                            canSwipeHoriz = canSwipeSlots,
                                            weekGroupForLift = if (isSelected && centeredSlotIdx == slotIdx) slot.group else null,
                                        ) {
                                            if (centeredSlotIdx != slotIdx) {
                                                centeredSlotIdx = slotIdx
                                            } else if (!isSelected) {
                                                selectedRankByWeek[slot.group.weekLabel] = rank
                                            } else {
                                                onOpenPredictionReport(ver.id)
                                            }
                                        },
                                ) {
                                    if (isSelected) {
                                        val isSelectedReport = selectedReportPredId == ver.id
                                        val isScanningThis = !busyActionLabel.isNullOrBlank() && selectedReportPredId == ver.id
                                        Box(modifier = Modifier.fillMaxSize()) {
                                            DesktopCompletedPredictionCard(
                                                symbol = focusSymbol,
                                                ver = ver,
                                                isReportOpen = isSelectedReport || liftFrac > 0.15f,
                                                isScanning = isScanningThis,
                                                scanningLabel = busyActionLabel.orEmpty(),
                                                enableRootClick = false,
                                                modifier = Modifier.fillMaxSize(),
                                                onOpenReport = {},
                                                onQuickMidweekCheck = { if (isPointerTapAllowed()) onTriggerMidweekCheck(ver.id) },
                                                onQuickReviseDebate = {
                                                    if (isPointerTapAllowed() && !isRunning) onStartDebate("周中增量重推")
                                                },
                                                onQuickWeekendReview = { if (isPointerTapAllowed()) onTriggerWeekendReview(ver.id) },
                                            )
                                            if (liftFrac > 0.08f) {
                                                val pct = (min(liftFrac, 1f) * 100f).roundToInt()
                                                val badgeShape = RoundedCornerShape(999.dp)
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopCenter)
                                                        .offset(y = (-14).dp)
                                                        .clip(badgeShape)
                                                        .background(if (liftFrac >= 1f) Color(0xF21E3A8A) else Color(0xEB181C26))
                                                        .border(1.2.dp, Color(0xFF93C5FD), badgeShape)
                                                        .padding(horizontal = 11.dp, vertical = 3.5.dp),
                                                ) {
                                                    Text(
                                                        text = if (liftFrac >= 1f) "✓ 已提出 V${ver.version} 研报" else "↑ 上提查看研报 $pct%",
                                                        style = PicoTheme.typography.bodyTiny.copy(
                                                            fontSize = 10.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                        ),
                                                        color = Color.White,
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        VinylCrateVersionSleeveCard(
                                            ver = ver,
                                            isDuckedFront = isInFrontDucked,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Subtle Bottom Status & Tactile Stepper Pill (`‹ 1 / N ›` + active week version indicator)
        if (canSwipeSlots) {
            val canPrev = centeredSlotIdx > 0
            val canNext = centeredSlotIdx < orderedSlots.lastIndex
            val pillShape = RoundedCornerShape(999.dp)
            val centeredWeek = (orderedSlots.getOrNull(centeredSlotIdx) as? DebateCarouselSlot.Week)?.group
            val weekVerSuffix = if (centeredWeek != null && centeredWeek.versions.size > 1) {
                val r = (selectedRankByWeek[centeredWeek.weekLabel] ?: 0).coerceIn(0, centeredWeek.versions.lastIndex)
                " · V${centeredWeek.versions[r].version}/${centeredWeek.versions.size}叠卡"
            } else {
                ""
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(220f)
                    .padding(bottom = 4.dp)
                    .clip(pillShape)
                    .background(if (handInProximitySlab) Color(0xF2242B3D) else Color(0xEB1E2028))
                    .border(
                        1.dp,
                        if (handInProximitySlab) Color(0x7393C5FD) else Color(0x2EFFFFFF),
                        pillShape,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 30.dp)
                        .clickable(enabled = canPrev) {
                            if (centeredSlotIdx > 0) centeredSlotIdx -= 1
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "‹",
                        style = PicoTheme.typography.titleSmall.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (canPrev) AppColors.textPrimary else Color(0x47EBEBF5),
                    )
                }
                Text(
                    text = "${centeredSlotIdx + 1} / ${orderedSlots.size}$weekVerSuffix",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = if (handInProximitySlab) Color(0xFFBFDBFE) else AppColors.textSecondary,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 30.dp)
                        .clickable(enabled = canNext) {
                            if (centeredSlotIdx < orderedSlots.lastIndex) centeredSlotIdx += 1
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "›",
                        style = PicoTheme.typography.titleSmall.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (canNext) AppColors.textPrimary else Color(0x47EBEBF5),
                    )
                }
            }
        }
    }
}

@Composable
private fun VinylCrateVersionSleeveCard(
    ver: VersionMeta,
    isDuckedFront: Boolean,
) {
    val tone = AppColors.ratingTone(ver.lightsRating)
    val accentCol = AppColors.toneColor(tone)
    val shape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(if (isDuckedFront) Color(0xD91A1C22) else Color(0xF523252E))
            .border(1.4.dp, accentCol.copy(alpha = if (isDuckedFront) 0.32f else 0.62f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.5.dp)
                        .clip(CircleShape)
                        .background(accentCol)
                )
                Text(
                    text = "V${ver.version} · ${ver.lightsRating.ifBlank { "推演" }}",
                    style = PicoTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = AppColors.textPrimary,
                    maxLines = 1,
                )
            }
            Text(
                text = ver.weekLabel.takeLast(3).ifBlank { "V${ver.version}" },
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                ),
                color = AppColors.textSecondary,
                maxLines = 1,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accentCol.copy(alpha = 0.72f))
        )

        Spacer(modifier = Modifier.weight(1f))
    }
}
