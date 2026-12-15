package com.aenua.lightsout.xr.ui.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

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
 * Ported 1:1 from `.watchlist-rail` + `.stock-card` + `.portfolio-mini` in `src/app/static/styles.css`:
 * - `#242426` Apple Stocks sidebar rail
 * - Borderless `#353538` / `#46464B` stock cards with rectangular `#9B2C2C` / `#1F7A4C` PctPill
 * - Single-click card -> switch active focus stock; `+ 同屏` pill -> multi-stock grid on Center Window
 * - Bottom `.portfolio-mini` summary footer
 */
@Composable
fun LeftWatchlistScreen() {
    val state by WorkbenchStore.state.collectAsState()

    AppleDarkWindowShell(backgroundColor = AppColors.bgRail) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // .rail-header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "自选",
                        style = PicoTheme.typography.titleLarge.copy(
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = AppColors.textPrimary,
                    )
                    if (state.selectedSymbols.size > 1) {
                        Text(
                            text = "同屏${state.selectedSymbols.size}股",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.accentBlueText,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    } else {
                        Text(
                            text = "长按排序",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                            color = AppColors.textMuted,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    IconSquareBtn(
                        glyph = "＋",
                        size = 28.dp,
                        onClick = { WorkbenchStore.setShowAddStockModal(true) },
                        modifier = Modifier.semantics { contentDescription = "添加自选股" },
                    )
                    IconSquareBtn(
                        glyph = "↻",
                        size = 28.dp,
                        onClick = { WorkbenchStore.refreshWatchlist() },
                        modifier = Modifier.semantics { contentDescription = "刷新自选行情" },
                    )
                }
            }

            // .search-box trigger bar (#1D1D1F Apple Stocks search bar)
            val searchShape = RoundedCornerShape(9.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(searchShape)
                    .background(AppColors.bgInput)
                    .border(1.dp, AppColors.borderSubtle, searchShape)
                    .spatialHoverEffect()
                    .clickable { WorkbenchStore.setShowAddStockModal(true) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "⌕",
                    style = PicoTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                    color = AppColors.textMuted,
                )
                Text(
                    text = "搜索代码 / 拼音...",
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = AppColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // .watchlist-items (borderless #353538 / #46464B cards with oscillation-free long-press vertical drag-to-reorder)
            var draggingSymbol by remember { mutableStateOf<String?>(null) }
            var dragOrder by remember { mutableStateOf<List<WatchlistItem>>(emptyList()) }
            var dragPointerY by remember { mutableFloatStateOf(0f) }
            var dragGrabOffsetInCard by remember { mutableFloatStateOf(0f) }
            val itemTops = remember { mutableStateMapOf<String, Float>() }
            val itemHeights = remember { mutableStateMapOf<String, Float>() }
            val currentWatchlist by rememberUpdatedState(state.watchlist)
            val scrollState = rememberScrollState()

            val displayItems = if (draggingSymbol != null && dragOrder.isNotEmpty()) dragOrder else state.watchlist

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { startOffset ->
                                val listSnap = currentWatchlist
                                val hit = listSnap.firstOrNull { wl ->
                                    val top = itemTops[wl.symbol] ?: return@firstOrNull false
                                    val h = (itemHeights[wl.symbol] ?: 0f).coerceAtLeast(1f)
                                    startOffset.y in (top - 4f)..(top + h + 4f)
                                }
                                if (hit != null) {
                                    val hitTop = itemTops[hit.symbol] ?: startOffset.y
                                    dragOrder = listSnap
                                    draggingSymbol = hit.symbol
                                    dragPointerY = startOffset.y
                                    dragGrabOffsetInCard = (startOffset.y - hitTop).coerceAtLeast(0f)
                                }
                            },
                            onDrag = { change, dragAmount ->
                                val activeSym = draggingSymbol ?: return@detectDragGesturesAfterLongPress
                                change.consume()
                                dragPointerY += dragAmount.y
                                val list = dragOrder.toMutableList()
                                var idx = list.indexOfFirst { it.symbol == activeSym }
                                if (idx < 0) return@detectDragGesturesAfterLongPress
                                val draggedH = (itemHeights[activeSym] ?: 68f).coerceAtLeast(24f)
                                val virtualCenterY = (dragPointerY - dragGrabOffsetInCard) + draggedH * 0.5f

                                // Swap upward if dragged card center crosses above previous card's center
                                while (idx > 0) {
                                    val prevSym = list[idx - 1].symbol
                                    val prevTop = itemTops[prevSym] ?: break
                                    val prevH = (itemHeights[prevSym] ?: draggedH).coerceAtLeast(24f)
                                    if (virtualCenterY < prevTop + prevH * 0.5f) {
                                        val tmp = list[idx - 1]
                                        list[idx - 1] = list[idx]
                                        list[idx] = tmp
                                        idx--
                                    } else {
                                        break
                                    }
                                }
                                // Swap downward if dragged card center crosses below next card's center
                                while (idx < list.lastIndex) {
                                    val nextSym = list[idx + 1].symbol
                                    val nextTop = itemTops[nextSym] ?: break
                                    val nextH = (itemHeights[nextSym] ?: draggedH).coerceAtLeast(24f)
                                    if (virtualCenterY > nextTop + nextH * 0.5f) {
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
                            },
                            onDragEnd = {
                                val finalSymbols = dragOrder.map { it.symbol }
                                draggingSymbol = null
                                dragOrder = emptyList()
                                if (finalSymbols.isNotEmpty()) {
                                    WorkbenchStore.reorderWatchlist(finalSymbols)
                                }
                            },
                            onDragCancel = {
                                draggingSymbol = null
                                dragOrder = emptyList()
                            },
                        )
                    },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                displayItems.forEach { item ->
                    key(item.symbol) {
                        val isDraggingThis = draggingSymbol == item.symbol
                        val slotTop = itemTops[item.symbol] ?: 0f
                        val floatTranslationY = if (isDraggingThis) {
                            (dragPointerY - dragGrabOffsetInCard) - slotTop
                        } else {
                            0f
                        }
                        WatchlistRowCard(
                            item = item,
                            isFocused = item.symbol == state.focusSymbol,
                            isMultiChecked = item.symbol in state.selectedSymbols,
                            isDragging = isDraggingThis,
                            onFocusClick = {
                                if (draggingSymbol == null) {
                                    WorkbenchStore.selectFocusStock(item.symbol)
                                }
                            },
                            onToggleMulti = {
                                if (draggingSymbol == null) {
                                    WorkbenchStore.toggleMultiSelectStock(item.symbol)
                                }
                            },
                            modifier = Modifier
                                .zIndex(if (isDraggingThis) 10f else 0f)
                                .onGloballyPositioned { coords ->
                                    itemTops[item.symbol] = coords.positionInParent().y
                                    itemHeights[item.symbol] = coords.size.height.toFloat()
                                }
                                .graphicsLayer {
                                    translationY = floatTranslationY
                                    scaleX = if (isDraggingThis) 1.025f else 1f
                                    scaleY = if (isDraggingThis) 1.025f else 1f
                                },
                        )
                    }
                }
            }

            // .rail-footer -> .portfolio-mini
            val sum = state.portfolioSummary
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EditorialHairline()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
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

        if (state.showAddStockModal) {
            AddStockQuickPadOverlay(
                candidates = state.searchCandidates,
                onSearch = { WorkbenchStore.searchStocks(it) },
                onPick = { sym, nm -> WorkbenchStore.addStockToWatchlist(sym, nm) },
                onClose = { WorkbenchStore.setShowAddStockModal(false) },
            )
        }
    }
}

@Composable
private fun WatchlistRowCard(
    item: WatchlistItem,
    isFocused: Boolean,
    isMultiChecked: Boolean,
    isDragging: Boolean = false,
    onFocusClick: () -> Unit,
    onToggleMulti: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val q = item.quote
    val cardShape = RoundedCornerShape(14.dp)
    val cardBg = when {
        isDragging -> Color(0xFF4F5360)
        isFocused -> AppColors.bgStockCardActive
        else -> AppColors.bgStockCard
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(cardBg)
            .then(
                if (isDragging) Modifier.border(1.5.dp, AppColors.accentBlue, cardShape)
                else Modifier
            )
            .spatialHoverEffect()
            .clickable(onClick = onFocusClick)
            .padding(horizontal = 11.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Subtle Apple-Stocks drag handle glyph
        Text(
            text = "≡",
            style = PicoTheme.typography.bodySmall.copy(
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
            ),
            color = if (isDragging) AppColors.accentBlueText else Color(0x559E9EA4),
        )

        // .stock-card-main
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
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
                    modifier = Modifier.weight(1f, fill = false),
                )
                // Quiet multi-screen toggle chip
                val multiShape = RoundedCornerShape(4.dp)
                Box(
                    modifier = Modifier
                        .clip(multiShape)
                        .background(if (isMultiChecked) AppColors.accentBlueSoft else Color(0x12FFFFFF))
                        .then(
                            if (isMultiChecked) Modifier.border(1.dp, AppColors.accentBlueBorder, multiShape)
                            else Modifier
                        )
                        .spatialHoverEffect()
                        .clickable { onToggleMulti() }
                        .padding(horizontal = 5.dp, vertical = 1.5.dp),
                ) {
                    Text(
                        text = if (isMultiChecked) "✓同屏" else "+同屏",
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (isMultiChecked) AppColors.accentBlueText else AppColors.textMuted,
                        maxLines = 1,
                    )
                }
            }

            // Subtitle line: symbol + optional editorial verdict + position summary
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

                item.latestPrediction?.let { pred ->
                    if (pred.lightsRating.isNotBlank()) {
                        val rt = AppColors.ratingTone(pred.lightsRating)
                        Text(
                            text = "·${pred.lightsRating}",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AppColors.toneEditorialHeadline(rt),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (item.supportBroken) {
                    Text(
                        text = "·破位",
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = AppColors.amberEditorialTitle,
                        maxLines = 1,
                    )
                } else if (item.position.shares > 0 && item.latestPrediction == null) {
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

@Composable
private fun AddStockQuickPadOverlay(
    candidates: List<StockSearchCandidate>,
    onSearch: (String) -> Unit,
    onPick: (String, String) -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }

    fun updateQuery(next: String) {
        query = next
        onSearch(next)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bgModalBackdrop)
            .clickable(onClick = onClose)
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        val modalShape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(modalShape)
                .background(AppColors.bgModal)
                .border(1.dp, AppColors.borderStrong, modalShape)
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "添加自选股",
                    style = PicoTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = AppColors.textPrimary,
                )
                IconSquareBtn(glyph = "✕", onClick = onClose, size = 28.dp)
            }

            SearchField(
                value = query,
                onValueChange = { updateQuery(it) },
                onSearch = { onSearch(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "点按下方代码数字或输入拼音缩写",
                        color = AppColors.textMuted,
                    )
                },
            )

            // Quick Prefix & Digit Buttons (fitted cleanly for 330dp narrow rail)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("600", "688", "002", "300", "清空").forEach { token ->
                    SleekPillButton(
                        label = token,
                        small = true,
                        modifier = Modifier.weight(1f),
                        variant = if (token == "清空") PillVariant.Ghost else PillVariant.Dark,
                        onClick = {
                            if (token == "清空") updateQuery("") else updateQuery(query + token)
                        },
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("1", "2", "3", "4", "5", "6").forEach { d ->
                    SleekPillButton(
                        label = d,
                        small = true,
                        modifier = Modifier.weight(1f),
                        variant = PillVariant.Dark,
                        onClick = { updateQuery(query + d) },
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("7", "8", "9", "0", "退格").forEach { d ->
                    SleekPillButton(
                        label = d,
                        small = true,
                        modifier = Modifier.weight(1f),
                        variant = if (d == "退格") PillVariant.Ghost else PillVariant.Dark,
                        onClick = {
                            if (d == "退格") updateQuery(query.dropLast(1)) else updateQuery(query + d)
                        },
                    )
                }
            }

            EditorialHairline()

            LazyColumn(
                modifier = Modifier
                    .heightIn(max = 220.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(candidates, key = { it.symbol }) { cand ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppColors.bgStockCard)
                            .spatialHoverEffect()
                            .clickable { onPick(cand.symbol, cand.name) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = cand.name,
                                style = PicoTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = AppColors.textPrimary,
                            )
                            Text(
                                text = cand.symbol,
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textSecondary,
                            )
                        }
                        Text(
                            text = "＋ 自选",
                            style = PicoTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AppColors.accentBlueText,
                        )
                    }
                }
            }
        }
    }
}
