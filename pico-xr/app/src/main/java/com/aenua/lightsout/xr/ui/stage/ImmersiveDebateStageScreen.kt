package com.aenua.lightsout.xr.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.*
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.AttachmentPanelStyle
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private enum class VerdictSpotlightMode {
    IDLE,      // 尚未推演：稳定清透聚光束
    RUNNING,   // 推演中：呼吸聚光束
    BULLISH,   // 利好（亮灯冲锋/小吃一口）：光束显著增强变亮
    BEARISH,   // 利空（关灯吃面/关灯预警）：光束熄灭
    VOLATILE,  // 震荡（留灯观望）：像接触不良坏灯一样闪烁数次
}

private class CardPoseAnimState(
    var x: Float,
    var y: Float,
    var z: Float,
    var yawDeg: Float,
    var initialized: Boolean = false,
)

private class ImmersiveSpotlightSceneHolder {
    var sceneRoot: Entity? = null
    var rigRoot: Entity? = null
    var darkDomeEntity: Entity? = null
    var darkDomeMat: UnlitMaterial? = null

    var spotLightEntity: Entity? = null
    var emitterLensMat: UnlitMaterial? = null
    var coreConeEntity: Entity? = null
    var coreConeMat: UnlitMaterial? = null
    var midConeEntity: Entity? = null
    var midConeMat: UnlitMaterial? = null
    var outerConeEntity: Entity? = null
    var outerConeMat: UnlitMaterial? = null
    var floorPoolOuterEntity: Entity? = null
    var floorPoolOuterMat: UnlitMaterial? = null
    var floorPoolCoreEntity: Entity? = null
    var floorPoolCoreMat: UnlitMaterial? = null

    var topBarEntity: Entity? = null
    var stockMenuEntity: Entity? = null
    var reportPopupEntity: Entity? = null
    val cardEntities = HashMap<String, Entity>()
    val cardAnimPoses = HashMap<String, CardPoseAnimState>()

    var updateSub: Cancellable? = null
    var rigAnchoredToHmd: Boolean = false
    var lastRecenterNonce: Int = -1

    // Dynamic lighting animation variables updated at display refresh rate
    var targetLightMode: VerdictSpotlightMode = VerdictSpotlightMode.IDLE
    var activeCardCount: Int = 1
    var smoothedBrightness: Float = 1.0f
    var smoothedR: Float = 0.86f
    var smoothedG: Float = 0.91f
    var smoothedB: Float = 1.0f
    var elapsedSec: Float = 0f
    var flickerAgeSec: Float = 99f
    var lastFlickerSignature: String = ""

    fun triggerFlickerIfNeeded(sig: String) {
        if (sig != lastFlickerSignature) {
            lastFlickerSignature = sig
            if (targetLightMode == VerdictSpotlightMode.VOLATILE) {
                flickerAgeSec = 0f
            }
        }
    }

    fun destroyAll() {
        updateSub?.cancel()
        updateSub = null
        cardEntities.clear()
        cardAnimPoses.clear()
        topBarEntity = null
        stockMenuEntity = null
        reportPopupEntity = null
        sceneRoot?.destroy(true)
        sceneRoot = null
        rigRoot = null
    }
}

/**
 * Irregular broken-bulb / loose-ballast multi-pulse flicker curve ("推演如果震荡，光就像坏了一样闪几下"):
 * Plays an unmistakable 1.65s multi-drop stutter burst on verdict arrival/selection, then rests at a dim
 * glow with a brief 2-pulse micro-flicker every 6 seconds.
 */
private fun brokenBulbFlickerMultiplier(flickerAge: Float, totalElapsed: Float): Float {
    if (flickerAge < 1.65f) {
        return when {
            flickerAge < 0.09f -> 1.15f
            flickerAge < 0.17f -> 0.03f
            flickerAge < 0.28f -> 0.96f
            flickerAge < 0.39f -> 0.00f
            flickerAge < 0.49f -> 0.64f
            flickerAge < 0.58f -> 0.04f
            flickerAge < 0.72f -> 1.18f
            flickerAge < 0.85f -> 0.00f
            flickerAge < 0.96f -> 0.52f
            flickerAge < 1.07f -> 0.05f
            flickerAge < 1.21f -> 0.84f
            flickerAge < 1.34f -> 0.09f
            else -> {
                val t = ((flickerAge - 1.34f) / 0.31f).coerceIn(0f, 1f)
                0.09f + (0.42f - 0.09f) * t
            }
        }
    }
    val cycle = totalElapsed % 6.0f
    return when {
        cycle in 4.20f..4.27f -> 0.07f
        cycle in 4.33f..4.39f -> 0.12f
        else -> 0.42f
    }
}

