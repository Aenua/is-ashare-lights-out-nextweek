package com.aenua.lightsout.xr.ui.stage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aenua.lightsout.xr.model.DebateRunSnap
import com.aenua.lightsout.xr.model.NearStageState
import com.aenua.lightsout.xr.model.VersionMeta
import com.aenua.lightsout.xr.theme.AppColors
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.min

// Exact 1:1 Desktop `.pred-card` proportions (`174 × 228 px`, `border-radius: 14px`, tight `10.dp` gap)
internal val DESKTOP_CARD_WIDTH = 176.dp
internal val DESKTOP_CARD_HEIGHT = 230.dp
internal val DESKTOP_CARD_GAP = 10.dp
internal val DESKTOP_CARD_RADIUS = 14.dp
private val DECK_OUTER_FIXED_WIDTH = 1136.dp  // Immutable outer Dialog width (0 `PXR-HWUI: Resize` frames!)
private val DECK_OUTER_FIXED_HEIGHT = 278.dp  // Immutable outer Dialog height (28dp header + 8dp gap + 230dp cards + 12dp hover room)
private val DECK_MAX_VIEWPORT_WIDTH = 1106.dp // 6 cards side-by-side (`6 * 176 + 5 * 10 = 1106.dp`)

private val EditorialEaseOut = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

private fun fmtPctSigned(v: Double?): String =
    if (v == null) "--" else String.format(Locale.US, "%+.2f%%", v)

private fun fmtPriceWithCurrency(v: Double?, symbol: String): String {
    if (v == null) return "--"
    val ccy = if (symbol.length == 5 && symbol.startsWith("0")) "HK$" else "¥"
    return "$ccy${String.format(Locale.US, "%.2f", v)}"
}

private fun fmtClockMmSs(startEpochMs: Long, nowMs: Long): String {
    if (startEpochMs <= 0L) return "00:01"
    val sec = ((nowMs - startEpochMs) / 1000L).coerceAtLeast(1L)
    return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)
}

/**
 * Floating Shared-Space Desktop Prediction Card Row (`#stock-prediction-grid` 1:1 SpatialUI Port):
 * - Frameless floating cards: ZERO turntable base, ZERO container tray/pedestal, ZERO left/right paging buttons.
 * - Flat side-by-side row (`10.dp` tight gap):
 *   `[ + 发起推演卡 ]`  `[ (推演中液态卡) ]`  `[ 第1个记录卡 ]`  `[ 第2个记录卡 ]`  `[ 第3个记录卡 ]` ...
 * - Unstacked history: every historical prediction record (`nearStage.versions`) is rendered as its own flat card
 *   with full unobstructed verdict, expected range, S/R levels, and desktop SVG-style footer buttons.
 * - Sleek top-right `✕` close button closes the floating card deck cleanly back to unobstructed `自选` view.
 * - Fixed outer `1136 × 278 dp` `Dialog` bounds guarantee `0` `PXR-HWUI: Resize` convulsions on PICO OS 6.
 */
