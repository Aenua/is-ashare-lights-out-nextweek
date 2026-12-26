package com.aenua.lightsout.xr.ui.stage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
import com.aenua.lightsout.xr.ui.components.*
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.layout.zOffset
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private data class EditorialPoint(
    val title: String,
    val body: String,
    val citations: List<String>,
)

private fun parseEditorialPoints(arr: JSONArray?): List<EditorialPoint> {
    if (arr == null || arr.length() == 0) return emptyList()
    val out = ArrayList<EditorialPoint>(arr.length())
    for (i in 0 until arr.length()) {
        val item = arr.opt(i) ?: continue
        when (item) {
            is JSONObject -> {
                val head = item.optString("point")
                    .ifBlank { item.optString("topic") }
                    .ifBlank { item.optString("claim") }
                    .ifBlank { item.optString("question") }
                    .ifBlank { item.optString("title") }
                val body = item.optString("detail")
                    .ifBlank { item.optString("reasoning") }
                    .ifBlank { item.optString("evidence") }
                    .ifBlank { item.optString("rebuttal") }
                    .ifBlank { item.optString("answer") }
                    .ifBlank { item.optString("verdict") }
                    .ifBlank { item.optString("summary") }
                val refs = item.optJSONArray("evidence_ids")
                    ?: item.optJSONArray("evidence_refs")
                    ?: item.optJSONArray("citations")
                val cits = if (refs != null && refs.length() > 0) {
                    (0 until refs.length()).mapNotNull { idx ->
                        refs.optString(idx).trim().takeIf { it.isNotEmpty() }
                    }
                } else {
                    emptyList()
                }
                if (head.isNotBlank() || body.isNotBlank()) {
                    out += EditorialPoint(title = head, body = body, citations = cits)
                }
            }
            else -> {
                val txt = item.toString().trim()
                if (txt.isNotEmpty()) {
                    out += EditorialPoint(title = "", body = txt, citations = emptyList())
                }
            }
        }
    }
    return out
}

private val DesktopOutQuint = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

private fun fmtCardPct(v: Double?): String =
    if (v == null) "--" else String.format(Locale.US, "%+.2f%%", v)

private fun fmtCardPrice(v: Double?, symbol: String): String {
    if (v == null) return "--"
    val ccy = if (symbol.length == 5 && symbol.startsWith("0")) "HK$" else "¥"
    return "$ccy${String.format(Locale.US, "%.2f", v)}"
}

private fun fmtElapsedMmSs(startEpochMs: Long, nowMs: Long): String {
    if (startEpochMs <= 0L) return "00:01"
    val sec = ((nowMs - startEpochMs) / 1000L).coerceAtLeast(1L)
    val mm = sec / 60L
    val ss = sec % 60L
    return String.format(Locale.US, "%02d:%02d", mm, ss)
}

/**
 * Near-Ground Direct-Hand-Touch Prediction Workbench (`#stock-prediction-grid` ported 1:1 from desktop):
 * - Designed for PICO OS 6 `Form.Volumetric` (`VolumeAlignment.Tilted`, `WorldScale.Fixed`) in the near-field (~0.6m)
 *   so the user can directly poke/touch cards with their index finger (`Poke` `.poke` / `DirectPinch` `.directPinch`).
 * - Leftmost Card: `.pred-launch-card` (`+` circle icon, 90° hover rotation, 3D Z tactile depression on poke,
 *   continuous `spinSlow` + `haloPulse` while running, plus quick focus preset selector).
 * - Live Running / Failed Card: `.pred-running-card` (`cardPopIn`, smooth rising `.pred-fill-layer` water level,
 *   glowing 2dp water crest, sweeping diagonal `liquidShimmer`, `pingPulse` radar dot, live `已用时 MM:SS` timer).
 * - Completed Result Cards: `.pred-history-card` (verdict banner, expected range, S/R levels, `快检 / 重推 / 复盘` footer;
 *   poking/tapping opens the Near-Ground Prediction Report Popup right above the workbench!).
 */
@Composable
fun NearGroundPredictionWorkbenchDeck(
    focusSymbol: String,
    focusStockName: String,
    nearStage: NearStageState?,
    activeRun: DebateRunSnap?,
    busyActionLabel: String?,
    selectedReportPredId: Int?,
    anchoredWidgetCount: Int = 0,
    lightsOutDimmingActive: Boolean = false,
    onClearLightsOutDimming: () -> Unit = {},
    onStartDebate: (String) -> Unit,
    onOpenPredictionReport: (Int) -> Unit,
    onOpenLiveRunPopup: (Int?) -> Unit,
    onDismissFailedRun: (Int) -> Unit,
    onTriggerMidweekCheck: (Int) -> Unit,
    onTriggerWeekendReview: (Int) -> Unit,
    onOpenWidgetPicker: () -> Unit,
    onCloseWorkbench: () -> Unit,
) {
    val deskShape = RoundedCornerShape(32.dp)
    val isRunning = activeRun?.status == "RUNNING"
    val versions = nearStage?.versions.orEmpty()
    val failedRuns = remember(nearStage?.failedRuns, activeRun) {
        nearStage?.failedRuns.orEmpty().filterNot { activeRun != null && activeRun.id == it.id }
    }
    var customFocusTag by remember(focusSymbol) { mutableStateOf("") }
    var showFocusChips by remember(focusSymbol) { mutableStateOf(false) }

    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(deskShape)
                .background(Color(0xF71C1C1E))
                .border(1.dp, AppColors.borderMedium, deskShape)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Slim Near-Ground Workbench Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "推演工作台",
                        style = PicoTheme.typography.titleMedium.copy(
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = AppColors.textPrimary,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x16FFFFFF))
                            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(8.dp))
                            .padding(horizontal = 11.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "$focusStockName · $focusSymbol",
                            style = PicoTheme.typography.bodySmall.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                    }
                    Text(
                        text = "近景手势直触 · 轻触「＋」卡发起推演",
                        style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = AppColors.textSecondary,
                    )
                }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showFocusChips) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("业绩催化", "主力资金", "解禁排雷", "技术突破").forEach { tag ->
                            val sel = customFocusTag == tag
                            SleekPillButton(
                                label = tag,
                                small = true,
                                variant = if (sel) PillVariant.BlueSoft else PillVariant.Dark,
                                onClick = {
                                    customFocusTag = if (sel) "" else tag
                                    showFocusChips = false
                                },
                            )
                        }
                    }
                }
                if (lightsOutDimmingActive) {
                    SleekPillButton(
                        label = "🌑 关灯预警 · 恢复亮度",
                        small = true,
                        capsule = true,
                        variant = PillVariant.AmberSoft,
                        onClick = onClearLightsOutDimming,
                    )
                }
                SleekPillButton(
                    label = if (anchoredWidgetCount > 0) "＋ 空间小组件 · $anchoredWidgetCount" else "＋ 空间小组件",
                    small = true,
                    capsule = true,
                    variant = PillVariant.Dark,
                    onClick = onOpenWidgetPicker,
                )
                IconSquareBtn(
                    glyph = "✕",
                    size = 28.dp,
                    onClick = onCloseWorkbench,
                )
            }
        }

        // 2. Single-Row Playing-Card Deck (`#stock-prediction-grid`: `+` Launch Card + Running Liquid Card + Completed Cards)
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Card 1: Direct-Hand-Touch "+" Launch Playing Card (`.pred-launch-card`)
            DesktopLaunchPlayingCard(
                isRunning = isRunning,
                focusTag = customFocusTag,
                onStartDebate = {
                    if (!isRunning) {
                        onStartDebate(customFocusTag)
                    }
                },
                onToggleFocusMenu = {
                    showFocusChips = !showFocusChips
                },
            )

            // Card 2: Live Rising Liquid-Fill Running Card (`.pred-running-card`) immediately to the right of "+"
            if (activeRun != null) {
                key("active_${activeRun.symbol}_${activeRun.id.coerceAtLeast(0)}") {
                    DesktopLiquidRunningPlayingCard(
                        run = activeRun,
                        doneRatingTone = nearStage?.lightsRating?.let { AppColors.ratingTone(it) },
                        onClick = { onOpenLiveRunPopup(activeRun.id.takeIf { it > 0 }) },
                        onDismiss = if (activeRun.status == "FAILED") {
                            { onDismissFailedRun(activeRun.id) }
                        } else null,
                    )
                }
            }

            // Persisted FAILED run cards (deduped against activeRun)
            failedRuns.forEach { fr ->
                key("failed_${fr.id}") {
                    DesktopLiquidRunningPlayingCard(
                        run = fr,
                        doneRatingTone = null,
                        onClick = { onOpenLiveRunPopup(fr.id) },
                        onDismiss = { onDismissFailedRun(fr.id) },
                    )
                }
            }

            // Completed Historical Prediction Playing Cards (`.pred-history-card`)
            if (versions.isNotEmpty()) {
                versions.forEach { ver ->
                    key("pred_${ver.id}") {
                        val isCheckingThis = !busyActionLabel.isNullOrBlank() &&
                            nearStage?.selectedPredictionId == ver.id
                        DesktopCompletedPredictionCard(
                            symbol = focusSymbol,
                            ver = ver,
                            isReportOpen = selectedReportPredId == ver.id,
                            isScanning = isCheckingThis,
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
                // Clean full-width balanced empty slot when the focused stock has no predictions yet
                Box(
                    modifier = Modifier
                        .width(420.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x08FFFFFF))
                        .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(18.dp))
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "暂无已完成推演结果",
                            style = PicoTheme.typography.titleSmall.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AppColors.textSecondary,
                        )
                        Text(
                            text = "伸手直接触碰左侧「＋」卡片即可启动双轮多空盲测推演\n完成后在此生成结果扑克卡，点击结果卡在近景展开深度报告",
                            style = PicoTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                            ),
                            color = AppColors.textMuted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        }
    }
}

