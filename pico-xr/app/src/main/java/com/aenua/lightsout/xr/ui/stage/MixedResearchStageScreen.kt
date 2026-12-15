package com.aenua.lightsout.xr.ui.stage

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aenua.lightsout.xr.CONTAINER_DEBATE_REPORT
import com.aenua.lightsout.xr.CONTAINER_WIDGET_CATALOG
import com.aenua.lightsout.xr.STAGE_MIXED_RESEARCH
import com.aenua.lightsout.xr.TAG_DEBATE_REPORT
import com.aenua.lightsout.xr.TAG_WIDGET_CATALOG
import com.aenua.lightsout.xr.anchor.SpatialAnchorCoordinator
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.ui.components.IconSquareBtn
import com.aenua.lightsout.xr.ui.components.PillVariant
import com.aenua.lightsout.xr.ui.components.SleekPillButton
import com.aenua.lightsout.xr.ui.components.SpatialDarkTopTabBar
import com.aenua.lightsout.xr.ui.components.SpatialTopTab
import com.aenua.lightsout.xr.ui.widgets.SpatialAnchoredWidgetPanel
import com.aenua.lightsout.xr.ui.widgets.StageWidgetPickerPanel
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.world.WorldAnchor
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.content.AttachmentPanelStyle
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Near-Ground Direct-Hand-Touch Prediction Workbench (`DebateWorkbenchWindow`, `920×320×320 dp`, `Form.Volumetric` + `Tilted`):
 * - Contains the 1:1 Desktop Prediction Card Deck:
 *   1) Leftmost `"+"` Launch Playing Card (`.pred-launch-card`) supporting direct index-finger Poke / Pinch with 3D Z press
 *      bounce, 90° hover rotation, and continuous `spinSlow` + `haloPulse` while running.
 *   2) Live Rising Liquid-Fill Playing Card (`.pred-running-card`) with `cardPopIn`, animated rising water level, glowing
 *      crest line, diagonal `liquidShimmer`, `pingPulse` radar dot, and live `已用时 MM:SS` stopwatch.
 *   3) Completed Prediction Result Playing Cards (`.pred-history-card`) with verdict banner, expected range, S/R levels,
 *      and `快检 / 重推 / 复盘` action buttons.
 * - Touching any completed prediction card opens `DebateReportWindow` right in the near-ground above the workbench!
 */
@Composable
fun DebateWorkbenchWindowScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val activity = LocalContext.current as? ComponentActivity

    DisposableEffect(activity) {
        WorkbenchStore.setWorkbenchOpen(true)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY && activity?.isChangingConfigurations != true) {
                WorkbenchStore.setWorkbenchOpen(false)
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    NearGroundPredictionWorkbenchDeck(
        focusSymbol = state.focusSymbol,
        focusStockName = state.nearStage?.takeIf { it.symbol == state.focusSymbol }?.stockName
            ?: state.watchlist.firstOrNull { it.symbol == state.focusSymbol }?.name
            ?: state.focusSymbol,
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
            navigator.openWindowContainer(CONTAINER_DEBATE_REPORT, tag = TAG_DEBATE_REPORT)
        },
        onOpenLiveRunPopup = { runId ->
            WorkbenchStore.openNearLiveRunPopup(runId = runId)
            navigator.openWindowContainer(CONTAINER_DEBATE_REPORT, tag = TAG_DEBATE_REPORT)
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
        onOpenWidgetPicker = {
            WorkbenchStore.setWidgetCatalogWindowOpen(true)
            navigator.openWindowContainer(CONTAINER_WIDGET_CATALOG, tag = TAG_WIDGET_CATALOG)
        },
        onCloseWorkbench = {
            WorkbenchStore.setExpandedNearCardExplicit(null)
            WorkbenchStore.setWorkbenchOpen(false)
            navigator.closeWindowContainer(CONTAINER_DEBATE_REPORT, tag = TAG_DEBATE_REPORT)
            navigator.closeWindowContainer()
        },
    )
}

