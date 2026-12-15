package com.aenua.lightsout.xr.ui.windows

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aenua.lightsout.xr.*
import com.aenua.lightsout.xr.model.DebateRunSnap
import com.aenua.lightsout.xr.model.NearStageState
import com.aenua.lightsout.xr.model.StockMarketPanel
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.state.WorkbenchUiState
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.charts.InteractiveWebStockChartStage
import com.aenua.lightsout.xr.ui.charts.StockTimelineRangeSlider
import com.aenua.lightsout.xr.ui.components.*
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SINGLE_STOCK_WINDOW_HEIGHT = 820.dp
private val PICO_PLANAR_MAX_WINDOW_HEIGHT = 1800.dp
private val MULTI_STOCK_FIXED_CARD_HEIGHT = 312.dp
private val MULTI_STOCK_CARD_GAP = 12.dp
private val MULTI_STOCK_CHROME_OVERHEAD = 192.dp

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

    // Dynamic window height growth when stacking multiple fixed-height stock charts top-to-bottom
    // (clamped cleanly to PICO OS 6 Planar WindowContainer system max height = 1800 dp / 3600 px)
    val selectedCount = state.selectedSymbols.size.coerceAtLeast(1)
    val desiredWindowHeightDp = if (selectedCount <= 1) {
        SINGLE_STOCK_WINDOW_HEIGHT
    } else {
        (MULTI_STOCK_CHROME_OVERHEAD +
            MULTI_STOCK_FIXED_CARD_HEIGHT * selectedCount +
            MULTI_STOCK_CARD_GAP * (selectedCount - 1)
            ).coerceIn(SINGLE_STOCK_WINDOW_HEIGHT, PICO_PLANAR_MAX_WINDOW_HEIGHT)
    }
    var hadMultiExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(selectedCount, desiredWindowHeightDp) {
        if (selectedCount > 1 || hadMultiExpanded) {
            hadMultiExpanded = selectedCount > 1
            val currentWidthDp = configuration.screenWidthDp.dp
                .let { if (it >= 920.dp) it else 1280.dp }
                .coerceIn(920.dp, 2700.dp)
            val widthPx = with(density) { currentWidthDp.roundToPx() }
            val heightPx = with(density) { desiredWindowHeightDp.roundToPx() }
            runCatching {
                SpatialContainerUtils.resizeCurrentWindowContainer(activity ?: localContext, widthPx, heightPx)
            }
        }
    }

    // Synchronously close Left Watchlist, Right News, Debate Workbench, Report, Widget Catalog, and Stage
    // whenever the primary Center Market Window is closed by the user.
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

    // Automatically unfold Left Watchlist + Right News in Shared Space on app launch (Tab 1 `自选` default; NO workbench open!)
    LaunchedEffect(Unit) {
        if (WorkbenchStore.consumeInitialSideWindowsAutoOpen()) {
            delay(150L)
            navigator.openWindowContainer(CONTAINER_LEFT_WATCHLIST, tag = TAG_LEFT_WATCHLIST)
            navigator.openWindowContainer(CONTAINER_RIGHT_NEWS, tag = TAG_RIGHT_NEWS)
            WorkbenchStore.setMultiWindowExpanded(true)
        }
    }

    fun toggleMultiWindows() {
        if (!state.multiWindowExpanded) {
            navigator.openWindowContainer(CONTAINER_LEFT_WATCHLIST, tag = TAG_LEFT_WATCHLIST)
            navigator.openWindowContainer(CONTAINER_RIGHT_NEWS, tag = TAG_RIGHT_NEWS)
            WorkbenchStore.setMultiWindowExpanded(true)
        } else {
            navigator.closeWindowContainer(CONTAINER_LEFT_WATCHLIST, tag = TAG_LEFT_WATCHLIST)
            navigator.closeWindowContainer(CONTAINER_RIGHT_NEWS, tag = TAG_RIGHT_NEWS)
            WorkbenchStore.setMultiWindowExpanded(false)
        }
    }

    fun openRightNewsOnly() {
        if (!state.multiWindowExpanded) {
            navigator.openWindowContainer(CONTAINER_LEFT_WATCHLIST, tag = TAG_LEFT_WATCHLIST)
            navigator.openWindowContainer(CONTAINER_RIGHT_NEWS, tag = TAG_RIGHT_NEWS)
            WorkbenchStore.setMultiWindowExpanded(true)
        }
    }

    // Floating Charcoal-Dark Spatial Top Tab Bar (`Augment`) right above the top-center outer edge of CenterMarketWindow
    Augment(
        anchor = NormalizedPoint3D(0.5f, 0f, 0f),
        alignment = AugmentContentAlignment.BottomCenter,
        offset = DpOffset3D(0.dp, (-12).dp, 4.dp),
    ) {
        SpatialDarkTopTabBar(
            activeTab = state.activeTopTab,
            isDebateRunning = state.activeDebateRun?.status == "RUNNING",
            anchoredWidgetCount = state.spatialWidgets.size,
            onSelectTab = { tab ->
                when (tab) {
                    SpatialTopTab.WATCHLIST -> WorkbenchStore.switchToWatchlistTab(navigator)
                    SpatialTopTab.DEBATE -> WorkbenchStore.switchToDebateImmersiveTab(navigator)
                    SpatialTopTab.WIDGETS -> WorkbenchStore.switchToSpatialWidgetsTab(navigator)
                }
            },
        )
    }

    AppleDarkWindowShell(backgroundColor = AppColors.bgCanvas) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Original `.window-topbar`: Expandable Indices Strip + Compute Pill + Quiet Controls
            OriginalWindowTopBar(
                state = state,
                onToggleIndices = { WorkbenchStore.toggleIndicesExpanded() },
                onToggleMultiWindows = ::toggleMultiWindows,
                onRefresh = { WorkbenchStore.refreshWatchlist(silent = false) },
                onOpenSettings = { WorkbenchStore.setShowSettingsModal(true) },
            )

            EditorialHairline()

            // Optional Slim Status Banner
            val bannerText = state.busyActionLabel ?: state.statusBanner
            if (!bannerText.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x1760A5FA))
                        .padding(horizontal = 28.dp, vertical = 7.dp),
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

            // 2. Main Detail / Multi-Stock Canvas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 30.dp, vertical = 16.dp),
            ) {
                val panels = state.marketPanels
                when {
                    !state.initialized || (state.loadingMarket && panels.isEmpty()) -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "正在同步 45 源盘面数据...",
                                style = PicoTheme.typography.bodyMedium,
                                color = AppColors.textSecondary,
                            )
                        }
                    }
                    panels.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            SleekPillButton(
                                label = "+ 添加自选股票",
                                variant = PillVariant.Primary,
                                onClick = ::toggleMultiWindows,
                            )
                        }
                    }
                    panels.size == 1 -> {
                        OriginalSingleStockDetailCanvas(
                            panel = panels[0],
                            state = state,
                            onOpenNews = ::openRightNewsOnly,
                            onRecordTrade = { WorkbenchStore.openTradeModal(panels[0].symbol) },
                        )
                    }
                    else -> {
                        MultiStockWorkspaceView(
                            panels = panels,
                            state = state,
                        )
                    }
                }
            }
        }

        // 3. Modals (`#modal-settings` & `#modal-quick-trade` Apple-Stocks Dark Style)
        if (state.showSettingsModal) {
            CloudAndByokSettingsOverlay(
                state = state,
                onClose = { WorkbenchStore.setShowSettingsModal(false) },
            )
        }
        state.showTradeModalSymbol?.let { sym ->
            val targetPanel = state.marketPanels.firstOrNull { it.symbol == sym }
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

/**
 * Ported from `.window-topbar` (`index.html` lines 15-64):
 * Leftward expandable `上证` benchmark index vstack card + compute mode emblem + quiet right window controls.
 */
@Composable
private fun OriginalWindowTopBar(
    state: WorkbenchUiState,
    onToggleIndices: () -> Unit,
    onToggleMultiWindows: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val sh = state.benchmarks.firstOrNull()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF19191B))
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: Benchmark Index VStack Trigger + Expanded Strip + Compute Emblem
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            // `上证` VStack Card (`.idx-vstack-card`)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x0AFFFFFF))
                    .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(8.dp))
                    .spatialHoverEffect()
                    .clickable(onClick = onToggleIndices)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(AppColors.bearGreen)
                        )
                        Text(
                            text = sh?.name ?: "上证",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                            color = AppColors.textMuted,
                        )
                        Text(
                            text = if (state.indicesExpanded) "‹" else "›",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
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
                                fontSize = 13.sp,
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

            // Expanded Indices Strip (`深证`, `创业板`, `科创50`)
            if (state.indicesExpanded && state.benchmarks.size > 1) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    state.benchmarks.drop(1).forEach { idx ->
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = idx.name,
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                                color = AppColors.textMuted,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    text = fmt2(idx.price),
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = AppColors.textPrimary,
                                )
                                Text(
                                    text = fmt2(idx.changePct, signed = true, suffix = "%"),
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 11.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = AppColors.signedColor(idx.changePct, AppColors.textSecondary),
                                )
                            }
                        }
                    }
                }
            }

            // Subtle vertical divider
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(22.dp)
                    .background(AppColors.borderSubtle)
            )

            // `.beta-brand-btn` Diamond Compute / Token Pill (`index.html` lines 432-438)
            val isCloud = state.cloudAccount.loggedIn
            val computeText = when {
                isCloud -> "◆ 算力 ${state.cloudAccount.balanceCredits} 点"
                state.cloudAccount.hasGeminiKey -> "◆ BYOK 已就绪"
                else -> "◆ 配置模型 / 配对"
            }
            SleekPillButton(
                label = computeText,
                small = true,
                capsule = true,
                variant = if (isCloud) PillVariant.BlueSoft else PillVariant.Ghost,
                onClick = onOpenSettings,
            )
        }

        // Right: Side-Rail Toggle + Quiet Window Icon Controls (Primary Spatial Tabs sit in the floating Augment bar above)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SleekPillButton(
                label = if (state.multiWindowExpanded) "收起左右栏" else "展开左右栏",
                small = true,
                variant = if (state.multiWindowExpanded) PillVariant.Dark else PillVariant.Primary,
                onClick = onToggleMultiWindows,
                modifier = Modifier.semantics { contentDescription = "切换左右自选与资讯窗口" },
            )
            IconSquareBtn(glyph = "↻", size = 30.dp, onClick = onRefresh)
            IconSquareBtn(glyph = "⚙", size = 30.dp, onClick = onOpenSettings)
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
    state: WorkbenchUiState,
    onOpenNews: () -> Unit,
    onRecordTrade: () -> Unit,
) {
    val q = panel.quote
    val periodOptions = listOf("intraday" to "分时", "day" to "日线", "week" to "周线", "month" to "月线")
    val selectedPeriodIdx = periodOptions.indexOfFirst { it.first == state.chartPeriod }.coerceAtLeast(0)
    val adjustOptions = listOf("qfq" to "前复权", "hfq" to "后复权", "none" to "不复权")
    val selectedAdjustIdx = adjustOptions.indexOfFirst { it.first == state.chartAdjust }.coerceAtLeast(0)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. `.stock-hero`: Code (28sp) + Name (20sp secondary) + Exchange subtitle + Quiet Icon Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = panel.symbol,
                        style = PicoTheme.typography.headlineMedium.copy(
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                    )
                    Text(
                        text = panel.name,
                        style = PicoTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = AppColors.textSecondary,
                    )
                }
                Text(
                    text = exchangeLabelOf(panel.symbol, panel.market, panel.industry),
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                    color = AppColors.textMuted,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconSquareBtn(glyph = "讯", size = 30.dp, onClick = onOpenNews)
                IconSquareBtn(glyph = "✎", size = 30.dp, onClick = onRecordTrade)
            }
        }

        val ccy = currencySymbolOf(panel.market, panel.symbol)
        // 2. `.price-bar`: Big Price + Signed Delta + PctPill + Capsule Period Selector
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
                    onSelect = { idx -> WorkbenchStore.setChartPeriod(periodOptions[idx].first) },
                )
                if (state.chartPeriod != "intraday") {
                    CapsuleSegGroup(
                        options = adjustOptions.map { it.second },
                        selectedIndex = selectedAdjustIdx,
                        onSelect = { idx -> WorkbenchStore.setChartAdjust(adjustOptions[idx].first) },
                    )
                }
            }
        }

        // 3 & 4. Full Web-Parity Interactive Chart + Live OHLCV/MA Bar + Bottom Draggable Range/Cycle Slider
        InteractiveWebStockChartStage(
            panel = panel,
            maVisible = state.maVisible,
            onToggleMa = { WorkbenchStore.toggleMaVisible(it) },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        // 5. Condensed Single-Row Strips (`关键指标` + `我的持仓`)
        val amountYi = if (q?.amountWan != null) fmt2(q.amountWan / 10000.0, suffix = "亿") else "--"
        val chipRatio = if (panel.chips.available && panel.chips.profitRatioPct != null) {
            fmt2(panel.chips.profitRatioPct, suffix = "%")
        } else "--"
        CompactMetricStripRow(
            title = "关键指标",
            items = listOf(
                Triple("今开", fmt2(q?.open), AppColors.textPrimary),
                Triple("最高", fmt2(q?.high), AppColors.bullRed),
                Triple("最低", fmt2(q?.low), AppColors.bearGreen),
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
            val limitLabel = if (panel.limitPct <= 0) "无涨跌幅限制" else "±${panel.limitPct}%"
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
    state: WorkbenchUiState,
) {
    val periodOptions = listOf("intraday" to "分时", "day" to "日线", "week" to "周线", "month" to "月线")
    val selectedPeriodIdx = periodOptions.indexOfFirst { it.first == state.chartPeriod }.coerceAtLeast(0)
    val bySymbol = remember(panels) { panels.associateBy { it.symbol } }
    val orderedPanels = remember(panels, state.selectedSymbols) {
        state.selectedSymbols.mapNotNull { bySymbol[it] }.ifEmpty { panels }
    }
    val totalSelected = orderedPanels.size
    val isIntraday = state.chartPeriod == "intraday"

    // Build chronological union master timeline across all stacked panels so 1 shared slider syncs every stock!
    val masterKeys = remember(orderedPanels, isIntraday) {
        val set = java.util.TreeSet<String>()
        orderedPanels.forEach { p ->
            if (isIntraday) {
                val bb = when {
                    p.intradayPoints5m.isNotEmpty() -> p.intradayPoints5m
                    p.intradayPoints1m.isNotEmpty() -> p.intradayPoints1m
                    else -> p.intradayPoints
                }
                bb.forEach { pt -> if (pt.datetime.isNotBlank()) set.add(pt.datetime) }
            } else {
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
        else orderedPanels.mapNotNull { it.intradayDates1m.firstOrNull() }.minOrNull()
    }
    val masterSparkValues = remember(orderedPanels, masterKeys, isIntraday) {
        val refPanel = orderedPanels.firstOrNull()
        if (refPanel == null || masterKeys.isEmpty()) {
            emptyList()
        } else if (isIntraday) {
            val bb = when {
                refPanel.intradayPoints5m.isNotEmpty() -> refPanel.intradayPoints5m
                refPanel.intradayPoints1m.isNotEmpty() -> refPanel.intradayPoints1m
                else -> refPanel.intradayPoints
            }
            val map = bb.associate { it.datetime to it.price }
            var lastP = bb.firstOrNull()?.price ?: 0.0
            masterKeys.map { k ->
                val v = map[k]
                if (v != null) {
                    lastP = v
                    v
                } else lastP
            }
        } else {
            val map = refPanel.bars.associate { it.date to it.close }
            var lastC = refPanel.bars.firstOrNull()?.close ?: 0.0
            masterKeys.map { k ->
                val v = map[k]
                if (v != null) {
                    lastC = v
                    v
                } else lastC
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
        val win = when (state.chartPeriod) {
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

    val sharedSliderId = "shared_${state.chartPeriod}_${state.chartAdjust}_$masterSize"
    var sharedStartIdx by remember(sharedSliderId) { mutableIntStateOf(defaultMasterRange().first) }
    var sharedEndIdx by remember(sharedSliderId) { mutableIntStateOf(defaultMasterRange().second) }

    val sharedKeyRange: Pair<String, String>? = remember(masterKeys, sharedStartIdx, sharedEndIdx) {
        if (masterKeys.size < 2) null
        else {
            val s = sharedStartIdx.coerceIn(0, masterKeys.lastIndex)
            val e = sharedEndIdx.coerceIn(s, masterKeys.lastIndex)
            masterKeys[s] to masterKeys[e]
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "多股纵向同屏",
                    style = PicoTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = AppColors.textPrimary,
                )
                Text(
                    text = "从上至下依次展示 $totalSelected 只 · 共用底部时间轴",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                    color = AppColors.textSecondary,
                )
            }
            val adjustOptions = listOf("qfq" to "前复权", "hfq" to "后复权", "none" to "不复权")
            val selectedAdjustIdx = adjustOptions.indexOfFirst { it.first == state.chartAdjust }.coerceAtLeast(0)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CapsuleSegGroup(
                    options = periodOptions.map { it.second },
                    selectedIndex = selectedPeriodIdx,
                    onSelect = { idx -> WorkbenchStore.setChartPeriod(periodOptions[idx].first) },
                )
                if (state.chartPeriod != "intraday") {
                    CapsuleSegGroup(
                        options = adjustOptions.map { it.second },
                        selectedIndex = selectedAdjustIdx,
                        onSelect = { idx -> WorkbenchStore.setChartAdjust(adjustOptions[idx].first) },
                    )
                }
            }
        }

        // Top-to-bottom vertical sequence (#1 at top -> #2 below -> #3 further down), each fixed at 312dp height
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MULTI_STOCK_CARD_GAP),
        ) {
            orderedPanels.forEachIndexed { index, p ->
                AppleMultiStockCell(
                    panel = p,
                    orderRank = index + 1,
                    maVisible = state.maVisible,
                    onToggleMa = { WorkbenchStore.toggleMaVisible(it) },
                    sharedKeyRange = sharedKeyRange,
                    onSharedPanByBars = { delta ->
                        val span = (sharedEndIdx - sharedStartIdx).coerceAtLeast(1)
                        val (ns, ne) = clampMasterRange(sharedStartIdx + delta, sharedStartIdx + delta + span)
                        sharedStartIdx = ns
                        sharedEndIdx = ne
                    },
                    canRemove = orderedPanels.size > 1,
                    onRemoveFromMulti = { WorkbenchStore.toggleMultiSelectStock(p.symbol) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(MULTI_STOCK_FIXED_CARD_HEIGHT),
                )
            }
        }

        // Single Shared Bottom Timeline Scrubber controlling all stacked stocks simultaneously!
        if (masterSize >= 2) {
            val s = sharedStartIdx.coerceIn(0, masterKeys.lastIndex)
            val e = sharedEndIdx.coerceIn(s, masterKeys.lastIndex)
            val defPair = defaultMasterRange()
            val isModified = s != defPair.first || e != defPair.second

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.bgRail)
                    .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "共用时间轴 · ${masterKeys[s]} ~ ${masterKeys[e]}",
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isIntraday && masterUniqueDates.size > 1) {
                            listOf(1 to "1日", 5 to "5日", min(10, masterUniqueDates.size) to "${min(10, masterUniqueDates.size)}日")
                                .distinctBy { it.first }
                                .forEach { (dCnt, lbl) ->
                                    val tDate = masterUniqueDates[max(0, masterUniqueDates.size - dCnt)]
                                    val tIdx = masterPointDates.indexOfFirst { it >= tDate }.coerceAtLeast(0)
                                    SleekPillButton(
                                        label = lbl,
                                        small = true,
                                        variant = PillVariant.Ghost,
                                        onClick = {
                                            val (cs, ce) = clampMasterRange(tIdx, masterSize - 1)
                                            sharedStartIdx = cs
                                            sharedEndIdx = ce
                                        },
                                    )
                                }
                        }
                        if (isModified) {
                            SleekPillButton(
                                label = "重置",
                                small = true,
                                variant = PillVariant.Ghost,
                                onClick = {
                                    sharedStartIdx = defPair.first
                                    sharedEndIdx = defPair.second
                                },
                            )
                        }
                    }
                }
                StockTimelineRangeSlider(
                    sliderIdentity = sharedSliderId,
                    totalCount = masterSize,
                    startIdx = s,
                    endIdx = e,
                    minWindowBars = minMasterWindow,
                    sparkValues = masterSparkValues,
                    isIntraday = isIntraday,
                    intradayPointDates = masterPointDates,
                    min1mDate = masterMin1mDate,
                    padLDp = 54.dp,
                    padRDp = if (isIntraday) 52.dp else 16.dp,
                    onRangeChange = { rawS, rawE ->
                        val (cs, ce) = clampMasterRange(rawS, rawE)
                        sharedStartIdx = cs
                        sharedEndIdx = ce
                    },
                )
            }
        }
    }
}