/**
 * 1:1 Port of `.pred-launch-card` (`styles.css` lines 2101-2193):
 * - Direct hand Poke / Pinch tactile 3D Z depression (`zOffset`) + scale bounce (`0.96f`)
 * - 54dp circular `.pred-plus-icon`: rotates 90° on hover/touch; spins continuously (`spinSlow` 1.3s)
 *   with an expanding glowing blue ring (`haloPulse` 2.0s) while running!
 */
@Composable
internal fun DesktopLaunchPlayingCard(
    isRunning: Boolean,
    focusTag: String,
    onStartDebate: () -> Unit,
    onToggleFocusMenu: () -> Unit,
    standaloneDarkCard: Boolean = false,
    stockBadgeText: String = "",
    enableRootClick: Boolean = true,
    externalFloatingPlusActive: Boolean = false,
    plusPressProgress: Float = 0f,
    plusHovered: Boolean = false,
    onPlusSocketRootCenter: ((Offset) -> Unit)? = null,
    modifier: Modifier = Modifier.width(216.dp).fillMaxHeight(),
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()

    val pressScale by animateFloatAsState(
        targetValue = when {
            isRunning -> 1.0f
            isPressed -> 0.97f
            isHovered -> 1.025f
            else -> 1.0f
        },
        animationSpec = tween(160, easing = DesktopOutQuint),
        label = "launchScale",
    )
    val hoverPlusRotate by animateFloatAsState(
        targetValue = if ((isHovered || isPressed) && !isRunning) 90f else 0f,
        animationSpec = tween(260, easing = DesktopOutQuint),
        label = "plusHoverRot",
    )

    val infinite = rememberInfiniteTransition(label = "launchRunningFx")
    val spinDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "spinSlow",
    )
    val haloPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2000, easing = DesktopOutQuint), RepeatMode.Restart),
        label = "haloPulse",
    )

    val cardShape = RoundedCornerShape(16.dp)
    val borderCol = when {
        isRunning -> Color(0x5993C5FD)
        isHovered || isPressed -> Color(0x5793C5FD)
        else -> Color(0x24FFFFFF)
    }
    val bgBrush = if (standaloneDarkCard) {
        Brush.linearGradient(
            colors = if (isHovered || isPressed) {
                listOf(Color(0xF52A3448), Color(0xF51E212B))
            } else {
                listOf(Color(0xF2232936), Color(0xF21B1D24))
            }
        )
    } else {
        Brush.linearGradient(
            colors = if (isHovered || isPressed) {
                listOf(Color(0x2482B4FF), Color(0x0BFFFFFF))
            } else {
                listOf(Color(0x1682B4FF), Color(0x06FFFFFF))
            }
        )
    }

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(cardShape)
            .background(bgBrush)
            .border(if (isHovered || isPressed) 1.8.dp else 1.3.dp, borderCol, cardShape)
            .subtleSpatialHover(scaleOnHover = 1.015f)
            .then(
                if (enableRootClick) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        enabled = !isRunning,
                        onClick = onStartDebate,
                    )
                } else {
                    Modifier
                }
            )
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (stockBadgeText.isNotBlank()) {
            Text(
                text = stockBadgeText,
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = AppColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Spacer(modifier = Modifier.height(2.dp))
        }

        // Center `.pred-plus-icon` (or recessed 3D socket + contact shadow + press-depth arc when floating `+` Augment is active)
        val clampedPress = plusPressProgress.coerceIn(0f, 1f)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .then(
                        if (onPlusSocketRootCenter != null) {
                            Modifier.onGloballyPositioned { coords ->
                                if (coords.isAttached) {
                                    val sz = coords.size
                                    onPlusSocketRootCenter(
                                        coords.localToRoot(Offset(sz.width * 0.5f, sz.height * 0.5f))
                                    )
                                }
                            }
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (externalFloatingPlusActive && !isRunning) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val wellR = 32.dp.toPx()
                        val shadowR = wellR * (1.16f - 0.16f * clampedPress)
                        val shadowOffY = (1f - clampedPress) * 5.5.dp.toPx()
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.26f + 0.28f * clampedPress),
                            radius = shadowR,
                            center = Offset(center.x, center.y + shadowOffY),
                        )
                        drawCircle(
                            color = Color(0xFF141821),
                            radius = wellR,
                            center = center,
                        )
                        drawCircle(
                            color = if (plusHovered || clampedPress > 0.05f) {
                                Color(0x6693C5FD)
                            } else {
                                Color(0x28FFFFFF)
                            },
                            radius = wellR,
                            center = center,
                            style = Stroke(width = 1.4.dp.toPx()),
                        )
                        drawCircle(
                            color = Color(0x2260A5FA),
                            radius = wellR * 0.68f,
                            center = center,
                            style = Stroke(width = 1.dp.toPx()),
                        )
                        if (clampedPress > 0.02f) {
                            val arcR = wellR + 3.5.dp.toPx()
                            drawArc(
                                color = Color(0xFF60A5FA),
                                startAngle = -90f,
                                sweepAngle = 360f * clampedPress,
                                useCenter = false,
                                topLeft = Offset(center.x - arcR, center.y - arcR),
                                size = Size(arcR * 2f, arcR * 2f),
                                style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    }
                } else {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val baseR = 31.dp.toPx()
                        if (isRunning) {
                            val pulseR = baseR + (13.dp.toPx() * haloPhase)
                            val pulseAlpha = (0.42f * (1f - haloPhase)).coerceIn(0f, 0.42f)
                            drawCircle(
                                color = Color(0xFF60A5FA).copy(alpha = pulseAlpha),
                                radius = pulseR,
                                center = center,
                                style = Stroke(width = 2.5.dp.toPx()),
                            )
                        } else if (isHovered || isPressed) {
                            drawCircle(
                                color = Color(0x3860A5FA),
                                radius = baseR + 5.dp.toPx(),
                                center = center,
                            )
                        }
                        drawCircle(
                            color = when {
                                isRunning -> Color(0x2960A5FA)
                                isHovered || isPressed -> Color(0x2993C5FD)
                                else -> Color(0x12FFFFFF)
                            },
                            radius = baseR,
                            center = center,
                        )
                        drawCircle(
                            color = when {
                                isRunning -> Color(0x7393C5FD)
                                isHovered || isPressed -> Color(0x6193C5FD)
                                else -> Color(0x22FFFFFF)
                            },
                            radius = baseR,
                            center = center,
                            style = Stroke(width = 1.1.dp.toPx()),
                        )
                    }

                    val effectiveRot = if (isRunning) spinDeg else hoverPlusRotate
                    Canvas(
                        modifier = Modifier
                            .size(26.dp)
                            .graphicsLayer { rotationZ = effectiveRot }
                    ) {
                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                        val arm = size.minDimension * 0.36f
                        val col = if (isRunning || isHovered || isPressed) Color.White else Color(0xD9F5F5F7)
                        val sw = 2.0.dp.toPx()
                        drawLine(col, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = sw, cap = StrokeCap.Round)
                        drawLine(col, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = sw, cap = StrokeCap.Round)
                    }
                }
            }

            val promptText = when {
                isRunning -> "双轮推演中..."
                externalFloatingPlusActive && clampedPress > 0.08f -> "继续按入 ${(clampedPress * 100).toInt()}%"
                externalFloatingPlusActive -> "按压悬浮「＋」启动"
                else -> "触碰开始推演"
            }
            Text(
                text = promptText,
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (isRunning || clampedPress > 0.08f) AppColors.accentBlueText else AppColors.textPrimary,
            )
        }

        // Bottom `.pred-focus-trigger` pill
        val focusShape = RoundedCornerShape(999.dp)
        Row(
            modifier = Modifier
                .clip(focusShape)
                .background(if (focusTag.isNotBlank()) AppColors.accentBlueSoft else Color(0x0FFFFFFF))
                .border(
                    1.dp,
                    if (focusTag.isNotBlank()) AppColors.accentBlueBorder else AppColors.borderSubtle,
                    focusShape,
                )
                .clickable(enabled = !isRunning, onClick = onToggleFocusMenu)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (focusTag.isNotBlank()) "✎ $focusTag" else "✎ 关注焦点",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (focusTag.isNotBlank()) AppColors.accentBlueText else AppColors.textSecondary,
                maxLines = 1,
            )
        }
    }
}

