package com.aenua.lightsout.xr.ui.charts

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aenua.lightsout.xr.model.*
import com.aenua.lightsout.xr.theme.AppColors
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.aenua.lightsout.xr.ui.components.subtleSpatialHover
import java.util.Locale
import kotlin.math.*

private data class DaySpan(val date: String, val start: Int, val end: Int)

private data class ActiveIntradayView(
    val series: List<IntradayPoint>,
    val s: Int,
    val e: Int,
    val res: String, // "1m" or "5m"
)

private data class Uniform5mCacheKey(
    val symbol: String,
    val count5m: Int,
    val last5mDt: String,
    val count1m: Int,
    val last1mDt: String,
    val last1mPriceBits: Long,
    val countLegacy: Int,
)

private val uniform5mSeriesCache = java.util.concurrent.ConcurrentHashMap<Uniform5mCacheKey, List<IntradayPoint>>()

private fun fmtPrice2(v: Double?, decimals: Int = 2): String =
    if (v == null || v.isNaN()) "--" else String.format(Locale.US, "%.${decimals}f", v)

private fun chartPriceDecimals(symbol: String, maxPrice: Double, span: Double): Int {
    val isFiveDigitHk = symbol.length == 5 && symbol.startsWith("0")
    return when {
        (isFiveDigitHk && maxPrice < 20.0) || span < 0.25 -> 3
        maxPrice >= 1000.0 && span >= 10.0 -> 1
        else -> 2
    }
}

/**
 * Aggregates chronological 1-minute intraday ticks into standard 5-minute bars (`09:35..11:30/12:00`,
 * `13:05..15:00/16:00`) and merges them onto `panel.intradayPoints5m` so multi-stock timelines across
 * A-share (`5m` + `1m`), HKEX (`00752`, `1m` only), and NEEQ (`874660`, `1m` only) share an exact,
 * uniform 5-minute resolution with true 5-minute summed volumes.
 */
fun buildUniform5mIntradaySeries(panel: StockMarketPanel): List<IntradayPoint> {
    val last1m = panel.intradayPoints1m.lastOrNull()
    val cacheKey = Uniform5mCacheKey(
        symbol = panel.symbol,
        count5m = panel.intradayPoints5m.size,
        last5mDt = panel.intradayPoints5m.lastOrNull()?.datetime.orEmpty(),
        count1m = panel.intradayPoints1m.size,
        last1mDt = last1m?.datetime.orEmpty(),
        last1mPriceBits = java.lang.Double.doubleToRawLongBits(last1m?.price ?: 0.0),
        countLegacy = panel.intradayPoints.size,
    )
    uniform5mSeriesCache[cacheKey]?.let { return it }

    val computed = computeUniform5mIntradaySeriesUncached(panel)
    if (uniform5mSeriesCache.size > 64) {
        uniform5mSeriesCache.clear()
    }
    uniform5mSeriesCache[cacheKey] = computed
    return computed
}

private fun computeUniform5mIntradaySeriesUncached(panel: StockMarketPanel): List<IntradayPoint> {
    val isHk = panel.market.equals("hk", ignoreCase = true) || (panel.symbol.length == 5 && panel.symbol.startsWith("0"))
    val src1m = panel.intradayPoints1m.ifEmpty {
        if (panel.intradayPoints5m.isEmpty()) panel.intradayPoints else emptyList()
    }

    val resampledFrom1m = ArrayList<IntradayPoint>(src1m.size / 4 + 8)
    if (src1m.isNotEmpty()) {
        var curBucketKey = ""
        var curDate = ""
        var curTime = ""
        var curPrice = 0.0
        var curAvg: Double? = null
        var curVol = 0.0
        var curAmt = 0.0
        var hasAmt = false
        var curPrevClose: Double? = null

        fun flushBucket() {
            if (curBucketKey.isNotEmpty()) {
                resampledFrom1m.add(
                    IntradayPoint(
                        datetime = curBucketKey,
                        date = curDate,
                        time = curTime,
                        price = curPrice,
                        avgPrice = curAvg,
                        volume = curVol,
                        amount = if (hasAmt) curAmt else null,
                        prevClose = curPrevClose,
                    )
                )
            }
        }

        for (pt in src1m) {
            val dt = pt.datetime
            if (dt.length < 16) continue
            val dStr = pt.date.ifBlank { dt.substring(0, 10) }
            val hh = dt.substring(11, 13).toIntOrNull() ?: continue
            val mm = dt.substring(14, 16).toIntOrNull() ?: continue
            val totalMin = hh * 60 + mm
            val bucketMin = when {
                totalMin <= 570 -> 575 // 09:30 open auction folds into 09:35 bar (matches Sina/EM 5m)
                !isHk && totalMin in 691..779 -> 690 // clamp stray A-share midday tick to 11:30
                isHk && totalMin in 721..779 -> 720 // clamp stray HK midday tick to 12:00
                totalMin == 780 -> 785 // 13:00 afternoon open folds into 13:05 bar (matches Sina/EM 5m)
                !isHk && totalMin > 900 -> 900 // clamp A-share 15:01..15:05 fixed-price into 15:00
                isHk && totalMin > 960 -> 960 // clamp HK 16:01..16:10 closing auction into 16:00
                else -> ((totalMin + 4) / 5) * 5
            }
            val bTime = String.format(Locale.US, "%02d:%02d", bucketMin / 60, bucketMin % 60)
            val bKey = "$dStr $bTime"
            if (bKey != curBucketKey) {
                flushBucket()
                curBucketKey = bKey
                curDate = dStr
                curTime = bTime
                curPrice = pt.price
                curAvg = pt.avgPrice
                curVol = pt.volume
                curAmt = pt.amount ?: 0.0
                hasAmt = pt.amount != null
                curPrevClose = pt.prevClose
            } else {
                curPrice = pt.price
                if (pt.avgPrice != null) curAvg = pt.avgPrice
                curVol += pt.volume
                if (pt.amount != null) {
                    curAmt += pt.amount
                    hasAmt = true
                }
                if (pt.prevClose != null) curPrevClose = pt.prevClose
            }
        }
        flushBucket()
    }

    if (panel.intradayPoints5m.isEmpty()) return resampledFrom1m
    if (resampledFrom1m.isEmpty()) return panel.intradayPoints5m

    val merged = java.util.TreeMap<String, IntradayPoint>()
    for (pt in panel.intradayPoints5m) {
        if (pt.datetime.isNotBlank()) merged[pt.datetime] = pt
    }
    // Overlay resampled recent 5-day 5m bars so live intraday stays up-to-the-minute with genuine 5m summed volume
    for (pt in resampledFrom1m) {
        if (pt.datetime.isNotBlank()) merged[pt.datetime] = pt
    }
    return merged.values.toList()
}

private fun fmtSharesVol(handsVal: Double?): String {
    val shares = (handsVal ?: 0.0) * 100.0
    if (shares <= 0.0 || shares.isNaN()) return "--"
    return when {
        shares >= 1e8 -> String.format(Locale.US, "%.2f亿股", shares / 1e8)
        shares >= 1e4 -> String.format(Locale.US, "%.0f万股", shares / 1e4)
        else -> "${shares.roundToLong()}股"
    }
}

private fun fmtVolAxisTick(shares: Double): String {
    if (shares <= 0.0) return "0"
    return when {
        shares >= 1e8 -> String.format(Locale.US, "%.2f亿", shares / 1e8)
        shares >= 1e4 -> String.format(Locale.US, "%.0f万", shares / 1e4)
        else -> shares.roundToLong().toString()
    }
}

private fun fmtYuanAmount(yuanVal: Double?): String {
    val v = yuanVal ?: 0.0
    if (v <= 0.0 || v.isNaN()) return "--"
    return when {
        v >= 1e8 -> String.format(Locale.US, "%.2f亿", v / 1e8)
        v >= 1e4 -> String.format(Locale.US, "%.0f万", v / 1e4)
        else -> "${v.roundToLong()}元"
    }
}

private fun niceStep(range: Double, targetTicks: Int): Double {
    if (range <= 0.0 || !range.isFinite()) return 1.0
    val rough = range / targetTicks.coerceAtLeast(1)
    val pow10 = 10.0.pow(floor(log10(rough)))
    val norm = rough / pow10
    val step = when {
        norm <= 1.2 -> 1.0
        norm <= 2.2 -> 2.0
        norm <= 5.5 -> 5.0
        else -> 10.0
    }
    return step * pow10
}

private fun computeSmaSeries(bars: List<KlineBar>, window: Int): Array<Double?> {
    val out = arrayOfNulls<Double>(bars.size)
    if (bars.isEmpty() || window <= 0) return out
    var sum = 0.0
    for (i in bars.indices) {
        sum += bars[i].close
        if (i >= window) sum -= bars[i - window].close
        if (i >= window - 1) out[i] = sum / window
    }
    return out
}

/**
 * Full Interactive Web-Parity Stock Chart + Bottom Draggable Timeline Range/Cycle Slider
 * (`src/app/static/app.js` `klineChart` + `#kline-slider-canvas` ported 1:1 to Spatial Compose):
 * - Dynamic `.kline-ohlcv-bar` readout updating live on XR ray hover / tap / scrub
 * - Clickable `.kline-ma-legend` toggles (`MA5/10/20/60`) in K-Line mode, or `#kline-intraday-legend`
 *   with hybrid `1分钟 / 5分钟` `1~30日分时` span pill in Intraday mode
 * - Main borderless canvas with Left Price/Vol Y-Axis, Right `%` Y-Axis (intraday), X-Axis Date/Time ticks,
 *   vertical day dividers, Judge R2 Support/Resistance dashed lines + pill badges, ray-hover crosshair, and drag-pan
 * - Bottom `#kline-slider-canvas` sparkline range scrubber: drag left/right handles to zoom/switch time cycles
 *   (e.g. `1日 ~ 30日分时`, or `20根 ~ 1200根` K-lines), or drag/tap the window to pan across historical periods!
 */
