package com.aenua.lightsout.xr.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aenua.lightsout.xr.theme.AppColors
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.tween
import java.util.Locale

/**
 * Ultra-subtle hover effect tuned for Apple Stocks Charcoal Dark UI:
 * Replaces PICO OS 6's heavy dark-gray default hover overlay with a soft luminous lift + micro-scale
 * across Eye Gaze, Hand Ray, Controller Ray, and Direct Poke.
 */
fun Modifier.subtleSpatialHover(
    enabled: Boolean = true,
    scaleOnHover: Float = 1.016f,
): Modifier = if (!enabled) {
    this
} else {
    this.spatialHoverEffect { ctx ->
        animation(tween(durationMillis = 140)) {
            scale(scale = if (ctx.isActive) scaleOnHover else 1.0f)
            alpha(if (ctx.isActive) 1.0f else 0.92f)
        }
    }
}

enum class SpatialTopTab(val label: String) {
    WATCHLIST("自选"),
    DEBATE("推演"),
}

/**
 * Refined 5-slot Morandi (莫兰迪低饱和淡雅灰调) accent palette for multi-board dots & subtle active frames:
 * - Slot 0: Morandi Sage Celadon (`#8CA896`, 灰豆绿)
 * - Slot 1: Morandi Misty Slate Blue (`#879EB5`, 雾霾灰蓝)
 * - Slot 2: Morandi Warm Oat Sand (`#C2AE95`, 暖杏燕麦)
 * - Slot 3: Morandi Dusty Ash Mauve (`#A997B2`, 烟熏藕紫)
 * - Slot 4: Morandi Antique Clay Rose (`#BE9CA0`, 干枯玫瑰灰粉)
 */
fun marketScreenAccentColor(colorSlot: Int): Color = when (colorSlot) {
    0 -> Color(0xFF8CA896)
    1 -> Color(0xFF879EB5)
    2 -> Color(0xFFC2AE95)
    3 -> Color(0xFFA997B2)
    else -> Color(0xFFBE9CA0)
}

enum class PillVariant {
    Dark,
    Primary,
    AccentRed,
    BlueSoft,
    AmberSoft,
    DangerSoft,
    Ghost,
}

/**
 * Floating Charcoal-Dark Spatial Top Tab Bar (`[ 自选 | 推演 ]`):
 * - Used via `Augment` directly above `CenterMarketWindow` in both `自选` and `推演` modes
 *   (the 3 cockpit windows remain open and coexist with the `推演` Stage).
 * - Matches the main window's Apple Stocks Charcoal Dark (`#1C1C1E` / `#242426`) palette.
 */
@Composable
fun SpatialDarkTopTabBar(
    activeTab: SpatialTopTab,
    onSelectTab: (SpatialTopTab) -> Unit,
    modifier: Modifier = Modifier,
    isDebateRunning: Boolean = false,
    triggerOnPressDown: Boolean = false,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    // 32.dp matches PICO OS 6 Augment(cornerRadius = 32.dp, enableMaterialBackground = false) 1:1
    val barShape = RoundedCornerShape(32.dp)
    val latestOnSelectTab by rememberUpdatedState(onSelectTab)
    Row(
        modifier = modifier
            .clip(barShape)
            .background(Color(0xF81C1C1E))
            .border(1.dp, AppColors.borderStrong, barShape)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SpatialTopTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val pillShape = RoundedCornerShape(25.dp)
            Row(
                modifier = Modifier
                    .clip(pillShape)
                    .background(if (selected) Color(0xFF3E3E44) else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(1.dp, Color(0x38FFFFFF), pillShape)
                        else Modifier
                    )
                    .subtleSpatialHover()
                    .then(
                        if (triggerOnPressDown) {
                            Modifier.pointerInput(tab) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    latestOnSelectTab(tab)
                                    waitForUpOrCancellation()?.consume()
                                }
                            }
                        } else {
                            Modifier.clickable { latestOnSelectTab(tab) }
                        }
                    )
                    .padding(horizontal = 28.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val iconTint = if (selected) AppColors.textPrimary else AppColors.textSecondary
                SpatialTopTabIcon(tab = tab, tint = iconTint)
                Text(
                    text = tab.label,
                    style = PicoTheme.typography.labelLarge.copy(
                        fontSize = 16.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = iconTint,
                    maxLines = 1,
                )
                if (tab == SpatialTopTab.DEBATE && isDebateRunning) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(AppColors.accentBlue)
                    )
                }
            }
        }

        if (trailingContent != null) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 5.dp)
                    .width(1.dp)
                    .height(22.dp)
                    .background(AppColors.borderMedium)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = trailingContent,
            )
        }
    }
}

