package com.aenua.lightsout.xr.ui.stage

import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val HAND_TRACKING_PERMISSION = "com.picovr.permission.HAND_TRACKING"
private const val REQ_HAND_TRACKING = 6021
private const val WAVE_CLICK_SHIELD_MS = 560L

private sealed class DebateCarouselSlot(val slotKey: String) {
    data object Launch : DebateCarouselSlot("slot-launch")
    data class Running(val run: DebateRunSnap) : DebateCarouselSlot("slot-running-${run.id.coerceAtLeast(0)}")
    data class Failed(val run: DebateRunSnap) : DebateCarouselSlot("slot-failed-${run.id}")
    data class Week(val group: WeekPredictionGroup) : DebateCarouselSlot("slot-week-${group.weekLabel}")
}

private class HeadRelativeHandWaveTracker {
    var prevPos: Vector3? = null
    var prevTimeMs: Long = 0L
    var smoothedVx: Float = 0f
    var smoothedVy: Float = 0f
    var lastTriggerMs: Long = 0L
}

private class CarouselGestureShieldState {
    var lastWaveOrSwipeMs: Long = 0L
    var activeHandLateralSpeed: Float = 0f

    fun markWaveOrSwipe(nowMs: Long = System.currentTimeMillis()) {
        if (nowMs > lastWaveOrSwipeMs) {
            lastWaveOrSwipeMs = nowMs
        }
    }

    fun isClickAllowed(nowMs: Long = System.currentTimeMillis()): Boolean =
        (nowMs - lastWaveOrSwipeMs) > WAVE_CLICK_SHIELD_MS && activeHandLateralSpeed < 0.28f
}

/**
 * Immovable Near-Field Floating 3D Cover-Flow + Vinyl/CD-Stack Debate Carousel
 * (hosted inside `CenterMarketWindow`'s foreground `Augment` at ~32 cm reach, angled toward the user's face):
 * - ZERO base platter, ZERO bottom control bar, ZERO window close bar — pure floating desktop-parity cards!
 * - Always renders in front of all 3 windows even when clicking rear windows (`LeftWatchlist` / `CenterMarket` / `RightNews`).
 * - Full native multimodal input (Eye-Hand Gaze Hover & Pinch + Hand Ray + Controller Ray + Direct Poke).
 * - 3-Layer Anti-Accidental-Click Wave Shield:
 *   1) Head-relative `HandTrackingProvider` detects bare-hand lateral motion early (`> 0.26 m/s`) and raises a 560ms click shield;
 *   2) Unified `awaitEachGesture` tap-vs-swipe detector requires stationary tap (`maxMove < 12.dp`) and cleanly converts any horizontal swipe (`> 14.dp`) into smooth carousel scrubbing;
 *   3) Multi-version weeks (`V1/V2/V3`) stack cleanly like vinyl/CD sleeves peeking above the front card — tap peeking sleeve or flick vertically to cycle versions, tap front card to open full report!
 */