@Composable
fun SpatialDebateCarouselScreen(
    focusSymbol: String,
    focusStockName: String,
    nearStage: NearStageState?,
    activeRun: DebateRunSnap?,
    busyActionLabel: String?,
    selectedReportPredId: Int?,
    onStartDebate: (String) -> Unit,
    onOpenPredictionReport: (Int) -> Unit,
    onOpenLiveRunPopup: (Int?) -> Unit,
    onDismissFailedRun: (Int) -> Unit,
    onTriggerMidweekCheck: (Int) -> Unit,
    onTriggerWeekendReview: (Int) -> Unit,
    onCloseWorkbench: () -> Unit,
) {
    val density = LocalDensity.current.density
    val scrollState = rememberScrollState()
    var customFocusTag by remember(focusSymbol) { mutableStateOf("") }
    var showFocusPresets by remember(focusSymbol) { mutableStateOf(false) }

    val isRunning = activeRun?.status == "RUNNING"
    val failedRuns = remember(nearStage?.failedRuns, activeRun) {
        nearStage?.failedRuns.orEmpty()
            .filterNot { activeRun != null && activeRun.id == it.id }
            .take(2)
    }
    // Strictly flat chronological list (newest first) — NEVER stacked into week piles!
    val flatHistoryVersions = remember(nearStage?.versions) {
        nearStage?.versions.orEmpty()
    }

    val visibleCardCount = remember(activeRun != null, failedRuns.size, flatHistoryVersions.size) {
        val dynamicCount = (if (activeRun != null) 1 else 0) + failedRuns.size + flatHistoryVersions.size
        // Always at least 2 slots (`+` Launch Card + either dynamic cards or 1 compact empty placeholder card)
        1 + dynamicCount.coerceAtLeast(1)
    }
    val naturalRowWidthDp = remember(visibleCardCount) {
        val count = min(visibleCardCount, 6)
        (DESKTOP_CARD_WIDTH * count) + (DESKTOP_CARD_GAP * (count - 1).coerceAtLeast(0))
    }

    // Subtle, clean micro-transition when switching stocks in Left Watchlist while `推演` is open
    val stockSwitchAnim = remember { Animatable(1f) }
    var prevRenderedSymbol by remember { mutableStateOf(focusSymbol) }
    LaunchedEffect(focusSymbol) {
        if (focusSymbol != prevRenderedSymbol) {
            prevRenderedSymbol = focusSymbol
            scrollState.scrollTo(0)
            stockSwitchAnim.snapTo(0f)
            stockSwitchAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 170, easing = EditorialEaseOut),
            )
        }
    }

    Box(
        modifier = Modifier.size(width = DECK_OUTER_FIXED_WIDTH, height = DECK_OUTER_FIXED_HEIGHT),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(naturalRowWidthDp.coerceAtMost(DECK_MAX_VIEWPORT_WIDTH))
                .graphicsLayer {
                    val t = stockSwitchAnim.value
                    alpha = 0.72f + 0.28f * t
                    translationX = (1f - t) * 8f * density
                },
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // 1. Minimal Floating Micro-Header (100% transparent background — NO tray/bar; stock pill on left, `✕` close on right)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Compact stock context pill synced with Left Watchlist
                    Row(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xF2232429))
                            .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(999.dp))
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isRunning) AppColors.accentBlue else Color(0xFF8CA896))
                        )
                        Text(
                            text = "$focusStockName · $focusSymbol",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AppColors.textPrimary,
                            maxLines = 1,
                        )
                    }

                    // Inline focus preset chips (toggled cleanly by tapping `关注焦点` on the `+` card)
                    AnimatedVisibility(
                        visible = showFocusPresets,
                        enter = fadeIn(tween(140)) + expandHorizontally(tween(160, easing = EditorialEaseOut)),
                        exit = fadeOut(tween(110)) + shrinkHorizontally(tween(130, easing = EditorialEaseOut)),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf("业绩催化", "主力资金", "解禁排雷", "技术突破").forEach { preset ->
                                val selected = customFocusTag == preset
                                val chipShape = RoundedCornerShape(999.dp)
                                Box(
                                    modifier = Modifier
                                        .height(24.dp)
                                        .clip(chipShape)
                                        .background(if (selected) Color(0xFF283A58) else Color(0xED24252B))
                                        .border(
                                            1.dp,
                                            if (selected) Color(0x8093C5FD) else Color(0x24FFFFFF),
                                            chipShape,
                                        )
                                        .clickable {
                                            customFocusTag = if (selected) "" else preset
                                            showFocusPresets = false
                                        }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = preset,
                                        style = PicoTheme.typography.bodyTiny.copy(
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = if (selected) Color(0xFFBFDBFE) else AppColors.textSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                // Crisp circular `✕` button to close the floating 推演卡片 deck
                FloatingCloseDeckButton(onClick = onCloseWorkbench)
            }

            // 2. Single Flat Side-by-Side Row of 1:1 Desktop `.pred-card`s (`10.dp` gap, NO base, NO left/right arrows)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DESKTOP_CARD_HEIGHT + 6.dp) // +6.dp vertical headroom for `-2.5.dp` hover lift without clipping
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(DESKTOP_CARD_GAP),
                verticalAlignment = Alignment.Bottom,
            ) {
                // Slot 0: `.pred-launch-card` (sits side-by-side right next to the 1st record card!)
                key("launch_$focusSymbol") {
                    FlatDesktopLaunchCard(
                        isRunning = isRunning,
                        focusTag = customFocusTag,
                        onStartDebate = {
                            if (!isRunning) {
                                showFocusPresets = false
                                onStartDebate(customFocusTag)
                            }
                        },
                        onToggleFocusPresets = {
                            if (!isRunning) {
                                showFocusPresets = !showFocusPresets
                            }
                        },
                    )
                }

                // Active Running / Completed-Transition / Failed Run Card (`.pred-running-card`)
                if (activeRun != null) {
                    key("run_${activeRun.symbol}_${activeRun.id.coerceAtLeast(0)}") {
                        FlatDesktopRunningCard(
                            run = activeRun,
                            doneRatingTone = nearStage?.lightsRating?.let { AppColors.ratingTone(it) },
                            onClick = { onOpenLiveRunPopup(activeRun.id.takeIf { it > 0 }) },
                            onDismiss = if (activeRun.status == "FAILED") {
                                { onDismissFailedRun(activeRun.id) }
                            } else null,
                        )
                    }
                }

                // Persisted Failed Run Cards
                failedRuns.forEach { fr ->
                    key("failed_${fr.id}") {
                        FlatDesktopRunningCard(
                            run = fr,
                            doneRatingTone = null,
                            onClick = { onOpenLiveRunPopup(fr.id) },
                            onDismiss = { onDismissFailedRun(fr.id) },
                        )
                    }
                }

                // Flat Unstacked Completed History Cards (`.pred-history-card`)
                if (flatHistoryVersions.isNotEmpty()) {
                    flatHistoryVersions.forEach { ver ->
                        key("hist_${ver.id}") {
                            val isScanningThis = !busyActionLabel.isNullOrBlank() &&
                                nearStage?.selectedPredictionId == ver.id
                            FlatDesktopHistoryCard(
                                symbol = focusSymbol,
                                ver = ver,
                                isSelectedReport = selectedReportPredId == ver.id,
                                isScanning = isScanningThis,
                                scanningLabel = busyActionLabel.orEmpty(),
                                onOpenReport = { onOpenPredictionReport(ver.id) },
                                onQuickMidweekCheck = { onTriggerMidweekCheck(ver.id) },
                                onQuickReviseDebate = {
                                    if (!isRunning) onStartDebate("周中增量重推")
                                },
                                onQuickWeekendReview = { onTriggerWeekendReview(ver.id) },
                            )
                        }
                    }
                } else if (activeRun == null && failedRuns.isEmpty()) {
                    key("empty_$focusSymbol") {
                        FlatDesktopEmptyPlaceholderCard()
                    }
                }
            }
        }
    }
}

