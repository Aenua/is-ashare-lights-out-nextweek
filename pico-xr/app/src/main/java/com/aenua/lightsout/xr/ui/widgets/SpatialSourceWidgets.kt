package com.aenua.lightsout.xr.ui.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aenua.lightsout.xr.model.*
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.*
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Spatial Anchored Widget Card (`390 x 295 dp`) rendering any of the 45 primary data sources
 * in pure Apple Stocks Charcoal Dark (`#1C1C1E` / `#28282B`, zero light-grey PICO frosted backing).
 */
@Composable
fun SpatialAnchoredWidgetPanel(
    widget: SpatialWidgetInstance,
    onNudgePosition: (dx: Float, dy: Float, dz: Float) -> Unit,
    onPinAnchor: () -> Unit,
    onDelete: () -> Unit,
    isGhostPreview: Boolean = false,
    snapBadgeText: String = "",
    onToggleTablePose: (() -> Unit)? = null,
) {
    val card = widget.card
    var showMoveBar by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val isHwAnchored = widget.anchorUuid.isNotBlank()
    val isTablePose = widget.rotPitch <= -25f
    val isTableFlat = widget.rotPitch <= -70f

    Column(
        modifier = Modifier
            .size(width = 390.dp, height = 295.dp)
            .clip(shape)
            .background(if (isGhostPreview) Color(0xE61E293B) else Color(0xF51C1C1E))
            .border(
                width = if (isGhostPreview) 2.dp else 1.dp,
                color = when {
                    isGhostPreview -> Color(0xFF60A5FA)
                    isHwAnchored -> AppColors.accentBlueBorder
                    else -> AppColors.borderStrong
                },
                shape = shape,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header: Title + Monospace Scope/Anchor Meta + Quiet Icon Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = card?.title ?: widget.title,
                    style = PicoTheme.typography.titleSmall.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = AppColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val modePrefix = when (widget.bindMode) {
                    "GLOBAL" -> "全局"
                    "PINNED" -> "锁定"
                    else -> "跟随焦点"
                }
                val poseMark = when {
                    snapBadgeText.isNotBlank() -> " · $snapBadgeText"
                    isTableFlat -> " · 桌面平贴"
                    isTablePose -> " · 桌面55°立牌"
                    isHwAnchored -> " · 空间锚定"
                    else -> ""
                }
                Text(
                    text = "$modePrefix · ${card?.targetLabel ?: widget.pinnedSymbol.ifBlank { "同步中" }}$poseMark",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = if (isHwAnchored || isGhostPreview) AppColors.accentBlueText else AppColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!isGhostPreview) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isTablePose && onToggleTablePose != null) {
                        SmallNudgeChip(
                            label = if (isTableFlat) "立起55°" else "平贴桌面",
                            highlight = false,
                            onClick = onToggleTablePose,
                        )
                    }
                    SmallNudgeChip(
                        label = if (isHwAnchored) "✓ 已锚定" else "📌 锚定",
                        highlight = !isHwAnchored,
                        onClick = onPinAnchor,
                    )
                    IconSquareBtn(
                        glyph = if (showMoveBar) "▾" else "✥",
                        size = 26.dp,
                        active = showMoveBar,
                        onClick = { showMoveBar = !showMoveBar },
                    )
                    IconSquareBtn(
                        glyph = "✕",
                        size = 26.dp,
                        onClick = onDelete,
                    )
                }
            } else {
                EvidenceIdBadge(
                    text = snapBadgeText.ifBlank { "松手吸附锚定" },
                    highlightBlue = true,
                )
            }
        }

        EditorialHairline()

        // Optional XYZ Micro-Adjustment & Hardware WorldAnchor Bar
        if (showMoveBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(AppColors.bgSurface)
                    .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(8.dp))
                    .padding(horizontal = 7.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SmallNudgeChip("←") { onNudgePosition(-0.18f, 0f, 0f) }
                    SmallNudgeChip("→") { onNudgePosition(0.18f, 0f, 0f) }
                    SmallNudgeChip("↑") { onNudgePosition(0f, 0.14f, 0f) }
                    SmallNudgeChip("↓") { onNudgePosition(0f, -0.14f, 0f) }
                    SmallNudgeChip("近") { onNudgePosition(0f, 0f, 0.18f) }
                    SmallNudgeChip("远") { onNudgePosition(0f, 0f, -0.18f) }
                }
                SmallNudgeChip("锁定锚点", highlight = true) {
                    onPinAnchor()
                    showMoveBar = false
                }
            }
        }

        if (card == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "正在拉取一手源数据...",
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = AppColors.textMuted,
                )
            }
        } else {
            if (card.headline.isNotBlank()) {
                val hColor = when (card.tone) {
                    "bull" -> AppColors.bullEditorialTitle
                    "bear" -> AppColors.bearEditorialTitle
                    "warn" -> AppColors.amberEditorialTitle
                    else -> AppColors.textSecondary
                }
                Text(
                    text = card.headline,
                    style = PicoTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = hColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (card.template) {
                    "METRIC_TICKER" -> MetricTickerBody(card)
                    "FLOW_BAR" -> FlowBarBody(card)
                    "TIMELINE_FEED" -> TimelineFeedBody(card)
                    "TABLE_RANK" -> TableRankBody(card)
                    "RISK_RADAR" -> RiskRadarBody(card)
                    "MINI_CHART" -> MiniChartBody(card)
                    else -> MetricTickerBody(card)
                }
            }
        }
    }
}

