package com.aenua.lightsout.xr.ui.windows

import androidx.activity.ComponentActivity
import android.util.Log
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aenua.lightsout.xr.*
import com.aenua.lightsout.xr.model.BenchmarkIndexSnap
import com.aenua.lightsout.xr.model.DebateRunSnap
import com.aenua.lightsout.xr.model.LlmProviderSpec
import com.aenua.lightsout.xr.model.NearStageState
import com.aenua.lightsout.xr.model.StockMarketPanel
import com.aenua.lightsout.xr.state.MarketBoardState
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.state.WorkbenchUiState
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.charts.InteractiveWebStockChartStage
import com.aenua.lightsout.xr.ui.charts.StockTimelineRangeSlider
import com.aenua.lightsout.xr.ui.charts.buildUniform5mIntradaySeries
import com.aenua.lightsout.xr.ui.components.*
import com.aenua.lightsout.xr.ui.stage.SpatialDebateCarouselScreen
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val TOP_TAB_BAR_SLOT_HEIGHT = 74.dp // 58.dp floating tab bar + 16.dp transparent passthrough gap
// Symmetric bottom transparent balance spacer so CenterMarketWindow's dark shell aligns 0.0dp with Left & Right 820.dp windows!
private val WINDOW_VERTICAL_BALANCE_SLOTS = TOP_TAB_BAR_SLOT_HEIGHT * 2
private val SINGLE_STOCK_SHELL_HEIGHT = 820.dp
private val SINGLE_STOCK_WINDOW_HEIGHT = SINGLE_STOCK_SHELL_HEIGHT + WINDOW_VERTICAL_BALANCE_SLOTS
private val PICO_PLANAR_MAX_WINDOW_WIDTH = 2700.dp
private val PICO_PLANAR_MAX_WINDOW_HEIGHT = 1800.dp
private val MULTI_STOCK_FIXED_CARD_HEIGHT = 312.dp
private val MULTI_STOCK_CARD_GAP = 12.dp
// Exact tight multi-stock chrome without dead gap (TopBar ~72 + Padding 32 + Toolbar 38 + Gaps 16 + Slider 44 = 202dp)
private val MULTI_STOCK_CHROME_NO_BANNER = 202.dp
private val MULTI_STOCK_BANNER_EXTRA = 34.dp
private val AppleSmoothWindowEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

private val LEFT_WATCHLIST_ARC_WIDTH = 330.dp
private val RIGHT_NEWS_ARC_WIDTH = 380.dp
private val SIDE_RAIL_ARC_GAP = 18.dp
private val ARC_BASE_Z_FORWARD = 18.dp

private fun boardWidthForCount(count: Int): Dp = when (count.coerceIn(1, 5)) {
    1 -> 1280.dp
    2 -> 920.dp
    3 -> 780.dp
    4 -> 690.dp
    else -> 620.dp
}

private fun boardGapForCount(count: Int): Dp = when (count.coerceIn(1, 5)) {
    1 -> 0.dp
    2 -> 18.dp
    3 -> 16.dp
    4 -> 15.dp
    else -> 14.dp
}

private fun arcPoseOffset(
    thetaRad: Float,
    yDp: Dp,
    radiusDpVal: Float,
): DpOffset3D {
    val xVal = radiusDpVal * sin(thetaRad)
    val zVal = ARC_BASE_Z_FORWARD.value + radiusDpVal * (1f - cos(thetaRad))
    return DpOffset3D(x = xVal.dp, y = yDp, z = zVal.dp)
}

private fun arcFacingRotation(thetaRad: Float): Rotation3D? {
    val yawDeg = (-Math.toDegrees(thetaRad.toDouble())).toFloat()
    return if (abs(yawDeg) < 0.08f) null else Rotation3D(yawDeg, RotationAxis3D.Y)
}

private fun desiredBoardShellHeightFor(
    board: MarketBoardState,
    hasBanner: Boolean,
): Dp {
    val count = if (board.selectedSymbols.isEmpty()) 1 else board.marketPanels.size.coerceAtLeast(1)
    if (count <= 1) return SINGLE_STOCK_SHELL_HEIGHT
    val overhead = MULTI_STOCK_CHROME_NO_BANNER + if (hasBanner) MULTI_STOCK_BANNER_EXTRA else 0.dp
    return (overhead + MULTI_STOCK_FIXED_CARD_HEIGHT * count + MULTI_STOCK_CARD_GAP * (count - 1))
        .coerceIn(SINGLE_STOCK_SHELL_HEIGHT, PICO_PLANAR_MAX_WINDOW_HEIGHT - WINDOW_VERTICAL_BALANCE_SLOTS)
}

private fun fmt2(v: Double?, signed: Boolean = false, suffix: String = ""): String {
    if (v == null) return "--"
    val base = if (signed) String.format(Locale.US, "%+.2f", v) else String.format(Locale.US, "%.2f", v)
    return "$base$suffix"
}

private fun fmtPriceSmart(v: Double?, prefix: String = "", signed: Boolean = false): String {
    if (v == null) return "--"
    val hasThirdDecimal = abs((v * 1000.0).roundToInt()) % 10 != 0
    val fmt = when {
        signed && hasThirdDecimal -> "%+.3f"
        signed -> "%+.2f"
        hasThirdDecimal -> "%.3f"
        else -> "%.2f"
    }
    return "$prefix${String.format(Locale.US, fmt, v)}"
}

private fun currencySymbolOf(market: String, symbol: String): String =
    if (market.equals("hk", ignoreCase = true) || (symbol.length == 5 && symbol.startsWith("0"))) "HK$" else "¥"

private fun exchangeLabelOf(symbol: String, market: String, industry: String): String {
    val ex = when {
        market.equals("hk", ignoreCase = true) || (symbol.length == 5 && symbol.startsWith("0")) -> "HKEX · 港交所"
        symbol.startsWith("688") -> "SSE STAR · 科创板"
        symbol.startsWith("6") -> "SSE · 上交所"
        symbol.startsWith("30") -> "SZSE ChiNext · 创业板"
        symbol.startsWith("0") -> "SZSE · 深交所"
        symbol.startsWith("920") -> "BSE · 北交所"
        symbol.startsWith("8") || symbol.startsWith("4") -> "NEEQ · 新三板"
        else -> "BSE · 北交所"
    }
    return if (industry.isNotBlank()) "$ex · $industry" else ex
}

/**
 * Center Market Window (`CenterMarketWindow`, `1280×820 dp`):
 * Restored 1:1 to the original desktop project's Apple Stocks Charcoal Dark (`#1C1C1E`) aesthetic:
 * - Frameless `.window-topbar` with expandable `上证 / 深证 / 创业板 / 科创50` live index strip & compute status
 * - `.stock-hero` (`28sp` bold code + `20sp` muted name + exchange subtitle + `30×30dp` quiet icon buttons)
 * - `.price-bar` (`30sp` monospace price + signed delta + `#9B2C2C`/`#1F7A4C` `PctPill` + capsule period tabs)
 * - Borderless transparent K-Line / Intraday / CYQ chart canvas with exact MA5/10/20/60 swatches
 * - Condensed single-row `关键指标` & `我的持仓` hairline strips
 * - Bottom `.pred-card` playing-card shelf (`+` launch card + natural-week verdict cards -> enters `StageStyle.Mixed`)
 * - Adaptive `2 / 4` multi-stock comparison grid when multiple stocks are checked in the Left Watchlist Rail.
 */