@Composable
fun InteractiveWebStockChartStage(
    panel: StockMarketPanel,
    maVisible: Map<String, Boolean>,
    onToggleMa: (String) -> Unit,
    modifier: Modifier = Modifier,
    showSlider: Boolean = true,
    externalKeyRange: Pair<String, String>? = null,
    externalMasterKeys: List<String>? = null,
    externalMasterRes: String = "5m",
    onExternalPanByBars: ((Int) -> Unit)? = null,
) {
    val isIntraday = panel.period == "intraday"
    val density = LocalDensity.current.density
    val useMasterTimeline = !externalMasterKeys.isNullOrEmpty()
    val masterKeys = externalMasterKeys ?: emptyList()

    // Hybrid intraday backbone (up to 30 trading days at 5m, with automatic 1m switch on recent 5 days)
    val intraBackbone = remember(panel.symbol, panel.intradayPoints5m, panel.intradayPoints1m, panel.intradayPoints) {
        when {
            panel.intradayPoints5m.isNotEmpty() -> panel.intradayPoints5m
            panel.intradayPoints1m.isNotEmpty() -> panel.intradayPoints1m
            else -> panel.intradayPoints
        }
    }
    val intraBackboneRes = if (panel.intradayPoints5m.isNotEmpty()) "5m" else "1m"
    val intraAllDates = remember(panel.intradayDates, intraBackbone) {
        if (panel.intradayDates.isNotEmpty()) panel.intradayDates
        else intraBackbone.map { it.date }.filter { it.isNotEmpty() }.distinct()
    }

    val backboneSize = if (isIntraday) intraBackbone.size else panel.bars.size

    fun minWindowSize(): Int {
        if (backboneSize <= 0) return 1
        return if (isIntraday) {
            min(if (intraBackboneRes == "5m") 6 else 30, backboneSize)
        } else {
            min(20, backboneSize)
        }
    }

    fun defaultWindowRange(): Pair<Int, Int> {
        if (backboneSize <= 1) return 0 to max(0, backboneSize - 1)
        if (isIntraday) {
            // Default to latest 5 trading days (high-res 1-min); drag bottom slider left to view up to 30 days
            if (intraAllDates.isNotEmpty()) {
                val targetStartDate = intraAllDates[max(0, intraAllDates.size - 5)]
                val idx = intraBackbone.indexOfFirst { it.date >= targetStartDate }
                val s = if (idx >= 0) idx else 0
                return s to (backboneSize - 1)
            }
            return 0 to (backboneSize - 1)
        }
        val win = when (panel.period) {
            "week" -> 100
            "month" -> 80
            else -> 120
        }
        val end = backboneSize - 1
        val start = max(0, backboneSize - win)
        return start to end
    }

    fun clampWindow(rawS: Int, rawE: Int): Pair<Int, Int> {
        if (backboneSize <= 1) return 0 to max(0, backboneSize - 1)
        val minWin = minWindowSize()
        var s = rawS
        var e = rawE
        if (e - s + 1 < minWin) {
            val mid = (s + e) / 2
            s = mid - (minWin / 2)
            e = s + minWin - 1
        }
        if (s < 0) {
            e = min(backboneSize - 1, e - s)
            s = 0
        }
        if (e > backboneSize - 1) {
            s = max(0, s - (e - (backboneSize - 1)))
            e = backboneSize - 1
        }
        return s to e
    }

    // Window indices [startIdx, endIdx] reset cleanly when stock / period / adjust changes
    val seriesIdentity = "${panel.symbol}_${panel.period}_${panel.adjust}_$backboneSize"
    var internalStartIdx by remember(seriesIdentity) { mutableIntStateOf(defaultWindowRange().first) }
    var internalEndIdx by remember(seriesIdentity) { mutableIntStateOf(defaultWindowRange().second) }
    var hoverIdx by remember(seriesIdentity) { mutableStateOf<Int?>(null) }
    // Read ONLY inside Canvas draw scope (and quantized to >=1.5px) so 90Hz gaze micro-tremor NEVER triggers Compose recomposition!
    val hoverYState = remember(seriesIdentity) { mutableStateOf<Float?>(null) }

    // Synchronize to shared multi-stock timeline range when `externalKeyRange` is provided
    val resolvedExternalRange: Pair<Int, Int>? = remember(
        externalKeyRange,
        isIntraday,
        intraBackbone,
        panel.bars,
        backboneSize,
    ) {
        if (externalKeyRange == null || backboneSize <= 1) {
            null
        } else {
            val (minKey, maxKey) = externalKeyRange
            if (isIntraday) {
                val rawS = intraBackbone.indexOfFirst { it.datetime >= minKey }
                val rawE = intraBackbone.indexOfLast { it.datetime <= maxKey }
                if (rawS >= 0 && rawE >= rawS) {
                    clampWindow(rawS, rawE)
                } else if (rawS >= 0) {
                    clampWindow(rawS, backboneSize - 1)
                } else {
                    clampWindow(0, backboneSize - 1)
                }
            } else {
                val rawS = panel.bars.indexOfFirst { it.date >= minKey }
                val rawE = panel.bars.indexOfLast { it.date <= maxKey }
                if (rawS >= 0 && rawE >= rawS) {
                    clampWindow(rawS, rawE)
                } else if (rawS >= 0) {
                    clampWindow(rawS, backboneSize - 1)
                } else {
                    clampWindow(0, backboneSize - 1)
                }
            }
        }
    }

    val startIdx = resolvedExternalRange?.first ?: internalStartIdx
    val endIdx = resolvedExternalRange?.second ?: internalEndIdx

    // Precompute full-series SMAs for K-Line mode (`computeSmaSeries` in `app.js`)
    val ma5Series = remember(panel.bars) { computeSmaSeries(panel.bars, 5) }
    val ma10Series = remember(panel.bars) { computeSmaSeries(panel.bars, 10) }
    val ma20Series = remember(panel.bars) { computeSmaSeries(panel.bars, 20) }
    val ma60Series = remember(panel.bars) { computeSmaSeries(panel.bars, 60) }

    // Master-timeline slot mapping for multi-stock comparison:
    // Every stock plots strictly onto its matching dates/timestamps; missing/out-of-range slots stay BLANK instead of compressing!
    val barIdxByDate = remember(panel.bars) {
        val m = HashMap<String, Int>(panel.bars.size * 2)
        panel.bars.forEachIndexed { idx, b -> m[b.date] = idx }
        m
    }
    val masterBarSlots = remember(useMasterTimeline, isIntraday, masterKeys, barIdxByDate) {
        if (!useMasterTimeline || isIntraday) IntArray(0)
        else IntArray(masterKeys.size) { i -> barIdxByDate[masterKeys[i]] ?: -1 }
    }
    val uniformIntra5m = remember(panel.symbol, panel.market, panel.intradayPoints5m, panel.intradayPoints1m, panel.intradayPoints) {
        buildUniform5mIntradaySeries(panel)
    }
    val intra5mByKey = remember(uniformIntra5m) {
        val m = HashMap<String, IntradayPoint>(uniformIntra5m.size * 2 + 4)
        uniformIntra5m.forEach { if (it.datetime.isNotBlank()) m[it.datetime] = it }
        m
    }
    val intra1mByKey = remember(panel.intradayPoints1m, panel.intradayPoints) {
        val src = panel.intradayPoints1m.ifEmpty { panel.intradayPoints }
        val m = HashMap<String, IntradayPoint>(src.size * 2 + 4)
        src.forEach { if (it.datetime.isNotBlank()) m[it.datetime] = it }
        m
    }
    val masterIntraSlots = remember(useMasterTimeline, isIntraday, masterKeys, externalMasterRes, intra1mByKey, intra5mByKey) {
        if (!useMasterTimeline || !isIntraday) emptyArray<IntradayPoint?>()
        else {
            val activeMap = if (externalMasterRes == "1m" && intra1mByKey.isNotEmpty()) intra1mByKey else intra5mByKey
            Array(masterKeys.size) { i -> activeMap[masterKeys[i]] }
        }
    }
    val lastValidMasterBarIdx = remember(masterBarSlots) {
        var found = -1
        for (i in masterBarSlots.indices.reversed()) {
            if (masterBarSlots[i] >= 0) {
                found = masterBarSlots[i]
                break
            }
        }
        found
    }
    val lastValidMasterIntraPt = remember(masterIntraSlots) {
        var found: IntradayPoint? = null
        for (i in masterIntraSlots.indices.reversed()) {
            val pt = masterIntraSlots[i]
            if (pt != null) {
                found = pt
                break
            }
        }
        found
    }

    // Hybrid Resolution Selector (`getActiveIntradayView` in `app.js` lines 1577-1612)
    val activeIntraView = remember(
        isIntraday,
        intraBackbone,
        intraBackboneRes,
        panel.intradayPoints1m,
        panel.intradayDates1m,
        startIdx,
        endIdx,
    ) {
        if (!isIntraday || intraBackbone.isEmpty()) {
            ActiveIntradayView(emptyList(), 0, -1, "1m")
        } else {
            val s = startIdx.coerceIn(0, intraBackbone.lastIndex)
            val e = endIdx.coerceIn(s, intraBackbone.lastIndex)
            val pts1m = panel.intradayPoints1m
            val dates1m = panel.intradayDates1m
            if (intraBackboneRes == "5m" && pts1m.size >= 2 && dates1m.isNotEmpty()) {
                val min1mDate = dates1m.first()
                val max1mDate = dates1m.last()
                val startBar = intraBackbone[s]
                val endBar = intraBackbone[e]
                if (startBar.date >= min1mDate && endBar.date <= max1mDate) {
                    val isDayStart = s == 0 || intraBackbone[s - 1].date != startBar.date
                    val isDayEnd = e == intraBackbone.lastIndex || intraBackbone[e + 1].date != endBar.date
                    val startKey = if (isDayStart) "${startBar.date} 09:30" else startBar.datetime
                    val endKey = if (isDayEnd) "${endBar.date} 15:05" else endBar.datetime
                    var s1 = 0
                    while (s1 < pts1m.lastIndex && pts1m[s1].datetime < startKey) s1++
                    var e1 = pts1m.lastIndex
                    while (e1 > s1 && pts1m[e1].datetime > endKey) e1--
                    if (e1 - s1 >= 2) {
                        ActiveIntradayView(pts1m, s1, e1, "1m")
                    } else {
                        ActiveIntradayView(intraBackbone, s, e, "5m")
                    }
                } else {
                    ActiveIntradayView(intraBackbone, s, e, "5m")
                }
            } else {
                ActiveIntradayView(intraBackbone, s, e, intraBackboneRes)
            }
        }
    }

    val defaultPair = defaultWindowRange()
    val isZoomedOrPanned = backboneSize > 2 && (startIdx != defaultPair.first || endIdx != defaultPair.second)

    // Native Android Paints for crisp axis labels & crosshair badges
    val axisPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.5f * density
            typeface = Typeface.MONOSPACE
            color = android.graphics.Color.parseColor("#8E8E93")
        }
    }
    val badgeBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.parseColor("#3A3A3E")
        }
    }
    val badgeTextPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.5f * density
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            color = android.graphics.Color.parseColor("#F5F5F7")
        }
    }
    val sliderDatePaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9.5f * density
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
            color = android.graphics.Color.argb(170, 161, 161, 170)
        }
    }

    val padLDp = 54.dp
    val padRDp = if (isIntraday) 52.dp else 16.dp
    val padL = padLDp.value * density
    val padR = padRDp.value * density

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // =========================================================================
        // 1. `.kline-ohlcv-bar`: Steady single-row live OHLCV / Intraday Readout
        // =========================================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isIntraday) {
                if (useMasterTimeline) {
                    val hSlot = hoverIdx?.takeIf { it in masterKeys.indices }
                    val pt = if (hSlot != null) masterIntraSlots[hSlot] else lastValidMasterIntraPt
                    if (pt == null) {
                        val lbl = if (hSlot != null) "${masterKeys[hSlot]}  暂无分时成交" else "${masterKeys.firstOrNull().orEmpty()} ~ ${masterKeys.lastOrNull().orEmpty()}  该时段暂无分时数据"
                        Text(lbl, style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace), color = AppColors.textMuted)
                    } else {
                        val baseClose = pt.prevClose ?: panel.intradayPreClose ?: panel.quote?.preClose ?: pt.price
                        val pct = if (baseClose > 0.0) ((pt.price - baseClose) / baseClose) * 100.0 else 0.0
                        val pColor = AppColors.signedColor(pct)
                        Text(
                            text = pt.datetime.ifBlank { pt.time.ifBlank { pt.date } },
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                        val readoutDec = if (panel.symbol.length == 5 && panel.symbol.startsWith("0") && pt.price < 20.0) 3 else 2
                        OhlcvPair("现价", fmtPrice2(pt.price, readoutDec), pColor)
                        Text(
                            text = String.format(Locale.US, "%+.2f%%", pct),
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = pColor,
                        )
                        OhlcvPair("均价", fmtPrice2(pt.avgPrice, readoutDec), AppColors.vwapAmber)
                        OhlcvPair("量", fmtSharesVol(pt.volume), AppColors.textPrimary)
                        OhlcvPair("额", fmtYuanAmount(pt.amount), AppColors.textPrimary)
                    }
                } else {
                    val v = activeIntraView
                    if (v.series.isEmpty() || v.e < v.s) {
                        Text("--  暂无分时走势数据", style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp), color = AppColors.textMuted)
                    } else {
                        val idx = (hoverIdx ?: v.e).coerceIn(v.s, v.e)
                        val pt = v.series[idx]
                        val baseClose = pt.prevClose ?: panel.intradayPreClose ?: panel.quote?.preClose ?: pt.price
                        val pct = if (baseClose > 0.0) ((pt.price - baseClose) / baseClose) * 100.0 else 0.0
                        val pColor = AppColors.signedColor(pct)
                        Text(
                            text = pt.datetime.ifBlank { pt.time.ifBlank { pt.date } },
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                        val readoutDec = if (panel.symbol.length == 5 && panel.symbol.startsWith("0") && pt.price < 20.0) 3 else 2
                        OhlcvPair("现价", fmtPrice2(pt.price, readoutDec), pColor)
                        Text(
                            text = String.format(Locale.US, "%+.2f%%", pct),
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = pColor,
                        )
                        OhlcvPair("均价", fmtPrice2(pt.avgPrice, readoutDec), AppColors.vwapAmber)
                        OhlcvPair("量", fmtSharesVol(pt.volume), AppColors.textPrimary)
                        OhlcvPair("额", fmtYuanAmount(pt.amount), AppColors.textPrimary)
                    }
                }
            } else {
                if (useMasterTimeline) {
                    val hSlot = hoverIdx?.takeIf { it in masterKeys.indices }
                    val bIdx = if (hSlot != null) masterBarSlots[hSlot] else lastValidMasterBarIdx
                    if (bIdx < 0 || bIdx !in panel.bars.indices) {
                        val lbl = if (hSlot != null) "${masterKeys[hSlot]}  当日无成交/未上市" else "${masterKeys.firstOrNull().orEmpty()} ~ ${masterKeys.lastOrNull().orEmpty()}  该时段暂无成交数据"
                        Text(lbl, style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace), color = AppColors.textMuted)
                    } else {
                        val b = panel.bars[bIdx]
                        val prevC = if (bIdx > 0) panel.bars[bIdx - 1].close else b.open
                        val pct = b.changePct ?: if (prevC > 0.0) ((b.close - prevC) / prevC) * 100.0 else 0.0
                        val cCol = AppColors.signedColor(pct)
                        Text(
                            text = b.date,
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textPrimary,
                        )
                        OhlcvPair("收盘", fmtPrice2(b.close), cCol)
                        Text(
                            text = String.format(Locale.US, "%+.2f%%", pct),
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = cCol,
                        )
                        OhlcvPair("开", fmtPrice2(b.open), AppColors.textPrimary)
                        OhlcvPair("高", fmtPrice2(b.high), AppColors.bullRed)
                        OhlcvPair("低", fmtPrice2(b.low), AppColors.bearGreen)
                        OhlcvPair("量", fmtSharesVol(b.volume), AppColors.textPrimary)
                        OhlcvPair("换手", if (b.turnoverPct != null) String.format(Locale.US, "%.2f%%", b.turnoverPct) else "--", AppColors.textPrimary)
                    }
                } else if (panel.bars.isEmpty()) {
                    Text("--  暂无历史 K 线数据", style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp), color = AppColors.textMuted)
                } else {
                    val s = startIdx.coerceIn(0, panel.bars.lastIndex)
                    val e = endIdx.coerceIn(s, panel.bars.lastIndex)
                    val idx = (hoverIdx ?: e).coerceIn(0, panel.bars.lastIndex)
                    val b = panel.bars[idx]
                    val prevC = if (idx > 0) panel.bars[idx - 1].close else b.open
                    val pct = b.changePct ?: if (prevC > 0.0) ((b.close - prevC) / prevC) * 100.0 else 0.0
                    val cCol = AppColors.signedColor(pct)
                    Text(
                        text = b.date,
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textPrimary,
                    )
                    OhlcvPair("收盘", fmtPrice2(b.close), cCol)
                    Text(
                        text = String.format(Locale.US, "%+.2f%%", pct),
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = cCol,
                    )
                    OhlcvPair("开", fmtPrice2(b.open), AppColors.textPrimary)
                    OhlcvPair("高", fmtPrice2(b.high), AppColors.bullRed)
                    OhlcvPair("低", fmtPrice2(b.low), AppColors.bearGreen)
                    OhlcvPair("量", fmtSharesVol(b.volume), AppColors.textPrimary)
                    OhlcvPair("换手", if (b.turnoverPct != null) String.format(Locale.US, "%.2f%%", b.turnoverPct) else "--", AppColors.textPrimary)
                }
            }
        }

        // =========================================================================
        // 2. `.kline-ma-legend` OR `#kline-intraday-legend` + Span Presets & S/R Tags
        // =========================================================================
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isIntraday) {
                val v = activeIntraView
                val visDates = remember(v) {
                    if (v.series.isEmpty() || v.e < v.s) emptyList()
                    else {
                        val list = ArrayList<String>()
                        for (i in v.s..v.e) {
                            val d = v.series[i].date
                            if (d.isNotEmpty() && (list.isEmpty() || list.last() != d)) list.add(d)
                        }
                        list
                    }
                }
                val refPrev = (if (v.series.isNotEmpty() && v.s in v.series.indices) v.series[v.s].prevClose else null)
                    ?: panel.intradayPreClose
                    ?: panel.quote?.preClose

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    LegendLineSwatch(color = AppColors.intradayBlue, label = "分时")
                    LegendLineSwatch(color = AppColors.vwapAmber, label = "均价")
                    Text(
                        text = "┄ 昨收 ${fmtPrice2(refPrev)}",
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = AppColors.textMuted,
                    )

                    // Quick 1D / 5D / 20D intraday span presets alongside free dragging (shown on single-stock chart)
                    if (showSlider && intraAllDates.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(1 to "1日", 5 to "5日", min(20, intraAllDates.size) to "${min(20, intraAllDates.size)}日")
                                .distinctBy { it.first }
                                .forEach { (daysCnt, lbl) ->
                                    val targetDate = intraAllDates[max(0, intraAllDates.size - daysCnt)]
                                    val targetS = intraBackbone.indexOfFirst { it.date >= targetDate }.coerceAtLeast(0)
                                    val isCurPreset = visDates.size == daysCnt && endIdx == backboneSize - 1
                                    QuickSpanChip(label = lbl, active = isCurPreset) {
                                        val clamped = clampWindow(targetS, backboneSize - 1)
                                        internalStartIdx = clamped.first
                                        internalEndIdx = clamped.second
                                        hoverIdx = null
                                    }
                                }
                        }
                    }
                }
            } else {
                val idx = if (useMasterTimeline) {
                    val hSlot = hoverIdx?.takeIf { it in masterKeys.indices }
                    if (hSlot != null) masterBarSlots[hSlot] else lastValidMasterBarIdx
                } else {
                    val e = endIdx.coerceIn(0, (panel.bars.size - 1).coerceAtLeast(0))
                    (hoverIdx ?: e).coerceIn(0, (panel.bars.size - 1).coerceAtLeast(0))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    ClickableMaToggle(
                        color = AppColors.ma5Silver,
                        label = "MA5",
                        value = fmtPrice2(if (idx >= 0) ma5Series.getOrNull(idx) else null),
                        active = maVisible["ma5"] != false,
                        onClick = { onToggleMa("ma5") },
                    )
                    ClickableMaToggle(
                        color = AppColors.ma10Gold,
                        label = "MA10",
                        value = fmtPrice2(if (idx >= 0) ma10Series.getOrNull(idx) else null),
                        active = maVisible["ma10"] != false,
                        onClick = { onToggleMa("ma10") },
                    )
                    ClickableMaToggle(
                        color = AppColors.ma20Purple,
                        label = "MA20",
                        value = fmtPrice2(if (idx >= 0) ma20Series.getOrNull(idx) else null),
                        active = maVisible["ma20"] != false,
                        onClick = { onToggleMa("ma20") },
                    )
                    ClickableMaToggle(
                        color = AppColors.ma60Blue,
                        label = "MA60",
                        value = fmtPrice2(if (idx >= 0) ma60Series.getOrNull(idx) else null),
                        active = maVisible["ma60"] != false,
                        onClick = { onToggleMa("ma60") },
                    )

                    if (!useMasterTimeline && panel.bars.size >= 2) {
                        val s = startIdx.coerceIn(0, panel.bars.lastIndex)
                        val e = endIdx.coerceIn(s, panel.bars.lastIndex)
                        val visCnt = (e - s + 1).coerceAtLeast(1)
                        Text(
                            text = "${visCnt}根 (${panel.bars[s].date} ~ ${panel.bars[e].date})",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = AppColors.textMuted,
                            maxLines = 1,
                        )
                    }
                    if (showSlider && isZoomedOrPanned) {
                        QuickSpanChip(label = "重置窗口", active = false) {
                            val def = defaultWindowRange()
                            internalStartIdx = def.first
                            internalEndIdx = def.second
                            hoverIdx = null
                        }
                    }
                }
            }

            // Right: Judge R2 Support & Resistance Tags
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                panel.corridor?.resistancePrice?.let { res ->
                    if (res > 0) ChartSrTag(label = "推演压力 ${fmtPrice2(res)}", isResistance = true)
                }
                panel.corridor?.supportPrice?.let { sup ->
                    if (sup > 0) ChartSrTag(label = "推演支撑 ${fmtPrice2(sup)}", isResistance = false)
                }
            }
        }

        // =========================================================================
        // 3. `#kline-main-canvas`: Borderless Interactive Candlestick / Intraday Stage
        // =========================================================================
        var mainWidthPx by remember { mutableFloatStateOf(1f) }
        var mainHeightPx by remember { mutableFloatStateOf(1f) }
        val currentClamp by rememberUpdatedState(::clampWindow)
        val curStart by rememberUpdatedState(startIdx)
        val curEnd by rememberUpdatedState(endIdx)
        val curIntraView by rememberUpdatedState(activeIntraView)
        val curUseMaster by rememberUpdatedState(useMasterTimeline)
        val curMasterSize by rememberUpdatedState(masterKeys.size)

        val curOnExternalPan by rememberUpdatedState(onExternalPanByBars)
        val dayDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) }
        val srDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) }
        val badgeRectScratch = remember { RectF() }

        fun updateHoverYQuantized(newY: Float?) {
            val prev = hoverYState.value
            if (newY == null) {
                if (prev != null) hoverYState.value = null
            } else if (prev == null || abs(newY - prev) >= 1.5f) {
                hoverYState.value = newY
            }
        }

        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged {
                    mainWidthPx = it.width.toFloat().coerceAtLeast(1f)
                    mainHeightPx = it.height.toFloat().coerceAtLeast(1f)
                }
                // Live XR ray hover crosshair + horizontal drag-pan
                .pointerInput(seriesIdentity, isIntraday, useMasterTimeline) {
                    awaitPointerEventScope {
                        var dragAnchorX: Float? = null
                        var dragOrigStart = 0
                        var dragOrigEnd = 0
                        var lastAppliedShift = 0
                        var isPanning = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val ch = event.changes.firstOrNull() ?: continue
                            val pos = ch.position
                            val plotW = (mainWidthPx - padL - padR).coerceAtLeast(60f)

                            when (event.type) {
                                PointerEventType.Press -> {
                                    dragAnchorX = pos.x
                                    dragOrigStart = curStart
                                    dragOrigEnd = curEnd
                                    lastAppliedShift = 0
                                    isPanning = false
                                    // Single-stock mode only: update crosshair on press (multi-stock suppresses hover state per spec)
                                    if (!curUseMaster) {
                                        val sVis = if (isIntraday) curIntraView.s else curStart
                                        val eVis = if (isIntraday) curIntraView.e else curEnd
                                        val cnt = (eVis - sVis + 1).coerceAtLeast(1)
                                        if (cnt > 1) {
                                            val slot = plotW / cnt
                                            val rel = floor((pos.x - padL) / slot).toInt()
                                            val nextIdx = (sVis + rel).coerceIn(sVis, eVis)
                                            if (hoverIdx != nextIdx) hoverIdx = nextIdx
                                            updateHoverYQuantized(pos.y)
                                        }
                                    }
                                }
                                PointerEventType.Move -> {
                                    if (ch.pressed && dragAnchorX != null) {
                                        val dx = pos.x - dragAnchorX!!
                                        if (!isPanning && abs(dx) > 7f * density) {
                                            isPanning = true
                                        }
                                        if (isPanning) {
                                            ch.consume()
                                            val span = if (curUseMaster) {
                                                (curMasterSize - 1).coerceAtLeast(1)
                                            } else {
                                                (dragOrigEnd - dragOrigStart).coerceAtLeast(1)
                                            }
                                            val slotW = plotW / (span + 1).coerceAtLeast(1)
                                            val barShift = (-dx / slotW.coerceAtLeast(1.5f)).roundToInt()
                                            val extPan = curOnExternalPan
                                            if (extPan != null) {
                                                val stepDelta = barShift - lastAppliedShift
                                                if (stepDelta != 0) {
                                                    lastAppliedShift = barShift
                                                    extPan(stepDelta)
                                                    if (hoverIdx != null) hoverIdx = null
                                                    updateHoverYQuantized(null)
                                                }
                                            } else {
                                                val (ns, ne) = currentClamp(dragOrigStart + barShift, dragOrigStart + barShift + span)
                                                if (ns != internalStartIdx || ne != internalEndIdx) {
                                                    internalStartIdx = ns
                                                    internalEndIdx = ne
                                                    if (hoverIdx != null) hoverIdx = null
                                                    updateHoverYQuantized(null)
                                                }
                                            }
                                        }
                                    } else if (!curUseMaster) {
                                        // Single-stock XR laser ray hover -> move crosshair without sub-pixel recomposition thrashing
                                        val sVis = if (isIntraday) curIntraView.s else curStart
                                        val eVis = if (isIntraday) curIntraView.e else curEnd
                                        val cnt = (eVis - sVis + 1).coerceAtLeast(1)
                                        if (pos.x in padL..(mainWidthPx - padR) && cnt > 1) {
                                            val slot = plotW / cnt
                                            val rel = floor((pos.x - padL) / slot).toInt()
                                            val nextIdx = (sVis + rel).coerceIn(sVis, eVis)
                                            if (hoverIdx != nextIdx) hoverIdx = nextIdx
                                            updateHoverYQuantized(pos.y)
                                        } else {
                                            if (hoverIdx != null) hoverIdx = null
                                            updateHoverYQuantized(null)
                                        }
                                    }
                                }
                                PointerEventType.Release -> {
                                    dragAnchorX = null
                                    isPanning = false
                                }
                                PointerEventType.Exit -> {
                                    if (!ch.pressed) {
                                        if (hoverIdx != null) hoverIdx = null
                                        updateHoverYQuantized(null)
                                    }
                                }
                            }
                        }
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            if (w <= 80f || h <= 60f) return@Canvas
            val hoverY = hoverYState.value

            val padT = 8f * density
            val padB = 20f * density
            val gapPV = 12f * density
            val plotW = (w - padL - padR).coerceAtLeast(60f)
            val usableH = (h - padT - padB - gapPV).coerceAtLeast(40f)
            val priceH = usableH * 0.75f
            val volH = (usableH - priceH).coerceAtLeast(16f)
            val priceTop = padT
            val priceBot = priceTop + priceH
            val volTop = priceBot + gapPV
            val volBot = volTop + volH

            val native = drawContext.canvas.nativeCanvas

            if (isIntraday) {
                if (useMasterTimeline) {
                    val visCount = masterKeys.size
                    if (visCount < 2) return@Canvas
                    val slotW = plotW / visCount.coerceAtLeast(1)
                    fun xSlotCenter(slotIdx: Int): Float = padL + (slotIdx + 0.5f) * slotW

                    val daySpans = ArrayList<DaySpan>()
                    var firstValidPt: IntradayPoint? = null
                    var validCount = 0
                    var minP = Double.POSITIVE_INFINITY
                    var maxP = Double.NEGATIVE_INFINITY
                    var maxVolShares = 0.0

                    for (slotIdx in 0 until visCount) {
                        val d = masterKeys[slotIdx].take(10)
                        if (daySpans.isEmpty() || daySpans.last().date != d) {
                            daySpans.add(DaySpan(d, slotIdx, slotIdx))
                        } else {
                            val last = daySpans.last()
                            daySpans[daySpans.lastIndex] = last.copy(end = slotIdx)
                        }
                        val pt = masterIntraSlots[slotIdx]
                        if (pt != null) {
                            if (firstValidPt == null) firstValidPt = pt
                            validCount++
                            if (pt.price < minP) minP = pt.price
                            if (pt.price > maxP) maxP = pt.price
                            pt.avgPrice?.let { avg ->
                                if (avg < minP) minP = avg
                                if (avg > maxP) maxP = avg
                            }
                            val sh = pt.volume * 100.0
                            if (sh > maxVolShares) maxVolShares = sh
                        }
                    }

                    // Always draw aligned master day dividers & X-axis ticks so stacked charts match vertically
                    axisPaint.color = android.graphics.Color.parseColor("#8E8E93")
                    axisPaint.textAlign = Paint.Align.CENTER
                    if (daySpans.size > 1) {
                        val maxLbls = max(4, (plotW / (68f * density)).toInt())
                        val lblStep = max(1, ceil(daySpans.size.toDouble() / maxLbls).toInt())
                        val dayDash = dayDashEffect
                        daySpans.forEachIndexed { dIdx, sp ->
                            if (dIdx > 0) {
                                val xDiv = xSlotCenter(sp.start) - slotW * 0.5f
                                drawLine(
                                    color = if (daySpans.size > 10) Color(0x14FFFFFF) else Color(0x24FFFFFF),
                                    start = Offset(xDiv, priceTop),
                                    end = Offset(xDiv, volBot),
                                    strokeWidth = 1f,
                                    pathEffect = dayDash,
                                )
                            }
                            if (dIdx % lblStep == 0 || dIdx == daySpans.lastIndex) {
                                val midX = (xSlotCenter(sp.start) + xSlotCenter(sp.end)) * 0.5f
                                native.drawText(sp.date.takeLast(5), midX, volBot + 13f * density, axisPaint)
                            }
                        }
                    } else {
                        val maxTicks = max(4, (plotW / (110f * density)).toInt())
                        val tickStep = max(1, (visCount - 1) / maxTicks)
                        var off = 0
                        while (off < visCount) {
                            val x = xSlotCenter(off)
                            drawLine(Color(0x09FFFFFF), Offset(x, priceTop), Offset(x, volBot), 1f)
                            val lbl = masterKeys[off].substringAfter(' ', masterKeys[off].takeLast(5))
                            native.drawText(lbl, x, volBot + 13f * density, axisPaint)
                            off += tickStep
                        }
                    }
                    drawLine(color = Color(0x1AFFFFFF), start = Offset(padL, priceBot), end = Offset(w - padR, priceBot), strokeWidth = 1f)
                    drawLine(color = Color(0x1FFFFFFF), start = Offset(padL, volBot), end = Offset(w - padR, volBot), strokeWidth = 1f)

                    if (validCount == 0 || firstValidPt == null) {
                        axisPaint.color = android.graphics.Color.parseColor("#6E6E73")
                        axisPaint.textAlign = Paint.Align.CENTER
                        native.drawText("该时间段暂无分时数据", padL + plotW * 0.5f, priceTop + priceH * 0.5f, axisPaint)
                        return@Canvas
                    }

                    val refPrevClose = (firstValidPt.prevClose ?: panel.intradayPreClose ?: panel.quote?.preClose ?: firstValidPt.price)
                        .takeIf { it > 0.0 } ?: 1.0
                    minP = min(minP, refPrevClose)
                    maxP = max(maxP, refPrevClose)

                    val finalMinP: Double
                    val finalMaxP: Double
                    if (daySpans.size <= 1) {
                        val halfSpan = maxOf(abs(maxP - refPrevClose), abs(refPrevClose - minP), refPrevClose * 0.008) * 1.12
                        finalMinP = max(0.0, refPrevClose - halfSpan)
                        finalMaxP = refPrevClose + halfSpan
                    } else {
                        val rawSpan = (maxP - minP).takeIf { it > 0.0001 } ?: max(refPrevClose * 0.02, 0.2)
                        finalMinP = max(0.0, minP - rawSpan * 0.08)
                        finalMaxP = maxP + rawSpan * 0.08
                    }
                    val pSpan = (finalMaxP - finalMinP).coerceAtLeast(0.001)
                    val vStep = niceStep(max(maxVolShares, 100.0), 2)
                    val finalMaxV = max(vStep, ceil(maxVolShares / vStep) * vStep)

                    fun yPriceOf(p: Double): Float = priceTop + (((finalMaxP - p) / pSpan).toFloat() * priceH)
                    fun yVolOf(sh: Double): Float = volBot - ((sh / finalMaxV).toFloat() * volH)

                    val priceDec = chartPriceDecimals(panel.symbol, finalMaxP, pSpan)
                    val priceFmt = "%.${priceDec}f"
                    val yTicks = 4
                    for (t in 0..yTicks) {
                        val p = finalMinP + (pSpan * t) / yTicks
                        val y = yPriceOf(p)
                        drawLine(AppColors.gridLine, Offset(padL, y), Offset(w - padR, y), 1f)
                        val pct = ((p - refPrevClose) / refPrevClose) * 100.0
                        axisPaint.color = when {
                            abs(pct) < 0.01 -> android.graphics.Color.parseColor("#8E8E93")
                            pct > 0 -> android.graphics.Color.parseColor("#E25352")
                            else -> android.graphics.Color.parseColor("#2EB86B")
                        }
                        axisPaint.textAlign = Paint.Align.RIGHT
                        native.drawText(String.format(Locale.US, priceFmt, p), padL - 6f * density, y + 3.5f * density, axisPaint)
                        axisPaint.textAlign = Paint.Align.LEFT
                        native.drawText(String.format(Locale.US, "%+.2f%%", pct), w - padR + 5f * density, y + 3.5f * density, axisPaint)
                    }

                    if (refPrevClose in finalMinP..finalMaxP) {
                        val yRef = yPriceOf(refPrevClose)
                        drawLine(
                            color = Color(0x47FFFFFF),
                            start = Offset(padL, yRef),
                            end = Offset(w - padR, yRef),
                            strokeWidth = 1.1f,
                            pathEffect = srDashEffect,
                        )
                    }

                    axisPaint.color = android.graphics.Color.parseColor("#8E8E93")
                    axisPaint.textAlign = Paint.Align.RIGHT
                    native.drawText(fmtVolAxisTick(finalMaxV), padL - 6f * density, volTop + 7f * density, axisPaint)

                    // Volume bars only on slots where this stock has real data
                    val barW = (slotW * 0.72f).coerceIn(1f, 6f * density)
                    var prevValidPrice: Double? = null
                    for (slotIdx in 0 until visCount) {
                        val pt = masterIntraSlots[slotIdx] ?: continue
                        val prevP = prevValidPrice ?: (pt.prevClose ?: pt.price)
                        val isUp = pt.price >= prevP
                        prevValidPrice = pt.price
                        val sh = pt.volume * 100.0
                        val yV = yVolOf(sh).coerceIn(volTop, volBot)
                        drawRect(
                            color = (if (isUp) AppColors.bullRed else AppColors.bearGreen).copy(alpha = 0.62f),
                            topLeft = Offset(xSlotCenter(slotIdx) - barW * 0.5f, yV),
                            size = Size(barW, (volBot - yV).coerceAtLeast(1f)),
                        )
                    }

                    // Day-aware continuous price curve + area fill + daily VWAP:
                    // - Smoothly bridges cross-market trading-hour differences (e.g. A-share 11:30-12:00 lunch &
                    //   15:00-16:00 post-close when aligned with HKEX 00752) via horizontal last-price hold on
                    //   completed sessions, preventing shattered vertical comb blocks or broken daily VWAP lines!
                    // - Leaves genuinely untraded entire dates (e.g. HK 5-day window vs A-share 22-day window,
                    //   or market holidays) completely blank, and stops live today right at this stock's latest bar.
                    clipRect(left = padL, top = priceTop, right = padL + plotW, bottom = priceBot) {
                        val dayFirstValid = IntArray(daySpans.size) { -1 }
                        val dayLastValid = IntArray(daySpans.size) { -1 }
                        var lastActiveDayIdx = -1
                        daySpans.forEachIndexed { dIdx, sp ->
                            for (si in sp.start..sp.end) {
                                if (masterIntraSlots[si] != null) {
                                    if (dayFirstValid[dIdx] < 0) dayFirstValid[dIdx] = si
                                    dayLastValid[dIdx] = si
                                }
                            }
                            if (dayFirstValid[dIdx] >= 0) {
                                lastActiveDayIdx = dIdx
                            }
                        }

                        val pricePath = Path()
                        val vwapPath = Path()
                        var segStartSlot = -1
                        var segLastSlot = -1
                        var hasVwap = false
                        var areaPath = Path()

                        fun flushArea() {
                            if (segStartSlot >= 0 && segLastSlot > segStartSlot) {
                                areaPath.lineTo(xSlotCenter(segLastSlot), priceBot)
                                areaPath.close()
                                drawPath(
                                    path = areaPath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(AppColors.intradayBlue.copy(alpha = 0.24f), Color.Transparent),
                                        startY = priceTop,
                                        endY = priceBot,
                                    ),
                                )
                            }
                            areaPath = Path()
                            segStartSlot = -1
                            segLastSlot = -1
                        }

                        for (dIdx in daySpans.indices) {
                            val firstSlot = dayFirstValid[dIdx]
                            val lastSlot = dayLastValid[dIdx]
                            if (firstSlot < 0 || lastSlot < 0) {
                                // Stock has zero intraday data on this entire date (e.g. pre-window date or holiday)
                                flushArea()
                                continue
                            }
                            val sp = daySpans[dIdx]
                            // On completed past trading days (dIdx < lastActiveDayIdx), hold closing plateau cleanly
                            // across 15:05..16:00 up to sp.end so day transitions step right at the day divider;
                            // on the latest active day, stop cleanly at this stock's actual latest traded slot.
                            val drawEndSlot = if (dIdx < lastActiveDayIdx) sp.end else lastSlot
                            var holdPrice = masterIntraSlots[firstSlot]!!.price
                            var holdAvg = masterIntraSlots[firstSlot]!!.avgPrice
                            var vwapStartedToday = false

                            for (slotIdx in firstSlot..drawEndSlot) {
                                val pt = masterIntraSlots[slotIdx]
                                if (pt != null) {
                                    holdPrice = pt.price
                                    holdAvg = pt.avgPrice
                                }
                                val x = xSlotCenter(slotIdx)
                                val y = yPriceOf(holdPrice)
                                if (segStartSlot < 0) {
                                    segStartSlot = slotIdx
                                    areaPath.moveTo(x, priceBot)
                                    areaPath.lineTo(x, y)
                                    pricePath.moveTo(x, y)
                                } else {
                                    areaPath.lineTo(x, y)
                                    pricePath.lineTo(x, y)
                                }
                                segLastSlot = slotIdx

                                // Daily VWAP bridges midday lunch up to lastSlot of this trading day, resetting each new day
                                if (slotIdx <= lastSlot && holdAvg != null) {
                                    val ay = yPriceOf(holdAvg)
                                    if (!vwapStartedToday) {
                                        vwapPath.moveTo(x, ay)
                                        vwapStartedToday = true
                                    } else {
                                        vwapPath.lineTo(x, ay)
                                    }
                                    hasVwap = true
                                }
                            }
                        }
                        flushArea()
                        drawPath(path = pricePath, color = AppColors.intradayBlue, style = Stroke(width = 1.7f * density))
                        if (hasVwap) {
                            drawPath(path = vwapPath, color = AppColors.vwapAmber, style = Stroke(width = 1.3f * density))
                        }
                    }

                    // Hover crosshair aligned to master slot
                    val hSlot = hoverIdx
                    if (hSlot != null && hSlot in 0 until visCount) {
                        val hx = xSlotCenter(hSlot)
                        val pt = masterIntraSlots[hSlot]
                        val chDash = dayDashEffect
                        drawLine(Color(0x57FFFFFF), Offset(hx, priceTop), Offset(hx, volBot), strokeWidth = 1f * density, pathEffect = chDash)
                        if (pt != null) {
                            val hyPrice = yPriceOf(pt.price)
                            val hy = hoverY?.takeIf { it in priceTop..priceBot } ?: hyPrice
                            drawLine(Color(0x57FFFFFF), Offset(padL, hy), Offset(w - padR, hy), strokeWidth = 1f * density, pathEffect = chDash)
                            drawCircle(color = Color.White, radius = 4.5f * density, center = Offset(hx, hyPrice))
                            drawCircle(color = AppColors.intradayBlue, radius = 3.2f * density, center = Offset(hx, hyPrice))
                            val hoverPrice = finalMaxP - ((hy - priceTop) / priceH) * pSpan
                            val yRect = badgeRectScratch.apply { set(2f, hy - 9f * density, padL - 3f * density, hy + 9f * density) }
                            native.drawRoundRect(yRect, 4f * density, 4f * density, badgeBgPaint)
                            badgeTextPaint.textAlign = Paint.Align.RIGHT
                            native.drawText(String.format(Locale.US, priceFmt, hoverPrice), padL - 6f * density, hy + 3.5f * density, badgeTextPaint)
                        }
                        val k = masterKeys[hSlot]
                        val xLbl = if (daySpans.size > 1) k.takeLast(11) else k.substringAfter(' ', k)
                        val tw = badgeTextPaint.measureText(xLbl) + 12f * density
                        val bx = (hx - tw * 0.5f).coerceIn(padL, (w - padR - tw).coerceAtLeast(padL))
                        val xRect = badgeRectScratch.apply { set(bx, volBot + 2f * density, bx + tw, volBot + 19f * density) }
                        native.drawRoundRect(xRect, 4f * density, 4f * density, badgeBgPaint)
                        badgeTextPaint.textAlign = Paint.Align.CENTER
                        native.drawText(xLbl, bx + tw * 0.5f, volBot + 13.5f * density, badgeTextPaint)
                    }
                    return@Canvas
                }

                val series = activeIntraView.series
                val s = activeIntraView.s
                val e = activeIntraView.e
                if (series.size < 2 || e - s < 1) return@Canvas
                val visCount = e - s + 1

                val refPrevClose = (series[s].prevClose ?: panel.intradayPreClose ?: panel.quote?.preClose ?: series[s].price)
                    .takeIf { it > 0.0 } ?: 1.0
                var minP = refPrevClose
                var maxP = refPrevClose
                var maxVolShares = 0.0
                val daySpans = ArrayList<DaySpan>()

                for (i in s..e) {
                    val b = series[i]
                    if (b.price < minP) minP = b.price
                    if (b.price > maxP) maxP = b.price
                    b.avgPrice?.let { avg ->
                        if (avg < minP) minP = avg
                        if (avg > maxP) maxP = avg
                    }
                    val sh = b.volume * 100.0
                    if (sh > maxVolShares) maxVolShares = sh

                    if (daySpans.isEmpty() || daySpans.last().date != b.date) {
                        daySpans.add(DaySpan(b.date, i, i))
                    } else {
                        val last = daySpans.last()
                        daySpans[daySpans.lastIndex] = last.copy(end = i)
                    }
                }

                val sup = panel.corridor?.supportPrice ?: 0.0
                val res = panel.corridor?.resistancePrice ?: 0.0
                if (sup > 0.0 && sup in (refPrevClose * 0.72)..(refPrevClose * 1.28)) {
                    minP = min(minP, sup)
                    maxP = max(maxP, sup)
                }
                if (res > 0.0 && res in (refPrevClose * 0.72)..(refPrevClose * 1.28)) {
                    minP = min(minP, res)
                    maxP = max(maxP, res)
                }

                val finalMinP: Double
                val finalMaxP: Double
                if (daySpans.size <= 1) {
                    val halfSpan = maxOf(abs(maxP - refPrevClose), abs(refPrevClose - minP), refPrevClose * 0.008) * 1.12
                    finalMinP = max(0.0, refPrevClose - halfSpan)
                    finalMaxP = refPrevClose + halfSpan
                } else {
                    val rawSpan = (maxP - minP).takeIf { it > 0.0001 } ?: max(refPrevClose * 0.02, 0.2)
                    finalMinP = max(0.0, minP - rawSpan * 0.08)
                    finalMaxP = maxP + rawSpan * 0.08
                }
                val pSpan = (finalMaxP - finalMinP).coerceAtLeast(0.001)
                val vStep = niceStep(max(maxVolShares, 100.0), 2)
                val finalMaxV = max(vStep, ceil(maxVolShares / vStep) * vStep)

                val slotW = plotW / visCount.coerceAtLeast(1)
                fun xCenterOf(absIdx: Int): Float = padL + (absIdx - s + 0.5f) * slotW
                fun yPriceOf(p: Double): Float = priceTop + (((finalMaxP - p) / pSpan).toFloat() * priceH)
                fun yVolOf(sh: Double): Float = volBot - ((sh / finalMaxV).toFloat() * volH)

                // Horizontal price grid + Left Price Labels + Right % Labels
                val singlePriceDec = chartPriceDecimals(panel.symbol, finalMaxP, pSpan)
                val singlePriceFmt = "%.${singlePriceDec}f"
                val yTicks = 4
                for (t in 0..yTicks) {
                    val p = finalMinP + (pSpan * t) / yTicks
                    val y = yPriceOf(p)
                    drawLine(
                        color = AppColors.gridLine,
                        start = Offset(padL, y),
                        end = Offset(w - padR, y),
                        strokeWidth = 1f,
                    )
                    val pct = ((p - refPrevClose) / refPrevClose) * 100.0
                    val tickCol = when {
                        abs(pct) < 0.01 -> android.graphics.Color.parseColor("#8E8E93")
                        pct > 0 -> android.graphics.Color.parseColor("#E25352")
                        else -> android.graphics.Color.parseColor("#2EB86B")
                    }
                    axisPaint.color = tickCol
                    axisPaint.textAlign = Paint.Align.RIGHT
                    native.drawText(String.format(Locale.US, singlePriceFmt, p), padL - 6f * density, y + 3.5f * density, axisPaint)

                    axisPaint.textAlign = Paint.Align.LEFT
                    native.drawText(String.format(Locale.US, "%+.2f%%", pct), w - padR + 5f * density, y + 3.5f * density, axisPaint)
                }

                // Pre-close dashed line
                if (refPrevClose in finalMinP..finalMaxP) {
                    val yRef = yPriceOf(refPrevClose)
                    drawLine(
                        color = Color(0x47FFFFFF),
                        start = Offset(padL, yRef),
                        end = Offset(w - padR, yRef),
                        strokeWidth = 1.1f,
                        pathEffect = srDashEffect,
                    )
                }

                // Vertical day dividers & X-axis date/time labels
                axisPaint.color = android.graphics.Color.parseColor("#8E8E93")
                axisPaint.textAlign = Paint.Align.CENTER
                if (daySpans.size > 1) {
                    val maxLbls = max(4, (plotW / (68f * density)).toInt())
                    val lblStep = max(1, ceil(daySpans.size.toDouble() / maxLbls).toInt())
                    val dayDash = dayDashEffect
                    daySpans.forEachIndexed { dIdx, sp ->
                        if (dIdx > 0) {
                            val xDiv = xCenterOf(sp.start) - slotW * 0.5f
                            drawLine(
                                color = if (daySpans.size > 10) Color(0x14FFFFFF) else Color(0x24FFFFFF),
                                start = Offset(xDiv, priceTop),
                                end = Offset(xDiv, volBot),
                                strokeWidth = 1f,
                                pathEffect = dayDash,
                            )
                        }
                        if (dIdx % lblStep == 0 || dIdx == daySpans.lastIndex) {
                            val midX = (xCenterOf(sp.start) + xCenterOf(sp.end)) * 0.5f
                            native.drawText(sp.date.takeLast(5), midX, volBot + 13f * density, axisPaint)
                        }
                    }
                } else {
                    val maxTicks = max(4, (plotW / (110f * density)).toInt())
                    val tickStep = max(1, (visCount - 1) / maxTicks)
                    var off = 0
                    while (off < visCount) {
                        val absIdx = s + off
                        val x = xCenterOf(absIdx)
                        drawLine(
                            color = Color(0x09FFFFFF),
                            start = Offset(x, priceTop),
                            end = Offset(x, volBot),
                            strokeWidth = 1f,
                        )
                        val lbl = series[absIdx].time.ifBlank { series[absIdx].date.takeLast(5) }
                        native.drawText(lbl, x, volBot + 13f * density, axisPaint)
                        off += tickStep
                    }
                }

                // Volume axis ticks & separator
                drawLine(color = Color(0x1AFFFFFF), start = Offset(padL, priceBot), end = Offset(w - padR, priceBot), strokeWidth = 1f)
                drawLine(color = Color(0x1FFFFFFF), start = Offset(padL, volBot), end = Offset(w - padR, volBot), strokeWidth = 1f)
                axisPaint.textAlign = Paint.Align.RIGHT
                native.drawText(fmtVolAxisTick(finalMaxV), padL - 6f * density, volTop + 7f * density, axisPaint)

                // Volume bars
                val barW = (slotW * 0.72f).coerceIn(1f, 6f * density)
                for (i in s..e) {
                    val b = series[i]
                    val prevP = if (i > 0) series[i - 1].price else (b.prevClose ?: b.price)
                    val isUp = b.price >= prevP
                    val sh = b.volume * 100.0
                    val yV = yVolOf(sh).coerceIn(volTop, volBot)
                    val bh = (volBot - yV).coerceAtLeast(1f)
                    drawRect(
                        color = (if (isUp) AppColors.bullRed else AppColors.bearGreen).copy(alpha = 0.62f),
                        topLeft = Offset(xCenterOf(i) - barW * 0.5f, yV),
                        size = Size(barW, bh),
                    )
                }

                // Clipped Intraday Price Area + Price Curve + Daily-Broken VWAP Curve
                clipRect(left = padL, top = priceTop, right = padL + plotW, bottom = priceBot) {
                    val areaPath = Path()
                    val pricePath = Path()
                    val vwapPath = Path()
                    var prevVwapDate: String? = null
                    var hasVwap = false

                    areaPath.moveTo(xCenterOf(s), priceBot)
                    for (i in s..e) {
                        val b = series[i]
                        val x = xCenterOf(i)
                        val y = yPriceOf(b.price)
                        areaPath.lineTo(x, y)
                        if (i == s) pricePath.moveTo(x, y) else pricePath.lineTo(x, y)

                        val avg = b.avgPrice
                        if (avg == null) {
                            prevVwapDate = null
                        } else {
                            val ay = yPriceOf(avg)
                            if (b.date != prevVwapDate) {
                                vwapPath.moveTo(x, ay)
                                prevVwapDate = b.date
                            } else {
                                vwapPath.lineTo(x, ay)
                            }
                            hasVwap = true
                        }
                    }
                    areaPath.lineTo(xCenterOf(e), priceBot)
                    areaPath.close()

                    drawPath(
                        path = areaPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(AppColors.intradayBlue.copy(alpha = 0.24f), Color.Transparent),
                            startY = priceTop,
                            endY = priceBot,
                        ),
                    )
                    drawPath(path = pricePath, color = AppColors.intradayBlue, style = Stroke(width = 1.7f * density))
                    if (hasVwap) {
                        drawPath(path = vwapPath, color = AppColors.vwapAmber, style = Stroke(width = 1.3f * density))
                    }
                }

                // Judge R2 Support & Resistance lines on Intraday
                val srDash = srDashEffect
                if (sup in finalMinP..finalMaxP) {
                    val sy = yPriceOf(sup)
                    drawLine(AppColors.bearGreen.copy(alpha = 0.8f), Offset(padL, sy), Offset(w - padR, sy), strokeWidth = 1.2f * density, pathEffect = srDash)
                }
                if (res in finalMinP..finalMaxP) {
                    val ry = yPriceOf(res)
                    drawLine(AppColors.bullRed.copy(alpha = 0.8f), Offset(padL, ry), Offset(w - padR, ry), strokeWidth = 1.2f * density, pathEffect = srDash)
                }

                // Crosshair on Hover
                val hIdx = hoverIdx
                if (hIdx != null && hIdx in s..e) {
                    val b = series[hIdx]
                    val hx = xCenterOf(hIdx)
                    val hyPrice = yPriceOf(b.price)
                    val chDash = dayDashEffect
                    drawLine(Color(0x57FFFFFF), Offset(hx, priceTop), Offset(hx, volBot), strokeWidth = 1f * density, pathEffect = chDash)
                    val hy = hoverY?.takeIf { it in priceTop..priceBot } ?: hyPrice
                    drawLine(Color(0x57FFFFFF), Offset(padL, hy), Offset(w - padR, hy), strokeWidth = 1f * density, pathEffect = chDash)

                    drawCircle(color = Color.White, radius = 4.5f * density, center = Offset(hx, hyPrice))
                    drawCircle(color = AppColors.intradayBlue, radius = 3.2f * density, center = Offset(hx, hyPrice))

                    val hoverPrice = finalMaxP - ((hy - priceTop) / priceH) * pSpan
                    val yRect = badgeRectScratch.apply { set(2f, hy - 9f * density, padL - 3f * density, hy + 9f * density) }
                    native.drawRoundRect(yRect, 4f * density, 4f * density, badgeBgPaint)
                    badgeTextPaint.textAlign = Paint.Align.RIGHT
                    native.drawText(String.format(Locale.US, singlePriceFmt, hoverPrice), padL - 6f * density, hy + 3.5f * density, badgeTextPaint)

                    val xLbl = if (daySpans.size > 1) "${b.date.takeLast(5)} ${b.time}" else b.time.ifBlank { b.date }
                    val tw = badgeTextPaint.measureText(xLbl) + 12f * density
                    val bx = (hx - tw * 0.5f).coerceIn(padL, (w - padR - tw).coerceAtLeast(padL))
                    val xRect = badgeRectScratch.apply { set(bx, volBot + 2f * density, bx + tw, volBot + 19f * density) }
                    native.drawRoundRect(xRect, 4f * density, 4f * density, badgeBgPaint)
                    badgeTextPaint.textAlign = Paint.Align.CENTER
                    native.drawText(xLbl, bx + tw * 0.5f, volBot + 13.5f * density, badgeTextPaint)
                }
                return@Canvas
            }

            // =====================================================================
            // K-Line (`day` / `week` / `month`) Mode
            // =====================================================================
            val bars = panel.bars
            if (useMasterTimeline) {
                val visCount = masterKeys.size
                if (visCount < 2) return@Canvas
                val slotW = plotW / visCount.coerceAtLeast(1)
                fun xSlotCenter(slotIdx: Int): Float = padL + (slotIdx + 0.5f) * slotW

                // Always draw aligned master X-axis date ticks & separators
                val maxTicks = max(3, (plotW / (96f * density)).toInt())
                val tickInterval = max(1, ceil(visCount.toDouble() / maxTicks).toInt())
                axisPaint.color = android.graphics.Color.parseColor("#8E8E93")
                axisPaint.textAlign = Paint.Align.CENTER
                var off = tickInterval / 2
                while (off < visCount) {
                    val x = xSlotCenter(off)
                    drawLine(Color(0x09FFFFFF), Offset(x, priceTop), Offset(x, volBot), 1f)
                    native.drawText(masterKeys[off], x, volBot + 13f * density, axisPaint)
                    off += tickInterval
                }
                drawLine(Color(0x1AFFFFFF), Offset(padL, priceBot), Offset(w - padR, priceBot), 1f)
                drawLine(Color(0x1FFFFFFF), Offset(padL, volBot), Offset(w - padR, volBot), 1f)

                var minP = Double.POSITIVE_INFINITY
                var maxP = Double.NEGATIVE_INFINITY
                var maxVolShares = 0.0
                var visibleBarCount = 0

                for (slotIdx in 0 until visCount) {
                    val bIdx = masterBarSlots[slotIdx]
                    if (bIdx < 0 || bIdx !in bars.indices) continue
                    visibleBarCount++
                    val b = bars[bIdx]
                    if (b.low < minP) minP = b.low
                    if (b.high > maxP) maxP = b.high
                    val sh = b.volume * 100.0
                    if (sh > maxVolShares) maxVolShares = sh
                    if (maVisible["ma5"] != false) ma5Series.getOrNull(bIdx)?.let { minP = min(minP, it); maxP = max(maxP, it) }
                    if (maVisible["ma10"] != false) ma10Series.getOrNull(bIdx)?.let { minP = min(minP, it); maxP = max(maxP, it) }
                    if (maVisible["ma20"] != false) ma20Series.getOrNull(bIdx)?.let { minP = min(minP, it); maxP = max(maxP, it) }
                    if (maVisible["ma60"] != false) ma60Series.getOrNull(bIdx)?.let { minP = min(minP, it); maxP = max(maxP, it) }
                }

                if (visibleBarCount == 0 || !minP.isFinite() || !maxP.isFinite()) {
                    axisPaint.color = android.graphics.Color.parseColor("#6E6E73")
                    axisPaint.textAlign = Paint.Align.CENTER
                    native.drawText("该时间段暂无成交数据", padL + plotW * 0.5f, priceTop + priceH * 0.5f, axisPaint)
                    val hSlot = hoverIdx
                    if (hSlot != null && hSlot in 0 until visCount) {
                        val hx = xSlotCenter(hSlot)
                        val chDash = dayDashEffect
                        drawLine(Color(0x57FFFFFF), Offset(hx, priceTop), Offset(hx, volBot), strokeWidth = 1f * density, pathEffect = chDash)
                        val dStr = masterKeys[hSlot]
                        val tw = badgeTextPaint.measureText(dStr) + 12f * density
                        val bx = (hx - tw * 0.5f).coerceIn(padL, (w - padR - tw).coerceAtLeast(padL))
                        val xRect = badgeRectScratch.apply { set(bx, volBot + 2f * density, bx + tw, volBot + 19f * density) }
                        native.drawRoundRect(xRect, 4f * density, 4f * density, badgeBgPaint)
                        badgeTextPaint.textAlign = Paint.Align.CENTER
                        native.drawText(dStr, bx + tw * 0.5f, volBot + 13.5f * density, badgeTextPaint)
                    }
                    return@Canvas
                }

                val sup = panel.corridor?.supportPrice
                val res = panel.corridor?.resistancePrice
                if (sup != null && sup > 0 && sup in (minP * 0.85)..(maxP * 1.15)) minP = min(minP, sup)
                if (res != null && res > 0 && res in (minP * 0.85)..(maxP * 1.15)) maxP = max(maxP, res)

                val rawSpan = (maxP - minP).takeIf { it > 0.0001 } ?: max(maxP * 0.05, 0.5)
                minP = max(0.0, minP - rawSpan * 0.06)
                maxP += rawSpan * 0.06

                val pStep = niceStep(maxP - minP, 4)
                val finalMinP = max(0.0, floor(minP / pStep) * pStep)
                val gridMaxP = ceil(maxP / pStep) * pStep
                val finalMaxP = if (gridMaxP > finalMinP) gridMaxP else finalMinP + 1.0
                val pSpan = (finalMaxP - finalMinP).coerceAtLeast(0.001)

                val vStep = niceStep(max(maxVolShares, 100.0), 2)
                val finalMaxV = max(vStep, ceil(maxVolShares / vStep) * vStep)

                fun yPriceOf(p: Double): Float = priceTop + (((finalMaxP - p) / pSpan).toFloat() * priceH)
                fun yVolOf(sh: Double): Float = volBot - ((sh / finalMaxV).toFloat() * volH)

                // Horizontal Price Grid + Left Price Labels
                val masterKlineFmt = "%.${chartPriceDecimals(panel.symbol, finalMaxP, pSpan)}f"
                axisPaint.color = android.graphics.Color.parseColor("#8E8E93")
                axisPaint.textAlign = Paint.Align.RIGHT
                var pTick = finalMinP
                while (pTick <= finalMaxP + pStep * 0.001) {
                    val y = yPriceOf(pTick)
                    if (y in (priceTop - 2f)..(priceBot + 2f)) {
                        drawLine(AppColors.gridLine, Offset(padL, y), Offset(w - padR, y), 1f)
                        val lbl = if (pTick >= 100.0 && masterKlineFmt == "%.2f") String.format(Locale.US, "%.1f", pTick) else String.format(Locale.US, masterKlineFmt, pTick)
                        native.drawText(lbl, padL - 6f * density, y + 3.5f * density, axisPaint)
                    }
                    pTick += pStep
                }
                native.drawText(fmtVolAxisTick(finalMaxV), padL - 6f * density, volTop + 7f * density, axisPaint)

                // Judge R2 Support & Resistance Dashed Lines
                val srDash = srDashEffect
                if (sup != null && sup in finalMinP..finalMaxP) {
                    val sy = yPriceOf(sup)
                    drawLine(AppColors.bearGreen.copy(alpha = 0.78f), Offset(padL, sy), Offset(w - padR, sy), strokeWidth = 1.2f * density, pathEffect = srDash)
                }
                if (res != null && res in finalMinP..finalMaxP) {
                    val ry = yPriceOf(res)
                    drawLine(AppColors.bullRed.copy(alpha = 0.78f), Offset(padL, ry), Offset(w - padR, ry), strokeWidth = 1.2f * density, pathEffect = srDash)
                }

                // Candlesticks + Volume Bars ONLY on matching master slots; blank slots remain empty!
                val candleW = (slotW * 0.68f).coerceIn(1.5f, 11f * density)
                for (slotIdx in 0 until visCount) {
                    val bIdx = masterBarSlots[slotIdx]
                    if (bIdx < 0 || bIdx !in bars.indices) continue
                    val b = bars[bIdx]
                    val cx = xSlotCenter(slotIdx)
                    val isUp = b.close >= b.open
                    val col = if (isUp) AppColors.bullRed else AppColors.bearGreen

                    drawLine(col, Offset(cx, yPriceOf(b.high)), Offset(cx, yPriceOf(b.low)), 1.1f * density)
                    val yOpen = yPriceOf(b.open)
                    val yClose = yPriceOf(b.close)
                    val bodyTop = min(yOpen, yClose)
                    val bodyH = abs(yClose - yOpen).coerceAtLeast(1.3f)
                    drawRect(col, Offset(cx - candleW * 0.5f, bodyTop), Size(candleW, bodyH))

                    val sh = b.volume * 100.0
                    val yV = yVolOf(sh).coerceIn(volTop, volBot)
                    drawRect(col.copy(alpha = 0.65f), Offset(cx - candleW * 0.5f, yV), Size(candleW, (volBot - yV).coerceAtLeast(1f)))
                }

                // Moving Averages aligned strictly to existing bar slots
                clipRect(left = padL, top = priceTop, right = padL + plotW, bottom = priceBot) {
                    fun drawMasterMa(series: Array<Double?>, color: Color) {
                        val path = Path()
                        var started = false
                        for (slotIdx in 0 until visCount) {
                            val bIdx = masterBarSlots[slotIdx]
                            if (bIdx < 0 || bIdx !in series.indices) continue
                            val v = series[bIdx]
                            if (v == null) {
                                started = false
                                continue
                            }
                            val x = xSlotCenter(slotIdx)
                            val y = yPriceOf(v)
                            if (!started) {
                                path.moveTo(x, y)
                                started = true
                            } else {
                                path.lineTo(x, y)
                            }
                        }
                        if (started) {
                            drawPath(path, color = color, style = Stroke(width = 1.45f * density))
                        }
                    }
                    if (maVisible["ma5"] != false) drawMasterMa(ma5Series, AppColors.ma5Silver)
                    if (maVisible["ma10"] != false) drawMasterMa(ma10Series, AppColors.ma10Gold)
                    if (maVisible["ma20"] != false) drawMasterMa(ma20Series, AppColors.ma20Purple)
                    if (maVisible["ma60"] != false) drawMasterMa(ma60Series, AppColors.ma60Blue)
                }

                // Hover Crosshair
                val hSlot = hoverIdx
                if (hSlot != null && hSlot in 0 until visCount) {
                    val hx = xSlotCenter(hSlot)
                    val chDash = dayDashEffect
                    drawLine(Color(0x57FFFFFF), Offset(hx, priceTop), Offset(hx, volBot), strokeWidth = 1f * density, pathEffect = chDash)
                    val hy = hoverY
                    if (hy != null && hy in priceTop..priceBot) {
                        drawLine(Color(0x57FFFFFF), Offset(padL, hy), Offset(w - padR, hy), strokeWidth = 1f * density, pathEffect = chDash)
                        val hoverPrice = finalMaxP - ((hy - priceTop) / priceH) * pSpan
                        val yRect = badgeRectScratch.apply { set(2f, hy - 9f * density, padL - 3f * density, hy + 9f * density) }
                        native.drawRoundRect(yRect, 4f * density, 4f * density, badgeBgPaint)
                        badgeTextPaint.textAlign = Paint.Align.RIGHT
                        native.drawText(String.format(Locale.US, masterKlineFmt, hoverPrice), padL - 6f * density, hy + 3.5f * density, badgeTextPaint)
                    }
                    val dStr = masterKeys[hSlot]
                    val tw = badgeTextPaint.measureText(dStr) + 12f * density
                    val bx = (hx - tw * 0.5f).coerceIn(padL, (w - padR - tw).coerceAtLeast(padL))
                    val xRect = badgeRectScratch.apply { set(bx, volBot + 2f * density, bx + tw, volBot + 19f * density) }
                    native.drawRoundRect(xRect, 4f * density, 4f * density, badgeBgPaint)
                    badgeTextPaint.textAlign = Paint.Align.CENTER
                    native.drawText(dStr, bx + tw * 0.5f, volBot + 13.5f * density, badgeTextPaint)
                }
                return@Canvas
            }

            if (bars.size < 2) return@Canvas
            val s = startIdx.coerceIn(0, bars.lastIndex)
            val e = endIdx.coerceIn(s, bars.lastIndex)
            val visCount = (e - s + 1).coerceAtLeast(1)

            var minP = Double.POSITIVE_INFINITY
            var maxP = Double.NEGATIVE_INFINITY
            var maxVolShares = 0.0

            for (i in s..e) {
                val b = bars[i]
                if (b.low < minP) minP = b.low
                if (b.high > maxP) maxP = b.high
                val sh = b.volume * 100.0
                if (sh > maxVolShares) maxVolShares = sh

                if (maVisible["ma5"] != false) ma5Series[i]?.let { minP = min(minP, it); maxP = max(maxP, it) }
                if (maVisible["ma10"] != false) ma10Series[i]?.let { minP = min(minP, it); maxP = max(maxP, it) }
                if (maVisible["ma20"] != false) ma20Series[i]?.let { minP = min(minP, it); maxP = max(maxP, it) }
                if (maVisible["ma60"] != false) ma60Series[i]?.let { minP = min(minP, it); maxP = max(maxP, it) }
            }

            val sup = panel.corridor?.supportPrice
            val res = panel.corridor?.resistancePrice
            if (sup != null && sup > 0 && sup in (minP * 0.85)..(maxP * 1.15)) minP = min(minP, sup)
            if (res != null && res > 0 && res in (minP * 0.85)..(maxP * 1.15)) maxP = max(maxP, res)

            if (!minP.isFinite() || !maxP.isFinite()) {
                minP = 0.0
                maxP = 1.0
            }
            val rawSpan = (maxP - minP).takeIf { it > 0.0001 } ?: max(maxP * 0.05, 0.5)
            minP = max(0.0, minP - rawSpan * 0.06)
            maxP += rawSpan * 0.06

            val pStep = niceStep(maxP - minP, 4)
            val finalMinP = max(0.0, floor(minP / pStep) * pStep)
            val gridMaxP = ceil(maxP / pStep) * pStep
            val finalMaxP = if (gridMaxP > finalMinP) gridMaxP else finalMinP + 1.0
            val pSpan = (finalMaxP - finalMinP).coerceAtLeast(0.001)

            val vStep = niceStep(max(maxVolShares, 100.0), 2)
            val finalMaxV = max(vStep, ceil(maxVolShares / vStep) * vStep)

            val slotW = plotW / visCount
            fun xCenterOf(absIdx: Int): Float = padL + (absIdx - s + 0.5f) * slotW
            fun yPriceOf(p: Double): Float = priceTop + (((finalMaxP - p) / pSpan).toFloat() * priceH)
            fun yVolOf(sh: Double): Float = volBot - ((sh / finalMaxV).toFloat() * volH)

            // Horizontal Price Grid + Left Price Labels
            val singleKlineFmt = "%.${chartPriceDecimals(panel.symbol, finalMaxP, pSpan)}f"
            axisPaint.color = android.graphics.Color.parseColor("#8E8E93")
            axisPaint.textAlign = Paint.Align.RIGHT
            var pTick = finalMinP
            while (pTick <= finalMaxP + pStep * 0.001) {
                val y = yPriceOf(pTick)
                if (y in (priceTop - 2f)..(priceBot + 2f)) {
                    drawLine(AppColors.gridLine, Offset(padL, y), Offset(w - padR, y), 1f)
                    val lbl = if (pTick >= 100.0 && singleKlineFmt == "%.2f") String.format(Locale.US, "%.1f", pTick) else String.format(Locale.US, singleKlineFmt, pTick)
                    native.drawText(lbl, padL - 6f * density, y + 3.5f * density, axisPaint)
                }
                pTick += pStep
            }

            // Vertical Date Grid + X-Axis Labels
            val maxTicks = max(3, (plotW / (96f * density)).toInt())
            val tickInterval = max(1, ceil(visCount.toDouble() / maxTicks).toInt())
            axisPaint.textAlign = Paint.Align.CENTER
            var off = tickInterval / 2
            while (off < visCount) {
                val absIdx = s + off
                val x = xCenterOf(absIdx)
                drawLine(Color(0x09FFFFFF), Offset(x, priceTop), Offset(x, volBot), 1f)
                native.drawText(bars[absIdx].date, x, volBot + 13f * density, axisPaint)
                off += tickInterval
            }

            // Volume Grid & Separator
            drawLine(Color(0x1AFFFFFF), Offset(padL, priceBot), Offset(w - padR, priceBot), 1f)
            drawLine(Color(0x1FFFFFFF), Offset(padL, volBot), Offset(w - padR, volBot), 1f)
            axisPaint.textAlign = Paint.Align.RIGHT
            native.drawText(fmtVolAxisTick(finalMaxV), padL - 6f * density, volTop + 7f * density, axisPaint)

            // Judge R2 Support & Resistance Dashed Lines
            val srDash = srDashEffect
            if (sup != null && sup in finalMinP..finalMaxP) {
                val sy = yPriceOf(sup)
                drawLine(AppColors.bearGreen.copy(alpha = 0.78f), Offset(padL, sy), Offset(w - padR, sy), strokeWidth = 1.2f * density, pathEffect = srDash)
            }
            if (res != null && res in finalMinP..finalMaxP) {
                val ry = yPriceOf(res)
                drawLine(AppColors.bullRed.copy(alpha = 0.78f), Offset(padL, ry), Offset(w - padR, ry), strokeWidth = 1.2f * density, pathEffect = srDash)
            }

            // Candlesticks + Volume Bars
            val candleW = (slotW * 0.68f).coerceIn(1.5f, 11f * density)
            for (i in s..e) {
                val b = bars[i]
                val cx = xCenterOf(i)
                val isUp = b.close >= b.open
                val col = if (isUp) AppColors.bullRed else AppColors.bearGreen

                drawLine(col, Offset(cx, yPriceOf(b.high)), Offset(cx, yPriceOf(b.low)), 1.1f * density)
                val yOpen = yPriceOf(b.open)
                val yClose = yPriceOf(b.close)
                val bodyTop = min(yOpen, yClose)
                val bodyH = abs(yClose - yOpen).coerceAtLeast(1.3f)
                drawRect(col, Offset(cx - candleW * 0.5f, bodyTop), Size(candleW, bodyH))

                val sh = b.volume * 100.0
                val yV = yVolOf(sh).coerceIn(volTop, volBot)
                drawRect(col.copy(alpha = 0.65f), Offset(cx - candleW * 0.5f, yV), Size(candleW, (volBot - yV).coerceAtLeast(1f)))
            }

            // Moving Averages (`MA5`, `MA10`, `MA20`, `MA60`)
            clipRect(left = padL, top = priceTop, right = padL + plotW, bottom = priceBot) {
                fun drawMaSeries(series: Array<Double?>, color: Color) {
                    val path = Path()
                    var started = false
                    for (i in s..e) {
                        val v = series[i]
                        if (v == null) {
                            started = false
                            continue
                        }
                        val x = xCenterOf(i)
                        val y = yPriceOf(v)
                        if (!started) {
                            path.moveTo(x, y)
                            started = true
                        } else {
                            path.lineTo(x, y)
                        }
                    }
                    if (started) {
                        drawPath(path, color = color, style = Stroke(width = 1.45f * density))
                    }
                }
                if (maVisible["ma5"] != false) drawMaSeries(ma5Series, AppColors.ma5Silver)
                if (maVisible["ma10"] != false) drawMaSeries(ma10Series, AppColors.ma10Gold)
                if (maVisible["ma20"] != false) drawMaSeries(ma20Series, AppColors.ma20Purple)
                if (maVisible["ma60"] != false) drawMaSeries(ma60Series, AppColors.ma60Blue)
            }

            // Crosshair on Hover
            val hIdx = hoverIdx
            if (hIdx != null && hIdx in s..e) {
                val hx = xCenterOf(hIdx)
                val chDash = dayDashEffect
                drawLine(Color(0x57FFFFFF), Offset(hx, priceTop), Offset(hx, volBot), strokeWidth = 1f * density, pathEffect = chDash)

                val hy = hoverY
                if (hy != null && hy in priceTop..priceBot) {
                    drawLine(Color(0x57FFFFFF), Offset(padL, hy), Offset(w - padR, hy), strokeWidth = 1f * density, pathEffect = chDash)
                    val hoverPrice = finalMaxP - ((hy - priceTop) / priceH) * pSpan
                    val yRect = badgeRectScratch.apply { set(2f, hy - 9f * density, padL - 3f * density, hy + 9f * density) }
                    native.drawRoundRect(yRect, 4f * density, 4f * density, badgeBgPaint)
                    badgeTextPaint.textAlign = Paint.Align.RIGHT
                    native.drawText(String.format(Locale.US, singleKlineFmt, hoverPrice), padL - 6f * density, hy + 3.5f * density, badgeTextPaint)
                }

                val dStr = bars[hIdx].date
                val tw = badgeTextPaint.measureText(dStr) + 12f * density
                val bx = (hx - tw * 0.5f).coerceIn(padL, (w - padR - tw).coerceAtLeast(padL))
                val xRect = badgeRectScratch.apply { set(bx, volBot + 2f * density, bx + tw, volBot + 19f * density) }
                native.drawRoundRect(xRect, 4f * density, 4f * density, badgeBgPaint)
                badgeTextPaint.textAlign = Paint.Align.CENTER
                native.drawText(dStr, bx + tw * 0.5f, volBot + 13.5f * density, badgeTextPaint)
            }
        }

        // =========================================================================
        // 4. `#kline-slider-canvas`: Bottom Draggable Timeline Range & Cycle Scrubber
        //    (Enlarged left/right handle hit-zones & tactile capsule grips for effortless XR grabbing)
        // =========================================================================
        if (showSlider) {
            val sparkValues = remember(isIntraday, intraBackbone, panel.bars) {
                if (isIntraday) intraBackbone.map { it.price } else panel.bars.map { it.close }
            }
            val intraPointDates = remember(isIntraday, intraBackbone) {
                if (isIntraday) intraBackbone.map { it.date } else emptyList()
            }
            StockTimelineRangeSlider(
                sliderIdentity = seriesIdentity,
                totalCount = backboneSize,
                startIdx = startIdx,
                endIdx = endIdx,
                minWindowBars = minWindowSize(),
                sparkValues = sparkValues,
                isIntraday = isIntraday,
                intradayPointDates = intraPointDates,
                min1mDate = panel.intradayDates1m.firstOrNull(),
                padLDp = padLDp,
                padRDp = padRDp,
                onRangeChange = { rawS, rawE ->
                    val (cs, ce) = clampWindow(rawS, rawE)
                    if (cs != internalStartIdx || ce != internalEndIdx) {
                        internalStartIdx = cs
                        internalEndIdx = ce
                        hoverIdx = null
                    }
                },
            )
        }
    }
}