@Composable
private fun SmallNudgeChip(label: String, highlight: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (highlight) AppColors.textPrimary else AppColors.bgPillDark)
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (highlight) AppColors.bgCanvas else AppColors.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun MetricTickerBody(card: WidgetCardData) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        card.metrics.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { m ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppColors.bgSurface)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = m.label,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                            color = AppColors.textMuted,
                            maxLines = 1,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                text = m.value,
                                style = PicoTheme.typography.bodyMedium.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = if (m.tone == "neutral") AppColors.textPrimary else AppColors.toneColor(m.tone),
                                maxLines = 1,
                            )
                            if (m.delta.isNotBlank()) {
                                Text(
                                    text = m.delta,
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 10.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = AppColors.toneColor(m.tone),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FlowBarBody(card: WidgetCardData) {
    val maxAbs = card.bars.maxOfOrNull { abs(it.value) }?.coerceAtLeast(0.01) ?: 1.0
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        card.bars.forEach { b ->
            val col = AppColors.toneColor(b.tone)
            val ratio = (abs(b.value) / maxAbs).toFloat().coerceIn(0.05f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = b.label,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                        color = AppColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = b.display,
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = col,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(AppColors.bgSurface),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(ratio)
                            .fillMaxHeight()
                            .background(col),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineFeedBody(card: WidgetCardData) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        card.feed.forEach { f ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.bgSurface)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = f.title,
                        style = PicoTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (f.time.isNotBlank()) {
                        Text(
                            text = f.time,
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textMuted,
                        )
                    }
                }
                if (f.summary.isNotBlank() && f.summary != f.title) {
                    Text(
                        text = f.summary,
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.sp,
                            lineHeight = 15.5.sp,
                        ),
                        color = AppColors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TableRankBody(card: WidgetCardData) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        card.rows.forEach { r ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(AppColors.bgSurface)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = r.col1,
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                    color = AppColors.textPrimary,
                    modifier = Modifier.weight(0.9f),
                    maxLines = 1,
                )
                Text(
                    text = r.col2,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.textSecondary,
                    modifier = Modifier.weight(1.3f),
                    maxLines = 1,
                )
                Text(
                    text = r.col3,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = if (r.tone == "neutral") AppColors.textPrimary else AppColors.toneColor(r.tone),
                )
            }
        }
    }
}

@Composable
private fun RiskRadarBody(card: WidgetCardData) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (card.metrics.isNotEmpty()) {
            MetricTickerBody(card)
        }
        if (card.feed.isNotEmpty()) {
            TimelineFeedBody(card)
        }
        if (card.rows.isNotEmpty()) {
            TableRankBody(card)
        }
    }
}