@Composable
fun CenterMarketScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val navigator = LocalSpatialNavigator.current
    val coroutine = rememberCoroutineScope()
    val localContext = LocalContext.current
    val activity = localContext as? ComponentActivity
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current

    // 90fps 3D Cylindrical Wraparound Cockpit:
    // - Every window (`自选`, `看板 1..5`, `资讯`) sits on a constant-radius 3D horizontal arc centered on the user's head
    //   and rotates inward around `RotationAxis3D.Y` (`yaw = -theta`) so EVERY panel faces straight at the user's eyes!
    // - All active Market Boards (`1..5`) center symmetrically around `theta = 0°` and adaptively narrow (`1280..620 dp`) for FOV.
    // - Closing ANY board (including a middle board) fades it out smoothly while trailing boards orbit forward along the 3D arc!
    val activeBoards = state.marketBoards
    val activeBoardCount = activeBoards.size.coerceIn(1, 5)
    val activeBoardIdSet = remember(activeBoards) { activeBoards.map { it.boardId }.toSet() }
    val bannerText = state.busyActionLabel ?: state.statusBanner
    val bannerTextActive = !bannerText.isNullOrBlank()

    val maxDesiredShellHeightDp = activeBoards.maxOfOrNull { b ->
        desiredBoardShellHeightFor(b, hasBanner = bannerTextActive && b.boardId == activeBoards.firstOrNull()?.boardId)
    } ?: SINGLE_STOCK_SHELL_HEIGHT
    val desiredWindowHeightDp = (maxDesiredShellHeightDp + WINDOW_VERTICAL_BALANCE_SLOTS)
        .coerceIn(SINGLE_STOCK_WINDOW_HEIGHT, PICO_PLANAR_MAX_WINDOW_HEIGHT)

    val initialBootBoardIds = remember { activeBoards.map { it.boardId }.toSet() }
    var animatedBoardSlots by remember { mutableStateOf(activeBoards) }
    val lastKnownThetaByBoard = remember { mutableStateMapOf<String, Float>() }

    LaunchedEffect(activeBoards) {
        val freshById = activeBoards.associateBy { it.boardId }
        val merged = ArrayList<MarketBoardState>(activeBoards.size + animatedBoardSlots.size)
        val seen = HashSet<String>()
        animatedBoardSlots.forEach { old ->
            merged.add(freshById[old.boardId] ?: old)
            seen.add(old.boardId)
        }
        activeBoards.forEach { b ->
            if (seen.add(b.boardId)) {
                merged.add(b)
            }
        }
        animatedBoardSlots = merged
        val hasExiting = merged.any { it.boardId !in activeBoardIdSet }
        if (hasExiting) {
            delay(280L)
            animatedBoardSlots = activeBoards
            val validIds = activeBoards.map { it.boardId }.toSet()
            lastKnownThetaByBoard.keys.toList().forEach { id ->
                if (id !in validIds) lastKnownThetaByBoard.remove(id)
            }
        }
    }

    // Keep CenterMarketWindow's base transparent container height synced below the tallest board
    // so PICO OS 6's bottom native grab/close handle never overlaps multi-stock charts.
    var hadTallResize by remember { mutableStateOf(desiredWindowHeightDp > SINGLE_STOCK_WINDOW_HEIGHT + 2.dp) }
    var observedContainerHeightDp by remember {
        mutableFloatStateOf(
            configuration.screenHeightDp
                .takeIf { it >= 620 }
                ?.toFloat()
                ?: SINGLE_STOCK_WINDOW_HEIGHT.value
        )
    }
    val latestObservedContainerHeightDp by rememberUpdatedState(observedContainerHeightDp)

    LaunchedEffect(desiredWindowHeightDp) {
        val isTall = desiredWindowHeightDp > SINGLE_STOCK_WINDOW_HEIGHT + 2.dp
        if (!isTall && !hadTallResize) return@LaunchedEffect
        hadTallResize = isTall
        val endH = desiredWindowHeightDp.value
        if (abs(latestObservedContainerHeightDp - endH) < 4f) return@LaunchedEffect
        val widthPx = with(density) { 1280.dp.roundToPx() }
        val endHeightPx = with(density) { desiredWindowHeightDp.roundToPx() }
        if (!isTall) {
            delay(320L)
        }
        runCatching {
            SpatialContainerUtils.resizeCurrentWindowContainer(activity ?: localContext, widthPx, endHeightPx)
        }
    }

    // Synchronously close companion popups and Stage whenever the primary Center Market Window is closed
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY && activity?.isChangingConfigurations != true) {
                WorkbenchStore.closeAllCompanionContainersOnMainExit(navigator, ALL_COMPANION_WINDOW_IDS)
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    // Trigger initial news feed hydration on boot (Left Watchlist & Right News render directly on the 3D curved arc!)
    LaunchedEffect(Unit) {
        if (WorkbenchStore.consumeInitialSideWindowsAutoOpen()) {
            WorkbenchStore.setMultiWindowExpanded(true)
        }
    }

    val lengthConverter = LocalPhysicalLengthConverter.current
    val arcRadiusVal = remember(lengthConverter) {
        runCatching { lengthConverter.lengthToDp(1.55f, LengthUnit.Meters).value }
            .getOrDefault(1820f)
            .coerceIn(1680f, 2080f)
    }

    // Exact 3D cylindrical arc angles (`theta = 0` dead ahead, `< 0` left wing, `> 0` right wing)
    val targetBoardWidthDp = boardWidthForCount(activeBoardCount)
    val targetGapDp = boardGapForCount(activeBoardCount)
    val boardHalfAng = remember(targetBoardWidthDp, arcRadiusVal) {
        atan((targetBoardWidthDp.value * 0.5f) / arcRadiusVal)
    }
    val stepAng = remember(boardHalfAng, targetGapDp, arcRadiusVal) {
        2f * boardHalfAng + (targetGapDp.value / arcRadiusVal)
    }
    val targetThetaByBoardId = remember(activeBoards, stepAng) {
        val n = activeBoards.size.coerceAtLeast(1)
        val map = HashMap<String, Float>(n * 2)
        activeBoards.forEachIndexed { idx, b ->
            map[b.boardId] = (idx - (n - 1) * 0.5f) * stepAng
        }
        map
    }
    val marketHalfSpanAng = remember(activeBoardCount, stepAng, boardHalfAng) {
        ((activeBoardCount - 1) * 0.5f) * stepAng + boardHalfAng
    }
    val targetLeftWatchlistTheta = remember(marketHalfSpanAng, arcRadiusVal) {
        val leftHalfAng = atan((LEFT_WATCHLIST_ARC_WIDTH.value * 0.5f) / arcRadiusVal)
        -(marketHalfSpanAng + (SIDE_RAIL_ARC_GAP.value / arcRadiusVal) + leftHalfAng)
    }
    val targetRightNewsTheta = remember(marketHalfSpanAng, arcRadiusVal) {
        val rightHalfAng = atan((RIGHT_NEWS_ARC_WIDTH.value * 0.5f) / arcRadiusVal)
        +(marketHalfSpanAng + (SIDE_RAIL_ARC_GAP.value / arcRadiusVal) + rightHalfAng)
    }

    val animatedBoardWidthDp by animateDpAsState(
        targetValue = targetBoardWidthDp,
        animationSpec = tween(durationMillis = 380, easing = AppleSmoothWindowEasing),
        label = "curvedBoardWidthGlide",
    )
    val animLeftWatchlistTheta by animateFloatAsState(
        targetValue = targetLeftWatchlistTheta,
        animationSpec = tween(durationMillis = 380, easing = AppleSmoothWindowEasing),
        label = "leftWatchlistArcTheta",
    )
    val animRightNewsTheta by animateFloatAsState(
        targetValue = targetRightNewsTheta,
        animationSpec = tween(durationMillis = 380, easing = AppleSmoothWindowEasing),
        label = "rightNewsArcTheta",
    )

    // World-stationary eye-level top anchor line (`-410.dp` above CenterMarketWindow's center `(0.5f, 0.5f, 0f)`)
    // so multi-stock boards grow purely downward without ever shifting the top edge or side rails toward the ceiling!
    val worldCenterAnchor = remember { NormalizedPoint3D(0.5f, 0.5f, 0f) }
    val panelTopYFromCenter = -(SINGLE_STOCK_SHELL_HEIGHT * 0.5f) // -410.dp
    val topTabBottomYFromCenter = panelTopYFromCenter - 16.dp    // -426.dp

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val actualContainerHeightDp = maxHeight
        SideEffect {
            if (actualContainerHeightDp.value >= 620f) {
                observedContainerHeightDp = actualContainerHeightDp.value
            }
        }

        // 1. Floating Charcoal-Dark Top Tab Bar (`[ 自选 | 推演 ]`, dead-center above the curved cockpit)
        Augment(
            anchor = worldCenterAnchor,
            alignment = AugmentContentAlignment.BottomCenter,
            offset = DpOffset3D(x = 0.dp, y = topTabBottomYFromCenter, z = ARC_BASE_Z_FORWARD),
            rotation3D = null,
            cornerRadius = 32.dp,
            enableMaterialBackground = false,
        ) {
            SpatialDarkTopTabBar(
                activeTab = state.activeTopTab,
                isDebateRunning = state.activeDebateRun?.status == "RUNNING",
                onSelectTab = { tab ->
                    when (tab) {
                        SpatialTopTab.WATCHLIST -> WorkbenchStore.switchToWatchlistTab(navigator)
                        SpatialTopTab.DEBATE -> WorkbenchStore.switchToDebateImmersiveTab(navigator)
                    }
                },
                trailingContent = if (state.activeTopTab == SpatialTopTab.DEBATE && state.lightsOutDimmingActive) {
                    {
                        SleekPillButton(
                            label = "🌑 恢复亮度",
                            small = true,
                            capsule = true,
                            variant = PillVariant.AmberSoft,
                            onClick = { WorkbenchStore.clearLightsOutDimming() },
                        )
                    }
                } else {
                    null
                },
            )
        }

        // 2. Left Watchlist Rail (`自选`, curved inward on the left wing to face the user, `focusable = true` for IME search!)
        if (state.multiWindowExpanded) {
            Augment(
                anchor = worldCenterAnchor,
                alignment = AugmentContentAlignment.TopCenter,
                offset = arcPoseOffset(
                    thetaRad = animLeftWatchlistTheta,
                    yDp = panelTopYFromCenter,
                    radiusDpVal = arcRadiusVal,
                ),
                rotation3D = arcFacingRotation(animLeftWatchlistTheta),
                cornerRadius = 32.dp,
                enableMaterialBackground = false,
                focusable = true,
            ) {
                Box(modifier = Modifier.size(width = LEFT_WATCHLIST_ARC_WIDTH, height = SINGLE_STOCK_SHELL_HEIGHT)) {
                    LeftWatchlistScreen()
                }
            }
        }

        // 3. Centered 3D Curved Market Boards (`看板 1 .. 看板 5`, every board angled along the arc to face the user!)
        val hasMultipleBoards = activeBoardCount > 1
        val firstActiveId = activeBoards.firstOrNull()?.boardId
        animatedBoardSlots.forEach { board ->
            key(board.boardId) {
                val isAlive = board.boardId in activeBoardIdSet
                val isInitialBoard = board.boardId in initialBootBoardIds
                var appeared by remember(board.boardId) { mutableStateOf(isInitialBoard) }
                LaunchedEffect(board.boardId) {
                    appeared = true
                }

                val targetTheta = targetThetaByBoardId[board.boardId]
                    ?: lastKnownThetaByBoard[board.boardId]
                    ?: 0f
                if (isAlive) {
                    lastKnownThetaByBoard[board.boardId] = targetTheta
                }
                val effectiveTargetTheta = if (!appeared) (targetTheta - 0.065f) else targetTheta
                val animTheta by animateFloatAsState(
                    targetValue = effectiveTargetTheta,
                    animationSpec = tween(durationMillis = 380, easing = AppleSmoothWindowEasing),
                    label = "boardArcTheta_${board.boardId}",
                )
                val animAlpha by animateFloatAsState(
                    targetValue = if (isAlive && appeared) 1f else 0f,
                    animationSpec = tween(durationMillis = if (isAlive) 260 else 210, easing = FastOutSlowInEasing),
                    label = "boardArcAlpha_${board.boardId}",
                )
                val animScale by animateFloatAsState(
                    targetValue = if (isAlive && appeared) 1f else 0.91f,
                    animationSpec = tween(durationMillis = if (isAlive) 360 else 260, easing = AppleSmoothWindowEasing),
                    label = "boardArcScale_${board.boardId}",
                )

                val isFirstActiveBoard = board.boardId == firstActiveId
                val boardShowBanner = isFirstActiveBoard && bannerTextActive
                val boardTargetHeightDp = desiredBoardShellHeightFor(board, hasBanner = boardShowBanner)
                val animatedBoardHeightDp by animateDpAsState(
                    targetValue = boardTargetHeightDp,
                    animationSpec = tween(durationMillis = 380, easing = AppleSmoothWindowEasing),
                    label = "perBoardArcHeight_${board.boardId}",
                )

                Augment(
                    anchor = worldCenterAnchor,
                    alignment = AugmentContentAlignment.TopCenter,
                    offset = arcPoseOffset(
                        thetaRad = animTheta,
                        yDp = panelTopYFromCenter,
                        radiusDpVal = arcRadiusVal,
                    ),
                    rotation3D = arcFacingRotation(animTheta),
                    cornerRadius = 32.dp,
                    enableMaterialBackground = false,
                ) {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            alpha = animAlpha
                            scaleX = animScale
                            scaleY = animScale
                        }
                    ) {
                        MarketBoardCard(
                            board = board,
                            state = state,
                            boardWidthDp = animatedBoardWidthDp,
                            boardHeightDp = animatedBoardHeightDp,
                            hasMultipleBoards = hasMultipleBoards,
                            isFirstBoard = isFirstActiveBoard,
                            bannerText = if (boardShowBanner) bannerText else null,
                        )
                    }
                }
            }
        }

        // 4. Right News Drawer (`资讯`, curved inward on the right wing to face the user!)
        if (state.multiWindowExpanded) {
            Augment(
                anchor = worldCenterAnchor,
                alignment = AugmentContentAlignment.TopCenter,
                offset = arcPoseOffset(
                    thetaRad = animRightNewsTheta,
                    yDp = panelTopYFromCenter,
                    radiusDpVal = arcRadiusVal,
                ),
                rotation3D = arcFacingRotation(animRightNewsTheta),
                cornerRadius = 32.dp,
                enableMaterialBackground = false,
            ) {
                Box(modifier = Modifier.size(width = RIGHT_NEWS_ARC_WIDTH, height = SINGLE_STOCK_SHELL_HEIGHT)) {
                    RightNewsScreen()
                }
            }
        }

        // 5. Foreground Centered Settings & Quick-Trade Modal Overlay (`focusable = true` for API key / price input)
        if (state.showSettingsModal || state.showTradeModalSymbol != null) {
            Augment(
                anchor = worldCenterAnchor,
                alignment = AugmentContentAlignment.Center,
                offset = DpOffset3D(x = 0.dp, y = 0.dp, z = 140.dp),
                rotation3D = null,
                cornerRadius = 28.dp,
                enableMaterialBackground = false,
                focusable = true,
            ) {
                Box(
                    modifier = Modifier.size(width = 760.dp, height = 660.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.showSettingsModal) {
                        CloudAndByokSettingsOverlay(
                            state = state,
                            onClose = { WorkbenchStore.setShowSettingsModal(false) },
                        )
                    }
                    state.showTradeModalSymbol?.let { sym ->
                        val allPanels = activeBoards.flatMap { it.marketPanels }
                        val targetPanel = allPanels.firstOrNull { it.symbol == sym }
                        val wlItem = state.watchlist.firstOrNull { it.symbol == sym }
                        QuickTradeStepperOverlay(
                            symbol = sym,
                            stockName = targetPanel?.name ?: wlItem?.name ?: sym,
                            minLot = targetPanel?.minLot ?: wlItem?.minLot ?: 100,
                            currentPrice = targetPanel?.quote?.price ?: wlItem?.quote?.price ?: 0.0,
                            sellableShares = targetPanel?.position?.sellableShares ?: wlItem?.position?.sellableShares ?: 0.0,
                            onClose = { WorkbenchStore.openTradeModal(null) },
                        )
                    }
                }
            }
        }

        // 6. Immovable Near-Field Foreground 3D Debate Cards (`推演` Augment at arm's reach ~0.42m forward)
        if (state.activeTopTab == SpatialTopTab.DEBATE) {
            val nearForwardDp = remember(lengthConverter) {
                val raw = runCatching { lengthConverter.lengthToDp(0.42f, LengthUnit.Meters) }
                    .getOrDefault(500.dp)
                val dpPerMeter = runCatching { lengthConverter.lengthToDp(1.0f, LengthUnit.Meters).value }
                    .getOrDefault(-1f)
                val clamped = raw.coerceIn(400.dp, 580.dp)
                Log.i("LightsOutAugment", "Debate Augment z raw=${raw.value}dp clamped=${clamped.value}dp dpPerMeter=$dpPerMeter")
                clamped
            }
            val focusStockName = state.nearStage?.takeIf { it.symbol == state.focusSymbol }?.stockName
                ?: state.watchlist.firstOrNull { it.symbol == state.focusSymbol }?.name
                ?: state.focusSymbol
            Augment(
                anchor = worldCenterAnchor,
                alignment = AugmentContentAlignment.Center,
                offset = DpOffset3D(x = 0.dp, y = 20.dp, z = nearForwardDp),
                rotation3D = null,
                cornerRadius = 16.dp,
                enableMaterialBackground = false,
            ) {
                SpatialDebateCarouselScreen(
                    focusSymbol = state.focusSymbol,
                    focusStockName = focusStockName,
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
        }
    }
}