@Composable
fun SpatialDebateCarouselScreen(
    focusSymbol: String,
    focusStockName: String,
    nearStage: NearStageState?,
    activeRun: DebateRunSnap?,
    busyActionLabel: String?,
    selectedReportPredId: Int?,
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
    val shield = remember { CarouselGestureShieldState() }

    // Request PICO Hand Tracking permission cleanly once (if denied, swipe/drag/eye/ray/poke still work seamlessly)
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
    var isDraggingHoriz by remember(focusSymbol) { mutableStateOf(false) }
    val activeVersionIdxByWeek = remember(focusSymbol) { mutableStateMapOf<String, Int>() }
    var pullingPanelKey by remember(focusSymbol) { mutableStateOf<String?>(null) }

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

    // Clear temporary CD pull-out lift after 280ms
    LaunchedEffect(pullingPanelKey) {
        if (pullingPanelKey != null) {
            kotlinx.coroutines.delay(280L)
            pullingPanelKey = null
        }
    }

    fun cycleVersionForWeek(wg: WeekPredictionGroup, delta: Int) {
        if (wg.versions.size <= 1) return
        val cur = activeVersionIdxByWeek[wg.weekLabel] ?: 0
        activeVersionIdxByWeek[wg.weekLabel] = (cur + delta + wg.versions.size) % wg.versions.size
    }

    // 90fps Spring-Damper Physics Loop for buttery Cover-Flow rotation
    LaunchedEffect(focusSymbol) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs != 0L && !isDraggingHoriz) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    val goal = centeredSlotIdx.toFloat()
                    val diff = goal - carouselPos
                    if (abs(diff) > 0.0015f || abs(carouselVel) > 0.008f) {
                        val accel = diff * 135f - carouselVel * 19f
                        carouselVel += accel * dt
                        carouselPos += carouselVel * dt
                    } else {
                        carouselPos = goal
                        carouselVel = 0f
                    }
                }
                lastNs = nowNs
            }
        }
    }

    // Bare-Hand Head-Relative Air-Wave Detector + Early Speed Click Shield
    val leftTracker = remember { HeadRelativeHandWaveTracker() }
    val rightTracker = remember { HeadRelativeHandWaveTracker() }
    val curSlots by rememberUpdatedState(orderedSlots)
    val curCentered by rememberUpdatedState(centeredSlotIdx)

    LaunchedEffect(handData) {
        val hd = handData
        val hmd = hmdData.hmdPose
        val nowMs = System.currentTimeMillis()
        // Derive head-facing right & forward unit vectors from HMD quaternion so waves always match user's facing!
        val q = hmd.rotation
        val hasHmd = hmd.position != Vector3.ZERO
        val rx = 1f - 2f * (q.y * q.y + q.z * q.z)
        val ry = 2f * (q.x * q.y + q.w * q.z)
        val rz = 2f * (q.x * q.z - q.w * q.y)
        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-4f)
        val rightX = rx / rLen
        val rightY = ry / rLen
        val rightZ = rz / rLen

        val fx = -2f * (q.x * q.z + q.w * q.y)
        val fy = -2f * (q.y * q.z - q.w * q.x)
        val fz = -(1f - 2f * (q.x * q.x + q.y * q.y))
        val fLen = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-4f)
        val fwdX = fx / fLen
        val fwdY = fy / fLen
        val fwdZ = fz / fLen

        var maxLateralSpeed = 0f

        fun processHand(jointPos: Vector3?, tracker: HeadRelativeHandWaveTracker) {
            if (jointPos == null || jointPos == Vector3.ZERO) {
                tracker.prevPos = null
                return
            }
            val prev = tracker.prevPos
            val prevT = tracker.prevTimeMs
            tracker.prevPos = jointPos
            tracker.prevTimeMs = nowMs
            if (prev == null || prevT <= 0L) return
            val dt = ((nowMs - prevT) / 1000f).coerceIn(0.006f, 0.12f)
            val dx = jointPos.x - prev.x
            val dy = jointPos.y - prev.y
            val dz = jointPos.z - prev.z

            // Project displacement onto user's head-right axis and world-up axis
            val instVx = (dx * rightX + dy * rightY + dz * rightZ) / dt
            val instVy = dy / dt
            tracker.smoothedVx = tracker.smoothedVx * 0.50f + instVx * 0.50f
            tracker.smoothedVy = tracker.smoothedVy * 0.50f + instVy * 0.50f

            // Check hand is roughly in the near-field zone in front of the user (0.12m..0.85m forward)
            val inFrontZone = if (hasHmd) {
                val relX = jointPos.x - hmd.position.x
                val relY = jointPos.y - hmd.position.y
                val relZ = jointPos.z - hmd.position.z
                val fwdDist = relX * fwdX + relY * fwdY + relZ * fwdZ
                val latDist = abs(relX * rightX + relY * rightY + relZ * rightZ)
                fwdDist in 0.10f..0.85f && latDist < 0.70f && abs(relY) < 0.60f
            } else {
                true
            }
            if (!inFrontZone) return

            val absVx = abs(tracker.smoothedVx)
            val absVy = abs(tracker.smoothedVy)
            if (absVx > maxLateralSpeed) maxLateralSpeed = absVx

            // EARLY CLICK SHIELD: any fast lateral hand sweep immediately suppresses accidental poke clicks for 560ms!
            if (absVx > 0.26f) {
                shield.markWaveOrSwipe(nowMs)
            }

            if ((nowMs - tracker.lastTriggerMs) < 350L) return

            if (curSlots.size > 1 && absVx > 0.50f && absVx > absVy * 1.45f) {
                val step = if (tracker.smoothedVx < 0f) 1 else -1
                val nextIdx = (curCentered + step).coerceIn(0, (curSlots.size - 1).coerceAtLeast(0))
                if (nextIdx != curCentered) {
                    centeredSlotIdx = nextIdx
                    carouselVel += step * 2.4f
                    tracker.lastTriggerMs = nowMs
                    shield.markWaveOrSwipe(nowMs)
                }
            } else if (absVy > 0.58f && absVy > absVx * 1.55f) {
                val slot = curSlots.getOrNull(curCentered)
                if (slot is DebateCarouselSlot.Week && slot.group.versions.size > 1) {
                    val dir = if (tracker.smoothedVy > 0f) 1 else -1
                    cycleVersionForWeek(slot.group, dir)
                    tracker.lastTriggerMs = nowMs
                    shield.markWaveOrSwipe(nowMs)
                }
            }
        }

        val rPos = runCatching { hd.right?.get(HandJoint.Index.PALM)?.position }.getOrNull()
            ?: runCatching { hd.right?.get(HandJoint.Index.INDEX_TIP)?.position }.getOrNull()
        val lPos = runCatching { hd.left?.get(HandJoint.Index.PALM)?.position }.getOrNull()
            ?: runCatching { hd.left?.get(HandJoint.Index.INDEX_TIP)?.position }.getOrNull()
        processHand(rPos, rightTracker)
        processHand(lPos, leftTracker)
        shield.activeHandLateralSpeed = maxLateralSpeed
    }

    // Unified anti-accidental-click stationary-tap + horizontal-swipe gesture wrapper for every card!
    fun Modifier.cardSwipeOrSafeTap(
        canSwipe: Boolean,
        onSafeTap: () -> Unit,
    ): Modifier = this.pointerInput(canSwipe, orderedSlots.size) {
        val swipeSlopPx = 14f * density
        val maxTapDistPx = 12f * density
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val downPos = down.position
            var prevX = downPos.x
            var maxDist = 0f
            var wasSwipe = false
            var totalDragX = 0f

            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                val dist = hypot(ch.position.x - downPos.x, ch.position.y - downPos.y)
                if (dist > maxDist) maxDist = dist

                if (!ch.pressed) {
                    if (wasSwipe) {
                        isDraggingHoriz = false
                        val snapped = when {
                            totalDragX < -36f * density -> (centeredSlotIdx + 1).coerceAtMost(orderedSlots.lastIndex)
                            totalDragX > 36f * density -> (centeredSlotIdx - 1).coerceAtLeast(0)
                            else -> carouselPos.roundToInt().coerceIn(0, (orderedSlots.size - 1).coerceAtLeast(0))
                        }
                        centeredSlotIdx = snapped
                        shield.markWaveOrSwipe()
                    } else if (maxDist <= maxTapDistPx && shield.isClickAllowed()) {
                        onSafeTap()
                    }
                    break
                }

                val dx = ch.position.x - prevX
                prevX = ch.position.x
                totalDragX += dx

                if (canSwipe && !wasSwipe && abs(ch.position.x - downPos.x) > swipeSlopPx) {
                    wasSwipe = true
                    isDraggingHoriz = true
                    shield.markWaveOrSwipe()
                }
                if (wasSwipe) {
                    ch.consume()
                    val slotDelta = -dx / (195f * density)
                    val maxIdx = (orderedSlots.size - 1).coerceAtLeast(0).toFloat()
                    carouselPos = (carouselPos + slotDelta).coerceIn(-0.35f, maxIdx + 0.35f)
                    carouselVel = slotDelta * 12f
                    shield.markWaveOrSwipe()
                }
            }
        }
    }

    // Pure Floating Cover-Flow Canvas — ZERO bottom bar, ZERO background, ZERO base platter!
    // Symmetric 460.dp height keeps the front 282.dp card dead-center vertically (89.dp top/bottom headroom
    // so V1/V2/V3 peeking CD sleeves never clip at the top while AugmentContentAlignment.Center stays true).
    val cardW = 224.dp
    val cardH = 282.dp
    val canSwipeSlots = orderedSlots.size > 1

    Box(
        modifier = Modifier
            .size(width = 840.dp, height = 460.dp),
        contentAlignment = Alignment.Center,
    ) {
        orderedSlots.forEachIndexed { slotIdx, slot ->
            val rel = slotIdx - carouselPos
            val absRel = abs(rel)
            if (absRel <= 3.0f) {
                val visAlpha = if (absRel > 2.2f) (1f - (absRel - 2.2f) / 0.8f).coerceIn(0f, 1f) else 1f
                val transXPx = sin(rel * 0.56f) * 280f * density
                val baseScale = (1.0f - absRel * 0.12f).coerceIn(0.68f, 1.0f)
                val rotY = (-rel * 12f).coerceIn(-28f, 28f)
                val baseZIndex = 100f - absRel * 15f
                val heroLiftYPx = (1f - absRel.coerceIn(0f, 1f)) * (-6f * density)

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
                                .cardSwipeOrSafeTap(canSwipe = canSwipeSlots) {
                                    if (centeredSlotIdx != 0) {
                                        centeredSlotIdx = 0
                                    } else if (!isRunning) {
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
                                modifier = Modifier.fillMaxSize(),
                                onStartDebate = {},
                                onToggleFocusMenu = {
                                    if (shield.isClickAllowed()) {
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
                                .cardSwipeOrSafeTap(canSwipe = canSwipeSlots) {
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
                                    { if (shield.isClickAllowed()) onDismissFailedRun(slot.run.id) }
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
                                .cardSwipeOrSafeTap(canSwipe = canSwipeSlots) {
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
                                onDismiss = { if (shield.isClickAllowed()) onDismissFailedRun(slot.run.id) },
                            )
                        }
                    }

                    is DebateCarouselSlot.Week -> {
                        val stack = slot.group.versions.take(4)
                        val activeVIdx = (activeVersionIdxByWeek[slot.group.weekLabel] ?: 0)
                            .coerceIn(0, (stack.size - 1).coerceAtLeast(0))

                        // Render back-to-front so peeking CD sleeves sit neatly behind & above the active front card!
                        val renderOrder = stack.indices.sortedByDescending { vIdx ->
                            (vIdx - activeVIdx + stack.size) % stack.size
                        }
                        renderOrder.forEach { vIdx ->
                            val ver = stack[vIdx]
                            val depthRank = (vIdx - activeVIdx + stack.size) % stack.size
                            val isFrontVersion = depthRank == 0
                            val panelKey = "card-pred-${ver.id}"
                            val cdScale = baseScale * (1f - depthRank * 0.055f).coerceAtLeast(0.76f)
                            val cdPeekYPx = -depthRank * 28f * density
                            val pullLiftYPx = if (pullingPanelKey == panelKey) -24f * density else 0f

                            Box(
                                modifier = Modifier
                                    .zIndex(baseZIndex - depthRank * 2.5f)
                                    .size(width = cardW, height = cardH)
                                    .graphicsLayer {
                                        translationX = transXPx
                                        translationY = heroLiftYPx + cdPeekYPx + pullLiftYPx
                                        rotationY = rotY
                                        scaleX = cdScale
                                        scaleY = cdScale
                                        alpha = visAlpha * (1f - depthRank * 0.08f).coerceAtLeast(0.68f)
                                        cameraDistance = 32f * density
                                    }
                                    .cardSwipeOrSafeTap(canSwipe = canSwipeSlots) {
                                        if (!isFrontVersion) {
                                            if (centeredSlotIdx != slotIdx) centeredSlotIdx = slotIdx
                                            activeVersionIdxByWeek[slot.group.weekLabel] = vIdx
                                        } else if (centeredSlotIdx != slotIdx) {
                                            centeredSlotIdx = slotIdx
                                        } else {
                                            pullingPanelKey = panelKey
                                            onOpenPredictionReport(ver.id)
                                        }
                                    },
                            ) {
                                if (isFrontVersion) {
                                    val isSelectedReport = selectedReportPredId == ver.id
                                    val isScanningThis = !busyActionLabel.isNullOrBlank() && selectedReportPredId == ver.id
                                    DesktopCompletedPredictionCard(
                                        symbol = focusSymbol,
                                        ver = ver,
                                        isReportOpen = isSelectedReport,
                                        isScanning = isScanningThis,
                                        scanningLabel = busyActionLabel.orEmpty(),
                                        enableRootClick = false,
                                        modifier = Modifier.fillMaxSize(),
                                        onOpenReport = {},
                                        onQuickMidweekCheck = { if (shield.isClickAllowed()) onTriggerMidweekCheck(ver.id) },
                                        onQuickReviseDebate = {
                                            if (shield.isClickAllowed() && !isRunning) onStartDebate("周中增量重推")
                                        },
                                        onQuickWeekendReview = { if (shield.isClickAllowed()) onTriggerWeekendReview(ver.id) },
                                    )
                                } else {
                                    PeekingCdVersionSleeveCard(ver = ver)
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
private fun PeekingCdVersionSleeveCard(ver: VersionMeta) {
    val tone = AppColors.ratingTone(ver.lightsRating)
    val accentCol = AppColors.toneColor(tone)
    val shape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Color(0xF2222329))
            .border(1.3.dp, accentCol.copy(alpha = 0.50f), shape)
            .subtleSpatialHover(scaleOnHover = 1.02f)
            .padding(horizontal = 13.dp, vertical = 9.dp),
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
                        .size(7.dp)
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
                text = ver.createdAt.takeLast(11).ifBlank { ver.weekLabel },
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
                .background(accentCol.copy(alpha = 0.68f))
        )

        Spacer(modifier = Modifier.weight(1f))
    }
}