@Composable
private fun MiniChartBody(card: WidgetCardData) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (card.points.size >= 2) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.bgSurface)
                    .padding(8.dp),
            ) {
                val pts = card.points
                val minV = pts.minOrNull() ?: 0.0
                val maxV = pts.maxOrNull() ?: 1.0
                val span = (maxV - minV).coerceAtLeast(0.001)
                val stepX = size.width / (pts.size - 1).coerceAtLeast(1)
                if (card.sourceKey == "chip_distribution") {
                    val bw = (size.width / pts.size).coerceAtLeast(2f)
                    pts.forEachIndexed { i, v ->
                        val bh = ((v / maxV.coerceAtLeast(0.001)).toFloat() * size.height).coerceIn(2f, size.height)
                        drawRect(
                            color = AppColors.intradayBlue.copy(alpha = 0.72f),
                            topLeft = Offset(i * bw, size.height - bh),
                            size = Size(bw * 0.75f, bh),
                        )
                    }
                } else {
                    val linePath = Path()
                    val fillPath = Path()
                    pts.forEachIndexed { i, v ->
                        val x = i * stepX
                        val y = size.height - ((v - minV) / span).toFloat() * size.height
                        if (i == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, size.height)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(size.width, size.height)
                    fillPath.close()
                    val up = pts.last() >= pts.first()
                    val col = if (up) AppColors.bullRed else AppColors.bearGreen
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(listOf(col.copy(alpha = 0.24f), Color.Transparent)),
                    )
                    drawPath(
                        path = linePath,
                        color = col,
                        style = Stroke(width = 2.2f),
                    )
                }
            }
        }
        if (card.metrics.isNotEmpty()) {
            MetricTickerBody(card)
        }
    }
}

/**
 * In-Stage 45-Source Spatial Widget Catalog Picker (`780 x 620 dp`),
 * restyled in Apple Stocks Charcoal Dark (`#28282B` modal + `#353538` borderless source cards).
 */