/**
 * Individual Centered Market Board (`看板 1 .. 看板 5`):
 * - Uses Morandi muted accent dot & soft active frame when multiple boards coexist.
 * - Adapts typography, padding, and control layout smoothly as board width scales from `1280.dp` down to `516.dp`.
 */
@Composable
private fun MarketBoardCard(
    board: MarketBoardState,
    state: WorkbenchUiState,
    boardWidthDp: Dp,
    boardHeightDp: Dp?,
    hasMultipleBoards: Boolean,
    isFirstBoard: Boolean,
    bannerText: String?,
) {
    val isBoardActive = state.activeMarketScreenId == board.boardId
    val accentColor = marketScreenAccentColor(board.colorSlot)
    val shellBorderColor by animateColorAsState(
        targetValue = if (hasMultipleBoards && isBoardActive) {
            accentColor.copy(alpha = 0.44f)
        } else {
            AppColors.borderMedium
        },
        animationSpec = tween(durationMillis = 180),
        label = "boardShellBorder_${board.boardId}",
    )
    val isCompactBoard = boardWidthDp < 780.dp
    val horizontalPad = when {
        boardWidthDp >= 1080.dp -> 30.dp
        boardWidthDp >= 780.dp -> 22.dp
        else -> 15.dp
    }

    Box(
        modifier = Modifier
            .width(boardWidthDp)
            .then(if (boardHeightDp != null) Modifier.height(boardHeightDp) else Modifier.fillMaxHeight())
            .pointerInput(board.boardId, hasMultipleBoards) {
                if (hasMultipleBoards) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        WorkbenchStore.setActiveMarketScreen(board.boardId)
                    }
                }
            },
    ) {
        AppleDarkWindowShell(
            backgroundColor = AppColors.bgCanvas,
            borderColor = shellBorderColor,
            borderWidth = if (hasMultipleBoards && isBoardActive) 1.25.dp else 1.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                OriginalWindowTopBar(
                    benchmarks = state.benchmarks,
                    indicesExpanded = board.indicesExpanded,
                    screenAccentColor = if (hasMultipleBoards) accentColor else null,
                    isScreenActive = isBoardActive,
                    onActivateScreen = { WorkbenchStore.setActiveMarketScreen(board.boardId) },
                    onToggleIndices = { WorkbenchStore.toggleIndicesExpanded(board.boardId) },
                    showSettingsButton = isFirstBoard,
                    onOpenSettings = { WorkbenchStore.setShowSettingsModal(true) },
                    showCloseButton = hasMultipleBoards,
                    onCloseBoard = { WorkbenchStore.closeMarketBoard(board.boardId) },
                )

                if (!bannerText.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0x1760A5FA))
                            .padding(horizontal = horizontalPad, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.accentBlue)
                            )
                            Text(
                                text = bannerText,
                                style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = AppColors.accentBlueText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (state.busyActionLabel == null) {
                            SleekPillButton(
                                label = "关闭",
                                small = true,
                                variant = PillVariant.Ghost,
                                onClick = { WorkbenchStore.showBanner(null) },
                            )
                        }
                    }
                    EditorialHairline()
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad, vertical = 14.dp),
                ) {
                    val panels = board.marketPanels
                    val modeKey = when {
                        !state.initialized -> "loading"
                        board.selectedSymbols.isEmpty() -> "empty"
                        state.loadingMarket && panels.isEmpty() -> "loading"
                        panels.isEmpty() -> "empty"
                        panels.size == 1 -> "single"
                        else -> "multi"
                    }
                    AnimatedContent(
                        targetState = modeKey,
                        transitionSpec = {
                            fadeIn(tween(320, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(200, easing = FastOutSlowInEasing))
                        },
                        label = "boardModeTransition_${board.boardId}",
                    ) { mode ->
                        when (mode) {
                            "loading" -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "正在同步 45 源盘面数据...",
                                        style = PicoTheme.typography.bodyMedium,
                                        color = AppColors.textSecondary,
                                    )
                                }
                            }
                            "empty" -> {
                                EmptyMarketScreenPlaceholder(
                                    accentColor = if (hasMultipleBoards) accentColor else null,
                                    isActiveTarget = hasMultipleBoards && isBoardActive,
                                )
                            }
                            "single" -> {
                                val singlePanel = panels.firstOrNull()
                                if (singlePanel != null) {
                                    OriginalSingleStockDetailCanvas(
                                        panel = singlePanel,
                                        chartPeriod = board.chartPeriod,
                                        chartAdjust = board.chartAdjust,
                                        maVisible = state.maVisible,
                                        compactLayout = isCompactBoard,
                                        onSelectPeriod = { WorkbenchStore.setChartPeriod(it, board.boardId) },
                                        onSelectAdjust = { WorkbenchStore.setChartAdjust(it, board.boardId) },
                                        onToggleMa = { WorkbenchStore.toggleMaVisible(it) },
                                        onRecordTrade = { WorkbenchStore.openTradeModal(singlePanel.symbol, board.boardId) },
                                        onRemoveFromWatchlist = { WorkbenchStore.removeStockFromWatchlist(singlePanel.symbol) },
                                    )
                                }
                            }
                            else -> {
                                MultiStockWorkspaceView(
                                    panels = panels,
                                    selectedSymbols = board.selectedSymbols,
                                    chartPeriod = board.chartPeriod,
                                    chartAdjust = board.chartAdjust,
                                    maVisible = state.maVisible,
                                    compactLayout = isCompactBoard,
                                    hasBannerNow = !bannerText.isNullOrBlank(),
                                    verticalBalanceSlotsDp = WINDOW_VERTICAL_BALANCE_SLOTS,
                                    onSelectPeriod = { WorkbenchStore.setChartPeriod(it, board.boardId) },
                                    onSelectAdjust = { WorkbenchStore.setChartAdjust(it, board.boardId) },
                                    onToggleMa = { WorkbenchStore.toggleMaVisible(it) },
                                    onRemoveSymbol = { WorkbenchStore.toggleMultiSelectStock(it) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyMarketScreenPlaceholder(
    accentColor: Color? = null,
    isActiveTarget: Boolean = false,
) {
    val lineTint = accentColor?.copy(alpha = 0.85f) ?: Color(0x88A1A1A6)
    val barTint = accentColor?.copy(alpha = 0.34f) ?: Color(0x44A1A1A6)
    val boxBorder = if (isActiveTarget && accentColor != null) accentColor.copy(alpha = 0.45f) else AppColors.borderSubtle
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0x0DFFFFFF))
                    .border(1.dp, boxBorder, RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(44.dp)) {
                    val sw = 2.4.dp.toPx()
                    val barW = size.width * 0.14f
                    val baseY = size.height * 0.84f
                    drawRoundRect(
                        color = barTint,
                        topLeft = Offset(size.width * 0.14f, size.height * 0.54f),
                        size = Size(barW, baseY - size.height * 0.54f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    drawRoundRect(
                        color = barTint,
                        topLeft = Offset(size.width * 0.43f, size.height * 0.40f),
                        size = Size(barW, baseY - size.height * 0.40f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    drawRoundRect(
                        color = barTint,
                        topLeft = Offset(size.width * 0.72f, size.height * 0.26f),
                        size = Size(barW, baseY - size.height * 0.26f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    val trend = Path().apply {
                        moveTo(size.width * 0.12f, size.height * 0.44f)
                        lineTo(size.width * 0.42f, size.height * 0.30f)
                        lineTo(size.width * 0.62f, size.height * 0.38f)
                        lineTo(size.width * 0.88f, size.height * 0.16f)
                    }
                    drawPath(
                        path = trend,
                        color = lineTint,
                        style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (accentColor != null) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
                Text(
                    text = "未选择股票",
                    style = PicoTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = AppColors.textSecondary,
                )
            }
            Text(
                text = if (isActiveTarget) "点击左侧自选股票即可在此窗口展示走势" else "点击此窗口激活后，可从左侧自选投放股票",
                style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = AppColors.textMuted,
            )
        }
    }
}

/**
 * Top bar harmonized with PICO OS 6's `32.dp` window corner radius (concentric `20.dp` capsule geometry):
 * - Left: Concentric rounded `上证` benchmark capsule that expands smoothly to show all desktop indices
 *   (A股: 上证/沪深300/深成指/创业板 · 美股: 道指/纳指 · 港股: 恒生/恒生科技).
 * - Right: Single quiet `⚙` Settings trigger (side-window toggle, refresh, and left compute pill removed).
 */
@Composable
private fun OriginalWindowTopBar(
    benchmarks: List<BenchmarkIndexSnap>,
    indicesExpanded: Boolean,
    screenAccentColor: Color? = null,
    isScreenActive: Boolean = false,
    onActivateScreen: () -> Unit = {},
    onToggleIndices: () -> Unit,
    showSettingsButton: Boolean = true,
    onOpenSettings: () -> Unit = {},
    showCloseButton: Boolean = false,
    onCloseBoard: () -> Unit = {},
) {
    val sh = benchmarks.firstOrNull { it.code == "sh000001" } ?: benchmarks.firstOrNull()
    val otherBenchmarks = remember(benchmarks, sh) {
        benchmarks.filter { sh == null || it.code != sh.code }
    }
    // Outer window corner = 32.dp, top/left inset = 12.dp => concentric inner radius = 20.dp!
    val concentricPillShape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Unified Concentric Benchmark Capsule (`上证` + smoothly expandable CN / US / HK indices strip)
        // NOTE: NO `animateContentSize(spring)` on the outer Row (underdamped spring overshoot previously
        // clipped the right edge of `上证` when collapsing!). Instead, only the expandable strip animates
        // strictly monotonically via `expandHorizontally` / `shrinkHorizontally` with `FastOutSlowInEasing`.
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .clip(concentricPillShape)
                .background(Color(0xFF232327))
                .border(1.dp, AppColors.borderSubtle, concentricPillShape)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Primary `上证` trigger pill (concentric 16.dp inner radius — always rock-solid, never clipped)
            val triggerShape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .clip(triggerShape)
                    .background(if (indicesExpanded) Color(0x16FFFFFF) else Color.Transparent)
                    .subtleSpatialHover()
                    .clickable(onClick = onToggleIndices)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(AppColors.bearGreen)
                        )
                        Text(
                            text = sh?.name ?: "上证",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = AppColors.textSecondary,
                        )
                        Text(
                            text = if (indicesExpanded) "‹" else "›",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.5.sp),
                            color = AppColors.textSecondary,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = fmt2(sh?.price),
                            style = PicoTheme.typography.labelMedium.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                        Text(
                            text = fmt2(sh?.changePct, signed = true, suffix = "%"),
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.signedColor(sh?.changePct, AppColors.textSecondary),
                        )
                    }
                }
            }

            // Expanded Desktop-Parity Global Indices Strip (A股 + 美股 + 港股)
            AnimatedVisibility(
                visible = indicesExpanded && otherBenchmarks.isNotEmpty(),
                enter = fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                    expandHorizontally(
                        animationSpec = tween(250, easing = FastOutSlowInEasing),
                        expandFrom = Alignment.Start,
                    ),
                exit = fadeOut(tween(130, easing = FastOutSlowInEasing)) +
                    shrinkHorizontally(
                        animationSpec = tween(210, easing = FastOutSlowInEasing),
                        shrinkTowards = Alignment.Start,
                    ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 6.dp)
                            .width(1.dp)
                            .height(26.dp)
                            .background(AppColors.borderSubtle)
                    )
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        var prevRegion = "CN"
                        otherBenchmarks.forEach { idx ->
                            if (idx.region != prevRegion) {
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(22.dp)
                                        .background(AppColors.borderSubtle)
                                )
                                prevRegion = idx.region
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = idx.name,
                                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                                        color = AppColors.textMuted,
                                        maxLines = 1,
                                    )
                                    if (idx.region == "US" || idx.region == "HK") {
                                        Text(
                                            text = if (idx.region == "US") "美" else "港",
                                            style = PicoTheme.typography.bodyTiny.copy(
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = if (idx.region == "US") AppColors.accentBlueText else AppColors.amberEditorialTitle,
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        text = fmt2(idx.price),
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = AppColors.textPrimary,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = fmt2(idx.changePct, signed = true, suffix = "%"),
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 11.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = AppColors.signedColor(idx.changePct, AppColors.textSecondary),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Right: Understated Morandi Color Indicator + Settings (`⚙` on leftmost board) + Large Gaze-Friendly Close (`✕`)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (screenAccentColor != null) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .subtleSpatialHover(scaleOnHover = 1.07f)
                        .clickable(onClick = onActivateScreen)
                        .semantics { contentDescription = "激活此行情看板" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (isScreenActive) screenAccentColor.copy(alpha = 0.14f) else Color(0xFF232327))
                            .border(
                                width = 1.dp,
                                color = if (isScreenActive) screenAccentColor.copy(alpha = 0.48f) else AppColors.borderSubtle,
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isScreenActive) {
                            Box(
                                modifier = Modifier
                                    .size(17.dp)
                                    .clip(CircleShape)
                                    .background(screenAccentColor.copy(alpha = 0.19f))
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(8.5.dp)
                                .clip(CircleShape)
                                .background(screenAccentColor)
                        )
                    }
                }
            }

            if (showSettingsButton) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .subtleSpatialHover(scaleOnHover = 1.07f)
                        .clickable(onClick = onOpenSettings)
                        .semantics { contentDescription = "打开设置" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(39.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF232327))
                            .border(1.dp, AppColors.borderSubtle, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "⚙",
                            style = PicoTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = AppColors.textSecondary,
                        )
                    }
                }
            }

            if (showCloseButton) {
                Box(
                    modifier = Modifier
                        .size(width = 50.dp, height = 48.dp)
                        .clip(CircleShape)
                        .subtleSpatialHover(scaleOnHover = 1.09f)
                        .clickable(onClick = onCloseBoard)
                        .semantics { contentDescription = "关闭此行情看板" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF26262B))
                            .border(1.dp, Color(0x24FFFFFF), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(14.5.dp)) {
                            val sw = 2.0.dp.toPx()
                            val pad = size.minDimension * 0.15f
                            drawLine(
                                color = Color(0xFFD6D6DC),
                                start = Offset(pad, pad),
                                end = Offset(size.width - pad, size.height - pad),
                                strokeWidth = sw,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color(0xFFD6D6DC),
                                start = Offset(size.width - pad, pad),
                                end = Offset(pad, size.height - pad),
                                strokeWidth = sw,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Ported 1:1 from `#stock-detail-content` (`index.html` lines 222-396):
 * Hero Stock Header -> Big Price + PctPill + Capsule Seg Tabs -> OHLCV & MA Swatch Legend ->
 * Borderless Chart Stage -> Condensed `关键指标` & `我的持仓` Strips -> Bottom Playing-Card `推演` Deck.
 */
@Composable
private fun OriginalSingleStockDetailCanvas(
    panel: StockMarketPanel,
    chartPeriod: String,
    chartAdjust: String,
    maVisible: Map<String, Boolean>,
    compactLayout: Boolean = false,
    onSelectPeriod: (String) -> Unit,
    onSelectAdjust: (String) -> Unit,
    onToggleMa: (String) -> Unit,
    onRecordTrade: () -> Unit,
    onRemoveFromWatchlist: () -> Unit,
) {
    val q = panel.quote
    val periodOptions = listOf("intraday" to "分时", "day" to "日线", "week" to "周线", "month" to "月线")
    val selectedPeriodIdx = periodOptions.indexOfFirst { it.first == chartPeriod }.coerceAtLeast(0)
    val adjustOptions = listOf("qfq" to "前复权", "hfq" to "后复权", "none" to "不复权")
    val selectedAdjustIdx = adjustOptions.indexOfFirst { it.first == chartAdjust }.coerceAtLeast(0)
    var confirmRemove by remember(panel.symbol) { mutableStateOf(false) }

    LaunchedEffect(confirmRemove) {
        if (confirmRemove) {
            delay(3_000L)
            confirmRemove = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. `.stock-hero`: Code + Name + Exchange subtitle + Remove-from-watchlist button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(if (compactLayout) 8.dp else 12.dp),
                ) {
                    Text(
                        text = panel.symbol,
                        style = PicoTheme.typography.headlineMedium.copy(
                            fontSize = if (compactLayout) 22.sp else 27.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = panel.name,
                        style = PicoTheme.typography.titleLarge.copy(
                            fontSize = if (compactLayout) 16.5.sp else 20.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = AppColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = exchangeLabelOf(panel.symbol, panel.market, panel.industry),
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                    color = AppColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            SleekPillButton(
                label = if (confirmRemove) "确认删去?" else "删去自选",
                small = true,
                variant = if (confirmRemove) PillVariant.AccentRed else PillVariant.DangerSoft,
                onClick = {
                    if (confirmRemove) {
                        confirmRemove = false
                        onRemoveFromWatchlist()
                    } else {
                        confirmRemove = true
                    }
                },
                modifier = Modifier.semantics { contentDescription = "从自选股中删去当前股票" },
            )
        }

        val ccy = currencySymbolOf(panel.market, panel.symbol)
        // 2. `.price-bar`: Big Price + Signed Delta + PctPill + Capsule Period Selector (wraps cleanly onto 2nd row when board is narrowed!)
        if (compactLayout) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (q?.price != null) fmtPriceSmart(q.price, prefix = ccy) else "--",
                        style = PicoTheme.typography.displaySmall.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = fmtPriceSmart(q?.change, signed = true),
                        style = PicoTheme.typography.titleMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.signedColor(q?.change, AppColors.textSecondary),
                        maxLines = 1,
                    )
                    PctPill(pctValue = q?.changePct, compact = true)
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CapsuleSegGroup(
                        options = periodOptions.map { it.second },
                        selectedIndex = selectedPeriodIdx,
                        onSelect = { idx -> onSelectPeriod(periodOptions[idx].first) },
                    )
                    if (chartPeriod != "intraday") {
                        CapsuleSegGroup(
                            options = adjustOptions.map { it.second },
                            selectedIndex = selectedAdjustIdx,
                            onSelect = { idx -> onSelectAdjust(adjustOptions[idx].first) },
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (q?.price != null) fmtPriceSmart(q.price, prefix = ccy) else "--",
                        style = PicoTheme.typography.displaySmall.copy(
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                    )
                    Text(
                        text = fmtPriceSmart(q?.change, signed = true),
                        style = PicoTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.signedColor(q?.change, AppColors.textSecondary),
                    )
                    PctPill(pctValue = q?.changePct)
                }

                // `.kline-controls`: Period Tabs (draggable/clickable) + Adjust Tabs (`前复权/后复权/不复权`)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CapsuleSegGroup(
                        options = periodOptions.map { it.second },
                        selectedIndex = selectedPeriodIdx,
                        onSelect = { idx -> onSelectPeriod(periodOptions[idx].first) },
                    )
                    if (chartPeriod != "intraday") {
                        CapsuleSegGroup(
                            options = adjustOptions.map { it.second },
                            selectedIndex = selectedAdjustIdx,
                            onSelect = { idx -> onSelectAdjust(adjustOptions[idx].first) },
                        )
                    }
                }
            }
        }

        // 3 & 4. Full Web-Parity Interactive Chart + Live OHLCV/MA Bar + Bottom Draggable Range/Cycle Slider
        InteractiveWebStockChartStage(
            panel = panel,
            maVisible = maVisible,
            onToggleMa = onToggleMa,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        // 5. Condensed Single-Row Strips (`关键指标` + `我的持仓`)
        val amountYi = if (q?.amountWan != null && q.amountWan > 0.0) fmt2(q.amountWan / 10000.0, suffix = "亿") else "--"
        val chipRatio = if (panel.chips.available && panel.chips.profitRatioPct != null) {
            fmt2(panel.chips.profitRatioPct, suffix = "%")
        } else "--"
        val openText = q?.open?.takeIf { it > 0.0 }?.let { fmt2(it) } ?: "--"
        val highText = q?.high?.takeIf { it > 0.0 }?.let { fmt2(it) } ?: "--"
        val lowText = q?.low?.takeIf { it > 0.0 }?.let { fmt2(it) } ?: "--"
        CompactMetricStripRow(
            title = "关键指标",
            items = listOf(
                Triple("今开", openText, AppColors.textPrimary),
                Triple("最高", highText, AppColors.bullRed),
                Triple("最低", lowText, AppColors.bearGreen),
                Triple("换手", fmt2(q?.turnoverPct, suffix = "%"), AppColors.textPrimary),
                Triple("成交额", amountYi, AppColors.textPrimary),
                Triple("市盈(TTM)", fmt2(q?.peTtm), AppColors.textPrimary),
                Triple("市净", fmt2(q?.pb), AppColors.textPrimary),
                Triple("流通市值", fmt2(q?.circMvYi, suffix = "亿"), AppColors.textPrimary),
                Triple("获利筹码", chipRatio, AppColors.textSecondary),
            ),
        )

        val pos = panel.position
        val posItems = if (pos.shares > 0.0) {
            listOf(
                Triple("持仓", "${pos.shares.toInt()}股", AppColors.textPrimary),
                Triple("T+1可卖", "${pos.sellableShares.toInt()}股", AppColors.textPrimary),
                Triple("今日锁定", "${pos.t1LockedShares.toInt()}股", if (pos.t1LockedShares > 0) AppColors.warnAmber else AppColors.textSecondary),
                Triple("摊薄成本", fmt2(pos.dilutedCost), AppColors.textPrimary),
                Triple("市值", "¥${fmt2(pos.marketValue)}", AppColors.textPrimary),
                Triple(
                    "浮动盈亏",
                    "${fmt2(pos.unrealizedPnl, signed = true)} (${fmt2(pos.unrealizedPnlPct, signed = true, suffix = "%")})",
                    AppColors.signedColor(pos.unrealizedPnl),
                ),
            )
        } else {
            val isNeeq = (panel.symbol.startsWith("8") || panel.symbol.startsWith("4")) && !panel.symbol.startsWith("920")
            val limitLabel = when {
                isNeeq -> "+100% / -50% (新三板)"
                panel.limitPct <= 0 -> "无涨跌幅限制"
                else -> "±${panel.limitPct}%"
            }
            listOf(
                Triple("状态", "当前空仓", AppColors.textMuted),
                Triple("最小交易单位", "${panel.minLot}股", AppColors.textSecondary),
                Triple("涨跌幅限制", limitLabel, AppColors.textSecondary),
            )
        }
        CompactMetricStripRow(
            title = "我的持仓",
            items = posItems,
            bottomBorder = false,
            trailing = {
                IconSquareBtn(glyph = "✎", size = 26.dp, onClick = onRecordTrade)
            },
        )
    }
}

/**
 * Multi-Stock Top-to-Bottom Vertical Stack in Apple Stocks Charcoal Dark style:
 * - Selected stocks stack strictly from TOP (`#1`) to BOTTOM (`#2`, `#3`, ...) in selection order.
 * - Hovering any chart has ZERO card hover glow / ZERO selection frame.
 * - No per-stock `"尚无本周推演 / 记一笔 / 推演"` footer row and no duplicate per-stock sliders.
 * - All stacked stocks share ONE unified bottom timeline range/cycle slider (`StockTimelineRangeSlider`).
 * - Every stock card keeps a FIXED height (`312 dp`) while the window auto-grows up to `1800 dp`.
 */
@Composable
private fun MultiStockWorkspaceView(
    panels: List<StockMarketPanel>,
    selectedSymbols: List<String>,
    chartPeriod: String,
    chartAdjust: String,
    maVisible: Map<String, Boolean>,
    compactLayout: Boolean = false,
    hasBannerNow: Boolean,
    verticalBalanceSlotsDp: androidx.compose.ui.unit.Dp,
    onSelectPeriod: (String) -> Unit,
    onSelectAdjust: (String) -> Unit,
    onToggleMa: (String) -> Unit,
    onRemoveSymbol: (String) -> Unit,
) {
    val periodOptions = listOf("intraday" to "分时", "day" to "日线", "week" to "周线", "month" to "月线")
    val selectedPeriodIdx = periodOptions.indexOfFirst { it.first == chartPeriod }.coerceAtLeast(0)
    val bySymbol = remember(panels) { panels.associateBy { it.symbol } }
    val orderedPanels = remember(panels, selectedSymbols) {
        selectedSymbols.mapNotNull { bySymbol[it] }.ifEmpty { panels }
    }
    val totalSelected = orderedPanels.size
    val isIntraday = chartPeriod == "intraday"

    // Build UNIFORM 5-minute chronological union master timeline across all stacked panels:
    // Every stock (`A-share`, `HKEX 00752 笔克远东`, `NEEQ 874660 小鸟科技`) is aggregated onto standard
    // 5-minute bars (`09:35..11:30/12:00`, `13:05..15:00/16:00`) via `buildUniform5mIntradaySeries`,
    // eliminating 1m/5m volume mixing, stray open-auction stubs (`09:30`/`13:00`), and resolution clashes!
    val masterKeys = remember(orderedPanels, isIntraday) {
        val set = java.util.TreeSet<String>()
        if (isIntraday) {
            orderedPanels.forEach { p ->
                buildUniform5mIntradaySeries(p).forEach { pt ->
                    if (pt.datetime.isNotBlank()) set.add(pt.datetime)
                }
            }
        } else {
            orderedPanels.forEach { p ->
                p.bars.forEach { b -> if (b.date.isNotBlank()) set.add(b.date) }
            }
        }
        set.toList()
    }
    val masterPointDates = remember(masterKeys, isIntraday) {
        if (isIntraday) masterKeys.map { it.take(10) } else emptyList()
    }
    val masterUniqueDates = remember(masterPointDates) {
        masterPointDates.distinct()
    }
    val masterMin1mDate = remember(orderedPanels, isIntraday) {
        if (!isIntraday) null
        else {
            val withIntra = orderedPanels.filter {
                it.intradayPoints1m.isNotEmpty() || it.intradayPoints5m.isNotEmpty() || it.intradayPoints.isNotEmpty()
            }
            if (withIntra.isNotEmpty() && withIntra.all { it.intradayPoints1m.isNotEmpty() }) {
                withIntra.maxOfOrNull { it.intradayPoints1m.first().date }
            } else {
                orderedPanels.mapNotNull { it.intradayDates1m.firstOrNull() }.minOrNull()
            }
        }
    }

    val masterSize = masterKeys.size
    val minMasterWindow = remember(masterSize, isIntraday) {
        if (masterSize <= 1) 1 else if (isIntraday) min(12, masterSize) else min(20, masterSize)
    }

    fun defaultMasterRange(): Pair<Int, Int> {
        if (masterSize <= 1) return 0 to max(0, masterSize - 1)
        if (isIntraday && masterUniqueDates.isNotEmpty()) {
            val targetDate = masterUniqueDates[max(0, masterUniqueDates.size - 5)]
            val idx = masterPointDates.indexOfFirst { it >= targetDate }
            return (if (idx >= 0) idx else 0) to (masterSize - 1)
        }
        val win = when (chartPeriod) {
            "week" -> 100
            "month" -> 80
            else -> 120
        }
        return max(0, masterSize - win) to (masterSize - 1)
    }

    fun clampMasterRange(rawS: Int, rawE: Int): Pair<Int, Int> {
        if (masterSize <= 1) return 0 to max(0, masterSize - 1)
        var s = rawS
        var e = rawE
        if (e - s + 1 < minMasterWindow) {
            val mid = (s + e) / 2
            s = mid - (minMasterWindow / 2)
            e = s + minMasterWindow - 1
        }
        if (s < 0) {
            e = min(masterSize - 1, e - s)
            s = 0
        }
        if (e > masterSize - 1) {
            s = max(0, s - (e - (masterSize - 1)))
            e = masterSize - 1
        }
        return s to e
    }

    val periodIdentity = "shared_${chartPeriod}_${chartAdjust}"
    var userCustomRangeKeys by remember(periodIdentity) { mutableStateOf<Pair<String, String>?>(null) }
    val resolvedDefaultRange = defaultMasterRange()
    var sharedStartIdx by remember(periodIdentity) { mutableIntStateOf(resolvedDefaultRange.first) }
    var sharedEndIdx by remember(periodIdentity) { mutableIntStateOf(resolvedDefaultRange.second) }

    // Keep visible date/time range completely steady when adding/removing cross-market stocks (e.g. 00752)
    LaunchedEffect(masterKeys) {
        if (masterKeys.size < 2) {
            sharedStartIdx = 0
            sharedEndIdx = max(0, masterKeys.size - 1)
        } else {
            val custom = userCustomRangeKeys
            if (custom == null) {
                val def = defaultMasterRange()
                sharedStartIdx = def.first
                sharedEndIdx = def.second
            } else {
                val (minK, maxK) = custom
                val rawS = masterKeys.indexOfFirst { it >= minK }.let { if (it >= 0) it else 0 }
                val rawE = masterKeys.indexOfLast { it <= maxK }.let { if (it >= rawS) it else masterKeys.lastIndex }
                val (cs, ce) = clampMasterRange(rawS, rawE)
                sharedStartIdx = cs
                sharedEndIdx = ce
            }
        }
    }

    val sharedKeyRange: Pair<String, String>? = remember(masterKeys, sharedStartIdx, sharedEndIdx) {
        if (masterKeys.size < 2) null
        else {
            val s = sharedStartIdx.coerceIn(0, masterKeys.lastIndex)
            val e = sharedEndIdx.coerceIn(s, masterKeys.lastIndex)
            masterKeys[s] to masterKeys[e]
        }
    }
    // Hybrid 1m / 5m Multi-Stock Resolution (matches Single-Stock & Web `app.js` 1:1!):
    // - Recent 1~5 trading days (`startDate >= masterMin1mDate`): full 1-MINUTE (`1m`) live watch granularity!
    // - Extended 6~30 trading days (`startDate < masterMin1mDate`): uniform 5-MINUTE (`5m`) historical granularity!
    val (visibleMasterKeys, activeMasterRes) = remember(
        masterKeys,
        orderedPanels,
        isIntraday,
        masterMin1mDate,
        sharedStartIdx,
        sharedEndIdx,
    ) {
        if (masterKeys.size < 2) {
            null to "5m"
        } else {
            val s = sharedStartIdx.coerceIn(0, masterKeys.lastIndex)
            val e = sharedEndIdx.coerceIn(s, masterKeys.lastIndex)
            val sKey = masterKeys[s]
            val eKey = masterKeys[e]
            val sDate = sKey.take(10)
            val eDate = eKey.take(10)
            val withIntra = if (isIntraday) {
                orderedPanels.filter {
                    it.intradayPoints1m.isNotEmpty() || it.intradayPoints5m.isNotEmpty() || it.intradayPoints.isNotEmpty()
                }
            } else emptyList()
            val canUse1m = isIntraday &&
                masterMin1mDate != null &&
                sDate >= masterMin1mDate &&
                withIntra.isNotEmpty() &&
                withIntra.all { it.intradayPoints1m.isNotEmpty() }

            if (canUse1m) {
                val isStartOfDay = s == 0 || masterKeys[s - 1].take(10) != sDate
                val isEndOfRightmost = e == masterKeys.lastIndex
                val isEndOfDay = isEndOfRightmost || masterKeys[e + 1].take(10) != eDate
                val min1mK = if (isStartOfDay) "$sDate 00:00" else sKey
                val max1mK = when {
                    isEndOfRightmost -> "9999-99-99"
                    isEndOfDay -> "$eDate 23:59"
                    else -> eKey
                }
                val set1m = java.util.TreeSet<String>()
                orderedPanels.forEach { p ->
                    p.intradayPoints1m.forEach { pt ->
                        val dt = pt.datetime
                        if (dt.isNotBlank() && dt >= min1mK && dt <= max1mK) {
                            set1m.add(dt)
                        }
                    }
                }
                if (set1m.size >= 2) {
                    set1m.toList() to "1m"
                } else {
                    masterKeys.subList(s, e + 1) to "5m"
                }
            } else {
                masterKeys.subList(s, e + 1) to "5m"
            }
        }
    }

    // Track recently added/removed panels so BOTH enter and exit animate smoothly with AnimatedVisibility!
    var animatedSlotPanels by remember { mutableStateOf(orderedPanels) }
    val activeSymbolSet = remember(orderedPanels) { orderedPanels.map { it.symbol }.toSet() }
    LaunchedEffect(orderedPanels) {
        val newBySym = orderedPanels.associateBy { it.symbol }
        val merged = ArrayList<StockMarketPanel>(orderedPanels.size + animatedSlotPanels.size)
        val seen = HashSet<String>()
        // Keep existing order (including just-removed items briefly so they shrink/fade out smoothly)
        animatedSlotPanels.forEach { old ->
            val fresh = newBySym[old.symbol]
            merged.add(fresh ?: old)
            seen.add(old.symbol)
        }
        // Append newly added panels
        orderedPanels.forEach { p ->
            if (seen.add(p.symbol)) {
                merged.add(p)
            }
        }
        animatedSlotPanels = merged
        val hasExiting = merged.any { it.symbol !in activeSymbolSet }
        if (hasExiting) {
            delay(250L)
            animatedSlotPanels = orderedPanels
        } else {
            animatedSlotPanels = orderedPanels
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Multi-stock toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compactLayout) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "多股纵向同屏",
                        style = PicoTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                        color = AppColors.textPrimary,
                    )
                }
            }
            val adjustOptions = listOf("qfq" to "前复权", "hfq" to "后复权", "none" to "不复权")
            val selectedAdjustIdx = adjustOptions.indexOfFirst { it.first == chartAdjust }.coerceAtLeast(0)
            Row(
                modifier = if (compactLayout) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CapsuleSegGroup(
                    options = periodOptions.map { it.second },
                    selectedIndex = selectedPeriodIdx,
                    onSelect = { idx -> onSelectPeriod(periodOptions[idx].first) },
                )
                if (chartPeriod != "intraday") {
                    CapsuleSegGroup(
                        options = adjustOptions.map { it.second },
                        selectedIndex = selectedAdjustIdx,
                        onSelect = { idx -> onSelectAdjust(adjustOptions[idx].first) },
                    )
                }
            }
        }

        // Top-to-bottom vertical sequence (#1 at top -> #2 below -> #3 further down), each fixed at 312dp height.
        // Only enable vertical scrolling when stacked stocks actually exceed PICO's 1800dp Planar window height limit!
        val activeChromeOverhead = MULTI_STOCK_CHROME_NO_BANNER + if (hasBannerNow) MULTI_STOCK_BANNER_EXTRA else 0.dp
        val totalRequiredHeightDp = activeChromeOverhead +
            MULTI_STOCK_FIXED_CARD_HEIGHT * totalSelected +
            MULTI_STOCK_CARD_GAP * (totalSelected - 1).coerceAtLeast(0)
        val multiScrollState = rememberScrollState()
        val allowVerticalScroll = (totalRequiredHeightDp + verticalBalanceSlotsDp) > PICO_PLANAR_MAX_WINDOW_HEIGHT
        val initialEntrySymbols = remember { orderedPanels.map { it.symbol }.toSet() }
        var prevPanelCount by remember { mutableIntStateOf(totalSelected) }
        LaunchedEffect(allowVerticalScroll) {
            if (!allowVerticalScroll && multiScrollState.value != 0) {
                multiScrollState.scrollTo(0)
            }
        }
        // When adding a new stock beyond the max window height, gently glide existing stocks upward so the newly added stock appears at the bottom!
        LaunchedEffect(totalSelected, allowVerticalScroll) {
            if (totalSelected > prevPanelCount && allowVerticalScroll) {
                delay(110L)
                multiScrollState.animateScrollTo(
                    value = multiScrollState.maxValue,
                    animationSpec = tween(durationMillis = 540, easing = AppleSmoothWindowEasing),
                )
            }
            prevPanelCount = totalSelected
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(state = multiScrollState, enabled = allowVerticalScroll),
            verticalArrangement = Arrangement.spacedBy(MULTI_STOCK_CARD_GAP),
        ) {
            animatedSlotPanels.forEach { p ->
                key(p.symbol) {
                    val isVisibleInMulti = p.symbol in activeSymbolSet
                    val orderRank = (orderedPanels.indexOfFirst { it.symbol == p.symbol }.takeIf { it >= 0 } ?: 0) + 1
                    // Stocks already present when entering multi-stock mode appear cleanly with the unified crossfade (no double-flash);
                    // only newly appended stocks perform the gentle fade-in reveal!
                    var appeared by remember(p.symbol) { mutableStateOf(p.symbol in initialEntrySymbols) }
                    LaunchedEffect(p.symbol) { appeared = true }

                    AnimatedVisibility(
                        visible = appeared && isVisibleInMulti,
                        enter = fadeIn(tween(360, delayMillis = 50, easing = FastOutSlowInEasing)) +
                            scaleIn(
                                initialScale = 0.975f,
                                animationSpec = tween(360, delayMillis = 50, easing = FastOutSlowInEasing),
                            ),
                        exit = fadeOut(tween(220, easing = FastOutSlowInEasing)) +
                            scaleOut(
                                targetScale = 0.975f,
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                            ),
                    ) {
                        AppleMultiStockCell(
                            panel = p,
                            orderRank = orderRank,
                            maVisible = maVisible,
                            compactLayout = compactLayout,
                            onToggleMa = onToggleMa,
                            sharedKeyRange = sharedKeyRange,
                            sharedMasterKeys = visibleMasterKeys,
                            sharedMasterRes = activeMasterRes,
                            onSharedPanByBars = { delta ->
                                val span = (sharedEndIdx - sharedStartIdx).coerceAtLeast(1)
                                val (ns, ne) = clampMasterRange(sharedStartIdx + delta, sharedStartIdx + delta + span)
                                sharedStartIdx = ns
                                sharedEndIdx = ne
                                if (masterKeys.size >= 2) {
                                    userCustomRangeKeys = masterKeys[ns] to masterKeys[ne]
                                }
                            },
                            canRemove = true,
                            onRemoveFromMulti = { onRemoveSymbol(p.symbol) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(MULTI_STOCK_FIXED_CARD_HEIGHT),
                        )
                    }
                }
            }
        }

        // Minimalist Shared Bottom Timeline Scrubber (track + handles only; zero extra labels or preset chips!)
        if (masterSize >= 2) {
            val s = sharedStartIdx.coerceIn(0, masterKeys.lastIndex)
            val e = sharedEndIdx.coerceIn(s, masterKeys.lastIndex)

            StockTimelineRangeSlider(
                sliderIdentity = "${periodIdentity}_$masterSize",
                totalCount = masterSize,
                startIdx = s,
                endIdx = e,
                minWindowBars = minMasterWindow,
                sparkValues = emptyList(),
                isIntraday = isIntraday,
                intradayPointDates = masterPointDates,
                min1mDate = masterMin1mDate,
                showDateLabels = false,
                padLDp = 54.dp,
                padRDp = if (isIntraday) 52.dp else 16.dp,
                onRangeChange = { rawS, rawE ->
                    val (cs, ce) = clampMasterRange(rawS, rawE)
                    sharedStartIdx = cs
                    sharedEndIdx = ce
                    if (masterKeys.size >= 2) {
                        userCustomRangeKeys = masterKeys[cs] to masterKeys[ce]
                    }
                },
            )
        }
    }
}

@Composable
private fun AppleMultiStockCell(
    panel: StockMarketPanel,
    orderRank: Int,
    maVisible: Map<String, Boolean>,
    compactLayout: Boolean = false,
    onToggleMa: (String) -> Unit,
    sharedKeyRange: Pair<String, String>?,
    sharedMasterKeys: List<String>?,
    sharedMasterRes: String = "5m",
    onSharedPanByBars: (Int) -> Unit,
    canRemove: Boolean,
    onRemoveFromMulti: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val q = panel.quote
    val ccy = currencySymbolOf(panel.market, panel.symbol)
    // Frameless canvas presentation matching single-stock view 1:1 (no card backing or box border!)
    Column(
        modifier = modifier
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactLayout) 7.dp else 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0x14FFFFFF))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "#$orderRank",
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textMuted,
                    )
                }
                Text(
                    text = panel.symbol,
                    style = PicoTheme.typography.titleMedium.copy(
                        fontSize = if (compactLayout) 16.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.textPrimary,
                    maxLines = 1,
                )
                Text(
                    text = panel.name,
                    style = PicoTheme.typography.bodyMedium.copy(
                        fontSize = if (compactLayout) 14.5.sp else 16.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = AppColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!compactLayout) {
                    Text(
                        text = exchangeLabelOf(panel.symbol, panel.market, panel.industry),
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                        color = AppColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compactLayout) 7.dp else 10.dp)) {
                if (!compactLayout) {
                    Text(
                        text = "换手 ${fmt2(q?.turnoverPct, suffix = "%")} · 额 ${if (q?.amountWan != null) fmt2(q.amountWan / 10000.0, suffix = "亿") else "--"}",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        color = AppColors.textMuted,
                    )
                }
                Text(
                    text = if (q?.price != null) fmtPriceSmart(q.price, prefix = ccy) else "--",
                    style = PicoTheme.typography.titleMedium.copy(
                        fontSize = if (compactLayout) 16.5.sp else 19.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.textPrimary,
                    maxLines = 1,
                )
                PctPill(pctValue = q?.changePct, compact = true)
                if (canRemove) {
                    SleekPillButton(
                        label = if (compactLayout) "移出" else "移出同屏",
                        small = true,
                        variant = PillVariant.Ghost,
                        onClick = onRemoveFromMulti,
                    )
                }
            }
        }

        // Fixed-height interactive chart synced to the unified shared bottom timeline slider
        InteractiveWebStockChartStage(
            panel = panel,
            maVisible = maVisible,
            onToggleMa = onToggleMa,
            showSlider = false,
            externalKeyRange = sharedKeyRange,
            externalMasterKeys = sharedMasterKeys,
            externalMasterRes = sharedMasterRes,
            onExternalPanByBars = onSharedPanByBars,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
    }
}