private fun makeAdditiveBeamMaterial(color: Color4, initialOpacity: Float): UnlitMaterial =
    UnlitMaterial.create().apply {
        setBlendingMode(BlendingMode.ADD)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(false)
        setApplyToneMapping(false)
        setBaseColor(color)
        setOpacity(initialOpacity.coerceIn(0f, 1f))
    }

/**
 * Tab 2 (`推演`) — Darkened Immersive Spotlight Stage (`STAGE_IMMERSIVE_DEBATE`):
 * 1. Darkens surrounding room environment (`Brightness.Dark` + translucent theatrical dark envelope preserving real hands).
 * 2. Casts a dramatic volumetric spotlight beam straight down from above onto the `40 cm` hand-reach zone:
 *    - Bullish (`利好`: `亮灯冲锋` / `小吃一口`): Beam brightens intensely with warm golden-white radiance.
 *    - Bearish (`不好`: `关灯吃面` / `关灯预警`): Beam extinguishes smoothly into darkness.
 *    - Volatile (`震荡`: `留灯观望` / neutral): Beam flickers several times like a broken bulb.
 * 3. Renders ONLY standalone frameless desktop `.pred-card`s at `40 cm` (`0.40 m`) direct finger-poke reach (NO backing tray!):
 *    - Initially shows the single `+` launch card; touching `+` pops in a new rising-liquid running card right beside it.
 *    - Touching any completed prediction card opens the near-ground `#prediction-report-view` editorial report popup.
 */