/**
 * True Stereoscopic 3D Floating `+` Push-Button Disc (hosted in its own circular foreground `Augment`
 * hovering ~3.5 cm in front of `DesktopLaunchPlayingCard` along the tilted card normal):
 * - Depresses 1:1 with the user's index fingertip along `-Z` (`pressProgress: 0f -> 1f`),
 *   rotating 90° and brightening as it approaches the card's socket before triggering deduction at bottom-out.
 * - Also supports pointer/controller press-hold fallback (`360 ms` smooth push-down) when bare hands aren't used.
 */
@Composable
fun FloatingStereoscopicPlusDisc(
    pressProgress: Float,
    isHandNear: Boolean,
    visible: Boolean,
    visualScale: Float = 1f,
    onControllerTriggerFallback: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPointerPressed by interactionSource.collectIsPressedAsState()
    val isPointerHovered by interactionSource.collectIsHoveredAsState()

    val holdAnim = remember { Animatable(0f) }
    val latestTrigger by rememberUpdatedState(onControllerTriggerFallback)
    LaunchedEffect(isPointerPressed, visible) {
        if (isPointerPressed && visible) {
            holdAnim.animateTo(1f, animationSpec = tween(360, easing = LinearEasing))
            if (holdAnim.value >= 0.98f) {
                latestTrigger()
                holdAnim.snapTo(0f)
            }
        } else if (holdAnim.value > 0f) {
            holdAnim.animateTo(0f, animationSpec = tween(180, easing = DesktopOutQuint))
        }
    }

    val effectiveProgress = max(pressProgress.coerceIn(0f, 1f), holdAnim.value)
    val highlighted = isHandNear || isPointerHovered || effectiveProgress > 0.04f
    val clampedScale = visualScale.coerceIn(0.45f, 1.0f)

    Box(
        modifier = Modifier
            .size(46.dp)
            .graphicsLayer {
                alpha = if (visible) 1f else 0f
                val s = clampedScale * (1f - 0.05f * effectiveProgress)
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = if (highlighted) {
                        listOf(Color(0xFF3B5998), Color(0xFF233252), Color(0xFF1A2236))
                    } else {
                        listOf(Color(0xFF2D3A54), Color(0xFF1E2536), Color(0xFF171B26))
                    }
                )
            )
            .border(
                width = if (highlighted) 1.8.dp else 1.3.dp,
                color = if (effectiveProgress > 0.1f) {
                    Color(0xFF93C5FD)
                } else if (highlighted) {
                    Color(0xB393C5FD)
                } else {
                    Color(0x6693C5FD)
                },
                shape = CircleShape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = visible,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width * 0.5f, size.height * 0.5f)
            val rOuter = size.minDimension * 0.5f - 2.2.dp.toPx()
            if (effectiveProgress > 0.02f) {
                drawArc(
                    color = Color(0xFFBFDBFE),
                    startAngle = -90f,
                    sweepAngle = 360f * effectiveProgress,
                    useCenter = false,
                    topLeft = Offset(c.x - rOuter, c.y - rOuter),
                    size = Size(rOuter * 2f, rOuter * 2f),
                    style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            drawCircle(
                color = Color(0x26FFFFFF),
                radius = size.minDimension * 0.37f,
                center = c,
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        Canvas(
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer {
                    rotationZ = 90f * effectiveProgress
                },
        ) {
            val c = Offset(size.width * 0.5f, size.height * 0.5f)
            val arm = size.minDimension * 0.38f
            val sw = 2.1.dp.toPx()
            drawLine(Color.White, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

/**
 * 1:1 Port of `.pred-running-card` (`styles.css` lines 2195-2423 & `app.js` lines 3195-3274):
 * - `cardPopIn` entrance (`scale 0.93 -> 1.0`, `translateY 18 -> 0`, `360ms` cubic-bezier)
 * - `.pred-fill-layer` smooth rising water level (`750ms` cubic-bezier) + glowing `2.dp` top crest + diagonal `liquidShimmer`
 * - `.pred-orbit-dot` `pingPulse` radar ring + `30.sp` tabular `${pct}%` + stage label + live ticking `已用时 MM:SS`
 */
@Composable
internal fun DesktopLiquidRunningPlayingCard(
    run: DebateRunSnap,
    doneRatingTone: String?,
    onClick: () -> Unit,
    onDismiss: (() -> Unit)?,
    enableRootClick: Boolean = true,
    modifier: Modifier = Modifier.width(232.dp).fillMaxHeight(),
) {
    val isError = run.status == "FAILED"
    val isDone = run.status == "COMPLETED"
    val targetPct = run.progressPct.coerceIn(4, 100)

    // 1. `cardPopIn` entrance animation
    val popProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        popProgress.animateTo(1f, animationSpec = tween(360, easing = DesktopOutQuint))
    }

    // 2. Smoothly rising liquid water level (`transition: height 0.75s cubic-bezier(0.22, 1, 0.36, 1)`)
    val animatedFillFraction by animateFloatAsState(
        targetValue = (targetPct / 100f).coerceIn(0.05f, 1f),
        animationSpec = tween(750, easing = DesktopOutQuint),
        label = "liquidFillHeight",
    )

    // 3. `liquidShimmer` (2.6s infinite sweep) + `pingPulse` (1.5s infinite radar dot)
    val infinite = rememberInfiniteTransition(label = "liquidCardFx")
    val shimmerPhase by infinite.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(2600, easing = DesktopOutQuint), RepeatMode.Restart),
        label = "liquidShimmer",
    )
    val pingPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = DesktopOutQuint), RepeatMode.Restart),
        label = "pingPulse",
    )

    // 4. Live ticking stopwatch (`已用时 MM:SS`)
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(run.status, run.startedAtEpochMs) {
        if (run.status == "RUNNING") {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }

    val cardShape = RoundedCornerShape(16.dp)
    val borderCol = when {
        isError -> Color(0x66E25352)
        isDone && doneRatingTone == "bull" -> AppColors.bullRedBorder
        isDone && doneRatingTone == "bear" -> AppColors.bearGreenBorder
        else -> Color(0x5293C5FD)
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

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .graphicsLayer {
                val p = popProgress.value
                alpha = p
                val s = 0.93f + 0.07f * p
                scaleX = if (isPressed) s * 0.97f else s
                scaleY = if (isPressed) s * 0.97f else s
                translationY = (1f - p) * 18f
            }
            .clip(cardShape)
            .background(Brush.verticalGradient(listOf(Color(0xFF2B2D36), Color(0xFF202229))))
            .border(1.2.dp, borderCol, cardShape)
            .subtleSpatialHover(scaleOnHover = 1.015f)
            .then(
                if (enableRootClick) {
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
        // Rising `.pred-fill-layer` + glowing crest + diagonal `liquidShimmer`
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(animatedFillFraction)
                .background(Brush.verticalGradient(fillColors)),
        ) {
            if (!isError) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val bandW = size.width * 0.65f
                    val x0 = shimmerPhase * size.width
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Transparent, Color(0x21FFFFFF), Color.Transparent),
                            start = Offset(x0 - bandW, 0f),
                            end = Offset(x0 + bandW, size.height * 0.45f),
                        )
                    )
                }
            }
            // Glowing 2dp top crest line (`.pred-fill-layer::before`)
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Brush.horizontalGradient(crestColors))
            )
        }

        // Foreground `.pred-run-fg`
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(13.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // `.pred-run-top`: Orbiting ping dot + status badge + optional `✕` dismiss
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(modifier = Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val c = Offset(size.width * 0.5f, size.height * 0.5f)
                            val dotR = 3.5.dp.toPx()
                            if (!isError) {
                                val ringScale = 0.85f + 1.35f * pingPhase
                                val ringAlpha = (0.9f * (1f - pingPhase)).coerceIn(0f, 0.9f)
                                drawCircle(
                                    color = Color(0xFF93C5FD).copy(alpha = ringAlpha),
                                    radius = dotR * ringScale,
                                    center = c,
                                    style = Stroke(width = 1.4.dp.toPx()),
                                )
                            }
                            drawCircle(
                                color = if (isError) Color(0xFFF87171) else Color(0xFF60A5FA),
                                radius = dotR,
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
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (isError) Color(0xFFFCA5A5) else Color(0xFFBFDBFE),
                    )
                }

                if (onDismiss != null) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x18FFFFFF))
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "✕",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                            color = AppColors.textSecondary,
                        )
                    }
                }
            }

            // `.pred-run-center`: 30sp tabular `${pct}%` + stage label + elapsed timer / error message
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "${targetPct}%",
                    style = PicoTheme.typography.displaySmall.copy(
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color.White,
                )
                Text(
                    text = run.currentStep.ifBlank { if (isError) "推演异常中止" else "双轮盲测推演中" },
                    style = PicoTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color(0xE6F5F5F7),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subLine = when {
                    isError -> run.errorMessage.ifBlank { "轻触查看详细报错日志" }
                    run.startedAtEpochMs > 0L -> "已用时 ${fmtElapsedMmSs(run.startedAtEpochMs, nowMs)}"
                    run.startedAt.isNotBlank() -> run.startedAt.replace("T", " ").takeLast(11)
                    else -> run.latestLogMessage.ifBlank { "多空独立盲测中" }
                }
                Text(
                    text = subLine,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0x99EBEBF5),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            // `.pred-run-hint`
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                EditorialHairline(Color(0x16FFFFFF))
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = if (isError) "轻触查看失败日志" else "轻触查看实时进展",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp),
                    color = Color(0x94EBEBF5),
                )
            }
        }
    }
}