/**
 * Compact monochrome two-tier BYOK model selector & single-key config (1:1 parity with Web & Desktop):
 * - Level-1 (`primary`): Gemini, ChatGPT, Claude (brand icons, zero descriptions/colors) + bottom-right `更多 ›`
 * - Level-2 (`more`): Top Harness-Debt warning + DeepSeek, 千问, 火山引擎, Kimi, GLM
 * - Config (`config`): Direct API Key input + `推理与评估主模型` row + `轻量清洗与检索` row + collapsible `高级网关设置` (native web search always enabled).
 */
@Composable
private fun CloudAndByokSettingsOverlay(
    state: WorkbenchUiState,
    onClose: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(1) }
    var pairCode by remember { mutableStateOf("") }
    val cloudUrl by remember { mutableStateOf(state.cloudAccount.baseUrl) }
    val clipboard = LocalClipboardManager.current

    // BYOK two-tier navigation state: "primary" | "more" | "config"
    var byokView by remember { mutableStateOf("primary") }
    var byokOriginView by remember { mutableStateOf("primary") }
    var editingProviderId by remember { mutableStateOf(state.cloudAccount.resolvedProvider.ifBlank { "gemini" }) }

    val allProviders = state.cloudAccount.providers
    val primaryProviders = remember(allProviders) {
        val base = allProviders.filter { it.tier == "primary" }
        if (base.any { it.id == "volcengine" }) base
        else base + allProviders.filter { it.id == "volcengine" }.map { it.copy(tier = "primary") }
    }
    val moreProviders = remember(allProviders) {
        allProviders.filter { it.tier == "more" && it.id != "volcengine" }
    }
    val editingSpec = remember(allProviders, editingProviderId) { state.cloudAccount.findProvider(editingProviderId) }

    var apiKey by remember { mutableStateOf("") }
    var reasoningModel by remember { mutableStateOf("") }
    var fastModel by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var showAdvancedGateway by remember { mutableStateOf(false) }

    fun openProviderConfig(spec: LlmProviderSpec, origin: String) {
        WorkbenchStore.clearSettingsVerifyError()
        editingProviderId = spec.id
        byokOriginView = origin
        val vals = state.cloudAccount.settingsValues
        val configured = state.cloudAccount.isProviderConfigured(spec)
        apiKey = ""
        val rPresetIds = spec.reasoningModels.map { it.id }.toSet()
        val fPresetIds = spec.fastModels.map { it.id }.toSet()
        val savedR = vals[spec.reasoningModelField]?.trim().orEmpty()
        val savedF = vals[spec.fastModelField]?.trim().orEmpty()
        reasoningModel = if (savedR.isNotEmpty() && (savedR in rPresetIds || configured)) {
            savedR
        } else {
            spec.reasoningModels.firstOrNull()?.id.orEmpty()
        }
        fastModel = if (savedF.isNotEmpty() && (savedF in fPresetIds || configured)) {
            savedF
        } else {
            spec.fastModels.firstOrNull()?.id.orEmpty()
        }
        val savedBase = vals[spec.baseUrlField]?.takeIf { it.isNotBlank() } ?: spec.defaultBaseUrl
        baseUrl = savedBase
        showAdvancedGateway = savedBase != spec.defaultBaseUrl
        byokView = "config"
    }

    fun handleByokBack() {
        WorkbenchStore.clearSettingsVerifyError()
        byokView = if (byokView == "config") byokOriginView else "primary"
    }

    val headerTitle = when {
        tab == 0 -> "内测获Token"
        byokView == "more" -> "更多模型"
        byokView == "config" -> editingSpec.name
        else -> "模型和费用"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bgModalBackdrop)
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        val modalShape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .width(460.dp)
                .heightIn(max = 720.dp)
                .clip(modalShape)
                .background(AppColors.bgModal)
                .border(1.dp, AppColors.borderStrong, modalShape)
                .clickable(enabled = false) {},
        ) {
            // Modal Header (`.modal-header`)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (tab == 0) {
                        IconSquareBtn(glyph = "‹", size = 30.dp, onClick = { tab = 1 })
                    } else if (byokView != "primary") {
                        IconSquareBtn(glyph = "‹", size = 30.dp, onClick = ::handleByokBack)
                    }
                    if (tab == 1 && byokView == "config") {
                        XrProviderBrandIcon(providerId = editingSpec.id, size = 18.dp)
                    }
                    Text(
                        text = headerTitle,
                        style = PicoTheme.typography.titleMedium.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Show eye-catching champagne-gold `内测获Token` gift badge ONLY on top-level `模型和费用`
                    if (tab == 1 && byokView == "primary") {
                        val isCloudActive = state.cloudAccount.computeMode == "cloud" && state.cloudAccount.loggedIn
                        val betaShape = RoundedCornerShape(999.dp)
                        Row(
                            modifier = Modifier
                                .clip(betaShape)
                                .background(
                                    Brush.linearGradient(
                                        colors = if (isCloudActive) {
                                            listOf(Color(0x42F5C469), Color(0x26E09A3E))
                                        } else {
                                            listOf(Color(0x33F5C469), Color(0x1AE09A3E))
                                        },
                                    ),
                                )
                                .border(
                                    1.dp,
                                    if (isCloudActive) Color(0xC7F8D48E) else Color(0x8AF2C16C),
                                    betaShape,
                                )
                                .subtleSpatialHover()
                                .clickable { tab = 0 }
                                .padding(horizontal = 11.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            XrBetaGiftIcon(
                                size = 13.5.dp,
                                tint = if (isCloudActive) Color(0xFFFFD88A) else Color(0xFFF6C467),
                            )
                            Text(
                                text = "内测获Token",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.8.sp, fontWeight = FontWeight.SemiBold),
                                color = if (isCloudActive) Color(0xFFFFF3D6) else Color(0xFFFAE3B4),
                            )
                        }
                    }
                    IconSquareBtn(glyph = "✕", size = 30.dp, onClick = onClose)
                }
            }
            EditorialHairline()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (tab == 0) {
                    if (state.cloudAccount.loggedIn) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.bgRail)
                                .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = state.cloudAccount.email,
                                    style = PicoTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                    color = AppColors.textPrimary,
                                )
                                Text(
                                    text = if (state.cloudAccount.balanceCredits <= 0) {
                                        "已登记内测，未来一周请留意邮件邀请获取额度"
                                    } else {
                                        "已启用内测云算力"
                                    },
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                    color = AppColors.textMuted,
                                )
                            }
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${state.cloudAccount.balanceCredits}",
                                    style = PicoTheme.typography.titleLarge.copy(
                                        fontSize = 21.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = AppColors.textPrimary,
                                )
                                Text("点", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            SleekPillButton(
                                label = "退出云端绑定",
                                small = true,
                                variant = PillVariant.Ghost,
                                onClick = { WorkbenchStore.logoutCloud() },
                            )
                        }
                    } else {
                        Text(
                            text = "注册登录，加入内测获得算力额度。\n在桌面或网页端登录后生成 4 位头显配对码：",
                            style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = AppColors.textSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        ) {
                            for (i in 0 until 4) {
                                val ch = pairCode.getOrNull(i)?.toString() ?: "·"
                                val activeSlot = i == pairCode.length
                                val slotShape = RoundedCornerShape(11.dp)
                                Box(
                                    modifier = Modifier
                                        .size(56.dp, 54.dp)
                                        .clip(slotShape)
                                        .background(AppColors.bgInput)
                                        .border(
                                            1.dp,
                                            if (activeSlot) Color(0x45FFFFFF) else AppColors.borderSubtle,
                                            slotShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = ch,
                                        style = PicoTheme.typography.headlineSmall.copy(
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = if (ch == "·") AppColors.textMuted else AppColors.textPrimary,
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            listOf(listOf("1", "2", "3", "4", "5"), listOf("6", "7", "8", "9", "0")).forEach { rowDigits ->
                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    rowDigits.forEach { d ->
                                        SleekPillButton(
                                            label = d,
                                            variant = PillVariant.Dark,
                                            modifier = Modifier.width(52.dp),
                                            onClick = { if (pairCode.length < 4) pairCode += d },
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                SleekPillButton(label = "清空", small = true, variant = PillVariant.Ghost, onClick = { pairCode = "" })
                                SleekPillButton(
                                    label = "退格",
                                    small = true,
                                    variant = PillVariant.Ghost,
                                    onClick = { if (pairCode.isNotEmpty()) pairCode = pairCode.dropLast(1) },
                                )
                                SleekPillButton(
                                    label = "立即绑定",
                                    small = true,
                                    variant = PillVariant.Primary,
                                    enabled = pairCode.length == 4,
                                    onClick = { WorkbenchStore.exchangeXrPairCode(pairCode, cloudUrl) },
                                )
                            }
                        }
                    }
                } else {
                    val isCloudNow = state.cloudAccount.computeMode == "cloud" && state.cloudAccount.loggedIn
                    val activePid = state.cloudAccount.resolvedProvider

                    when (byokView) {
                        "primary" -> {
                            Column {
                                primaryProviders.forEach { spec ->
                                    val configured = state.cloudAccount.isProviderConfigured(spec)
                                    val activeHere = !isCloudNow && activePid == spec.id && configured
                                    XrProviderOptionCard(
                                        spec = spec,
                                        configured = configured,
                                        isActive = activeHere,
                                        onClick = { openProviderConfig(spec, "primary") },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val activeSpec = state.cloudAccount.findProvider(activePid)
                                if (!isCloudNow && activeSpec.tier == "more" && state.cloudAccount.isProviderConfigured(activeSpec)) {
                                    val hintShape = RoundedCornerShape(999.dp)
                                    Row(
                                        modifier = Modifier
                                            .clip(hintShape)
                                            .border(1.dp, Color(0x24FFFFFF), hintShape)
                                            .subtleSpatialHover()
                                            .clickable { openProviderConfig(activeSpec, "more") }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFF4F4F8)),
                                        )
                                        Text(
                                            text = "当前：${activeSpec.name}",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                            color = AppColors.textSecondary,
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.width(4.dp))
                                }

                                val moreShape = RoundedCornerShape(999.dp)
                                Row(
                                    modifier = Modifier
                                        .clip(moreShape)
                                        .border(1.dp, Color(0x22FFFFFF), moreShape)
                                        .subtleSpatialHover()
                                        .clickable {
                                            WorkbenchStore.clearSettingsVerifyError()
                                            byokView = "more"
                                        }
                                        .padding(horizontal = 11.dp, vertical = 4.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = "更多",
                                        style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                        color = Color(0xFFB4B4C0),
                                    )
                                    Text(
                                        text = "→",
                                        style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                        color = AppColors.textMuted,
                                    )
                                }
                            }
                        }

                        "more" -> {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                XrHarnessDebtWarningBanner(text = state.cloudAccount.unrecommendedWarning)
                                Column {
                                    moreProviders.forEachIndexed { idx, spec ->
                                        val configured = state.cloudAccount.isProviderConfigured(spec)
                                        val activeHere = !isCloudNow && activePid == spec.id && configured
                                        XrProviderOptionCard(
                                            spec = spec,
                                            configured = configured,
                                            isActive = activeHere,
                                            showBottomDivider = idx < moreProviders.lastIndex,
                                            onClick = { openProviderConfig(spec, "more") },
                                        )
                                    }
                                }
                            }
                        }

                        else -> {
                            // Minimalist Single-Key Configuration Page (no descriptions, no proxy, native search always on)
                            val configured = state.cloudAccount.isProviderConfigured(editingSpec)
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(13.dp),
                            ) {
                                // 1. Direct API Key Input + Paste
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .height(42.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0x10FFFFFF))
                                            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "API Key",
                                            style = PicoTheme.typography.bodyTiny.copy(
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace,
                                            ),
                                            color = AppColors.textSecondary,
                                        )
                                    }
                                    TextField(
                                        value = apiKey,
                                        onValueChange = { apiKey = it },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp),
                                        placeholder = {
                                            Text(
                                                if (configured) "已保存（${state.cloudAccount.settingsValues[editingSpec.apiKeyField].orEmpty()}），留空不变"
                                                else editingSpec.keyPlaceholder
                                            )
                                        },
                                    )
                                    SleekPillButton(
                                        label = "粘贴",
                                        small = true,
                                        variant = PillVariant.Dark,
                                        modifier = Modifier.height(42.dp),
                                        onClick = {
                                            clipboard.getText()?.text?.trim()?.let { if (it.isNotEmpty()) apiKey = it }
                                        },
                                    )
                                }

                                // 2. Row 1: 推理与评估
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "推理与评估",
                                        style = PicoTheme.typography.bodyTiny,
                                        color = AppColors.textSecondary,
                                    )
                                    if (editingSpec.reasoningModels.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            editingSpec.reasoningModels.forEach { opt ->
                                                val cleanLabel = opt.label.replace(Regex("\\s*[（(][^）)]*[）)]\\s*"), "").ifBlank { opt.id }
                                                XrPresetModelChip(
                                                    label = cleanLabel,
                                                    selected = reasoningModel.trim() == opt.id,
                                                    onClick = { reasoningModel = opt.id },
                                                )
                                            }
                                        }
                                    }
                                    TextField(
                                        value = reasoningModel,
                                        onValueChange = { reasoningModel = it },
                                        modifier = Modifier.fillMaxWidth().height(40.dp),
                                        placeholder = { Text("输入模型 ID") },
                                    )
                                }

                                // 3. Row 2: 清洗与检索
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "清洗与检索",
                                        style = PicoTheme.typography.bodyTiny,
                                        color = AppColors.textSecondary,
                                    )
                                    if (editingSpec.fastModels.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            editingSpec.fastModels.forEach { opt ->
                                                val cleanLabel = opt.label.replace(Regex("\\s*[（(][^）)]*[）)]\\s*"), "").ifBlank { opt.id }
                                                XrPresetModelChip(
                                                    label = cleanLabel,
                                                    selected = fastModel.trim() == opt.id,
                                                    onClick = { fastModel = opt.id },
                                                )
                                            }
                                        }
                                    }
                                    TextField(
                                        value = fastModel,
                                        onValueChange = { fastModel = it },
                                        modifier = Modifier.fillMaxWidth().height(40.dp),
                                        placeholder = { Text("输入轻量检索模型 ID") },
                                    )
                                }

                                // 4. Collapsible 高级网关设置 (dashed editorial rule, no parentheses)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
                                        drawLine(
                                            color = Color(0x1CFFFFFF),
                                            start = Offset(0f, 0f),
                                            end = Offset(size.width, 0f),
                                            strokeWidth = size.height,
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { showAdvancedGateway = !showAdvancedGateway }
                                            .padding(vertical = 2.dp, horizontal = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = if (showAdvancedGateway) "▾" else "▸",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                            color = AppColors.textMuted,
                                        )
                                        Text(
                                            text = "高级网关设置",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                                            color = AppColors.textMuted,
                                        )
                                    }
                                    if (showAdvancedGateway) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("API Base URL", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                            TextField(
                                                value = baseUrl,
                                                onValueChange = { baseUrl = it },
                                                modifier = Modifier.fillMaxWidth().height(40.dp),
                                                placeholder = { Text(editingSpec.defaultBaseUrl) },
                                            )
                                        }
                                    }
                                }

                                if (!state.settingsVerifyError.isNullOrBlank()) {
                                    val errShape = RoundedCornerShape(10.dp)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(errShape)
                                            .background(Color(0x22E25352))
                                            .border(1.dp, AppColors.bullRedBorder, errShape)
                                            .padding(11.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "连接验证失败",
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                            color = AppColors.bullRed,
                                        )
                                        Text(
                                            text = state.settingsVerifyError,
                                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                            color = AppColors.textPrimary,
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SleekPillButton(
                                            label = "取消",
                                            small = true,
                                            variant = PillVariant.Ghost,
                                            enabled = !state.verifyingSettings,
                                            onClick = onClose,
                                        )
                                        SleekPillButton(
                                            label = if (state.verifyingSettings) "验证连接中..." else "保存并启用",
                                            small = true,
                                            variant = PillVariant.Primary,
                                            enabled = !state.verifyingSettings,
                                            onClick = {
                                                WorkbenchStore.verifyAndSaveProviderSettings(
                                                    spec = editingSpec,
                                                    apiKey = apiKey,
                                                    reasoningModel = reasoningModel,
                                                    fastModel = fastModel,
                                                    baseUrl = baseUrl,
                                                )
                                            },
                                        )
                                    }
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
private fun XrBetaGiftIcon(
    size: Dp = 14.dp,
    tint: Color = Color(0xFFF6C467),
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.092f
        // Gift lid
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.13f, h * 0.34f),
            size = Size(w * 0.74f, h * 0.17f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
            style = Stroke(width = sw),
        )
        // Gift body
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.20f, h * 0.51f),
            size = Size(w * 0.60f, h * 0.36f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = Stroke(width = sw),
        )
        // Vertical ribbon
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.34f),
            end = Offset(w * 0.50f, h * 0.87f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        // Twin ribbon bow loops on top
        drawCircle(
            color = tint,
            radius = w * 0.11f,
            center = Offset(w * 0.39f, h * 0.23f),
            style = Stroke(width = sw * 0.92f),
        )
        drawCircle(
            color = tint,
            radius = w * 0.11f,
            center = Offset(w * 0.61f, h * 0.23f),
            style = Stroke(width = sw * 0.92f),
        )
    }
}