@Composable
fun ImmersiveDebateStageScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val holder = remember { ImmersiveSpotlightSceneHolder() }

    // Live HMD pose provider to anchor the 40cm cards right at the user's real head height & facing yaw
    val hmdProvider = remember { runCatching { HMDTrackingProvider() }.getOrNull() }
    val hmdData by if (hmdProvider != null) {
        hmdProvider.dataFlow.collectAsState(
            initial = HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L)
        )
    } else {
        remember { mutableStateOf(HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L)) }
    }

    var customFocusTag by remember(state.focusSymbol) { mutableStateOf("") }
    var showStockDropdown by remember { mutableStateOf(false) }
    val focusPresetCycle = remember { listOf("", "业绩催化", "主力资金", "解禁排雷", "技术突破") }

    DisposableEffect(Unit) {
        runCatching { hmdProvider?.start() }
        WorkbenchStore.refreshNearStageCards()
        onDispose {
            runCatching { hmdProvider?.stop() }
            holder.destroyAll()
            WorkbenchStore.onStageDisposedExternally(SpatialTopTab.DEBATE, navigator)
        }
    }

    val focusSymbol = state.focusSymbol
    val nearStage = state.nearStage?.takeIf { it.symbol == focusSymbol }
    val focusStockName = nearStage?.stockName
        ?: state.watchlist.firstOrNull { it.symbol == focusSymbol }?.name
        ?: focusSymbol
    val activeRun = state.activeDebateRun?.takeIf { it.symbol == focusSymbol }
    val isRunning = activeRun?.status == "RUNNING"
    val failedRuns = remember(nearStage?.failedRuns, activeRun) {
        nearStage?.failedRuns.orEmpty()
            .filterNot { activeRun != null && activeRun.id == it.id }
            .take(1)
    }
    val visibleVersions = remember(nearStage?.versions) {
        nearStage?.versions.orEmpty().take(3)
    }

    // Determine active verdict spotlight state from live run or focused prediction version
    val activeVerdictRating = remember(nearStage, visibleVersions) {
        val selectedId = nearStage?.selectedPredictionId
        val selectedVer = visibleVersions.firstOrNull { it.id == selectedId } ?: visibleVersions.firstOrNull()
        selectedVer?.lightsRating ?: nearStage?.lightsRating.orEmpty()
    }
    val spotlightMode = remember(isRunning, activeVerdictRating, visibleVersions.size, nearStage?.hasPrediction) {
        when {
            isRunning -> VerdictSpotlightMode.RUNNING
            activeVerdictRating.isBlank() && visibleVersions.isEmpty() -> VerdictSpotlightMode.IDLE
            AppColors.ratingTone(activeVerdictRating) == "bull" -> VerdictSpotlightMode.BULLISH
            AppColors.ratingTone(activeVerdictRating) == "bear" -> VerdictSpotlightMode.BEARISH
            else -> VerdictSpotlightMode.VOLATILE
        }
    }

    // Re-trigger broken-bulb flicker whenever entering/switching to a volatile verdict or tapping the light badge
    val flickerSignature = "$focusSymbol|${nearStage?.selectedPredictionId ?: 0}|$activeVerdictRating|$spotlightMode|${state.spotlightReplayNonce}"
    LaunchedEffect(spotlightMode, flickerSignature) {
        holder.targetLightMode = spotlightMode
        holder.triggerFlickerIfNeeded(flickerSignature)
    }

    // Build ordered list of standalone frameless cards at 40cm reach (NO tray backing!)
    val orderedCardKeys = remember(focusSymbol, activeRun?.id, activeRun?.status, failedRuns, visibleVersions) {
        buildList {
            add("card-launch")
            if (activeRun != null) {
                add("card-active-run")
            }
            failedRuns.forEach { fr ->
                add("card-failed-${fr.id}")
            }
            visibleVersions.forEach { ver ->
                add("card-pred-${ver.id}")
            }
        }
    }
    LaunchedEffect(orderedCardKeys.size) {
        holder.activeCardCount = orderedCardKeys.size.coerceAtLeast(1)
    }

    val isReportPopupOpen = state.expandedCardKey != null
    val framelessStyle = remember { AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 16.dp) }
    val cardPanelSize = panelSize(216.dp, 276.dp)
    val topBarPanelSize = panelSize(820.dp, 64.dp)
    val stockMenuPanelSize = panelSize(560.dp, 72.dp)
    val reportPanelSize = panelSize(920.dp, 600.dp)

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            // 1. Floating Dark Top Tab Bar (`[ 自选 | ● 推演 | 空间组件 ]` + Focused Stock Switcher + Spotlight Status + Recenter)
            AttachmentPanel(
                id = "immersive-top-bar",
                style = AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 32.dp),
                size = topBarPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SpatialDarkTopTabBar(
                        activeTab = SpatialTopTab.DEBATE,
                        isDebateRunning = isRunning,
                        anchoredWidgetCount = state.spatialWidgets.size,
                        onSelectTab = { tab ->
                            when (tab) {
                                SpatialTopTab.WATCHLIST -> WorkbenchStore.switchToWatchlistTab(navigator)
                                SpatialTopTab.DEBATE -> WorkbenchStore.triggerSpotlightReplay()
                                SpatialTopTab.WIDGETS -> WorkbenchStore.switchToSpatialWidgetsTab(navigator)
                            }
                        },
                    ) {
                        // Quick Stock Selector Chip inside Immersive Debate Mode
                        SleekPillButton(
                            label = "$focusStockName ▾",
                            small = true,
                            capsule = true,
                            variant = if (showStockDropdown) PillVariant.Primary else PillVariant.Dark,
                            onClick = { showStockDropdown = !showStockDropdown },
                        )

                        // Overhead Spotlight Status Pill (tap to replay beam effect)
                        val (beamLabel, beamVariant) = when (spotlightMode) {
                            VerdictSpotlightMode.BULLISH -> "💡 利好亮灯" to PillVariant.AmberSoft
                            VerdictSpotlightMode.BEARISH -> "🌑 利空熄灯" to PillVariant.Dark
                            VerdictSpotlightMode.VOLATILE -> "⚡ 震荡闪灯" to PillVariant.AmberSoft
                            VerdictSpotlightMode.RUNNING -> "🔦 推演聚光" to PillVariant.BlueSoft
                            VerdictSpotlightMode.IDLE -> "🔦 待推演" to PillVariant.Ghost
                        }
                        SleekPillButton(
                            label = beamLabel,
                            small = true,
                            capsule = true,
                            variant = beamVariant,
                            onClick = {
                                holder.flickerAgeSec = 0f
                                WorkbenchStore.triggerSpotlightReplay()
                            },
                        )

                        IconSquareBtn(
                            glyph = "⌖",
                            size = 28.dp,
                            onClick = { WorkbenchStore.requestRecenterNearTray() },
                        )
                    }
                }
            }

            // Optional Quick Stock Switcher Pill Row right under the top bar
            if (showStockDropdown && state.watchlist.isNotEmpty()) {
                AttachmentPanel(
                    id = "immersive-stock-menu",
                    style = AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 20.dp),
                    size = stockMenuPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xF5202024))
                                .border(1.dp, AppColors.borderStrong, RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            state.watchlist.take(6).forEach { wl ->
                                val active = wl.symbol == focusSymbol
                                SleekPillButton(
                                    label = wl.name,
                                    small = true,
                                    capsule = true,
                                    variant = if (active) PillVariant.Primary else PillVariant.Dark,
                                    onClick = {
                                        showStockDropdown = false
                                        WorkbenchStore.selectFocusStock(wl.symbol)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 2. Standalone Frameless Desktop Playing Cards at 40cm Hand-Touch Reach (ZERO Tray / Backing!)
            // Card 0: Standalone "+" Launch Playing Card (`.pred-launch-card`)
            AttachmentPanel(
                id = "card-launch",
                style = framelessStyle,
                size = cardPanelSize,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                Box(modifier = Modifier.size(width = 216.dp, height = 276.dp)) {
                    DesktopLaunchPlayingCard(
                        isRunning = isRunning,
                        focusTag = customFocusTag,
                        standaloneDarkCard = true,
                        stockBadgeText = "$focusStockName · $focusSymbol",
                        onStartDebate = {
                            if (!isRunning) {
                                WorkbenchStore.startWeeklyDebate(customFocus = customFocusTag)
                            }
                        },
                        onToggleFocusMenu = {
                            val idx = focusPresetCycle.indexOf(customFocusTag)
                            customFocusTag = focusPresetCycle[(idx + 1) % focusPresetCycle.size]
                        },
                    )
                }
            }

            // Card 1 (Dynamic): Standalone Rising Liquid-Fill Running Card (`.pred-running-card`) popping in beside "+"
            if (activeRun != null) {
                AttachmentPanel(
                    id = "card-active-run",
                    style = framelessStyle,
                    size = cardPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    Box(modifier = Modifier.size(width = 216.dp, height = 276.dp)) {
                        DesktopLiquidRunningPlayingCard(
                            run = activeRun,
                            doneRatingTone = nearStage?.lightsRating?.let { AppColors.ratingTone(it) },
                            onClick = {
                                WorkbenchStore.openNearLiveRunPopup(runId = activeRun.id.takeIf { it > 0 })
                            },
                            onDismiss = if (activeRun.status == "FAILED") {
                                { WorkbenchStore.dismissDebateRun(activeRun.id) }
                            } else null,
                        )
                    }
                }
            }

            // Persisted Failed Run Card (if any)
            failedRuns.forEach { fr ->
                AttachmentPanel(
                    id = "card-failed-${fr.id}",
                    style = framelessStyle,
                    size = cardPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    Box(modifier = Modifier.size(width = 216.dp, height = 276.dp)) {
                        DesktopLiquidRunningPlayingCard(
                            run = fr,
                            doneRatingTone = null,
                            onClick = { WorkbenchStore.openNearLiveRunPopup(runId = fr.id) },
                            onDismiss = { WorkbenchStore.dismissDebateRun(fr.id) },
                        )
                    }
                }
            }

            // Completed Prediction Result Cards (`.pred-history-card`s) side-by-side without backing
            visibleVersions.forEach { ver ->
                AttachmentPanel(
                    id = "card-pred-${ver.id}",
                    style = framelessStyle,
                    size = cardPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    val isSelectedReport = isReportPopupOpen &&
                        state.nearPopupMode == "REPORT" &&
                        nearStage?.selectedPredictionId == ver.id
                    val isScanningThis = !state.busyActionLabel.isNullOrBlank() &&
                        nearStage?.selectedPredictionId == ver.id
                    Box(modifier = Modifier.size(width = 216.dp, height = 276.dp)) {
                        DesktopCompletedPredictionCard(
                            symbol = focusSymbol,
                            ver = ver,
                            isReportOpen = isSelectedReport,
                            isScanning = isScanningThis,
                            scanningLabel = state.busyActionLabel.orEmpty(),
                            onOpenReport = {
                                WorkbenchStore.openNearReportPopup(predictionId = ver.id, sectionKey = "VERDICT")
                            },
                            onQuickMidweekCheck = {
                                WorkbenchStore.selectPredictionVersion(ver.id)
                                WorkbenchStore.runMidweekPatrol()
                            },
                            onQuickReviseDebate = {
                                if (!isRunning) {
                                    WorkbenchStore.startWeeklyDebate(customFocus = "周中增量重推")
                                }
                            },
                            onQuickWeekendReview = {
                                WorkbenchStore.selectPredictionVersion(ver.id)
                                WorkbenchStore.runWeekendReview()
                            },
                        )
                    }
                }
            }

            // 3. Near-Ground Editorial Prediction Report / Live Debate Log Popup
            if (isReportPopupOpen) {
                AttachmentPanel(
                    id = "immersive-report-popup",
                    style = AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 22.dp),
                    size = reportPanelSize,
                    alignment = AttachmentPanelComponent.Alignment.CENTER,
                ) {
                    Box(modifier = Modifier.size(width = 920.dp, height = 600.dp)) {
                        if (state.nearPopupMode == "LIVE_LOG") {
                            val targetRun = state.inspectingRunId?.let { rid ->
                                activeRun?.takeIf { it.id == rid }
                                    ?: nearStage?.failedRuns?.firstOrNull { it.id == rid }
                            } ?: activeRun ?: nearStage?.failedRuns?.firstOrNull()

                            NearGroundLiveDebateProgressPopup(
                                stockName = focusStockName,
                                symbol = focusSymbol,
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
                            NearGroundExpandedDetailPanel(
                                nearStage = nearStage,
                                expandedCardKey = state.expandedCardKey?.takeIf { it != "LIVE_LOG" } ?: "VERDICT",
                                busyLabel = state.busyActionLabel,
                                onSelectCardKey = { key -> WorkbenchStore.setExpandedNearCardExplicit(key) },
                                onSelectVersion = { pid -> WorkbenchStore.selectPredictionVersion(pid) },
                                onRunMidweekCheck = { WorkbenchStore.runMidweekPatrol() },
                                onRunWeekendReview = { WorkbenchStore.runWeekendReview() },
                                onClose = { WorkbenchStore.setExpandedNearCardExplicit(null) },
                            )
                        }
                    }
                }
            }
        },
        initial = { content, _ ->
            val sceneRoot = Entity()
            val rigRoot = Entity()
            // Default ergonomic seated HMD height until first real HMDTrackingProvider sample arrives (< 20ms)
            rigRoot.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 1.24f, 0f))
            sceneRoot.addChild(rigRoot)
            content.addEntity(sceneRoot)

            holder.sceneRoot = sceneRoot
            holder.rigRoot = rigRoot

            // A. Inside-facing translucent dark theatrical dome (dims surrounding room while keeping hands crisp in foreground)
            val domeMesh = MeshResource.createSphere(6.2f)
            val domeMat = UnlitMaterial.create().apply {
                setBlendingMode(BlendingMode.TRANSPARENT)
                setCullingMode(MaterialCullingMode.FRONT)
                setDepthWrite(false)
                setApplyToneMapping(false)
                setBaseColor(Color4(0.014f, 0.017f, 0.024f, 1f))
                setOpacity(0.76f)
            }
            val domeEntity = ModelEntity(domeMesh, domeMat)
            rigRoot.addChild(domeEntity)
            holder.darkDomeEntity = domeEntity
            holder.darkDomeMat = domeMat

            // B. Dramatic Overhead Dynamic Spotlight Rig directly above the 40cm card zone (z = -0.40m)
            val initColor = Color4(0.86f, 0.91f, 1.0f, 1f)

            // B1. Real SpotLightComponent pointing straight down (-Y) from y = +0.68m above eye line
            val spotEntity = Entity().apply {
                components.set(
                    SpotLightComponent(
                        color = initColor,
                        intensity = 18000f,
                        attenuationRadius = 4.0f,
                        innerAngle = 15f,
                        outerAngle = 34f,
                        castsShadowEnabled = false,
                    )
                )
                components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(0f, 0.68f, -0.40f))
                    setQuaternion(EulerAngles(-90f, 0f, 0f).toQuat())
                }
            }
            rigRoot.addChild(spotEntity)
            holder.spotLightEntity = spotEntity

            // B2. Glowing Overhead Lamp Aperture Disc
            val lensMat = makeAdditiveBeamMaterial(initColor, 0.55f)
            val lensEntity = ModelEntity(MeshResource.createCylinder(0.005f, 0.044f), lensMat).apply {
                components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.675f, -0.40f))
            }
            rigRoot.addChild(lensEntity)
            holder.emitterLensMat = lensMat

            // B3. 3-Layer Nested Volumetric God-Ray Cones (tip at y=+0.68m, base at y=-0.24m, center y=+0.22m, z=-0.40m)
            val coreMat = makeAdditiveBeamMaterial(initColor, 0.16f)
            val coreCone = ModelEntity(MeshResource.createCone(0.90f, 0.105f), coreMat).apply {
                components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.22f, -0.40f))
            }
            rigRoot.addChild(coreCone)
            holder.coreConeEntity = coreCone
            holder.coreConeMat = coreMat

            val midMat = makeAdditiveBeamMaterial(initColor, 0.10f)
            val midCone = ModelEntity(MeshResource.createCone(0.92f, 0.205f), midMat).apply {
                components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.22f, -0.40f))
            }
            rigRoot.addChild(midCone)
            holder.midConeEntity = midCone
            holder.midConeMat = midMat

            val outerMat = makeAdditiveBeamMaterial(initColor, 0.055f)
            val outerCone = ModelEntity(MeshResource.createCone(0.94f, 0.32f), outerMat).apply {
                components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.22f, -0.40f))
            }
            rigRoot.addChild(outerCone)
            holder.outerConeEntity = outerCone
            holder.outerConeMat = outerMat

            // B4. Subtle Mid-Air Light-Pool Halo right beneath the 40cm floating card(s)
            val poolOuterMat = makeAdditiveBeamMaterial(initColor, 0.07f)
            val poolOuter = ModelEntity(MeshResource.createCylinder(0.002f, 0.25f), poolOuterMat).apply {
                components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.245f, -0.40f))
            }
            rigRoot.addChild(poolOuter)
            holder.floorPoolOuterEntity = poolOuter
            holder.floorPoolOuterMat = poolOuterMat

            val poolCoreMat = makeAdditiveBeamMaterial(initColor, 0.12f)
            val poolCore = ModelEntity(MeshResource.createCylinder(0.003f, 0.125f), poolCoreMat).apply {
                components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.244f, -0.40f))
            }
            rigRoot.addChild(poolCore)
            holder.floorPoolCoreEntity = poolCore
            holder.floorPoolCoreMat = poolCoreMat

            // C. Per-Frame Display-Rate Animation Loop (Spotlight Verdict Transitions + Smooth Card Sliding)
            holder.updateSub?.cancel()
            holder.updateSub = content.subscribe(SceneEvents.Update::class.java) { ev ->
                val dt = ev.deltaTime.coerceIn(0.001f, 0.05f)
                holder.elapsedSec += dt
                holder.flickerAgeSec += dt

                val mode = holder.targetLightMode
                val (goalBrightness, goalR, goalG, goalB) = when (mode) {
                    VerdictSpotlightMode.BULLISH -> {
                        // 利好：光变亮（暖金高亮度光芒）
                        val gentleShimmer = 1.88f + 0.06f * sin(holder.elapsedSec * 2.2f)
                        floatArrayOf(gentleShimmer, 1.0f, 0.93f, 0.72f)
                    }
                    VerdictSpotlightMode.BEARISH -> {
                        // 不好/利空：光熄灭
                        floatArrayOf(0.0f, 0.45f, 0.55f, 0.65f)
                    }
                    VerdictSpotlightMode.VOLATILE -> {
                        // 震荡：像坏了一样闪几下
                        val flick = brokenBulbFlickerMultiplier(holder.flickerAgeSec, holder.elapsedSec)
                        floatArrayOf(flick, 1.0f, 0.83f, 0.48f)
                    }
                    VerdictSpotlightMode.RUNNING -> {
                        val pulse = 0.94f + 0.16f * sin(holder.elapsedSec * 2.8f)
                        floatArrayOf(pulse, 0.72f, 0.86f, 1.0f)
                    }
                    VerdictSpotlightMode.IDLE -> {
                        floatArrayOf(1.0f, 0.86f, 0.91f, 1.0f)
                    }
                }

                // Instant response during sharp broken-bulb flicker edges; smooth exponential ease for bull/bear fades
                val lerpRate = if (mode == VerdictSpotlightMode.VOLATILE && holder.flickerAgeSec < 1.65f) {
                    (dt * 48f).coerceAtMost(1f)
                } else {
                    (dt * 4.5f).coerceAtMost(1f)
                }
                holder.smoothedBrightness += (goalBrightness - holder.smoothedBrightness) * lerpRate
                val colorLerp = (dt * 6.0f).coerceAtMost(1f)
                holder.smoothedR += (goalR - holder.smoothedR) * colorLerp
                holder.smoothedG += (goalG - holder.smoothedG) * colorLerp
                holder.smoothedB += (goalB - holder.smoothedB) * colorLerp

                val b = holder.smoothedBrightness.coerceAtLeast(0f)
                val beamCol = Color4(holder.smoothedR, holder.smoothedG, holder.smoothedB, 1f)

                // Widen beam slightly when multiple cards float side-by-side or when bullish light surges
                val widthSpread = (1.0f + (holder.activeCardCount - 1).coerceIn(0, 3) * 0.24f) *
                    (if (mode == VerdictSpotlightMode.BULLISH) 1.15f else 1.0f)

                holder.spotLightEntity?.components?.get(SpotLightComponent::class.java)?.apply {
                    color = beamCol
                    intensity = 18000f * b
                    outerAngle = (32f * widthSpread).coerceIn(28f, 64f)
                }
                holder.emitterLensMat?.apply {
                    setBaseColor(beamCol)
                    // Keep a 3% faint dead filament dot even when extinguished so overhead lamp position stays legible
                    setOpacity((0.03f + 0.56f * b).coerceIn(0.03f, 0.98f))
                }
                holder.coreConeMat?.apply {
                    setBaseColor(beamCol)
                    setOpacity((0.165f * b).coerceIn(0f, 0.42f))
                }
                holder.midConeMat?.apply {
                    setBaseColor(beamCol)
                    setOpacity((0.105f * b).coerceIn(0f, 0.28f))
                }
                holder.outerConeMat?.apply {
                    setBaseColor(beamCol)
                    setOpacity((0.055f * b).coerceIn(0f, 0.16f))
                }
                holder.floorPoolOuterMat?.apply {
                    setBaseColor(beamCol)
                    setOpacity((0.075f * b).coerceIn(0f, 0.22f))
                }
                holder.floorPoolCoreMat?.apply {
                    setBaseColor(beamCol)
                    setOpacity((0.13f * b).coerceIn(0f, 0.34f))
                }

                val coneScale = Vector3(widthSpread, 1f, 1f)
                holder.coreConeEntity?.components?.get(TransformComponent::class.java)?.scaleVector = coneScale
                holder.midConeEntity?.components?.get(TransformComponent::class.java)?.scaleVector = coneScale
                holder.outerConeEntity?.components?.get(TransformComponent::class.java)?.scaleVector = coneScale
                holder.floorPoolOuterEntity?.components?.get(TransformComponent::class.java)?.scaleVector = coneScale
                holder.floorPoolCoreEntity?.components?.get(TransformComponent::class.java)?.scaleVector = coneScale

                // Subtle room-dimming response: slightly deeper darkness when light extinguishes!
                val targetDomeOpacity = when (mode) {
                    VerdictSpotlightMode.BEARISH -> 0.85f
                    VerdictSpotlightMode.BULLISH -> 0.71f
                    else -> 0.77f
                }
                holder.darkDomeMat?.setOpacity(targetDomeOpacity)

                // Smoothly glide 40cm cards when a new running/completed card pops in next to "+"
                val slideAlpha = (dt * 11f).coerceAtMost(1f)
                for ((key, ent) in holder.cardEntities) {
                    val pose = holder.cardAnimPoses[key] ?: continue
                    val tf = ent.components[TransformComponent::class.java] ?: continue
                    val cur = tf.position
                    val nx = cur.x + (pose.x - cur.x) * slideAlpha
                    val ny = cur.y + (pose.y - cur.y) * slideAlpha
                    val nz = cur.z + (pose.z - cur.z) * slideAlpha
                    tf.setPosition(Vector3(nx, ny, nz))
                    tf.setQuaternion(EulerAngles(-12f, pose.yawDeg, 0f).toQuat())
                }
            }
        },
        update = { _, attachments ->
            val sceneRoot = holder.sceneRoot ?: return@SpatialView
            val rigRoot = holder.rigRoot ?: return@SpatialView

            // 1. Lock rigRoot to the user's real HMD head height & horizontal facing yaw on entry (or on ⌖ Recenter)
            val hmdPose = hmdData.hmdPose
            val recenterRequested = holder.lastRecenterNonce != state.cardTrayRecenterNonce
            if ((!holder.rigAnchoredToHmd || recenterRequested) && hmdPose.position != Vector3.ZERO) {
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
                rigRoot.components[TransformComponent::class.java]?.apply {
                    setPosition(localEye)
                    setQuaternion(EulerAngles(0f, yawDeg, 0f).toQuat())
                }
                holder.rigAnchoredToHmd = true
                holder.lastRecenterNonce = state.cardTrayRecenterNonce
            }

            // 2. Attach Floating Dark Top Tab Bar (`0.58 m` forward, `+0.19 m` above eye line)
            if (holder.topBarEntity == null) {
                attachments.entity("immersive-top-bar")?.let { barEnt ->
                    barEnt.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0f, 0.19f, -0.58f))
                        setQuaternion(EulerAngles(8f, 0f, 0f).toQuat())
                        scaleVector = Vector3(0.62f, 0.62f, 0.62f)
                    }
                    barEnt.components.set(
                        CollisionComponent(
                            collisionShape = listOf(ShapeResource.createBox(Vector3(0.84f, 0.08f, 0.04f))),
                            physicsMaterial = PhysicsMaterialResource(),
                        )
                    )
                    barEnt.components.set(InteractableComponent())
                    barEnt.components.set(HoverEffectComponent())
                    rigRoot.addChild(barEnt)
                    holder.topBarEntity = barEnt
                }
            }

            // Optional Quick Stock Dropdown Row (`0.56 m` forward, `+0.13 m` above eye line)
            if (showStockDropdown) {
                if (holder.stockMenuEntity == null) {
                    attachments.entity("immersive-stock-menu")?.let { menuEnt ->
                        menuEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(0f, 0.125f, -0.55f))
                            setQuaternion(EulerAngles(6f, 0f, 0f).toQuat())
                            scaleVector = Vector3(0.60f, 0.60f, 0.60f)
                        }
                        menuEnt.components.set(
                            CollisionComponent(
                                collisionShape = listOf(ShapeResource.createBox(Vector3(0.60f, 0.08f, 0.04f))),
                                physicsMaterial = PhysicsMaterialResource(),
                            )
                        )
                        menuEnt.components.set(InteractableComponent())
                        menuEnt.components.set(HoverEffectComponent())
                        rigRoot.addChild(menuEnt)
                        holder.stockMenuEntity = menuEnt
                    }
                }
            } else {
                holder.stockMenuEntity?.let {
                    rigRoot.removeChild(it)
                    holder.stockMenuEntity = null
                }
            }

            // 3. Position Standalone Frameless Cards along a 40cm (`0.40 m`) Direct-Hand-Poke Arc
            val activeKeySet = orderedCardKeys.toSet()
            val staleKeys = holder.cardEntities.keys.filter { it !in activeKeySet }
            staleKeys.forEach { k ->
                holder.cardEntities.remove(k)?.let { rigRoot.removeChild(it) }
                holder.cardAnimPoses.remove(k)
            }

            val totalCards = orderedCardKeys.size.coerceAtLeast(1)
            val cardY = if (isReportPopupOpen) -0.26f else -0.125f
            val stepDeg = 21.5f
            val reachMeters = 0.40f // Exact 40 cm hand-poke distance!

            orderedCardKeys.forEachIndexed { idx, cardKey ->
                val offsetIdx = idx - (totalCards - 1) * 0.5f
                val thetaRad = Math.toRadians((offsetIdx * stepDeg).toDouble()).toFloat()
                val targetX = reachMeters * sin(thetaRad)
                val targetZ = -reachMeters * cos(thetaRad)
                val targetYaw = -offsetIdx * stepDeg

                val poseState = holder.cardAnimPoses.getOrPut(cardKey) {
                    CardPoseAnimState(targetX, cardY, targetZ, targetYaw)
                }.apply {
                    x = targetX
                    y = cardY
                    z = targetZ
                    yawDeg = targetYaw
                }

                if (holder.cardEntities[cardKey] == null) {
                    attachments.entity(cardKey)?.let { cardEnt ->
                        cardEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(poseState.x, poseState.y, poseState.z))
                            setQuaternion(EulerAngles(-12f, poseState.yawDeg, 0f).toQuat())
                            // High-DPI 216x276dp rendered at ~13.0cm x 16.6cm physical playing-card size at 40cm!
                            scaleVector = Vector3(0.60f, 0.60f, 0.60f)
                        }
                        cardEnt.components.set(
                            CollisionComponent(
                                collisionShape = listOf(ShapeResource.createBox(Vector3(0.22f, 0.28f, 0.05f))),
                                physicsMaterial = PhysicsMaterialResource(),
                            )
                        )
                        cardEnt.components.set(InteractableComponent())
                        cardEnt.components.set(HoverEffectComponent())
                        rigRoot.addChild(cardEnt)
                        holder.cardEntities[cardKey] = cardEnt
                        poseState.initialized = true
                    }
                }
            }

            // 4. Near-Ground Editorial Prediction Report Popup (`0.47 m` forward, centered above lowered cards)
            if (isReportPopupOpen) {
                if (holder.reportPopupEntity == null) {
                    attachments.entity("immersive-report-popup")?.let { repEnt ->
                        repEnt.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(0f, -0.01f, -0.47f))
                            setQuaternion(EulerAngles(-4f, 0f, 0f).toQuat())
                            scaleVector = Vector3(0.54f, 0.54f, 0.54f)
                        }
                        repEnt.components.set(
                            CollisionComponent(
                                collisionShape = listOf(ShapeResource.createBox(Vector3(0.94f, 0.62f, 0.04f))),
                                physicsMaterial = PhysicsMaterialResource(),
                            )
                        )
                        repEnt.components.set(InteractableComponent())
                        repEnt.components.set(HoverEffectComponent())
                        rigRoot.addChild(repEnt)
                        holder.reportPopupEntity = repEnt
                    }
                }
            } else {
                holder.reportPopupEntity?.let {
                    rigRoot.removeChild(it)
                    holder.reportPopupEntity = null
                }
            }
        },
    )
}