@Composable
fun StageWidgetPickerPanel(
    catalog: List<WidgetCatalogItem>,
    focusSymbol: String,
    watchlist: List<WatchlistItem> = emptyList(),
    activeCount: Int,
    onCreateWidget: (sourceKey: String, bindMode: String, pinnedSymbol: String) -> Unit,
    onClose: () -> Unit,
) {
    val groups = remember(catalog) { catalog.map { it.group }.distinct() }
    var selectedGroupIdx by remember { mutableIntStateOf(0) }
    // Allow picking ANY stock from the watchlist (defaulting to PINNED on focusSymbol so different stocks' cards coexist!)
    var selectedTargetSymbol by remember(focusSymbol) { mutableStateOf(focusSymbol) }

    val shape = RoundedCornerShape(32.dp)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Color(0xF5222225))
            .border(1.dp, AppColors.borderMedium, shape)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "空间小组件 · 45 项数据源",
                        style = PicoTheme.typography.titleLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = AppColors.textPrimary,
                    )
                    Text(
                        text = "空间已固定 $activeCount 张",
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.accentBlueText,
                    )
                }
                Text(
                    text = "自由切换不同自选股票，将 45 项小卡片放入真实 VST 空间并任意拖动固定",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                    color = AppColors.textMuted,
                )
            }
            SleekPillButton(
                label = "收起面板",
                small = true,
                variant = PillVariant.Dark,
                onClick = onClose,
            )
        }

        // Multi-Stock Target Selector Row: pick ANY stock (`歌尔股份`, `视涯科技`, `奕瑞科技`, `小鸟科技`, `天鹅股份`, `笔克远东`, etc.) or `跟随焦点`
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.bgInput)
                .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "目标股票",
                style = PicoTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = AppColors.textSecondary,
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                watchlist.forEach { wl ->
                    val isSel = selectedTargetSymbol == wl.symbol
                    SleekPillButton(
                        label = "${wl.name} ${wl.symbol}",
                        small = true,
                        capsule = true,
                        variant = if (isSel) PillVariant.Primary else PillVariant.Dark,
                        onClick = { selectedTargetSymbol = wl.symbol },
                    )
                }
                val isFollow = selectedTargetSymbol == "__FOLLOW__"
                SleekPillButton(
                    label = "跟随当前自选",
                    small = true,
                    capsule = true,
                    variant = if (isFollow) PillVariant.BlueSoft else PillVariant.Ghost,
                    onClick = { selectedTargetSymbol = "__FOLLOW__" },
                )
            }
        }

        // Group Filter Capsule Switcher
        if (groups.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxWidth()) {
                CapsuleSegGroup(
                    options = groups,
                    selectedIndex = selectedGroupIdx.coerceIn(0, (groups.size - 1).coerceAtLeast(0)),
                    onSelect = { selectedGroupIdx = it },
                )
            }
        }

        val currentGroup = groups.getOrNull(selectedGroupIdx).orEmpty()
        val filtered = catalog.filter { it.group == currentGroup }
        val selectedStockName = watchlist.firstOrNull { it.symbol == selectedTargetSymbol }?.name ?: selectedTargetSymbol

        EditorialHairline()

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(filtered, key = { it.sourceKey }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.bgStockCard)
                        .padding(horizontal = 15.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.title,
                                style = PicoTheme.typography.titleSmall.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = AppColors.textPrimary,
                            )
                            EvidenceIdBadge(
                                text = when {
                                    item.scope == "MARKET" -> "全市场"
                                    selectedTargetSymbol == "__FOLLOW__" -> "跟随焦点"
                                    else -> selectedStockName
                                },
                                highlightBlue = item.scope == "MARKET",
                            )
                        }
                        Text(
                            text = item.desc,
                            style = PicoTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = AppColors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    SleekPillButton(
                        label = "＋ 放入空间",
                        small = true,
                        variant = PillVariant.Primary,
                        onClick = {
                            val mode = when {
                                item.scope == "MARKET" -> "GLOBAL"
                                selectedTargetSymbol == "__FOLLOW__" -> "FOLLOW_FOCUS"
                                else -> "PINNED"
                            }
                            val pinSym = if (mode == "PINNED") selectedTargetSymbol.ifBlank { focusSymbol } else ""
                            onCreateWidget(item.sourceKey, mode, pinSym)
                        },
                    )
                }
            }
        }
    }
}

/**
 * Unified Full-Space Mid-Ground Hub Panel (`1180 x 630 dp`) inside `STAGE_IMMERSIVE_DEBATE`:
 * - Left Rail (`292.dp`): Full Watchlist stock switcher (`自选面板`).
 * - Right Matrix (`weight(1f)`): Selected stock's 45 primary data sources (`45项基础信息`), supporting
 *   LONG-PRESS TEAR-OFF (`250ms` hold -> detaches a live 3D widget into the room that magnetically snaps
 *   onto scanned `WALL`s & `TABLE`s via `SpatialSurfaceSnapManager`!) as well as 1-tap quick spawn.
 */