@Composable
private fun XrHarnessDebtWarningBanner(
    text: String,
) {
    val shape = RoundedCornerShape(15.dp)
    val cleanProse = remember(text) { text.replace(Regex("^不建议[：:]\\s*"), "") }
    val pillShape = RoundedCornerShape(999.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0x0EE25E5C))
            .drawBehind {
                // Tactile -45° micro-pinstripe diagonal hatch texture
                val step = 9.dp.toPx()
                val diagSpan = size.width + size.height
                var x = -size.height
                while (x <= diagSpan) {
                    drawLine(
                        color = Color(0x0EEE807E),
                        start = Offset(x, size.height),
                        end = Offset(x + size.height, 0f),
                        strokeWidth = 1.dp.toPx(),
                    )
                    x += step
                }
            }
            .border(1.dp, Color(0x3DE87674), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "⊘ ADVISORY",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = Color(0xFFD88D8C),
            )
            Text(
                text = "TIER · 02",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = Color(0xBBD88D8C),
            )
        }

        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("高自主推演", "抗幻觉受限").forEach { tag ->
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(Color(0x56181213))
                        .border(1.dp, Color(0x57EC8684), pillShape)
                        .padding(horizontal = 9.dp, vertical = 2.5.dp),
                ) {
                    Text(
                        text = tag,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.8.sp, fontWeight = FontWeight.Medium),
                        color = Color(0xFFEFB2B1),
                    )
                }
            }
        }

        Text(
            text = "不建议",
            modifier = Modifier.padding(top = 10.dp),
            style = PicoTheme.typography.titleMedium.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = Color(0xFFFCE4E3),
        )

        Text(
            text = cleanProse,
            modifier = Modifier.padding(top = 5.dp),
            style = PicoTheme.typography.bodySmall.copy(
                fontSize = 12.2.sp,
                fontWeight = FontWeight.Normal,
            ),
            color = Color(0xFFE2A7A6),
        )

        Canvas(
            modifier = Modifier
                .padding(top = 11.dp)
                .fillMaxWidth()
                .height(1.dp),
        ) {
            drawLine(
                color = Color(0x38E87A78),
                start = Offset(0f, 0f),
                end = Offset(size.width, 0f),
                strokeWidth = size.height,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
            )
        }
    }
}

