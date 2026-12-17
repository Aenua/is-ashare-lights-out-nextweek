package com.aenua.lightsout.xr.anchor

import android.util.Log
import com.pico.spatial.core.annotation.RequiredFullSpace
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.world.WorldAnchor
import com.pico.spatial.sense.world.WorldTrackingManager
import com.pico.spatial.sense.world.WorldTrackingResult
import java.util.UUID

/**
 * Dual-mode spatial anchor coordinator for `MixedResearchStage` (Full Space):
 * - On physical PICO OS 6 headsets: persists and reloads hardware SLAM room anchors via
 *   `WorldTrackingManager` (`com.pico.spatial.sense.world`, up to 1,024 device-persisted anchors).
 * - On PC `Pico_OS_6_3` Emulator (where physical room VST/SLAM is unavailable): degrades gracefully
 *   without throwing so SQLite 3D meter coordinates `(posX, posY, posZ, rotYaw)` restore every widget.
 */
object SpatialAnchorCoordinator {
    private const val TAG = "LightsOutSpatialAnchor"

    private var lastLoadAtMs: Long = 0L
    private var cachedLoadedAnchors: Map<String, WorldAnchor> = emptyMap()

    @OptIn(RequiredFullSpace::class)
    suspend fun loadAllSavedAnchors(forceReload: Boolean = false): Map<String, WorldAnchor> {
        val now = System.currentTimeMillis()
        if (!forceReload && cachedLoadedAnchors.isNotEmpty() && now - lastLoadAtMs < 1_200L) {
            return cachedLoadedAnchors
        }
        lastLoadAtMs = now
        return try {
            when (val res = WorldTrackingManager.loadAnchor()) {
                is WorldTrackingResult.Success -> {
                    val map = HashMap<String, WorldAnchor>()
                    res.data?.forEach { anchor ->
                        map[anchor.anchorUUID.toString()] = anchor
                    }
                    cachedLoadedAnchors = map
                    Log.i(TAG, "Loaded ${map.size} hardware WorldAnchors.")
                    map
                }
                is WorldTrackingResult.Error -> {
                    if (res.errorCode == -8 && cachedLoadedAnchors.isNotEmpty()) {
                        return cachedLoadedAnchors
                    }
                    Log.w(TAG, "WorldAnchor load fallback (emulator/unmapped space): ${res.errorCode} ${res.errorMessage}")
                    cachedLoadedAnchors
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "WorldTrackingManager unavailable in current runtime, using SQLite 3D pose fallback: ${t.message}")
            cachedLoadedAnchors
        }
    }

    @OptIn(RequiredFullSpace::class)
    suspend fun createOrReplaceAnchor(
        previousUuid: String,
        position: Vector3,
        rotation: EulerAngles = EulerAngles(0f, 0f, 0f),
        label: String = "",
    ): String {
        if (previousUuid.isNotBlank()) {
            removeAnchorSafely(previousUuid)
        }
        return try {
            when (val res = WorldTrackingManager.createAnchor(position = position, rotation = rotation, name = label)) {
                is WorldTrackingResult.Success -> {
                    val uuidStr = res.data?.anchorUUID?.toString().orEmpty()
                    Log.i(TAG, "Created hardware WorldAnchor $uuidStr at $position")
                    uuidStr
                }
                is WorldTrackingResult.Error -> {
                    Log.w(TAG, "createAnchor fallback to SQLite pose (${res.errorCode}): ${res.errorMessage}")
                    ""
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "createAnchor exception fallback to SQLite pose: ${t.message}")
            ""
        }
    }

    @OptIn(RequiredFullSpace::class)
    suspend fun removeAnchorSafely(uuidStr: String) {
        if (uuidStr.isBlank()) return
        try {
            val parsed = UUID.fromString(uuidStr)
            WorldTrackingManager.removeAnchor(parsed)
        } catch (t: Throwable) {
            Log.w(TAG, "Ignore anchor removal warning for $uuidStr: ${t.message}")
        }
    }

    @OptIn(RequiredFullSpace::class)
    fun subscribeUpdates(onEvent: () -> Unit): Cancellable? {
        return try {
            WorldTrackingManager.subscribeAnchorUpdate {
                onEvent()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "subscribeAnchorUpdate unavailable: ${t.message}")
            null
        }
    }
}
