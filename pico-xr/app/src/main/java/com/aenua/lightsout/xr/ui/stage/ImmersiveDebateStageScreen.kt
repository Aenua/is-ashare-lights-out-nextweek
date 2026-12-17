package com.aenua.lightsout.xr.ui.stage

import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aenua.lightsout.xr.anchor.SpatialAnchorCoordinator
import com.aenua.lightsout.xr.anchor.SpatialSurfaceSnapManager
import com.aenua.lightsout.xr.anchor.SurfaceSnapKind
import com.aenua.lightsout.xr.anchor.SurfaceSnapResult
import com.aenua.lightsout.xr.model.SpatialWidgetInstance
import com.aenua.lightsout.xr.model.WidgetCatalogItem
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.ui.components.SpatialTopTab
import com.aenua.lightsout.xr.ui.widgets.FullSpaceDebateHubPanel
import com.aenua.lightsout.xr.ui.widgets.SpatialAnchoredWidgetPanel
import com.pico.spatial.core.ecs.AnchorComponent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.world.WorldAnchor
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.content.AttachmentPanelStyle
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private const val PERM_HAND_TRACKING = "com.picovr.permission.HAND_TRACKING"
private const val PERM_SPATIAL_DATA = SpatialSurfaceSnapManager.SPATIAL_DATA_PERMISSION
private const val REQ_DEBATE_SPATIAL_PERMS = 6042

private data class TearOffDragSession(
    val item: WidgetCatalogItem,
    val bindMode: String,
    val pinnedSymbol: String,
    val startedAtMs: Long,
    val previewWidget: SpatialWidgetInstance,
)

private class DebateStageSceneHolder {
    var sceneRoot: Entity? = null
    var rigRoot: Entity? = null

    // Mid-ground Full-Space Hub Panel & Editorial Report Dossier
    var hubPanelEntity: Entity? = null
    var hubAnchoredToHmd: Boolean = false
    var reportPanelEntity: Entity? = null
    var lastReportPositionedKey: String? = null

    // Tear-off ghost widget + 3D Magnetic Surface Landing Reticle
    var ghostWidgetEntity: Entity? = null
    var snapReticleRoot: Entity? = null
    var snapReticleOuterMat: UnlitMaterial? = null
    var snapReticleAttached: Boolean = false
    var lastExistingWidgetDragMs: Long = 0L

    // Near-Chest True 3D Turntable, Extruded Plunger & Multi-Version Vinyl Crate Rig
    val turntableRig = True3DDebateTurntableRig()

    // On-demand smooth environment dimming dome (ONLY attached when a completed debate triggers 关灯预警/关灯吃面)
    var darkDomeEntity: Entity? = null
    var darkDomeMat: UnlitMaterial? = null
    var darkDomeAttached: Boolean = false
    var targetLightsOutDim: Boolean = false
    var smoothedDomeOpacity: Float = 0f

    // 45-Source Spatial Anchored Widgets in world coordinates (`sceneRoot`)
    val widgetEntities = HashMap<Int, Entity>()
    var dragDispatcher: ((Entity?, Offset3D) -> Unit)? = null

    // Live 90Hz Tracking Snapshots
    var updateSub: Cancellable? = null
    var rigAnchoredToHmd: Boolean = false
    var hasValidHmdPose: Boolean = false
    var lastEyeWorldPos: Vector3 = Vector3(0f, 1.24f, 0f)
    var lastEyeWorldRot: Quat = Quat.identity()
    var lastHmdYawDeg: Float = 0f
    var recenterNonce: Int = 0
    var isDebateRunning: Boolean = false

    @Volatile
    var latestControllerAction: ControllerActionData? = null

    // Active Tear-Off Magnetic Placement State
    var activeTearOff: TearOffDragSession? = null
    var sawActiveHoldDuringTearOff: Boolean = false
    var sawTapPressAfterGrace: Boolean = false
    var latestTearOffSnap: SurfaceSnapResult? = null
    var onCommitTearOffPlacement: ((TearOffDragSession, SurfaceSnapResult) -> Unit)? = null
    var onLiveSnapLabelChanged: ((String) -> Unit)? = null
    private var lastReportedSnapLabel: String = ""

    fun reportSnapLabel(label: String) {
        if (label != lastReportedSnapLabel) {
            lastReportedSnapLabel = label
            onLiveSnapLabelChanged?.invoke(label)
        }
    }

    fun findWidgetIdOwning(hit: Entity?): Int? {
        var cur = hit
        while (cur != null) {
            for ((wid, ent) in widgetEntities) {
                if (ent.id == cur.id) return wid
            }
            cur = cur.getParent()
        }
        return null
    }

    fun destroyAll() {
        updateSub?.cancel()
        updateSub = null
        dragDispatcher = null
        onCommitTearOffPlacement = null
        onLiveSnapLabelChanged = null
        widgetEntities.clear()
        hubPanelEntity = null
        hubAnchoredToHmd = false
        reportPanelEntity = null
        lastReportPositionedKey = null
        ghostWidgetEntity = null
        snapReticleAttached = false
        snapReticleRoot = null
        snapReticleOuterMat = null
        darkDomeAttached = false
        darkDomeEntity = null
        darkDomeMat = null
        turntableRig.destroy()
        sceneRoot?.destroy(true)
        if (DebateStageCoordinateRegistry.stageOriginEntity === sceneRoot) {
            DebateStageCoordinateRegistry.stageOriginEntity = null
        }
        sceneRoot = null
        rigRoot = null
    }
}

/**
 * Pure Full-Space (`STAGE_IMMERSIVE_DEBATE`, `StageStyle.Mixed`) True-3D Debate & Spatial Anchoring Workbench:
 * 1. All 2D `CenterMarketWindow` panels smoothly fade out and hibernate (`alpha = 0`, `FLAG_NOT_TOUCHABLE`) on entry,
 *    giving this `Stage` 100% unified 3D hardware depth ordering with zero `WindowContainer` occlusion.
 * 2. Mid-Ground Hub Panel (`1180×630 dp` at `~1.36 m` forward): Left Watchlist switcher + Right 45-source matrix
 *    supporting `250 ms` long-press tear-off into the room.
 * 3. Real-Time Plane (`PlaneTrackingManager`) + Spatial Mesh (`MeshTrackingManager`) Magnetic Surface Snapping:
 *    Torn-off or re-dragged widgets snap flush onto physical `WALL`s (`0°` level roll) or stand at `55°` on `TABLE`s
 *    (with 1-tap `立起55° / 平贴桌面` toggle) and persist via hardware SLAM `WorldAnchor` + SQLite 6DoF poses.
 * 4. Near-Chest (`~37 cm` from eyes) True 3D ECS Turntable (`True3DDebateTurntableRig`): real 3D thick PBR slabs,
 *    `2.4 cm` extruded cylindrical `+` mechanical plunger, Unplugged bare-hand left/right Cover-Flow fanning,
 *    and 3D Open-Top Multi-Version Vinyl Record Crates (`2026-W50 V3/V2/V1`) with forward hinge folding & upward lift.
 */