@Composable
private fun XrProviderBrandIcon(
    providerId: String,
    size: Dp = 18.dp,
    tint: Color = Color(0xFFE6E6EE),
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val sw = w * 0.085f
        when (providerId) {
            "gemini" -> {
                // 4-point concave Gemini sparkle star
                val p = Path().apply {
                    moveTo(cx, h * 0.08f)
                    cubicTo(cx, cy * 0.92f, w * 0.54f, cy, w * 0.92f, cy)
                    cubicTo(w * 0.54f, cy, cx, h * 0.54f, cx, h * 0.92f)
                    cubicTo(cx, h * 0.54f, cx * 0.92f, cy, w * 0.08f, cy)
                    cubicTo(cx * 0.92f, cy, cx, cy * 0.92f, cx, h * 0.08f)
                    close()
                }
                drawPath(p, color = tint)
            }
            "chatgpt" -> {
                // OpenAI 6-petal interwoven hexagonal knot
                val rOuter = w * 0.24f
                val rOrbit = w * 0.17f
                for (i in 0 until 6) {
                    val ang = Math.toRadians((i * 60.0) - 30.0)
                    val ox = cx + (cos(ang) * rOrbit).toFloat()
                    val oy = cy + (sin(ang) * rOrbit).toFloat()
                    drawCircle(
                        color = tint,
                        radius = rOuter,
                        center = Offset(ox, oy),
                        style = Stroke(width = sw * 0.92f),
                    )
                }
            }
            "claude" -> {
                // Anthropic 12-ray sunburst spark
                val rInner = w * 0.14f
                val rLong = w * 0.42f
                val rShort = w * 0.35f
                for (i in 0 until 12) {
                    val ang = Math.toRadians(i * 30.0)
                    val rEnd = if (i % 2 == 0) rLong else rShort
                    drawLine(
                        color = tint,
                        start = Offset(cx + (cos(ang) * rInner).toFloat(), cy + (sin(ang) * rInner).toFloat()),
                        end = Offset(cx + (cos(ang) * rEnd).toFloat(), cy + (sin(ang) * rEnd).toFloat()),
                        strokeWidth = sw,
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(color = tint, radius = w * 0.085f, center = Offset(cx, cy))
            }
            "deepseek" -> {
                // Whale arc + eye
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.56f)
                    cubicTo(w * 0.14f, h * 0.30f, w * 0.58f, h * 0.22f, w * 0.78f, h * 0.46f)
                    lineTo(w * 0.92f, h * 0.38f)
                    lineTo(w * 0.85f, h * 0.58f)
                    cubicTo(w * 0.82f, h * 0.74f, w * 0.58f, h * 0.78f, w * 0.34f, h * 0.76f)
                    cubicTo(w * 0.20f, h * 0.75f, w * 0.14f, h * 0.66f, w * 0.14f, h * 0.56f)
                    close()
                }
                drawPath(p, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
                drawCircle(color = tint, radius = w * 0.05f, center = Offset(w * 0.35f, h * 0.48f))
            }
            "qwen" -> {
                // Hexagon + inner triangle
                val hex = Path().apply {
                    for (i in 0 until 6) {
                        val a = Math.toRadians(i * 60.0 - 90.0)
                        val px = cx + (cos(a) * w * 0.40f).toFloat()
                        val py = cy + (sin(a) * h * 0.40f).toFloat()
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    close()
                }
                val tri = Path().apply {
                    moveTo(cx, h * 0.27f)
                    lineTo(w * 0.70f, h * 0.62f)
                    lineTo(w * 0.30f, h * 0.62f)
                    close()
                }
                drawPath(hex, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
                drawPath(tri, color = tint, style = Stroke(width = sw * 0.9f, join = StrokeJoin.Round))
            }
            "volcengine" -> {
                // Doubao minimalist rounded face + eyes + smile + sprout
                drawCircle(
                    color = tint,
                    radius = w * 0.35f,
                    center = Offset(cx, h * 0.52f),
                    style = Stroke(width = sw),
                )
                drawCircle(color = tint, radius = w * 0.045f, center = Offset(w * 0.39f, h * 0.47f))
                drawCircle(color = tint, radius = w * 0.045f, center = Offset(w * 0.61f, h * 0.47f))
                drawArc(
                    color = tint,
                    startAngle = 25f,
                    sweepAngle = 130f,
                    useCenter = false,
                    topLeft = Offset(w * 0.38f, h * 0.46f),
                    size = Size(w * 0.24f, h * 0.20f),
                    style = Stroke(width = sw * 0.9f, cap = StrokeCap.Round),
                )
                drawLine(
                    color = tint,
                    start = Offset(cx, h * 0.17f),
                    end = Offset(w * 0.63f, h * 0.10f),
                    strokeWidth = sw * 0.9f,
                    cap = StrokeCap.Round,
                )
            }
            "kimi" -> {
                // Crescent arc + orbit dot
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 250f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                )
                drawCircle(color = tint, radius = w * 0.065f, center = Offset(w * 0.73f, h * 0.28f))
            }
            else -> {
                // GLM rounded square + Z glyph
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                    style = Stroke(width = sw),
                )
                val z = Path().apply {
                    moveTo(w * 0.35f, h * 0.36f)
                    lineTo(w * 0.65f, h * 0.36f)
                    lineTo(w * 0.35f, h * 0.64f)
                    lineTo(w * 0.65f, h * 0.64f)
                }
                drawPath(z, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
private fun XrProviderOptionCard(
    spec: LlmProviderSpec,
    configured: Boolean,
    isActive: Boolean,
    showBottomDivider: Boolean = true,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .subtleSpatialHover()
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                XrProviderBrandIcon(
                    providerId = spec.id,
                    size = 18.dp,
                    tint = if (isActive) Color.White else Color(0xFFD8D8E2),
                )
                Text(
                    text = spec.name,
                    style = PicoTheme.typography.titleSmall.copy(
                        fontSize = 15.5.sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = if (isActive) Color.White else Color(0xFFEDEDF3),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isActive || configured) {
                    val pillShape = RoundedCornerShape(999.dp)
                    Row(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(if (isActive) Color(0x0EFFFFFF) else Color.Transparent)
                            .border(
                                1.dp,
                                if (isActive) Color(0x47FFFFFF) else Color(0x21FFFFFF),
                                pillShape,
                            )
                            .padding(horizontal = 9.dp, vertical = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isActive) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFF4F4F8)),
                            )
                        }
                        Text(
                            text = if (isActive) "已启用" else "已配置",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = if (isActive) Color(0xFFF4F4F8) else Color(0xFF9E9EAA),
                        )
                    }
                }
                Text(
                    text = "→",
                    style = PicoTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = Color(0xFF7A7A86),
                )
            }
        }
        if (showBottomDivider) {
            EditorialHairline()
        }
    }
}

