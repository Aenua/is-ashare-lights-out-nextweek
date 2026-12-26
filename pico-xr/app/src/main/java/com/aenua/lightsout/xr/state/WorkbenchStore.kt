package com.aenua.lightsout.xr.state

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.Immutable
import com.aenua.lightsout.xr.*
import com.aenua.lightsout.xr.bridge.PythonBridge
import com.aenua.lightsout.xr.model.*
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.SpatialTopTab
import com.aenua.lightsout.xr.ui.stage.DebateStageLayoutTuning
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class MarketBoardState(
    val boardId: String,
    val colorSlot: Int, // 0..4 (Morandi accent color slot)
    val selectedSymbols: List<String> = emptyList(),
    val marketPanels: List<StockMarketPanel> = emptyList(),
    val chartPeriod: String = "intraday",
    val chartAdjust: String = "qfq",
    val indicesExpanded: Boolean = false,
)

@Immutable
data class WorkbenchUiState(
    val initialized: Boolean = false,
    val loadingMarket: Boolean = false,
    val loadingNews: Boolean = false,
    val loadingStage: Boolean = false,
    val loadingWidgets: Boolean = false,
    val busyActionLabel: String? = null,
    val statusBanner: String? = null,

    // Spatial Top Tab & Window / Stage States (Default Tab 1 = 自选 3-Screen Shared Space)
    val activeTopTab: SpatialTopTab = SpatialTopTab.WATCHLIST,
    val multiWindowExpanded: Boolean = true,
    val workbenchOpen: Boolean = false,
    val showWidgetCatalogWindow: Boolean = false,
    val mixedStageActive: Boolean = false,
    val widgetDrawerVisible: Boolean = false,
    val lightsOutDimmingActive: Boolean = false,

    // Watchlist & Multi-Stock Selection (Synced with stop-dreaming.com/lights: #1 招商南油 601975)
    val watchlist: List<WatchlistItem> = emptyList(),
    val watchlistWeeklyTrends: Map<String, WeeklyTrendSnap> = emptyMap(),
    val portfolioSummary: PortfolioSummary = PortfolioSummary(),
    val focusSymbol: String = "601975",
    val selectedSymbols: List<String> = listOf("601975"),
    val centerPageIndex: Int = 0,
    val chartPeriod: String = "intraday", // "intraday" | "day" | "week" | "month"
    val chartAdjust: String = "qfq",      // "qfq" | "hfq" | "none"
    val maVisible: Map<String, Boolean> = mapOf(
        "ma5" to true,
        "ma10" to true,
        "ma20" to true,
        "ma60" to true,
    ),

    // Center Window Hydrated Panels & Top Bar Benchmark Indices
    val marketPanels: List<StockMarketPanel> = emptyList(),
    val benchmarks: List<BenchmarkIndexSnap> = emptyList(),
    val indicesExpanded: Boolean = false,

    // Ordered Centered Market Boards (1..5 peer boards rendered side-by-side & centered together!)
    val marketBoards: List<MarketBoardState> = listOf(
        MarketBoardState(
            boardId = SCREEN_PRIMARY,
            colorSlot = 0,
            selectedSymbols = listOf("601975"),
        )
    ),
    val activeMarketScreenId: String = SCREEN_PRIMARY,

    // Right Window News Feed
    val newsScopeAllSelected: Boolean = false,
    val newsTabIndex: Int = 0, // 0=公告, 1=个股新闻, 2=财联社电报
    val newsFeed: NewsFeedState = NewsFeedState(),
    val previewArticle: NewsArticleItem? = null,

    // Near-Ground Direct-Touch Prediction Deck & Near-Ground Popup Window
    val nearStage: NearStageState? = null,
    val expandedCardKey: String? = null,
    val nearPopupMode: String = "REPORT", // "REPORT" | "LIVE_LOG"
    val inspectingRunId: Int? = null,
    val activeDebateRun: DebateRunSnap? = null,
    val cardTrayRecenterNonce: Int = 0,

    // 45-Source Spatially Anchored Widgets
    val widgetCatalog: List<WidgetCatalogItem> = emptyList(),
    val spatialWidgets: List<SpatialWidgetInstance> = emptyList(),
    val showStageWidgetPicker: Boolean = false,

    // Modals & Account Settings
    val cloudAccount: CloudAccountState = CloudAccountState(),
    val showSettingsModal: Boolean = false,
    val verifyingSettings: Boolean = false,
    val settingsVerifyError: String? = null,
    val debateCardLayout: Int = 0, // 0=L1经典全景(默认), 1=L2极简横条, 2=L3海报方卡
    val showAddStockModal: Boolean = false,
    val searchCandidates: List<StockSearchCandidate> = emptyList(),
    val showTradeModalSymbol: String? = null,
    val tradeModalScreenId: String = SCREEN_PRIMARY,
) {
    fun totalMarketScreenCount(): Int = marketBoards.size

    fun canAddMarketScreen(): Boolean = marketBoards.size < MAX_MARKET_SCREENS

    fun colorSlotForSymbol(symbol: String): Int? =
        marketBoards.firstOrNull { symbol in it.selectedSymbols }?.colorSlot

    fun ownerScreenIdForSymbol(symbol: String): String? =
        marketBoards.firstOrNull { symbol in it.selectedSymbols }?.boardId

    fun allDisplayedSymbols(): List<String> {
        val set = LinkedHashSet<String>()
        marketBoards.forEach { b -> b.selectedSymbols.forEach { set.add(it) } }
        return set.toList()
    }

    fun hasAllWeeklyTrends(): Boolean =
        watchlist.isNotEmpty() && watchlist.all { wl -> (watchlistWeeklyTrends[wl.symbol]?.points?.size ?: 0) >= 2 }
}

/**
 * Process-wide reactive store synchronizing Left Watchlist Window, Center Multi-Stock Window,
 * Right News Window, and Mixed Reality Research Stage (Near-Ground 5 Cards + 45-Source Widgets).
 */
object WorkbenchStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var appContext: Context

    private val _state = MutableStateFlow(WorkbenchUiState())
    val state: StateFlow<WorkbenchUiState> = _state.asStateFlow()

    private var debatePollJob: Job? = null
    private var lastBoardAddAtMs: Long = 0L
    private const val BOARD_ADD_GUARD_MS = 1_500L
    private const val BOARD_CLOSE_AFTER_ADD_GUARD_MS = 1_000L
    private var widgetRefreshJob: Job? = null
    private var quoteTickerJob: Job? = null
    private var weeklyTrendJob: Job? = null
    private var marketPanelJob: Job? = null
    private var prewarmPanelsJob: Job? = null
    private var newsRefreshJob: Job? = null
    private var resumeSyncJob: Job? = null
    private var initialSideWindowsDispatched: Boolean = false
    private var debateStageOpen: Boolean = false
    @Volatile
    private var lastStageExitAtMs: Long = 0L
    private var boardSeq: Int = 1
    private var sideWindowSeq: Int = 0
    private var currentLeftWatchlistTag: String = TAG_LEFT_WATCHLIST
    private var currentRightNewsTag: String = TAG_RIGHT_NEWS

    @Volatile
    var savedWatchlistScrollPx: Int = 0

    data class PendingStageDeepLink(
        val targetTab: String,
        val stockSymbol: String?,
        val openLatestReport: Boolean,
        val nonce: Int,
    )

    private val _pendingDeepLink = MutableStateFlow<PendingStageDeepLink?>(null)
    val pendingDeepLink: StateFlow<PendingStageDeepLink?> = _pendingDeepLink.asStateFlow()
    private var deepLinkNonceSeq: Int = 0

    fun enqueueDeepLinkNavigation(
        targetTab: String,
        stockSymbol: String? = null,
        openLatestReport: Boolean = false,
    ) {
        _pendingDeepLink.value = PendingStageDeepLink(
            targetTab = targetTab.lowercase(),
            stockSymbol = stockSymbol,
            openLatestReport = openLatestReport,
            nonce = ++deepLinkNonceSeq,
        )
    }

    fun clearPendingDeepLink(nonce: Int) {
        if (_pendingDeepLink.value?.nonce == nonce) {
            _pendingDeepLink.value = null
        }
    }

    fun currentWatchlistWindowTag(): String = currentLeftWatchlistTag
    fun currentNewsWindowTag(): String = currentRightNewsTag

    fun closeSideWindowsForEnsembleResize(navigator: SpatialNavigator) {
        if (!_state.value.multiWindowExpanded) return
        runCatching { navigator.closeWindowContainer(CONTAINER_LEFT_WATCHLIST, currentLeftWatchlistTag) }
        runCatching { navigator.closeWindowContainer(CONTAINER_RIGHT_NEWS, currentRightNewsTag) }
    }

    fun reopenSideWindowsAfterEnsembleResize(navigator: SpatialNavigator) {
        if (!_state.value.multiWindowExpanded) return
        val seq = ++sideWindowSeq
        val nextLeft = "left-watchlist-$seq"
        val nextRight = "right-news-$seq"
        currentLeftWatchlistTag = nextLeft
        currentRightNewsTag = nextRight
        runCatching { navigator.openWindowContainer(CONTAINER_LEFT_WATCHLIST, tag = nextLeft) }
        runCatching { navigator.openWindowContainer(CONTAINER_RIGHT_NEWS, tag = nextRight) }
    }

    private data class CachedPanelEntry(
        val panel: StockMarketPanel,
        val fetchedAtMs: Long,
    )

    private val panelCache = java.util.concurrent.ConcurrentHashMap<String, CachedPanelEntry>()

    private fun panelCacheKey(symbol: String, period: String, adjust: String): String {
        val rawPeriod = backendPeriodOf(period)
        val effAdj = if (rawPeriod == "intraday") "qfq" else adjust
        return "$rawPeriod:$effAdj:$symbol"
    }

    private fun StockMarketPanel.hasChartPayload(period: String): Boolean =
        if (isIntradayPeriod(period)) {
            intradayPoints5m.isNotEmpty() || intradayPoints1m.isNotEmpty() || intradayPoints.isNotEmpty()
        } else {
            bars.isNotEmpty()
        }

    /**
     * Synthesizes the ordered `marketPanels` list synchronously in 0ms when adding/switching stocks:
     * 1) Reuses already-rendered panels or warm pre-fetched `panelCache` entries (instant full chart!);
     * 2) Falls back to an optimistic panel seeded from `WatchlistItem` so Center window expands on Frame 0.
     */
    private fun buildInstantPanelsFor(
        symbols: List<String>,
        cur: WorkbenchUiState,
        period: String = cur.chartPeriod,
        adjust: String = cur.chartAdjust,
        existingPanels: List<StockMarketPanel> = cur.marketPanels,
    ): List<StockMarketPanel> {
        val slice = symbols.take(12)
        if (slice.isEmpty()) return emptyList()
        val rawPeriod = backendPeriodOf(period)
        val wlBySym = cur.watchlist.associateBy { it.symbol }
        val existingBySym = existingPanels.associateBy { it.symbol }
        return slice.map { sym ->
            val wl = wlBySym[sym]
            val existing = existingBySym[sym]?.takeIf {
                backendPeriodOf(it.period) == rawPeriod &&
                    (rawPeriod == "intraday" || it.adjust == adjust) &&
                    it.hasChartPayload(period)
            }
            val cached = existing ?: panelCache[panelCacheKey(sym, period, adjust)]?.panel
            if (cached != null) {
                val nextQuote = wl?.quote ?: cached.quote
                val nextPos = wl?.position ?: cached.position
                if (cached.period != period || cached.quote != nextQuote || cached.position != nextPos) {
                    cached.copy(period = period, quote = nextQuote, position = nextPos)
                } else {
                    cached
                }
            } else {
                StockMarketPanel(
                    symbol = sym,
                    market = wl?.market ?: "",
                    name = wl?.name ?: sym,
                    industry = wl?.industry ?: "",
                    minLot = wl?.minLot ?: 100,
                    limitPct = wl?.limitPct ?: 10,
                    period = period,
                    adjust = adjust,
                    quote = wl?.quote,
                    bars = emptyList(),
                    intradayPreClose = wl?.quote?.preClose,
                    intradayDates = emptyList(),
                    intradayDates1m = emptyList(),
                    intradayPoints1m = emptyList(),
                    intradayPoints5m = emptyList(),
                    intradayPoints = emptyList(),
                    technicals = TechnicalSummary(false, "", "", null, null, null, null, null, null, null, null),
                    chips = ChipSummary(false, null, null, null, null, null, "", emptyList()),
                    position = wl?.position ?: T1PositionSnap(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, ""),
                    corridor = wl?.latestPrediction,
                )
            }
        }
    }

    fun consumeInitialSideWindowsAutoOpen(): Boolean {
        if (initialSideWindowsDispatched) return false
        initialSideWindowsDispatched = true
        return true
    }

    private const val PREFS_NAME = "lightsout_xr_prefs"
    private const val PREF_KEY_DEBATE_CARD_LAYOUT = "debate_card_layout"

    fun initialize(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        val savedLayout = runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(PREF_KEY_DEBATE_CARD_LAYOUT, 0)
        }.getOrDefault(0).coerceIn(0, 2)
        _state.update { it.copy(debateCardLayout = savedLayout) }
        DebateStageLayoutTuning.setWatchlistCardLayout(savedLayout)
        scope.launch {
            PythonBridge.call(appContext, "init_runtime")
            PythonBridge.call(appContext, "clear_failed_debate_runs")
            loadSettings()
            refreshWatchlist(initialBoot = true)
            startBackgroundQuoteTicker()
            syncServerPredictionsQuietly()
        }
    }

    fun setDebateCardLayout(layout: Int) {
        val clamped = layout.coerceIn(0, 2)
        _state.update { it.copy(debateCardLayout = clamped) }
        DebateStageLayoutTuning.setWatchlistCardLayout(clamped)
        if (::appContext.isInitialized) {
            runCatching {
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(PREF_KEY_DEBATE_CARD_LAYOUT, clamped)
                    .apply()
            }
        }
    }

    private fun syncServerPredictionsQuietly() {
        if (!::appContext.isInitialized || !isNetworkAvailable()) return
        scope.launch {
            delay(1_800L)
            if (!isNetworkAvailable() || _state.value.busyActionLabel != null) return@launch
            PythonBridge.call(appContext, "sync_server_predictions").onSuccess { res ->
                val newP = res.optInt("synced_predictions", 0)
                val newC = res.optInt("synced_checks", 0)
                val newR = res.optInt("synced_reviews", 0)
                if (newP > 0 || newC > 0 || newR > 0) {
                    refreshWatchlist(initialBoot = false, silent = true)
                    if (_state.value.workbenchOpen || _state.value.activeTopTab == SpatialTopTab.DEBATE) {
                        refreshNearStageCards(predictionId = _state.value.nearStage?.selectedPredictionId)
                    }
                }
            }
        }
    }

    private fun isNetworkAvailable(): Boolean {
        if (!::appContext.isInitialized) return true
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching true
            val net = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun startBackgroundQuoteTicker() {
        quoteTickerJob?.cancel()
        quoteTickerJob = scope.launch {
            while (isActive) {
                delay(20_000L)
                if (_state.value.initialized && _state.value.busyActionLabel == null && isNetworkAvailable()) {
                    refreshWatchlist(initialBoot = false, silent = true)
                }
            }
        }
    }

    fun onHeadsetResumed() {
        if (!::appContext.isInitialized) return
        resumeSyncJob?.cancel()
        resumeSyncJob = scope.launch {
            delay(1_300L)
            if (!isNetworkAvailable()) {
                delay(2_200L)
            }
            if (_state.value.initialized && _state.value.busyActionLabel == null) {
                refreshWatchlist(initialBoot = false, silent = true)
            }
            delay(2_500L)
            if (_state.value.initialized && _state.value.watchlistWeeklyTrends.size < _state.value.watchlist.size) {
                refreshWatchlistWeeklyTrends(forceFresh = false)
            }
            syncServerPredictionsQuietly()
        }
    }

    fun showBanner(msg: String?) {
        _state.update { it.copy(statusBanner = msg) }
    }

    fun setMultiWindowExpanded(expanded: Boolean) {
        _state.update { it.copy(multiWindowExpanded = expanded) }
        if (expanded) {
            refreshNewsFeed()
        }
    }

    fun setWorkbenchOpen(open: Boolean) {
        _state.update { it.copy(workbenchOpen = open) }
        if (open) {
            refreshNearStageCards()
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
        }
    }

    fun setWidgetCatalogWindowOpen(open: Boolean) {
        _state.update { it.copy(showWidgetCatalogWindow = open) }
    }

    fun setWidgetDrawerVisible(visible: Boolean) {
        _state.update {
            it.copy(
                widgetDrawerVisible = visible,
                expandedCardKey = if (visible) null else it.expandedCardKey,
            )
        }
    }

    fun clearLightsOutDimming() {
        if (_state.value.lightsOutDimmingActive) {
            _state.update { it.copy(lightsOutDimmingActive = false) }
        }
    }

    /**
     * Top Tab 1 (`自选`) / Exiting Full Space Debate:
     * Closes the Full-Space `STAGE_IMMERSIVE_DEBATE` and restores the Shared-Space multi-board cockpit in-place.
     */
    fun switchToWatchlistTab(navigator: SpatialNavigator? = null) {
        widgetRefreshJob?.cancel()
        debateStageOpen = false
        lastStageExitAtMs = System.currentTimeMillis()
        clearFailedDebateRuns()
        _state.update {
            it.copy(
                activeTopTab = SpatialTopTab.WATCHLIST,
                workbenchOpen = false,
                mixedStageActive = false,
                widgetDrawerVisible = false,
                expandedCardKey = null,
                showWidgetCatalogWindow = false,
                showSettingsModal = false,
                lightsOutDimmingActive = false,
            )
        }
        if (navigator != null) {
            runCatching { navigator.closeWindowContainer(CONTAINER_DEBATE_REPORT, TAG_DEBATE_REPORT) }
            runCatching { navigator.closeWindowContainer(CONTAINER_DEBATE_WORKBENCH, TAG_DEBATE_WORKBENCH) }
            scope.launch {
                runCatching { navigator.closeStage() }
            }
        }
    }

    /**
     * Top Tab 2 (`推演`):
     * - Smoothly hibernates Shared-Space `CenterMarketWindow` panels and transitions into Full Space
     *   (`STAGE_IMMERSIVE_DEBATE`, `StageStyle.Mixed`, dimmed VST, `UpperLimbRenderMode.Visible`).
     * - Inside Full Space, floating Watchlist Stock Spatial Components appear first; selecting one
     *   summons the near-field Open-Hand Air-Flick prediction card stream.
     */
    fun switchToDebateImmersiveTab(
        navigator: SpatialNavigator? = null,
        autoStartDebate: Boolean = false,
        toggleIfAlreadyOpen: Boolean = false,
    ) {
        if (toggleIfAlreadyOpen && !autoStartDebate && (System.currentTimeMillis() - lastStageExitAtMs) in 0L..450L) {
            return
        }
        val cur = _state.value
        if (toggleIfAlreadyOpen && cur.activeTopTab == SpatialTopTab.DEBATE && !autoStartDebate) {
            switchToWatchlistTab(navigator)
            return
        }
        val activeBoard = cur.marketBoards.firstOrNull { it.boardId == cur.activeMarketScreenId }
            ?: cur.marketBoards.firstOrNull()
        val syncedFocus = when {
            cur.focusSymbol.isNotBlank() && (activeBoard == null || activeBoard.selectedSymbols.isEmpty() || cur.focusSymbol in activeBoard.selectedSymbols) -> cur.focusSymbol
            activeBoard != null && activeBoard.selectedSymbols.isNotEmpty() -> activeBoard.selectedSymbols.first()
            cur.watchlist.isNotEmpty() -> cur.watchlist.first().symbol
            else -> cur.focusSymbol
        }

        if (navigator == null) {
            clearFailedDebateRuns()
            _state.update {
                it.copy(
                    activeTopTab = SpatialTopTab.DEBATE,
                    focusSymbol = syncedFocus,
                    workbenchOpen = true,
                    mixedStageActive = true,
                    widgetDrawerVisible = false,
                    expandedCardKey = null,
                    showWidgetCatalogWindow = false,
                    lightsOutDimmingActive = false,
                )
            }
            refreshNearStageCards(purgeFailedRuns = true)
            if (!_state.value.hasAllWeeklyTrends()) {
                refreshWatchlistWeeklyTrends(forceFresh = false)
            }
            if (autoStartDebate) startWeeklyDebate()
            return
        }

        // Always invoke openStage (never short-circuit on a cached boolean) so even a previously
        // backgrounded Stage container is promoted cleanly to Full-Space foreground by PICO OS,
        // and only hide Shared-Space windows AFTER openStage confirms OpenStageResult.Allowed!
        scope.launch {
            val res = runCatching {
                navigator.openStage(
                    STAGE_IMMERSIVE_DEBATE,
                    style = StageStyle.Mixed,
                    upperLimbRenderMode = UpperLimbRenderMode.Visible,
                )
            }.getOrNull()
            if (res is OpenStageResult.Allowed) {
                debateStageOpen = true
                clearFailedDebateRuns()
                _state.update {
                    it.copy(
                        activeTopTab = SpatialTopTab.DEBATE,
                        focusSymbol = syncedFocus,
                        workbenchOpen = true,
                        mixedStageActive = true,
                        widgetDrawerVisible = false,
                        expandedCardKey = null,
                        showWidgetCatalogWindow = false,
                        lightsOutDimmingActive = false,
                    )
                }
                refreshNearStageCards(purgeFailedRuns = true)
                if (_state.value.watchlistWeeklyTrends.size < _state.value.watchlist.size) {
                    refreshWatchlistWeeklyTrends(forceFresh = false)
                }
                if (autoStartDebate) {
                    startWeeklyDebate()
                }
            } else {
                // Defensive recovery: never leave Shared-Space cockpit invisible if Stage transition is rejected
                debateStageOpen = false
                _state.update {
                    it.copy(
                        activeTopTab = SpatialTopTab.WATCHLIST,
                        workbenchOpen = false,
                        mixedStageActive = false,
                    )
                }
                showBanner("进入 Full Space 推演空间失败，请重试")
            }
        }
    }

    /**
     * Safety net when PICO OS backgrounds `ImmersiveDebateStage` (e.g., system dialog, PICO Home button)
     * without destroying `SpatialStubActivity`: immediately restores Shared-Space `看板` visibility & touchability.
     */
    fun onStageBackgrounded(backgroundedTab: SpatialTopTab, navigator: SpatialNavigator) {
        debateStageOpen = false
        if (_state.value.activeTopTab == backgroundedTab) {
            widgetRefreshJob?.cancel()
            clearFailedDebateRuns()
            _state.update {
                it.copy(
                    activeTopTab = SpatialTopTab.WATCHLIST,
                    workbenchOpen = false,
                    mixedStageActive = false,
                    widgetDrawerVisible = false,
                    expandedCardKey = null,
                    showWidgetCatalogWindow = false,
                    lightsOutDimmingActive = false,
                )
            }
            runCatching { navigator.closeWindowContainer(CONTAINER_DEBATE_REPORT, TAG_DEBATE_REPORT) }
            runCatching { navigator.closeWindowContainer(CONTAINER_DEBATE_WORKBENCH, TAG_DEBATE_WORKBENCH) }
            scope.launch {
                runCatching { navigator.closeStage() }
            }
        }
    }

    /**
     * Safety net when the user exits the `推演` Stage via PICO system Home / Back gesture (`onDispose`).
     */
    fun onStageDisposedExternally(disposedTab: SpatialTopTab, navigator: SpatialNavigator) {
        debateStageOpen = false
        if (_state.value.activeTopTab == disposedTab) {
            widgetRefreshJob?.cancel()
            clearFailedDebateRuns()
            _state.update {
                it.copy(
                    activeTopTab = SpatialTopTab.WATCHLIST,
                    workbenchOpen = false,
                    mixedStageActive = false,
                    widgetDrawerVisible = false,
                    expandedCardKey = null,
                    showWidgetCatalogWindow = false,
                    lightsOutDimmingActive = false,
                )
            }
            runCatching { navigator.closeWindowContainer(CONTAINER_DEBATE_REPORT, TAG_DEBATE_REPORT) }
            runCatching { navigator.closeWindowContainer(CONTAINER_DEBATE_WORKBENCH, TAG_DEBATE_WORKBENCH) }
        }
    }

    private fun syncPrimaryMirror(st: WorkbenchUiState): WorkbenchUiState {
        val first = st.marketBoards.firstOrNull()
        return if (first == null) st else st.copy(
            selectedSymbols = first.selectedSymbols,
            marketPanels = first.marketPanels,
            chartPeriod = first.chartPeriod,
            chartAdjust = first.chartAdjust,
            indicesExpanded = first.indicesExpanded,
        )
    }

    private fun hydrateAllBoardsInstant(st: WorkbenchUiState): WorkbenchUiState {
        var changed = false
        val hydratedBoards = st.marketBoards.map { b ->
            val nextPanels = buildInstantPanelsFor(
                symbols = b.selectedSymbols,
                cur = st,
                period = b.chartPeriod,
                adjust = b.chartAdjust,
                existingPanels = b.marketPanels,
            )
            if (nextPanels == b.marketPanels) {
                b
            } else {
                changed = true
                b.copy(marketPanels = nextPanels)
            }
        }
        return syncPrimaryMirror(if (changed) st.copy(marketBoards = hydratedBoards) else st)
    }

    /**
     * Centered Multi-Board Management (1..5 peer boards centered together inside `CenterMarketWindow`):
     * - Adding a board appends a new peer board, shrinks board widths gracefully to fit FOV, and centers all boards together.
     * - Closing ANY board (including middle or first board when 2+ boards exist) pulls subsequent boards forward cleanly.
     */
    fun setActiveMarketScreen(boardId: String) {
        val cur = _state.value
        if (cur.activeMarketScreenId == boardId) return
        if (cur.marketBoards.none { it.boardId == boardId }) return
        prewarmPanelsJob?.cancel()
        _state.update { it.copy(activeMarketScreenId = boardId) }
    }

    /**
     * 新增行情看板：`afterBoardId` 不为空时插入到该看板右侧（每个看板自己的「＋」），否则追加到最右侧。
     */
    fun addMarketBoard(afterBoardId: String? = null) {
        val cur = _state.value
        val nowMs = android.os.SystemClock.uptimeMillis()
        // 新看板滑入时可能恰好出现在捏合射线下：新增后短时间内忽略再次新增，避免一次捏合连加两个
        if (nowMs - lastBoardAddAtMs < BOARD_ADD_GUARD_MS) return
        if (!cur.canAddMarketScreen()) return
        prewarmPanelsJob?.cancel()
        val usedSlots = cur.marketBoards.map { it.colorSlot }.toSet()
        val freeSlot = (0 until MAX_MARKET_SCREENS).firstOrNull { it !in usedSlots } ?: return
        val activeRef = cur.marketBoards.firstOrNull { it.boardId == cur.activeMarketScreenId }
            ?: cur.marketBoards.firstOrNull()
        val newBoardId = "board-${++boardSeq}"
        val newBoard = MarketBoardState(
            boardId = newBoardId,
            colorSlot = freeSlot,
            selectedSymbols = emptyList(),
            marketPanels = emptyList(),
            chartPeriod = activeRef?.chartPeriod ?: cur.chartPeriod,
            chartAdjust = activeRef?.chartAdjust ?: cur.chartAdjust,
            indicesExpanded = false,
        )
        _state.update {
            val anchorIdx = afterBoardId?.let { aid -> it.marketBoards.indexOfFirst { b -> b.boardId == aid } } ?: -1
            val nextBoards = if (anchorIdx >= 0) {
                it.marketBoards.toMutableList().apply { add(anchorIdx + 1, newBoard) }
            } else {
                it.marketBoards + newBoard
            }
            it.copy(
                marketBoards = nextBoards,
                activeMarketScreenId = newBoardId,
            )
        }
        lastBoardAddAtMs = nowMs
        // Defer background prewarm to genuine idle window so adding boards stays 100% locked at 90fps with zero GIL/CPU contention
        scheduleWatchlistPanelsPrewarm(initialDelayMs = 4200L)
    }

    fun closeMarketBoard(boardId: String) {
        val cur = _state.value
        // 同一次捏合在新看板滑入时可能落到新看板的「✕」上：新增后短时间内忽略关闭，避免刚加就被关掉
        if (android.os.SystemClock.uptimeMillis() - lastBoardAddAtMs < BOARD_CLOSE_AFTER_ADD_GUARD_MS) return
        if (cur.marketBoards.size <= 1) return
        prewarmPanelsJob?.cancel()
        val closedIdx = cur.marketBoards.indexOfFirst { it.boardId == boardId }
        if (closedIdx < 0) return
        val closedBoard = cur.marketBoards[closedIdx]
        val remaining = cur.marketBoards.filterNot { it.boardId == boardId }
        val nextActiveId = if (cur.activeMarketScreenId == boardId) {
            remaining[closedIdx.coerceAtMost(remaining.lastIndex)].boardId
        } else {
            cur.activeMarketScreenId
        }
        val allRemainingSyms = remaining.flatMap { it.selectedSymbols }.distinct()
        val nextFocus = when {
            cur.focusSymbol !in closedBoard.selectedSymbols -> cur.focusSymbol
            allRemainingSyms.isNotEmpty() -> allRemainingSyms.last()
            else -> cur.focusSymbol
        }
        _state.update { st ->
            syncPrimaryMirror(
                st.copy(
                    marketBoards = remaining,
                    activeMarketScreenId = nextActiveId,
                    focusSymbol = nextFocus,
                    showTradeModalSymbol = if (st.tradeModalScreenId == boardId) null else st.showTradeModalSymbol,
                )
            )
        }
        // Defer news refresh strictly past the 680ms spatial glide/merge so RightNewsScreen never contends on RenderThread!
        scheduleNewsFeedRefresh(delayMs = 760L)
    }

    /**
     * Called when the primary `CenterMarketWindow` is closed/destroyed so all companion windows
     * and the `推演` Stage close synchronously with zero orphan windows.
     */
    fun closeAllCompanionContainersOnMainExit(
        navigator: SpatialNavigator,
        companionWindowIds: List<String>,
    ) {
        runCatching { navigator.closeWindowContainer(CONTAINER_RIGHT_NEWS, currentRightNewsTag) }
        runCatching { navigator.closeWindowContainer(CONTAINER_LEFT_WATCHLIST, currentLeftWatchlistTag) }
        companionWindowIds.forEach { wid ->
            runCatching { navigator.closeWindowContainer(wid) }
        }
        currentLeftWatchlistTag = TAG_LEFT_WATCHLIST
        currentRightNewsTag = TAG_RIGHT_NEWS
        widgetRefreshJob?.cancel()
        initialSideWindowsDispatched = false
        debateStageOpen = false
        _state.update { st ->
            val firstBoard = st.marketBoards.firstOrNull() ?: MarketBoardState(
                boardId = SCREEN_PRIMARY,
                colorSlot = 0,
                selectedSymbols = st.selectedSymbols,
            )
            syncPrimaryMirror(
                st.copy(
                    activeTopTab = SpatialTopTab.WATCHLIST,
                    multiWindowExpanded = true,
                    marketBoards = listOf(firstBoard.copy(colorSlot = 0)),
                    activeMarketScreenId = firstBoard.boardId,
                    workbenchOpen = false,
                    expandedCardKey = null,
                    showWidgetCatalogWindow = false,
                    showStageWidgetPicker = false,
                    mixedStageActive = false,
                    widgetDrawerVisible = false,
                    lightsOutDimmingActive = false,
                )
            )
        }
        scope.launch {
            runCatching { navigator.closeStage() }
        }
    }

    fun setMixedStageActive(active: Boolean) {
        _state.update {
            it.copy(
                mixedStageActive = active,
                showStageWidgetPicker = if (!active) false else it.showStageWidgetPicker,
            )
        }
        if (active) {
            refreshNearStageCards()
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
            loadSpatialWidgets(refreshData = true)
            startWidgetAutoRefresh()
        } else {
            widgetRefreshJob?.cancel()
        }
    }

    fun requestRecenterNearTray() {
        _state.update { it.copy(cardTrayRecenterNonce = it.cardTrayRecenterNonce + 1) }
    }

    private fun startWidgetAutoRefresh() {
        widgetRefreshJob?.cancel()
        widgetRefreshJob = scope.launch {
            while (isActive && _state.value.mixedStageActive) {
                delay(35_000L)
                if (_state.value.spatialWidgets.isNotEmpty()) {
                    refreshWidgetsData(forceFresh = false)
                }
            }
        }
    }

    suspend fun loadSettings() {
        PythonBridge.call(appContext, "get_settings").onSuccess { data ->
            val s = data.optJSONObject("settings") ?: JSONObject()
            val c = data.optJSONObject("cloud") ?: JSONObject()
            val base = c.optString("base_url", "https://stop-dreaming.com/lights-pay")
            val valuesMap = HashMap<String, String>()
            val flagsMap = HashMap<String, Boolean>()
            val keysIter = s.keys()
            while (keysIter.hasNext()) {
                val k = keysIter.next()
                if (k.startsWith("has_")) {
                    flagsMap[k] = s.optBoolean(k, false)
                } else {
                    valuesMap[k] = s.optString(k, "")
                }
            }
            val provArr = data.optJSONArray("providers")
            val parsedProviders = ArrayList<LlmProviderSpec>()
            if (provArr != null) {
                for (i in 0 until provArr.length()) {
                    provArr.optJSONObject(i)?.let { parsedProviders.add(LlmProviderSpec.fromJson(it)) }
                }
            }
            val warnTxt = data.optString("unrecommended_warning", DEFAULT_UNRECOMMENDED_MODELS_WARNING)
                .ifBlank { DEFAULT_UNRECOMMENDED_MODELS_WARNING }

            _state.update {
                it.copy(
                    cloudAccount = CloudAccountState(
                        computeMode = s.optString("compute_mode", "byok"),
                        loggedIn = c.optBoolean("logged_in", false),
                        email = c.optString("email", ""),
                        balanceCredits = c.optInt("balance_credits", 0),
                        baseUrl = base,
                        storeUrl = base,
                        hasGeminiKey = s.optBoolean("has_gemini_api_key", false),
                        geminiModel = s.optString("gemini_model", "gemini-4-carbon"),
                        cleaningModel = s.optString("cleaning_gemini_model", "gemini-4-carbon"),
                        geminiProxy = s.optString("gemini_proxy", ""),
                        resolvedProvider = s.optString("resolved_provider", s.optString("reasoning_provider", "gemini")),
                        resolvedStressProvider = s.optString(
                            "resolved_stress_provider",
                            s.optString("resolved_provider", s.optString("reasoning_provider", "gemini")),
                        ),
                        stressTesterProvider = s.optString("stress_tester_provider", "same"),
                        settingsValues = valuesMap,
                        configuredFlags = flagsMap,
                        providers = parsedProviders.ifEmpty { LlmProviderSpec.defaultCatalog() },
                        unrecommendedWarning = warnTxt,
                    )
                )
            }
        }
    }

    private suspend fun loadWidgetCatalog() {
        PythonBridge.call(appContext, "list_widget_catalog").onSuccess { data ->
            val arr = data.optJSONArray("items") ?: JSONArray()
            val list = ArrayList<WidgetCatalogItem>(arr.length())
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(WidgetCatalogItem.fromJson(it)) }
            }
            _state.update { it.copy(widgetCatalog = list) }
        }
    }

    fun refreshWatchlist(initialBoot: Boolean = false, silent: Boolean = false) {
        scope.launch {
            val online = isNetworkAvailable()
            if (!online && !initialBoot && silent) return@launch
            val payload = JSONObject().put("refresh_quotes", online)
            PythonBridge.call(appContext, "list_watchlist", payload).onSuccess { data ->
                val (items, summary) = withContext(Dispatchers.Default) {
                    val arr = data.optJSONArray("items") ?: JSONArray()
                    val parsedItems = ArrayList<WatchlistItem>(arr.length())
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { parsedItems.add(WatchlistItem.fromJson(it)) }
                    }
                    parsedItems to PortfolioSummary.fromJson(data.optJSONObject("summary"))
                }
                val cur = _state.value
                val prevQuotes = cur.watchlist.mapNotNull { wl -> wl.quote?.let { q -> wl.symbol to q } }.toMap()
                val allExistingPanels = cur.marketBoards.flatMap { it.marketPanels }
                val panelQuotes = allExistingPanels.mapNotNull { p -> p.quote?.let { q -> p.symbol to q } }.toMap()
                val mergedItems = items.map { it ->
                    if (it.quote != null) it
                    else (prevQuotes[it.symbol] ?: panelQuotes[it.symbol])?.let { cachedQ -> it.copy(quote = cachedQ) } ?: it
                }
                val validCodes = mergedItems.map { it.symbol }.toSet()
                val nextFocus = when {
                    initialBoot && mergedItems.isNotEmpty() -> mergedItems.first().symbol
                    cur.focusSymbol in validCodes -> cur.focusSymbol
                    mergedItems.isNotEmpty() -> mergedItems.first().symbol
                    else -> ""
                }
                val nextBoards = if (initialBoot) {
                    val first = cur.marketBoards.firstOrNull() ?: MarketBoardState(boardId = SCREEN_PRIMARY, colorSlot = 0)
                    val firstSelected = if (nextFocus.isNotEmpty()) listOf(nextFocus) else emptyList()
                    listOf(first.copy(selectedSymbols = firstSelected)) +
                        cur.marketBoards.drop(1).map { it.copy(selectedSymbols = it.selectedSymbols.filter { s -> s in validCodes }) }
                } else {
                    val filtered = cur.marketBoards.map { b ->
                        b.copy(selectedSymbols = b.selectedSymbols.filter { it in validCodes })
                    }
                    if (filtered.isNotEmpty() && filtered.all { it.selectedSymbols.isEmpty() } && nextFocus.isNotEmpty()) {
                        val first = filtered.first()
                        listOf(first.copy(selectedSymbols = listOf(nextFocus))) + filtered.drop(1)
                    } else {
                        filtered
                    }
                }
                _state.update { st ->
                    val preserveCachedSummary = summary.holdingCount > 0 &&
                        mergedItems.any { m -> m.quote != null } &&
                        summary.totalMarketValue == 0.0 &&
                        cur.portfolioSummary.totalMarketValue > 0.0
                    val base = st.copy(
                        initialized = true,
                        watchlist = mergedItems,
                        portfolioSummary = if (preserveCachedSummary) cur.portfolioSummary else summary,
                        focusSymbol = nextFocus,
                        marketBoards = nextBoards,
                    )
                    hydrateAllBoardsInstant(base)
                }
                if (initialBoot || !silent) {
                    refreshCenterMarketPanels()
                    refreshNewsFeed()
                    refreshNearStageCards()
                    refreshWatchlistWeeklyTrends(forceFresh = false)
                } else {
                    val missingCharts = _state.value.marketBoards.any { b ->
                        b.selectedSymbols.isNotEmpty() && b.marketPanels.any { !it.hasChartPayload(b.chartPeriod) }
                    }
                    if (missingCharts) {
                        refreshCenterMarketPanels(onlyMissingOrStale = true)
                    }
                    if (_state.value.activeTopTab == SpatialTopTab.DEBATE ||
                        !_state.value.hasAllWeeklyTrends()
                    ) {
                        refreshWatchlistWeeklyTrends(forceFresh = false)
                    }
                }
            }.onFailure { err ->
                if (!silent) showBanner("自选行情刷新失败：${err.message}")
            }
        }
    }

    fun refreshWatchlistWeeklyTrends(forceFresh: Boolean = false) {
        if (!isNetworkAvailable() && !forceFresh) return
        val cur = _state.value
        val allSyms = cur.watchlist.map { it.symbol }.filter { it.isNotBlank() }
        if (allSyms.isEmpty()) return
        val targetSyms = if (forceFresh) {
            allSyms
        } else {
            allSyms.filter { sym -> (cur.watchlistWeeklyTrends[sym]?.points?.size ?: 0) < 2 }
                .ifEmpty { return }
        }
        weeklyTrendJob?.cancel()
        weeklyTrendJob = scope.launch {
            for (batch in targetSyms.chunked(16)) {
                if (!isActive) break
                val payload = JSONObject().apply {
                    put("symbols", JSONArray(batch))
                    put("fresh", forceFresh)
                }
                PythonBridge.call(appContext, "get_watchlist_weekly_trends", payload).onSuccess { data ->
                    val parsedMap = withContext(Dispatchers.Default) {
                        val trObj = data.optJSONObject("trends") ?: JSONObject()
                        val out = HashMap<String, WeeklyTrendSnap>()
                        val keys = trObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            WeeklyTrendSnap.fromJson(trObj.optJSONObject(k))?.let { snap ->
                                if (snap.points.size >= 2) {
                                    out[k] = snap
                                }
                            }
                        }
                        out
                    }
                    if (parsedMap.isNotEmpty()) {
                        _state.update { latest ->
                            latest.copy(watchlistWeeklyTrends = latest.watchlistWeeklyTrends + parsedMap)
                        }
                    }
                }
            }
        }
    }

    /**
     * Left Window row / search candidate focus: switch active focus stock (drives News, Near-Ground 5 Cards,
     * and FOLLOW_FOCUS spatial widgets). If not currently displayed on any screen, adds it to `activeMarketScreenId`.
     */
    /**
     * Switches focus stock inside Full-Space `推演` Stage without mutating the hibernated Watchlist multi-board selection.
     */
    fun selectDebateFocusStock(symbol: String) {
        if (symbol.isBlank()) return
        val changed = symbol != _state.value.focusSymbol
        clearFailedDebateRuns()
        _state.update {
            it.copy(
                focusSymbol = symbol,
                expandedCardKey = if (changed) null else it.expandedCardKey,
                lightsOutDimmingActive = false,
            )
        }
        refreshNearStageCards(purgeFailedRuns = true)
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
    }

    fun selectFocusStock(symbol: String) {
        prewarmPanelsJob?.cancel()
        val cur = _state.value
        val existingOwner = cur.ownerScreenIdForSymbol(symbol)
        if (existingOwner == null) {
            toggleMultiSelectStock(symbol)
            return
        }
        _state.update {
            it.copy(
                focusSymbol = symbol,
                activeMarketScreenId = existingOwner,
                expandedCardKey = null,
                lightsOutDimmingActive = false,
            )
        }
        // Defer news refresh strictly past the 680ms spatial glide/merge so RightNewsScreen never contends on RenderThread!
        scheduleNewsFeedRefresh(delayMs = 760L)
        refreshNearStageCards()
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
        if (_state.value.mixedStageActive && _state.value.spatialWidgets.any { it.bindMode == "FOLLOW_FOCUS" }) {
            refreshWidgetsData(forceFresh = false)
        }
    }

    /**
     * Left Window unified row / Morandi-dot click (multi-board aware):
     * - Unselected stock (gray dot) -> lights up in `activeMarketScreenId`'s Morandi color and displays on that board (`0ms` instant!).
     * - Already-selected stock (any board's Morandi dot) -> turns off its dot and removes it from whichever board owns it.
     */
    fun toggleMultiSelectStock(symbol: String) {
        prewarmPanelsJob?.cancel()
        val cur = _state.value

        // In Full-Space `推演` Stage, never overwrite hibernated Shared-Space multi-board `selectedSymbols`
        if (cur.activeTopTab == SpatialTopTab.DEBATE) {
            selectDebateFocusStock(symbol)
            return
        }

        val existingOwner = cur.ownerScreenIdForSymbol(symbol)
        val isRemoving = existingOwner != null

        val nextBoards = if (existingOwner != null) {
            cur.marketBoards.map { b ->
                if (b.boardId == existingOwner) b.copy(selectedSymbols = b.selectedSymbols - symbol) else b
            }
        } else {
            val targetId = cur.marketBoards.firstOrNull { it.boardId == cur.activeMarketScreenId }?.boardId
                ?: cur.marketBoards.first().boardId
            cur.marketBoards.map { b ->
                if (b.boardId == targetId) b.copy(selectedSymbols = b.selectedSymbols + symbol) else b
            }
        }

        val allRemaining = nextBoards.flatMap { it.selectedSymbols }.distinct()
        val nextFocus = when {
            !isRemoving -> symbol
            cur.focusSymbol in allRemaining -> cur.focusSymbol
            allRemaining.isNotEmpty() -> allRemaining.last()
            else -> cur.focusSymbol
        }
        _state.update { stateNow ->
            val updated = stateNow.copy(
                marketBoards = nextBoards,
                focusSymbol = nextFocus,
                expandedCardKey = if (nextFocus != cur.focusSymbol) null else stateNow.expandedCardKey,
                lightsOutDimmingActive = if (nextFocus != cur.focusSymbol) false else stateNow.lightsOutDimmingActive,
            )
            hydrateAllBoardsInstant(updated)
        }
        val affectedBoardId = existingOwner
            ?: cur.marketBoards.firstOrNull { it.boardId == cur.activeMarketScreenId }?.boardId
            ?: cur.marketBoards.firstOrNull()?.boardId
        val prevSymCount = cur.marketBoards.firstOrNull { it.boardId == affectedBoardId }?.selectedSymbols?.size ?: 0
        val nextSymCount = nextBoards.firstOrNull { it.boardId == affectedBoardId }?.selectedSymbols?.size ?: 0
        val causesVerticalHeightMorph = prevSymCount != nextSymCount && (prevSymCount >= 3 || nextSymCount >= 3)

        if (!isRemoving && allRemaining.isNotEmpty()) {
            refreshCenterMarketPanels(onlyMissingOrStale = true)
        } else if (allRemaining.isEmpty()) {
            marketPanelJob?.cancel()
            _state.update { it.copy(loadingMarket = false) }
        }
        // Defer RightNewsScreen Python/JSON/RenderThread update past vertical board expansion/shrink (`~680ms`)!
        scheduleNewsFeedRefresh(delayMs = if (causesVerticalHeightMorph) 740L else 220L)
        if (nextFocus != cur.focusSymbol) {
            if (_state.value.activeTopTab == SpatialTopTab.DEBATE || _state.value.workbenchOpen) {
                refreshNearStageCards()
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
            }
            if (_state.value.mixedStageActive && _state.value.spatialWidgets.any { it.bindMode == "FOLLOW_FOCUS" }) {
                refreshWidgetsData(forceFresh = false)
            }
        }
    }

    fun setCenterPage(page: Int) {
        val maxPage = ((_state.value.selectedSymbols.size - 1).coerceAtLeast(0)) / 4
        _state.update { it.copy(centerPageIndex = page.coerceIn(0, maxPage)) }
        refreshCenterMarketPanels(onlyMissingOrStale = true)
    }

    fun toggleIndicesExpanded(boardId: String = SCREEN_PRIMARY) {
        _state.update { cur ->
            val nextActive = if (cur.marketBoards.any { it.boardId == boardId }) boardId else cur.activeMarketScreenId
            syncPrimaryMirror(
                cur.copy(
                    activeMarketScreenId = nextActive,
                    marketBoards = cur.marketBoards.map { b ->
                        if (b.boardId == boardId) b.copy(indicesExpanded = !b.indicesExpanded) else b
                    },
                )
            )
        }
    }

    fun setChartPeriod(period: String, boardId: String = SCREEN_PRIMARY) {
        val target = _state.value.marketBoards.firstOrNull { it.boardId == boardId } ?: return
        prewarmPanelsJob?.cancel()
        if (target.chartPeriod == period) {
            setActiveMarketScreen(boardId)
            return
        }
        _state.update { cur ->
            val nextBoards = cur.marketBoards.map { b ->
                if (b.boardId == boardId) {
                    b.copy(
                        chartPeriod = period,
                        marketPanels = buildInstantPanelsFor(
                            symbols = b.selectedSymbols,
                            cur = cur,
                            period = period,
                            adjust = b.chartAdjust,
                            existingPanels = b.marketPanels,
                        ),
                    )
                } else b
            }
            syncPrimaryMirror(cur.copy(activeMarketScreenId = boardId, marketBoards = nextBoards))
        }
        refreshCenterMarketPanels(onlyMissingOrStale = true)
    }

    fun setChartAdjust(adjust: String, boardId: String = SCREEN_PRIMARY) {
        val target = _state.value.marketBoards.firstOrNull { it.boardId == boardId } ?: return
        prewarmPanelsJob?.cancel()
        if (target.chartAdjust == adjust) {
            setActiveMarketScreen(boardId)
            return
        }
        _state.update { cur ->
            val nextBoards = cur.marketBoards.map { b ->
                if (b.boardId == boardId) {
                    b.copy(
                        chartAdjust = adjust,
                        marketPanels = buildInstantPanelsFor(
                            symbols = b.selectedSymbols,
                            cur = cur,
                            period = b.chartPeriod,
                            adjust = adjust,
                            existingPanels = b.marketPanels,
                        ),
                    )
                } else b
            }
            syncPrimaryMirror(cur.copy(activeMarketScreenId = boardId, marketBoards = nextBoards))
        }
        refreshCenterMarketPanels(onlyMissingOrStale = true)
    }

    fun toggleMaVisible(maKey: String) {
        _state.update { cur ->
            val currentVal = cur.maVisible[maKey] ?: true
            cur.copy(maVisible = cur.maVisible + (maKey to !currentVal))
        }
    }

    fun reorderWatchlist(orderedSymbols: List<String>) {
        val cur = _state.value
        if (orderedSymbols.isEmpty() || cur.watchlist.size <= 1) return
        val bySym = cur.watchlist.associateBy { it.symbol }
        val seen = HashSet<String>()
        val reordered = ArrayList<WatchlistItem>(cur.watchlist.size)
        for (sym in orderedSymbols) {
            val item = bySym[sym]
            if (item != null && seen.add(sym)) {
                reordered.add(item)
            }
        }
        for (item in cur.watchlist) {
            if (seen.add(item.symbol)) {
                reordered.add(item)
            }
        }
        if (reordered.map { it.symbol } == cur.watchlist.map { it.symbol }) return
        _state.update { it.copy(watchlist = reordered) }
        scope.launch {
            val payload = JSONObject().put("symbols", JSONArray(reordered.map { it.symbol }))
            PythonBridge.call(appContext, "reorder_watchlist", payload).onFailure { err ->
                showBanner("自选排序保存失败：${err.message}")
            }
        }
    }

    fun refreshCenterMarketPanels(forceFresh: Boolean = false, onlyMissingOrStale: Boolean = false) {
        val cur = _state.value
        data class ScreenFetchGroup(val period: String, val adjust: String, val symbols: List<String>)

        val groupMap = LinkedHashMap<Pair<String, String>, LinkedHashSet<String>>()
        cur.marketBoards.forEach { b ->
            if (b.selectedSymbols.isNotEmpty()) {
                val fetchPeriod = backendPeriodOf(b.chartPeriod)
                val effAdj = if (fetchPeriod == "intraday") "qfq" else b.chartAdjust
                groupMap.getOrPut(fetchPeriod to effAdj) { LinkedHashSet() }.addAll(b.selectedSymbols.take(12))
            }
        }

        if (groupMap.isEmpty()) {
            marketPanelJob?.cancel()
            _state.update { st ->
                syncPrimaryMirror(
                    st.copy(
                        marketBoards = st.marketBoards.map { it.copy(marketPanels = emptyList()) },
                        loadingMarket = false,
                    )
                )
            }
            return
        }

        val nowMs = System.currentTimeMillis()
        val fetchGroups = ArrayList<ScreenFetchGroup>()
        for ((key, symSet) in groupMap) {
            val (period, adjust) = key
            val ttlMs = if (period == "intraday") 25_000L else 90_000L
            val allSyms = symSet.toList()
            val toFetch = if (!forceFresh && onlyMissingOrStale) {
                allSyms.filter { sym ->
                    val hit = panelCache[panelCacheKey(sym, period, adjust)]
                    hit == null || !hit.panel.hasChartPayload(period) || (nowMs - hit.fetchedAtMs) > ttlMs
                }
            } else {
                allSyms
            }
            if (toFetch.isNotEmpty()) {
                fetchGroups.add(ScreenFetchGroup(period = period, adjust = adjust, symbols = toFetch))
            }
        }

        // 100% warm cache hit across all boards: rebuild instant curves in 0ms!
        if (fetchGroups.isEmpty() && cur.benchmarks.isNotEmpty()) {
            _state.update { st ->
                hydrateAllBoardsInstant(st.copy(loadingMarket = false))
            }
            scheduleWatchlistPanelsPrewarm()
            return
        }

        val effectiveGroups = if (fetchGroups.isNotEmpty()) {
            fetchGroups
        } else {
            val firstEntry = groupMap.entries.first()
            listOf(ScreenFetchGroup(firstEntry.key.first, firstEntry.key.second, firstEntry.value.toList()))
        }

        if (!isNetworkAvailable() && onlyMissingOrStale) {
            _state.update { st -> hydrateAllBoardsInstant(st.copy(loadingMarket = false)) }
            return
        }

        marketPanelJob?.cancel()
        marketPanelJob = scope.launch {
            _state.update { st ->
                val anyEmptyBoardNeedsLoad = st.marketBoards.any { it.selectedSymbols.isNotEmpty() && it.marketPanels.isEmpty() }
                st.copy(loadingMarket = anyEmptyBoardNeedsLoad)
            }
            var anySuccess = false
            var lastError: Throwable? = null
            val fetchedQuotes = HashMap<String, QuoteSnap>()
            val benches = ArrayList<BenchmarkIndexSnap>()

            effectiveGroups.forEachIndexed { groupIdx, grp ->
                val skipBenches = groupIdx > 0 || (onlyMissingOrStale && _state.value.benchmarks.isNotEmpty())
                val payload = JSONObject().apply {
                    put("symbols", JSONArray(grp.symbols))
                    put("period", grp.period)
                    put("adjust", grp.adjust)
                    put("fresh", forceFresh)
                    put("skip_benchmarks", skipBenches)
                }
                PythonBridge.call(appContext, "get_multi_stock_panels", payload).onSuccess { data ->
                    anySuccess = true
                    val (parsedPanels, parsedBenches) = withContext(Dispatchers.Default) {
                        val arr = data.optJSONArray("panels") ?: JSONArray()
                        val pList = ArrayList<StockMarketPanel>(arr.length())
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { obj -> pList.add(StockMarketPanel.fromJson(obj)) }
                        }
                        val bList = ArrayList<BenchmarkIndexSnap>()
                        val bArr = data.optJSONArray("benchmarks")
                        if (bArr != null && benches.isEmpty()) {
                            for (i in 0 until bArr.length()) {
                                bArr.optJSONObject(i)?.let { bList.add(BenchmarkIndexSnap.fromJson(it)) }
                            }
                        }
                        pList to bList
                    }
                    val doneMs = System.currentTimeMillis()
                    for (parsed in parsedPanels) {
                        panelCache[panelCacheKey(parsed.symbol, grp.period, grp.adjust)] = CachedPanelEntry(parsed, doneMs)
                        parsed.quote?.let { q -> fetchedQuotes[parsed.symbol] = q }
                    }
                    if (parsedBenches.isNotEmpty() && benches.isEmpty()) {
                        benches.addAll(parsedBenches)
                    }
                }.onFailure { err ->
                    lastError = err
                }
            }

            if (anySuccess) {
                _state.update { curState ->
                    val syncedWatchlist = if (fetchedQuotes.isEmpty()) {
                        curState.watchlist
                    } else {
                        curState.watchlist.map { wl ->
                            val freshQ = fetchedQuotes[wl.symbol]
                            if (freshQ != null) wl.copy(quote = freshQ) else wl
                        }
                    }
                    val nextState = curState.copy(
                        loadingMarket = false,
                        watchlist = syncedWatchlist,
                        benchmarks = if (benches.isNotEmpty()) benches else curState.benchmarks,
                    )
                    hydrateAllBoardsInstant(nextState)
                }
                scheduleWatchlistPanelsPrewarm()
            } else {
                _state.update { it.copy(loadingMarket = false) }
                lastError?.let { showBanner("K线面板加载失败：${it.message}") }
            }
        }
    }

    /**
     * Quietly pre-warms remaining watchlist stocks 1-by-1 only during genuine idle periods,
     * never contending on Chaquopy's Python GIL while the user is interacting with boards.
     */
    private fun scheduleWatchlistPanelsPrewarm(initialDelayMs: Long = 3800L) {
        prewarmPanelsJob?.cancel()
        if (!isNetworkAvailable()) return
        prewarmPanelsJob = scope.launch {
            delay(initialDelayMs)
            if (!isNetworkAvailable()) return@launch
            val snap = _state.value
            if (!snap.initialized || snap.busyActionLabel != null) return@launch
            val activeBoard = snap.marketBoards.firstOrNull { it.boardId == snap.activeMarketScreenId }
                ?: snap.marketBoards.firstOrNull()
            val period = backendPeriodOf(activeBoard?.chartPeriod ?: snap.chartPeriod)
            val adjust = if (period == "intraday") "qfq" else (activeBoard?.chartAdjust ?: snap.chartAdjust)
            val nowMs = System.currentTimeMillis()
            val missing = snap.watchlist
                .map { it.symbol }
                .take(12)
                .filter { sym ->
                    val hit = panelCache[panelCacheKey(sym, period, adjust)]
                    hit == null || !hit.panel.hasChartPayload(period) || (nowMs - hit.fetchedAtMs) > 120_000L
                }
            for (sym in missing) {
                if (!isActive || _state.value.busyActionLabel != null) break
                if (marketPanelJob?.isActive == true || newsRefreshJob?.isActive == true) {
                    delay(1200L)
                    if (!isActive) break
                }
                val payload = JSONObject().apply {
                    put("symbols", JSONArray(listOf(sym)))
                    put("period", period)
                    put("adjust", adjust)
                    put("fresh", false)
                    put("skip_benchmarks", true)
                }
                PythonBridge.call(appContext, "get_multi_stock_panels", payload).onSuccess { data ->
                    val parsedPanels = withContext(Dispatchers.Default) {
                        val arr = data.optJSONArray("panels") ?: JSONArray()
                        val list = ArrayList<StockMarketPanel>(arr.length())
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { obj -> list.add(StockMarketPanel.fromJson(obj)) }
                        }
                        list
                    }
                    val ts = System.currentTimeMillis()
                    var touchedDisplayed = false
                    val displayedNow = _state.value.allDisplayedSymbols().toSet()
                    for (parsed in parsedPanels) {
                        panelCache[panelCacheKey(parsed.symbol, period, adjust)] = CachedPanelEntry(parsed, ts)
                        if (parsed.symbol in displayedNow) {
                            touchedDisplayed = true
                        }
                    }
                    if (touchedDisplayed) {
                        _state.update { cur -> hydrateAllBoardsInstant(cur) }
                    }
                }
                delay(550L)
            }
        }
    }

    private fun scheduleNewsFeedRefresh(delayMs: Long = 0L) {
        newsRefreshJob?.cancel()
        newsRefreshJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            refreshNewsFeedInternal()
        }
    }

    // -------------------- Right News Window --------------------

    fun setNewsTab(tabIndex: Int) {
        _state.update { it.copy(newsTabIndex = tabIndex) }
    }

    fun toggleNewsScopeAllSelected(allSelected: Boolean) {
        _state.update { it.copy(newsScopeAllSelected = allSelected) }
        refreshNewsFeed()
    }

    fun openArticlePreview(article: NewsArticleItem?) {
        _state.update { it.copy(previewArticle = article) }
    }

    fun refreshNewsFeed() {
        scheduleNewsFeedRefresh(delayMs = 0L)
    }

    private suspend fun refreshNewsFeedInternal() {
        if (!isNetworkAvailable()) return
        val cur = _state.value
        val allDisplayed = cur.allDisplayedSymbols()
        // Automatically show multi-stock news whenever multiple stocks are displayed across open market screens;
        // prioritize `focusSymbol` first so the most recently picked stock is always included!
        val prioritized = if (cur.focusSymbol.isNotBlank() && cur.focusSymbol in allDisplayed) {
            listOf(cur.focusSymbol) + allDisplayed.filterNot { it == cur.focusSymbol }
        } else {
            allDisplayed
        }
        val targetSyms = when {
            prioritized.size > 1 -> prioritized.take(4)
            prioritized.size == 1 -> listOf(prioritized.first())
            cur.focusSymbol.isNotBlank() -> listOf(cur.focusSymbol)
            else -> emptyList()
        }
        _state.update { it.copy(loadingNews = true) }
        val payload = JSONObject().apply {
            put("symbols", JSONArray(targetSyms))
            put("include_telegraph", true)
        }
        PythonBridge.call(appContext, "get_stock_news_feed", payload).onSuccess { data ->
            val parsedFeed = withContext(Dispatchers.Default) { NewsFeedState.fromJson(data) }
            _state.update { it.copy(loadingNews = false, newsFeed = parsedFeed) }
        }.onFailure {
            _state.update { it.copy(loadingNews = false) }
        }
    }

    // -------------------- Near-Ground 5-Card Stage & Debate Engine --------------------

    fun toggleExpandedNearCard(cardKey: String?) {
        _state.update { cur ->
            val next = if (cardKey == null || cur.expandedCardKey == cardKey) null else cardKey
            cur.copy(
                expandedCardKey = next,
                lightsOutDimmingActive = if (next != null) false else cur.lightsOutDimmingActive,
            )
        }
    }

    fun setExpandedNearCardExplicit(cardKey: String?) {
        _state.update {
            it.copy(
                expandedCardKey = cardKey,
                nearPopupMode = if (cardKey == "LIVE_LOG") "LIVE_LOG" else "REPORT",
                lightsOutDimmingActive = if (cardKey != null) false else it.lightsOutDimmingActive,
            )
        }
    }

    fun openNearReportPopup(predictionId: Int, sectionKey: String = "VERDICT") {
        _state.update {
            it.copy(
                nearPopupMode = "REPORT",
                inspectingRunId = null,
                expandedCardKey = sectionKey,
                widgetDrawerVisible = false,
                lightsOutDimmingActive = false,
            )
        }
        refreshNearStageCards(predictionId = predictionId, purgeFailedRuns = false)
    }

    fun openNearLiveRunPopup(runId: Int? = null) {
        _state.update {
            it.copy(
                nearPopupMode = "LIVE_LOG",
                inspectingRunId = runId,
                expandedCardKey = "LIVE_LOG",
                widgetDrawerVisible = false,
                lightsOutDimmingActive = false,
            )
        }
    }

    fun dismissDebateRun(runId: Int) {
        _state.update { cur ->
            val nextActive = cur.activeDebateRun?.takeUnless { it.id == runId && it.status != "RUNNING" }
            val nextStage = cur.nearStage?.copy(
                failedRuns = cur.nearStage.failedRuns.filterNot { it.id == runId }
            )
            cur.copy(activeDebateRun = nextActive, nearStage = nextStage)
        }
        if (runId > 0) {
            scope.launch {
                PythonBridge.call(appContext, "dismiss_debate_run", JSONObject().put("run_id", runId))
            }
        }
    }

    /**
     * Automatically clears failed debate runs/prompts so any previous failed run does not reappear
     * the next time the user opens a stock's debate deck or re-enters the `推演` page.
     */
    fun clearFailedDebateRuns(symbol: String? = null) {
        _state.update { cur ->
            val activeIsFailed = cur.activeDebateRun != null &&
                cur.activeDebateRun.status != "RUNNING" &&
                (symbol == null || cur.activeDebateRun.symbol == symbol)
            val nextActive = if (activeIsFailed) null else cur.activeDebateRun
            val nextStage = cur.nearStage?.let { ns ->
                if (symbol == null || ns.symbol == symbol) {
                    ns.copy(failedRuns = emptyList())
                } else ns
            }
            val closeFailedPopup = cur.expandedCardKey != null &&
                cur.nearPopupMode == "LIVE_LOG" &&
                cur.activeDebateRun?.status != "RUNNING"
            val clearFailedBanner = cur.statusBanner?.let { b ->
                b.contains("推演中断") || b.contains("推演失败")
            } == true
            cur.copy(
                activeDebateRun = nextActive,
                nearStage = nextStage,
                expandedCardKey = if (closeFailedPopup) null else cur.expandedCardKey,
                inspectingRunId = if (closeFailedPopup) null else cur.inspectingRunId,
                statusBanner = if (clearFailedBanner) null else cur.statusBanner,
            )
        }
        if (::appContext.isInitialized) {
            scope.launch {
                val payload = JSONObject()
                if (!symbol.isNullOrBlank()) {
                    payload.put("symbol", symbol)
                }
                PythonBridge.call(appContext, "clear_failed_debate_runs", payload)
            }
        }
    }

    private const val ENABLE_DEBATE_MOCK_PREVIEW = false
    private val dismissedMockPreviewKeys = java.util.Collections.synchronizedSet(HashSet<String>())

    fun deletePredictionRecord(predictionId: Int) {
        val sym = _state.value.focusSymbol
        if (predictionId < 0) {
            dismissedMockPreviewKeys.add("$sym:$predictionId")
            _state.update { cur ->
                val ns = cur.nearStage ?: return@update cur
                val remVers = ns.versions.filterNot { it.id == predictionId }
                val remGroups = ns.weekGroups.mapNotNull { g ->
                    val vs = g.versions.filterNot { it.id == predictionId }
                    if (vs.isEmpty()) null else g.copy(versions = vs)
                }
                val nextSel = if (ns.selectedPredictionId == predictionId) remVers.firstOrNull()?.id else ns.selectedPredictionId
                val closePopup = cur.expandedCardKey != null && cur.nearPopupMode == "REPORT" && ns.selectedPredictionId == predictionId
                cur.copy(
                    expandedCardKey = if (closePopup) null else cur.expandedCardKey,
                    nearStage = ns.copy(
                        hasPrediction = remVers.isNotEmpty(),
                        selectedPredictionId = nextSel,
                        versions = remVers,
                        weekGroups = remGroups,
                    ),
                )
            }
            return
        }
        scope.launch {
            PythonBridge.call(appContext, "delete_prediction", JSONObject().put("prediction_id", predictionId)).onSuccess {
                _state.update { cur ->
                    val closePopup = cur.expandedCardKey != null && cur.nearPopupMode == "REPORT" && cur.nearStage?.selectedPredictionId == predictionId
                    if (closePopup) cur.copy(expandedCardKey = null) else cur
                }
                refreshWatchlist(silent = true)
                refreshCenterMarketPanels(onlyMissingOrStale = true)
                refreshNearStageCards()
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
                showBanner("已删除该条推演记录")
            }.onFailure { err ->
                showBanner("删除失败：${err.message}")
            }
        }
    }

    private fun buildMockPreviewCardsForVersion(
        symbol: String,
        stockName: String,
        ver: VersionMeta,
    ): List<NearStageCard> {
        val tone = AppColors.ratingTone(ver.lightsRating)
        val direction = when (tone) {
            "bull" -> "震荡上行 · 看涨"
            "bear" -> "重心下移 · 防守"
            else -> "区间博弈 · 分歧"
        }
        val lowPct = ver.expectedLowPct ?: -2.5
        val highPct = ver.expectedHighPct ?: 4.5
        val sup = ver.supportPrice ?: 21.60
        val res = ver.resistancePrice ?: 23.85
        val conf = ver.confidence ?: 74
        val verdictJson = JSONObject().apply {
            put("lights_rating", ver.lightsRating)
            put("week_label", ver.weekLabel)
            put("expected_direction", direction)
            put("expected_range_pct", JSONArray().put(lowPct).put(highPct))
            put("support_price", sup)
            put("resistance_price", res)
            put("confidence", conf)
            put(
                "judge_r1",
                JSONObject().apply {
                    put("summary", "首轮盲测：多空围绕 $stockName($symbol) 量价结构、板块资金回流与筹码集中度展开独立举证。")
                },
            )
            put(
                "judge_r2",
                JSONObject().apply {
                    put(
                        "verdict_summary",
                        "【临时预览卷宗 · ${ver.weekLabel} V${ver.version}】综合双轮交叉质证，$stockName($symbol) 本周评级为「${ver.lightsRating}」，预计波动区间 ${String.format("%.1f%% ~ +%.1f%%", lowPct, highPct)}，下方关键支撑 $sup，上方压力 $res（置信度 $conf%）。",
                    )
                    put(
                        "key_drivers",
                        JSONArray()
                            .put(JSONObject().put("point", "量能与筹码结构").put("detail", "近期换手率温和放大，下方筹码峰在 $sup 附近形成较强承接。"))
                            .put(JSONObject().put("point", "催化与风险边界").put("detail", "若放量突破 $res 则打开上行空间；若跌破 $sup 需严格执行仓位纪律。")),
                    )
                },
            )
        }
        val bullJson = JSONObject().apply {
            put(
                "bull_r1",
                JSONObject().apply {
                    put("thesis", "主力资金净流入改善，XR 光学与声学核心产线稼动率维持高位。")
                    put(
                        "arguments",
                        JSONArray()
                            .put(JSONObject().put("claim", "估值与位置具备性价比").put("evidence", "回踩均线支撑不破，缩量洗盘特征明显。")),
                    )
                },
            )
            put(
                "bull_r2",
                JSONObject().apply {
                    put("rebuttal", "针对空方担忧的短期波动，订单能见度与现金流足以提供安全垫。")
                },
            )
        }
        val bearJson = JSONObject().apply {
            put(
                "bear_r1",
                JSONObject().apply {
                    put("thesis", "上方套牢盘在 $res 一带仍有抛压，板块轮动速度偏快。")
                    put(
                        "arguments",
                        JSONArray()
                            .put(JSONObject().put("claim", "追高赔率受限").put("evidence", "需等待放量确认后再行右侧加仓。")),
                    )
                },
            )
            put(
                "bear_r2",
                JSONObject().apply {
                    put("rebuttal", "在未有效站稳 $res 前，宜保持防守反击节奏。")
                },
            )
        }
        return listOf(
            NearStageCard(
                key = "VERDICT",
                title = "终审裁决",
                badge = "V${ver.version}",
                tone = tone,
                headline = "${ver.lightsRating} · $direction",
                subline = "${ver.weekLabel} · 置信度 $conf%",
                detailRaw = verdictJson.toString(),
            ),
            NearStageCard(
                key = "BULL",
                title = "多方立论",
                badge = "R1+R2",
                tone = "bull",
                headline = "多头核心催化与反驳",
                subline = "目标压力位 $res",
                detailRaw = bullJson.toString(),
            ),
            NearStageCard(
                key = "BEAR",
                title = "空方审视",
                badge = "R1+R2",
                tone = "bear",
                headline = "空头风险边界与质证",
                subline = "防守支撑位 $sup",
                detailRaw = bearJson.toString(),
            ),
        )
    }

    private fun injectMockPreviewIfEmpty(
        rawStage: NearStageState,
        requestedPredictionId: Int?,
        basePriceHint: Double?,
    ): NearStageState {
        // Only inject preview samples when no real SQLite predictions exist yet, and keep 1 flat record per week (never stacked!)
        if (!ENABLE_DEBATE_MOCK_PREVIEW || rawStage.versions.isNotEmpty()) return rawStage
        val p = (basePriceHint?.takeIf { it > 0.5 } ?: 22.50)
        fun r2(v: Double): Double = kotlin.math.round(v * 100.0) / 100.0

        val flatMockSamples = listOf(
            VersionMeta(
                id = -9501,
                weekLabel = "2026-W50",
                version = 1,
                lightsRating = "亮灯冲锋",
                expectedLowPct = -1.6,
                expectedHighPct = 6.4,
                supportPrice = r2(p * 0.98),
                resistancePrice = r2(p * 1.065),
                expectedReturnPct = 2.68,
                payoffAsymmetryRatio = 2.85,
                confidence = 81,
                reviewed = false,
                createdAt = "2026-12-17 15:20",
            ),
            VersionMeta(
                id = -9491,
                weekLabel = "2026-W49",
                version = 1,
                lightsRating = "留灯观望",
                expectedLowPct = -2.8,
                expectedHighPct = 3.5,
                supportPrice = r2(p * 0.968),
                resistancePrice = r2(p * 1.038),
                expectedReturnPct = 0.24,
                payoffAsymmetryRatio = 1.18,
                confidence = 70,
                reviewed = true,
                createdAt = "2026-12-09 15:40",
            ),
            VersionMeta(
                id = -9481,
                weekLabel = "2026-W48",
                version = 1,
                lightsRating = "关灯预警",
                expectedLowPct = -5.4,
                expectedHighPct = 1.2,
                supportPrice = r2(p * 0.945),
                resistancePrice = r2(p * 1.015),
                expectedReturnPct = -2.35,
                payoffAsymmetryRatio = 0.42,
                confidence = 75,
                reviewed = true,
                createdAt = "2026-11-29 19:10",
            ),
            VersionMeta(
                id = -9471,
                weekLabel = "2026-W47",
                version = 1,
                lightsRating = "小吃一口",
                expectedLowPct = -1.5,
                expectedHighPct = 4.8,
                supportPrice = r2(p * 0.955),
                resistancePrice = r2(p * 1.05),
                expectedReturnPct = 1.54,
                payoffAsymmetryRatio = 1.96,
                confidence = 76,
                reviewed = true,
                createdAt = "2026-11-22 20:45",
            ),
            VersionMeta(
                id = -9461,
                weekLabel = "2026-W46",
                version = 1,
                lightsRating = "亮灯冲锋",
                expectedLowPct = -1.8,
                expectedHighPct = 5.9,
                supportPrice = r2(p * 0.942),
                resistancePrice = r2(p * 1.045),
                expectedReturnPct = 2.31,
                payoffAsymmetryRatio = 2.48,
                confidence = 79,
                reviewed = true,
                createdAt = "2026-11-15 19:30",
            ),
            VersionMeta(
                id = -9451,
                weekLabel = "2026-W45",
                version = 1,
                lightsRating = "留灯观望",
                expectedLowPct = -3.0,
                expectedHighPct = 3.1,
                supportPrice = r2(p * 0.930),
                resistancePrice = r2(p * 1.022),
                expectedReturnPct = 0.05,
                payoffAsymmetryRatio = 1.03,
                confidence = 68,
                reviewed = true,
                createdAt = "2026-11-08 18:15",
            ),
            VersionMeta(
                id = -9441,
                weekLabel = "2026-W44",
                version = 1,
                lightsRating = "小吃一口",
                expectedLowPct = -1.9,
                expectedHighPct = 4.4,
                supportPrice = r2(p * 0.925),
                resistancePrice = r2(p * 1.032),
                expectedReturnPct = 1.28,
                payoffAsymmetryRatio = 1.78,
                confidence = 74,
                reviewed = true,
                createdAt = "2026-11-01 20:05",
            ),
            VersionMeta(
                id = -9431,
                weekLabel = "2026-W43",
                version = 1,
                lightsRating = "关灯预警",
                expectedLowPct = -4.8,
                expectedHighPct = 1.5,
                supportPrice = r2(p * 0.910),
                resistancePrice = r2(p * 0.998),
                expectedReturnPct = -1.92,
                payoffAsymmetryRatio = 0.51,
                confidence = 77,
                reviewed = true,
                createdAt = "2026-10-25 19:50",
            ),
        ).filterNot { "${rawStage.symbol}:${it.id}" in dismissedMockPreviewKeys }

        if (flatMockSamples.isEmpty()) return rawStage

        val groups = flatMockSamples.map { WeekPredictionGroup(it.weekLabel, listOf(it)) }
        val chosen = flatMockSamples.firstOrNull { it.id == requestedPredictionId } ?: flatMockSamples.first()
        val cardsForChosen = buildMockPreviewCardsForVersion(rawStage.symbol, rawStage.stockName, chosen)
        return rawStage.copy(
            hasPrediction = true,
            selectedPredictionId = chosen.id,
            weekLabel = chosen.weekLabel,
            version = chosen.version,
            lightsRating = chosen.lightsRating,
            versions = flatMockSamples,
            weekGroups = groups,
            cards = cardsForChosen,
        )
    }

    fun selectPredictionVersion(predictionId: Int) {
        if (ENABLE_DEBATE_MOCK_PREVIEW && predictionId < 0) {
            _state.update { cur ->
                val ns = cur.nearStage ?: return@update cur
                val target = ns.versions.firstOrNull { it.id == predictionId } ?: return@update cur
                cur.copy(
                    nearStage = ns.copy(
                        selectedPredictionId = target.id,
                        weekLabel = target.weekLabel,
                        version = target.version,
                        lightsRating = target.lightsRating,
                        cards = buildMockPreviewCardsForVersion(ns.symbol, ns.stockName, target),
                    )
                )
            }
            return
        }
        refreshNearStageCards(predictionId = predictionId, purgeFailedRuns = false)
    }

    fun refreshNearStageCards(
        predictionId: Int? = null,
        purgeFailedRuns: Boolean = true,
        onLoaded: ((NearStageState) -> Unit)? = null,
    ) {
        if (ENABLE_DEBATE_MOCK_PREVIEW && predictionId != null && predictionId < 0) {
            selectPredictionVersion(predictionId)
            _state.value.nearStage?.let { onLoaded?.invoke(it) }
            return
        }
        val sym = _state.value.focusSymbol
        if (sym.isBlank()) return
        scope.launch {
            _state.update { it.copy(loadingStage = true) }
            val payload = JSONObject().apply {
                put("symbol", sym)
                if (predictionId != null && predictionId > 0) put("prediction_id", predictionId)
                if (purgeFailedRuns) put("purge_failed", true)
            }
            PythonBridge.call(appContext, "get_near_stage_cards", payload).onSuccess { data ->
                val parsedStage = withContext(Dispatchers.Default) { NearStageState.fromJson(data) }
                val refPrice = _state.value.watchlist.firstOrNull { it.symbol == sym }?.quote?.price
                val stage = injectMockPreviewIfEmpty(parsedStage, predictionId, refPrice)
                _state.update {
                    val prevStartMs = it.activeDebateRun?.startedAtEpochMs?.takeIf { ms -> ms > 0L } ?: System.currentTimeMillis()
                    val hydratedRun = stage.activeRun?.copy(startedAtEpochMs = prevStartMs)
                    it.copy(
                        loadingStage = false,
                        nearStage = stage,
                        activeDebateRun = hydratedRun ?: it.activeDebateRun?.takeIf { r -> r.status == "RUNNING" && r.symbol == sym },
                    )
                }
                onLoaded?.invoke(stage)
                if (stage.activeRun?.status == "RUNNING") {
                    monitorDebateRun(stage.activeRun.id)
                }
            }.onFailure { err ->
                _state.update { it.copy(loadingStage = false) }
                showBanner("近景推演卡片加载失败：${err.message}")
            }
        }
    }

    fun startWeeklyDebate(customFocus: String = "") {
        val sym = _state.value.focusSymbol
        if (sym.isBlank()) return
        if (_state.value.activeDebateRun?.let { it.symbol == sym && it.status == "RUNNING" } == true) return
        val bootMs = System.currentTimeMillis()
        // Optimistic 0ms desktop liquid-fill running card pop-in on direct finger poke!
        _state.update {
            it.copy(
                statusBanner = null,
                lightsOutDimmingActive = false,
                activeDebateRun = DebateRunSnap(
                    id = -1,
                    symbol = sym,
                    status = "RUNNING",
                    currentStep = "并发拉取 45 源盘面与财报数据",
                    progressPct = 4,
                    predictionId = null,
                    errorMessage = "",
                    latestLogMessage = "正在初始化多空双轮盲测推演...",
                    startedAtEpochMs = bootMs,
                ),
            )
        }
        scope.launch {
            val payload = JSONObject().apply {
                put("symbol", sym)
                put("custom_focus", customFocus)
                put("blocking", false)
            }
            PythonBridge.call(appContext, "start_debate", payload).onSuccess { data ->
                val runId = data.optInt("run_id", 0)
                if (runId > 0) {
                    _state.update { cur ->
                        cur.copy(
                            activeDebateRun = cur.activeDebateRun?.copy(id = runId)
                        )
                    }
                    monitorDebateRun(runId)
                }
            }.onFailure { err ->
                _state.update { cur ->
                    cur.copy(
                        activeDebateRun = DebateRunSnap(
                            id = -1,
                            symbol = sym,
                            status = "FAILED",
                            currentStep = "推演中断",
                            progressPct = 8,
                            predictionId = null,
                            errorMessage = err.message ?: "启动推演失败",
                            latestLogMessage = err.message ?: "启动推演失败",
                            startedAtEpochMs = bootMs,
                        )
                    )
                }
                showBanner("启动推演失败：${err.message}")
            }
        }
    }

    private fun monitorDebateRun(runId: Int) {
        debatePollJob?.cancel()
        debatePollJob = scope.launch {
            while (isActive) {
                val res = PythonBridge.call(appContext, "get_debate_status", JSONObject().put("run_id", runId))
                val rawRun = res.getOrNull()?.optJSONObject("run")?.let { DebateRunSnap.fromJson(it) }
                if (rawRun == null) break
                val startMs = _state.value.activeDebateRun?.startedAtEpochMs?.takeIf { it > 0L } ?: System.currentTimeMillis()
                val run = rawRun.copy(startedAtEpochMs = startMs)
                _state.update { it.copy(activeDebateRun = run) }
                if (run.status != "RUNNING") {
                    if (run.status == "COMPLETED") {
                        showBanner("${run.symbol} 双轮盲测推演已完成，近景结果卡已生成！")
                        loadSettings()
                        refreshWatchlist(silent = true)
                        refreshCenterMarketPanels()
                        refreshNearStageCards(predictionId = run.predictionId, purgeFailedRuns = true) { stage ->
                            val completedVer = stage.versions.firstOrNull { it.id == run.predictionId }
                                ?: stage.versions.firstOrNull()
                            val completedRating = completedVer?.lightsRating?.takeIf { it.isNotBlank() }
                                ?: stage.lightsRating
                            val cur = _state.value
                            if (
                                cur.activeTopTab == SpatialTopTab.DEBATE &&
                                cur.focusSymbol == run.symbol &&
                                AppColors.isLightsOutWarning(completedRating)
                            ) {
                                _state.update { it.copy(lightsOutDimmingActive = true) }
                            }
                        }
                        delay(1_200L)
                        _state.update { cur ->
                            if (cur.activeDebateRun?.id == run.id && cur.activeDebateRun.status == "COMPLETED") {
                                cur.copy(activeDebateRun = null)
                            } else cur
                        }
                    } else {
                        refreshNearStageCards(purgeFailedRuns = false)
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
                        showBanner("推演中断：${run.errorMessage}")
                    }
                    break
                }
                delay(1_200L)
            }
        }
    }

    fun runMidweekPatrol(userNote: String = "") {
        val pid = _state.value.nearStage?.selectedPredictionId ?: return
        scope.launch {
            _state.update {
                it.copy(
                    busyActionLabel = "正在执行盘中 T+1 纪律快检 & 联网查证...",
                    lightsOutDimmingActive = false,
                )
            }
            val payload = JSONObject().apply {
                put("prediction_id", pid)
                put("user_note", userNote)
            }
            PythonBridge.call(appContext, "run_midweek_check", payload).onSuccess {
                _state.update { it.copy(busyActionLabel = null, expandedCardKey = "PLAYBOOK_T1") }
                loadSettings()
                refreshNearStageCards(predictionId = pid)
                showBanner("周中 T+1 纪律快检已完成")
            }.onFailure { err ->
                _state.update { it.copy(busyActionLabel = null) }
                showBanner("周中快检失败：${err.message}")
            }
        }
    }

    fun runMidweekRevision(userNote: String = "") {
        val pid = _state.value.nearStage?.selectedPredictionId ?: return
        scope.launch {
            _state.update {
                it.copy(
                    busyActionLabel = "正在结合盘中最新异动更新本周推演版本...",
                    lightsOutDimmingActive = false,
                )
            }
            val payload = JSONObject().apply {
                put("prediction_id", pid)
                put("user_note", userNote)
            }
            PythonBridge.call(appContext, "run_midweek_revise", payload).onSuccess { data ->
                val newPredId = data.optJSONObject("prediction")?.optInt("id", pid) ?: pid
                _state.update { it.copy(busyActionLabel = null, expandedCardKey = "VERDICT") }
                loadSettings()
                refreshWatchlist(silent = true)
                refreshNearStageCards(predictionId = newPredId)
                showBanner("已生成本周最新版推演报告")
            }.onFailure { err ->
                _state.update { it.copy(busyActionLabel = null) }
                showBanner("更新推演失败：${err.message}")
            }
        }
    }

    fun runWeekendReview() {
        val pid = _state.value.nearStage?.selectedPredictionId ?: return
        scope.launch {
            _state.update {
                it.copy(
                    busyActionLabel = "正在执行周末开卷复盘与盲点记忆证伪...",
                    lightsOutDimmingActive = false,
                )
            }
            val payload = JSONObject().put("prediction_id", pid)
            PythonBridge.call(appContext, "run_weekend_review", payload).onSuccess {
                _state.update { it.copy(busyActionLabel = null, expandedCardKey = "REVIEW") }
                loadSettings()
                refreshNearStageCards(predictionId = pid)
                showBanner("周末开卷复盘与记忆自净化完成")
            }.onFailure { err ->
                _state.update { it.copy(busyActionLabel = null) }
                showBanner("复盘提示：${err.message}")
            }
        }
    }

    // -------------------- Watchlist Add/Search & T+1 Trade Entry --------------------

    fun setShowAddStockModal(show: Boolean) {
        _state.update { it.copy(showAddStockModal = show, searchCandidates = if (!show) emptyList() else it.searchCandidates) }
    }

    fun searchStocks(query: String) {
        if (query.trim().isEmpty()) {
            _state.update { it.copy(searchCandidates = emptyList()) }
            return
        }
        prewarmPanelsJob?.cancel()
        scope.launch {
            PythonBridge.call(appContext, "search_stocks", JSONObject().put("query", query.trim())).onSuccess { data ->
                val out = withContext(Dispatchers.Default) {
                    val arr = data.optJSONArray("items") ?: JSONArray()
                    val list = ArrayList<StockSearchCandidate>(arr.length())
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        list.add(StockSearchCandidate(o.optString("symbol"), o.optString("name"), o.optString("market")))
                    }
                    list
                }
                _state.update { it.copy(searchCandidates = out) }
            }
        }
    }

    fun addStockToWatchlist(symbol: String, name: String = "") {
        scope.launch {
            val payload = JSONObject().apply {
                put("symbol", symbol)
                put("name", name)
            }
            PythonBridge.call(appContext, "add_watchlist", payload).onSuccess { data ->
                val addedCode = data.optString("symbol", symbol)
                _state.update { cur ->
                    val alreadyOwned = cur.ownerScreenIdForSymbol(addedCode) != null
                    val targetId = cur.marketBoards.firstOrNull { it.boardId == cur.activeMarketScreenId }?.boardId
                        ?: cur.marketBoards.first().boardId
                    val nextBoards = if (!alreadyOwned) {
                        cur.marketBoards.map { b ->
                            if (b.boardId == targetId) b.copy(selectedSymbols = b.selectedSymbols + addedCode) else b
                        }
                    } else {
                        cur.marketBoards
                    }
                    hydrateAllBoardsInstant(
                        cur.copy(
                            showAddStockModal = false,
                            searchCandidates = emptyList(),
                            focusSymbol = addedCode,
                            marketBoards = nextBoards,
                            lightsOutDimmingActive = false,
                        )
                    )
                }
                refreshWatchlist()
                refreshCenterMarketPanels()
                refreshNewsFeed()
                showBanner("已添加自选股 ${data.optString("name")} ($addedCode)")
            }.onFailure { err ->
                showBanner("添加失败：${err.message}")
            }
        }
    }

    fun removeStockFromWatchlist(symbol: String) {
        scope.launch {
            val targetName = _state.value.watchlist.firstOrNull { it.symbol == symbol }?.name ?: symbol
            PythonBridge.call(appContext, "remove_watchlist", JSONObject().put("symbol", symbol)).onSuccess {
                val keysToDrop = panelCache.keys.filter { it.endsWith(":$symbol") || it.startsWith("${symbol}_") }
                keysToDrop.forEach { panelCache.remove(it) }
                _state.update { cur ->
                    val remainingWatchlist = cur.watchlist.filterNot { it.symbol == symbol }
                    var filteredBoards = cur.marketBoards.map { b ->
                        b.copy(selectedSymbols = b.selectedSymbols.filterNot { it == symbol })
                    }
                    if (filteredBoards.all { it.selectedSymbols.isEmpty() } && remainingWatchlist.isNotEmpty()) {
                        val first = filteredBoards.first()
                        filteredBoards = listOf(first.copy(selectedSymbols = listOf(remainingWatchlist.first().symbol))) +
                            filteredBoards.drop(1)
                    }
                    val allRemainingDisplayed = filteredBoards.flatMap { it.selectedSymbols }.distinct()
                    val nextFocus = if (cur.focusSymbol == symbol || (allRemainingDisplayed.isNotEmpty() && cur.focusSymbol !in allRemainingDisplayed)) {
                        allRemainingDisplayed.firstOrNull() ?: remainingWatchlist.firstOrNull()?.symbol.orEmpty()
                    } else {
                        cur.focusSymbol
                    }
                    hydrateAllBoardsInstant(
                        cur.copy(
                            watchlist = remainingWatchlist,
                            marketBoards = filteredBoards,
                            focusSymbol = nextFocus,
                            lightsOutDimmingActive = false,
                        )
                    )
                }
                refreshWatchlist(silent = true)
                refreshCenterMarketPanels(onlyMissingOrStale = true)
                scheduleNewsFeedRefresh(delayMs = 150L)
                refreshNearStageCards()
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
                showBanner("已从自选移除 $targetName ($symbol)")
            }.onFailure { err ->
                showBanner("删去自选失败：${err.message}")
            }
        }
    }

    fun clearWatchlist() {
        prewarmPanelsJob?.cancel()
        marketPanelJob?.cancel()
        weeklyTrendJob?.cancel()
        scope.launch {
            PythonBridge.call(appContext, "clear_watchlist").onSuccess {
                panelCache.clear()
                savedWatchlistScrollPx = 0
                _state.update { cur ->
                    val clearedBoards = cur.marketBoards.map { b ->
                        b.copy(
                            selectedSymbols = emptyList(),
                            marketPanels = emptyList(),
                        )
                    }
                    syncPrimaryMirror(
                        cur.copy(
                            watchlist = emptyList(),
                            watchlistWeeklyTrends = emptyMap(),
                            portfolioSummary = PortfolioSummary(),
                            focusSymbol = "",
                            selectedSymbols = emptyList(),
                            marketBoards = clearedBoards,
                            nearStage = null,
                            expandedCardKey = null,
                            lightsOutDimmingActive = false,
                            loadingMarket = false,
                        )
                    )
                }
                scheduleNewsFeedRefresh(delayMs = 80L)
                showBanner("已清空全部自选股票")
            }.onFailure { err ->
                showBanner("清空自选失败：${err.message}")
            }
        }
    }

    fun openTradeModal(symbol: String?, screenId: String = SCREEN_PRIMARY) {
        _state.update { it.copy(showTradeModalSymbol = symbol, tradeModalScreenId = screenId) }
    }

    fun recordTrade(symbol: String, tradeType: String, shares: Double, price: Double, note: String = "") {
        scope.launch {
            val payload = JSONObject().apply {
                put("symbol", symbol)
                put("trade_type", tradeType)
                put("shares", shares)
                put("price", price)
                put("note", note)
            }
            PythonBridge.call(appContext, "record_trade", payload).onSuccess {
                _state.update { it.copy(showTradeModalSymbol = null) }
                refreshWatchlist()
                refreshNearStageCards()
        if (!_state.value.hasAllWeeklyTrends()) {
            refreshWatchlistWeeklyTrends(forceFresh = false)
        }
                showBanner("已记账：$symbol $tradeType ${shares.toInt()}股 @ $price")
            }.onFailure { err ->
                showBanner("记账校验未通过：${err.message}")
            }
        }
    }

    // -------------------- 45-Source Spatial Widgets & WorldAnchor Persistence --------------------

    fun setShowStageWidgetPicker(show: Boolean) {
        _state.update { it.copy(showStageWidgetPicker = show) }
    }

    fun loadSpatialWidgets(refreshData: Boolean = true) {
        scope.launch {
            PythonBridge.call(appContext, "list_spatial_widgets").onSuccess { data ->
                val arr = data.optJSONArray("items") ?: JSONArray()
                val list = ArrayList<SpatialWidgetInstance>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { list.add(SpatialWidgetInstance.fromJson(it)) }
                }
                _state.update { it.copy(spatialWidgets = list) }
                if (refreshData && list.isNotEmpty()) {
                    refreshWidgetsData(forceFresh = false)
                }
            }
        }
    }

    fun refreshWidgetsData(forceFresh: Boolean = false) {
        scope.launch {
            _state.update { it.copy(loadingWidgets = true) }
            val payload = JSONObject().apply {
                put("focus_symbol", _state.value.focusSymbol)
                put("fresh", forceFresh)
            }
            PythonBridge.call(appContext, "fetch_widgets_batch", payload).onSuccess { data ->
                val arr = data.optJSONArray("items") ?: JSONArray()
                val list = ArrayList<SpatialWidgetInstance>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { list.add(SpatialWidgetInstance.fromJson(it)) }
                }
                _state.update { it.copy(loadingWidgets = false, spatialWidgets = list) }
            }.onFailure {
                _state.update { it.copy(loadingWidgets = false) }
            }
        }
    }

    fun createSpatialWidget(
        sourceKey: String,
        bindMode: String,
        pinnedSymbol: String = "",
        posX: Float? = null,
        posY: Float? = null,
        posZ: Float? = null,
        rotPitch: Float? = null,
        rotYaw: Float? = null,
        rotRoll: Float? = null,
        scale: Float? = null,
        anchorUuid: String = "",
        onCreated: ((SpatialWidgetInstance) -> Unit)? = null,
    ) {
        scope.launch {
            val payload = JSONObject().apply {
                put("source_key", sourceKey)
                put("bind_mode", bindMode)
                if (pinnedSymbol.isNotBlank()) put("pinned_symbol", pinnedSymbol)
                if (anchorUuid.isNotBlank()) put("anchor_uuid", anchorUuid)
                if (posX != null) put("pos_x", posX.toDouble())
                if (posY != null) put("pos_y", posY.toDouble())
                if (posZ != null) put("pos_z", posZ.toDouble())
                if (rotPitch != null) put("rot_pitch", rotPitch.toDouble())
                if (rotYaw != null) put("rot_yaw", rotYaw.toDouble())
                if (rotRoll != null) put("rot_roll", rotRoll.toDouble())
                if (scale != null) put("scale", scale.toDouble())
            }
            PythonBridge.call(appContext, "create_spatial_widget", payload).onSuccess { data ->
                val created = data.optJSONObject("widget")?.let { SpatialWidgetInstance.fromJson(it) }
                _state.update { it.copy(showStageWidgetPicker = false) }
                if (created != null) {
                    onCreated?.invoke(created)
                }
                refreshWidgetsData(forceFresh = false)
            }.onFailure { err ->
                showBanner("创建空间小组件失败：${err.message}")
            }
        }
    }

    fun updateSpatialWidgetPose(
        widgetId: Int,
        anchorUuid: String,
        posX: Float,
        posY: Float,
        posZ: Float,
        rotYaw: Float = 0f,
        rotPitch: Float? = null,
        rotRoll: Float? = null,
    ) {
        // Optimistic in-memory update for smooth spatial dragging, followed by SQLite persistence
        _state.update { cur ->
            cur.copy(
                spatialWidgets = cur.spatialWidgets.map { w ->
                    if (w.id == widgetId) {
                        w.copy(
                            anchorUuid = anchorUuid,
                            posX = posX,
                            posY = posY,
                            posZ = posZ,
                            rotPitch = rotPitch ?: w.rotPitch,
                            rotYaw = rotYaw,
                            rotRoll = rotRoll ?: w.rotRoll,
                        )
                    } else {
                        w
                    }
                }
            )
        }
        scope.launch {
            val payload = JSONObject().apply {
                put("id", widgetId)
                put("anchor_uuid", anchorUuid)
                put("pos_x", posX.toDouble())
                put("pos_y", posY.toDouble())
                put("pos_z", posZ.toDouble())
                put("rot_yaw", rotYaw.toDouble())
                if (rotPitch != null) put("rot_pitch", rotPitch.toDouble())
                if (rotRoll != null) put("rot_roll", rotRoll.toDouble())
            }
            PythonBridge.call(appContext, "update_spatial_widget_pose", payload)
        }
    }

    fun deleteSpatialWidget(widgetId: Int, onRemoveAnchor: ((String) -> Unit)? = null) {
        val existing = _state.value.spatialWidgets.firstOrNull { it.id == widgetId }
        if (existing != null && existing.anchorUuid.isNotBlank()) {
            onRemoveAnchor?.invoke(existing.anchorUuid)
        }
        scope.launch {
            PythonBridge.call(appContext, "delete_spatial_widget", JSONObject().put("id", widgetId)).onSuccess {
                _state.update { cur -> cur.copy(spatialWidgets = cur.spatialWidgets.filterNot { it.id == widgetId }) }
            }
        }
    }

    // -------------------- Cloud Pairing (4-Digit Code) & BYOK Settings --------------------

    fun setShowSettingsModal(show: Boolean) {
        _state.update { it.copy(showSettingsModal = show, settingsVerifyError = null, verifyingSettings = false) }
        if (show) {
            scope.launch { loadSettings() }
        }
    }

    fun clearSettingsVerifyError() {
        _state.update { it.copy(settingsVerifyError = null) }
    }

    private fun reloadWorkspaceAfterAccountSync() {
        panelCache.clear()
        refreshWatchlist(initialBoot = false, silent = false)
    }

    fun exchangeXrPairCode(code4: String, baseUrl: String) {
        scope.launch {
            _state.update { it.copy(busyActionLabel = "正在验证 4 位头显配对码...") }
            val payload = JSONObject().apply {
                put("code", code4.trim())
                put("cloud_base_url", baseUrl.trim())
            }
            PythonBridge.call(appContext, "xr_pair_exchange", payload).onSuccess { data ->
                _state.update { it.copy(busyActionLabel = null) }
                loadSettings()
                reloadWorkspaceAfterAccountSync()
                val user = data.optJSONObject("user")
                val syncObj = data.optJSONObject("portfolio_sync")
                val syncAct = syncObj?.optString("sync_action").orEmpty()
                val wlCnt = syncObj?.optInt("watchlist_count", 0) ?: 0
                val predCnt = syncObj?.optInt("prediction_count", 0) ?: 0
                val predTxt = if (predCnt > 0) "及 $predCnt 份推演报告" else ""
                val syncSuffix = when (syncAct) {
                    "pulled_from_cloud" -> "，已同步账户自选（$wlCnt 只标的）、持仓$predTxt"
                    "bound_local_to_cloud" -> "，已绑定当前自选（$wlCnt 只标的）、持仓$predTxt"
                    else -> "，自选、持仓与推演记录已开启跨端同步"
                }
                showBanner("已绑定云算力账号 ${user?.optString("email")}（余额 ${user?.optInt("balance_credits", 0)} 点）$syncSuffix")
            }.onFailure { err ->
                _state.update { it.copy(busyActionLabel = null) }
                showBanner("配对失败：${err.message}")
            }
        }
    }

    fun registerOrLoginCloudAccount(
        isRegister: Boolean,
        email: String,
        password: String,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            val action = if (isRegister) "cloud_register" else "cloud_login"
            val payload = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
                put("cloud_base_url", _state.value.cloudAccount.baseUrl)
            }
            PythonBridge.call(appContext, action, payload).onSuccess { data ->
                loadSettings()
                reloadWorkspaceAfterAccountSync()
                val user = data.optJSONObject("user")
                val bal = user?.optInt("balance_credits", 0) ?: 0
                val syncObj = data.optJSONObject("portfolio_sync")
                val syncAct = syncObj?.optString("sync_action").orEmpty()
                val wlCnt = syncObj?.optInt("watchlist_count", 0) ?: 0
                val predCnt = syncObj?.optInt("prediction_count", 0) ?: 0
                val predTxt = if (predCnt > 0) "及 $predCnt 份推演报告" else ""
                val msg = when (syncAct) {
                    "pulled_from_cloud" -> "已登录 ${user?.optString("email")}，已同步账户自选（$wlCnt 只标的）、持仓$predTxt"
                    "bound_local_to_cloud" ->
                        if (isRegister) "注册成功！当前自选（$wlCnt 只标的）、持仓${predTxt}已绑定至账户"
                        else "已登录 ${user?.optString("email")}，已绑定当前自选（$wlCnt 只标的）、持仓$predTxt"
                    else ->
                        if (isRegister) "注册成功！已登录 ${user?.optString("email")}（自选、持仓与推演已开启账户同步）"
                        else "已登录 ${user?.optString("email")}（余额 $bal 点，自选、持仓与推演已开启账户同步）"
                }
                showBanner(msg)
                onResult?.invoke(true, null)
            }.onFailure { err ->
                onResult?.invoke(false, err.message ?: "请求失败，请检查网络连接")
            }
        }
    }

    fun refreshCloudAccount() {
        scope.launch {
            PythonBridge.call(appContext, "cloud_refresh_me").onSuccess { data ->
                loadSettings()
                if (data.optBoolean("portfolio_synced", false)) {
                    reloadWorkspaceAfterAccountSync()
                }
                if (data.optBoolean("logged_in", false)) {
                    val bal = data.optJSONObject("user")?.optInt("balance_credits", 0) ?: 0
                    val synced = data.optBoolean("portfolio_synced", false)
                    showBanner(if (synced) "账户额度（$bal 点）、自选持仓与推演记录已同步刷新" else "内测额度已刷新：$bal 点")
                }
            }.onFailure { err ->
                showBanner("刷新失败：${err.message}")
            }
        }
    }

    fun toggleCloudComputeMode() {
        scope.launch {
            val cloud = _state.value.cloudAccount
            if (!cloud.loggedIn) {
                showBanner("请先注册或登录内测账号")
                return@launch
            }
            val nextMode = if (cloud.computeMode == "cloud") "byok" else "cloud"
            if (nextMode == "cloud" && cloud.balanceCredits <= 0) {
                showBanner("已登记内测，未来一周请留意邮件邀请获取额度后再启用")
                return@launch
            }
            val values = JSONObject().put("compute_mode", nextMode)
            PythonBridge.call(appContext, "update_settings", JSONObject().put("values", values)).onSuccess {
                loadSettings()
                showBanner(if (nextMode == "cloud") "已切换为内测 Token 模式" else "已切回自备 API Key 模式")
            }.onFailure { err ->
                showBanner("切换失败：${err.message}")
            }
        }
    }

    fun logoutCloud(keepLocalData: Boolean = false) {
        scope.launch {
            val payload = JSONObject().put("keep_local_data", keepLocalData)
            PythonBridge.call(appContext, "cloud_logout", payload).onSuccess {
                loadSettings()
                reloadWorkspaceAfterAccountSync()
                showBanner(
                    if (keepLocalData) "已退出账号（头显本地已保留自选、持仓与推演副本）"
                    else "已退出账号并清理个人数据，恢复默认展示自选与推演",
                )
            }
        }
    }

    private fun formatVerifyResultsError(results: JSONObject): String {
        val lines = ArrayList<String>(4)
        listOf(
            "主推理模型" to results.optJSONObject("gemini"),
            "压力测试模型" to results.optJSONObject("stress_tester"),
            "辅助清洗模型" to results.optJSONObject("deepseek"),
            "原生联网检索" to results.optJSONObject("bocha"),
        ).forEach { (fallbackLabel, obj) ->
            if (obj != null && !obj.optBoolean("ok", false)) {
                val lbl = obj.optString("label", fallbackLabel).ifBlank { fallbackLabel }
                val msg = obj.optString("message", "连接验证失败")
                lines.add("• $lbl：$msg")
            }
        }
        return if (lines.isNotEmpty()) lines.joinToString("\n") else "连接验证失败，请检查 API Key 与网关配置"
    }

    fun verifyAndSaveProviderSettings(
        spec: LlmProviderSpec,
        apiKey: String,
        unifiedModel: String,
        baseUrl: String,
        proxy: String = "",
        enableSearch: Boolean = true,
        onSaved: (() -> Unit)? = null,
    ) {
        scope.launch {
            _state.update { it.copy(verifyingSettings = true, settingsVerifyError = null) }
            val mClean = unifiedModel.trim().ifEmpty { spec.unifiedModels().firstOrNull()?.id ?: "" }
            val baseClean = baseUrl.replace(Regex("\\s"), "").ifEmpty { spec.defaultBaseUrl }
            val keyClean = apiKey.replace(Regex("\\s"), "")
            val proxyClean = proxy.replace(Regex("\\s"), "").let { p ->
                if (p.isNotEmpty() && !p.contains("://")) "http://$p" else p
            }

            val curCloud = _state.value.cloudAccount
            val curActivePid = curCloud.resolvedProvider
            val curPrimarySpec = curCloud.providers.firstOrNull { it.id == curActivePid }
            val hasActivePrimaryConfigured = curPrimarySpec != null && curCloud.isProviderConfigured(curPrimarySpec)
            val shouldActivateAsPrimary = !hasActivePrimaryConfigured || curActivePid == spec.id

            val values = JSONObject().apply {
                put(spec.reasoningModelField, mClean)
                put(spec.fastModelField, mClean)
                put(spec.baseUrlField, baseClean)
                put(spec.proxyField, proxyClean)
                put(spec.enableSearchField, if (enableSearch) "true" else "false")
                if (keyClean.isNotEmpty()) {
                    put(spec.apiKeyField, keyClean)
                }
                if (shouldActivateAsPrimary) {
                    put("compute_mode", "byok")
                    put("reasoning_provider", spec.id)
                    put("cleaning_provider", spec.id)
                    put("search_provider", if (enableSearch) spec.searchProviderId else "disabled")
                }
                if (spec.id == "gemini") {
                    put("cleaning_gemini_api_key", "")
                    put("search_gemini_api_key", "")
                    put("cleaning_gemini_model", mClean)
                    put("search_gemini_model", mClean)
                } else if (spec.id == "deepseek") {
                    put("deepseek_model", mClean)
                }
            }
            val req = JSONObject()
                .put("values", values)
                .put("verify", true)
                .put("verify_provider_id", spec.id)

            PythonBridge.call(appContext, "verify_and_save_settings", req).onSuccess { data ->
                val ok = data.optBoolean("ok", false) && data.optBoolean("saved", false)
                if (ok) {
                    loadSettings()
                    _state.update { it.copy(verifyingSettings = false, settingsVerifyError = null) }
                    onSaved?.invoke()
                    showBanner(
                        if (shouldActivateAsPrimary) "${spec.name} ($mClean) 已保存"
                        else "${spec.name} API 已保存（可在右上角「⋯ → 模型选择」切换）",
                    )
                } else {
                    val errSummary = formatVerifyResultsError(data.optJSONObject("results") ?: JSONObject())
                    _state.update { it.copy(verifyingSettings = false, settingsVerifyError = errSummary) }
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        verifyingSettings = false,
                        settingsVerifyError = "验证请求异常：${err.message ?: "请检查网络连接"}",
                    )
                }
            }
        }
    }

    fun verifyAndSaveRoleRouting(
        primaryProviderId: String,
        stressProviderId: String,
        onSaved: (() -> Unit)? = null,
    ) {
        scope.launch {
            val cloud = _state.value.cloudAccount
            val pSpec = cloud.findProvider(primaryProviderId)
            val sSpec = cloud.findProvider(stressProviderId.ifBlank { pSpec.id })
            _state.update { it.copy(verifyingSettings = true, settingsVerifyError = null) }
            val values = JSONObject().apply {
                put("compute_mode", "byok")
                put("reasoning_provider", pSpec.id)
                put("cleaning_provider", pSpec.id)
                put("search_provider", pSpec.searchProviderId.ifBlank { "native_search" })
                put("stress_tester_provider", if (sSpec.id == pSpec.id) "same" else sSpec.id)
            }
            val req = JSONObject()
                .put("values", values)
                .put("verify", true)

            PythonBridge.call(appContext, "verify_and_save_settings", req).onSuccess { data ->
                val ok = data.optBoolean("ok", false) && data.optBoolean("saved", false)
                if (ok) {
                    loadSettings()
                    _state.update { it.copy(verifyingSettings = false, settingsVerifyError = null) }
                    onSaved?.invoke()
                    showBanner(
                        if (sSpec.id != pSpec.id) "已启用异构交叉压测：主推理 ${pSpec.name} × 压测 ${sSpec.name}"
                        else "已切换至 ${pSpec.name} 全流程推演",
                    )
                } else {
                    val errSummary = formatVerifyResultsError(data.optJSONObject("results") ?: JSONObject())
                    _state.update { it.copy(verifyingSettings = false, settingsVerifyError = errSummary) }
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        verifyingSettings = false,
                        settingsVerifyError = "验证请求异常：${err.message ?: "请检查网络连接"}",
                    )
                }
            }
        }
    }

    fun saveTradingFees(
        commissionRate: String,
        minCommission: String,
        stampDutyRate: String,
        transferFeeRate: String,
        onSaved: (() -> Unit)? = null,
    ) {
        scope.launch {
            val values = JSONObject().apply {
                put("default_commission_rate", commissionRate.trim().ifEmpty { "0.00025" })
                put("min_commission", minCommission.trim().ifEmpty { "5.0" })
                put("stamp_duty_rate", stampDutyRate.trim().ifEmpty { "0.0005" })
                put("transfer_fee_rate", transferFeeRate.trim().ifEmpty { "0.00001" })
            }
            PythonBridge.call(appContext, "update_settings", JSONObject().put("values", values)).onSuccess {
                loadSettings()
                onSaved?.invoke()
                showBanner("交易费率设置已保存")
            }.onFailure { err ->
                showBanner("保存费率失败：${err.message}")
            }
        }
    }
}
