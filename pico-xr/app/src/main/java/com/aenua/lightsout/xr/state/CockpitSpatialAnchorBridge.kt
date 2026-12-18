package com.aenua.lightsout.xr.state

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Cross-Container 3D Pose & Dynamic-Scale Bridge between Shared-Space `CenterMarketWindow` (`看板`)
 * and Full-Space `STAGE_IMMERSIVE_DEBATE` (`推演`).
 *
 * Verified on real PICO B3110 (ROM 6.3.3):
 * - Once `Stage` completes entering `FULL_SPACE` (~400ms), `probe.convertPositionTo(..., sceneRoot)` returns
 *   `CenterMarketWindow`'s exact millimeter 3D position (`dist = 1.750m`) and `WorldScale.Dynamic` `1.0 dp` scale
 *   (`dpM = 0.001430 m/dp`), whereas `convertRotationTo` across containers can return a degenerate/flipped quaternion.
 * - Therefore we derive `CenterMarketWindow`'s exact 3D orientation directly from 3 converted points on the window's
 *   2D plane (`pCenter`, `pRight`, `pUp`), orthonormalizing `(axisX, axisY, axisZ)` and guaranteeing `+Z` faces the
 *   viewer with unit norm `1.000000f` (never zero-collapsed and never back-face culled!).
 */
object CockpitSpatialAnchorBridge {
    private const val TAG = "LO_ANCHOR"
    const val FALLBACK_GALLERY_DISTANCE_METERS: Float = 1.75f
    private const val EFFECTIVE_DYNAMIC_VIEW_RADIUS_DP: Float = 1224f
    private const val ERGONOMIC_WINDOW_DROP_RAD: Float = -0.115f

    @Volatile
    var windowCenterProbeEntity: Entity? = null

    @Volatile
    var windowLocalDpMeters: Float = 0.000727f

    // Live `IsolatedFloatingTopTabHost` offset (in dp, +Y = Up, +Z = Outward toward viewer) relative to `CenterMarketWindow` center
    @Volatile
    var topTabXDp: Float = 0f

    @Volatile
    var topTabYUpDp: Float = 455f

    @Volatile
    var topTabZDp: Float = 19.2f

    @Volatile
    var topTabYawDeg: Float = 0f

    @Volatile
    var firstBoardHeightDp: Float = 820f

    fun updateTopTabLayoutInWindow(
        xDp: Float,
        yUpDp: Float,
        zDp: Float,
        yawDeg: Float,
        boardHeightDp: Float,
        localDpMeters: Float = windowLocalDpMeters,
    ) {
        topTabXDp = xDp
        topTabYUpDp = yUpDp
        topTabZDp = zDp
        topTabYawDeg = yawDeg
        firstBoardHeightDp = boardHeightDp
        if (localDpMeters in 0.00025f..0.0035f) {
            windowLocalDpMeters = localDpMeters
        }
    }

    data class StageWindowCalibration(
        val windowCenterInStage: Vector3,
        val windowRotInStage: Quat,
        val windowHorizontalYawDeg: Float,
        val dpMetersInStage: Float,
        val isExactCrossContainerLock: Boolean,
    )

    fun dpMetersForGalleryDistance(
        distanceMeters: Float = FALLBACK_GALLERY_DISTANCE_METERS,
        fallbackStageDpMeters: Float = 0.000727f,
    ): Float {
        val dynamicDpM = distanceMeters / EFFECTIVE_DYNAMIC_VIEW_RADIUS_DP
        return dynamicDpM.coerceIn(fallbackStageDpMeters * 0.85f, 0.0032f)
    }