@Composable
internal fun FloatingCloseDeckButton(onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.93f
            isHovered -> 1.06f
            else -> 1.0f
        },
        animationSpec = tween(140, easing = EditorialEaseOut),
        label = "closeBtnScale",
    )

    Box(
        modifier = Modifier
            .size(28.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(if (isHovered || isPressed) Color(0xF8383940) else Color(0xF025262B))
            .border(
                1.dp,
                if (isHovered || isPressed) Color(0x52FFFFFF) else Color(0x28FFFFFF),
                CircleShape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = "关闭推演卡片" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(11.dp)) {
            val pad = 1.6.dp.toPx()
            val sw = 1.7.dp.toPx()
            val col = if (isHovered || isPressed) Color.White else Color(0xD9EBEBF5)
            drawLine(col, Offset(pad, pad), Offset(size.width - pad, size.height - pad), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(col, Offset(size.width - pad, pad), Offset(pad, size.height - pad), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

/**
 * 1:1 Port of Desktop `.pred-launch-card` (`src/app/static/styles.css` lines 2516-2608, 3069-3097):
 * - Same `176 × 230 dp` playing-card silhouette & `14.dp` corner radius as history cards.
 * - Centered `50.dp` `.pred-plus-icon` circle (rotates 90° smoothly on hover; spins calmly with halo pulse while running).
 * - Bottom `.pred-focus-trigger` capsule with crisp vector pencil icon.
 */
@Composable
internal fun FlatDesktopLaunchCard(
    isRunning: Boolean,
    focusTag: String,
    onStartDebate: () -> Unit,
    onToggleFocusPresets: () -> Unit,
    isCenterFocus: Boolean = false,
    interactive: Boolean = true,
) {
    val density = LocalDensity.current.density
    val cardInteraction = remember { MutableInteractionSource() }
    val rawHovered by cardInteraction.collectIsHoveredAsState()
    val rawPressed by cardInteraction.collectIsPressedAsState()
    val isHovered = interactive && rawHovered
    val isPressed = interactive && rawPressed

    val hoverLiftPx by animateFloatAsState(
        targetValue = if (isHovered && !isRunning && !isPressed) -2.5f * density else 0f,
        animationSpec = tween(160, easing = EditorialEaseOut),
        label = "launchLift",
    )
    val cardScale by animateFloatAsState(
        targetValue = if (isPressed && !isRunning) 0.975f else 1.0f,
        animationSpec = tween(110, easing = EditorialEaseOut),
        label = "launchPress",
    )
    val plusCircleScale by animateFloatAsState(
        targetValue = if ((isHovered || isPressed) && !isRunning) 1.07f else 1.0f,
        animationSpec = tween(200, easing = EditorialEaseOut),
        label = "plusCircleScale",
    )
    val plusHoverRot by animateFloatAsState(
        targetValue = if ((isHovered || isPressed) && !isRunning) 90f else 0f,
        animationSpec = tween(240, easing = EditorialEaseOut),
        label = "plusRot90",
    )

    val infinite = rememberInfiniteTransition(label = "launchRunAnim")
    val spinDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "launchSpin",
    )
    val haloPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2000, easing = EditorialEaseOut), RepeatMode.Restart),
        label = "launchHalo",
    )

    val shape = RoundedCornerShape(DESKTOP_CARD_RADIUS)
    val bgBrush = Brush.linearGradient(
        colors = if (isHovered && !isRunning) {
            listOf(Color(0xFF2D333F), Color(0xFF24262C))
        } else {
            listOf(Color(0xFF272B33), Color(0xFF212227))
        },
        start = Offset.Zero,
        end = Offset(360f, 480f),
    )
    val borderColor = when {
        isRunning -> Color(0x5993C5FD)
        isHovered -> Color(0x5793C5FD)
        isCenterFocus -> Color(0x4793C5FD)
        else -> Color(0x26FFFFFF)
    }

    Column(
        modifier = Modifier
            .size(width = DESKTOP_CARD_WIDTH, height = DESKTOP_CARD_HEIGHT)
            .graphicsLayer {
                translationY = hoverLiftPx
                scaleX = cardScale
                scaleY = cardScale
            }
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, borderColor, shape)
            .then(
                if (interactive) {
                    Modifier.clickable(
                        interactionSource = cardInteraction,
                        indication = null,
                        enabled = !isRunning,
                        onClick = onStartDebate,
                    )
                } else {
                    Modifier
                }
            )
            .semantics { contentDescription = if (interactive) "发起新推演" else "推演起始卡" }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        // `.pred-launch-center`
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .graphicsLayer {
                        scaleX = plusCircleScale
                        scaleY = plusCircleScale
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width * 0.5f, size.height * 0.5f)
                    val baseR = 25.dp.toPx()
                    if (isRunning) {
                        val pulseR = baseR + 10.dp.toPx() * haloPhase
                        val pulseA = (0.38f * (1f - haloPhase)).coerceIn(0f, 0.38f)
                        drawCircle(
                            color = Color(0xFF60A5FA).copy(alpha = pulseA),
                            radius = pulseR,
                            center = center,
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                    drawCircle(
                        color = when {
                            isRunning -> Color(0x2960A5FA)
                            isHovered || isPressed -> Color(0x2993C5FD)
                            else -> Color(0x10FFFFFF)
                        },
                        radius = baseR,
                        center = center,
                    )
                    drawCircle(
                        color = when {
                            isRunning -> Color(0x7393C5FD)
                            isHovered || isPressed -> Color(0x6193C5FD)
                            else -> Color(0x20FFFFFF)
                        },
                        radius = baseR,
                        center = center,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }

                val rot = if (isRunning) spinDeg else plusHoverRot
                Canvas(
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { rotationZ = rot },
                ) {
                    val c = Offset(size.width * 0.5f, size.height * 0.5f)
                    val arm = 6.5.dp.toPx()
                    val col = if (isRunning || isHovered || isPressed) Color.White else Color(0xC7F5F5F7)
                    val sw = 1.7.dp.toPx()
                    drawLine(col, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(col, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = sw, cap = StrokeCap.Round)
                }
            }

            if (isRunning) {
                Text(
                    text = "推演中",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = Color(0xB3EBEBF5),
                )
            }
        }

        // `.pred-focus-trigger`
        if (interactive || focusTag.isNotBlank()) {
        val hasFocus = focusTag.isNotBlank()
        val focusInteraction = remember { MutableInteractionSource() }
        val rawFocusHovered by focusInteraction.collectIsHoveredAsState()
        val focusHovered = interactive && rawFocusHovered
        val pillShape = RoundedCornerShape(999.dp)
        Row(
            modifier = Modifier
                .height(24.dp)
                .clip(pillShape)
                .background(
                    when {
                        hasFocus -> Color(0x2660A5FA)
                        focusHovered -> Color(0x1FFFFFFF)
                        else -> Color(0x0BFFFFFF)
                    }
                )
                .border(
                    1.dp,
                    when {
                        hasFocus -> Color(0x5760A5FA)
                        focusHovered -> Color(0x33FFFFFF)
                        else -> Color(0x1AFFFFFF)
                    },
                    pillShape,
                )
                .then(
                    if (interactive) {
                        Modifier.clickable(
                            interactionSource = focusInteraction,
                            indication = null,
                            enabled = !isRunning,
                            onClick = onToggleFocusPresets,
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val fg = when {
                hasFocus -> Color(0xFF93C5FD)
                focusHovered -> AppColors.textPrimary
                else -> Color(0x8FEBEBF5)
            }
            // Crisp SVG pencil icon (`11 × 11 dp`)
            Canvas(modifier = Modifier.size(10.5.dp)) {
                val sw = 1.3.dp.toPx()
                val w = size.width
                val h = size.height
                drawLine(fg, Offset(w * 0.50f, h * 0.86f), Offset(w * 0.90f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
                val path = Path().apply {
                    moveTo(w * 0.68f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.32f)
                    lineTo(w * 0.30f, h * 0.86f)
                    lineTo(w * 0.12f, h * 0.88f)
                    lineTo(w * 0.14f, h * 0.70f)
                    close()
                }
                drawPath(path, color = fg, style = Stroke(width = sw, join = StrokeJoin.Round))
            }
            Text(
                text = if (hasFocus) focusTag else "关注焦点",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        } else {
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}

/**
 * 1:1 Port of Desktop `.pred-running-card` (`src/app/static/styles.css` lines 2627-2838):
 * - Clean rising liquid fill layer, `2.dp` luminous top water crest, pulsing radar dot, tabular `${pct}%`,
 *   current stage label, live `已用时 MM:SS` timer, and top-right `✕` dismiss on failed runs.
 */
@Composable
internal fun FlatDesktopRunningCard(
    run: DebateRunSnap,
    doneRatingTone: String?,
    onClick: () -> Unit,
    onDismiss: (() -> Unit)?,
    isCenterFocus: Boolean = false,
    interactive: Boolean = true,
) {
    val density = LocalDensity.current.density
    val isError = run.status == "FAILED"
    val isDone = run.status == "COMPLETED"
    val pct = run.progressPct.coerceIn(4, 100)

    val enterAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enterAnim.animateTo(1f, animationSpec = tween(240, easing = EditorialEaseOut))
    }

    val fillFrac by animateFloatAsState(
        targetValue = (pct / 100f).coerceIn(0.05f, 1f),
        animationSpec = tween(650, easing = EditorialEaseOut),
        label = "runFillHeight",
    )

    val infinite = rememberInfiniteTransition(label = "runCardPulse")
    val pingPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = EditorialEaseOut), RepeatMode.Restart),
        label = "orbitPing",
    )
    val shimmerPhase by infinite.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(2400, easing = EditorialEaseOut), RepeatMode.Restart),
        label = "waterShimmer",
    )

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(run.status, run.startedAtEpochMs) {
        if (run.status == "RUNNING") {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val rawHovered by interactionSource.collectIsHoveredAsState()
    val rawPressed by interactionSource.collectIsPressedAsState()
    val isHovered = interactive && rawHovered
    val isPressed = interactive && rawPressed

    val hoverLiftPx by animateFloatAsState(
        targetValue = if (isHovered && !isPressed) -2.5f * density else 0f,
        animationSpec = tween(160, easing = EditorialEaseOut),
        label = "runLift",
    )

    val shape = RoundedCornerShape(DESKTOP_CARD_RADIUS)
    val borderCol = when {
        isError -> if (isHovered) Color(0x8FE25352) else Color(0x57E25352)
        isDone && doneRatingTone == "bull" -> AppColors.bullRedBorder
        isDone && doneRatingTone == "bear" -> AppColors.bearGreenBorder
        isHovered || isCenterFocus -> Color(0x7093C5FD)
        else -> Color(0x3D93C5FD)
    }

    val fillColors = when {
        isError -> listOf(Color(0x57E25352), Color(0x29E25352))
        isDone && doneRatingTone == "bull" -> listOf(Color(0x61E25352), Color(0x2EE25352))
        isDone && doneRatingTone == "bear" -> listOf(Color(0x5C2EB86B), Color(0x2B2EB86B))
        isDone -> listOf(Color(0x5CF5A623), Color(0x29F5A623))
        else -> listOf(Color(0x5760A5FA), Color(0x383B82F6), Color(0x292563EB))
    }
    val crestColors = when {
        isError -> listOf(Color(0x40FCA5A5), Color(0xD9FCA5A5), Color(0x40FCA5A5))
        isDone && doneRatingTone == "bull" -> listOf(Color(0x4DFCA5A5), Color(0xF2FDA4AF), Color(0x4DFCA5A5))
        isDone && doneRatingTone == "bear" -> listOf(Color(0x4D6EE7B7), Color(0xF26EE7B7), Color(0x4D6EE7B7))
        isDone -> listOf(Color(0x4DFCD34D), Color(0xF2FCD34D), Color(0x4DFCD34D))
        else -> listOf(Color(0x4093C5FD), Color(0xF2BFDBFE), Color(0x4093C5FD))
    }

    Box(
        modifier = Modifier
            .size(width = DESKTOP_CARD_WIDTH, height = DESKTOP_CARD_HEIGHT)
            .graphicsLayer {
                val p = enterAnim.value
                alpha = p
                val baseS = 0.95f + 0.05f * p
                val s = if (isPressed) baseS * 0.98f else baseS
                scaleX = s
                scaleY = s
                translationY = (1f - p) * 8f * density + hoverLiftPx
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF292B33), Color(0xFF202228))))
            .border(1.dp, borderCol, shape)
            .then(
                if (interactive) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                }
            ),
    ) {
        // `.pred-fill-layer`
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(fillFrac)
                .background(Brush.verticalGradient(fillColors)),
        ) {
            if (!isError) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val bandW = size.width * 0.6f
                    val x0 = shimmerPhase * size.width
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Transparent, Color(0x1AFFFFFF), Color.Transparent),
                            start = Offset(x0 - bandW, 0f),
                            end = Offset(x0 + bandW, size.height * 0.4f),
                        )
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Brush.horizontalGradient(crestColors))
            )
        }

        // `.pred-run-fg`
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(13.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(modifier = Modifier.size(13.dp), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val c = Offset(size.width * 0.5f, size.height * 0.5f)
                            val r = 3.2.dp.toPx()
                            if (!isError) {
                                val ringR = r * (0.85f + 1.25f * pingPhase)
                                val ringA = (0.85f * (1f - pingPhase)).coerceIn(0f, 0.85f)
                                drawCircle(
                                    color = Color(0xFF93C5FD).copy(alpha = ringA),
                                    radius = ringR,
                                    center = c,
                                    style = Stroke(width = 1.3.dp.toPx()),
                                )
                            }
                            drawCircle(
                                color = if (isError) Color(0xFFF87171) else Color(0xFF60A5FA),
                                radius = r,
                                center = c,
                            )
                        }
                    }
                    Text(
                        text = when {
                            isError -> "推演中断"
                            isDone -> "推演完成"
                            else -> "推演中"
                        },
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (isError) Color(0xFFFCA5A5) else Color(0xFFBFDBFE),
                    )
                }

                if (onDismiss != null && interactive) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x16FFFFFF))
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(8.5.dp)) {
                            val pad = 1.dp.toPx()
                            val sw = 1.4.dp.toPx()
                            drawLine(Color(0xBFEBEBF5), Offset(pad, pad), Offset(size.width - pad, size.height - pad), strokeWidth = sw, cap = StrokeCap.Round)
                            drawLine(Color(0xBFEBEBF5), Offset(size.width - pad, pad), Offset(pad, size.height - pad), strokeWidth = sw, cap = StrokeCap.Round)
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "${pct}%",
                    style = PicoTheme.typography.displaySmall.copy(
                        fontSize = 29.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color.White,
                )
                Text(
                    text = run.currentStep.ifBlank { if (isError) "推演中断" else "推演中" },
                    style = PicoTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color(0xE6F5F5F7),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subTxt = when {
                    isError -> run.errorMessage.ifBlank { "点击查看详细报错日志" }
                    run.startedAtEpochMs > 0L -> "已用时 ${fmtClockMmSs(run.startedAtEpochMs, nowMs)}"
                    run.startedAt.isNotBlank() -> run.startedAt.replace("T", " ").takeLast(11)
                    else -> "45 源独立盲测中"
                }
                Text(
                    text = subTxt,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0x94EBEBF5),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color(0x14FFFFFF))
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (isError) "点击查看失败日志" else "点击查看实时进展",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                    color = Color(0x8CEBEBF5),
                )
            }
        }
    }
}

