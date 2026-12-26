package com.aenua.lightsout.xr.ui.windows

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.aenua.lightsout.xr.model.StockSearchCandidate
import com.aenua.lightsout.xr.model.WatchlistItem
import com.aenua.lightsout.xr.state.WorkbenchStore
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.*
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
private data class LeftWatchlistUiSlice(
    val watchlist: List<WatchlistItem>,
    val portfolioSummary: com.aenua.lightsout.xr.model.PortfolioSummary,
    val searchCandidates: List<StockSearchCandidate>,
    val symbolColorSlots: Map<String, Int>,
)

private fun buildLeftWatchlistSlice(st: com.aenua.lightsout.xr.state.WorkbenchUiState): LeftWatchlistUiSlice {
    val slotMap = HashMap<String, Int>(16)
    for (b in st.marketBoards) {
        for (sym in b.selectedSymbols) {
            if (!slotMap.containsKey(sym)) slotMap[sym] = b.colorSlot
        }
    }
    return LeftWatchlistUiSlice(
        watchlist = st.watchlist,
        portfolioSummary = st.portfolioSummary,
        searchCandidates = st.searchCandidates,
        symbolColorSlots = slotMap,
    )
}

private class RowGlideTracker(var prevExpectedTop: Float = Float.NaN)

private fun fmtNum(v: Double?, signed: Boolean = false, suffix: String = ""): String {
    if (v == null) return "--"
    val s = if (signed) String.format(Locale.US, "%+.2f", v) else String.format(Locale.US, "%.2f", v)
    return "$s$suffix"
}

private fun fmtWatchlistPrice(v: Double?): String {
    if (v == null) return "--"
    val hasThirdDecimal = abs((v * 1000.0).roundToInt()) % 10 != 0
    return String.format(Locale.US, if (hasThirdDecimal) "%.3f" else "%.2f", v)
}

/**
 * Left Planar WindowContainer (`LeftWatchlistWindow`):
 * - Clean `#242426` Apple Stocks sidebar rail matched to PICO OS 6 `32.dp` window corner radius
 * - Native PICO SpatialUI `SearchField` invoking PICO system IME directly (supports code / stock name / pinyin)
 * - Prominent leading `＋` / `－` multi-screen toggle at the front of each stock card
 * - Long-press vertical drag-to-reorder preserved on watchlist cards
 */