@Composable
fun ImmersiveDebateStageScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val navigator = LocalSpatialNavigator.current
    val coroutine = rememberCoroutineScope()
    val holder = remember { DebateStageSceneHolder() }
    val snapManager = remember { SpatialSurfaceSnapManager() }

    var loadedAnchors by remember { mutableStateOf<Map<String, WorldAnchor>>(emptyMap()) }
    var tearOffSession by remember { mutableStateOf<TearOffDragSession?>(null) }
    var liveTearOffSnapLabel by remember { mutableStateOf("") }

    val hmdProvider = remember { runCatching { HMDTrackingProvider() }.getOrNull() }
    val handProvider = remember { runCatching { HandTrackingProvider() }.getOrNull() }
    val controllerProvider = remember { runCatching { ControllerTrackingProvider() }.getOrNull() }

    val hmdData by if (hmdProvider != null) {
        hmdProvider.dataFlow.collectAsState(
            initial = HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L)
        )
    } else {
        remember { mutableStateOf(HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L)) }
    }

    fun startAvailableProviders() {
        runCatching { hmdProvider?.start() }
        runCatching { controllerProvider?.start() }
        val hasHandPerm = ContextCompat.checkSelfPermission(context, PERM_HAND_TRACKING) == PackageManager.PERMISSION_GRANTED
        if (hasHandPerm) {
            runCatching { handProvider?.start() }
        }
        val hasSpatialPerm = ContextCompat.checkSelfPermission(context, PERM_SPATIAL_DATA) == PackageManager.PERMISSION_GRANTED
        if (hasSpatialPerm) {
            snapManager.startTracking()
        }
    }

    // Request HAND_TRACKING & SPATIAL_DATA permissions if needed, and start tracking immediately on grant/resume
    DisposableEffect(activity) {
        if (activity != null) {
            val missing = listOf(PERM_HAND_TRACKING, PERM_SPATIAL_DATA).filter { perm ->
                ContextCompat.checkSelfPermission(activity, perm) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) {
                runCatching {
                    ActivityCompat.requestPermissions(activity, missing.toTypedArray(), REQ_DEBATE_SPATIAL_PERMS)
                }
            }
        }
        startAvailableProviders()

        val ctrlListener = ControllerTrackingProvider.ControllerActionListener { actionData ->
            holder.latestControllerAction = actionData
        }
        runCatching { controllerProvider?.addControllerActionListener(ctrlListener) }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                startAvailableProviders()
            }
        }
        activity?.lifecycle?.addObserver(lifecycleObserver)

        var debounceAnchorJob: kotlinx.coroutines.Job? = null
        val anchorJob = coroutine.launch {
            loadedAnchors = SpatialAnchorCoordinator.loadAllSavedAnchors(forceReload = true)
        }
        val anchorSub = SpatialAnchorCoordinator.subscribeUpdates {
            debounceAnchorJob?.cancel()
            debounceAnchorJob = coroutine.launch {
                kotlinx.coroutines.delay(900L)
                loadedAnchors = SpatialAnchorCoordinator.loadAllSavedAnchors(forceReload = false)
            }
        }

        onDispose {
            debounceAnchorJob?.cancel()
            activity?.lifecycle?.removeObserver(lifecycleObserver)
            runCatching { controllerProvider?.removeControllerActionListener(ctrlListener) }
            runCatching { hmdProvider?.stop() }
            runCatching { handProvider?.stop() }
            runCatching { controllerProvider?.stop() }
            snapManager.stopTracking()
            anchorJob.cancel()
            anchorSub?.cancel()
            holder.destroyAll()
            WorkbenchStore.onStageDisposedExternally(SpatialTopTab.DEBATE, navigator)
        }
    }

    // Keep Turntable Rig callbacks & 3D data synchronized
    val focusSymbol = state.focusSymbol
    val focusStockName = state.nearStage?.takeIf { it.symbol == focusSymbol }?.stockName
        ?: state.watchlist.firstOrNull { it.symbol == focusSymbol }?.name
        ?: focusSymbol
    val nearStageForFocus = state.nearStage?.takeIf { it.symbol == focusSymbol }
    val activeRunForFocus = state.activeDebateRun?.takeIf { it.symbol == focusSymbol }

    SideEffect {
        holder.targetLightsOutDim = state.lightsOutDimmingActive
        holder.recenterNonce = state.cardTrayRecenterNonce
        holder.isDebateRunning = activeRunForFocus?.status == "RUNNING"
        holder.turntableRig.onStartDebate = { customFocus ->
            WorkbenchStore.startWeeklyDebate(customFocus = customFocus)
        }
        holder.turntableRig.onOpenPredictionReport = { predId ->
            WorkbenchStore.openNearReportPopup(predictionId = predId, sectionKey = "VERDICT")
        }
        holder.turntableRig.onOpenLiveRunPopup = { runId ->
            WorkbenchStore.openNearLiveRunPopup(runId = runId)
        }
        holder.onLiveSnapLabelChanged = { lbl ->
            liveTearOffSnapLabel = lbl
        }
        holder.onCommitTearOffPlacement = { session, snap ->
            tearOffSession = null
            holder.activeTearOff = null
            liveTearOffSnapLabel = ""
            val sceneRoot = holder.sceneRoot
            coroutine.launch {
                val stagePos = runCatching {
                    sceneRoot?.convertPositionTo(snap.widgetPosInScene, null)
                }.getOrNull() ?: snap.widgetPosInScene
                val newUuid = SpatialAnchorCoordinator.createOrReplaceAnchor(
                    previousUuid = "",
                    position = stagePos,
                    rotation = EulerAngles(snap.rotPitchDeg, snap.rotYawDeg, snap.rotRollDeg),
                    label = "widget_tearoff_${session.item.sourceKey}",
                )
                WorkbenchStore.createSpatialWidget(
                    sourceKey = session.item.sourceKey,
                    bindMode = session.bindMode,
                    pinnedSymbol = session.pinnedSymbol,
                    posX = snap.widgetPosInScene.x,
                    posY = snap.widgetPosInScene.y,
                    posZ = snap.widgetPosInScene.z,
                    rotPitch = snap.rotPitchDeg,
                    rotYaw = snap.rotYawDeg,
                    rotRoll = snap.rotRollDeg,
                    scale = 0.74f,
                    anchorUuid = newUuid,
                )
                WorkbenchStore.showBanner("已将「${session.item.title}」锚定至${snap.semanticLabel}")
            }
        }
    }

    LaunchedEffect(focusSymbol, focusStockName, nearStageForFocus, activeRunForFocus) {
        holder.turntableRig.syncData(
            focusSymbol = focusSymbol,
            focusStockName = focusStockName,
            nearStage = nearStageForFocus,
            activeRun = activeRunForFocus,
        )
    }

    fun spawnWidgetQuickly(item: WidgetCatalogItem, bindMode: String, pinnedSymbol: String) {
        val sceneRoot = holder.sceneRoot
        val eye = holder.lastEyeWorldPos
        val baseYawRad = Math.toRadians(holder.lastHmdYawDeg.toDouble())
        // Fan quick-spawned widgets gently to the left/right periphery of the mid-ground Hub Panel
        // while still magnetically snapping if a real Wall or Table lies along that ray!
        val idx = state.spatialWidgets.size
        val sideSign = if (idx % 2 == 0) 1f else -1f
        val tier = (idx / 2) % 3
        val lateralDeg = sideSign * (34.0 + tier * 12.0)
        val rayYawRad = baseYawRad - Math.toRadians(lateralDeg)
        val rayDir = Vector3(
            (-sin(rayYawRad)).toFloat(),
            -0.06f + (tier - 1) * 0.10f,
            (-cos(rayYawRad)).toFloat(),
        )
        val snap = if (sceneRoot != null) {
            snapManager.resolveMagneticPlacement(
                sceneRoot = sceneRoot,
                rayOriginScene = eye,
                rayDirScene = rayDir,
                eyePosScene = eye,
                freeDistanceMeters = 1.28f,
            )
        } else {
            SurfaceSnapResult(
                kind = SurfaceSnapKind.FREE_AIR,
                semanticLabel = "空中自由锚定",
                widgetPosInScene = Vector3(eye.x + sideSign * 0.72f, eye.y, eye.z - 1.15f),
                surfaceHitInScene = Vector3(eye.x + sideSign * 0.72f, eye.y, eye.z - 1.15f),
                surfaceNormalInScene = Vector3(0f, 0f, 1f),
                rotPitchDeg = 0f,
                rotYawDeg = holder.lastHmdYawDeg - sideSign * 28f,
                rotRollDeg = 0f,
            )
        }
        coroutine.launch {
            val stagePos = runCatching {
                sceneRoot?.convertPositionTo(snap.widgetPosInScene, null)
            }.getOrNull() ?: snap.widgetPosInScene
            val newUuid = SpatialAnchorCoordinator.createOrReplaceAnchor(
                previousUuid = "",
                position = stagePos,
                rotation = EulerAngles(snap.rotPitchDeg, snap.rotYawDeg, snap.rotRollDeg),
                label = "widget_quick_${item.sourceKey}",
            )
            WorkbenchStore.createSpatialWidget(
                sourceKey = item.sourceKey,
                bindMode = bindMode,
                pinnedSymbol = pinnedSymbol,
                posX = snap.widgetPosInScene.x,
                posY = snap.widgetPosInScene.y,
                posZ = snap.widgetPosInScene.z,
                rotPitch = snap.rotPitchDeg,
                rotYaw = snap.rotYawDeg,
                rotRoll = snap.rotRollDeg,
                scale = 0.74f,
                anchorUuid = newUuid,
            )
        }
    }

    val framelessPanelStyle = remember { AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 24.dp) }
    val widgetFramelessStyle = remember { AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 18.dp) }
    val hubPanelSize = panelSize(1180.dp, 630.dp)
    val reportPanelSize = panelSize(960.dp, 600.dp)
    val widgetPanelSize = panelSize(390.dp, 295.dp)
    val hasReportOpen = state.expandedCardKey != null

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(context, holder, "widget-drag") {
                detectSpatialDragGesture(
                    context,
                    targetedToEntity = TargetEntity.any { holder.findWidgetIdOwning(it) != null },
                ) { event ->
                    holder.dragDispatcher?.invoke(event.targetEntity, event.dragAmount)
                }
            }
            .pointerInput(context, holder, "turntable-tap") {
                detectSpatialTapGesture(
                    context,
                    targetedToEntity = TargetEntity.any { holder.turntableRig.resolveHitTarget(it) != null },
                ) { tap ->
                    holder.turntableRig.handleTap(tap.targetEntity)
                }
            },
        attachments = {
            // 1. Mid-Ground Full-Space Hub Panel (Left Watchlist + Right 45-Source Long-Press Tear-Off Matrix)
            AttachmentPanel(
                id = "debate-fullspace-hub",
                style = framelessPanelStyle,
                size = hubPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                FullSpaceDebateHubPanel(
                    watchlist = state.watchlist,
                    focusSymbol = focusSymbol,
                    catalog = state.widgetCatalog,
                    placedWidgets = state.spatialWidgets,
                    wallPlaneCount = snapManager.wallPlaneCount,
                    tablePlaneCount = snapManager.tablePlaneCount,
                    meshRegionCount = snapManager.meshRegionCount,
                    activeTearOffSourceKey = tearOffSession?.item?.sourceKey,
                    activeTearOffSnapLabel = liveTearOffSnapLabel,
                    lightsOutDimmingActive = state.lightsOutDimmingActive,
                    onClearLightsOutDimming = { WorkbenchStore.clearLightsOutDimming() },
                    onSelectStock = { sym -> WorkbenchStore.selectDebateFocusStock(sym) },
                    onBeginTearOffDrag = { item, bindMode, pinnedSym ->
                        val preview = SpatialWidgetInstance(
                            id = -999,
                            anchorUuid = "",
                            sourceKey = item.sourceKey,
                            title = item.title,
                            scope = item.scope,
                            template = item.template,
                            bindMode = bindMode,
                            pinnedSymbol = pinnedSym,
                            posX = 0f,
                            posY = 1.2f,
                            posZ = -1.1f,
                            rotPitch = 0f,
                            rotYaw = 0f,
                            rotRoll = 0f,
                            scale = 0.74f,
                            card = null,
                        )
                        val session = TearOffDragSession(
                            item = item,
                            bindMode = bindMode,
                            pinnedSymbol = pinnedSym,
                            startedAtMs = System.currentTimeMillis(),
                            previewWidget = preview,
                        )
                        holder.sawActiveHoldDuringTearOff = false
                        holder.sawTapPressAfterGrace = false
                        holder.latestTearOffSnap = null
                        holder.activeTearOff = session
                        tearOffSession = session
                    },
                    onQuickSpawnWidget = { item, bindMode, pinnedSym ->
                        spawnWidgetQuickly(item, bindMode, pinnedSym)
                    },
                    onReturnToWatchlist = {
                        WorkbenchStore.switchToWatchlistTab(navigator)
                    },
                )
            }

            // 2. In-Stage Editorial Prediction Report / Live Debate Progress Dossier (Zero WindowContainer occlusion!)
            if (hasReportOpen) {
                AttachmentPanel(
                    id = "debate-stage-report",
                    style = framelessPanelStyle,
                    size = reportPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    Box(modifier = Modifier.size(width = 960.dp, height = 600.dp)) {
                        if (state.nearPopupMode == "LIVE_LOG") {
                            val targetRun = state.inspectingRunId?.let { rid ->
                                state.activeDebateRun?.takeIf { it.id == rid }
                                    ?: state.nearStage?.failedRuns?.firstOrNull { it.id == rid }
                            } ?: state.activeDebateRun ?: state.nearStage?.failedRuns?.firstOrNull()

                            NearGroundLiveDebateProgressPopup(
                                stockName = focusStockName,
                                symbol = focusSymbol,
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
                                nearStage = nearStageForFocus ?: state.nearStage,
                                expandedCardKey = state.expandedCardKey?.takeIf { it != "LIVE_LOG" } ?: "VERDICT",
                                busyLabel = state.busyActionLabel,
                                onSelectCardKey = { key -> WorkbenchStore.setExpandedNearCardExplicit(key) },
                                onSelectVersion = { predId -> WorkbenchStore.selectPredictionVersion(predId) },
                                onRunMidweekCheck = { WorkbenchStore.runMidweekPatrol() },
                                onRunWeekendReview = { WorkbenchStore.runWeekendReview() },
                                onClose = { WorkbenchStore.setExpandedNearCardExplicit(null) },
                            )
                        }
                    }
                }
            }

            // 3. Live Long-Press Tear-Off Ghost Widget Preview (glides along ray & snaps onto Walls / Tables!)
            tearOffSession?.let { activeDraft ->
                AttachmentPanel(
                    id = "tearoff-ghost-widget",
                    style = widgetFramelessStyle,
                    size = widgetPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    SpatialAnchoredWidgetPanel(
                        widget = activeDraft.previewWidget,
                        onNudgePosition = { _, _, _ -> },
                        onPinAnchor = {},
                        onDelete = {
                            holder.activeTearOff = null
                            tearOffSession = null
                            liveTearOffSnapLabel = ""
                        },
                        isGhostPreview = true,
                        snapBadgeText = liveTearOffSnapLabel.ifBlank { "指向墙面或桌面松手磁吸" },
                    )
                }
            }

            // 4. Room-Anchored 45-Source Spatial Widgets (6DoF Wall-Flush / Table 55° Stand / Free-Air)
            state.spatialWidgets.forEach { widget ->
                AttachmentPanel(
                    id = "spatial-widget-${widget.id}",
                    style = widgetFramelessStyle,
                    size = widgetPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    SpatialAnchoredWidgetPanel(
                        widget = widget,
                        onNudgePosition = { dx, dy, dz ->
                            val nx = widget.posX + dx
                            val ny = (widget.posY + dy).coerceIn(0.28f, 2.75f)
                            val nz = widget.posZ + dz
                            val eye = holder.lastEyeWorldPos
                            val yaw = if (abs(widget.rotPitch) < 10f && widget.anchorUuid.isNotBlank()) {
                                widget.rotYaw
                            } else {
                                Math.toDegrees(atan2((eye.x - nx).toDouble(), (eye.z - nz).toDouble())).toFloat()
                            }
                            holder.widgetEntities[widget.id]?.let { wEnt ->
                                wEnt.components.remove(AnchorComponent::class.java)
                                wEnt.components[TransformComponent::class.java]?.apply {
                                    setPosition(Vector3(nx, ny, nz))
                                    setQuaternion(EulerAngles(widget.rotPitch, yaw, widget.rotRoll).toQuat())
                                }
                            }
                            WorkbenchStore.updateSpatialWidgetPose(
                                widgetId = widget.id,
                                anchorUuid = widget.anchorUuid,
                                posX = nx,
                                posY = ny,
                                posZ = nz,
                                rotYaw = yaw,
                                rotPitch = widget.rotPitch,
                                rotRoll = widget.rotRoll,
                            )
                        },
                        onPinAnchor = {
                            val sceneRoot = holder.sceneRoot
                            val tf = holder.widgetEntities[widget.id]
                                ?.components
                                ?.get(TransformComponent::class.java)
                            val entPos = tf?.position ?: Vector3(widget.posX, widget.posY, widget.posZ)
                            coroutine.launch {
                                val stagePos = runCatching {
                                    sceneRoot?.convertPositionTo(entPos, null)
                                }.getOrNull() ?: entPos
                                val newUuid = SpatialAnchorCoordinator.createOrReplaceAnchor(
                                    previousUuid = widget.anchorUuid,
                                    position = stagePos,
                                    rotation = EulerAngles(widget.rotPitch, widget.rotYaw, widget.rotRoll),
                                    label = "widget_${widget.id}_${widget.sourceKey}",
                                )
                                WorkbenchStore.updateSpatialWidgetPose(
                                    widgetId = widget.id,
                                    anchorUuid = newUuid,
                                    posX = entPos.x,
                                    posY = entPos.y,
                                    posZ = entPos.z,
                                    rotYaw = widget.rotYaw,
                                    rotPitch = widget.rotPitch,
                                    rotRoll = widget.rotRoll,
                                )
                            }
                        },
                        onToggleTablePose = {
                            val currentlyFlat = widget.rotPitch <= -70f
                            val nextPitch = if (currentlyFlat) -35f else -84f
                            val nextY = (widget.posY + if (currentlyFlat) 0.090f else -0.090f).coerceIn(0.28f, 2.75f)
                            val nextPos = Vector3(widget.posX, nextY, widget.posZ)
                            holder.widgetEntities[widget.id]?.let { wEnt ->
                                wEnt.components.remove(AnchorComponent::class.java)
                                wEnt.components[TransformComponent::class.java]?.apply {
                                    setPosition(nextPos)
                                    setQuaternion(EulerAngles(nextPitch, widget.rotYaw, 0f).toQuat())
                                }
                            }
                            val sceneRoot = holder.sceneRoot
                            coroutine.launch {
                                val stagePos = runCatching {
                                    sceneRoot?.convertPositionTo(nextPos, null)
                                }.getOrNull() ?: nextPos
                                val newUuid = if (widget.anchorUuid.isNotBlank()) {
                                    SpatialAnchorCoordinator.createOrReplaceAnchor(
                                        previousUuid = widget.anchorUuid,
                                        position = stagePos,
                                        rotation = EulerAngles(nextPitch, widget.rotYaw, 0f),
                                        label = "widget_${widget.id}_${widget.sourceKey}",
                                    )
                                } else ""
                                WorkbenchStore.updateSpatialWidgetPose(
                                    widgetId = widget.id,
                                    anchorUuid = newUuid,
                                    posX = nextPos.x,
                                    posY = nextPos.y,
                                    posZ = nextPos.z,
                                    rotYaw = widget.rotYaw,
                                    rotPitch = nextPitch,
                                    rotRoll = 0f,
                                )
                            }
                        },
                        onDelete = {
                            WorkbenchStore.deleteSpatialWidget(widget.id) { oldUuid ->
                                coroutine.launch { SpatialAnchorCoordinator.removeAnchorSafely(oldUuid) }
                            }
                        },
                    )
                }
            }
        },
        initial = { content, _ ->
            val sceneRoot = Entity()
            val rigRoot = Entity()
            rigRoot.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 1.24f, 0f))
            sceneRoot.addChild(rigRoot)
            content.addEntity(sceneRoot)

            holder.sceneRoot = sceneRoot
            holder.rigRoot = rigRoot
            DebateStageCoordinateRegistry.stageOriginEntity = sceneRoot

            // 1. Initialize True 3D Near-Chest Turntable, Extruded Plunger & Vinyl Crate Scene Graph
            holder.turntableRig.initScene(sceneRoot)
            holder.turntableRig.syncData(
                focusSymbol = focusSymbol,
                focusStockName = focusStockName,
                nearStage = nearStageForFocus,
                activeRun = activeRunForFocus,
            )

            // 2. Initialize 3D Magnetic Surface Landing Reticle (glowing frame + center beacon on target Wall/Table)
            val reticleRoot = Entity()
            val reticleMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setApplyToneMapping(false)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setBaseColor(Color4(0.23f, 0.58f, 0.98f, 1f))
                setOpacity(0.32f)
            }
            val reticlePlate = ModelEntity(MeshResource.createPlane(0.30f, 0.22f, 0.018f), reticleMat)
            reticlePlate.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0.003f))
            reticleRoot.addChild(reticlePlate)

            val centerDotMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setApplyToneMapping(false)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setBaseColor(Color4(0.65f, 0.88f, 1.0f, 1f))
                setOpacity(0.85f)
            }
            val centerDot = ModelEntity(MeshResource.createPlane(0.036f, 0.036f, 0.018f), centerDotMat)
            centerDot.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0.005f))
            reticleRoot.addChild(centerDot)

            holder.snapReticleRoot = reticleRoot
            holder.snapReticleOuterMat = reticleMat
            holder.snapReticleAttached = false

            // 3. On-demand translucent dark surround sphere (DETACHED by default -> 100% bright VST on entry)
            val domeMesh = MeshResource.createSphere(6.2f)
            val domeMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setCullingMode(MaterialCullingMode.FRONT)
                setDepthWrite(false)
                setApplyToneMapping(false)
                setBaseColor(Color4(0.012f, 0.014f, 0.020f, 1f))
                setOpacity(0f)
            }
            holder.darkDomeEntity = ModelEntity(domeMesh, domeMat)
            holder.darkDomeMat = domeMat
            holder.darkDomeAttached = false
            holder.smoothedDomeOpacity = 0f

            // 4. Spatial Re-Drag Handler for Already-Placed Widgets WITH Live Wall/Table Magnetic Snapping!
            holder.dragDispatcher = { hitEntity, pixels ->
                val wid = holder.findWidgetIdOwning(hitEntity)
                val targetEnt = if (wid != null) holder.widgetEntities[wid] else null
                targetEnt?.components?.get(TransformComponent::class.java)?.let { tf ->
                    targetEnt.components.remove(AnchorComponent::class.java)
                    val origin = content.convertPosition(
                        Vector3(0f, 0f, 0f),
                        ViewCoordinateSpace.Local,
                        content.localSpatialCoordinateSpace,
                    )
                    val end = content.convertPosition(
                        Vector3(pixels.x, pixels.y, pixels.z),
                        ViewCoordinateSpace.Local,
                        content.localSpatialCoordinateSpace,
                    )
                    val cur = tf.position
                    val rawX = (cur.x + (end.x - origin.x)).coerceIn(-3.6f, 3.6f)
                    val rawY = (cur.y + (end.y - origin.y)).coerceIn(0.25f, 2.85f)
                    val rawZ = (cur.z + (end.z - origin.z)).coerceIn(-3.8f, 3.6f)
                    val rawPos = Vector3(rawX, rawY, rawZ)
                    val eye = holder.lastEyeWorldPos
                    val rayDir = Vector3(rawPos.x - eye.x, rawPos.y - eye.y, rawPos.z - eye.z)
                    val rawDist = sqrt(rayDir.x * rayDir.x + rayDir.y * rayDir.y + rayDir.z * rayDir.z)
                        .coerceIn(0.45f, 3.6f)

                    val snap = snapManager.resolveMagneticPlacement(
                        sceneRoot = sceneRoot,
                        rayOriginScene = eye,
                        rayDirScene = rayDir,
                        eyePosScene = eye,
                        freeDistanceMeters = rawDist,
                    )
                    val hitDist = distanceVec(eye, snap.surfaceHitInScene)
                    val useSurfaceSnap = snap.kind != SurfaceSnapKind.FREE_AIR && abs(hitDist - rawDist) <= 0.36f

                    val finalPos: Vector3
                    val finalPitch: Float
                    val finalYaw: Float
                    val finalRoll: Float
                    if (useSurfaceSnap) {
                        finalPos = snap.widgetPosInScene
                        finalPitch = snap.rotPitchDeg
                        finalYaw = snap.rotYawDeg
                        finalRoll = snap.rotRollDeg
                        holder.lastExistingWidgetDragMs = System.currentTimeMillis()
                        positionSnapReticle(holder, sceneRoot, snap)
                    } else {
                        finalPos = rawPos
                        finalYaw = Math.toDegrees(atan2((eye.x - rawX).toDouble(), (eye.z - rawZ).toDouble())).toFloat()
                        finalPitch = 0f
                        finalRoll = 0f
                    }

                    tf.setPosition(finalPos)
                    tf.setQuaternion(EulerAngles(finalPitch, finalYaw, finalRoll).toQuat())
                    val existingUuid = WorkbenchStore.state.value.spatialWidgets.firstOrNull { it.id == wid }?.anchorUuid.orEmpty()
                    if (wid != null) {
                        WorkbenchStore.updateSpatialWidgetPose(
                            widgetId = wid,
                            anchorUuid = existingUuid,
                            posX = finalPos.x,
                            posY = finalPos.y,
                            posZ = finalPos.z,
                            rotYaw = finalYaw,
                            rotPitch = finalPitch,
                            rotRoll = finalRoll,
                        )
                    }
                }
            }

            // 5. Master 90Hz Scene Update Loop (3D Turntable + Tear-Off Surface Snap + Lights-Out Dimming)
            holder.updateSub?.cancel()
            holder.updateSub = content.subscribe(SceneEvents.Update::class.java) { ev ->
                val dt = ev.deltaTime.coerceIn(0.001f, 0.05f)
                val nowMs = System.currentTimeMillis()

                // A. Live HMD, Hand & Controller Snapshots
                val latestHmd = runCatching { hmdProvider?.latestData }.getOrNull()
                if (latestHmd != null && latestHmd.hmdPose.position != Vector3.ZERO) {
                    holder.hasValidHmdPose = true
                    holder.lastEyeWorldPos = sceneRoot.convertPositionFrom(latestHmd.hmdPose.position, null)
                    holder.lastEyeWorldRot = sceneRoot.convertRotationFrom(latestHmd.hmdPose.rotation, null)
                    val fwd = rotateQuatVec(holder.lastEyeWorldRot, 0f, 0f, -1f)
                    val hLen = hypot(fwd.x, fwd.z)
                    if (hLen > 1e-3f) {
                        holder.lastHmdYawDeg = Math.toDegrees(
                            atan2((-fwd.x / hLen).toDouble(), (-fwd.z / hLen).toDouble())
                        ).toFloat()
                    }
                }

                val latestHand = runCatching { handProvider?.latestData }.getOrNull()
                val latestCtrlPose = runCatching { controllerProvider?.latestData }.getOrNull()
                val ctrlAct = holder.latestControllerAction
                val rStickX = ctrlAct?.right?.thumbstickValue?.x ?: 0f
                val lStickX = ctrlAct?.left?.thumbstickValue?.x ?: 0f
                val stickX = if (abs(rStickX) >= abs(lStickX)) rStickX else lStickX

                // B. Tick True 3D Near-Chest Turntable, Extruded Plunger & Vinyl Crate at 90Hz
                holder.turntableRig.tickFrame(
                    dtRaw = dt,
                    nowMs = nowMs,
                    sceneRoot = sceneRoot,
                    hmdEyeScene = holder.lastEyeWorldPos,
                    hmdRotScene = holder.lastEyeWorldRot,
                    hasValidHmd = holder.hasValidHmdPose,
                    recenterNonce = holder.recenterNonce,
                    handData = latestHand,
                    controllerStickX = stickX,
                    isDebateRunning = holder.isDebateRunning,
                )

                // C. Active Long-Press Tear-Off Raycast & Magnetic Surface Snapping
                val draft = holder.activeTearOff
                if (draft != null) {
                    val (rayOrig, rayDir, isInputHeld) = resolveActivePlacementRay(
                        sceneRoot = sceneRoot,
                        eyePosScene = holder.lastEyeWorldPos,
                        eyeRotScene = holder.lastEyeWorldRot,
                        handData = latestHand,
                        ctrlData = latestCtrlPose,
                        ctrlAction = ctrlAct,
                    )
                    val snap = snapManager.resolveMagneticPlacement(
                        sceneRoot = sceneRoot,
                        rayOriginScene = rayOrig,
                        rayDirScene = rayDir,
                        eyePosScene = holder.lastEyeWorldPos,
                        freeDistanceMeters = 1.24f,
                    )
                    holder.latestTearOffSnap = snap
                    holder.reportSnapLabel(snap.semanticLabel)

                    holder.ghostWidgetEntity?.components?.get(TransformComponent::class.java)?.apply {
                        setPosition(snap.widgetPosInScene)
                        setQuaternion(EulerAngles(snap.rotPitchDeg, snap.rotYawDeg, snap.rotRollDeg).toQuat())
                        scaleVector = Vector3(0.74f, 0.74f, 0.74f)
                    }
                    positionSnapReticle(holder, sceneRoot, snap)

                    val elapsedMs = nowMs - draft.startedAtMs
                    if (isInputHeld) {
                        if (elapsedMs < 460L) {
                            holder.sawActiveHoldDuringTearOff = true
                        } else {
                            holder.sawTapPressAfterGrace = true
                        }
                    } else if (elapsedMs >= 170L) {
                        if (holder.sawActiveHoldDuringTearOff || holder.sawTapPressAfterGrace) {
                            holder.onCommitTearOffPlacement?.invoke(draft, snap)
                        }
                    }
                } else if (nowMs - holder.lastExistingWidgetDragMs > 200L && holder.snapReticleAttached) {
                    holder.snapReticleRoot?.let { sceneRoot.removeChild(it) }
                    holder.snapReticleAttached = false
                }

                // D. Smooth Lights-Out Environment Dimming Sphere
                val goalOpacity = if (holder.targetLightsOutDim) 0.80f else 0f
                val fadeSpeed = if (holder.targetLightsOutDim) 3.2f else 6.5f
                holder.smoothedDomeOpacity += (goalOpacity - holder.smoothedDomeOpacity) * (dt * fadeSpeed).coerceAtMost(1f)
                val domeEnt = holder.darkDomeEntity
                if (domeEnt != null) {
                    if (holder.smoothedDomeOpacity > 0.005f) {
                        if (!holder.darkDomeAttached) {
                            rigRoot.addChild(domeEnt)
                            holder.darkDomeAttached = true
                        }
                        rigRoot.components[TransformComponent::class.java]?.setPosition(holder.lastEyeWorldPos)
                        holder.darkDomeMat?.setOpacity(holder.smoothedDomeOpacity.coerceIn(0f, 0.84f))
                    } else if (holder.darkDomeAttached) {
                        rigRoot.removeChild(domeEnt)
                        holder.darkDomeAttached = false
                        holder.smoothedDomeOpacity = 0f
                    }
                }
            }
        },
        update = { _, attachments ->
            val sceneRoot = holder.sceneRoot ?: return@SpatialView
            val rigRoot = holder.rigRoot ?: return@SpatialView

            // 1. Track HMD pose for initial Mid-Ground Hub Panel anchoring
            val hmdPose = hmdData.hmdPose
            if (hmdPose.position != Vector3.ZERO) {
                val localEye = sceneRoot.convertPositionFrom(hmdPose.position, null)
                val q = sceneRoot.convertRotationFrom(hmdPose.rotation, null)
                val fwd = rotateQuatVec(q, 0f, 0f, -1f)
                val horizLen = hypot(fwd.x, fwd.z)
                val yawDeg = if (horizLen > 1e-3f) {
                    Math.toDegrees(atan2((-fwd.x / horizLen).toDouble(), (-fwd.z / horizLen).toDouble())).toFloat()
                } else 0f
                holder.hasValidHmdPose = true
                holder.lastEyeWorldPos = localEye
                holder.lastEyeWorldRot = q
                holder.lastHmdYawDeg = yawDeg
                if (!holder.rigAnchoredToHmd) {
                    rigRoot.components[TransformComponent::class.java]?.apply {
                        setPosition(localEye)
                        setQuaternion(EulerAngles(0f, yawDeg, 0f).toQuat())
                    }
                    holder.rigAnchoredToHmd = true
                }
            }

            // 2. Mount & Anchor Mid-Ground Full-Space Hub Panel (`1.38 m` forward, `+0.18 m` above eye horizon so chest-front 3D deck sits completely unobstructed below)
            if (holder.hubPanelEntity == null) {
                attachments.entity("debate-fullspace-hub")?.let { hubEnt ->
                    sceneRoot.addChild(hubEnt)
                    holder.hubPanelEntity = hubEnt
                }
            }
            val hubEnt = holder.hubPanelEntity
            if (hubEnt != null && !holder.hubAnchoredToHmd) {
                val eye = holder.lastEyeWorldPos
                val yawRad = Math.toRadians(holder.lastHmdYawDeg.toDouble())
                val fx = (-sin(yawRad)).toFloat()
                val fz = (-cos(yawRad)).toFloat()
                hubEnt.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(eye.x + fx * 1.38f, eye.y + 0.18f, eye.z + fz * 1.38f))
                    setQuaternion(EulerAngles(0f, holder.lastHmdYawDeg, 0f).toQuat())
                    scaleVector = Vector3(0.86f, 0.86f, 0.86f)
                }
                if (holder.hasValidHmdPose) {
                    holder.hubAnchoredToHmd = true
                }
            }

            // 3. Mount / Unmount In-Stage Editorial Report Dossier (`0.98 m` forward in front of Hub Panel)
            if (hasReportOpen) {
                val repEnt = holder.reportPanelEntity ?: attachments.entity("debate-stage-report")?.also {
                    sceneRoot.addChild(it)
                    holder.reportPanelEntity = it
                }
                val posKey = "${state.nearPopupMode}:${state.nearStage?.selectedPredictionId}"
                if (repEnt != null && holder.lastReportPositionedKey != posKey) {
                    holder.lastReportPositionedKey = posKey
                    val eye = holder.lastEyeWorldPos
                    val yawRad = Math.toRadians(holder.lastHmdYawDeg.toDouble())
                    val fx = (-sin(yawRad)).toFloat()
                    val fz = (-cos(yawRad)).toFloat()
                    repEnt.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(eye.x + fx * 0.98f, eye.y + 0.07f, eye.z + fz * 0.98f))
                        setQuaternion(EulerAngles(0f, holder.lastHmdYawDeg, 0f).toQuat())
                        scaleVector = Vector3(0.82f, 0.82f, 0.82f)
                    }
                }
            } else {
                holder.reportPanelEntity?.let { sceneRoot.removeChild(it) }
                holder.reportPanelEntity = null
                holder.lastReportPositionedKey = null
            }

            // 4. Mount / Unmount Live Tear-Off Ghost Widget Entity
            if (tearOffSession != null) {
                if (holder.ghostWidgetEntity == null) {
                    attachments.entity("tearoff-ghost-widget")?.let { gEnt ->
                        gEnt.components[TransformComponent::class.java]?.apply {
                            scaleVector = Vector3(0.74f, 0.74f, 0.74f)
                        }
                        sceneRoot.addChild(gEnt)
                        holder.ghostWidgetEntity = gEnt
                    }
                }
            } else {
                holder.ghostWidgetEntity?.let { sceneRoot.removeChild(it) }
                holder.ghostWidgetEntity = null
            }

            // 5. Manage Room-Anchored 45-Source Spatial Widgets in World Coordinates (`sceneRoot`)
            val activeWidgetIds = state.spatialWidgets.map { it.id }.toSet()
            val staleWidgetIds = holder.widgetEntities.keys.filter { it !in activeWidgetIds }
            staleWidgetIds.forEach { id ->
                holder.widgetEntities.remove(id)?.let { sceneRoot.removeChild(it) }
            }

            state.spatialWidgets.forEach { w ->
                val panelKey = "spatial-widget-${w.id}"
                if (holder.widgetEntities[w.id] == null) {
                    attachments.entity(panelKey)?.let { wEnt ->
                        val hwAnchor = if (w.anchorUuid.isNotBlank()) loadedAnchors[w.anchorUuid] else null
                        if (hwAnchor != null) {
                            try {
                                wEnt.components[AnchorComponent::class.java] = AnchorComponent(
                                    anchorTarget = AnchorTarget.createWorldAnchorTarget(hwAnchor.anchorUUID),
                                )
                            } catch (_: Throwable) {
                                wEnt.components[TransformComponent::class.java]?.setPosition(Vector3(w.posX, w.posY, w.posZ))
                            }
                        } else {
                            wEnt.components[TransformComponent::class.java]?.setPosition(Vector3(w.posX, w.posY, w.posZ))
                        }
                        wEnt.components[TransformComponent::class.java]?.apply {
                            setQuaternion(EulerAngles(w.rotPitch, w.rotYaw, w.rotRoll).toQuat())
                            val sc = w.scale.takeIf { it in 0.4f..1.4f } ?: 0.74f
                            scaleVector = Vector3(sc, sc, sc)
                        }
                        wEnt.components.set(
                            CollisionComponent(
                                collisionShape = listOf(ShapeResource.createBox(Vector3(0.42f, 0.32f, 0.05f))),
                                physicsMaterial = PhysicsMaterialResource(),
                            )
                        )
                        wEnt.components.set(InteractableComponent())
                        wEnt.components.set(HoverEffectComponent())
                        sceneRoot.addChild(wEnt)
                        holder.widgetEntities[w.id] = wEnt
                    }
                }
            }
        },
    )
}