/**
 * Near-Ground Prediction Report & Live Log Popup (`DebateReportWindow`, `960×620×320 dp`, `Form.Volumetric` + `Tilted`):
 * - Opens right in the near-ground above `DebateWorkbenchWindow` when the user touches a completed prediction card
 *   (or touches a running/failed card to inspect live agent logs).
 * - Displays the full desktop `#prediction-report-view` editorial research dossier (裁判终审 / 多方立论 / 空方风险 / T+1 纪律与快检 / 周末开卷复盘).
 */
@Composable
fun DebateReportWindowScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val activity = LocalContext.current as? ComponentActivity

    DisposableEffect(activity) {
        if (state.nearStage == null) {
            WorkbenchStore.refreshNearStageCards()
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY && activity?.isChangingConfigurations != true) {
                WorkbenchStore.setExpandedNearCardExplicit(null)
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
        }
    }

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
                navigator.closeWindowContainer()
            },
        )
    } else {
        NearGroundExpandedDetailPanel(
            nearStage = state.nearStage,
            expandedCardKey = state.expandedCardKey?.takeIf { it != "LIVE_LOG" } ?: "VERDICT",
            busyLabel = state.busyActionLabel,
            onSelectCardKey = { key -> WorkbenchStore.setExpandedNearCardExplicit(key) },
            onSelectVersion = { pid -> WorkbenchStore.selectPredictionVersion(pid) },
            onRunMidweekCheck = { WorkbenchStore.runMidweekPatrol() },
            onRunWeekendReview = { WorkbenchStore.runWeekendReview() },
            onClose = {
                WorkbenchStore.setExpandedNearCardExplicit(null)
                navigator.closeWindowContainer()
            },
        )
    }
}

/**
 * First-Class Planar WindowContainer (`WidgetCatalogWindow`, `780×620 dp`):
 * - Opens in foreground focus (`Placement.none()`), freely 6DoF-draggable, zero occlusion.
 * - Anchoring any of the 45 data sources automatically activates `MixedResearchStage` (`StageStyle.Mixed`)
 *   and spawns the 3D `WorldAnchor`-persisted widget in un-occluded room space around the cockpit.
 */
@Composable
fun WidgetCatalogWindowScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val coroutine = rememberCoroutineScope()
    val activity = LocalContext.current as? ComponentActivity

    DisposableEffect(activity) {
        WorkbenchStore.setWidgetCatalogWindowOpen(true)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY && activity?.isChangingConfigurations != true) {
                WorkbenchStore.setWidgetCatalogWindowOpen(false)
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    StageWidgetPickerPanel(
        catalog = state.widgetCatalog,
        focusSymbol = state.focusSymbol,
        watchlist = state.watchlist,
        activeCount = state.spatialWidgets.size,
        onCreateWidget = { sourceKey, bindMode, pinnedSym ->
            val slot = state.spatialWidgets.size
            // Spawn above or flanking the 3-screen cockpit so widgets are immediately visible without occlusion
            val spawnPos = when (slot % 4) {
                0 -> Vector3(-0.62f, 1.78f, -1.42f)
                1 -> Vector3(0.62f, 1.78f, -1.42f)
                2 -> Vector3(-1.18f, 1.32f, -1.28f)
                else -> Vector3(1.18f, 1.32f, -1.28f)
            }
            coroutine.launch {
                if (!state.mixedStageActive) {
                    val res = navigator.openStage(STAGE_MIXED_RESEARCH, style = StageStyle.Mixed)
                    if (res is OpenStageResult.Allowed) {
                        WorkbenchStore.setMixedStageActive(true)
                    }
                }
                val uuid = SpatialAnchorCoordinator.createOrReplaceAnchor(
                    previousUuid = "",
                    position = spawnPos,
                    label = "widget_$sourceKey",
                )
                WorkbenchStore.createSpatialWidget(
                    sourceKey = sourceKey,
                    bindMode = bindMode,
                    pinnedSymbol = pinnedSym,
                    posX = spawnPos.x,
                    posY = spawnPos.y,
                    posZ = spawnPos.z,
                    anchorUuid = uuid,
                )
                WorkbenchStore.setWidgetCatalogWindowOpen(false)
                navigator.closeWindowContainer()
            }
        },
        onClose = {
            WorkbenchStore.setWidgetCatalogWindowOpen(false)
            navigator.closeWindowContainer()
        },
    )
}