@Composable
private fun XrPresetModelChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) Color(0x22FFFFFF) else Color(0x0DFFFFFF))
            .border(1.dp, if (selected) Color(0x45FFFFFF) else AppColors.borderSubtle, shape)
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                fontFamily = FontFamily.Monospace,
            ),
            color = if (selected) AppColors.textPrimary else AppColors.textSecondary,
        )
    }
}

/**
 * Ported from `#modal-quick-trade` (`index.html` lines 730-775 & `styles.css` lines 1945-1986):
 * `.trade-type-tabs` (`买入` crimson soft / `卖出` emerald soft / `期初`) + board-aware lot steppers.
 */
@Composable
private fun QuickTradeStepperOverlay(
    symbol: String,
    stockName: String,
    minLot: Int,
    currentPrice: Double,
    sellableShares: Double,
    onClose: () -> Unit,
) {
    val tradeTypes = listOf("BUY" to "买入", "SELL" to "卖出", "INIT" to "期初")
    var typeIdx by remember { mutableIntStateOf(0) }
    var shares by remember { mutableIntStateOf(minLot) }
    var priceText by remember { mutableStateOf(if (currentPrice > 0) String.format(Locale.US, "%.2f", currentPrice) else "10.00") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bgModalBackdrop)
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .width(500.dp)
                .clip(shape)
                .background(AppColors.bgModal)
                .border(1.dp, AppColors.borderStrong, shape)
                .clickable(enabled = false) {},
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "⚡ 极速记一笔 · $stockName ($symbol)",
                    style = PicoTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    color = AppColors.textPrimary,
                )
                IconSquareBtn(glyph = "✕", size = 28.dp, onClick = onClose)
            }
            EditorialHairline()

            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // `.trade-type-tabs`
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tradeTypes.forEachIndexed { idx, (code, lbl) ->
                        val active = typeIdx == idx
                        val tabShape = RoundedCornerShape(8.dp)
                        val bg = when {
                            active && code == "BUY" -> AppColors.bullRedSoft
                            active && code == "SELL" -> AppColors.bearGreenSoft
                            active -> AppColors.bgCardActive
                            else -> AppColors.bgInput
                        }
                        val bd = when {
                            active && code == "BUY" -> AppColors.bullRedBorder
                            active && code == "SELL" -> AppColors.bearGreenBorder
                            active -> AppColors.borderStrong
                            else -> AppColors.borderSubtle
                        }
                        val fg = when {
                            active && code == "BUY" -> AppColors.bullRed
                            active && code == "SELL" -> AppColors.bearGreen
                            active -> AppColors.textPrimary
                            else -> AppColors.textSecondary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(tabShape)
                                .background(bg)
                                .border(1.dp, bd, tabShape)
                                .subtleSpatialHover()
                                .clickable { typeIdx = idx }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = lbl,
                                style = PicoTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                color = fg,
                            )
                        }
                    }
                }

                Text(
                    text = "成交股数（最小单位 $minLot 股 · 当前 T+1 可卖 ${sellableShares.toInt()} 股）",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                    color = AppColors.textSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SleekPillButton(
                        label = "-$minLot",
                        small = true,
                        modifier = Modifier.height(40.dp),
                        onClick = { shares = (shares - minLot).coerceAtLeast(minLot) },
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AppColors.bgInput)
                            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$shares 股",
                            style = PicoTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                    }
                    SleekPillButton(label = "+$minLot", small = true, modifier = Modifier.height(40.dp), onClick = { shares += minLot })
                    SleekPillButton(label = "+${minLot * 5}", small = true, modifier = Modifier.height(40.dp), onClick = { shares += minLot * 5 })
                    if (tradeTypes[typeIdx].first == "SELL" && sellableShares >= minLot) {
                        SleekPillButton(
                            label = "全卖",
                            small = true,
                            variant = PillVariant.Ghost,
                            modifier = Modifier.height(40.dp),
                            onClick = { shares = sellableShares.toInt() },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "成交价格",
                        style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = AppColors.textSecondary,
                    )
                    SleekPillButton(
                        label = "-0.10",
                        small = true,
                        modifier = Modifier.height(44.dp),
                        onClick = {
                            val p = priceText.toDoubleOrNull() ?: currentPrice
                            priceText = String.format(Locale.US, "%.2f", (p - 0.10).coerceAtLeast(0.01))
                        },
                    )
                    TextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                    )
                    SleekPillButton(
                        label = "+0.10",
                        small = true,
                        modifier = Modifier.height(44.dp),
                        onClick = {
                            val p = priceText.toDoubleOrNull() ?: currentPrice
                            priceText = String.format(Locale.US, "%.2f", p + 0.10)
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    SleekPillButton(label = "取消", small = true, variant = PillVariant.Ghost, onClick = onClose)
                    SleekPillButton(
                        label = "确认记入台账",
                        small = true,
                        variant = PillVariant.Primary,
                        onClick = {
                            val p = priceText.toDoubleOrNull() ?: currentPrice
                            WorkbenchStore.recordTrade(
                                symbol = symbol,
                                tradeType = tradeTypes[typeIdx].first,
                                shares = shares.toDouble(),
                                price = p,
                            )
                        },
                    )
                }
            }
        }
    }
}