/**
 * 1:1 Port of `.pred-history-card` (`app.js` `_buildSingleHistoryCardHtml` lines 3483-3520):
 * - Colored `.pred-card-banner` (`lights_rating` + `v1/v2` badge + week/confidence/reviewed subtitle)
 * - `.pred-card-range-box` (`预估区间`), `.pred-card-levels` (`压力位` red / `支撑位` green)
 * - `.pred-card-footer` (`快检 / 重推 / 复盘` quick buttons + sweeping `.pred-check-beam` scan effect)
 * - Direct finger Poke / Pinch opens the Near-Ground Prediction Report Popup!
 */
@Composable
internal fun DesktopCompletedPredictionCard(
    symbol: String,
    ver: VersionMeta,
    isReportOpen: Boolean,
    isScanning: Boolean,
    scanningLabel: String,
    onOpenReport: () -> Unit,
    onQuickMidweekCheck: () -> Unit,
    onQuickReviseDebate: () -> Unit,
    onQuickWeekendReview: () -> Unit,
    enableRootClick: Boolean = true,
    modifier: Modifier = Modifier.width(238.dp).fillMaxHeight(),
) {
    val tone = AppColors.ratingTone(ver.lightsRating)
    val cardShape = RoundedCornerShape(16.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()

    val pressScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.97f
            isHovered -> 1.02f
            else -> 1.0f
        },
        animationSpec = tween(160, easing = DesktopOutQuint),
        label = "histCardScale",
    )

    val infinite = rememberInfiniteTransition(label = "histScanBeam")
    val beamPhase by infinite.animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Restart),
        label = "checkBeam",
    )

    val borderCol = when {
        isReportOpen || isHovered -> AppColors.textPrimary
        else -> AppColors.toneBorder(tone)
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(cardShape)
            .background(Brush.verticalGradient(listOf(AppColors.stageCardTop, AppColors.stageCardBottom)))
            .border(if (isReportOpen || isHovered) 1.8.dp else 1.2.dp, borderCol, cardShape)
            .subtleSpatialHover(scaleOnHover = 1.015f)
            .then(
                if (enableRootClick) {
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
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 1. `.pred-card-banner`
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(playingCardBannerBrush(tone))
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = ver.lightsRating.ifBlank { "推演结论" },
                        style = PicoTheme.typography.titleSmall.copy(
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = AppColors.toneEditorialHeadline(tone),
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x26FFFFFF))
                            .padding(horizontal = 7.dp, vertical = 1.5.dp),
                    ) {
                        Text(
                            text = "v${ver.version}",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                    }
                }
                val wkText = remember(ver.weekLabel, ver.createdAt) {
                    Regex("""\d{4}-W\d{1,2}""", RegexOption.IGNORE_CASE).find(ver.weekLabel)?.value
                        ?: ver.weekLabel.substringBefore(' ').substringBefore('(').substringBefore('（').trim()
                            .ifBlank { ver.createdAt.take(10) }
                            .ifBlank { "--" }
                }
                val confText = ver.confidence?.let { " · ${it}%" }.orEmpty()
                val revText = if (ver.reviewed) " · 已复盘" else ""
                Text(
                    text = "$wkText$confText$revText",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0xCCFFFFFF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 2. `.pred-card-content`: Expected Range + Resistance / Support Levels
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "预估区间",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                        color = AppColors.textMuted,
                    )
                    val rangeTxt = if (ver.expectedLowPct != null && ver.expectedHighPct != null) {
                        "${fmtCardPct(ver.expectedLowPct)} ~ ${fmtCardPct(ver.expectedHighPct)}"
                    } else "--"
                    Text(
                        text = rangeTxt,
                        style = PicoTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                        maxLines = 1,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "压力位",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                        color = AppColors.textMuted,
                    )
                    Text(
                        text = fmtCardPrice(ver.resistancePrice, symbol),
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
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                        color = AppColors.textMuted,
                    )
                    Text(
                        text = fmtCardPrice(ver.supportPrice, symbol),
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.bearGreen,
                    )
                }
            }

            // 3. `.pred-card-footer`: Quick Midweek Check / Revise / Weekend Review buttons
            Column(modifier = Modifier.fillMaxWidth()) {
                EditorialHairline(Color(0x14FFFFFF))
                if (isScanning) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = scanningLabel.take(16),
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AppColors.accentBlueText,
                            maxLines = 1,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CardFooterActionChip(label = "快检", onClick = onQuickMidweekCheck)
                        CardFooterActionChip(label = "重推", accent = AppColors.amberEditorialTitle, onClick = onQuickReviseDebate)
                        CardFooterActionChip(label = "复盘", onClick = onQuickWeekendReview)
                    }
                }
            }
        }

        // Sweeping `.pred-check-beam` overlay during midweek check / weekend review
        if (isScanning) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val yCenter = beamPhase * size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0x3860A5FA), Color.Transparent),
                        startY = yCenter - 36.dp.toPx(),
                        endY = yCenter + 36.dp.toPx(),
                    )
                )
            }
        }
    }
}