private class StageSceneHolder {
    var root: Entity? = null
    var consoleRig: Entity? = null
    var topBarEntity: Entity? = null
    var drawerEntity: Entity? = null
    var consoleAnchoredToHmd: Boolean = false
    var lastRecenterNonce: Int = -1
    var lastEyeWorldPos: Vector3 = Vector3(0f, 1.25f, 0f)
    var lastEyeYawDeg: Float = 0f

    val widgetEntities = HashMap<Int, Entity>()
    var dragDispatcher: ((Entity?, Offset3D) -> Unit)? = null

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
        dragDispatcher = null
        widgetEntities.clear()
        topBarEntity = null
        drawerEntity = null
        consoleRig = null
        root?.destroy(true)
        root = null
    }
}

/**
 * Tab 3 (`空间组件`) — Normal Real-World VST Spatial Scene (`StageStyle.Mixed`, `Brightness.Automatic`):
 * - Preserves 100% normal bright real-room Video Seethrough (VST).
 * - Displays the unified floating dark Top Tab Bar (`[ 自选 | 推演 | ● 空间组件 ]`) + collapsible Multi-Stock 45-Source Card Shelf.
 * - Allows picking ANY stock's 45 mini-cards (`歌尔股份`, `视涯科技`, `奕瑞科技`, `小鸟科技`, `天鹅股份`, `笔克远东`, etc.),
 *   freely dragging them anywhere in 3D space, and fixing/anchoring them in the room (`WorldAnchor` + SQLite pose).
 */
