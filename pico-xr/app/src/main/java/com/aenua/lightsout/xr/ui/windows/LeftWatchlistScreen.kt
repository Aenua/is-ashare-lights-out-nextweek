package com.aenua.lightsout.xr.ui.windows

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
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
 * - Clean `#242426` Apple Stocks sidebar rail matched to PICO OS 6 `32.dp` window corner radius
 * - Native PICO SpatialUI `SearchField` invoking PICO system IME directly (supports code / stock name / pinyin)
 * - Prominent leading `＋` / `－` multi-screen toggle at the front of each stock card
 * - Long-press vertical drag-to-reorder preserved on watchlist cards
 */
@Composable
fun LeftWatchlistScreen() {
    val state by WorkbenchStore.state.collectAsState()
    val focusManager = LocalFocusManager.current
    var searchQuery by remember { mutableStateOf("") }
    val existingSymbols = remember(state.watchlist) { state.watchlist.map { it.symbol }.toSet() }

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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 15.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Clean header: title only (no multi-screen stock count badge)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "自选",
                    style = PicoTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = AppColors.textPrimary,
                )
            }

            // Native PICO system IME search field with pure white search icon & pure white cursor
            var searchFocused by remember { mutableStateOf(false) }
            val searchShape = RoundedCornerShape(12.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                            WorkbenchStore.selectFocusStock(cand.symbol)
                        } else {
                            WorkbenchStore.addStockToWatchlist(cand.symbol, cand.name)
                        }
                        searchQuery = ""
                        WorkbenchStore.searchStocks("")
                        focusManager.clearFocus()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            } else {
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
                                isFocused = item.symbol == state.focusSymbol && state.selectedSymbols.isNotEmpty(),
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
    isFocused: Boolean,
    isMultiChecked: Boolean,
    isDragging: Boolean = false,
    onFocusClick: () -> Unit,
    onToggleMulti: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val q = item.quote
    val cardShape = RoundedCornerShape(14.dp)
    val cardBg by animateColorAsState(
        targetValue = when {
            isDragging -> Color(0xFF4F5360)
            isFocused -> AppColors.bgStockCardActive
            else -> AppColors.bgStockCard
        },
        animationSpec = tween(durationMillis = 180),
        label = "watchlistCardBg",
    )

    // Leading prominent `+` / `-` button placed at the very front of each stock card
    val toggleShape = RoundedCornerShape(10.dp)
    val toggleBg by animateColorAsState(
        targetValue = if (isMultiChecked) AppColors.accentBlueSoft else Color(0x18FFFFFF),
        animationSpec = tween(durationMillis = 180),
        label = "multiToggleBg",
    )
    val toggleBorder by animateColorAsState(
        targetValue = if (isMultiChecked) AppColors.accentBlueBorder else Color(0x28FFFFFF),
        animationSpec = tween(durationMillis = 180),
        label = "multiToggleBorder",
    )
    val toggleFg by animateColorAsState(
        targetValue = if (isMultiChecked) AppColors.accentBlueText else AppColors.textPrimary,
        animationSpec = tween(durationMillis = 180),
        label = "multiToggleFg",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(cardBg)
            .then(
                if (isDragging) Modifier.border(1.5.dp, AppColors.accentBlue, cardShape)
                else Modifier
            )
            .subtleSpatialHover()
            .clickable(onClick = onFocusClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        // Large leading `+` (add to display) / `-` (remove from display, allowed down to 0!)
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(toggleShape)
                .background(toggleBg)
                .border(1.dp, toggleBorder, toggleShape)
                .subtleSpatialHover()
                .clickable(onClick = onToggleMulti)
                .semantics {
                    contentDescription = if (isMultiChecked) "移出同屏对比" else "加入同屏对比"
                },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = isMultiChecked,
                transitionSpec = {
                    (fadeIn(tween(150)) + scaleIn(initialScale = 0.72f, animationSpec = tween(150))) togetherWith
                        (fadeOut(tween(120)) + scaleOut(targetScale = 0.72f, animationSpec = tween(120)))
                },
                label = "multiToggleGlyph",
            ) { checked ->
                Text(
                    text = if (checked) "−" else "＋",
                    style = PicoTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = toggleFg,
                    maxLines = 1,
                )
            }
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