    /**
     * Resolves `CenterMarketWindow`'s exact 3D origin, viewer-facing orthonormal plane rotation, and `1.0 dp` meter
     * scale in `Stage` using 3 converted points (`pCenter`, `pRight`, `pUp`) on `CenterMarketWindow`'s back plane.
     */
    fun tryResolveDirectWindowInStage(
        sceneRoot: Entity,
        stageEyePos: Vector3,
        hasValidHmd: Boolean,
        stageHmdYawDeg: Float,
        fallbackStageDpMeters: Float,
    ): StageWindowCalibration? {
        // Must have a real 6DoF floor-referenced HMD pose first so pre-Full-Space (Y ≈ 0) transition frames are rejected
        if (!hasValidHmd) return null
        val probe = windowCenterProbeEntity ?: return null
        return runCatching {
            val pCenter = probe.convertPositionTo(Vector3.ZERO, sceneRoot)
            if (pCenter == Vector3.ZERO) return@runCatching null

            val toEyeX = stageEyePos.x - pCenter.x
            val toEyeY = stageEyePos.y - pCenter.y
            val toEyeZ = stageEyePos.z - pCenter.z
            val dist = sqrt(toEyeX * toEyeX + toEyeY * toEyeY + toEyeZ * toEyeZ)
            if (dist !in 0.35f..5.50f) {
                return@runCatching null
            }
            // Reject pre-Full-Space local-cube transition artifacts where Y hovers near 0.0m floor origin
            if (pCenter.y < 0.22f && stageEyePos.y > 0.45f) {
                Log.w(TAG, "Rejected pre-Full-Space Y-origin transition artifact: pCenter=$pCenter eye=$stageEyePos")
                return@runCatching null
            }

            val localSpan = (windowLocalDpMeters * 1000f).coerceAtLeast(0.10f)
            val pRight = probe.convertPositionTo(Vector3(localSpan, 0f, 0f), sceneRoot)
            val pUpProbe = probe.convertPositionTo(Vector3(0f, localSpan, 0f), sceneRoot)

            val rx = pRight.x - pCenter.x
            val ry = pRight.y - pCenter.y
            val rz = pRight.z - pCenter.z
            val rightLen = sqrt(rx * rx + ry * ry + rz * rz)
            if (rightLen < 1e-4f) return@runCatching null

            val measuredDpM = (rightLen / 1000f).takeIf { it in 0.00030f..0.0040f }
                ?: dpMetersForGalleryDistance(dist, fallbackStageDpMeters)

            var ux = pUpProbe.x - pCenter.x
            var uy = pUpProbe.y - pCenter.y
            var uz = pUpProbe.z - pCenter.z
            val upLen = sqrt(ux * ux + uy * uy + uz * uz)
            if (upLen < 1e-4f) return@runCatching null

            // Ensure +Y points upward in room gravity space (in case local +Y was down)
            if (uy < 0f) {
                ux = -ux
                uy = -uy
                uz = -uz
            }

            var xAxisX = rx / rightLen
            var xAxisY = ry / rightLen
            var xAxisZ = rz / rightLen

            val rawUpX = ux / upLen
            val rawUpY = uy / upLen
            val rawUpZ = uz / upLen

            // Z = X × Y (right-handed front normal; flip X & Z if Z points away from viewer so +X stays viewer's right!)
            var zAxisX = xAxisY * rawUpZ - xAxisZ * rawUpY
            var zAxisY = xAxisZ * rawUpX - xAxisX * rawUpZ
            var zAxisZ = xAxisX * rawUpY - xAxisY * rawUpX
            val zLen = sqrt(zAxisX * zAxisX + zAxisY * zAxisY + zAxisZ * zAxisZ)
            if (zLen < 1e-4f) return@runCatching null
            zAxisX /= zLen
            zAxisY /= zLen
            zAxisZ /= zLen

            val dotViewer = zAxisX * toEyeX + zAxisY * toEyeY + zAxisZ * toEyeZ
            if (dotViewer < 0f) {
                // Plane normal pointed away from viewer: flip both Z and X to preserve right-handedness (+Y stays Up!)
                zAxisX = -zAxisX
                zAxisY = -zAxisY
                zAxisZ = -zAxisZ
                xAxisX = -xAxisX
                xAxisY = -xAxisY
                xAxisZ = -xAxisZ
            }

            // Re-orthogonalize Y = Z × X
            var yAxisX = zAxisY * xAxisZ - zAxisZ * xAxisY
            var yAxisY = zAxisZ * xAxisX - zAxisX * xAxisZ
            var yAxisZ = zAxisX * xAxisY - zAxisY * xAxisX
            val yLen = sqrt(yAxisX * yAxisX + yAxisY * yAxisY + yAxisZ * yAxisZ).coerceAtLeast(1e-5f)
            yAxisX /= yLen
            yAxisY /= yLen
            yAxisZ /= yLen

            val exactRot = axesToUnitQuat(
                m00 = xAxisX, m01 = yAxisX, m02 = zAxisX,
                m10 = xAxisY, m11 = yAxisY, m12 = zAxisY,
                m20 = xAxisZ, m21 = yAxisZ, m22 = zAxisZ,
            )

            // Gaze direction from viewer toward window is -Z = (-zAxisX, -zAxisY, -zAxisZ)
            val hLen = hypot(zAxisX, zAxisZ)
            val horizYaw = if (hLen > 1e-3f) {
                Math.toDegrees(atan2((zAxisX / hLen).toDouble(), (zAxisZ / hLen).toDouble())).toFloat()
            } else {
                stageHmdYawDeg
            }

            Log.i(
                TAG,
                "LOCKED 3-point exact window plane: pCenter=$pCenter dist=${"%.3f".format(dist)}m " +
                    "yaw=${"%.1f".format(horizYaw)} dpM=${"%.6f".format(measuredDpM)} rot=$exactRot",
            )
            StageWindowCalibration(
                windowCenterInStage = pCenter,
                windowRotInStage = exactRot,
                windowHorizontalYawDeg = horizYaw,
                dpMetersInStage = measuredDpM,
                isExactCrossContainerLock = true,
            )
        }.getOrNull()
    }