@Composable
private fun SpatialTopTabIcon(tab: SpatialTopTab, tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val sw = 1.65.dp.toPx()
        when (tab) {
            SpatialTopTab.WATCHLIST -> {
                // Crisp rising trend-line + bars icon for `自选`
                val barW = size.width * 0.16f
                val baseY = size.height * 0.88f
                drawRoundRect(
                    color = tint.copy(alpha = 0.55f),
                    topLeft = Offset(size.width * 0.10f, size.height * 0.60f),
                    size = Size(barW, baseY - size.height * 0.60f),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                )
                drawRoundRect(
                    color = tint.copy(alpha = 0.72f),
                    topLeft = Offset(size.width * 0.42f, size.height * 0.44f),
                    size = Size(barW, baseY - size.height * 0.44f),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.74f, size.height * 0.24f),
                    size = Size(barW, baseY - size.height * 0.24f),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                )
                val trend = Path().apply {
                    moveTo(size.width * 0.10f, size.height * 0.42f)
                    lineTo(size.width * 0.44f, size.height * 0.26f)
                    lineTo(size.width * 0.62f, size.height * 0.34f)
                    lineTo(size.width * 0.88f, size.height * 0.10f)
                }
                drawPath(
                    path = trend,
                    color = tint,
                    style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            SpatialTopTab.DEBATE -> {
                // Crisp 4-point AI spark + subtle star icon for `推演`
                val cx = size.width * 0.46f
                val cy = size.height * 0.50f
                val outer = size.minDimension * 0.42f
                val inner = outer * 0.26f
                val spark = Path().apply {
                    moveTo(cx, cy - outer)
                    quadraticTo(cx, cy - inner, cx + outer, cy)
                    quadraticTo(cx + inner, cy, cx, cy + outer)
                    quadraticTo(cx, cy + inner, cx - outer, cy)
                    quadraticTo(cx - inner, cy, cx, cy - outer)
                    close()
                }
                drawPath(path = spark, color = tint)
                // Small secondary accent star at top-right
                val sx = size.width * 0.82f
                val sy = size.height * 0.20f
                val sr = size.minDimension * 0.12f
                drawLine(tint, Offset(sx - sr, sy), Offset(sx + sr, sy), strokeWidth = 1.3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(sx, sy - sr), Offset(sx, sy + sr), strokeWidth = 1.3.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

/**
 * Root Apple Stocks Charcoal Dark Window Shell (`#1C1C1E` or `#242426`),
 * matched 1:1 to PICO OS 6's mandatory system `32.dp` Planar `WindowContainer` corner clip
 * so borders and inner surfaces are never sliced or misaligned at the four corners.
 */
@Composable
fun AppleDarkWindowShell(
    backgroundColor: Color = AppColors.bgCanvas,
    cornerRadius: Dp = 32.dp,
    borderColor: Color = AppColors.borderMedium,
    borderWidth: Dp = 1.dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(shape)
            .background(backgroundColor)
            .border(borderWidth, borderColor, shape),
        content = content,
    )
}

/**
 * Exact `.pct-pill` from `styles.css` (`border-radius: 6px`, matte `#9B2C2C` up / `#1F7A4C` down / `#4A4A4F` flat).
 */
@Composable
fun PctPill(
    pctValue: Double?,
    customText: String? = null,
    compact: Boolean = false,
) {
    val text = customText ?: if (pctValue == null) "--" else String.format(Locale.US, "%+.2f%%", pctValue)
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = if (compact) 64.dp else 80.dp)
            .clip(shape)
            .background(AppColors.pctPillBg(pctValue))
            .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 3.dp else 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = PicoTheme.typography.labelMedium.copy(
                fontSize = if (compact) 12.sp else 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
            ),
            color = AppColors.pctPillFg(pctValue),
            maxLines = 1,
        )
    }
}

/**
 * Exact `.pill-btn` from `styles.css` (`7.dp` rounded rectangle, sleek dark `#2F2F33` or `#F5F5F7` primary).
 */
@Composable
fun SleekPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: PillVariant = PillVariant.Dark,
    small: Boolean = false,
    capsule: Boolean = false,
    enabled: Boolean = true,
    leadingDotColor: Color? = null,
) {
    val shape = if (capsule) RoundedCornerShape(999.dp) else RoundedCornerShape(7.dp)
    val bg = when (variant) {
        PillVariant.Dark -> AppColors.bgPillDark
        PillVariant.Primary -> AppColors.textPrimary
        PillVariant.AccentRed -> AppColors.bullPillBg
        PillVariant.BlueSoft -> AppColors.accentBlueSoft
        PillVariant.AmberSoft -> AppColors.warnAmberSoft
        PillVariant.DangerSoft -> AppColors.bullRedSoft
        PillVariant.Ghost -> Color(0x0AFFFFFF)
    }
    val borderColor = when (variant) {
        PillVariant.Dark -> AppColors.borderSubtle
        PillVariant.Primary -> Color.Transparent
        PillVariant.AccentRed -> AppColors.bullRedBorder
        PillVariant.BlueSoft -> AppColors.accentBlueBorder
        PillVariant.AmberSoft -> AppColors.warnAmberBorder
        PillVariant.DangerSoft -> AppColors.bullRedBorder
        PillVariant.Ghost -> AppColors.borderSubtle
    }
    val fg = when (variant) {
        PillVariant.Dark -> AppColors.textPrimary
        PillVariant.Primary -> AppColors.bgCanvas
        PillVariant.AccentRed -> AppColors.bullPillText
        PillVariant.BlueSoft -> AppColors.accentBlueText
        PillVariant.AmberSoft -> AppColors.amberEditorialTitle
        PillVariant.DangerSoft -> AppColors.bullEditorialTitle
        PillVariant.Ghost -> AppColors.textSecondary
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(if (enabled) bg else bg.copy(alpha = 0.45f))
            .then(if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .subtleSpatialHover(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(
                horizontal = if (small) 11.dp else 14.dp,
                vertical = if (small) 5.dp else 7.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (leadingDotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(leadingDotColor)
            )
        }
        Text(
            text = label,
            style = PicoTheme.typography.labelMedium.copy(
                fontSize = if (small) 12.sp else 13.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (enabled) fg else fg.copy(alpha = 0.45f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Exact `.rail-icon-btn` / `.hero-icon-btn` / `.win-btn` (`30×30.dp`, `8.dp` radius, quiet translucent dark border).
 */
@Composable
fun IconSquareBtn(
    glyph: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    active: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(8.dp)
    val bg = when {
        danger && active -> AppColors.bullRedSoft
        active -> AppColors.bgCardActive
        else -> Color(0x0DFFFFFF)
    }
    val border = when {
        danger -> AppColors.bullRedBorder.copy(alpha = 0.4f)
        active -> AppColors.borderStrong
        else -> AppColors.borderSubtle
    }
    val fg = when {
        danger -> AppColors.bullEditorialTitle
        active -> AppColors.textPrimary
        else -> AppColors.textSecondary
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .subtleSpatialHover(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = glyph,
            style = PicoTheme.typography.labelMedium.copy(
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (enabled) fg else fg.copy(alpha = 0.35f),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/**
 * Exact `.seg-group` & `.seg-btn` from `styles.css` (`#1D1D1F` outer capsule, `#424247` active pill).
 * Supports both direct click and horizontal drag-scrubbing across segments in XR.
 */
@Composable
fun CapsuleSegGroup(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    equalWidth: Boolean = false,
) {
    val outerShape = RoundedCornerShape(999.dp)
    var totalWidthPx by remember { mutableFloatStateOf(1f) }
    val currentOnSelect by rememberUpdatedState(onSelect)

    Row(
        modifier = modifier
            .then(if (equalWidth) Modifier.fillMaxWidth() else Modifier)
            .onSizeChanged { totalWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(options.size) {
                if (options.size > 1) {
                    var dragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> dragX = offset.x },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dragX += dragAmount
                            val idx = ((dragX / totalWidthPx) * options.size)
                                .toInt()
                                .coerceIn(0, options.size - 1)
                            currentOnSelect(idx)
                        },
                    )
                }
            }
            .clip(outerShape)
            .background(AppColors.bgInput)
            .border(1.dp, AppColors.borderSubtle, outerShape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val isActive = idx == selectedIndex
            val itemShape = RoundedCornerShape(999.dp)
            Box(
                modifier = Modifier
                    .then(if (equalWidth) Modifier.weight(1f) else Modifier)
                    .clip(itemShape)
                    .background(if (isActive) AppColors.bgCardActive else Color.Transparent)
                    .subtleSpatialHover()
                    .clickable { onSelect(idx) }
                    .padding(horizontal = if (equalWidth) 6.dp else 11.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = PicoTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (isActive) AppColors.textPrimary else AppColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Exact `.compact-strip-row` (`关键指标` / `我的持仓` condensed single-row strip with `10.5.sp` key above `12.5.sp` value).
 */
@Composable
fun CompactMetricStripRow(
    title: String,
    items: List<Triple<String, String, Color>>,
    modifier: Modifier = Modifier,
    bottomBorder: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        EditorialHairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = title,
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = AppColors.textSecondary,
                modifier = Modifier.width(62.dp),
                maxLines = 1,
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items.forEach { (k, v, c) ->
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = k,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                            color = AppColors.textMuted,
                            maxLines = 1,
                        )
                        Text(
                            text = v,
                            style = PicoTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = c,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (trailing != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    content = trailing,
                )
            }
        }
        if (bottomBorder) {
            EditorialHairline()
        }
    }
}

@Composable
fun EditorialHairline(color: Color = AppColors.borderSubtle) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color)
    )
}

/**
 * Exact `.ev-tag` outline badge for `[raw_id]` factual citations inside Editorial Dossier views.
 */
@Composable
fun EvidenceIdBadge(text: String, highlightBlue: Boolean = false) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (highlightBlue) Color(0x1760A5FA) else Color.Transparent)
            .border(
                1.dp,
                if (highlightBlue) Color(0x3360A5FA) else Color(0x1AFFFFFF),
                shape,
            )
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            ),
            color = if (highlightBlue) AppColors.accentBlueText else AppColors.textSecondary,
            maxLines = 1,
        )
    }
}

/**
 * Top gradient banner brush matching `.pred-card-banner.bullish / .bearish / .neutral` in `styles.css`.
 */
fun playingCardBannerBrush(tone: String): Brush = when (tone.lowercase()) {
    "bull", "bullish", "up" -> Brush.verticalGradient(
        0.0f to Color(0x3DE25352),
        0.65f to Color(0x14E25352),
        1.0f to Color(0x00E25352),
    )
    "bear", "bearish", "down" -> Brush.verticalGradient(
        0.0f to Color(0x382EB86B),
        0.65f to Color(0x122EB86B),
        1.0f to Color(0x002EB86B),
    )
    "warn", "neutral" -> Brush.verticalGradient(
        0.0f to Color(0x38F5A623),
        0.65f to Color(0x12F5A623),
        1.0f to Color(0x00F5A623),
    )
    else -> Brush.verticalGradient(
        0.0f to Color(0x3860A5FA),
        0.65f to Color(0x1260A5FA),
        1.0f to Color(0x0060A5FA),
    )
}