/**
 * 1:1 Port of Desktop `.pred-history-card` (`src/app/static/styles.css` lines 3241-3904 & `app.js` lines 3521-3558):
 * - Flat unstacked card (`176 × 230 dp`, `RoundedCornerShape(14.dp)`).
 * - `.pred-card-banner`: soft polarity gradient, `14.sp` bold verdict + `v1` pill badge, `10.5.sp` week/confidence/review line.
 * - `.pred-card-range-box`: 2-line desktop vertical stack (`预估区间` label above bold `14.sp` tabular range).
 * - `.pred-card-levels`: `压力位` (Red `#E25352`) and `支撑位` (Green `#2EB86B`).
 * - `.pred-card-footer`: 3 crisp desktop SVG-equivalent vector icon buttons (`周中快检`, `更新推演`, `周末复盘`).
 */
@Composable
internal fun FlatDesktopHistoryCard(
    symbol: String,
    ver: VersionMeta,
    isSelectedReport: Boolean,
    isScanning: Boolean,
    scanningLabel: String,
    onOpenReport: () -> Unit,
    onQuickMidweekCheck: () -> Unit,
    onQuickReviseDebate: () -> Unit,
    onQuickWeekendReview: () -> Unit,
    isCenterFocus: Boolean = false,
    isDemoPreview: Boolean = false,
    interactive: Boolean = true,
) {
    val density = LocalDensity.current.density
    val tone = AppColors.ratingTone(ver.lightsRating)
    val interactionSource = remember { MutableInteractionSource() }
    val rawHovered by interactionSource.collectIsHoveredAsState()
    val rawPressed by interactionSource.collectIsPressedAsState()
    val isHovered = interactive && rawHovered
    val isPressed = interactive && rawPressed

    val hoverLiftPx by animateFloatAsState(
        targetValue = if (isHovered && !isPressed) -2.5f * density else 0f,
        animationSpec = tween(160, easing = EditorialEaseOut),
        label = "histLift",
    )
    val cardScale by animateFloatAsState(
        targetValue = if (isPressed) 0.98f else 1.0f,
        animationSpec = tween(110, easing = EditorialEaseOut),
        label = "histPress",
    )

    val shape = RoundedCornerShape(DESKTOP_CARD_RADIUS)
    val cardBg = Brush.linearGradient(
        colors = if (isHovered) {
            listOf(Color(0xFF34353C), Color(0xFF27282E))
        } else {
            listOf(Color(0xFF2D2E34), Color(0xFF232429))
        },
        start = Offset.Zero,
        end = Offset(360f, 480f),
    )
    val borderCol = when {
        isScanning -> Color(0x7A93C5FD)
        isSelectedReport -> Color(0x8093C5FD)
        isCenterFocus -> Color(0x4DFFFFFF)
        isHovered -> Color(0x3DFFFFFF)
        else -> Color(0x1FFFFFFF)
    }

    val bannerBrush = when (tone) {
        "bull" -> Brush.verticalGradient(listOf(Color(0x42E25352), Color(0x14E25352), Color.Transparent))
        "bear" -> Brush.verticalGradient(listOf(Color(0x3D2EB86B), Color(0x122EB86B), Color.Transparent))
        else -> Brush.verticalGradient(listOf(Color(0x3DF5A623), Color(0x12F5A623), Color.Transparent))
    }
    val bannerVerdictColor = when (tone) {
        "bull" -> Color(0xFFFDA4AF) // exact desktop `.pred-card-banner.bullish` `#fda4af`
        "bear" -> Color(0xFF6EE7B7) // exact desktop `.pred-card-banner.bearish` `#6ee7b7`
        else -> Color(0xFFFCD34D)   // exact desktop `.pred-card-banner.neutral` `#fcd34d`
    }

    Box(
        modifier = Modifier
            .size(width = DESKTOP_CARD_WIDTH, height = DESKTOP_CARD_HEIGHT)
            .graphicsLayer {
                translationY = hoverLiftPx
                scaleX = cardScale
                scaleY = cardScale
            }
            .clip(shape)
            .background(cardBg)
            .border(1.dp, borderCol, shape)
            .then(
                if (interactive) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onOpenReport,
                    )
                } else {
                    Modifier
                }
            ),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. `.pred-card-banner`
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bannerBrush)
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = ver.lightsRating.ifBlank { "--" },
                        style = PicoTheme.typography.titleSmall.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = bannerVerdictColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isDemoPreview) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0x3360A5FA))
                                    .border(0.8.dp, Color(0x5993C5FD), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = "预览",
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = Color(0xFFBFDBFE),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x26FFFFFF))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "v${ver.version}",
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = AppColors.textPrimary,
                            )
                        }
                    }
                }

                val wkShort = ver.weekLabel.take(10).ifBlank { ver.createdAt.take(10) }
                val confPart = ver.confidence?.let { " · ${it}%" }.orEmpty()
                val revPart = if (ver.reviewed) " · 已复盘" else ""
                Text(
                    text = "$wkShort$confPart$revPart",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0x90FFFFFF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 2. `.pred-card-content`
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 13.dp, end = 13.dp, top = 8.dp, bottom = 9.dp),
            ) {
                // `.pred-card-range-box` (2-line desktop vertical stack)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "预估区间",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                        color = Color(0x73EBEBF5),
                    )
                    val rangeStr = if (ver.expectedLowPct != null && ver.expectedHighPct != null) {
                        "${fmtPctSigned(ver.expectedLowPct)} ~ ${fmtPctSigned(ver.expectedHighPct)}"
                    } else "--"
                    Text(
                        text = rangeStr,
                        style = PicoTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // `.pred-card-levels`
                Column(verticalArrangement = Arrangement.spacedBy(4.5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "压力位",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                            color = Color(0x7AEBEBF5),
                        )
                        Text(
                            text = fmtPriceWithCurrency(ver.resistancePrice, symbol),
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.bullRed,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "支撑位",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                            color = Color(0x7AEBEBF5),
                        )
                        Text(
                            text = fmtPriceWithCurrency(ver.supportPrice, symbol),
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.bearGreen,
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                if (!interactive) {
                    // Full Space 推演卡底部区域：数学期望 E[R] 与 赔率比
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color(0x16FFFFFF)),
                    )
                    Spacer(modifier = Modifier.height(7.dp))
                    val erVal = ver.expectedReturnPct
                    val erStr = if (erVal != null) fmtPctSigned(erVal) else "--"
                    val erColor = when {
                        erVal == null -> AppColors.textMuted
                        erVal > 0.15 -> AppColors.bullRed
                        erVal < -0.15 -> AppColors.bearGreen
                        else -> AppColors.textPrimary
                    }
                    val prVal = ver.payoffAsymmetryRatio
                    val prStr = if (prVal != null) String.format(Locale.US, "%.2fx", prVal) else "--"
                    val prColor = when {
                        prVal == null -> AppColors.textMuted
                        prVal >= 1.25 -> AppColors.bullRed
                        prVal <= 0.80 -> AppColors.bearGreen
                        else -> AppColors.textPrimary
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "数学期望",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                color = Color(0x7AEBEBF5),
                            )
                            Text(
                                text = erStr,
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = erColor,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "赔率比",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                color = Color(0x7AEBEBF5),
                            )
                            Text(
                                text = prStr,
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = prColor,
                            )
                        }
                    }
                } else {
                    // 3. `.pred-card-footer`
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color(0x14FFFFFF))
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    if (isScanning) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (scanningLabel.contains("复盘")) "周末复盘中..." else "周中快检中...",
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = Color(0xFFBFDBFE),
                                maxLines = 1,
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp),
                            horizontalArrangement = Arrangement.SpaceAround,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DesktopFooterIconButton(kind = FooterIconKind.MIDWEEK_CHECK, onClick = onQuickMidweekCheck)
                            DesktopFooterIconButton(kind = FooterIconKind.REVISE_DEBATE, isWarnHover = true, onClick = onQuickReviseDebate)
                            DesktopFooterIconButton(kind = FooterIconKind.WEEKEND_REVIEW, onClick = onQuickWeekendReview)
                        }
                    }
                }
            }
        }
    }
}