    fun resolveFallbackWindowFromGaze(
        stageEyePos: Vector3,
        stageHmdYawDeg: Float,
        stageGazeForwardY: Float = 0f,
        fallbackStageDpMeters: Float,
    ): StageWindowCalibration {
        val yawRad = Math.toRadians(stageHmdYawDeg.toDouble())
        val fwdX = (-sin(yawRad)).toFloat()
        val fwdZ = (-cos(yawRad)).toFloat()
        val clampedPitchRad = asin(stageGazeForwardY.coerceIn(-0.5f, 0.5f).toDouble()).toFloat()
            .coerceIn(-0.12f, 0.21f)
        val centerElevationRad = clampedPitchRad + ERGONOMIC_WINDOW_DROP_RAD
        val centerYOffset = (FALLBACK_GALLERY_DISTANCE_METERS * tan(centerElevationRad.toDouble())).toFloat()

        val center = Vector3(
            stageEyePos.x + fwdX * FALLBACK_GALLERY_DISTANCE_METERS,
            stageEyePos.y + centerYOffset,
            stageEyePos.z + fwdZ * FALLBACK_GALLERY_DISTANCE_METERS,
        )
        val rot = EulerAngles(0f, stageHmdYawDeg, 0f).toQuat()
        val dpM = dpMetersForGalleryDistance(
            distanceMeters = FALLBACK_GALLERY_DISTANCE_METERS,
            fallbackStageDpMeters = fallbackStageDpMeters,
        )
        return StageWindowCalibration(
            windowCenterInStage = center,
            windowRotInStage = rot,
            windowHorizontalYawDeg = stageHmdYawDeg,
            dpMetersInStage = dpM,
            isExactCrossContainerLock = false,
        )
    }

    private fun axesToUnitQuat(
        m00: Float, m01: Float, m02: Float,
        m10: Float, m11: Float, m12: Float,
        m20: Float, m21: Float, m22: Float,
    ): Quat {
        val trace = m00 + m11 + m22
        val qx: Float
        val qy: Float
        val qz: Float
        val qw: Float
        if (trace > 0f) {
            val s = sqrt(trace + 1.0f) * 2f
            qw = 0.25f * s
            qx = (m21 - m12) / s
            qy = (m02 - m20) / s
            qz = (m10 - m01) / s
        } else if (m00 > m11 && m00 > m22) {
            val s = sqrt(1.0f + m00 - m11 - m22) * 2f
            qw = (m21 - m12) / s
            qx = 0.25f * s
            qy = (m01 + m10) / s
            qz = (m02 + m20) / s
        } else if (m11 > m22) {
            val s = sqrt(1.0f + m11 - m00 - m22) * 2f
            qw = (m02 - m20) / s
            qx = (m01 + m10) / s
            qy = 0.25f * s
            qz = (m12 + m21) / s
        } else {
            val s = sqrt(1.0f + m22 - m00 - m11) * 2f
            qw = (m10 - m01) / s
            qx = (m02 + m20) / s
            qy = (m12 + m21) / s
            qz = 0.25f * s
        }
        val norm = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        return if (norm > 1e-5f) {
            Quat(qx / norm, qy / norm, qz / norm, qw / norm)
        } else {
            Quat.identity()
        }
    }
}