@Composable
private fun CardFooterActionChip(
    label: String,
    accent: Color = AppColors.textSecondary,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(Color(0x12FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = accent,
        )
    }
}

/**
 * Near-Ground Live Debate Progress & Step-by-Step Agent Log Popup (`.live-progress-hero` in desktop):
 * Shown in `DebateReportWindow` right in the near-ground when the user touches a running or failed liquid card.
 */
@Composable
fun NearGroundLiveDebateProgressPopup(
    stockName: String,
    symbol: String,
    run: DebateRunSnap?,
    onOpenCompletedReport: (Int) -> Unit,
    onRetryDebate: () -> Unit,
    onClose: () -> Unit,
) {
    val pageShape = RoundedCornerShape(32.dp)
    val isError = run?.status == "FAILED"
    val isDone = run?.status == "COMPLETED"
    val pct = (run?.progressPct ?: 4).coerceIn(4, 100)
    val animPct by animateFloatAsState(
        targetValue = pct / 100f,
        animationSpec = tween(650, easing = DesktopOutQuint),
        label = "popupBarPct",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(pageShape)
            .background(AppColors.stageDetailBg)
            .border(1.dp, AppColors.borderStrong, pageShape)
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "$stockName ($symbol) · 实时推演进展",
                    style = PicoTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = AppColors.textPrimary,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isError) AppColors.bullRedSoft else AppColors.accentBlueSoft)
                        .border(1.dp, if (isError) AppColors.bullRedBorder else AppColors.accentBlueBorder, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = when {
                            isError -> "异常中止"
                            isDone -> "已完成 100%"
                            else -> "进行中 ${pct}%"
                        },
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
                        color = if (isError) AppColors.bullEditorialTitle else AppColors.accentBlueText,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isDone && run?.predictionId != null) {
                    SleekPillButton(
                        label = "查看推演研报 ›",
                        small = true,
                        variant = PillVariant.Primary,
                        onClick = { onOpenCompletedReport(run.predictionId) },
                    )
                } else if (isError) {
                    SleekPillButton(
                        label = "重新发起推演",
                        small = true,
                        variant = PillVariant.Primary,
                        onClick = onRetryDebate,
                    )
                }
                StageReliableCloseButton(onClick = onClose)
            }
        }

        // `.live-progress-hero` progress bar card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x0DFFFFFF))
                .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(14.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = run?.currentStep?.ifBlank { "多智能体盲测压测推演" } ?: "准备启动推演...",
                    style = PicoTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = AppColors.textPrimary,
                )
                Text(
                    text = "${pct}%",
                    style = PicoTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
                    color = if (isError) AppColors.bullRed else AppColors.accentBlueText,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x1AFFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animPct.coerceIn(0.04f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (isError) Brush.horizontalGradient(listOf(Color(0xFFE25352), Color(0xFFF87171)))
                            else Brush.horizontalGradient(listOf(Color(0xFF3B82F6), Color(0xFF93C5FD)))
                        )
                )
            }

            // 5-stage `.live-milestones` matching Web `renderLiveDebateView` (`数据采集 · 先验锚定 · 全景立论 · 满血压测 · 贝叶斯终裁`)
            val milestones = remember {
                listOf(
                    Triple("数据采集", 12, 33),
                    Triple("先验锚定", 34, 42),
                    Triple("全景立论", 43, 62),
                    Triple("满血压测", 63, 82),
                    Triple("贝叶斯终裁", 83, 100),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                milestones.forEach { (mName, minP, doneP) ->
                    val msDone = pct >= doneP && (!isError || pct > doneP)
                    val msActive = !msDone && pct >= minP
                    val (glyph, fg, bg, bd) = when {
                        msDone -> listOf("✓", Color(0xFF6EE7B7), Color(0x1A2EB86B), Color(0x452EB86B))
                        msActive && isError -> listOf("✕", Color(0xFFFCA5A5), Color(0x22E25352), Color(0x55E25352))
                        msActive -> listOf("●", Color(0xFFBFDBFE), Color(0x2260A5FA), Color(0x5593C5FD))
                        else -> listOf("○", Color(0xFF7A7A86), Color(0x0AFFFFFF), Color(0x16FFFFFF))
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(bg as Color)
                            .border(0.8.dp, bd as Color, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${glyph as String} $mName",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.sp,
                                fontWeight = if (msActive || msDone) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = fg as Color,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (isError && !run?.errorMessage.isNullOrBlank()) {
                Text(
                    text = run?.errorMessage.orEmpty(),
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = Color(0xFFFCA5A5),
                )
            }
        }

        EditorialHairline()

        // Chronological Agent Step Logs
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val logs = run?.logs.orEmpty()
            if (logs.isEmpty()) {
                Text(
                    text = run?.latestLogMessage?.ifBlank { "正在并发采集 45 源行情、资金流与财报数据，请稍候..." }
                        ?: "暂无推演日志",
                    style = PicoTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                    color = AppColors.textSecondary,
                )
            } else {
                logs.forEachIndexed { idx, lg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (idx == logs.lastIndex) Color(0x1460A5FA) else Color(0x08FFFFFF))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = lg.time.ifBlank { String.format(Locale.US, "%02d", idx + 1) },
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                            color = AppColors.textMuted,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = lg.label,
                                style = PicoTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                color = AppColors.textPrimary,
                            )
                            if (lg.message.isNotBlank()) {
                                Text(
                                    text = lg.message,
                                    style = PicoTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = AppColors.textSecondary,
                                )
                            }
                        }
                        Text(
                            text = "${lg.pct}%",
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                            color = AppColors.accentBlueText,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Single Reusable Editorial Magazine Research Dossier (`980 x 600 dp`):
 * Ported 1:1 from `#prediction-report-view` in `src/app/static/styles.css` (lines 7100-8250):
 * - Pure `#1C1C1E` unboxed editorial surface (ZERO nested gray boxes)
 * - Ultra-minimalist dot-and-label `.ed-macro-rail` L1 navigation
 * - Large editorial headlines (`#F6D38B` / `#FF9E9C` / `#82E3AF`), 3-column vertical-hairline figures,
 *   `2.5.dp` `#F5F5F7` left-bordered directives, and open bottom-hairline `.arg-static-row` argument items
 *   with `01 / 02 / 03` index numbers and outline `EvidenceIdBadge` `[raw_id]` tags.
 */
@Composable
fun NearGroundExpandedDetailPanel(
    nearStage: NearStageState?,
    expandedCardKey: String?,
    busyLabel: String?,
    onSelectCardKey: (String) -> Unit,
    onSelectVersion: (Int) -> Unit = {},
    onDeleteCurrentVersion: ((Int) -> Unit)? = null,
    onRunMidweekCheck: () -> Unit,
    onRunMidweekRevise: () -> Unit = {},
    onRunWeekendReview: () -> Unit,
    onClose: () -> Unit,
) {
    OnlinePredictionReportPanel(
        nearStage = nearStage,
        expandedCardKey = expandedCardKey,
        busyLabel = busyLabel,
        onSelectCardKey = onSelectCardKey,
        onSelectVersion = onSelectVersion,
        onDeleteCurrentVersion = onDeleteCurrentVersion,
        onRunMidweekCheck = onRunMidweekCheck,
        onRunMidweekRevise = onRunMidweekRevise,
        onRunWeekendReview = onRunWeekendReview,
        onClose = onClose,
    )
    return
}

@Suppress("UnusedPrivateMember")
@Composable
private fun LegacyNearGroundExpandedDetailPanelUnused(
    nearStage: NearStageState?,
    expandedCardKey: String?,
    busyLabel: String?,
    onSelectCardKey: (String) -> Unit,
    onSelectVersion: (Int) -> Unit = {},
    onDeleteCurrentVersion: ((Int) -> Unit)? = null,
    onRunMidweekCheck: () -> Unit,
    onRunWeekendReview: () -> Unit,
    onClose: () -> Unit,
) {
    val effectiveKey = expandedCardKey ?: "VERDICT"
    val activeCard = nearStage?.cards?.firstOrNull { it.key == effectiveKey }
        ?: nearStage?.cards?.firstOrNull()
    if (nearStage == null || activeCard == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(32.dp))
                .background(AppColors.stageDetailBg)
                .border(1.dp, AppColors.borderMedium, RoundedCornerShape(32.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "正在加载深度研报卷宗...",
                style = PicoTheme.typography.bodyMedium,
                color = AppColors.textSecondary,
            )
        }
        return
    }

    val pageShape = RoundedCornerShape(32.dp)
    val detail = remember(activeCard.detailRaw) { activeCard.detailJson() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(pageShape)
            .background(AppColors.stageDetailBg)
            .border(1.dp, AppColors.borderStrong, pageShape)
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // .report-page-bar + .ed-macro-rail (Ultra-minimalist dot-and-label L1 rail)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = "${nearStage.symbol} · 深度研报",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = AppColors.textMuted,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    nearStage.cards.forEach { c ->
                        val sel = c.key == activeCard.key
                        val itemShape = RoundedCornerShape(6.dp)
                        Row(
                            modifier = Modifier
                                .clip(itemShape)
                                .subtleSpatialHover()
                                .clickable { onSelectCardKey(c.key) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (sel) AppColors.textPrimary else Color(0x47FFFFFF))
                            )
                            Text(
                                text = c.title,
                                style = PicoTheme.typography.labelMedium.copy(
                                    fontSize = 13.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                ),
                                color = if (sel) AppColors.textPrimary else AppColors.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (nearStage.versions.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        nearStage.versions.take(4).forEach { ver ->
                            val isSelVer = ver.id == nearStage.selectedPredictionId
                            val vShape = RoundedCornerShape(999.dp)
                            Box(
                                modifier = Modifier
                                    .clip(vShape)
                                    .background(if (isSelVer) AppColors.textPrimary else Color(0x12FFFFFF))
                                    .clickable { onSelectVersion(ver.id) }
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = "v${ver.version}",
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = if (isSelVer) AppColors.bgCanvas else AppColors.textSecondary,
                                )
                            }
                        }
                    }
                }
                if (!busyLabel.isNullOrBlank()) {
                    Text(
                        text = busyLabel,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                        color = AppColors.amberEditorialTitle,
                        maxLines = 1,
                    )
                }
                val selPredId = nearStage.selectedPredictionId
                if (onDeleteCurrentVersion != null && selPredId != null) {
                    SleekPillButton(
                        label = "删除此记录",
                        small = true,
                        variant = PillVariant.DangerSoft,
                        onClick = { onDeleteCurrentVersion(selPredId) },
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                StageReliableCloseButton(onClick = onClose)
            }
        }

        EditorialHairline()

        // Scrollable Unboxed Editorial Magazine Content
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            when (activeCard.key) {
                "VERDICT" -> JudgeVerdictEditorialView(detail = detail)
                "BULL" -> StanceDebateEditorialView(
                    stanceLabel = "多方盲测立论与交叉质证",
                    kicker = "BULL CASE · ROUND 1 & ROUND 2",
                    tone = "bull",
                    indexColor = Color(0xFFE8807E),
                    r1 = detail.optJSONObject("bull_r1"),
                    r2 = detail.optJSONObject("bull_r2"),
                )
                "BEAR" -> StanceDebateEditorialView(
                    stanceLabel = "空方风险审视与反驳质证",
                    kicker = "BEAR CASE · ROUND 1 & ROUND 2",
                    tone = "bear",
                    indexColor = Color(0xFF5FCF95),
                    r1 = detail.optJSONObject("bear_r1"),
                    r2 = detail.optJSONObject("bear_r2"),
                )
                "PLAYBOOK_T1" -> PlaybookAndPatrolEditorialView(
                    detail = detail,
                    hasPrediction = nearStage.hasPrediction,
                    onRunMidweekCheck = onRunMidweekCheck,
                )
                "REVIEW" -> WeekendReviewEditorialView(
                    detail = detail,
                    hasPrediction = nearStage.hasPrediction,
                    onRunWeekendReview = onRunWeekendReview,
                )
            }
        }
    }
}

@Composable
private fun JudgeVerdictEditorialView(detail: JSONObject) {
    val j2 = detail.optJSONObject("judge_r2")
    val j1 = detail.optJSONObject("judge_r1")
    if (j2 == null || j2.length() == 0) {
        EmptyEditorialPrompt("尚未生成本自然周裁判终审裁决，请点击下方牌组工具栏【＋ 发起推演】。")
        return
    }

    val rating = detail.optString("lights_rating", "留灯观望")
    val rTone = AppColors.ratingTone(rating)
    val headlineColor = AppColors.toneEditorialHeadline(rTone)
    val weekLabel = detail.optString("week_label", "--")
    val direction = detail.optString("expected_direction", "--")
    val summary = j2.optString("verdict_summary").ifBlank { j2.optString("reasoning") }

    val rangeArr = detail.optJSONArray("expected_range_pct")
    val lowP = rangeArr?.optDouble(0)
    val highP = rangeArr?.optDouble(1)
    val rangeText = if (lowP != null && highP != null && !lowP.isNaN() && !highP.isNaN()) {
        String.format(Locale.US, "%+.1f%% ~ %+.1f%%", lowP, highP)
    } else "--"
    val supText = detail.opt("support_price")?.toString()?.takeIf { it != "null" && it.isNotBlank() } ?: "--"
    val resText = detail.opt("resistance_price")?.toString()?.takeIf { it != "null" && it.isNotBlank() } ?: "--"
    val confText = detail.opt("confidence")?.toString()?.takeIf { it != "null" && it.isNotBlank() }?.let { "$it%" } ?: "--"

    // 1. Editorial Frontpiece (.ed-kicker + .ed-front-title + .ed-front-lead)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "FINAL BLIND VERDICT · $weekLabel · 方向 $direction",
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.1.sp,
            ),
            color = AppColors.textMuted,
        )
        Text(
            text = rating,
            style = PicoTheme.typography.headlineMedium.copy(
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = headlineColor,
        )
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                style = PicoTheme.typography.bodyLargeMultiline.copy(
                    fontSize = 15.sp,
                    lineHeight = 24.sp,
                ),
                color = Color(0xFFE6E6EC),
            )
        }
    }

    // 2. 3-Column Vertical-Hairline Figures (.ed-front-figures)
    EditorialThreeFiguresRow(
        col1Value = rangeText,
        col1ValueColor = headlineColor,
        col1Label = "自然周预估波动带",
        col2Value = "$supText / $resText",
        col2ValueColor = AppColors.textPrimary,
        col2Label = "盲测支撑位 / 压力位",
        col3Value = confText,
        col3ValueColor = AppColors.textPrimary,
        col3Label = "双轮交叉质证置信度",
    )

    // 3. Left-Bordered Invalidation Directive (.ed-front-directive)
    val trigs = parseEditorialPoints(detail.optJSONArray("invalidation_triggers"))
    if (trigs.isNotEmpty()) {
        EditorialDirectiveBlock(
            kicker = "证伪失效边界 (INVALIDATION TRIGGERS)",
            lines = trigs.map { pt ->
                listOf(pt.title, pt.body).filter { it.isNotBlank() }.joinToString("：")
            },
        )
    }

    // 4. Judicial R1 Disputes & R2 Fact-Check Findings (.arg-static-row)
    val disputes = parseEditorialPoints(j1?.optJSONArray("key_disputes"))
    if (disputes.isNotEmpty()) {
        EditorialSectionHeading("一审非锚定核心争议焦点")
        EditorialNumberedRows(points = disputes, indexColor = AppColors.accentBlue)
    }

    val fc = detail.optJSONObject("dispute_fact_check")
    val verified = parseEditorialPoints(fc?.optJSONArray("verified_facts") ?: fc?.optJSONArray("findings"))
    if (verified.isNotEmpty()) {
        EditorialSectionHeading("二轮定向联网追证核查")
        EditorialNumberedRows(points = verified, indexColor = AppColors.amberEditorialTitle)
    }

    // 5. Web Evidence Citations Pool ([G#] / [追证#] / V3 v_web_items)
    val webV3 = detail.optJSONArray("v_web_items")
    val web1 = detail.optJSONArray("r1_web_items")
    val web2 = detail.optJSONArray("r2_followup_items")
    val webPoints = ArrayList<EditorialPoint>()
    listOfNotNull(webV3, web2, web1).forEach { arr ->
        for (i in 0 until minOf(arr.length(), 6)) {
            val w = arr.optJSONObject(i) ?: continue
            val site = w.optString("site").ifBlank { w.optString("domain", "Web") }
            val dt = w.optString("date")
            webPoints += EditorialPoint(
                title = w.optString("title"),
                body = w.optString("snippet"),
                citations = listOfNotNull(site.takeIf { it.isNotBlank() }, dt.takeIf { it.isNotBlank() }),
            )
        }
    }
    if (webPoints.isNotEmpty()) {
        EditorialSectionHeading("外部溯源证据池")
        EditorialNumberedRows(points = webPoints, indexColor = AppColors.textSecondary, highlightBlueBadges = true)
    }
}

