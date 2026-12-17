package com.aenua.lightsout.xr.anchor

import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.annotation.RequiredFullSpace
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class SurfaceSnapKind {
    WALL,
    TABLE_STAND,
    TABLE_FLAT,
    SURFACE_MESH,
    FREE_AIR,
}

data class SurfaceSnapResult(
    val kind: SurfaceSnapKind,
    val semanticLabel: String,
    val widgetPosInScene: Vector3,
    val surfaceHitInScene: Vector3,
    val surfaceNormalInScene: Vector3,
    val rotPitchDeg: Float,
    val rotYawDeg: Float,
    val rotRollDeg: Float,
)

private data class CachedPlaneRecord(
    val uuid: UUID,
    val semantics: SemanticLabelType,
    val orientation: PlaneOrientation,
    val originStage: Vector3,
    val quatStage: Quat,
    val localNormalAxis: Int, // 0 = X, 1 = Y, 2 = Z
    val minU: Float,
    val maxU: Float,
    val minV: Float,
    val maxV: Float,
)

private data class MeshTriStage(
    val v0: Vector3,
    val v1: Vector3,
    val v2: Vector3,
    val normal: Vector3,
    val semantic: SemanticLabelType,
)

private data class CachedMeshChunk(
    val uuid: UUID,
    val minStage: Vector3,
    val maxStage: Vector3,
    val triangles: List<MeshTriStage>,
)

/**
 * Dual-engine Real-World Surface Magnetic Snap Manager (`PlaneTrackingManager` + `MeshTrackingManager`):
 * - Priority 1 (`PlaneAnchor`): Exact coplanar magnetic snapping onto `WALL` / `DOOR` / `CABINET` / `SCREEN` / `WINDOW`
 *   (flush wall board, +1.2cm proud, 0° level roll) and `TABLE` / `HORIZONTAL_UPWARD` (55° desk stand or flat mat).
 * - Priority 2 (`MeshAnchor`): Stride-decimated real-time depth-mesh triangle raycast fallback for uncalibrated rooms
 *   or irregular furniture surfaces (< 0.12ms per frame, 0 GPU wireframe clutter when idle).
 */
@Stable
class SpatialSurfaceSnapManager {
    companion object {
        private const val TAG = "LightsOutSurfaceSnap"
        const val SPATIAL_DATA_PERMISSION = "com.picovr.permission.SPATIAL_DATA"
    }

    private val planes = ConcurrentHashMap<UUID, CachedPlaneRecord>()
    private val meshChunks = ConcurrentHashMap<UUID, CachedMeshChunk>()
    private var scope: CoroutineScope? = null
    private var planeJob: Job? = null
    private var meshJob: Job? = null

    var isRunning by mutableStateOf(false)
        private set
    var wallPlaneCount by mutableIntStateOf(0)
        private set
    var tablePlaneCount by mutableIntStateOf(0)
        private set
    var meshRegionCount by mutableIntStateOf(0)
        private set

    private fun rotateByQuat(q: Quat, vx: Float, vy: Float, vz: Float): Vector3 {
        val tx = 2f * (q.y * vz - q.z * vy)
        val ty = 2f * (q.z * vx - q.x * vz)
        val tz = 2f * (q.x * vy - q.y * vx)
        return Vector3(
            vx + q.w * tx + (q.y * tz - q.z * ty),
            vy + q.w * ty + (q.z * tx - q.x * tz),
            vz + q.w * tz + (q.x * ty - q.y * tx),
        )
    }