@Composable
private fun AppleMultiStockCell(
    panel: StockMarketPanel,
    orderRank: Int,
    maVisible: Map<String, Boolean>,
    onToggleMa: (String) -> Unit,
    sharedKeyRange: Pair<String, String>?,
    onSharedPanByBars: (Int) -> Unit,
    canRemove: Boolean,
    onRemoveFromMulti: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val q = panel.quote
    val ccy = currencySymbolOf(panel.market, panel.symbol)
    val shape = RoundedCornerShape(14.dp)
    // Calm card container: NO `.spatialHoverEffect()`, NO `.clickable()`, NO selected-border highlight when hovering chart!
    Column(
        modifier = modifier
            .clip(shape)
            .background(AppColors.bgRail)
            .border(width = 1.dp, color = AppColors.borderSubtle, shape = shape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.textPrimary,
                )
                Text(
                    text = panel.name,
                    style = PicoTheme.typography.bodyMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = AppColors.textSecondary,
                )
                Text(
                    text = exchangeLabelOf(panel.symbol, panel.market, panel.industry),
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                    color = AppColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "换手 ${fmt2(q?.turnoverPct, suffix = "%")} · 额 ${if (q?.amountWan != null) fmt2(q.amountWan / 10000.0, suffix = "亿") else "--"}",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                    color = AppColors.textMuted,
                )
                Text(
                    text = if (q?.price != null) fmtPriceSmart(q.price, prefix = ccy) else "--",
                    style = PicoTheme.typography.titleMedium.copy(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.textPrimary,
                )
                PctPill(pctValue = q?.changePct, compact = true)
                if (canRemove) {
                    SleekPillButton(
                        label = "移出同屏",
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
            onExternalPanByBars = onSharedPanByBars,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
    }
}

/**
 * Ported from `#modal-settings` (`index.html` lines 427-632):
 * `#28282B` dark modal with role-colored left-accent cards (`#60A5FA` blue / `#2DD4BF` teal / `#E5B96E` gold diamond)
 * and monospace `.api-key-box` + 4-digit no-keyboard XR pairing keypad.
 */
@Composable
private fun CloudAndByokSettingsOverlay(
    state: WorkbenchUiState,
    onClose: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(if (state.cloudAccount.computeMode == "cloud" || state.cloudAccount.loggedIn) 0 else 1) }
    var pairCode by remember { mutableStateOf("") }
    val cloudUrl by remember { mutableStateOf(state.cloudAccount.baseUrl) }
    var apiKey by remember { mutableStateOf("") }
    var geminiModel by remember { mutableStateOf(state.cloudAccount.geminiModel) }
    var cleaningModel by remember { mutableStateOf(state.cloudAccount.cleaningModel) }
    var proxy by remember { mutableStateOf(state.cloudAccount.geminiProxy) }
    val clipboard = LocalClipboardManager.current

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
                .width(620.dp)
                .clip(modalShape)
                .background(AppColors.bgModal)
                .border(1.dp, AppColors.borderStrong, modalShape)
                .clickable(enabled = false) {},
        ) {
            // Modal Header (`.modal-header`)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "模型和费用",
                    style = PicoTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = AppColors.textPrimary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CapsuleSegGroup(
                        options = listOf("◆ 云算力 4位配对", "自备密钥 BYOK"),
                        selectedIndex = tab,
                        onSelect = { tab = it },
                    )
                    IconSquareBtn(glyph = "✕", size = 28.dp, onClick = onClose)
                }
            }
            EditorialHairline()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (tab == 0) {
                    if (state.cloudAccount.loggedIn) {
                        // `.cloud-wallet-row`
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.bgRail)
                                .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(12.dp))
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = state.cloudAccount.email,
                                    style = PicoTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = AppColors.textPrimary,
                                )
                                Text(
                                    text = "直连 Gemini + Google 实时降噪检索 · 管理地址 ${state.cloudAccount.storeUrl}",
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                    color = AppColors.textMuted,
                                )
                            }
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${state.cloudAccount.balanceCredits}",
                                    style = PicoTheme.typography.titleLarge.copy(
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = AppColors.accentBlue,
                                )
                                Text("点", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            SleekPillButton(
                                label = "退出云端绑定",
                                small = true,
                                variant = PillVariant.DangerSoft,
                                onClick = { WorkbenchStore.logoutCloud() },
                            )
                        }
                    } else {
                        Text(
                            text = "在桌面或手机端访问 $cloudUrl 获取 4 位头显配对码，轻点下方数字即可免键盘绑定：",
                            style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = AppColors.textSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        ) {
                            for (i in 0 until 4) {
                                val ch = pairCode.getOrNull(i)?.toString() ?: "·"
                                val activeSlot = i == pairCode.length
                                val slotShape = RoundedCornerShape(12.dp)
                                Box(
                                    modifier = Modifier
                                        .size(62.dp, 58.dp)
                                        .clip(slotShape)
                                        .background(AppColors.bgInput)
                                        .border(
                                            1.dp,
                                            if (activeSlot) AppColors.accentBlueBorder else AppColors.borderSubtle,
                                            slotShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = ch,
                                        style = PicoTheme.typography.headlineSmall.copy(
                                            fontSize = 24.sp,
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
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rowDigits.forEach { d ->
                                        SleekPillButton(
                                            label = d,
                                            variant = PillVariant.Dark,
                                            modifier = Modifier.width(58.dp),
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
                    // BYOK Settings Cards (`.role-card-eval` blue left border + `.role-card-clean` teal left border)
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RoleSettingsCard(
                            title = "推理与评估",
                            providerTag = "Gemini + Google Search",
                            accentColor = AppColors.accentBlue,
                            configured = state.cloudAccount.hasGeminiKey,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color(0x12FFFFFF))
                                        .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(5.dp))
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = "API Key",
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = AppColors.textSecondary,
                                    )
                                }
                                TextField(
                                    value = apiKey,
                                    onValueChange = { apiKey = it },
                                    modifier = Modifier.weight(1f),
                                    placeholder = {
                                        Text(if (state.cloudAccount.hasGeminiKey) "已保存密钥，留空保持不变" else "输入 AIza... 密钥")
                                    },
                                )
                                SleekPillButton(
                                    label = "粘贴",
                                    small = true,
                                    variant = PillVariant.Dark,
                                    onClick = {
                                        clipboard.getText()?.text?.trim()?.let { if (it.isNotEmpty()) apiKey = it }
                                    },
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("主推理模型", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                    TextField(value = geminiModel, onValueChange = { geminiModel = it }, modifier = Modifier.fillMaxWidth())
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("清洗/快检模型", style = PicoTheme.typography.bodyTiny, color = AppColors.textSecondary)
                                    TextField(value = cleaningModel, onValueChange = { cleaningModel = it }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }

                        RoleSettingsCard(
                            title = "网络代理",
                            providerTag = "仅海外推理网关使用",
                            accentColor = AppColors.roleCleanTeal,
                            configured = proxy.isNotBlank(),
                        ) {
                            TextField(
                                value = proxy,
                                onValueChange = { proxy = it },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("选填，如 http://192.168.1.10:7890（国内45源强制直连）") },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            SleekPillButton(label = "关闭", small = true, variant = PillVariant.Ghost, onClick = onClose)
                            SleekPillButton(
                                label = "保存设置",
                                small = true,
                                variant = PillVariant.Primary,
                                onClick = {
                                    WorkbenchStore.saveByokSettings(
                                        apiKey = apiKey,
                                        geminiModel = geminiModel,
                                        cleaningModel = cleaningModel,
                                        proxy = proxy,
                                        computeMode = "byok",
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

@Composable
private fun RoleSettingsCard(
    title: String,
    providerTag: String,
    accentColor: Color,
    configured: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.bgRail)
            .border(1.dp, AppColors.borderSubtle, shape),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(accentColor)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title,
                        style = PicoTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        color = AppColors.textPrimary,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(accentColor.copy(alpha = 0.15f))
                            .border(1.dp, accentColor.copy(alpha = 0.32f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = providerTag,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                        )
                    }
                }
                Text(
                    text = if (configured) "已配置" else "未配置",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                    color = if (configured) AppColors.bearEditorialTitle else AppColors.textMuted,
                )
            }
            content()
        }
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
                                .spatialHoverEffect()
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
                        onClick = { shares = (shares - minLot).coerceAtLeast(minLot) },
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AppColors.bgInput)
                            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(8.dp))
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$shares 股",
                            style = PicoTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                    }
                    SleekPillButton(label = "+$minLot", small = true, onClick = { shares += minLot })
                    SleekPillButton(label = "+${minLot * 5}", small = true, onClick = { shares += minLot * 5 })
                    if (tradeTypes[typeIdx].first == "SELL" && sellableShares >= minLot) {
                        SleekPillButton(
                            label = "全卖",
                            small = true,
                            variant = PillVariant.Ghost,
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
                        onClick = {
                            val p = priceText.toDoubleOrNull() ?: currentPrice
                            priceText = String.format(Locale.US, "%.2f", (p - 0.10).coerceAtLeast(0.01))
                        },
                    )
                    TextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        modifier = Modifier.weight(1f),
                    )
                    SleekPillButton(
                        label = "+0.10",
                        small = true,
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