@Composable
private fun StanceDebateEditorialView(
    stanceLabel: String,
    kicker: String,
    tone: String,
    indexColor: Color,
    r1: JSONObject?,
    r2: JSONObject?,
) {
    if (r1 == null || r1.length() == 0) {
        EmptyEditorialPrompt("本自然周尚未生成 $stanceLabel 记录，请点击下方牌组工具栏【＋ 发起推演】。")
        return
    }

    val headlineColor = AppColors.toneEditorialHeadline(tone)
    val thesis = r1.optString("core_thesis")
        .ifBlank { r1.optString("thesis") }
        .ifBlank { r1.optString("summary") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = kicker,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.1.sp,
            ),
            color = AppColors.textMuted,
        )
        Text(
            text = stanceLabel,
            style = PicoTheme.typography.headlineSmall.copy(
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = headlineColor,
        )
        if (thesis.isNotBlank()) {
            Text(
                text = thesis,
                style = PicoTheme.typography.bodyLargeMultiline.copy(
                    fontSize = 15.sp,
                    lineHeight = 24.sp,
                ),
                color = Color(0xFFE6E6EC),
            )
        }
    }

    val r1Points = parseEditorialPoints(
        r1.optJSONArray("key_points")
            ?: r1.optJSONArray("points")
            ?: r1.optJSONArray("arguments")
            ?: r1.optJSONArray("risk_factors")
    )
    if (r1Points.isNotEmpty()) {
        EditorialSectionHeading("第一轮独立盲测核心论据")
        EditorialNumberedRows(points = r1Points, indexColor = indexColor)
    }

    val catalysts = parseEditorialPoints(
        r1.optJSONArray("catalysts") ?: r1.optJSONArray("invalidation_conditions")
    )
    if (catalysts.isNotEmpty()) {
        EditorialDirectiveBlock(
            kicker = "催化与边界条件",
            lines = catalysts.map { listOf(it.title, it.body).filter { s -> s.isNotBlank() }.joinToString("：") },
        )
    }

    if (r2 != null && r2.length() > 0) {
        val finalSum = r2.optString("final_summary")
            .ifBlank { r2.optString("updated_thesis") }
            .ifBlank { r2.optString("rebuttal") }
        if (finalSum.isNotBlank()) {
            EditorialDirectiveBlock(
                kicker = "第二轮交叉质证修正总结",
                lines = listOf(finalSum),
            )
        }

        val answers = parseEditorialPoints(r2.optJSONArray("judge_answers") ?: r2.optJSONArray("answers_to_judge"))
        if (answers.isNotEmpty()) {
            EditorialSectionHeading("回应一审裁判质询")
            EditorialNumberedRows(points = answers, indexColor = AppColors.accentBlue)
        }

        val rebuttals = parseEditorialPoints(r2.optJSONArray("rebuttals") ?: r2.optJSONArray("counter_arguments"))
        if (rebuttals.isNotEmpty()) {
            EditorialSectionHeading("针对对手立论反驳")
            EditorialNumberedRows(points = rebuttals, indexColor = indexColor)
        }

        val concessions = parseEditorialPoints(r2.optJSONArray("concessions"))
        if (concessions.isNotEmpty()) {
            EditorialSectionHeading("诚实承认的客观盲点 (Concessions)")
            EditorialNumberedRows(points = concessions, indexColor = Color(0xFFE5B866))
        }
    }
}