@Composable
fun LeftWatchlistScreen() {
    val sliceFlow = remember {
        WorkbenchStore.state
            .map { buildLeftWatchlistSlice(it) }
            .distinctUntilChanged()
    }
    val state by sliceFlow.collectAsState(initial = buildLeftWatchlistSlice(WorkbenchStore.state.value))
    val focusManager = LocalFocusManager.current
    val densityVal = LocalDensity.current.density
    var searchQuery by remember { mutableStateOf("") }
    var showMoreMenu by remember { mutableStateOf(false) }
    var confirmClearArmed by remember { mutableStateOf(false) }
    val existingSymbols = remember(state.watchlist) { state.watchlist.map { it.symbol }.toSet() }

    // Shared long-press drag-to-reorder & drag-to-delete state hoisted to full window shell
    // so the floating dragged card NEVER clips at list edges and NEVER flashes during slot swaps!
    var rootTopInWindow by remember { mutableFloatStateOf(0f) }
    var listTopInWindow by remember { mutableFloatStateOf(0f) }
    var deleteZoneTopInWindow by remember { mutableFloatStateOf(0f) }
    var viewportHeightPx by remember { mutableFloatStateOf(0f) }
    var draggingSymbol by remember { mutableStateOf<String?>(null) }
    var dragOrder by remember { mutableStateOf<List<WatchlistItem>>(emptyList()) }
    var dragViewportY by remember { mutableFloatStateOf(0f) }
    var dragGrabOffsetInCard by remember { mutableFloatStateOf(0f) }
    val itemTops = remember { mutableStateMapOf<String, Float>() }
    val itemHeights = remember { mutableStateMapOf<String, Float>() }
    val currentWatchlist by rememberUpdatedState(state.watchlist)
    val scrollState = rememberScrollState(initial = WorkbenchStore.savedWatchlistScrollPx)
    SideEffect {
        WorkbenchStore.savedWatchlistScrollPx = scrollState.value
    }

    val padTopPx = 4f * densityVal
    val gapPx = 10f * densityVal
    val defaultCardHPx = 66f * densityVal

    val draggedItem = remember(draggingSymbol, dragOrder, state.watchlist) {
        val sym = draggingSymbol ?: return@remember null
        dragOrder.firstOrNull { it.symbol == sym } ?: state.watchlist.firstOrNull { it.symbol == sym }
    }
    val draggedCardHeightPx = remember(draggingSymbol, itemHeights.size, densityVal) {
        val sym = draggingSymbol
        if (sym != null) (itemHeights[sym] ?: defaultCardHPx).coerceAtLeast(24f) else defaultCardHPx
    }
    val deleteTriggerViewportY = if (deleteZoneTopInWindow > listTopInWindow + 40f) {
        (deleteZoneTopInWindow - listTopInWindow) - 6f * densityVal
    } else {
        viewportHeightPx + 16f * densityVal
    }
    val ghostTopInViewport = dragViewportY - dragGrabOffsetInCard
    val ghostBottomInViewport = ghostTopInViewport + draggedCardHeightPx
    val isOverDeleteZone = draggingSymbol != null && viewportHeightPx > 60f && (
        dragViewportY >= deleteTriggerViewportY ||
            ghostBottomInViewport >= deleteTriggerViewportY + 26f * densityVal
        )
    val latestOverDeleteZone by rememberUpdatedState(isOverDeleteZone)

    fun slotTopAtIndex(list: List<WatchlistItem>, targetIdx: Int): Float {
        var y = padTopPx
        for (i in 0 until targetIdx.coerceIn(0, list.size)) {
            val h = (itemHeights[list[i].symbol] ?: defaultCardHPx).coerceAtLeast(24f)
            y += h + gapPx
        }
        return y
    }

    fun performDragReorder(activeSym: String, contentPointerY: Float) {
        if (latestOverDeleteZone) return
        val list = dragOrder.toMutableList()
        var idx = list.indexOfFirst { it.symbol == activeSym }
        if (idx < 0) return
        val draggedH = (itemHeights[activeSym] ?: defaultCardHPx).coerceAtLeast(24f)
        val virtualCenterY = (contentPointerY - dragGrabOffsetInCard) + draggedH * 0.5f
        val hystPx = 6f * densityVal

        while (idx > 0) {
            val prevSym = list[idx - 1].symbol
            val prevTop = slotTopAtIndex(list, idx - 1)
            val prevH = (itemHeights[prevSym] ?: draggedH).coerceAtLeast(24f)
            if (virtualCenterY < prevTop + prevH * 0.5f - hystPx) {
                val tmp = list[idx - 1]
                list[idx - 1] = list[idx]
                list[idx] = tmp
                idx--
            } else {
                break
            }
        }
        while (idx < list.lastIndex) {
            val nextSym = list[idx + 1].symbol
            val nextTop = slotTopAtIndex(list, idx + 1)
            val nextH = (itemHeights[nextSym] ?: draggedH).coerceAtLeast(24f)
            if (virtualCenterY > nextTop + nextH * 0.5f + hystPx) {
                val tmp = list[idx + 1]
                list[idx + 1] = list[idx]
                list[idx] = tmp
                idx++
            } else {
                break
            }
        }
        if (list != dragOrder) {
            dragOrder = list
        }
    }

    // Smooth, controlled slow auto-scroll when holding dragged stock near top or bottom edge of the rail
    // (automatically pauses whenever hovering over the bottom red delete zone!)
    LaunchedEffect(draggingSymbol) {
        val activeSym = draggingSymbol ?: return@LaunchedEffect
        var lastFrameNs = 0L
        while (draggingSymbol == activeSym) {
            val frameNs = withFrameNanos { it }
            if (lastFrameNs != 0L && viewportHeightPx > 80f && !latestOverDeleteZone) {
                val dt = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                val edgeZonePx = min(72f * densityVal, viewportHeightPx * 0.20f)
                var scrollDeltaPx = 0f
                if (dragViewportY < edgeZonePx && scrollState.value > 0) {
                    val ratio = ((edgeZonePx - dragViewportY) / edgeZonePx).coerceIn(0f, 1.2f)
                    val speedDpPerSec = 60f + 135f * ratio * ratio
                    scrollDeltaPx = -speedDpPerSec * densityVal * dt
                } else if (
                    dragViewportY > (viewportHeightPx - edgeZonePx) &&
                    dragViewportY <= viewportHeightPx + 10f * densityVal &&
                    scrollState.value < scrollState.maxValue
                ) {
                    val ratio = ((dragViewportY - (viewportHeightPx - edgeZonePx)) / edgeZonePx).coerceIn(0f, 1.2f)
                    val speedDpPerSec = 60f + 135f * ratio * ratio
                    scrollDeltaPx = speedDpPerSec * densityVal * dt
                }
                if (abs(scrollDeltaPx) > 0.05f) {
                    val consumed = scrollState.scrollBy(scrollDeltaPx)
                    if (abs(consumed) > 0.01f) {
                        performDragReorder(activeSym, dragViewportY + scrollState.value)
                    }
                }
            }
            lastFrameNs = frameNs
        }
    }

    LaunchedEffect(searchQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            WorkbenchStore.searchStocks("")
        } else {
            delay(200L)
            WorkbenchStore.searchStocks(trimmed)
        }
    }

    AppleDarkWindowShell(backgroundColor = AppColors.bgRail) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { rootTopInWindow = it.positionInWindow().y },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header: "自选" title on the left + "⋯" menu button on the top-right (supports "清空自选")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .padding(start = 19.dp, end = 15.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "自选",
                        style = PicoTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = AppColors.textPrimary,
                    )

                    IconSquareBtn(
                        glyph = "⋯",
                        size = 32.dp,
                        active = showMoreMenu,
                        onClick = {
                            showMoreMenu = !showMoreMenu
                            confirmClearArmed = false
                        },
                    )
                }

                // Native PICO system IME search field with pure white search icon & pure white cursor
                var searchFocused by remember { mutableStateOf(false) }
                val searchShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(searchShape)
                        .background(if (searchFocused) Color(0xFF2B2B30) else AppColors.bgInput)
                        .border(
                            width = 1.dp,
                            color = if (searchFocused) Color(0x44FFFFFF) else AppColors.borderSubtle,
                            shape = searchShape,
                        )
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Crisp pure white vector magnifying glass icon
                    Canvas(modifier = Modifier.size(15.dp)) {
                        val stroke = 1.7.dp.toPx()
                        val r = size.minDimension * 0.34f
                        val c = Offset(size.width * 0.42f, size.height * 0.42f)
                        drawCircle(
                            color = Color.White,
                            radius = r,
                            center = c,
                            style = Stroke(width = stroke),
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(c.x + r * 0.72f, c.y + r * 0.72f),
                            end = Offset(size.width * 0.90f, size.height * 0.90f),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }

                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "搜索代码 / 股票名称",
                                style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                color = AppColors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { searchFocused = it.isFocused },
                            singleLine = true,
                            textStyle = PicoTheme.typography.bodySmall.copy(
                                fontSize = 13.5.sp,
                                color = Color.White,
                            ),
                            cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    val q = searchQuery.trim()
                                    if (q.isNotEmpty()) {
                                        WorkbenchStore.searchStocks(q)
                                    }
                                    focusManager.clearFocus()
                                },
                            ),
                        )
                    }
                }
                if (searchQuery.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(searchShape)
                            .background(Color(0x0FFFFFFF))
                            .border(1.dp, AppColors.borderSubtle, searchShape)
                            .subtleSpatialHover()
                            .clickable {
                                searchQuery = ""
                                WorkbenchStore.searchStocks("")
                                focusManager.clearFocus()
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "取消",
                            style = PicoTheme.typography.labelMedium.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = AppColors.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (searchQuery.trim().isNotEmpty()) {
                // Live search candidate dropdown powered by PICO system IME input
                SearchCandidateList(
                    query = searchQuery.trim(),
                    candidates = state.searchCandidates,
                    existingSymbols = existingSymbols,
                    onPick = { cand ->
                        if (cand.symbol in existingSymbols) {
                            if (state.symbolColorSlots[cand.symbol] == null) {
                                WorkbenchStore.toggleMultiSelectStock(cand.symbol)
                            } else {
                                WorkbenchStore.selectFocusStock(cand.symbol)
                            }
                        } else {
                            WorkbenchStore.addStockToWatchlist(cand.symbol, cand.name)
                        }
                        searchQuery = ""
                        WorkbenchStore.searchStocks("")
                        focusManager.clearFocus()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 15.dp),
                )
            } else {
                val displayItems = if (draggingSymbol != null && dragOrder.isNotEmpty()) dragOrder else state.watchlist
                val expectedTops = remember(displayItems, densityVal, itemHeights.size) {
                    val map = HashMap<String, Float>(displayItems.size * 2)
                    var y = padTopPx
                    for (wl in displayItems) {
                        map[wl.symbol] = y
                        val h = (itemHeights[wl.symbol] ?: defaultCardHPx).coerceAtLeast(24f)
                        y += h + gapPx
                    }
                    map
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .onGloballyPositioned { coords ->
                            viewportHeightPx = coords.size.height.toFloat()
                            listTopInWindow = coords.positionInWindow().y
                        }
                        .pointerInput(Unit) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { startViewportOffset ->
                                    val listSnap = currentWatchlist
                                    val startContentY = startViewportOffset.y + scrollState.value
                                    val hit = listSnap.firstOrNull { wl ->
                                        val top = itemTops[wl.symbol] ?: return@firstOrNull false
                                        val h = (itemHeights[wl.symbol] ?: 0f).coerceAtLeast(1f)
                                        startContentY in (top - 4f)..(top + h + 4f)
                                    }
                                    if (hit != null) {
                                        val hitTop = itemTops[hit.symbol] ?: startContentY
                                        dragOrder = listSnap
                                        draggingSymbol = hit.symbol
                                        dragViewportY = startViewportOffset.y
                                        dragGrabOffsetInCard = (startContentY - hitTop).coerceAtLeast(0f)
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    val activeSym = draggingSymbol ?: return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    // Allow dragging smoothly all the way down into the bottom Remove-Watchlist zone!
                                    dragViewportY = (dragViewportY + dragAmount.y)
                                        .coerceIn(-48f * densityVal, viewportHeightPx + 130f * densityVal)
                                    performDragReorder(activeSym, dragViewportY + scrollState.value)
                                },
                                onDragEnd = {
                                    val activeSym = draggingSymbol
                                    val shouldDelete = latestOverDeleteZone && activeSym != null
                                    val finalSymbols = dragOrder.map { it.symbol }
                                    draggingSymbol = null
                                    dragOrder = emptyList()
                                    if (shouldDelete) {
                                        WorkbenchStore.removeStockFromWatchlist(activeSym!!)
                                    } else if (finalSymbols.isNotEmpty()) {
                                        WorkbenchStore.reorderWatchlist(finalSymbols)
                                    }
                                },
                                onDragCancel = {
                                    draggingSymbol = null
                                    dragOrder = emptyList()
                                },
                            )
                        },
                ) {
                    if (displayItems.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "暂无自选股票",
                                style = PicoTheme.typography.titleSmall.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = AppColors.textSecondary,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "在上方搜索代码或名称即可添加",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                                color = AppColors.textMuted,
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                                .padding(horizontal = 15.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            displayItems.forEach { item ->
                                key(item.symbol) {
                                    val isDraggingThis = draggingSymbol == item.symbol
                                    val glideTracker = remember { RowGlideTracker() }
                                    var slideOffsetPx by remember { mutableFloatStateOf(0f) }
                                    val curExpectedTop = expectedTops[item.symbol] ?: padTopPx
                                    if (!glideTracker.prevExpectedTop.isNaN()) {
                                        val jump = glideTracker.prevExpectedTop - curExpectedTop
                                        if (abs(jump) > 0.5f) {
                                            if (draggingSymbol != null && !isDraggingThis) {
                                                slideOffsetPx += jump
                                            } else {
                                                slideOffsetPx = 0f
                                            }
                                        }
                                    }
                                    glideTracker.prevExpectedTop = curExpectedTop

                                    LaunchedEffect(curExpectedTop, draggingSymbol, isDraggingThis) {
                                        if (draggingSymbol == null || isDraggingThis) {
                                            slideOffsetPx = 0f
                                        } else if (abs(slideOffsetPx) > 0.4f) {
                                            var lastNs = 0L
                                            while (abs(slideOffsetPx) > 0.4f) {
                                                val ns = withFrameNanos { it }
                                                if (lastNs != 0L) {
                                                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                                                    slideOffsetPx *= exp(-18f * dt)
                                                }
                                                lastNs = ns
                                            }
                                            slideOffsetPx = 0f
                                        }
                                    }

                                    val itemColorSlot = state.symbolColorSlots[item.symbol]
                                    WatchlistRowCard(
                                        item = item,
                                        selectedDotColor = itemColorSlot?.let { marketScreenAccentColor(it) },
                                        isDragging = false,
                                        onToggleSelect = {
                                            if (draggingSymbol == null) {
                                                WorkbenchStore.toggleMultiSelectStock(item.symbol)
                                            }
                                        },
                                        modifier = Modifier
                                            .onGloballyPositioned { coords ->
                                                itemTops[item.symbol] = coords.positionInParent().y
                                                itemHeights[item.symbol] = coords.size.height.toFloat()
                                            }
                                            .graphicsLayer {
                                                // Placeholder slot stays open invisibly while true floating card renders in full-window overlay!
                                                alpha = if (isDraggingThis) 0f else 1f
                                                translationY = if (isDraggingThis) 0f else slideOffsetPx
                                            },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // .rail-footer: Portfolio summary normally -> Morphs into Red Remove-from-Watchlist Drop Zone during long-press!
            val sum = state.portfolioSummary
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 15.dp)
                    .onGloballyPositioned { coords ->
                        deleteZoneTopInWindow = coords.positionInWindow().y
                    },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EditorialHairline()
                if (draggingSymbol != null) {
                    val zoneBg by animateColorAsState(
                        targetValue = if (isOverDeleteZone) Color(0xFFD64545) else Color(0x22E25352),
                        animationSpec = tween(durationMillis = 150),
                        label = "deleteZoneBg",
                    )
                    val zoneBorder by animateColorAsState(
                        targetValue = if (isOverDeleteZone) Color(0xFFFFB4B2) else Color(0x66E25352),
                        animationSpec = tween(durationMillis = 150),
                        label = "deleteZoneBorder",
                    )
                    val zoneScale by animateFloatAsState(
                        targetValue = if (isOverDeleteZone) 1.025f else 1f,
                        animationSpec = tween(durationMillis = 150),
                        label = "deleteZoneScale",
                    )
                    val zoneShape = RoundedCornerShape(14.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .graphicsLayer {
                                scaleX = zoneScale
                                scaleY = zoneScale
                            }
                            .clip(zoneShape)
                            .background(zoneBg)
                            .border(1.2.dp, zoneBorder, zoneShape)
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val iconTint = if (isOverDeleteZone) Color.White else Color(0xFFFF9E9C)
                        Canvas(modifier = Modifier.size(15.dp)) {
                            drawLine(
                                color = iconTint,
                                start = Offset(size.width * 0.15f, size.height * 0.5f),
                                end = Offset(size.width * 0.85f, size.height * 0.5f),
                                strokeWidth = 2.1.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = "移除自选",
                            style = PicoTheme.typography.labelMedium.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (isOverDeleteZone) Color.White else Color(0xFFFF9E9C),
                            maxLines = 1,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppColors.subtleFill)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "持仓市值",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                color = AppColors.textSecondary,
                            )
                            Text(
                                text = "¥${fmtNum(sum.totalMarketValue)}",
                                style = PicoTheme.typography.labelMedium.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textPrimary,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "浮盈亏",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                color = AppColors.textSecondary,
                            )
                            Text(
                                text = "${fmtNum(sum.totalUnrealizedPnl, signed = true)} (${fmtNum(sum.totalUnrealizedPct, signed = true, suffix = "%")})",
                                style = PicoTheme.typography.labelMedium.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.signedColor(sum.totalUnrealizedPnl, AppColors.textSecondary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            }

            // Full-Window Unclipped Floating Dragged Card Overlay:
            // - 15.dp left/right breathing room inside the 330.dp window => ZERO edge clipping when scaled up!
            // - Driven directly by pointer Y => ZERO 1-frame flash when crossing/swapping neighbor stocks!
            // - Smoothly shrinks & tints crimson when hovering over the bottom Remove-from-Watchlist drop zone!
            if (draggedItem != null) {
                val ghostScale by animateFloatAsState(
                    targetValue = if (isOverDeleteZone) 0.94f else 1.032f,
                    animationSpec = tween(durationMillis = 140),
                    label = "floatingDragScale",
                )
                val ghostOverlayY = (listTopInWindow - rootTopInWindow) + ghostTopInViewport
                val draggedColorSlot = state.symbolColorSlots[draggedItem.symbol]
                WatchlistRowCard(
                    item = draggedItem,
                    selectedDotColor = draggedColorSlot?.let { marketScreenAccentColor(it) },
                    isDragging = true,
                    isDeleteArmed = isOverDeleteZone,
                    onToggleSelect = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 15.dp)
                        .zIndex(50f)
                        .graphicsLayer {
                            translationY = ghostOverlayY
                            scaleX = ghostScale
                            scaleY = ghostScale
                            alpha = if (isOverDeleteZone) 0.90f else 0.98f
                        },
                )
            }

            // Floating Top-Right `⋯` Popover Menu (`清空自选`)
            if (showMoreMenu) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(40f)
                        .clickable {
                            showMoreMenu = false
                            confirmClearArmed = false
                        },
                )
                val popShape = RoundedCornerShape(12.dp)
                val hasStocks = state.watchlist.isNotEmpty()
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 56.dp, end = 15.dp)
                        .width(if (confirmClearArmed) 196.dp else 148.dp)
                        .zIndex(41f)
                        .clip(popShape)
                        .background(Color(0xFA222227))
                        .border(1.dp, Color(0x2EFFFFFF), popShape)
                        .clickable(enabled = false) {}
                        .padding(vertical = 4.dp),
                ) {
                    if (!confirmClearArmed) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (hasStocks) {
                                        Modifier
                                            .subtleSpatialHover()
                                            .clickable { confirmClearArmed = true }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (hasStocks) "清空自选" else "自选已空",
                                style = PicoTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = if (hasStocks) Color(0xFFFF7A78) else AppColors.textMuted,
                            )
                            if (hasStocks) {
                                Text(
                                    text = "${state.watchlist.size}",
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 11.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = AppColors.textMuted,
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Text(
                                text = "确定清空全部 ${state.watchlist.size} 只自选？",
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = AppColors.textPrimary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0x14FFFFFF))
                                        .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(8.dp))
                                        .subtleSpatialHover()
                                        .clickable {
                                            confirmClearArmed = false
                                            showMoreMenu = false
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "取消",
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = AppColors.textSecondary,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFFD64545))
                                        .subtleSpatialHover()
                                        .clickable {
                                            confirmClearArmed = false
                                            showMoreMenu = false
                                            WorkbenchStore.clearWatchlist()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "清空",
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = Color.White,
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

@Composable
private fun SearchCandidateList(
    query: String,
    candidates: List<StockSearchCandidate>,
    existingSymbols: Set<String>,
    onPick: (StockSearchCandidate) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (candidates.isEmpty()) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "正在检索“$query”...",
                style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = AppColors.textMuted,
            )
        }
    } else {
        LazyColumn(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(candidates, key = { it.symbol }) { cand ->
                val alreadyIn = cand.symbol in existingSymbols
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(AppColors.bgStockCard)
                        .border(1.dp, AppColors.borderSubtle, shape)
                        .subtleSpatialHover()
                        .clickable { onPick(cand) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = cand.name,
                            style = PicoTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AppColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = cand.symbol,
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textSecondary,
                        )
                    }
                    Text(
                        text = if (alreadyIn) "查看" else "＋ 自选",
                        style = PicoTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (alreadyIn) AppColors.textSecondary else AppColors.accentBlueText,
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchlistRowCard(
    item: WatchlistItem,
    selectedDotColor: Color?,
    isDragging: Boolean = false,
    isDeleteArmed: Boolean = false,
    onToggleSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val q = item.quote
    val isSelected = selectedDotColor != null
    val cardShape = RoundedCornerShape(14.dp)
    val cardBg by animateColorAsState(
        targetValue = when {
            isDragging && isDeleteArmed -> Color(0xFF5A2A2E)
            isDragging -> Color(0xFF4F5360)
            isSelected -> AppColors.bgStockCardActive
            else -> AppColors.bgStockCard
        },
        animationSpec = tween(durationMillis = 160),
        label = "watchlistCardBg",
    )

    // Leading status dot: lights up in the owning board's Morandi accent color, or quiet muted gray when unselected.
    val resolvedAccent = selectedDotColor ?: marketScreenAccentColor(0)
    val dotColor by animateColorAsState(
        targetValue = selectedDotColor ?: Color(0x3DFFFFFF),
        animationSpec = tween(durationMillis = 160),
        label = "selectDotColor",
    )
    val haloAlpha by animateFloatAsState(
        targetValue = if (isSelected) 0.24f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "selectDotHalo",
    )
    val haloTint by animateColorAsState(
        targetValue = resolvedAccent,
        animationSpec = tween(durationMillis = 160),
        label = "selectDotHaloTint",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(cardBg)
            .then(
                when {
                    isDragging && isDeleteArmed -> Modifier.border(1.5.dp, Color(0xFFFF8A88), cardShape)
                    isDragging -> Modifier.border(1.5.dp, AppColors.accentBlue, cardShape)
                    else -> Modifier
                }
            )
            .then(
                if (isDragging) Modifier
                else Modifier
                    .subtleSpatialHover()
                    .clickable(onClick = onToggleSelect)
            )
            .semantics {
                contentDescription = if (isSelected) "取消显示 ${item.name}" else "选择并同屏显示 ${item.name}"
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Leading selection dot (`点`: green when selected, muted non-green when deselected)
        Box(
            modifier = Modifier.size(18.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (haloAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(haloTint.copy(alpha = haloAlpha))
                )
            }
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }

        // .stock-card-main
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = item.name,
                style = PicoTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Color(0xFFECECEF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // Subtitle line: symbol + optional position summary (no prediction rating on market board)
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.symbol,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0xFF9E9EA4),
                    maxLines = 1,
                )

                if (item.position.shares > 0) {
                    Text(
                        text = "·${item.position.shares.toInt()}股",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                        color = AppColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // .stock-card-price (Monospace price above rectangular #9B2C2C / #1F7A4C PctPill)
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = fmtWatchlistPrice(q?.price),
                style = PicoTheme.typography.titleSmall.copy(
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = Color(0xFFE4E4E7),
                maxLines = 1,
            )
            PctPill(pctValue = q?.changePct, compact = true)
        }
    }
}