private fun positionSnapReticle(
    holder: DebateStageSceneHolder,
    sceneRoot: Entity,
    snap: SurfaceSnapResult,
) {
    val ret = holder.snapReticleRoot ?: return
    if (!holder.snapReticleAttached) {
        sceneRoot.addChild(ret)
        holder.snapReticleAttached = true
    }
    val tint = when (snap.kind) {
        SurfaceSnapKind.WALL -> Color4(0.20f, 0.78f, 0.98f, 1f)
        SurfaceSnapKind.TABLE_STAND,
        SurfaceSnapKind.TABLE_FLAT -> Color4(0.22f, 0.88f, 0.62f, 1f)
        SurfaceSnapKind.SURFACE_MESH -> Color4(0.45f, 0.68f, 1.0f, 1f)
        SurfaceSnapKind.FREE_AIR -> Color4(0.55f, 0.62f, 0.78f, 1f)
    }
    holder.snapReticleOuterMat?.setBaseColor(tint)
    holder.snapReticleOuterMat?.setOpacity(if (snap.kind == SurfaceSnapKind.FREE_AIR) 0.16f else 0.36f)

    val retPitch = when (snap.kind) {
        SurfaceSnapKind.TABLE_STAND,
        SurfaceSnapKind.TABLE_FLAT -> -90f
        else -> snap.rotPitchDeg
    }
    ret.components[TransformComponent::class.java]?.apply {
        setPosition(
            Vector3(
                snap.surfaceHitInScene.x + snap.surfaceNormalInScene.x * 0.004f,
                snap.surfaceHitInScene.y + snap.surfaceNormalInScene.y * 0.004f,
                snap.surfaceHitInScene.z + snap.surfaceNormalInScene.z * 0.004f,
            )
        )
        setQuaternion(EulerAngles(retPitch, snap.rotYawDeg, 0f).toQuat())
    }
}