@Composable
fun FullSpaceDebateHubPanel(
    watchlist: List<WatchlistItem>,
    focusSymbol: String,
    catalog: List<WidgetCatalogItem>,
    placedWidgets: List<SpatialWidgetInstance>,
    wallPlaneCount: Int,
    tablePlaneCount: Int,
    meshRegionCount: Int,
    activeTearOffSourceKey: String?,
    activeTearOffSnapLabel: String,
    lightsOutDimmingActive: Boolean,
    onClearLightsOutDimming: () -> Unit,
    onSelectStock: (String) -> Unit,
    onBeginTearOffDrag: (item: WidgetCatalogItem, bindMode: String, pinnedSymbol: String) -> Unit,
    onQuickSpawnWidget: (item: WidgetCatalogItem, bindMode: String, pinnedSymbol: String) -> Unit,
    onReturnToWatchlist: () -> Unit,
) {
    val allGroups = remember(catalog) {
        val raw = catalog.map { it.group }.filter { it.isNotBlank() }.distinct()
        listOf("全部 (${catalog.size.coerceAtLeast(45)})") + raw
    }
    var selectedGroupTab by remember { mutableIntStateOf(0) }
    var bindFollowFocus by remember { mutableStateOf(false) }

    val focusStock = watchlist.firstOrNull { it.symbol == focusSymbol }
    val focusStockName = focusStock?.name ?: focusSymbol

    val placedKeysForFocus = remember(placedWidgets, focusSymbol) {
        placedWidgets
            .filter { w ->
                w.bindMode == "GLOBAL" ||
                    w.bindMode == "FOLLOW_FOCUS" ||
                    w.pinnedSymbol == focusSymbol
            }
            .map { it.sourceKey }
            .toSet()
    }
    val liveCardPreviewByKey = remember(placedWidgets, focusSymbol) {
        placedWidgets
            .filter { w ->
                w.card != null && (w.bindMode == "GLOBAL" || w.bindMode == "FOLLOW_FOCUS" || w.pinnedSymbol == focusSymbol)
            }
            .associate { it.sourceKey to it.card!! }
    }

    val outerShape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .size(width = 1180.dp, height = 630.dp)
            .clip(outerShape)
            .background(Color(0xF5191A1E))
            .border(1.dp, AppColors.borderMedium, outerShape)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Top Full-Space Navigation & Spatial Sensing Telemetry Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SleekPillButton(
                    label = "← 返回看盘多联屏",
                    small = false,
                    capsule = true,
                    variant = PillVariant.Dark,
                    onClick = onReturnToWatchlist,
                )
                Text(
                    text = "空间推演工作台",
                    style = PicoTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = AppColors.textPrimary,
                )
                val senseSummary = buildString {
                    append("环境感知 · ")
                    append("${wallPlaneCount}墙 / ${tablePlaneCount}桌")
                    if (meshRegionCount > 0) append(" / ${meshRegionCount}网格")
                    append(" · 已锚定 ${placedWidgets.size} 项")
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x1F3B82F6))
                        .border(1.dp, AppColors.accentBlueBorder, RoundedCornerShape(999.dp))
                        .padding(horizontal = 11.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = senseSummary,
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = AppColors.accentBlueText,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (activeTearOffSourceKey != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x332563EB))
                            .border(1.2.dp, Color(0xFF60A5FA), RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "↗ 拖拽中：${activeTearOffSnapLabel.ifBlank { "指向墙面或桌面松手吸附" }}",
                            style = PicoTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = Color.White,
                        )
                    }
                } else {
                    Text(
                        text = "提示：长按右侧任一基础信息拖入房间，自动磁吸墙面 / 桌面",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                        color = AppColors.textSecondary,
                    )
                }
                if (lightsOutDimmingActive) {
                    SleekPillButton(
                        label = "🌑 恢复环境亮度",
                        small = true,
                        capsule = true,
                        variant = PillVariant.AmberSoft,
                        onClick = onClearLightsOutDimming,
                    )
                }
            }
        }

        EditorialHairline()

        // 2. Main Split Body: Left Watchlist Rail + Right 45-Item Spatial Tear-Off Matrix
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // LEFT RAIL: Watchlist Switcher (`自选面板`)
            Column(
                modifier = Modifier
                    .width(288.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF202126))
                    .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "自选标的 (${watchlist.size})",
                        style = PicoTheme.typography.titleSmall.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = AppColors.textPrimary,
                    )
                    Text(
                        text = "点选切换",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                        color = AppColors.textMuted,
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(watchlist, key = { it.symbol }) { wl ->
                        val isSelected = wl.symbol == focusSymbol
                        val pct = wl.quote?.changePct
                        val priceStr = wl.quote?.price?.let { String.format(Locale.US, "%.2f", it) } ?: "--"
                        val pctStr = pct?.let {
                            val sign = if (it > 0) "+" else ""
                            String.format(Locale.US, "%s%.2f%%", sign, it)
                        } ?: "--"
                        val pctBg = when {
                            pct == null -> Color(0x22FFFFFF)
                            pct > 0.001 -> Color(0xFF9B2C2C)
                            pct < -0.001 -> Color(0xFF1F7A4C)
                            else -> Color(0xFF3A3A3E)
                        }
                        val rowShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(if (isSelected) Color(0x303B82F6) else Color(0xFF292A30))
                                .border(
                                    width = if (isSelected) 1.3.dp else 1.dp,
                                    color = if (isSelected) Color(0xFF60A5FA) else Color(0x14FFFFFF),
                                    shape = rowShape,
                                )
                                .clickable { onSelectStock(wl.symbol) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF60A5FA))
                                        )
                                    }
                                    Text(
                                        text = wl.name,
                                        style = PicoTheme.typography.titleSmall.copy(
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = AppColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = wl.symbol,
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = AppColors.textMuted,
                                    )
                                    wl.latestPrediction?.lightsRating?.takeIf { it.isNotBlank() }?.let { rt ->
                                        Text(
                                            text = rt,
                                            style = PicoTheme.typography.bodyTiny.copy(
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = AppColors.toneEditorialHeadline(AppColors.ratingTone(rt)),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = priceStr,
                                    style = PicoTheme.typography.bodySmall.copy(
                                        fontSize = 13.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = AppColors.textPrimary,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(pctBg)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = pctStr,
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Monospace,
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

            // RIGHT MATRIX: Selected Stock's 45 Primary Information Sources (`45项基础信息 · 长按拖出`)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF202126))
                    .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        Text(
                            text = "$focusStockName · $focusSymbol",
                            style = PicoTheme.typography.titleMedium.copy(
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = AppColors.textPrimary,
                        )
                        EvidenceIdBadge(
                            text = "45 项一手基础信息",
                            highlightBlue = true,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "拖出绑定：",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                            color = AppColors.textMuted,
                        )
                        SleekPillButton(
                            label = "锁定 $focusStockName",
                            small = true,
                            capsule = true,
                            variant = if (!bindFollowFocus) PillVariant.Primary else PillVariant.Dark,
                            onClick = { bindFollowFocus = false },
                        )
                        SleekPillButton(
                            label = "跟随左侧自选",
                            small = true,
                            capsule = true,
                            variant = if (bindFollowFocus) PillVariant.BlueSoft else PillVariant.Dark,
                            onClick = { bindFollowFocus = true },
                        )
                    }
                }

                // Category Group Filter Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allGroups.forEachIndexed { idx, grpLabel ->
                        SleekPillButton(
                            label = grpLabel,
                            small = true,
                            capsule = true,
                            variant = if (selectedGroupTab == idx) PillVariant.BlueSoft else PillVariant.Dark,
                            onClick = { selectedGroupTab = idx },
                        )
                    }
                }

                val filteredItems = remember(catalog, selectedGroupTab, allGroups) {
                    if (selectedGroupTab == 0) {
                        catalog
                    } else {
                        val targetGrp = allGroups.getOrNull(selectedGroupTab).orEmpty()
                        catalog.filter { it.group == targetGrp }
                    }
                }
                val itemRows = remember(filteredItems) { filteredItems.chunked(2) }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(itemRows, key = { row -> row.joinToString("_") { it.sourceKey } }) { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowItems.forEach { item ->
                                val isTearingThis = activeTearOffSourceKey == item.sourceKey
                                val isAlreadyPlaced = item.sourceKey in placedKeysForFocus
                                val livePreview = liveCardPreviewByKey[item.sourceKey]
                                val effectiveMode = when {
                                    item.scope == "MARKET" -> "GLOBAL"
                                    bindFollowFocus -> "FOLLOW_FOCUS"
                                    else -> "PINNED"
                                }
                                val effectivePinSym = if (effectiveMode == "PINNED") focusSymbol else ""

                                TearOffSourceGridCard(
                                    item = item,
                                    focusStockName = focusStockName,
                                    bindFollowFocus = bindFollowFocus,
                                    isTearingOut = isTearingThis,
                                    isAlreadyPlaced = isAlreadyPlaced,
                                    liveHeadline = livePreview?.headline.orEmpty(),
                                    modifier = Modifier.weight(1f),
                                    onLongPressTearOff = {
                                        onBeginTearOffDrag(item, effectiveMode, effectivePinSym)
                                    },
                                    onQuickSpawn = {
                                        onQuickSpawnWidget(item, effectiveMode, effectivePinSym)
                                    },
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TearOffSourceGridCard(
    item: WidgetCatalogItem,
    focusStockName: String,
    bindFollowFocus: Boolean,
    isTearingOut: Boolean,
    isAlreadyPlaced: Boolean,
    liveHeadline: String,
    modifier: Modifier = Modifier,
    onLongPressTearOff: () -> Unit,
    onQuickSpawn: () -> Unit,
) {
    val latestTearOff by rememberUpdatedState(onLongPressTearOff)
    var isHoldingDown by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(13.dp)

    Row(
        modifier = modifier
            .clip(cardShape)
            .background(
                when {
                    isTearingOut -> Color(0x382563EB)
                    isHoldingDown -> Color(0x283B82F6)
                    else -> Color(0xFF2B2C33)
                }
            )
            .border(
                width = if (isTearingOut || isHoldingDown) 1.5.dp else 1.dp,
                color = when {
                    isTearingOut -> Color(0xFF60A5FA)
                    isAlreadyPlaced -> AppColors.accentBlueBorder
                    else -> Color(0x16FFFFFF)
                },
                shape = cardShape,
            )
            .pointerInput(item.sourceKey) {
                val slopPx = 18.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPos = down.position
                    isHoldingDown = true
                    var cancelledOrMoved = false
                    val timedOut = withTimeoutOrNull(250L) {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull()
                            if (ch == null || !ch.pressed) {
                                cancelledOrMoved = true
                                break
                            }
                            if (hypot(ch.position.x - startPos.x, ch.position.y - startPos.y) > slopPx) {
                                cancelledOrMoved = true
                                break
                            }
                        }
                    } == null
                    isHoldingDown = false
                    if (timedOut && !cancelledOrMoved) {
                        latestTearOff()
                    }
                }
            }
            .padding(horizontal = 13.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.title,
                    style = PicoTheme.typography.titleSmall.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = AppColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                EvidenceIdBadge(
                    text = when {
                        isAlreadyPlaced -> "已锚定"
                        item.scope == "MARKET" -> "全市场"
                        bindFollowFocus -> "跟随自选"
                        else -> focusStockName
                    },
                    highlightBlue = isAlreadyPlaced || item.scope == "MARKET",
                )
            }
            Text(
                text = when {
                    isTearingOut -> "↗ 已拔出组件 · 指向墙面或桌面松手磁吸"
                    liveHeadline.isNotBlank() -> liveHeadline
                    else -> "${item.group} · ${item.desc}"
                },
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.2.sp),
                color = if (isTearingOut) AppColors.accentBlueText else AppColors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SleekPillButton(
                label = if (isTearingOut) "拖拽中" else "＋ 投放",
                small = true,
                variant = if (isTearingOut) PillVariant.Primary else PillVariant.Dark,
                onClick = onQuickSpawn,
            )
            Text(
                text = "长按拖出",
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 9.8.sp),
                color = AppColors.textMuted,
            )
        }
    }
}