@Composable
fun MixedResearchStageScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val coroutine = rememberCoroutineScope()
    val holder = remember { StageSceneHolder() }
    var loadedAnchors by remember { mutableStateOf<Map<String, WorldAnchor>>(emptyMap()) }

    val hmdProvider = remember { runCatching { HMDTrackingProvider() }.getOrNull() }
    val hmdData by if (hmdProvider != null) {
        hmdProvider.dataFlow.collectAsState(
            initial = HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L)
        )
    } else {
        remember { mutableStateOf(HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L)) }
    }

    DisposableEffect(Unit) {
        runCatching { hmdProvider?.start() }
        val job = coroutine.launch {
            loadedAnchors = SpatialAnchorCoordinator.loadAllSavedAnchors()
        }
        val sub = SpatialAnchorCoordinator.subscribeUpdates {
            coroutine.launch {
                loadedAnchors = SpatialAnchorCoordinator.loadAllSavedAnchors()
            }
        }
        onDispose {
            runCatching { hmdProvider?.stop() }
            job.cancel()
            sub?.cancel()
            holder.destroyAll()
            WorkbenchStore.onStageDisposedExternally(SpatialTopTab.WIDGETS, navigator)
        }
    }

    fun computeComfortableSpawnPose(slotIndex: Int): Pair<Vector3, Float> {
        val eye = holder.lastEyeWorldPos
        val baseYawRad = Math.toRadians(holder.lastEyeYawDeg.toDouble()).toFloat()
        val fwdX = -sin(baseYawRad)
        val fwdZ = -cos(baseYawRad)
        val rightX = cos(baseYawRad)
        val rightZ = -sin(baseYawRad)

        // Fan spawned mini-cards around the sides & upper band of the picker so each card is immediately visible & reachable
        val (latOffset, vertOffset, dist) = when (slotIndex % 6) {
            0 -> Triple(-0.46f, 0.04f, 0.72f)
            1 -> Triple(0.46f, 0.04f, 0.72f)
            2 -> Triple(-0.48f, -0.22f, 0.70f)
            3 -> Triple(0.48f, -0.22f, 0.70f)
            4 -> Triple(-0.24f, 0.24f, 0.78f)
            else -> Triple(0.24f, 0.24f, 0.78f)
        }
        val px = eye.x + fwdX * dist + rightX * latOffset
        val py = (eye.y + vertOffset).coerceIn(0.45f, 2.45f)
        val pz = eye.z + fwdZ * dist + rightZ * latOffset
        val faceYaw = Math.toDegrees(atan2((eye.x - px).toDouble(), (eye.z - pz).toDouble())).toFloat()
        return Vector3(px, py, pz) to faceYaw
    }

    val topBarPanelSize = panelSize(780.dp, 64.dp)
    val drawerPanelSize = panelSize(820.dp, 560.dp)
    val widgetPanelSize = panelSize(390.dp, 295.dp)
    val framelessPanelStyle = remember { AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 18.dp) }

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(context, holder) {
                detectSpatialDragGesture(
                    context,
                    targetedToEntity = TargetEntity.any { holder.findWidgetIdOwning(it) != null },
                ) { event ->
                    holder.dragDispatcher?.invoke(event.targetEntity, event.dragAmount)
                }
            },
        attachments = {
            // 1. Unified Floating Dark Top Tab Bar (`[ 自选 | 推演 | ● 空间组件 ]` + Drawer Toggle + Recenter)
            AttachmentPanel(
                id = "widgets-top-bar",
                style = AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 32.dp),
                size = topBarPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SpatialDarkTopTabBar(
                        activeTab = SpatialTopTab.WIDGETS,
                        isDebateRunning = state.activeDebateRun?.status == "RUNNING",
                        anchoredWidgetCount = state.spatialWidgets.size,
                        onSelectTab = { tab ->
                            when (tab) {
                                SpatialTopTab.WATCHLIST -> WorkbenchStore.switchToWatchlistTab(navigator)
                                SpatialTopTab.DEBATE -> WorkbenchStore.switchToDebateImmersiveTab(navigator)
                                SpatialTopTab.WIDGETS -> WorkbenchStore.setWidgetDrawerVisible(!state.widgetDrawerVisible)
                            }
                        },
                    ) {
                        SleekPillButton(
                            label = if (state.widgetDrawerVisible) "收起卡片库" else "＋ 添加45源小卡片",
                            small = true,
                            capsule = true,
                            variant = if (state.widgetDrawerVisible) PillVariant.Dark else PillVariant.Primary,
                            onClick = { WorkbenchStore.setWidgetDrawerVisible(!state.widgetDrawerVisible) },
                        )
                        IconSquareBtn(
                            glyph = "⌖",
                            size = 28.dp,
                            onClick = { WorkbenchStore.requestRecenterNearTray() },
                        )
                    }
                }
            }

            // 2. Collapsible Multi-Stock 45-Source Card Library Panel
            if (state.widgetDrawerVisible) {
                AttachmentPanel(
                    id = "widgets-catalog-drawer",
                    style = AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 20.dp),
                    size = drawerPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    Box(modifier = Modifier.size(width = 820.dp, height = 560.dp)) {
                        StageWidgetPickerPanel(
                            catalog = state.widgetCatalog,
                            focusSymbol = state.focusSymbol,
                            watchlist = state.watchlist,
                            activeCount = state.spatialWidgets.size,
                            onCreateWidget = { sourceKey, bindMode, pinnedSym ->
                                val (spawnPos, spawnYaw) = computeComfortableSpawnPose(state.spatialWidgets.size)
                                coroutine.launch {
                                    val uuid = SpatialAnchorCoordinator.createOrReplaceAnchor(
                                        previousUuid = "",
                                        position = spawnPos,
                                        label = "widget_${sourceKey}_${pinnedSym.ifBlank { "focus" }}",
                                    )
                                    WorkbenchStore.createSpatialWidget(
                                        sourceKey = sourceKey,
                                        bindMode = bindMode,
                                        pinnedSymbol = pinnedSym,
                                        posX = spawnPos.x,
                                        posY = spawnPos.y,
                                        posZ = spawnPos.z,
                                        rotYaw = spawnYaw,
                                        anchorUuid = uuid,
                                    )
                                }
                            },
                            onClose = { WorkbenchStore.setWidgetDrawerVisible(false) },
                        )
                    }
                }
            }

            // 3. Draggable & Room-Fixed 45-Source Mini-Cards across Multiple Stocks
            state.spatialWidgets.forEach { widget ->
                AttachmentPanel(
                    id = "spatial-widget-${widget.id}",
                    style = framelessPanelStyle,
                    size = widgetPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    SpatialAnchoredWidgetPanel(
                        widget = widget,
                        onNudgePosition = { dx, dy, dz ->
                            val nx = widget.posX + dx
                            val ny = (widget.posY + dy).coerceIn(0.30f, 2.75f)
                            val nz = widget.posZ + dz
                            val eye = holder.lastEyeWorldPos
                            val yaw = Math.toDegrees(atan2((eye.x - nx).toDouble(), (eye.z - nz).toDouble())).toFloat()
                            holder.widgetEntities[widget.id]
                                ?.components
                                ?.get(TransformComponent::class.java)
                                ?.apply {
                                    setPosition(Vector3(nx, ny, nz))
                                    setQuaternion(EulerAngles(0f, yaw, 0f).toQuat())
                                }
                            WorkbenchStore.updateSpatialWidgetPose(
                                widgetId = widget.id,
                                anchorUuid = widget.anchorUuid,
                                posX = nx,
                                posY = ny,
                                posZ = nz,
                                rotYaw = yaw,
                            )
                        },
                        onPinAnchor = {
                            val entPos = holder.widgetEntities[widget.id]
                                ?.components
                                ?.get(TransformComponent::class.java)
                                ?.position
                                ?: Vector3(widget.posX, widget.posY, widget.posZ)
                            val eye = holder.lastEyeWorldPos
                            val yaw = Math.toDegrees(atan2((eye.x - entPos.x).toDouble(), (eye.z - entPos.z).toDouble())).toFloat()
                            coroutine.launch {
                                val newUuid = SpatialAnchorCoordinator.createOrReplaceAnchor(
                                    previousUuid = widget.anchorUuid,
                                    position = entPos,
                                    label = "widget_${widget.id}_${widget.sourceKey}",
                                )
                                WorkbenchStore.updateSpatialWidgetPose(
                                    widgetId = widget.id,
                                    anchorUuid = newUuid,
                                    posX = entPos.x,
                                    posY = entPos.y,
                                    posZ = entPos.z,
                                    rotYaw = yaw,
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
            val root = Entity()
            val consoleRig = Entity()
            consoleRig.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 1.24f, 0f))
            root.addChild(consoleRig)
            holder.root = root
            holder.consoleRig = consoleRig
            content.addEntity(root)

            // Free 3D Spatial Drag Handler in normal VST room coordinates (auto-facing user HMD yaw!)
            holder.dragDispatcher = { hitEntity, pixels ->
                val wid = holder.findWidgetIdOwning(hitEntity)
                val targetEnt = if (wid != null) holder.widgetEntities[wid] else null
                targetEnt?.components?.get(TransformComponent::class.java)?.let { tf ->
                    // Detach fixed WorldAnchor while actively dragging so TransformComponent moves freely in 3D space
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
                    val nx = (cur.x + (end.x - origin.x)).coerceIn(-3.5f, 3.5f)
                    val ny = (cur.y + (end.y - origin.y)).coerceIn(0.25f, 2.85f)
                    val nz = (cur.z + (end.z - origin.z)).coerceIn(-3.5f, 3.5f)
                    val eye = holder.lastEyeWorldPos
                    val faceYaw = Math.toDegrees(atan2((eye.x - nx).toDouble(), (eye.z - nz).toDouble())).toFloat()
                    tf.setPosition(Vector3(nx, ny, nz))
                    tf.setQuaternion(EulerAngles(0f, faceYaw, 0f).toQuat())
                    val existingUuid = state.spatialWidgets.firstOrNull { it.id == wid }?.anchorUuid.orEmpty()
                    if (wid != null) {
                        WorkbenchStore.updateSpatialWidgetPose(
                            widgetId = wid,
                            anchorUuid = existingUuid,
                            posX = nx,
                            posY = ny,
                            posZ = nz,
                            rotYaw = faceYaw,
                        )
                    }
                }
            }
        },
        update = { _, attachments ->
            val root = holder.root ?: return@SpatialView
            val consoleRig = holder.consoleRig ?: return@SpatialView

            // Track live HMD world position (for facing dragged cards toward user) and anchor consoleRig on entry / ⌖ recenter
            val hmdPose = hmdData.hmdPose
            if (hmdPose.position != Vector3.ZERO) {
                val localEye = root.convertPositionFrom(hmdPose.position, null)
                val q = root.convertRotationFrom(hmdPose.rotation, null)
                val fx = -2f * (q.x * q.z + q.w * q.y)
                val fz = -(1f - 2f * (q.x * q.x + q.y * q.y))
                val horizLen = sqrt(fx * fx + fz * fz)
                val yawDeg = if (horizLen > 1e-3f) {
                    Math.toDegrees(atan2((-fx / horizLen).toDouble(), (-fz / horizLen).toDouble())).toFloat()
                } else {
                    0f
                }
                holder.lastEyeWorldPos = localEye
                holder.lastEyeYawDeg = yawDeg

                val recenterRequested = holder.lastRecenterNonce != state.cardTrayRecenterNonce
                if (!holder.consoleAnchoredToHmd || recenterRequested) {
                    consoleRig.components[TransformComponent::class.java]?.apply {
                        setPosition(localEye)
                        setQuaternion(EulerAngles(0f, yawDeg, 0f).toQuat())
                    }
                    holder.consoleAnchoredToHmd = true
                    holder.lastRecenterNonce = state.cardTrayRecenterNonce
                }
            }

            // Attach Floating Dark Top Tab Bar inside normal VST stage
            if (holder.topBarEntity == null) {
                attachments.entity("widgets-top-bar")?.let { barEnt ->
                    barEnt.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0f, 0.24f, -0.70f))
                        setQuaternion(EulerAngles(8f, 0f, 0f).toQuat())
                        scaleVector = Vector3(0.68f, 0.68f, 0.68f)
                    }
                    barEnt.components.set(
                        CollisionComponent(
                            collisionShape = listOf(ShapeResource.createBox(Vector3(0.80f, 0.08f, 0.04f))),
                            physicsMaterial = PhysicsMaterialResource(),
                        )
                    )
                    barEnt.components.set(InteractableComponent())
                    barEnt.components.set(HoverEffectComponent())
                    consoleRig.addChild(barEnt)
                    holder.topBarEntity = barEnt
                }
            }

            // Attach / Detach Collapsible Multi-Stock 45-Source Card Drawer
            if (state.widgetDrawerVisible) {
                if (holder.drawerEntity == null) {
                    attachments.entity("widgets-catalog-drawer")?.let { drwEnt ->
                        drwEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(0f, -0.05f, -0.76f))
                            setQuaternion(EulerAngles(-3f, 0f, 0f).toQuat())
                            scaleVector = Vector3(0.68f, 0.68f, 0.68f)
                        }
                        drwEnt.components.set(
                            CollisionComponent(
                                collisionShape = listOf(ShapeResource.createBox(Vector3(0.84f, 0.58f, 0.04f))),
                                physicsMaterial = PhysicsMaterialResource(),
                            )
                        )
                        drwEnt.components.set(InteractableComponent())
                        drwEnt.components.set(HoverEffectComponent())
                        consoleRig.addChild(drwEnt)
                        holder.drawerEntity = drwEnt
                    }
                }
            } else {
                holder.drawerEntity?.let {
                    consoleRig.removeChild(it)
                    holder.drawerEntity = null
                }
            }

            // Manage Room-Anchored 45-Source Mini-Card Entities in World Coordinates (`root`)
            val activeIds = state.spatialWidgets.map { it.id }.toSet()
            val staleIds = holder.widgetEntities.keys.filter { it !in activeIds }
            staleIds.forEach { id ->
                holder.widgetEntities.remove(id)?.let { root.removeChild(it) }
            }

            state.spatialWidgets.forEach { w ->
                val panelKey = "spatial-widget-${w.id}"
                val existing = holder.widgetEntities[w.id]
                if (existing == null) {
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
                            setQuaternion(EulerAngles(0f, w.rotYaw, 0f).toQuat())
                            scaleVector = Vector3(0.76f, 0.76f, 0.76f)
                        }
                        wEnt.components.set(
                            CollisionComponent(
                                collisionShape = listOf(ShapeResource.createBox(Vector3(0.42f, 0.32f, 0.05f))),
                                physicsMaterial = PhysicsMaterialResource(),
                            )
                        )
                        wEnt.components.set(InteractableComponent())
                        wEnt.components.set(HoverEffectComponent())
                        root.addChild(wEnt)
                        holder.widgetEntities[w.id] = wEnt
                    }
                }
            }
        },
    )
}