/**
 * Resolves the active 3D placement ray (`originScene`, `dirScene`) and whether pinch/trigger is currently held:
 * - Priority 1: Active 6DoF Controller Ray (trigger/grip pressed, or valid controller pose when hands are absent)
 * - Priority 2: Active Bare-Hand Aim Ray (`HandAim.aimPose`) or Ergonomic Shoulder-through-Pinch Ray
 * - Priority 3: HMD Head Gaze Fallback
 */
private fun resolveActivePlacementRay(
    sceneRoot: Entity,
    eyePosScene: Vector3,
    eyeRotScene: Quat,
    handData: com.pico.spatial.tracking.hand.HandTrackingData?,
    ctrlData: com.pico.spatial.tracking.controller.ControllerTrackingData?,
    ctrlAction: ControllerActionData?,
): Triple<Vector3, Vector3, Boolean> {
    val rightCtrlTrig = ctrlAction?.right?.let { it.triggerPressed || it.triggerValue > 0.22f || it.gripPressed } == true
    val leftCtrlTrig = ctrlAction?.left?.let { it.triggerPressed || it.triggerValue > 0.22f || it.gripPressed } == true

    val rightPose = ctrlData?.right
    val leftPose = ctrlData?.left

    // 1. Triggered Controller Ray
    if (rightCtrlTrig && rightPose != null && rightPose.position != Vector3.ZERO) {
        val orig = sceneRoot.convertPositionFrom(rightPose.position, null)
        val rot = sceneRoot.convertRotationFrom(rightPose.rotation, null)
        return Triple(orig, rotateQuatVec(rot, 0f, 0f, -1f), true)
    }
    if (leftCtrlTrig && leftPose != null && leftPose.position != Vector3.ZERO) {
        val orig = sceneRoot.convertPositionFrom(leftPose.position, null)
        val rot = sceneRoot.convertRotationFrom(leftPose.rotation, null)
        return Triple(orig, rotateQuatVec(rot, 0f, 0f, -1f), true)
    }

    // 2. Bare-Hand Pinch / Aim Ray
    if (handData != null) {
        val rPinchObj = handData.rightPinch
        val lPinchObj = handData.leftPinch
        val rPinch = if (rPinchObj != null && rPinchObj.isReady) rPinchObj.pinchValue else 0f
        val lPinch = if (lPinchObj != null && lPinchObj.isReady) lPinchObj.pinchValue else 0f
        val rHandPose = handData.right
        val lHandPose = handData.left
        val rValid = rHandPose?.get(HandJoint.Index.INDEX_TIP)?.position?.let { it != Vector3.ZERO } == true
        val lValid = lHandPose?.get(HandJoint.Index.INDEX_TIP)?.position?.let { it != Vector3.ZERO } == true

        if (rValid || lValid) {
            val useRight = (rValid && rPinch >= lPinch) || !lValid
            val pose = if (useRight) rHandPose else lHandPose
            val aim = if (useRight) handData.rightAim else handData.leftAim
            val sysPinch = if (useRight) rPinch else lPinch

            val idxStage = pose?.get(HandJoint.Index.INDEX_TIP)?.position ?: Vector3.ZERO
            val thmStage = pose?.get(HandJoint.Index.THUMB_TIP)?.position ?: Vector3.ZERO
            val geomHeld = if (idxStage != Vector3.ZERO && thmStage != Vector3.ZERO) {
                distanceVec(idxStage, thmStage) < 0.045f
            } else false
            val isHeld = sysPinch > 0.42f || geomHeld

            if (aim != null && aim.isReady && aim.aimPose.position != Vector3.ZERO) {
                val orig = sceneRoot.convertPositionFrom(aim.aimPose.position, null)
                val rot = sceneRoot.convertRotationFrom(aim.aimPose.rotation, null)
                return Triple(orig, rotateQuatVec(rot, 0f, 0f, -1f), isHeld)
            } else if (idxStage != Vector3.ZERO) {
                val tipScene = sceneRoot.convertPositionFrom(idxStage, null)
                val sideOffset = if (useRight) 0.12f else -0.12f
                val shoulderScene = Vector3(eyePosScene.x + sideOffset, eyePosScene.y - 0.14f, eyePosScene.z)
                val dir = Vector3(
                    tipScene.x - shoulderScene.x,
                    tipScene.y - shoulderScene.y,
                    tipScene.z - shoulderScene.z,
                )
                return Triple(shoulderScene, dir, isHeld)
            }
        }
    }

    // 3. Non-triggered Controller Pose Fallback (if user holds controllers without bare hands)
    if (rightPose != null && rightPose.position != Vector3.ZERO) {
        val orig = sceneRoot.convertPositionFrom(rightPose.position, null)
        val rot = sceneRoot.convertRotationFrom(rightPose.rotation, null)
        return Triple(orig, rotateQuatVec(rot, 0f, 0f, -1f), false)
    }
    if (leftPose != null && leftPose.position != Vector3.ZERO) {
        val orig = sceneRoot.convertPositionFrom(leftPose.position, null)
        val rot = sceneRoot.convertRotationFrom(leftPose.rotation, null)
        return Triple(orig, rotateQuatVec(rot, 0f, 0f, -1f), false)
    }

    // 4. HMD Gaze Fallback
    return Triple(eyePosScene, rotateQuatVec(eyeRotScene, 0f, 0f, -1f), false)
}

private fun distanceVec(a: Vector3, b: Vector3): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    val dz = a.z - b.z
    return sqrt(dx * dx + dy * dy + dz * dz)
}

private fun rotateQuatVec(q: Quat, vx: Float, vy: Float, vz: Float): Vector3 {
    val tx = 2f * (q.y * vz - q.z * vy)
    val ty = 2f * (q.z * vx - q.x * vz)
    val tz = 2f * (q.x * vy - q.y * vx)
    return Vector3(
        vx + q.w * tx + (q.y * tz - q.z * ty),
        vy + q.w * ty + (q.z * tx - q.x * tz),
        vz + q.w * tz + (q.x * ty - q.y * tx),
    )
}