/**
 * Reusable Interactive Timeline Range & Cycle Scrubber (`#kline-slider-canvas`):
 * - Used both for single-stock detail view AND as the single unified bottom timeline slider shared across all
 *   stacked multi-stock charts.
 * - Features enlarged left/right grab hit-zones (`~68 dp` total grab target per handle!) and wide tactile
 *   dual-groove capsule handles with live XR ray-hover & active-drag highlight.
 */
@Composable
fun StockTimelineRangeSlider(
    sliderIdentity: String,
    totalCount: Int,
    startIdx: Int,
    endIdx: Int,
    minWindowBars: Int,
    sparkValues: List<Double>,
    isIntraday: Boolean,
    intradayPointDates: List<String> = emptyList(),
    min1mDate: String? = null,
    showDateLabels: Boolean = false,
    padLDp: androidx.compose.ui.unit.Dp = 54.dp,
    padRDp: androidx.compose.ui.unit.Dp = 16.dp,
    onRangeChange: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val padL = padLDp.value * density
    val padR = padRDp.value * density
    var sliderWidthPx by remember { mutableFloatStateOf(1f) }
    var hoverZone by remember(sliderIdentity) { mutableStateOf<String?>(null) }
    var activeDragZone by remember(sliderIdentity) { mutableStateOf<String?>(null) }

    val curStart by rememberUpdatedState(startIdx)
    val curEnd by rememberUpdatedState(endIdx)
    val minGapState by rememberUpdatedState((minWindowBars - 1).coerceAtLeast(1))
    val curOnRangeChange by rememberUpdatedState(onRangeChange)

    val sliderDatePaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9.5f * density
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
            color = android.graphics.Color.argb(175, 161, 161, 170)
        }
    }

    fun resolveSliderZone(mx: Float, x1: Float, x2: Float): String {
        val outerGrabPx = 38f * density // generous 38dp outward grab zone beyond each handle edge
        val winW = (x2 - x1).coerceAtLeast(12f * density)
        // Reserve middle ~32% of selection window for panning when window is wide; enlarge inward handle grab up to 30dp
        val innerGrabPx = min(30f * density, max(12f * density, winW * 0.34f))
        val hitLeft = mx in (x1 - outerGrabPx)..(x1 + innerGrabPx)
        val hitRight = mx in (x2 - innerGrabPx)..(x2 + outerGrabPx)
        return when {
            hitLeft && hitRight -> if (abs(mx - x1) <= abs(mx - x2)) "left" else "right"
            hitLeft -> "left"
            hitRight -> "right"
            mx in x1..x2 -> "move"
            else -> "jump"
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .onSizeChanged { sliderWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            // Live XR ray-hover detection so left/right handles light up before pinching
            .pointerInput(sliderIdentity, totalCount) {
                if (totalCount >= 2) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull() ?: continue
                            if (ev.type == PointerEventType.Exit && !ch.pressed) {
                                hoverZone = null
                            } else if (!ch.pressed) {
                                val trackW = (sliderWidthPx - padL - padR).coerceAtLeast(60f)
                                val x1 = padL + (curStart.toFloat() / (totalCount - 1).coerceAtLeast(1)) * trackW
                                val x2 = max(x1 + 16f * density, padL + (curEnd.toFloat() / (totalCount - 1).coerceAtLeast(1)) * trackW)
                                hoverZone = resolveSliderZone(ch.position.x, x1, x2)
                            }
                        }
                    }
                }
            }
            .pointerInput(sliderIdentity, totalCount, isIntraday) {
                if (totalCount >= 2) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val trackW = (sliderWidthPx - padL - padR).coerceAtLeast(60f)
                        val n = totalCount
                        val mx = down.position.x
                        val x1 = padL + (curStart.toFloat() / (n - 1).coerceAtLeast(1)) * trackW
                        val x2 = max(x1 + 16f * density, padL + (curEnd.toFloat() / (n - 1).coerceAtLeast(1)) * trackW)

                        val zone = resolveSliderZone(mx, x1, x2)
                        var mode = zone
                        var origS = curStart
                        var origE = curEnd

                        if (zone == "jump") {
                            val clickRatio = ((mx - padL) / trackW).coerceIn(0f, 1f)
                            val span = (curEnd - curStart).coerceAtLeast(minGapState)
                            val center = (clickRatio * (n - 1)).roundToInt()
                            origS = (center - span / 2).coerceIn(0, max(0, n - 1 - span))
                            origE = (origS + span).coerceAtMost(n - 1)
                            curOnRangeChange(origS, origE)
                            mode = "move"
                        }
                        activeDragZone = mode
                        val anchorX = down.position.x
                        var lastEmittedS = origS
                        var lastEmittedE = origE

                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                                if (!ch.pressed) break
                                ch.consume()
                                val dxRatio = (ch.position.x - anchorX) / trackW
                                val deltaBars = (dxRatio * (n - 1)).roundToInt()
                                var ns = origS
                                var ne = origE
                                when (mode) {
                                    "move" -> {
                                        val span = origE - origS
                                        ns = origS + deltaBars
                                        ne = ns + span
                                        if (ns < 0) {
                                            ns = 0
                                            ne = span
                                        }
                                        if (ne > n - 1) {
                                            ne = n - 1
                                            ns = max(0, ne - span)
                                        }
                                    }
                                    "left" -> {
                                        ns = min(origE - minGapState, origS + deltaBars).coerceAtLeast(0)
                                    }
                                    "right" -> {
                                        ne = max(origS + minGapState, origE + deltaBars).coerceAtMost(n - 1)
                                    }
                                }
                                if (ns != lastEmittedS || ne != lastEmittedE) {
                                    lastEmittedS = ns
                                    lastEmittedE = ne
                                    curOnRangeChange(ns, ne)
                                }
                            }
                        } finally {
                            activeDragZone = null
                        }
                    }
                }
            }
    ) {
        val w = size.width
        val h = size.height
        if (w <= 80f || h <= 14f) return@Canvas

        val trackW = (w - padL - padR).coerceAtLeast(60f)
        val trackY = 4f * density
        val trackH = (h - 8f * density).coerceAtLeast(14f)
        val corner = CornerRadius(8f * density, 8f * density)

        // Rounded slider track
        drawRoundRect(
            color = Color(0x0DFFFFFF),
            topLeft = Offset(padL, trackY),
            size = Size(trackW, trackH),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = Color(0x22FFFFFF),
            topLeft = Offset(padL, trackY),
            size = Size(trackW, trackH),
            cornerRadius = corner,
            style = Stroke(width = 1f),
        )

        if (totalCount < 2) return@Canvas
        val n = totalCount
        fun xAt(idx: Int): Float = padL + (idx.toFloat() / (n - 1).coerceAtLeast(1)) * trackW

        val native = drawContext.canvas.nativeCanvas

        // Day boundary ticks & spaced MM-DD labels inside slider in Intraday mode
        if (isIntraday && intradayPointDates.size == n) {
            val spans = ArrayList<DaySpan>()
            for (i in 0 until n) {
                val d = intradayPointDates[i]
                if (spans.isEmpty() || spans.last().date != d) {
                    spans.add(DaySpan(d, i, i))
                } else {
                    val last = spans.last()
                    spans[spans.lastIndex] = last.copy(end = i)
                }
            }
            val maxLbls = max(4, (trackW / (86f * density)).toInt())
            val lblStep = max(1, ceil(spans.size.toDouble() / maxLbls).toInt())
            spans.forEachIndexed { k, sp ->
                if (k > 0) {
                    val xDiv = xAt(sp.start)
                    val is1mBoundary = min1mDate != null && sp.date == min1mDate
                    drawLine(
                        color = if (is1mBoundary) Color(0x7360A5FA) else Color(0x16FFFFFF),
                        start = Offset(xDiv, trackY),
                        end = Offset(xDiv, trackY + trackH),
                        strokeWidth = 1f,
                    )
                }
                if (showDateLabels && (k % lblStep == 0 || k == spans.lastIndex)) {
                    val midX = (xAt(sp.start) + xAt(sp.end)) * 0.5f
                    native.drawText(sp.date.takeLast(5), midX, trackY + trackH * 0.5f + 3.5f * density, sliderDatePaint)
                }
            }
        }

        // Full-history mini sparkline inside slider track
        if (sparkValues.size >= 2) {
            val sn = sparkValues.size
            var minC = Double.POSITIVE_INFINITY
            var maxC = Double.NEGATIVE_INFINITY
            for (i in 0 until sn) {
                val v = sparkValues[i]
                if (v < minC) minC = v
                if (v > maxC) maxC = v
            }
            val spanC = (maxC - minC).takeIf { it > 0.0001 } ?: 1.0
            fun sxAt(idx: Int): Float = padL + (idx.toFloat() / (sn - 1).coerceAtLeast(1)) * trackW
            fun yAt(c: Double): Float =
                trackY + trackH - 3f * density - (((c - minC) / spanC).toFloat() * (trackH - 6f * density))

            val sparkFill = Path()
            val sparkLine = Path()
            sparkFill.moveTo(sxAt(0), trackY + trackH)
            val step = max(1, sn / 400)
            var idx = 0
            while (idx < sn) {
                val v = sparkValues[idx]
                val x = sxAt(idx)
                val y = yAt(v)
                sparkFill.lineTo(x, y)
                if (idx == 0) sparkLine.moveTo(x, y) else sparkLine.lineTo(x, y)
                idx += step
            }
            val lastVal = sparkValues.last()
            sparkFill.lineTo(sxAt(sn - 1), yAt(lastVal))
            sparkLine.lineTo(sxAt(sn - 1), yAt(lastVal))
            sparkFill.lineTo(sxAt(sn - 1), trackY + trackH)
            sparkFill.close()

            drawPath(sparkFill, color = Color(0x2494A3B8))
            drawPath(sparkLine, color = Color(0x73A1A1AA), style = Stroke(width = 1f * density))
        }

        // Active Draggable Selection Window
        val s = startIdx.coerceIn(0, n - 1)
        val e = endIdx.coerceIn(s, n - 1)
        val selX1 = xAt(s)
        val selX2 = max(selX1 + 20f * density, xAt(e))
        val activeZone = activeDragZone ?: hoverZone

        drawRoundRect(
            color = if (activeZone == "move") Color(0x4D4C8BF5) else Color(0x3B4C8BF5),
            topLeft = Offset(selX1, trackY),
            size = Size(selX2 - selX1, trackH),
            cornerRadius = CornerRadius(6f * density, 6f * density),
        )
        drawRoundRect(
            color = Color(0xCC74A9FF),
            topLeft = Offset(selX1, trackY),
            size = Size(selX2 - selX1, trackH),
            cornerRadius = CornerRadius(6f * density, 6f * density),
            style = Stroke(width = 1.4f * density),
        )

        // Wide Tactile Left & Right Grab Handles (`14 dp` wide capsule grips with dual grip bars + hover glow)
        fun drawWideHandle(cx: Float, highlighted: Boolean) {
            val hw = (if (highlighted) 16f else 13.5f) * density
            val hh = (trackH - 2f * density).coerceAtLeast(12f)
            val hy = trackY + 1f * density
            val hc = CornerRadius(5.5f * density, 5.5f * density)
            if (highlighted) {
                drawRoundRect(
                    color = Color(0x4760A5FA),
                    topLeft = Offset(cx - hw * 0.5f - 4f * density, hy - 2f * density),
                    size = Size(hw + 8f * density, hh + 4f * density),
                    cornerRadius = CornerRadius(7f * density, 7f * density),
                )
            }
            drawRoundRect(
                color = if (highlighted) Color(0xFFFFFFFF) else Color(0xFFE4E4E7),
                topLeft = Offset(cx - hw * 0.5f, hy),
                size = Size(hw, hh),
                cornerRadius = hc,
            )
            drawRoundRect(
                color = if (highlighted) Color(0xFF60A5FA) else Color(0x66000000),
                topLeft = Offset(cx - hw * 0.5f, hy),
                size = Size(hw, hh),
                cornerRadius = hc,
                style = Stroke(width = 1.1f * density),
            )
            // Dual vertical grip lines inside handle
            val grooveH = (hh * 0.44f).coerceAtLeast(5f)
            val grooveY1 = hy + (hh - grooveH) * 0.5f
            val grooveCol = if (highlighted) Color(0xFF1D4ED8) else Color(0xFF3F3F46)
            drawLine(
                color = grooveCol,
                start = Offset(cx - 1.8f * density, grooveY1),
                end = Offset(cx - 1.8f * density, grooveY1 + grooveH),
                strokeWidth = 1.3f * density,
            )
            drawLine(
                color = grooveCol,
                start = Offset(cx + 1.8f * density, grooveY1),
                end = Offset(cx + 1.8f * density, grooveY1 + grooveH),
                strokeWidth = 1.3f * density,
            )
        }

        drawWideHandle(selX1, highlighted = activeZone == "left")
        drawWideHandle(selX2, highlighted = activeZone == "right")
    }
}

