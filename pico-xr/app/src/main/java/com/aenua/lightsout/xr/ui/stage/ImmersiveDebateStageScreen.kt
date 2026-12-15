package com.aenua.lightsout.xr.ui.stage

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aenua.lightsout.xr.anchor.SpatialAnchorCoordinator
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.ui.components.SpatialTopTab
import com.aenua.lightsout.xr.ui.widgets.SpatialAnchoredWidgetPanel
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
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
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.sqrt

private class DebateStageSceneHolder {
    var sceneRoot: Entity? = null
    var rigRoot: Entity? = null

    // On-demand smooth environment dimming dome (ONLY attached when a completed debate triggers 关灯预警/关灯吃面)
    var darkDomeEntity: Entity? = null
    var darkDomeMat: UnlitMaterial? = null
    var darkDomeAttached: Boolean = false
    var targetLightsOutDim: Boolean = false
    var smoothedDomeOpacity: Float = 0f

    // 45-Source Spatial Anchored Widgets in world coordinates (`sceneRoot`)
    val widgetEntities = HashMap<Int, Entity>()
    var dragDispatcher: ((Entity?, Offset3D) -> Unit)? = null

    var updateSub: Cancellable? = null
    var rigAnchoredToHmd: Boolean = false
    var lastEyeWorldPos: Vector3 = Vector3(0f, 1.24f, 0f)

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
        widgetEntities.clear()
        darkDomeAttached = false
        darkDomeEntity = null
        darkDomeMat = null
        sceneRoot?.destroy(true)
        sceneRoot = null
        rigRoot = null
    }
}

/**
 * Companion `StageStyle.Mixed` Stage for `推演` (`STAGE_IMMERSIVE_DEBATE`):
 * - Because PICO OS 6 always renders `WindowContainer` in front of `Stage`, the 推演 playing cards live in
 *   `DebateWorkbenchWindow` (`Placement.bottom` beneath `CenterMarketWindow`, zero occlusion), and the
 *   report / widget picker popups live in foreground `WindowContainer`s (`DebateReportWindow` / `WidgetCatalogWindow`).
 * - This Stage hosts the two true room-space elements that belong behind/around the 4 coexisting windows:
 *   1) On-demand smooth `关灯预警` environment dimming dome (detached at 0% on entry -> 100% bright VST;
 *      fades smoothly to dim the surrounding real room ONLY when a completed debate triggers `关灯预警`/`关灯吃面`,
 *      while keeping all 4 WindowContainers crisp and bright in front!).
 *   2) Room-anchored 45-source 3D draggable spatial widgets (`WorldAnchor` + SQLite pose).
 */
@Composable
fun ImmersiveDebateStageScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val coroutine = rememberCoroutineScope()
    val holder = remember { DebateStageSceneHolder() }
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
        val anchorJob = coroutine.launch {
            loadedAnchors = SpatialAnchorCoordinator.loadAllSavedAnchors()
        }
        val anchorSub = SpatialAnchorCoordinator.subscribeUpdates {
            coroutine.launch {
                loadedAnchors = SpatialAnchorCoordinator.loadAllSavedAnchors()
            }
        }
        onDispose {
            runCatching { hmdProvider?.stop() }
            anchorJob.cancel()
            anchorSub?.cancel()
            holder.destroyAll()
            WorkbenchStore.onStageDisposedExternally(SpatialTopTab.DEBATE, navigator)
        }
    }

    LaunchedEffect(state.lightsOutDimmingActive) {
        holder.targetLightsOutDim = state.lightsOutDimmingActive
    }

    val widgetFramelessStyle = remember { AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 18.dp) }
    val widgetPanelSize = panelSize(390.dp, 295.dp)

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
            // Room-Anchored 45-Source Mini-Cards across Multiple Stocks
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
            val sceneRoot = Entity()
            val rigRoot = Entity()
            rigRoot.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 1.24f, 0f))
            sceneRoot.addChild(rigRoot)
            content.addEntity(sceneRoot)

            holder.sceneRoot = sceneRoot
            holder.rigRoot = rigRoot

            // On-demand translucent dark surround sphere (DETACHED by default so room stays 100% bright on entry)
            val domeMesh = MeshResource.createSphere(6.2f)
            val domeMat = UnlitMaterial.create().apply {
                setBlendingMode(BlendingMode.TRANSPARENT)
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

            // Free 3D Spatial Drag Handler for placed 45-source mini-cards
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
                    val nx = (cur.x + (end.x - origin.x)).coerceIn(-3.5f, 3.5f)
                    val ny = (cur.y + (end.y - origin.y)).coerceIn(0.25f, 2.85f)
                    val nz = (cur.z + (end.z - origin.z)).coerceIn(-3.5f, 3.5f)
                    val eye = holder.lastEyeWorldPos
                    val faceYaw = Math.toDegrees(atan2((eye.x - nx).toDouble(), (eye.z - nz).toDouble())).toFloat()
                    tf.setPosition(Vector3(nx, ny, nz))
                    tf.setQuaternion(EulerAngles(0f, faceYaw, 0f).toQuat())
                    val existingUuid = WorkbenchStore.state.value.spatialWidgets.firstOrNull { it.id == wid }?.anchorUuid.orEmpty()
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

            // Per-frame smooth lights-out environment dimming animator
            holder.updateSub?.cancel()
            holder.updateSub = content.subscribe(SceneEvents.Update::class.java) { ev ->
                val dt = ev.deltaTime.coerceIn(0.001f, 0.05f)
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

            // Track HMD world position for auto-facing widgets & keeping darkDome centered on user
            val hmdPose = hmdData.hmdPose
            if (hmdPose.position != Vector3.ZERO) {
                val localEye = sceneRoot.convertPositionFrom(hmdPose.position, null)
                val q = sceneRoot.convertRotationFrom(hmdPose.rotation, null)
                val fx = -2f * (q.x * q.z + q.w * q.y)
                val fz = -(1f - 2f * (q.x * q.x + q.y * q.y))
                val horizLen = sqrt(fx * fx + fz * fz)
                val yawDeg = if (horizLen > 1e-3f) {
                    Math.toDegrees(atan2((-fx / horizLen).toDouble(), (-fz / horizLen).toDouble())).toFloat()
                } else {
                    0f
                }
                holder.lastEyeWorldPos = localEye
                if (!holder.rigAnchoredToHmd) {
                    rigRoot.components[TransformComponent::class.java]?.apply {
                        setPosition(localEye)
                        setQuaternion(EulerAngles(0f, yawDeg, 0f).toQuat())
                    }
                    holder.rigAnchoredToHmd = true
                }
            }

            // Manage Room-Anchored 45-Source Mini-Card Entities in World Coordinates (`sceneRoot`)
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
                            setQuaternion(EulerAngles(0f, w.rotYaw, 0f).toQuat())
                            scaleVector = Vector3(0.74f, 0.74f, 0.74f)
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