@Composable
private fun PlaybookAndPatrolEditorialView(
    detail: JSONObject,
    hasPrediction: Boolean,
    onRunMidweekCheck: () -> Unit,
) {
    val pos = detail.optJSONObject("position") ?: JSONObject()
    val pa = detail.optJSONObject("position_advice") ?: JSONObject()
    val checks = detail.optJSONArray("midweek_checks") ?: JSONArray()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "POST-VERDICT PLAYBOOK & T+1 DISCIPLINE",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.1.sp,
                ),
                color = AppColors.textMuted,
            )
            Text(
                text = "四分支持仓应对预案与盘中快检",
                style = PicoTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = AppColors.textPrimary,
            )
        }

        if (hasPrediction) {
            SleekPillButton(
                label = "＋ 执行盘中 T+1 快检",
                small = true,
                variant = PillVariant.Primary,
                onClick = onRunMidweekCheck,
            )
        }
    }

    val totalShares = pos.optDouble("shares", 0.0).toInt()
    val sellableShares = pos.optDouble("sellable_shares", 0.0).toInt()
    val lockedShares = pos.optDouble("t1_locked_shares", 0.0).toInt()

    EditorialThreeFiguresRow(
        col1Value = "${totalShares}股",
        col1ValueColor = AppColors.textPrimary,
        col1Label = "当前真实总持仓",
        col2Value = "${sellableShares}股",
        col2ValueColor = if (sellableShares > 0) AppColors.bearEditorialTitle else AppColors.textSecondary,
        col2Label = "今日立即可卖",
        col3Value = "${lockedShares}股",
        col3ValueColor = if (lockedShares > 0) AppColors.amberEditorialTitle else AppColors.textMuted,
        col3Label = "A股 T+1 冻结锁定",
    )

    if (pa.length() > 0) {
        val branches = listOf(
            "核心应对主线" to pa.optString("core_strategy").ifBlank { pa.optString("current_position_assessment") },
            "上攻突破压力应对" to pa.optString("upside_plan").ifBlank { pa.optString("breakout_plan") },
            "回踩 / 跌破支撑风控" to pa.optString("downside_plan").ifBlank { pa.optString("breakdown_defense") },
            "缩量区间震荡处理" to pa.optString("range_bound_plan").ifBlank { pa.optString("sideways_plan") },
        ).filter { it.second.isNotBlank() }
            .map { (k, v) -> EditorialPoint(title = k, body = v, citations = emptyList()) }

        if (branches.isNotEmpty()) {
            EditorialSectionHeading("盲测锁定后生成的四分支操作预案")
            EditorialNumberedRows(points = branches, indexColor = AppColors.accentBlue)
        }
    }

    if (checks.length() > 0) {
        EditorialSectionHeading("周中 T+1 纪律巡检时间轴 (${checks.length()})")
        val checkPoints = (0 until checks.length()).mapNotNull { idx ->
            val ck = checks.optJSONObject(idx) ?: return@mapNotNull null
            val ag = ck.optJSONObject("action_guide")
            val badge = ag?.optString("label")?.takeIf { it.isNotBlank() } ?: ck.optString("severity")
            val bodyParts = listOfNotNull(
                ck.optString("summary").takeIf { it.isNotBlank() },
                ag?.optString("detail")?.takeIf { it.isNotBlank() }?.let { "纪律提示：$it" },
            )
            EditorialPoint(
                title = "${ck.optString("check_time")} · 现价 ¥${ck.opt("current_price")}",
                body = bodyParts.joinToString("\n"),
                citations = listOfNotNull(badge.takeIf { it.isNotBlank() }),
            )
        }
        EditorialNumberedRows(points = checkPoints, indexColor = AppColors.amberEditorialTitle)
    }
}