private enum class FooterIconKind {
    MIDWEEK_CHECK,
    REVISE_DEBATE,
    WEEKEND_REVIEW,
}

@Composable
private fun DesktopFooterIconButton(
    kind: FooterIconKind,
    isWarnHover: Boolean = false,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val btnShape = RoundedCornerShape(7.dp)

    val bg = when {
        (isHovered || isPressed) && isWarnHover -> Color(0x2EE25352)
        isHovered || isPressed -> Color(0x1FFFFFFF)
        else -> Color.Transparent
    }
    val border = when {
        (isHovered || isPressed) && isWarnHover -> Color(0x59E25352)
        isHovered || isPressed -> Color(0x24FFFFFF)
        else -> Color.Transparent
    }
    val tint = when {
        (isHovered || isPressed) && isWarnHover -> Color(0xFFFDA4AF)
        isHovered || isPressed -> Color.White
        else -> Color(0x94EBEBF5)
    }

    val a11yLabel = when (kind) {
        FooterIconKind.MIDWEEK_CHECK -> "周中快检"
        FooterIconKind.REVISE_DEBATE -> "更新推演"
        FooterIconKind.WEEKEND_REVIEW -> "周末复盘"
    }

    Box(
        modifier = Modifier
            .size(width = 32.dp, height = 24.dp)
            .clip(btnShape)
            .background(bg)
            .border(1.dp, border, btnShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = a11yLabel },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(13.dp)) {
            val w = size.width
            val h = size.height
            val sw = 1.45.dp.toPx()
            when (kind) {
                FooterIconKind.MIDWEEK_CHECK -> {
                    // Exact desktop `iconCheck` ECG pulse polyline (`22 12 -> 18 12 -> 15 21 -> 9 3 -> 6 12 -> 2 12`)
                    val p = Path().apply {
                        moveTo(w * 0.08f, h * 0.50f)
                        lineTo(w * 0.25f, h * 0.50f)
                        lineTo(w * 0.38f, h * 0.14f)
                        lineTo(w * 0.62f, h * 0.86f)
                        lineTo(w * 0.75f, h * 0.50f)
                        lineTo(w * 0.92f, h * 0.50f)
                    }
                    drawPath(p, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                FooterIconKind.REVISE_DEBATE -> {
                    // Exact desktop `iconRevise` circular refresh arrow
                    drawArc(
                        color = tint,
                        startAngle = 25f,
                        sweepAngle = 295f,
                        useCenter = false,
                        topLeft = Offset(w * 0.14f, h * 0.14f),
                        size = Size(w * 0.72f, h * 0.72f),
                        style = Stroke(width = sw, cap = StrokeCap.Round),
                    )
                    val arrow = Path().apply {
                        moveTo(w * 0.88f, h * 0.15f)
                        lineTo(w * 0.88f, h * 0.42f)
                        lineTo(w * 0.61f, h * 0.42f)
                    }
                    drawPath(arrow, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                FooterIconKind.WEEKEND_REVIEW -> {
                    // Exact desktop `iconReview` clipboard with checkmark
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(w * 0.20f, h * 0.18f),
                        size = Size(w * 0.60f, h * 0.72f),
                        cornerRadius = CornerRadius(1.6.dp.toPx(), 1.6.dp.toPx()),
                        style = Stroke(width = sw),
                    )
                    drawLine(tint, Offset(w * 0.36f, h * 0.14f), Offset(w * 0.64f, h * 0.14f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
                    val chk = Path().apply {
                        moveTo(w * 0.35f, h * 0.56f)
                        lineTo(w * 0.46f, h * 0.67f)
                        lineTo(w * 0.66f, h * 0.45f)
                    }
                    drawPath(chk, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

@Composable
private fun FlatDesktopEmptyPlaceholderCard() {
    val shape = RoundedCornerShape(DESKTOP_CARD_RADIUS)
    Column(
        modifier = Modifier
            .size(width = DESKTOP_CARD_WIDTH, height = DESKTOP_CARD_HEIGHT)
            .clip(shape)
            .background(Color(0xED222328))
            .border(1.dp, Color(0x1CFFFFFF), shape)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "暂无推演记录",
            style = PicoTheme.typography.labelMedium.copy(
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AppColors.textSecondary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "点击左侧「＋」卡片\n发起首次盲测推演",
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                lineHeight = 16.sp,
            ),
            color = AppColors.textMuted,
            textAlign = TextAlign.Center,
        )
    }
}