@Composable
private fun OhlcvPair(label: String, value: String, valueColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
            color = AppColors.textMuted,
            maxLines = 1,
        )
        Text(
            text = value,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
            ),
            color = valueColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun ClickableMaToggle(
    color: Color,
    label: String,
    value: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(5.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 9.dp, height = 2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (active) color else color.copy(alpha = 0.25f))
        )
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (active) AppColors.textSecondary else AppColors.textMuted.copy(alpha = 0.5f),
            maxLines = 1,
        )
        Text(
            text = value,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            ),
            color = if (active) AppColors.textPrimary else AppColors.textMuted.copy(alpha = 0.5f),
            maxLines = 1,
        )
    }
}

@Composable
private fun LegendLineSwatch(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 10.dp, height = 2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AppColors.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun QuickSpanChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (active) AppColors.bgCardActive else Color(0x0FFFFFFF))
            .border(1.dp, if (active) AppColors.borderStrong else AppColors.borderSubtle, shape)
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 10.5.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (active) AppColors.textPrimary else AppColors.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun ChartSrTag(label: String, isResistance: Boolean) {
    val col = if (isResistance) AppColors.bullEditorialTitle else AppColors.bearEditorialTitle
    val bg = if (isResistance) AppColors.bullRedSoft else AppColors.bearGreenSoft
    val bd = if (isResistance) AppColors.bullRedBorder else AppColors.bearGreenBorder
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, bd, shape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
            ),
            color = col,
            maxLines = 1,
        )
    }
}

