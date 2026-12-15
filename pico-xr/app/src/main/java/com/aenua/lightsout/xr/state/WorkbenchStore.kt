package com.aenua.lightsout.xr.state

import android.content.Context
import com.aenua.lightsout.xr.*
import com.aenua.lightsout.xr.bridge.PythonBridge
import com.aenua.lightsout.xr.model.*
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.SpatialTopTab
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

    // Watchlist & Multi-Stock Selection (#1 歌尔股份 002241, #2 视涯科技 688781)
    val watchlist: List<WatchlistItem> = emptyList(),
    val portfolioSummary: PortfolioSummary = PortfolioSummary(),
    val focusSymbol: String = "002241",
    val selectedSymbols: List<String> = listOf("002241"),
    val centerPageIndex: Int = 0,
    val chartPeriod: String = "intraday", // "intraday" | "day" | "week" | "month"
    val chartAdjust: String = "qfq",      // "qfq" | "hfq" | "none"
    val maVisible: Map<String, Boolean> = mapOf(
        "ma5" to true,
        "ma10" to true,
        "ma20" to true,
        "ma60" to true,
    ),

    // Center Window Hydrated Panels (1, 2, or 4 visible) & Top Bar Benchmark Indices
    val marketPanels: List<StockMarketPanel> = emptyList(),
    val benchmarks: List<BenchmarkIndexSnap> = emptyList(),
    val indicesExpanded: Boolean = false,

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
    val showAddStockModal: Boolean = false,
    val searchCandidates: List<StockSearchCandidate> = emptyList(),
    val showTradeModalSymbol: String? = null,
)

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
    private var widgetRefreshJob: Job? = null
    private var quoteTickerJob: Job? = null
    private var initialSideWindowsDispatched: Boolean = false
    private var debateStageOpen: Boolean = false

    fun consumeInitialSideWindowsAutoOpen(): Boolean {
        if (initialSideWindowsDispatched) return false
        initialSideWindowsDispatched = true
        return true
    }

    fun initialize(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        scope.launch {
            PythonBridge.call(appContext, "init_runtime")
            loadSettings()
            loadWidgetCatalog()
            refreshWatchlist(initialBoot = true)
            loadSpatialWidgets(refreshData = false)
            startBackgroundQuoteTicker()
        }
    }

    private fun startBackgroundQuoteTicker() {
        quoteTickerJob?.cancel()
        quoteTickerJob = scope.launch {
            while (isActive) {
                delay(20_000L)
                if (_state.value.initialized && _state.value.busyActionLabel == null) {
                    refreshWatchlist(initialBoot = false, silent = true)
                }
            }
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
     * Top Tab 1 (`自选`): Close the bottom `DebateWorkbenchWindow`, any open report/widget-catalog popups,
     * and the `推演` Stage; the 3 cockpit windows stay open untouched and any lights-out dimming is restored.
     */
    fun switchToWatchlistTab(navigator: SpatialNavigator) {
        widgetRefreshJob?.cancel()
        debateStageOpen = false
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
        runCatching { navigator.closeWindowContainer(CONTAINER_WIDGET_CATALOG, TAG_WIDGET_CATALOG) }
        runCatching { navigator.closeWindowContainer(CONTAINER_DEBATE_WORKBENCH, TAG_DEBATE_WORKBENCH) }
        scope.launch {
            runCatching { navigator.closeStage() }
        }
    }

    /**
     * Top Tab 2 (`推演`):
     * - Opens `DebateWorkbenchWindow` right below `CenterMarketWindow` (`Placement.bottom`) so the playing cards
     *   coexist cleanly with all 3 cockpit windows with ZERO occlusion (PICO OS 6 always renders WindowContainers
     *   in front of Stage).
     * - Simultaneously opens `STAGE_IMMERSIVE_DEBATE` (`StageStyle.Mixed`, `Brightness.Automatic`) for 45-source
     *   room-anchored 3D spatial widgets and on-demand smooth `关灯预警` room dimming behind the windows.
     */
    fun switchToDebateImmersiveTab(navigator: SpatialNavigator, autoStartDebate: Boolean = false) {
        _state.update {
            it.copy(
                activeTopTab = SpatialTopTab.DEBATE,
                workbenchOpen = true,
                mixedStageActive = true,
                widgetDrawerVisible = false,
                expandedCardKey = null,
                showWidgetCatalogWindow = false,
                lightsOutDimmingActive = false,
            )
        }
        refreshNearStageCards()
        loadSpatialWidgets(refreshData = true)
        startWidgetAutoRefresh()
        // Cards live directly inside CenterMarketWindow's immovable near-field foreground Augment
        // so they ALWAYS render in front of all 3 windows with zero bottom close bar!
        if (debateStageOpen) {
            if (autoStartDebate) {
                startWeeklyDebate()
            }
            return
        }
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
            } else {
                debateStageOpen = false
                widgetRefreshJob?.cancel()
                _state.update { it.copy(mixedStageActive = false) }
            }
            if (autoStartDebate) {
                startWeeklyDebate()
            }
        }
    }

    /**
     * Safety net when the user exits the `推演` Stage via PICO system Home / Back gesture.
     */
    fun onStageDisposedExternally(disposedTab: SpatialTopTab, navigator: SpatialNavigator) {
        debateStageOpen = false
        if (_state.value.activeTopTab == disposedTab) {
            widgetRefreshJob?.cancel()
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
            runCatching { navigator.closeWindowContainer(CONTAINER_WIDGET_CATALOG, TAG_WIDGET_CATALOG) }
            runCatching { navigator.closeWindowContainer(CONTAINER_DEBATE_WORKBENCH, TAG_DEBATE_WORKBENCH) }
        }
    }

    /**
     * Called when the primary `CenterMarketWindow` is closed/destroyed so all companion windows
     * and the `推演` Stage close synchronously with zero orphan windows.
     */
    fun closeAllCompanionContainersOnMainExit(
        navigator: SpatialNavigator,
        companionWindowIds: List<String>,
    ) {
        companionWindowIds.forEach { wid ->
            runCatching { navigator.closeWindowContainer(wid) }
        }
        widgetRefreshJob?.cancel()
        initialSideWindowsDispatched = false
        debateStageOpen = false
        _state.update {
            it.copy(
                activeTopTab = SpatialTopTab.WATCHLIST,
                multiWindowExpanded = true,
                workbenchOpen = false,
                expandedCardKey = null,
                showWidgetCatalogWindow = false,
                showStageWidgetPicker = false,
                mixedStageActive = false,
                widgetDrawerVisible = false,
                lightsOutDimmingActive = false,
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
                        cleaningModel = s.optString("cleaning_gemini_model", "gemini-4-neon"),
                        geminiProxy = s.optString("gemini_proxy", ""),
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
            val payload = JSONObject().put("refresh_quotes", true)
            PythonBridge.call(appContext, "list_watchlist", payload).onSuccess { data ->
                val arr = data.optJSONArray("items") ?: JSONArray()
                val items = ArrayList<WatchlistItem>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { items.add(WatchlistItem.fromJson(it)) }
                }
                val summary = PortfolioSummary.fromJson(data.optJSONObject("summary"))
                val cur = _state.value
                val prevQuotes = cur.watchlist.mapNotNull { wl -> wl.quote?.let { q -> wl.symbol to q } }.toMap()
                val panelQuotes = cur.marketPanels.mapNotNull { p -> p.quote?.let { q -> p.symbol to q } }.toMap()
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
                val keptSelected = if (initialBoot) emptyList() else cur.selectedSymbols.filter { it in validCodes }
                val nextSelected = when {
                    initialBoot && nextFocus.isNotEmpty() -> listOf(nextFocus)
                    !initialBoot -> keptSelected
                    else -> emptyList()
                }
                _state.update {
                    it.copy(
                        initialized = true,
                        watchlist = mergedItems,
                        portfolioSummary = if (mergedItems.any { m -> m.quote != null } && summary.totalMarketValue == 0.0 && cur.portfolioSummary.totalMarketValue > 0.0) cur.portfolioSummary else summary,
                        focusSymbol = nextFocus,
                        selectedSymbols = nextSelected,
                    )
                }
                if (initialBoot || !silent) {
                    refreshCenterMarketPanels()
                    refreshNewsFeed()
                    refreshNearStageCards()
                }
            }.onFailure { err ->
                if (!silent) showBanner("自选行情刷新失败：${err.message}")
            }
        }
    }

    /**
     * Left Window row click: switch primary active focus stock (drives News, Near-Ground 5 Cards,
     * and FOLLOW_FOCUS spatial widgets). If not currently on Center screen, brings it onto Center.
     */
    fun selectFocusStock(symbol: String) {
        val cur = _state.value
        val nextSelected = if (symbol in cur.selectedSymbols) {
            cur.selectedSymbols
        } else if (cur.selectedSymbols.size <= 1) {
            listOf(symbol)
        } else {
            cur.selectedSymbols + symbol
        }
        val targetPage = nextSelected.indexOf(symbol).coerceAtLeast(0) / 4
        val changedSet = nextSelected != cur.selectedSymbols
        _state.update {
            it.copy(
                focusSymbol = symbol,
                selectedSymbols = nextSelected,
                centerPageIndex = targetPage,
                expandedCardKey = null,
                lightsOutDimmingActive = false,
            )
        }
        if (changedSet) {
            refreshCenterMarketPanels()
        }
        refreshNewsFeed()
        refreshNearStageCards()
        if (_state.value.mixedStageActive && _state.value.spatialWidgets.any { it.bindMode == "FOLLOW_FOCUS" }) {
            refreshWidgetsData(forceFresh = false)
        }
    }

    /**
     * Left Window `+` / `-` toggle: add or remove stock from Center display (allowed down to 0 empty canvas).
     */
    fun toggleMultiSelectStock(symbol: String) {
        val cur = _state.value
        val nextSelected = if (symbol in cur.selectedSymbols) {
            cur.selectedSymbols - symbol
        } else {
            cur.selectedSymbols + symbol
        }
        val nextFocus = when {
            cur.focusSymbol in nextSelected -> cur.focusSymbol
            nextSelected.isNotEmpty() -> nextSelected.first()
            else -> cur.focusSymbol
        }
        val maxPage = ((nextSelected.size - 1).coerceAtLeast(0)) / 4
        _state.update {
            it.copy(
                selectedSymbols = nextSelected,
                focusSymbol = nextFocus,
                centerPageIndex = it.centerPageIndex.coerceIn(0, maxPage),
                marketPanels = if (nextSelected.isEmpty()) emptyList() else it.marketPanels.filter { p -> p.symbol in nextSelected },
                lightsOutDimmingActive = if (nextFocus != cur.focusSymbol) false else it.lightsOutDimmingActive,
            )
        }
        refreshCenterMarketPanels()
        refreshNewsFeed()
        if (nextFocus != cur.focusSymbol) {
            refreshNearStageCards()
        }
    }

    fun setCenterPage(page: Int) {
        val maxPage = ((_state.value.selectedSymbols.size - 1).coerceAtLeast(0)) / 4
        _state.update { it.copy(centerPageIndex = page.coerceIn(0, maxPage)) }
        refreshCenterMarketPanels()
    }

    fun toggleIndicesExpanded() {
        _state.update { it.copy(indicesExpanded = !it.indicesExpanded) }
    }

    fun setChartPeriod(period: String) {
        if (_state.value.chartPeriod == period) return
        _state.update { it.copy(chartPeriod = period) }
        refreshCenterMarketPanels()
    }

    fun setChartAdjust(adjust: String) {
        if (_state.value.chartAdjust == adjust) return
        _state.update { it.copy(chartAdjust = adjust) }
        refreshCenterMarketPanels()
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

    fun refreshCenterMarketPanels(forceFresh: Boolean = false) {
        val cur = _state.value
        val pageSlice = cur.selectedSymbols.take(12)
        if (pageSlice.isEmpty()) {
            _state.update { it.copy(marketPanels = emptyList()) }
            return
        }
        scope.launch {
            _state.update { it.copy(loadingMarket = true) }
            val payload = JSONObject().apply {
                put("symbols", JSONArray(pageSlice))
                put("period", cur.chartPeriod)
                put("adjust", cur.chartAdjust)
                put("fresh", forceFresh)
            }
            PythonBridge.call(appContext, "get_multi_stock_panels", payload).onSuccess { data ->
                val arr = data.optJSONArray("panels") ?: JSONArray()
                val panels = ArrayList<StockMarketPanel>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { panels.add(StockMarketPanel.fromJson(it)) }
                }
                val bArr = data.optJSONArray("benchmarks")
                val benches = ArrayList<BenchmarkIndexSnap>()
                if (bArr != null) {
                    for (i in 0 until bArr.length()) {
                        bArr.optJSONObject(i)?.let { benches.add(BenchmarkIndexSnap.fromJson(it)) }
                    }
                }
                _state.update { curState ->
                    val quoteBySym = panels.mapNotNull { p -> p.quote?.let { q -> p.symbol to q } }.toMap()
                    val syncedWatchlist = if (quoteBySym.isEmpty()) {
                        curState.watchlist
                    } else {
                        curState.watchlist.map { wl ->
                            val freshQ = quoteBySym[wl.symbol]
                            if (freshQ != null) wl.copy(quote = freshQ) else wl
                        }
                    }
                    curState.copy(
                        loadingMarket = false,
                        marketPanels = panels,
                        watchlist = syncedWatchlist,
                        benchmarks = if (benches.isNotEmpty()) benches else curState.benchmarks,
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(loadingMarket = false) }
                showBanner("K线面板加载失败：${err.message}")
            }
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
        val cur = _state.value
        // Automatically show multi-stock news whenever multiple stocks are selected; no manual toggle needed.
        val targetSyms = when {
            cur.selectedSymbols.size > 1 -> cur.selectedSymbols.take(4)
            cur.selectedSymbols.size == 1 -> listOf(cur.selectedSymbols.first())
            cur.focusSymbol.isNotBlank() -> listOf(cur.focusSymbol)
            else -> emptyList()
        }
        if (targetSyms.isEmpty()) return
        scope.launch {
            _state.update { it.copy(loadingNews = true) }
            val payload = JSONObject().apply {
                put("symbols", JSONArray(targetSyms))
                put("include_telegraph", true)
            }
            PythonBridge.call(appContext, "get_stock_news_feed", payload).onSuccess { data ->
                _state.update { it.copy(loadingNews = false, newsFeed = NewsFeedState.fromJson(data)) }
            }.onFailure {
                _state.update { it.copy(loadingNews = false) }
            }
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
        refreshNearStageCards(predictionId = predictionId)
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

    fun selectPredictionVersion(predictionId: Int) {
        refreshNearStageCards(predictionId = predictionId)
    }

    fun refreshNearStageCards(
        predictionId: Int? = null,
        onLoaded: ((NearStageState) -> Unit)? = null,
    ) {
        val sym = _state.value.focusSymbol
        if (sym.isBlank()) return
        scope.launch {
            _state.update { it.copy(loadingStage = true) }
            val payload = JSONObject().apply {
                put("symbol", sym)
                if (predictionId != null) put("prediction_id", predictionId)
            }
            PythonBridge.call(appContext, "get_near_stage_cards", payload).onSuccess { data ->
                val stage = NearStageState.fromJson(data)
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
                        refreshNearStageCards(predictionId = run.predictionId) { stage ->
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
                        refreshNearStageCards()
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
        scope.launch {
            PythonBridge.call(appContext, "search_stocks", JSONObject().put("query", query.trim())).onSuccess { data ->
                val arr = data.optJSONArray("items") ?: JSONArray()
                val out = ArrayList<StockSearchCandidate>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(StockSearchCandidate(o.optString("symbol"), o.optString("name"), o.optString("market")))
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
                    val nextSelected = if (cur.selectedSymbols.size <= 1) listOf(addedCode)
                    else if (addedCode in cur.selectedSymbols) cur.selectedSymbols
                    else cur.selectedSymbols + addedCode
                    cur.copy(
                        showAddStockModal = false,
                        searchCandidates = emptyList(),
                        focusSymbol = addedCode,
                        selectedSymbols = nextSelected,
                        lightsOutDimmingActive = false,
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
                _state.update { cur ->
                    val remainingWatchlist = cur.watchlist.filterNot { it.symbol == symbol }
                    val remainingSelected = cur.selectedSymbols.filterNot { it == symbol }.ifEmpty {
                        remainingWatchlist.firstOrNull()?.let { listOf(it.symbol) } ?: emptyList()
                    }
                    val nextFocus = if (cur.focusSymbol == symbol || cur.focusSymbol !in remainingSelected) {
                        remainingSelected.firstOrNull().orEmpty()
                    } else {
                        cur.focusSymbol
                    }
                    cur.copy(
                        watchlist = remainingWatchlist,
                        selectedSymbols = remainingSelected,
                        focusSymbol = nextFocus,
                        marketPanels = cur.marketPanels.filterNot { it.symbol == symbol },
                        lightsOutDimmingActive = false,
                    )
                }
                refreshWatchlist(silent = true)
                refreshCenterMarketPanels()
                refreshNewsFeed()
                refreshNearStageCards()
                showBanner("已从自选移除 $targetName ($symbol)")
            }.onFailure { err ->
                showBanner("删去自选失败：${err.message}")
            }
        }
    }

    fun openTradeModal(symbol: String?) {
        _state.update { it.copy(showTradeModalSymbol = symbol) }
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
        rotYaw: Float? = null,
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
                if (rotYaw != null) put("rot_yaw", rotYaw.toDouble())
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
    ) {
        // Optimistic in-memory update for smooth spatial dragging, followed by SQLite persistence
        _state.update { cur ->
            cur.copy(
                spatialWidgets = cur.spatialWidgets.map { w ->
                    if (w.id == widgetId) w.copy(anchorUuid = anchorUuid, posX = posX, posY = posY, posZ = posZ, rotYaw = rotYaw) else w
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
        _state.update { it.copy(showSettingsModal = show) }
        if (show) {
            scope.launch { loadSettings() }
        }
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
                val user = data.optJSONObject("user")
                showBanner("已绑定云算力账号 ${user?.optString("email")}（余额 ${user?.optInt("balance_credits", 0)} 点）")
            }.onFailure { err ->
                _state.update { it.copy(busyActionLabel = null) }
                showBanner("配对失败：${err.message}")
            }
        }
    }

    fun logoutCloud() {
        scope.launch {
            PythonBridge.call(appContext, "cloud_logout").onSuccess {
                loadSettings()
                showBanner("已退出云算力账号，切回本地 BYOK 模式")
            }
        }
    }

    fun saveByokSettings(apiKey: String, geminiModel: String, cleaningModel: String, proxy: String, computeMode: String) {
        scope.launch {
            val values = JSONObject().apply {
                put("compute_mode", computeMode)
                put("gemini_model", geminiModel)
                put("cleaning_gemini_model", cleaningModel)
                put("gemini_proxy", proxy)
                if (apiKey.isNotBlank()) {
                    put("gemini_api_key", apiKey.trim())
                    put("cleaning_gemini_api_key", apiKey.trim())
                    put("search_gemini_api_key", apiKey.trim())
                }
            }
            PythonBridge.call(appContext, "update_settings", JSONObject().put("values", values)).onSuccess {
                loadSettings()
                _state.update { it.copy(showSettingsModal = false) }
                showBanner("推理引擎设置已保存")
            }.onFailure { err ->
                showBanner("保存失败：${err.message}")
            }
        }
    }
}
