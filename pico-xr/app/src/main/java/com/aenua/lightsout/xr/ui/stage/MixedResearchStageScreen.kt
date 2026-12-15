package com.aenua.lightsout.xr.ui.stage

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aenua.lightsout.xr.CONTAINER_DEBATE_REPORT
import com.aenua.lightsout.xr.CONTAINER_WIDGET_CATALOG
import com.aenua.lightsout.xr.STAGE_IMMERSIVE_DEBATE
import com.aenua.lightsout.xr.TAG_DEBATE_REPORT
import com.aenua.lightsout.xr.TAG_WIDGET_CATALOG
import com.aenua.lightsout.xr.anchor.SpatialAnchorCoordinator
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.ui.widgets.StageWidgetPickerPanel
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.launch

/**
 * Near-Ground Direct-Hand-Touch Prediction Workbench (`DebateWorkbenchWindow`, `920×320×320 dp`, `Form.Volumetric` + `Tilted`):
 * - Contains the 1:1 Desktop Prediction Card Deck.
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
                WorkbenchStore.switchToWatchlistTab(navigator)
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    SpatialDebateCarouselScreen(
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
        anchoredWidgetCount = state.spatialWidgets.size,
        lightsOutDimmingActive = state.lightsOutDimmingActive,
        onClearLightsOutDimming = { WorkbenchStore.clearLightsOutDimming() },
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
            WorkbenchStore.switchToWatchlistTab(navigator)
        },
    )
}

/**
 * Near-Ground Prediction Report & Live Log Popup (`DebateReportWindow`).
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
 * Legacy/companion catalog window that routes 3D widgets into the unified `推演` Stage (`STAGE_IMMERSIVE_DEBATE`).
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
            // Spawn around the upper & far-flank perimeter outside the 3-window cockpit footprint
            val spawnPos = when (slot % 6) {
                0 -> Vector3(-0.66f, 1.92f, -1.55f)
                1 -> Vector3(0.66f, 1.92f, -1.55f)
                2 -> Vector3(0.0f, 1.98f, -1.62f)
                3 -> Vector3(-1.42f, 1.48f, -1.35f)
                4 -> Vector3(1.42f, 1.48f, -1.35f)
                else -> Vector3(-1.12f, 1.88f, -1.48f)
            }
            coroutine.launch {
                if (!state.mixedStageActive) {
                    val res = navigator.openStage(STAGE_IMMERSIVE_DEBATE, style = StageStyle.Mixed)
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