/**
 * Compact Multi-Stock (`2/4` grid) Canvas Chart preserved for `MultiStockWorkspaceView` cells.
 */
@Composable
fun StockSpatialChartCanvas(
    period: String,
    bars: List<KlineBar>,
    intradayPoints: List<IntradayPoint>,
    intradayPreClose: Double?,
    chips: ChipSummary,
    corridor: CorridorOverlay?,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 20f || h <= 20f) return@Canvas

        val padX = 4f
        val padY = 6f
        val mainW = w - padX * 2f
        val priceTop = padY
        val priceH = (h - padY * 2f) * 0.78f
        val priceBottom = priceTop + priceH
        val volTop = priceBottom + 8f
        val volH = (h - padY - volTop).coerceAtLeast(10f)

        for (i in 0..3) {
            val gy = priceTop + priceH * (i / 3f)
            drawLine(
                color = AppColors.gridLine,
                start = Offset(padX, gy),
                end = Offset(padX + mainW, gy),
                strokeWidth = 1f,
            )
        }

        if (period == "intraday" && intradayPoints.size >= 2) {
            var minP = intradayPoints.minOf { it.price }
            var maxP = intradayPoints.maxOf { it.price }
            intradayPreClose?.let { pc ->
                val maxDelta = max(abs(maxP - pc), abs(minP - pc)).coerceAtLeast(pc * 0.004)
                minP = pc - maxDelta
                maxP = pc + maxDelta
            }
            val span = (maxP - minP).coerceAtLeast(0.01)
            fun yOf(p: Double): Float =
                (priceBottom - ((p - minP) / span).toFloat() * priceH).coerceIn(priceTop, priceBottom)

            intradayPreClose?.let { pc ->
                val py = yOf(pc)
                drawLine(
                    color = Color(0x55FFFFFF),
                    start = Offset(padX, py),
                    end = Offset(padX + mainW, py),
                    strokeWidth = 1.1f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                )
            }

            val pricePath = Path()
            val areaPath = Path()
            val vwapPath = Path()
            var hasVwap = false
            val stepX = mainW / (intradayPoints.size - 1).coerceAtLeast(1)

            intradayPoints.forEachIndexed { idx, pt ->
                val x = padX + idx * stepX
                val y = yOf(pt.price)
                if (idx == 0) {
                    pricePath.moveTo(x, y)
                    areaPath.moveTo(x, priceBottom)
                    areaPath.lineTo(x, y)
                } else {
                    pricePath.lineTo(x, y)
                    areaPath.lineTo(x, y)
                }
                if (idx == intradayPoints.lastIndex) {
                    areaPath.lineTo(x, priceBottom)
                    areaPath.close()
                }
                pt.avgPrice?.let { avg ->
                    val ay = yOf(avg)
                    if (!hasVwap) {
                        vwapPath.moveTo(x, ay)
                        hasVwap = true
                    } else {
                        vwapPath.lineTo(x, ay)
                    }
                }
            }

            drawPath(
                path = areaPath,
                brush = Brush.verticalGradient(
                    colors = listOf(AppColors.intradayBlue.copy(alpha = 0.25f), Color.Transparent),
                    startY = priceTop,
                    endY = priceBottom,
                ),
            )
            drawPath(path = pricePath, color = AppColors.intradayBlue, style = Stroke(width = 2.0f))
            if (hasVwap) {
                drawPath(path = vwapPath, color = AppColors.vwapAmber.copy(alpha = 0.85f), style = Stroke(width = 1.4f))
            }

            val maxVol = intradayPoints.maxOf { it.volume }.coerceAtLeast(1.0)
            intradayPoints.forEachIndexed { idx, pt ->
                val x = padX + idx * stepX
                val prevP = if (idx > 0) intradayPoints[idx - 1].price else (intradayPreClose ?: pt.price)
                val vCol = if (pt.price >= prevP) AppColors.bullRed else AppColors.bearGreen
                val vh = ((pt.volume / maxVol).toFloat() * volH).coerceIn(1f, volH)
                drawLine(
                    color = vCol.copy(alpha = 0.58f),
                    start = Offset(x, volTop + volH),
                    end = Offset(x, volTop + volH - vh),
                    strokeWidth = max(1.2f, stepX * 0.6f),
                )
            }
            return@Canvas
        }

        if (bars.isEmpty()) return@Canvas
        val visible = bars.takeLast(if (compact) 52 else 96)
        var minLow = visible.minOf { it.low }
        var maxHigh = visible.maxOf { it.high }
        corridor?.supportPrice?.let { if (it > 0) minLow = min(minLow, it * 0.992) }
        corridor?.resistancePrice?.let { if (it > 0) maxHigh = max(maxHigh, it * 1.008) }
        val span = (maxHigh - minLow).coerceAtLeast(0.01)

        fun yOf(price: Double): Float =
            (priceBottom - ((price - minLow) / span).toFloat() * priceH).coerceIn(priceTop, priceBottom)

        val slotW = mainW / visible.size.coerceAtLeast(1)
        val bodyW = (slotW * 0.66f).coerceAtLeast(1.8f)
        val maxVol = visible.maxOf { it.volume }.coerceAtLeast(1.0)

        visible.forEachIndexed { i, bar ->
            val cx = padX + i * slotW + slotW * 0.5f
            val isUp = bar.close >= bar.open
            val col = if (isUp) AppColors.bullRed else AppColors.bearGreen

            drawLine(col, Offset(cx, yOf(bar.high)), Offset(cx, yOf(bar.low)), 1.2f)
            val yOpen = yOf(bar.open)
            val yClose = yOf(bar.close)
            drawRect(
                color = col,
                topLeft = Offset(cx - bodyW * 0.5f, min(yOpen, yClose)),
                size = Size(bodyW, abs(yClose - yOpen).coerceAtLeast(1.4f)),
            )
            val vh = ((bar.volume / maxVol).toFloat() * volH).coerceIn(1.5f, volH)
            drawRect(
                color = col.copy(alpha = 0.56f),
                topLeft = Offset(cx - bodyW * 0.5f, volTop + volH - vh),
                size = Size(bodyW, vh),
            )
        }
    }
}