@Composable
private fun WeekendReviewEditorialView(
    detail: JSONObject,
    hasPrediction: Boolean,
    onRunWeekendReview: () -> Unit,
) {
    val rv = detail.optJSONObject("review")
    val mems = detail.optJSONArray("active_memories") ?: JSONArray()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "WEEKEND OPEN-BOOK ATTRIBUTION & MEMORY PURIFICATION",
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.1.sp,
                ),
                color = AppColors.textMuted,
            )
            Text(
                text = "自然周收盘开卷复盘与盲点记忆库",
                style = PicoTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = AppColors.textPrimary,
            )
        }

        if (hasPrediction) {
            SleekPillButton(
                label = "＋ 执行周末开卷复盘",
                small = true,
                variant = PillVariant.Primary,
                onClick = onRunWeekendReview,
            )
        }
    }

    if (rv != null && rv.length() > 0) {
        val actualPct = rv.optDouble("actual_pct", Double.NaN)
        val alphaPct = rv.optDouble("alpha_pct", Double.NaN)
        val dirHit = if (rv.optInt("direction_hit") == 1) "方向命中" else "方向偏差"
        val rngHit = if (rv.optInt("range_hit") == 1) "区间命中" else "区间偏出"

        EditorialThreeFiguresRow(
            col1Value = if (actualPct.isNaN()) "--" else String.format(Locale.US, "%+.2f%%", actualPct),
            col1ValueColor = AppColors.signedColor(if (actualPct.isNaN()) null else actualPct),
            col1Label = "真实自然周涨跌幅",
            col2Value = if (alphaPct.isNaN()) "--" else String.format(Locale.US, "%+.2f%%", alphaPct),
            col2ValueColor = AppColors.signedColor(if (alphaPct.isNaN()) null else alphaPct),
            col2Label = "相对基准超额 Alpha",
            col3Value = "$dirHit · $rngHit",
            col3ValueColor = AppColors.textPrimary,
            col3Label = "盲测客观核验结果",
        )

        val md = rv.optString("review_markdown")
        if (md.isNotBlank()) {
            EditorialDirectiveBlock(
                kicker = "收盘实盘归因 (${rv.optString("week_label")})",
                lines = listOf(md),
            )
        }
    } else {
        EmptyEditorialPrompt(
            "目标自然周周五 15:00 收盘后点击右上角【＋ 执行周末开卷复盘】，系统将对照真实周K高低收与板块基准 Alpha 客观归因，并自动证伪淘汰失效盲点记忆。"
        )
    }

    if (mems.length() > 0) {
        val memPoints = (0 until mems.length()).mapNotNull { idx ->
            val m = mems.optJSONObject(idx) ?: return@mapNotNull null
            val scopeTag = if (m.isNull("symbol") || m.optString("symbol").isBlank()) "全局" else m.optString("symbol")
            val regime = m.optString("regime_tag", "通用")
            val valCnt = "验证${m.optInt("validated_count")}次"
            EditorialPoint(
                title = "",
                body = m.optString("lesson"),
                citations = listOf(scopeTag, regime, valCnt),
            )
        }
        if (memPoints.isNotEmpty()) {
            EditorialSectionHeading("当前生效裁判结构性盲点核对清单 (${memPoints.size})")
            EditorialNumberedRows(points = memPoints, indexColor = AppColors.accentBlue, highlightBlueBadges = true)
        }
    }
}

@Composable
private fun EditorialThreeFiguresRow(
    col1Value: String,
    col1ValueColor: Color,
    col1Label: String,
    col2Value: String,
    col2ValueColor: Color,
    col2Label: String,
    col3Value: String,
    col3ValueColor: Color,
    col3Label: String,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        EditorialHairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorialFigureCell(
                value = col1Value,
                valueColor = col1ValueColor,
                label = col1Label,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(38.dp)
                    .background(AppColors.borderSubtle)
            )
            EditorialFigureCell(
                value = col2Value,
                valueColor = col2ValueColor,
                label = col2Label,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 20.dp),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(38.dp)
                    .background(AppColors.borderSubtle)
            )
            EditorialFigureCell(
                value = col3Value,
                valueColor = col3ValueColor,
                label = col3Label,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 20.dp),
            )
        }
        EditorialHairline()
    }
}

@Composable
private fun EditorialFigureCell(
    value: String,
    valueColor: Color,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = value,
            style = PicoTheme.typography.titleLarge.copy(
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            ),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
            color = AppColors.textMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun EditorialDirectiveBlock(
    kicker: String,
    lines: List<String>,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .background(AppColors.textPrimary)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = kicker,
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                ),
                color = AppColors.textSecondary,
            )
            lines.forEach { line ->
                Text(
                    text = line,
                    style = PicoTheme.typography.bodyMediumMultiline.copy(
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                    ),
                    color = AppColors.textEditorialBody,
                )
            }
        }
    }
}

@Composable
private fun EditorialSectionHeading(title: String) {
    Text(
        text = title,
        style = PicoTheme.typography.labelMedium.copy(
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
        ),
        color = AppColors.textSecondary,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun EditorialNumberedRows(
    points: List<EditorialPoint>,
    indexColor: Color,
    highlightBlueBadges: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        points.forEachIndexed { idx, pt ->
            EditorialHairline(Color(0x12FFFFFF))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = String.format(Locale.US, "%02d", idx + 1),
                    style = PicoTheme.typography.labelMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = indexColor,
                    modifier = Modifier.padding(top = 2.dp),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (pt.title.isNotBlank()) {
                        Text(
                            text = pt.title,
                            style = PicoTheme.typography.titleSmall.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AppColors.textPrimary,
                        )
                    }
                    if (pt.body.isNotBlank()) {
                        Text(
                            text = pt.body,
                            style = PicoTheme.typography.bodyMediumMultiline.copy(
                                fontSize = 13.5.sp,
                                lineHeight = 21.sp,
                            ),
                            color = AppColors.textEditorialBody,
                        )
                    }
                    if (pt.citations.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            pt.citations.take(5).forEach { cid ->
                                EvidenceIdBadge(text = cid, highlightBlue = highlightBlueBadges)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StageReliableCloseButton(
    onClick: () -> Unit,
    label: String = "关闭",
) {
    val latestOnClick by rememberUpdatedState(onClick)
    val pillShape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(pillShape)
            .background(Color(0xF52A2B31))
            .border(1.dp, Color(0x45FFFFFF), pillShape)
            .subtleSpatialHover(scaleOnHover = 1.06f)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    latestOnClick()
                    waitForUpOrCancellation()?.consume()
                }
            }
            .padding(horizontal = 15.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "✕",
            style = PicoTheme.typography.labelMedium.copy(
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = Color.White,
        )
        Text(
            text = label,
            style = PicoTheme.typography.labelMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = Color(0xFFF2F2F7),
            maxLines = 1,
        )
    }
}

@Composable
private fun EmptyEditorialPrompt(message: String) {
    Text(
        text = message,
        style = PicoTheme.typography.bodyLargeMultiline.copy(
            fontSize = 14.5.sp,
            lineHeight = 23.sp,
        ),
        color = AppColors.textSecondary,
        modifier = Modifier.padding(vertical = 12.dp),
    )
}