    private fun rotateByInverseQuat(q: Quat, v: Vector3): Vector3 {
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

    @OptIn(RequiredFullSpace::class)
    fun startTracking() {
        if (isRunning) return
        isRunning = true
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = sc

        // 1. Start PlaneTrackingManager (collect deltas BEFORE start(), then load snapshot)
        planeJob = sc.launch {
            runCatching {
                launch {
                    PlaneTrackingManager.anchorUpdates().collect { upd ->
                        when (upd.event) {
                            AnchorUpdate.Event.ADDED,
                            AnchorUpdate.Event.UPDATED,
                            AnchorUpdate.Event.LOADED -> upsertPlane(upd.anchor)
                            AnchorUpdate.Event.REMOVED -> {
                                planes.remove(upd.anchor.anchorUUID)
                                refreshCounts()
                            }
                            else -> Unit
                        }
                    }
                }
                PlaneTrackingManager.start()
                if (PlaneTrackingManager.state == TrackingState.RUNNING) {
                    PlaneTrackingManager.loadAllAnchors().forEach { upsertPlane(it) }
                }
                Log.i(TAG, "PlaneTrackingManager started (state=${PlaneTrackingManager.state}, count=${planes.size})")
            }.onFailure { err ->
                Log.w(TAG, "PlaneTrackingManager unavailable (permission/emulator): ${err.message}")
            }
        }

        // 2. Start lightweight decimated MeshTrackingManager fallback
        meshJob = sc.launch {
            runCatching {
                launch {
                    MeshTrackingManager.anchorUpdates().collect { upd ->
                        when (upd.event) {
                            AnchorUpdate.Event.ADDED,
                            AnchorUpdate.Event.UPDATED,
                            AnchorUpdate.Event.LOADED -> upsertMesh(upd.anchor)
                            AnchorUpdate.Event.REMOVED -> {
                                meshChunks.remove(upd.anchor.anchorUUID)
                                meshRegionCount = meshChunks.size
                            }
                            else -> Unit
                        }
                    }
                }
                MeshTrackingManager.start()
                if (MeshTrackingManager.state == TrackingState.RUNNING) {
                    MeshTrackingManager.loadAllAnchors().forEach { upsertMesh(it) }
                }
                Log.i(TAG, "MeshTrackingManager started (state=${MeshTrackingManager.state}, chunks=${meshChunks.size})")
            }.onFailure { err ->
                Log.w(TAG, "MeshTrackingManager unavailable (permission/emulator): ${err.message}")
            }
        }
    }

    @OptIn(RequiredFullSpace::class)
    fun stopTracking() {
        if (!isRunning) return
        isRunning = false
        planeJob?.cancel()
        meshJob?.cancel()
        planeJob = null
        meshJob = null
        runCatching { PlaneTrackingManager.stop() }
        runCatching { MeshTrackingManager.stop() }
        scope?.cancel()
        scope = null
        planes.clear()
        meshChunks.clear()
        wallPlaneCount = 0
        tablePlaneCount = 0
        meshRegionCount = 0
    }

    @OptIn(RequiredFullSpace::class)
    private fun upsertPlane(anchor: PlaneAnchor) {
        val verts = anchor.vertices
        val tf = anchor.transform
        val q = tf.quaternion
        val orig = tf.position

        var localAxis = 2 // default local Z normal
        var minU = -anchor.boundingBoxSize.x * 0.5f
        var maxU = anchor.boundingBoxSize.x * 0.5f
        var minV = -anchor.boundingBoxSize.y * 0.5f
        var maxV = anchor.boundingBoxSize.y * 0.5f

        if (verts.size >= 3) {
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            for (v in verts) {
                if (v.x < minX) minX = v.x
                if (v.x > maxX) maxX = v.x
                if (v.y < minY) minY = v.y
                if (v.y > maxY) maxY = v.y
                if (v.z < minZ) minZ = v.z
                if (v.z > maxZ) maxZ = v.z
            }
            val sx = maxX - minX
            val sy = maxY - minY
            val sz = maxZ - minZ
            when {
                sy <= sx && sy <= sz -> {
                    localAxis = 1 // local Y normal, U=X, V=Z
                    minU = minX; maxU = maxX; minV = minZ; maxV = maxZ
                }
                sz <= sx && sz <= sy -> {
                    localAxis = 2 // local Z normal, U=X, V=Y
                    minU = minX; maxU = maxX; minV = minY; maxV = maxY
                }
                else -> {
                    localAxis = 0 // local X normal, U=Y, V=Z
                    minU = minY; maxU = maxY; minV = minZ; maxV = maxZ
                }
            }
        }

        planes[anchor.anchorUUID] = CachedPlaneRecord(
            uuid = anchor.anchorUUID,
            semantics = anchor.semantics,
            orientation = anchor.planeOrientation,
            originStage = orig,
            quatStage = q,
            localNormalAxis = localAxis,
            minU = minU,
            maxU = maxU,
            minV = minV,
            maxV = maxV,
        )
        refreshCounts()
    }

    @OptIn(RequiredFullSpace::class)
    private fun upsertMesh(anchor: MeshAnchor) {
        val verts = anchor.vertices
        val idx = anchor.indices
        if (verts.size < 3 || idx.size < 3) return
        val tf = anchor.transform
        val q = tf.quaternion
        val orig = tf.position
        val sems = anchor.semantics

        val triCount = idx.size / 3
        val stride = max(1, triCount / 220) // Cap at ~220 representative triangles per chunk for <0.1ms raycast
        val tris = ArrayList<MeshTriStage>(min(triCount, 240))
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        var t = 0
        while (t < triCount) {
            val i0 = idx[t * 3]
            val i1 = idx[t * 3 + 1]
            val i2 = idx[t * 3 + 2]
            if (i0 in verts.indices && i1 in verts.indices && i2 in verts.indices) {
                val lv0 = verts[i0]
                val lv1 = verts[i1]
                val lv2 = verts[i2]
                val rv0 = rotateByQuat(q, lv0.x, lv0.y, lv0.z)
                val rv1 = rotateByQuat(q, lv1.x, lv1.y, lv1.z)
                val rv2 = rotateByQuat(q, lv2.x, lv2.y, lv2.z)
                val p0 = Vector3(orig.x + rv0.x, orig.y + rv0.y, orig.z + rv0.z)
                val p1 = Vector3(orig.x + rv1.x, orig.y + rv1.y, orig.z + rv1.z)
                val p2 = Vector3(orig.x + rv2.x, orig.y + rv2.y, orig.z + rv2.z)

                val e1x = p1.x - p0.x; val e1y = p1.y - p0.y; val e1z = p1.z - p0.z
                val e2x = p2.x - p0.x; val e2y = p2.y - p0.y; val e2z = p2.z - p0.z
                val nx = e1y * e2z - e1z * e2y
                val ny = e1z * e2x - e1x * e2z
                val nz = e1x * e2y - e1y * e2x
                val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                if (nLen > 1e-5f) {
                    val sem = sems.getOrNull(i0) ?: SemanticLabelType.UNKNOWN
                    if (sem != SemanticLabelType.FLOOR && sem != SemanticLabelType.CEILING && sem != SemanticLabelType.HUMAN) {
                        tris.add(
                            MeshTriStage(
                                v0 = p0,
                                v1 = p1,
                                v2 = p2,
                                normal = Vector3(nx / nLen, ny / nLen, nz / nLen),
                                semantic = sem,
                            )
                        )
                        minX = min(minX, min(p0.x, min(p1.x, p2.x)))
                        minY = min(minY, min(p0.y, min(p1.y, p2.y)))
                        minZ = min(minZ, min(p0.z, min(p1.z, p2.z)))
                        maxX = max(maxX, max(p0.x, max(p1.x, p2.x)))
                        maxY = max(maxY, max(p0.y, max(p1.y, p2.y)))
                        maxZ = max(maxZ, max(p0.z, max(p1.z, p2.z)))
                    }
                }
            }
            t += stride
        }
        if (tris.isNotEmpty()) {
            meshChunks[anchor.anchorUUID] = CachedMeshChunk(
                uuid = anchor.anchorUUID,
                minStage = Vector3(minX - 0.05f, minY - 0.05f, minZ - 0.05f),
                maxStage = Vector3(maxX + 0.05f, maxY + 0.05f, maxZ + 0.05f),
                triangles = tris,
            )
            meshRegionCount = meshChunks.size
        }
    }

    private fun refreshCounts() {
        var walls = 0
        var tables = 0
        for (p in planes.values) {
            when {
                p.semantics == SemanticLabelType.TABLE ||
                    (p.orientation == PlaneOrientation.HORIZONTAL_UPWARD && p.semantics != SemanticLabelType.FLOOR) -> tables++
                p.orientation == PlaneOrientation.VERTICAL ||
                    p.semantics == SemanticLabelType.WALL ||
                    p.semantics == SemanticLabelType.SCREEN ||
                    p.semantics == SemanticLabelType.CABINET ||
                    p.semantics == SemanticLabelType.WINDOW ||
                    p.semantics == SemanticLabelType.DOOR -> walls++
            }
        }
        wallPlaneCount = walls
        tablePlaneCount = tables
    }

    private fun semanticDisplayName(sem: SemanticLabelType, isVertical: Boolean, isTable: Boolean): String = when (sem) {
        SemanticLabelType.WALL, SemanticLabelType.VIRTUAL_WALL -> "墙面"
        SemanticLabelType.TABLE -> "桌面"
        SemanticLabelType.SCREEN -> "屏幕面"
        SemanticLabelType.WINDOW -> "窗面"
        SemanticLabelType.DOOR -> "门面"
        SemanticLabelType.CABINET -> "柜面"
        SemanticLabelType.SOFA -> "沙发面"
        else -> when {
            isTable -> "桌面"
            isVertical -> "墙面"
            else -> "空间表面"
        }
    }

    /**
     * Casts an interaction ray (`rayOriginScene`, `rayDirScene` in `sceneRoot` meters) against all tracked
     * `PlaneAnchor`s first and `MeshAnchor` chunks second, returning the magnetic wall/table/free-air pose.
     */
    fun resolveMagneticPlacement(
        sceneRoot: Entity,
        rayOriginScene: Vector3,
        rayDirScene: Vector3,
        eyePosScene: Vector3,
        preferFlatOnTable: Boolean = false,
        freeDistanceMeters: Float = 1.22f,
    ): SurfaceSnapResult {
        val dirLen = sqrt(rayDirScene.x * rayDirScene.x + rayDirScene.y * rayDirScene.y + rayDirScene.z * rayDirScene.z)
            .coerceAtLeast(1e-4f)
        val rdx = rayDirScene.x / dirLen
        val rdy = rayDirScene.y / dirLen
        val rdz = rayDirScene.z / dirLen
        val normDir = Vector3(rdx, rdy, rdz)

        // Convert sceneRoot origin offset relative to Stage once per query (translation-only delta in Stage)
        val stageZeroInScene = runCatching { sceneRoot.convertPositionFrom(Vector3.ZERO, null) }
            .getOrDefault(Vector3.ZERO)
        fun stageToScene(ptStage: Vector3): Vector3 = Vector3(
            ptStage.x + stageZeroInScene.x,
            ptStage.y + stageZeroInScene.y,
            ptStage.z + stageZeroInScene.z,
        )
        fun sceneToStage(ptScene: Vector3): Vector3 = Vector3(
            ptScene.x - stageZeroInScene.x,
            ptScene.y - stageZeroInScene.y,
            ptScene.z - stageZeroInScene.z,
        )

        val rayOrigStage = sceneToStage(rayOriginScene)

        // -----------------------------------------------------------------
        // 1. Exact Coplanar PlaneAnchor Raycast (with 8cm magnetic edge snap)
        // -----------------------------------------------------------------
        var bestPlaneT = Float.POSITIVE_INFINITY
        var bestPlaneHitStage: Vector3? = null
        var bestPlaneNormal: Vector3? = null
        var bestPlaneRec: CachedPlaneRecord? = null

        for (pl in planes.values) {
            if (pl.semantics == SemanticLabelType.FLOOR || pl.semantics == SemanticLabelType.CEILING || pl.semantics == SemanticLabelType.HUMAN) {
                continue
            }
            val localN = when (pl.localNormalAxis) {
                0 -> Vector3(1f, 0f, 0f)
                1 -> Vector3(0f, 1f, 0f)
                else -> Vector3(0f, 0f, 1f)
            }
            var worldN = rotateByQuat(pl.quatStage, localN.x, localN.y, localN.z)
            // Face normal toward ray origin
            val toOrigX = rayOrigStage.x - pl.originStage.x
            val toOrigY = rayOrigStage.y - pl.originStage.y
            val toOrigZ = rayOrigStage.z - pl.originStage.z
            if (worldN.x * toOrigX + worldN.y * toOrigY + worldN.z * toOrigZ < 0f) {
                worldN = Vector3(-worldN.x, -worldN.y, -worldN.z)
            }
            val denom = worldN.x * rdx + worldN.y * rdy + worldN.z * rdz
            if (denom > -0.08f) continue // Ray parallel or pointing away from front of plane

            val diffX = pl.originStage.x - rayOrigStage.x
            val diffY = pl.originStage.y - rayOrigStage.y
            val diffZ = pl.originStage.z - rayOrigStage.z
            val t = (diffX * worldN.x + diffY * worldN.y + diffZ * worldN.z) / denom
            if (t !in 0.26f..4.20f || t >= bestPlaneT) continue

            val hitStage = Vector3(
                rayOrigStage.x + rdx * t,
                rayOrigStage.y + rdy * t,
                rayOrigStage.z + rdz * t,
            )
            val rel = Vector3(
                hitStage.x - pl.originStage.x,
                hitStage.y - pl.originStage.y,
                hitStage.z - pl.originStage.z,
            )
            val loc = rotateByInverseQuat(pl.quatStage, rel)
            val (u, v) = when (pl.localNormalAxis) {
                0 -> loc.y to loc.z
                1 -> loc.x to loc.z
                else -> loc.x to loc.y
            }
            val margin = 0.08f // 8cm magnetic edge attraction
            if (u in (pl.minU - margin)..(pl.maxU + margin) && v in (pl.minV - margin)..(pl.maxV + margin)) {
                val clampedU = u.coerceIn(pl.minU, pl.maxU)
                val clampedV = v.coerceIn(pl.minV, pl.maxV)
                val clampedLoc = when (pl.localNormalAxis) {
                    0 -> Vector3(0f, clampedU, clampedV)
                    1 -> Vector3(clampedU, 0f, clampedV)
                    else -> Vector3(clampedU, clampedV, 0f)
                }
                val clampedRel = rotateByQuat(pl.quatStage, clampedLoc.x, clampedLoc.y, clampedLoc.z)
                bestPlaneT = t
                bestPlaneHitStage = Vector3(
                    pl.originStage.x + clampedRel.x,
                    pl.originStage.y + clampedRel.y,
                    pl.originStage.z + clampedRel.z,
                )
                bestPlaneNormal = worldN
                bestPlaneRec = pl
            }
        }

        if (bestPlaneHitStage != null && bestPlaneNormal != null && bestPlaneRec != null) {
            val hitScene = stageToScene(bestPlaneHitStage)
            return buildSnappedPose(
                hitScene = hitScene,
                normalScene = bestPlaneNormal,
                eyePosScene = eyePosScene,
                semantics = bestPlaneRec.semantics,
                fromMeshFallback = false,
                preferFlatOnTable = preferFlatOnTable,
            )
        }

        // -----------------------------------------------------------------
        // 2. Real-Time Spatial Mesh Triangle Raycast Fallback (`MeshAnchor`)
        // -----------------------------------------------------------------
        var bestMeshT = Float.POSITIVE_INFINITY
        var bestMeshTri: MeshTriStage? = null

        for (chunk in meshChunks.values) {
            if (!rayIntersectsAabb(rayOrigStage, normDir, chunk.minStage, chunk.maxStage, bestMeshT)) continue
            for (tri in chunk.triangles) {
                val tHit = rayTriangleIntersect(rayOrigStage, normDir, tri.v0, tri.v1, tri.v2)
                if (tHit in 0.26f..3.60f && tHit < bestMeshT) {
                    bestMeshT = tHit
                    bestMeshTri = tri
                }
            }
        }

        if (bestMeshTri != null) {
            val hitStage = Vector3(
                rayOrigStage.x + rdx * bestMeshT,
                rayOrigStage.y + rdy * bestMeshT,
                rayOrigStage.z + rdz * bestMeshT,
            )
            var n = bestMeshTri.normal
            if (n.x * rdx + n.y * rdy + n.z * rdz > 0f) {
                n = Vector3(-n.x, -n.y, -n.z)
            }
            return buildSnappedPose(
                hitScene = stageToScene(hitStage),
                normalScene = n,
                eyePosScene = eyePosScene,
                semantics = bestMeshTri.semantic,
                fromMeshFallback = true,
                preferFlatOnTable = preferFlatOnTable,
            )
        }

        // -----------------------------------------------------------------
        // 3. Free-Space Floating Placement (faces wearer cleanly)
        // -----------------------------------------------------------------
        val freePos = Vector3(
            (rayOriginScene.x + rdx * freeDistanceMeters).coerceIn(-3.6f, 3.6f),
            (rayOriginScene.y + rdy * freeDistanceMeters).coerceIn(0.38f, 2.65f),
            (rayOriginScene.z + rdz * freeDistanceMeters).coerceIn(-3.8f, 3.6f),
        )
        val toEyeX = eyePosScene.x - freePos.x
        val toEyeY = eyePosScene.y - freePos.y
        val toEyeZ = eyePosScene.z - freePos.z
        val yawDeg = Math.toDegrees(atan2(toEyeX.toDouble(), toEyeZ.toDouble())).toFloat()
        val hDist = hypot(toEyeX, toEyeZ).coerceAtLeast(0.25f)
        val pitchDeg = (-Math.toDegrees(atan2(toEyeY.toDouble(), hDist.toDouble())).toFloat()).coerceIn(-30f, 25f)
        val normToEyeLen = sqrt(toEyeX * toEyeX + toEyeY * toEyeY + toEyeZ * toEyeZ).coerceAtLeast(1e-3f)
        return SurfaceSnapResult(
            kind = SurfaceSnapKind.FREE_AIR,
            semanticLabel = "空中自由锚定",
            widgetPosInScene = freePos,
            surfaceHitInScene = freePos,
            surfaceNormalInScene = Vector3(toEyeX / normToEyeLen, toEyeY / normToEyeLen, toEyeZ / normToEyeLen),
            rotPitchDeg = pitchDeg,
            rotYawDeg = yawDeg,
            rotRollDeg = 0f,
        )
    }

    private fun buildSnappedPose(
        hitScene: Vector3,
        normalScene: Vector3,
        eyePosScene: Vector3,
        semantics: SemanticLabelType,
        fromMeshFallback: Boolean,
        preferFlatOnTable: Boolean,
    ): SurfaceSnapResult {
        val isHorizontalTable = normalScene.y >= 0.68f || semantics == SemanticLabelType.TABLE
        val isVerticalWall = abs(normalScene.y) < 0.44f ||
            semantics == SemanticLabelType.WALL ||
            semantics == SemanticLabelType.SCREEN ||
            semantics == SemanticLabelType.WINDOW ||
            semantics == SemanticLabelType.DOOR ||
            semantics == SemanticLabelType.CABINET

        if (isHorizontalTable) {
            val toEyeX = eyePosScene.x - hitScene.x
            val toEyeZ = eyePosScene.z - hitScene.z
            val yawDeg = Math.toDegrees(atan2(toEyeX.toDouble(), toEyeZ.toDouble())).toFloat()
            return if (preferFlatOnTable) {
                SurfaceSnapResult(
                    kind = SurfaceSnapKind.TABLE_FLAT,
                    semanticLabel = "${semanticDisplayName(semantics, false, true)} · 平贴",
                    widgetPosInScene = Vector3(hitScene.x, hitScene.y + 0.012f, hitScene.z),
                    surfaceHitInScene = hitScene,
                    surfaceNormalInScene = Vector3(0f, 1f, 0f),
                    rotPitchDeg = -84f,
                    rotYawDeg = yawDeg,
                    rotRollDeg = 0f,
                )
            } else {
                // 55° Desk Calendar Stand Mode: bottom edge rests on tabletop, tilted upward toward seated user!
                SurfaceSnapResult(
                    kind = SurfaceSnapKind.TABLE_STAND,
                    semanticLabel = "${semanticDisplayName(semantics, false, true)} · 55°立牌",
                    widgetPosInScene = Vector3(hitScene.x, hitScene.y + 0.102f, hitScene.z),
                    surfaceHitInScene = hitScene,
                    surfaceNormalInScene = Vector3(0f, 1f, 0f),
                    rotPitchDeg = -35f,
                    rotYawDeg = yawDeg,
                    rotRollDeg = 0f,
                )
            }
        }

        if (isVerticalWall) {
            val hLen = hypot(normalScene.x, normalScene.z).coerceAtLeast(1e-3f)
            val nx = normalScene.x / hLen
            val nz = normalScene.z / hLen
            val yawDeg = Math.toDegrees(atan2(nx.toDouble(), nz.toDouble())).toFloat()
            return SurfaceSnapResult(
                kind = if (fromMeshFallback) SurfaceSnapKind.SURFACE_MESH else SurfaceSnapKind.WALL,
                semanticLabel = "${semanticDisplayName(semantics, true, false)} · 磁吸平贴",
                widgetPosInScene = Vector3(
                    hitScene.x + nx * 0.013f,
                    hitScene.y.coerceIn(0.35f, 2.65f),
                    hitScene.z + nz * 0.013f,
                ),
                surfaceHitInScene = hitScene,
                surfaceNormalInScene = Vector3(nx, 0f, nz),
                rotPitchDeg = 0f,
                rotYawDeg = yawDeg,
                rotRollDeg = 0f,
            )
        }

        // Slanted surface (e.g. sofa back / monitor stand)
        val hLen = hypot(normalScene.x, normalScene.z).coerceAtLeast(1e-3f)
        val yawDeg = Math.toDegrees(atan2(normalScene.x.toDouble(), normalScene.z.toDouble())).toFloat()
        val pitchDeg = (-Math.toDegrees(atan2(normalScene.y.toDouble(), hLen.toDouble())).toFloat()).coerceIn(-75f, 45f)
        return SurfaceSnapResult(
            kind = SurfaceSnapKind.SURFACE_MESH,
            semanticLabel = "${semanticDisplayName(semantics, false, false)} · 吸附",
            widgetPosInScene = Vector3(
                hitScene.x + normalScene.x * 0.014f,
                hitScene.y + normalScene.y * 0.014f,
                hitScene.z + normalScene.z * 0.014f,
            ),
            surfaceHitInScene = hitScene,
            surfaceNormalInScene = normalScene,
            rotPitchDeg = pitchDeg,
            rotYawDeg = yawDeg,
            rotRollDeg = 0f,
        )
    }

    private fun rayIntersectsAabb(orig: Vector3, dir: Vector3, minB: Vector3, maxB: Vector3, maxT: Float): Boolean {
        var tMin = 0.20f
        var tMax = maxT
        fun slab(o: Float, d: Float, mn: Float, mx: Float): Boolean {
            if (abs(d) < 1e-6f) return o in mn..mx
            var t1 = (mn - o) / d
            var t2 = (mx - o) / d
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            if (t1 > tMin) tMin = t1
            if (t2 < tMax) tMax = t2
            return tMin <= tMax
        }
        return slab(orig.x, dir.x, minB.x, maxB.x) &&
            slab(orig.y, dir.y, minB.y, maxB.y) &&
            slab(orig.z, dir.z, minB.z, maxB.z)
    }

    private fun rayTriangleIntersect(orig: Vector3, dir: Vector3, v0: Vector3, v1: Vector3, v2: Vector3): Float {
        val e1x = v1.x - v0.x; val e1y = v1.y - v0.y; val e1z = v1.z - v0.z
        val e2x = v2.x - v0.x; val e2y = v2.y - v0.y; val e2z = v2.z - v0.z
        val hx = dir.y * e2z - dir.z * e2y
        val hy = dir.z * e2x - dir.x * e2z
        val hz = dir.x * e2y - dir.y * e2x
        val a = e1x * hx + e1y * hy + e1z * hz
        if (abs(a) < 1e-6f) return -1f
        val f = 1.0f / a
        val sx = orig.x - v0.x; val sy = orig.y - v0.y; val sz = orig.z - v0.z
        val u = f * (sx * hx + sy * hy + sz * hz)
        if (u < 0f || u > 1f) return -1f
        val qx = sy * e1z - sz * e1y
        val qy = sz * e1x - sx * e1z
        val qz = sx * e1y - sy * e1x
        val v = f * (dir.x * qx + dir.y * qy + dir.z * qz)
        if (v < 0f || u + v > 1f) return -1f
        val t = f * (e2x * qx + e2y * qy + e2z * qz)
        return if (t > 0.20f) t else -1f
    }
}
