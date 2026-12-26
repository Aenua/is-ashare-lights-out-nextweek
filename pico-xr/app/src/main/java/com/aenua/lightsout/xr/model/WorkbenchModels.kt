package com.aenua.lightsout.xr.model

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.optNullableDouble(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val v = optDouble(key, Double.NaN)
    return if (v.isNaN()) null else v
}

private fun JSONObject.optNullableInt(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return try {
        getInt(key)
    } catch (_: Exception) {
        null
    }
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) {
        val s = optString(i, "").trim()
        if (s.isNotEmpty()) out.add(s)
    }
    return out
}

@Immutable
data class QuoteSnap(
    val price: Double?,
    val change: Double?,
    val changePct: Double?,
    val open: Double?,
    val high: Double?,
    val low: Double?,
    val preClose: Double?,
    val turnoverPct: Double?,
    val amountWan: Double?,
    val peTtm: Double?,
    val pb: Double?,
    val totalMvYi: Double?,
    val circMvYi: Double?,
    val quoteTime: String,
) {
    companion object {
        fun fromJson(obj: JSONObject?): QuoteSnap? {
            if (obj == null) return null
            return QuoteSnap(
                price = obj.optNullableDouble("price"),
                change = obj.optNullableDouble("change"),
                changePct = obj.optNullableDouble("change_pct"),
                open = obj.optNullableDouble("open"),
                high = obj.optNullableDouble("high"),
                low = obj.optNullableDouble("low"),
                preClose = obj.optNullableDouble("pre_close") ?: obj.optNullableDouble("prev_close"),
                turnoverPct = obj.optNullableDouble("turnover_pct"),
                amountWan = obj.optNullableDouble("amount_wan"),
                peTtm = obj.optNullableDouble("pe_ttm"),
                pb = obj.optNullableDouble("pb"),
                totalMvYi = obj.optNullableDouble("total_mv_yi"),
                circMvYi = obj.optNullableDouble("circ_mv_yi"),
                quoteTime = obj.optString("quote_time", ""),
            )
        }
    }
}

@Immutable
data class T1PositionSnap(
    val shares: Double,
    val sellableShares: Double,
    val t1LockedShares: Double,
    val avgCost: Double,
    val dilutedCost: Double,
    val marketValue: Double,
    val unrealizedPnl: Double,
    val unrealizedPnlPct: Double,
    val realizedPnl: Double,
    val dayPnl: Double,
    val asOfDate: String,
) {
    companion object {
        fun fromJson(obj: JSONObject?): T1PositionSnap {
            if (obj == null) {
                return T1PositionSnap(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, "")
            }
            return T1PositionSnap(
                shares = obj.optDouble("shares", 0.0),
                sellableShares = obj.optDouble("sellable_shares", 0.0),
                t1LockedShares = obj.optDouble("t1_locked_shares", 0.0),
                avgCost = obj.optDouble("avg_cost", 0.0),
                dilutedCost = obj.optDouble("diluted_cost", 0.0),
                marketValue = obj.optDouble("market_value", 0.0),
                unrealizedPnl = obj.optDouble("unrealized_pnl", 0.0),
                unrealizedPnlPct = obj.optDouble("unrealized_pnl_pct", 0.0),
                realizedPnl = obj.optDouble("realized_pnl", 0.0),
                dayPnl = obj.optDouble("day_pnl", 0.0),
                asOfDate = obj.optString("as_of_date", ""),
            )
        }
    }
}

@Immutable
data class CorridorOverlay(
    val predictionId: Int,
    val weekLabel: String,
    val version: Int,
    val lightsRating: String,
    val expectedDirection: String,
    val expectedLowPct: Double?,
    val expectedHighPct: Double?,
    val supportPrice: Double?,
    val resistancePrice: Double?,
    val confidence: Int?,
    val invalidationTriggers: List<String>,
) {
    companion object {
        fun fromJson(obj: JSONObject?): CorridorOverlay? {
            if (obj == null) return null
            val pid = obj.optInt("prediction_id", obj.optInt("id", 0))
            if (pid <= 0) return null
            return CorridorOverlay(
                predictionId = pid,
                weekLabel = obj.optString("week_label", ""),
                version = obj.optInt("version", 1),
                lightsRating = obj.optString("lights_rating", ""),
                expectedDirection = obj.optString("expected_direction", ""),
                expectedLowPct = obj.optNullableDouble("expected_low_pct"),
                expectedHighPct = obj.optNullableDouble("expected_high_pct"),
                supportPrice = obj.optNullableDouble("support_price"),
                resistancePrice = obj.optNullableDouble("resistance_price"),
                confidence = obj.optNullableInt("confidence"),
                invalidationTriggers = obj.optJSONArray("invalidation_triggers").toStringList(),
            )
        }
    }
}

@Immutable
data class WeeklyTrendSnap(
    val points: List<Float>,
    val dayBreaks: List<Int>,
    val dates: List<String>,
    val preClose: Float?,
) {
    companion object {
        fun fromJson(obj: JSONObject?): WeeklyTrendSnap? {
            if (obj == null) return null
            val ptsArr = obj.optJSONArray("points") ?: return null
            val pts = ArrayList<Float>(ptsArr.length())
            for (i in 0 until ptsArr.length()) {
                val v = ptsArr.optDouble(i, Double.NaN)
                if (!v.isNaN() && v > 0.0) pts.add(v.toFloat())
            }
            if (pts.isEmpty()) return null
            val brkArr = obj.optJSONArray("day_breaks")
            val brks = ArrayList<Int>(brkArr?.length() ?: 0)
            if (brkArr != null) {
                for (i in 0 until brkArr.length()) {
                    val idx = brkArr.optInt(i, -1)
                    if (idx > 0) brks.add(idx)
                }
            }
            val dates = obj.optJSONArray("dates").toStringList()
            val pre = obj.optNullableDouble("pre_close")?.toFloat()
            return WeeklyTrendSnap(
                points = pts,
                dayBreaks = brks,
                dates = dates,
                preClose = pre,
            )
        }
    }
}

@Immutable
data class WatchlistItem(
    val symbol: String,
    val name: String,
    val market: String,
    val industry: String,
    val minLot: Int,
    val limitPct: Int,
    val quote: QuoteSnap?,
    val position: T1PositionSnap,
    val latestPrediction: CorridorOverlay?,
    val currentWeekPrediction: CorridorOverlay?,
    val supportBroken: Boolean,
) {
    companion object {
        fun fromJson(obj: JSONObject): WatchlistItem = WatchlistItem(
            symbol = obj.optString("symbol", ""),
            name = obj.optString("name", obj.optString("symbol", "")),
            market = obj.optString("market", "sh"),
            industry = obj.optString("industry", ""),
            minLot = obj.optInt("min_lot", 100),
            limitPct = obj.optInt("limit_pct", 10),
            quote = QuoteSnap.fromJson(obj.optJSONObject("quote")),
            position = T1PositionSnap.fromJson(obj.optJSONObject("position")),
            latestPrediction = CorridorOverlay.fromJson(obj.optJSONObject("latest_prediction")),
            currentWeekPrediction = CorridorOverlay.fromJson(obj.optJSONObject("current_week_prediction")),
            supportBroken = obj.optBoolean("support_broken", false),
        )
    }
}

@Immutable
data class PortfolioSummary(
    val stockCount: Int = 0,
    val holdingCount: Int = 0,
    val totalMarketValue: Double = 0.0,
    val totalUnrealizedPnl: Double = 0.0,
    val totalUnrealizedPct: Double = 0.0,
    val totalDayPnl: Double = 0.0,
) {
    companion object {
        fun fromJson(obj: JSONObject?): PortfolioSummary {
            if (obj == null) return PortfolioSummary()
            return PortfolioSummary(
                stockCount = obj.optInt("stock_count", 0),
                holdingCount = obj.optInt("holding_count", 0),
                totalMarketValue = obj.optDouble("total_market_value", 0.0),
                totalUnrealizedPnl = obj.optDouble("total_unrealized_pnl", 0.0),
                totalUnrealizedPct = obj.optDouble("total_unrealized_pct", 0.0),
                totalDayPnl = obj.optDouble("total_day_pnl", 0.0),
            )
        }
    }
}

@Immutable
data class KlineBar(
    val date: String,
    val open: Double,
    val close: Double,
    val high: Double,
    val low: Double,
    val volume: Double,
    val turnoverPct: Double?,
    val changePct: Double?,
) {
    companion object {
        fun fromJson(obj: JSONObject): KlineBar = KlineBar(
            date = obj.optString("date", ""),
            open = obj.optDouble("open", 0.0),
            close = obj.optDouble("close", 0.0),
            high = obj.optDouble("high", 0.0),
            low = obj.optDouble("low", 0.0),
            volume = obj.optDouble("volume", 0.0),
            turnoverPct = obj.optNullableDouble("turnover_pct"),
            changePct = obj.optNullableDouble("change_pct"),
        )
    }
}

fun isIntradayPeriod(period: String): Boolean =
    period == "intraday" || period == "intraday_1d" || period == "intraday_5d"

fun backendPeriodOf(period: String): String =
    if (isIntradayPeriod(period)) "intraday" else period

fun intradayDefaultDaysOf(period: String): Int =
    if (period == "intraday_5d") 5 else 1

@Immutable
data class IntradayPoint(
    val date: String,
    val time: String,
    val datetime: String,
    val price: Double,
    val avgPrice: Double?,
    val volume: Double,
    val amount: Double?,
    val prevClose: Double?,
) {
    companion object {
        fun fromJson(obj: JSONObject): IntradayPoint {
            val d = obj.optString("date", "")
            val t = obj.optString("time", "")
            val dt = obj.optString("datetime", "").ifBlank {
                if (d.isNotEmpty() && t.isNotEmpty()) "$d $t" else d.ifEmpty { t }
            }
            return IntradayPoint(
                date = d,
                time = t,
                datetime = dt,
                price = obj.optDouble("price", 0.0),
                avgPrice = obj.optNullableDouble("avg_price"),
                volume = obj.optDouble("volume", 0.0),
                amount = obj.optNullableDouble("amount"),
                prevClose = obj.optNullableDouble("prev_close"),
            )
        }
    }
}

@Immutable
data class ChipBin(
    val price: Double,
    val weight: Double,
)

@Immutable
data class ChipSummary(
    val available: Boolean,
    val profitRatioPct: Double?,
    val avgCost: Double?,
    val cost90Low: Double?,
    val cost90High: Double?,
    val concentration90Pct: Double?,
    val chipSignal: String,
    val bins: List<ChipBin>,
) {
    companion object {
        fun fromJson(obj: JSONObject?): ChipSummary {
            if (obj == null || obj.optString("status") != "ok") {
                return ChipSummary(false, null, null, null, null, null, "", emptyList())
            }
            val histArr = obj.optJSONArray("histogram") ?: obj.optJSONArray("bins")
            val bins = ArrayList<ChipBin>()
            if (histArr != null) {
                for (i in 0 until histArr.length()) {
                    val b = histArr.optJSONObject(i) ?: continue
                    val p = b.optDouble("price", Double.NaN)
                    val w = b.optDouble("weight", b.optDouble("ratio", 0.0))
                    if (!p.isNaN()) bins.add(ChipBin(p, w))
                }
            }
            return ChipSummary(
                available = true,
                profitRatioPct = obj.optNullableDouble("profit_ratio_pct"),
                avgCost = obj.optNullableDouble("avg_cost"),
                cost90Low = obj.optNullableDouble("cost_90_low"),
                cost90High = obj.optNullableDouble("cost_90_high"),
                concentration90Pct = obj.optNullableDouble("concentration_90_pct"),
                chipSignal = obj.optString("chip_signal", ""),
                bins = bins,
            )
        }
    }
}

@Immutable
data class TechnicalSummary(
    val available: Boolean,
    val maAlignment: String,
    val macdSignal: String,
    val ma5: Double?,
    val ma10: Double?,
    val ma20: Double?,
    val ma60: Double?,
    val rsi14: Double?,
    val kdjK: Double?,
    val kdjD: Double?,
    val kdjJ: Double?,
) {
    companion object {
        fun fromJson(obj: JSONObject?): TechnicalSummary {
            if (obj == null || obj.optString("status") != "ok") {
                return TechnicalSummary(false, "", "", null, null, null, null, null, null, null, null)
            }
            return TechnicalSummary(
                available = true,
                maAlignment = obj.optString("ma_alignment", ""),
                macdSignal = obj.optString("macd_signal", ""),
                ma5 = obj.optNullableDouble("ma5"),
                ma10 = obj.optNullableDouble("ma10"),
                ma20 = obj.optNullableDouble("ma20"),
                ma60 = obj.optNullableDouble("ma60"),
                rsi14 = obj.optNullableDouble("rsi14"),
                kdjK = obj.optNullableDouble("kdj_k"),
                kdjD = obj.optNullableDouble("kdj_d"),
                kdjJ = obj.optNullableDouble("kdj_j"),
            )
        }
    }
}

@Immutable
data class StockMarketPanel(
    val symbol: String,
    val market: String,
    val name: String,
    val industry: String,
    val minLot: Int,
    val limitPct: Int,
    val period: String,
    val adjust: String,
    val quote: QuoteSnap?,
    val bars: List<KlineBar>,
    val intradayPreClose: Double?,
    val intradayDates: List<String>,
    val intradayDates1m: List<String>,
    val intradayPoints1m: List<IntradayPoint>,
    val intradayPoints5m: List<IntradayPoint>,
    val intradayPoints: List<IntradayPoint>,
    val technicals: TechnicalSummary,
    val chips: ChipSummary,
    val position: T1PositionSnap,
    val corridor: CorridorOverlay?,
) {
    // O(1) structural equality check: avoids scanning ~3,800 KlineBar/IntradayPoint elements on every Compose skip check!
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StockMarketPanel) return false
        return symbol == other.symbol &&
            period == other.period &&
            adjust == other.adjust &&
            market == other.market &&
            name == other.name &&
            quote == other.quote &&
            bars.size == other.bars.size &&
            bars.lastOrNull() == other.bars.lastOrNull() &&
            intradayPreClose == other.intradayPreClose &&
            intradayPoints1m.size == other.intradayPoints1m.size &&
            intradayPoints1m.lastOrNull() == other.intradayPoints1m.lastOrNull() &&
            intradayPoints5m.size == other.intradayPoints5m.size &&
            intradayPoints5m.lastOrNull() == other.intradayPoints5m.lastOrNull() &&
            intradayPoints.size == other.intradayPoints.size &&
            position == other.position &&
            corridor == other.corridor &&
            technicals == other.technicals &&
            chips.available == other.chips.available &&
            chips.bins.size == other.chips.bins.size
    }

    override fun hashCode(): Int {
        var result = symbol.hashCode()
        result = 31 * result + period.hashCode()
        result = 31 * result + adjust.hashCode()
        result = 31 * result + (quote?.hashCode() ?: 0)
        result = 31 * result + bars.size
        result = 31 * result + intradayPoints1m.size
        result = 31 * result + intradayPoints5m.size
        result = 31 * result + position.hashCode()
        result = 31 * result + (corridor?.hashCode() ?: 0)
        return result
    }

    companion object {
        private fun parseIntraList(arr: JSONArray?): List<IntradayPoint> {
            if (arr == null) return emptyList()
            val out = ArrayList<IntradayPoint>(arr.length())
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { out.add(IntradayPoint.fromJson(it)) }
            }
            return out
        }

        fun fromJson(obj: JSONObject): StockMarketPanel {
            val barsArr = obj.optJSONArray("bars")
            val bars = ArrayList<KlineBar>()
            if (barsArr != null) {
                for (i in 0 until barsArr.length()) {
                    barsArr.optJSONObject(i)?.let { bars.add(KlineBar.fromJson(it)) }
                }
            }
            val intraObj = obj.optJSONObject("intraday")
            val pts1m = parseIntraList(intraObj?.optJSONArray("points_1m"))
            val pts5m = parseIntraList(intraObj?.optJSONArray("points_5m"))
            val ptsLegacy = parseIntraList(intraObj?.optJSONArray("points"))
            return StockMarketPanel(
                symbol = obj.optString("symbol", ""),
                market = obj.optString("market", ""),
                name = obj.optString("name", obj.optString("symbol", "")),
                industry = obj.optString("industry", ""),
                minLot = obj.optInt("min_lot", 100),
                limitPct = obj.optInt("limit_pct", 10),
                period = obj.optString("period", "day"),
                adjust = obj.optString("adjust", "qfq"),
                quote = QuoteSnap.fromJson(obj.optJSONObject("quote")),
                bars = bars,
                intradayPreClose = intraObj?.optNullableDouble("pre_close"),
                intradayDates = intraObj?.optJSONArray("dates").toStringList(),
                intradayDates1m = intraObj?.optJSONArray("dates_1m").toStringList(),
                intradayPoints1m = pts1m,
                intradayPoints5m = pts5m,
                intradayPoints = ptsLegacy.ifEmpty { pts1m.ifEmpty { pts5m } },
                technicals = TechnicalSummary.fromJson(obj.optJSONObject("technicals")),
                chips = ChipSummary.fromJson(obj.optJSONObject("chips")),
                position = T1PositionSnap.fromJson(obj.optJSONObject("position")),
                corridor = CorridorOverlay.fromJson(obj.optJSONObject("corridor")),
            )
        }
    }
}

@Immutable
data class NewsArticleItem(
    val title: String,
    val date: String,
    val source: String,
    val snippet: String,
    val url: String,
    val category: String,
    val symbol: String,
    val stockName: String,
) {
    companion object {
        fun fromJson(obj: JSONObject, fallbackSource: String = ""): NewsArticleItem = NewsArticleItem(
            title = obj.optString("title", "").ifBlank { obj.optString("content", "").take(48) },
            date = obj.optString("date", "").ifBlank { obj.optString("time", "") },
            source = obj.optString("source", fallbackSource),
            snippet = obj.optString("snippet", "").ifBlank { obj.optString("content", "") },
            url = obj.optString("url", ""),
            category = obj.optString("category", ""),
            symbol = obj.optString("symbol", ""),
            stockName = obj.optString("stock_name", ""),
        )
    }
}

@Immutable
data class NewsFeedState(
    val announcements: List<NewsArticleItem> = emptyList(),
    val stockNews: List<NewsArticleItem> = emptyList(),
    val telegraphs: List<NewsArticleItem> = emptyList(),
    val asOf: String = "",
) {
    companion object {
        fun fromJson(obj: JSONObject): NewsFeedState {
            fun parseList(arr: JSONArray?, src: String): List<NewsArticleItem> {
                if (arr == null) return emptyList()
                val out = ArrayList<NewsArticleItem>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { out.add(NewsArticleItem.fromJson(it, src)) }
                }
                return out
            }
            return NewsFeedState(
                announcements = parseList(obj.optJSONArray("announcements"), "法定公告"),
                stockNews = parseList(obj.optJSONArray("stock_news"), "个股资讯"),
                telegraphs = parseList(obj.optJSONArray("telegraphs"), "财联社电报"),
                asOf = obj.optString("as_of", ""),
            )
        }
    }
}

@Immutable
data class DebateRunLogEntry(
    val step: String,
    val label: String,
    val pct: Int,
    val message: String,
    val time: String,
)

@Immutable
data class DebateRunSnap(
    val id: Int,
    val symbol: String,
    val status: String,
    val currentStep: String,
    val progressPct: Int,
    val predictionId: Int?,
    val errorMessage: String,
    val latestLogMessage: String,
    val startedAt: String = "",
    val startedAtEpochMs: Long = 0L,
    val logs: List<DebateRunLogEntry> = emptyList(),
) {
    companion object {
        fun fromJson(obj: JSONObject?): DebateRunSnap? {
            if (obj == null) return null
            val id = obj.optInt("id", 0)
            if (id <= 0) return null
            val logsArr = obj.optJSONArray("logs")
            val parsedLogs = ArrayList<DebateRunLogEntry>()
            if (logsArr != null) {
                for (i in 0 until logsArr.length()) {
                    val lg = logsArr.optJSONObject(i) ?: continue
                    parsedLogs.add(
                        DebateRunLogEntry(
                            step = lg.optString("step", ""),
                            label = lg.optString("label", lg.optString("step", "")),
                            pct = lg.optInt("pct", 0),
                            message = lg.optString("message", ""),
                            time = lg.optString("ts", lg.optString("time", "")).takeLast(8),
                        )
                    )
                }
            }
            val lastMsg = parsedLogs.lastOrNull()?.message.orEmpty()
            val lastLabel = parsedLogs.lastOrNull()?.label.orEmpty()
            return DebateRunSnap(
                id = id,
                symbol = obj.optString("symbol", ""),
                status = obj.optString("status", "RUNNING"),
                currentStep = lastLabel.ifBlank { obj.optString("current_step", "") },
                progressPct = obj.optInt("progress_pct", 0),
                predictionId = obj.optNullableInt("prediction_id"),
                errorMessage = obj.optString("error_message", ""),
                latestLogMessage = lastMsg,
                startedAt = obj.optString("started_at", ""),
                logs = parsedLogs,
            )
        }
    }
}

@Immutable
data class VersionMeta(
    val id: Int,
    val weekLabel: String,
    val version: Int,
    val lightsRating: String,
    val expectedLowPct: Double? = null,
    val expectedHighPct: Double? = null,
    val supportPrice: Double? = null,
    val resistancePrice: Double? = null,
    val expectedReturnPct: Double? = null,
    val payoffAsymmetryRatio: Double? = null,
    val confidence: Int? = null,
    val reviewed: Boolean = false,
    val createdAt: String,
)

@Immutable
data class NearStageCard(
    val key: String,
    val title: String,
    val badge: String,
    val tone: String,
    val headline: String,
    val subline: String,
    val detailRaw: String,
) {
    fun detailJson(): JSONObject = try {
        JSONObject(detailRaw)
    } catch (_: Exception) {
        JSONObject()
    }
}

@Immutable
data class WeekPredictionGroup(
    val weekLabel: String,
    val versions: List<VersionMeta>,
)

@Immutable
data class NearStageState(
    val symbol: String,
    val stockName: String,
    val minLot: Int,
    val hasPrediction: Boolean,
    val selectedPredictionId: Int?,
    val weekLabel: String,
    val version: Int,
    val lightsRating: String,
    val versions: List<VersionMeta>,
    val weekGroups: List<WeekPredictionGroup> = emptyList(),
    val position: T1PositionSnap,
    val activeRun: DebateRunSnap?,
    val failedRuns: List<DebateRunSnap>,
    val cards: List<NearStageCard>,
    val predictionDetailRaw: String = "{}",
) {
    fun predictionDetailJson(): JSONObject = try {
        JSONObject(predictionDetailRaw)
    } catch (_: Exception) {
        JSONObject()
    }

    companion object {
        private fun parseVersionMeta(v: JSONObject): VersionMeta = VersionMeta(
            id = v.optInt("id", 0),
            weekLabel = v.optString("week_label", ""),
            version = v.optInt("version", 1),
            lightsRating = v.optString("lights_rating", ""),
            expectedLowPct = v.optNullableDouble("expected_low_pct"),
            expectedHighPct = v.optNullableDouble("expected_high_pct"),
            supportPrice = v.optNullableDouble("support_price"),
            resistancePrice = v.optNullableDouble("resistance_price"),
            expectedReturnPct = v.optNullableDouble("expected_return_pct"),
            payoffAsymmetryRatio = v.optNullableDouble("payoff_asymmetry_ratio"),
            confidence = v.optNullableInt("confidence"),
            reviewed = v.optBoolean("reviewed", false),
            createdAt = v.optString("created_at", ""),
        )

        fun fromJson(obj: JSONObject): NearStageState {
            val vArr = obj.optJSONArray("versions")
            val versions = ArrayList<VersionMeta>()
            if (vArr != null) {
                for (i in 0 until vArr.length()) {
                    val v = vArr.optJSONObject(i) ?: continue
                    versions.add(parseVersionMeta(v))
                }
            }
            val wgArr = obj.optJSONArray("week_groups")
            val weekGroups = ArrayList<WeekPredictionGroup>()
            if (wgArr != null && wgArr.length() > 0) {
                for (i in 0 until wgArr.length()) {
                    val wg = wgArr.optJSONObject(i) ?: continue
                    val wk = wg.optString("week_label", "")
                    val wVersArr = wg.optJSONArray("versions")
                    val wVers = ArrayList<VersionMeta>()
                    if (wVersArr != null) {
                        for (j in 0 until wVersArr.length()) {
                            wVersArr.optJSONObject(j)?.let { wVers.add(parseVersionMeta(it)) }
                        }
                    }
                    if (wVers.isNotEmpty()) {
                        weekGroups.add(WeekPredictionGroup(weekLabel = wk.ifBlank { "本周推演" }, versions = wVers))
                    }
                }
            } else if (versions.isNotEmpty()) {
                val grouped = LinkedHashMap<String, MutableList<VersionMeta>>()
                versions.forEach { vm ->
                    val wk = vm.weekLabel.ifBlank { "本周推演" }
                    grouped.getOrPut(wk) { ArrayList() }.add(vm)
                }
                grouped.forEach { (wk, list) ->
                    weekGroups.add(
                        WeekPredictionGroup(
                            weekLabel = wk,
                            versions = list.sortedWith(compareByDescending<VersionMeta> { it.version }.thenByDescending { it.id }),
                        )
                    )
                }
            }
            val fArr = obj.optJSONArray("failed_runs")
            val failedRuns = ArrayList<DebateRunSnap>()
            if (fArr != null) {
                for (i in 0 until fArr.length()) {
                    DebateRunSnap.fromJson(fArr.optJSONObject(i))?.let { failedRuns.add(it) }
                }
            }
            val cArr = obj.optJSONArray("cards")
            val cards = ArrayList<NearStageCard>()
            if (cArr != null) {
                for (i in 0 until cArr.length()) {
                    val c = cArr.optJSONObject(i) ?: continue
                    cards.add(
                        NearStageCard(
                            key = c.optString("key", ""),
                            title = c.optString("title", ""),
                            badge = c.optString("badge", ""),
                            tone = c.optString("tone", "neutral"),
                            headline = c.optString("headline", ""),
                            subline = c.optString("subline", ""),
                            detailRaw = c.optJSONObject("detail")?.toString() ?: "{}",
                        )
                    )
                }
            }
            return NearStageState(
                symbol = obj.optString("symbol", ""),
                stockName = obj.optString("stock_name", obj.optString("symbol", "")),
                minLot = obj.optInt("min_lot", 100),
                hasPrediction = obj.optBoolean("has_prediction", false),
                selectedPredictionId = obj.optNullableInt("selected_prediction_id"),
                weekLabel = obj.optString("week_label", ""),
                version = obj.optInt("version", 1),
                lightsRating = obj.optString("lights_rating", ""),
                versions = versions,
                weekGroups = weekGroups,
                position = T1PositionSnap.fromJson(obj.optJSONObject("position")),
                activeRun = DebateRunSnap.fromJson(obj.optJSONObject("active_run")),
                failedRuns = failedRuns,
                cards = cards,
                predictionDetailRaw = obj.optJSONObject("prediction_detail")?.toString() ?: "{}",
            )
        }
    }
}

@Immutable
data class WidgetCatalogItem(
    val sourceKey: String,
    val title: String,
    val group: String,
    val scope: String,
    val template: String,
    val ttlSec: Int,
    val desc: String,
) {
    companion object {
        fun fromJson(obj: JSONObject): WidgetCatalogItem = WidgetCatalogItem(
            sourceKey = obj.optString("source_key", ""),
            title = obj.optString("title", ""),
            group = obj.optString("group", ""),
            scope = obj.optString("scope", "STOCK"),
            template = obj.optString("template", "METRIC_TICKER"),
            ttlSec = obj.optInt("ttl_sec", 60),
            desc = obj.optString("desc", ""),
        )
    }
}

@Immutable
data class WidgetMetric(val label: String, val value: String, val delta: String, val tone: String)
@Immutable
data class WidgetBar(val label: String, val value: Double, val display: String, val tone: String)
@Immutable
data class WidgetFeedItem(val time: String, val title: String, val summary: String)
@Immutable
data class WidgetTableRow(val col1: String, val col2: String, val col3: String, val tone: String)

@Immutable
data class WidgetCardData(
    val sourceKey: String,
    val title: String,
    val group: String,
    val scope: String,
    val template: String,
    val targetLabel: String,
    val status: String,
    val tone: String,
    val headline: String,
    val metrics: List<WidgetMetric>,
    val bars: List<WidgetBar>,
    val feed: List<WidgetFeedItem>,
    val rows: List<WidgetTableRow>,
    val points: List<Double>,
    val asOf: String,
) {
    companion object {
        fun fromJson(obj: JSONObject?): WidgetCardData? {
            if (obj == null) return null
            val metrics = ArrayList<WidgetMetric>()
            obj.optJSONArray("metrics")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    metrics.add(WidgetMetric(m.optString("label"), m.optString("value"), m.optString("delta"), m.optString("tone", "neutral")))
                }
            }
            val bars = ArrayList<WidgetBar>()
            obj.optJSONArray("bars")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val b = arr.optJSONObject(i) ?: continue
                    bars.add(WidgetBar(b.optString("label"), b.optDouble("value", 0.0), b.optString("display"), b.optString("tone", "neutral")))
                }
            }
            val feed = ArrayList<WidgetFeedItem>()
            obj.optJSONArray("feed")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val f = arr.optJSONObject(i) ?: continue
                    feed.add(WidgetFeedItem(f.optString("time"), f.optString("title"), f.optString("summary")))
                }
            }
            val rows = ArrayList<WidgetTableRow>()
            obj.optJSONArray("rows")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val r = arr.optJSONObject(i) ?: continue
                    rows.add(WidgetTableRow(r.optString("col1"), r.optString("col2"), r.optString("col3"), r.optString("tone", "neutral")))
                }
            }
            val pts = ArrayList<Double>()
            obj.optJSONArray("points")?.let { arr ->
                for (i in 0 until arr.length()) {
                    pts.add(arr.optDouble(i, 0.0))
                }
            }
            return WidgetCardData(
                sourceKey = obj.optString("source_key"),
                title = obj.optString("title"),
                group = obj.optString("group"),
                scope = obj.optString("scope"),
                template = obj.optString("template", "METRIC_TICKER"),
                targetLabel = obj.optString("target_label", "全市场"),
                status = obj.optString("status", "ok"),
                tone = obj.optString("tone", "neutral"),
                headline = obj.optString("headline", ""),
                metrics = metrics,
                bars = bars,
                feed = feed,
                rows = rows,
                points = pts,
                asOf = obj.optString("as_of", ""),
            )
        }
    }
}

@Immutable
data class SpatialWidgetInstance(
    val id: Int,
    val anchorUuid: String,
    val sourceKey: String,
    val title: String,
    val scope: String,
    val template: String,
    val bindMode: String,
    val pinnedSymbol: String,
    val posX: Float,
    val posY: Float,
    val posZ: Float,
    val rotPitch: Float,
    val rotYaw: Float,
    val rotRoll: Float,
    val scale: Float,
    val card: WidgetCardData?,
) {
    companion object {
        fun fromJson(obj: JSONObject): SpatialWidgetInstance = SpatialWidgetInstance(
            id = obj.optInt("id", 0),
            anchorUuid = obj.optString("anchor_uuid", ""),
            sourceKey = obj.optString("source_key", ""),
            title = obj.optString("title", obj.optString("source_key", "")),
            scope = obj.optString("scope", "STOCK"),
            template = obj.optString("template", "METRIC_TICKER"),
            bindMode = obj.optString("bind_mode", "FOLLOW_FOCUS"),
            pinnedSymbol = obj.optString("pinned_symbol", ""),
            posX = obj.optDouble("pos_x", 0.0).toFloat(),
            posY = obj.optDouble("pos_y", 1.35).toFloat(),
            posZ = obj.optDouble("pos_z", -1.55).toFloat(),
            rotPitch = obj.optDouble("rot_pitch", 0.0).toFloat(),
            rotYaw = obj.optDouble("rot_yaw", 0.0).toFloat(),
            rotRoll = obj.optDouble("rot_roll", 0.0).toFloat(),
            scale = obj.optDouble("scale", 1.0).toFloat(),
            card = WidgetCardData.fromJson(obj.optJSONObject("card")),
        )
    }
}

@Immutable
data class StockSearchCandidate(
    val symbol: String,
    val name: String,
    val market: String,
)

@Immutable
data class BenchmarkIndexSnap(
    val code: String,
    val name: String,
    val region: String = "CN",
    val price: Double?,
    val change: Double?,
    val changePct: Double?,
) {
    companion object {
        fun fromJson(obj: JSONObject): BenchmarkIndexSnap = BenchmarkIndexSnap(
            code = obj.optString("code", ""),
            name = obj.optString("name", ""),
            region = obj.optString("region", "CN"),
            price = obj.optNullableDouble("price"),
            change = obj.optNullableDouble("change"),
            changePct = obj.optNullableDouble("change_pct"),
        )
    }
}

const val DEFAULT_UNRECOMMENDED_MODELS_WARNING =
    "系统锚定顶级模型推理上限，为收敛 Harness Debt 允许模型高自主推演；部分模型信息整合弱，抗幻觉能力受限，请谨慎使用。"

@Immutable
data class LlmModelOption(
    val id: String,
    val label: String,
) {
    companion object {
        fun fromJson(obj: JSONObject): LlmModelOption = LlmModelOption(
            id = obj.optString("id", ""),
            label = obj.optString("label", obj.optString("id", "")),
        )
    }
}

@Immutable
data class LlmProviderSpec(
    val id: String,
    val name: String,
    val vendor: String,
    val tier: String, // "primary" | "more"
    val tagline: String,
    val apiKeyField: String,
    val reasoningModelField: String,
    val fastModelField: String,
    val baseUrlField: String,
    val proxyField: String,
    val enableSearchField: String,
    val defaultBaseUrl: String,
    val keyPlaceholder: String,
    val searchProviderId: String,
    val reasoningModels: List<LlmModelOption>,
    val fastModels: List<LlmModelOption>,
) {
    val isOverseas: Boolean
        get() = id == "gemini" || id == "chatgpt" || id == "claude"

    fun unifiedModels(): List<LlmModelOption> {
        val seen = LinkedHashSet<String>()
        val out = ArrayList<LlmModelOption>(reasoningModels.size + fastModels.size)
        for (m in reasoningModels) {
            if (m.id.isNotBlank() && seen.add(m.id)) out.add(m)
        }
        for (m in fastModels) {
            if (m.id.isNotBlank() && seen.add(m.id)) out.add(m)
        }
        return out
    }

    companion object {
        fun fromJson(obj: JSONObject): LlmProviderSpec {
            fun parseModels(arr: JSONArray?): List<LlmModelOption> {
                if (arr == null) return emptyList()
                val list = ArrayList<LlmModelOption>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { m ->
                        val parsed = LlmModelOption.fromJson(m)
                        if (parsed.id.isNotBlank()) list.add(parsed)
                    }
                }
                return list
            }
            val pid = obj.optString("id", "gemini")
            return LlmProviderSpec(
                id = pid,
                name = obj.optString("name", pid),
                vendor = obj.optString("vendor", ""),
                tier = obj.optString("tier", "primary"),
                tagline = obj.optString("tagline", ""),
                apiKeyField = obj.optString("api_key_field", "${pid}_api_key"),
                reasoningModelField = obj.optString("reasoning_model_field", "${pid}_model"),
                fastModelField = obj.optString("fast_model_field", "${pid}_fast_model"),
                baseUrlField = obj.optString("base_url_field", "${pid}_base_url"),
                proxyField = obj.optString("proxy_field", "${pid}_proxy"),
                enableSearchField = obj.optString("enable_search_field", "${pid}_enable_search"),
                defaultBaseUrl = obj.optString("default_base_url", ""),
                keyPlaceholder = obj.optString("key_placeholder", "输入 API Key"),
                searchProviderId = obj.optString("search_provider_id", "${pid}_search"),
                reasoningModels = parseModels(obj.optJSONArray("reasoning_models")),
                fastModels = parseModels(obj.optJSONArray("fast_models")),
            )
        }

        fun defaultCatalog(): List<LlmProviderSpec> = listOf(
            LlmProviderSpec(
                id = "gemini",
                name = "Gemini",
                vendor = "Google",
                tier = "primary",
                tagline = "Google AI Studio",
                apiKeyField = "gemini_api_key",
                reasoningModelField = "gemini_model",
                fastModelField = "cleaning_gemini_model",
                baseUrlField = "gemini_base_url",
                proxyField = "gemini_proxy",
                enableSearchField = "gemini_enable_search",
                defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
                keyPlaceholder = "输入 Gemini API Key",
                searchProviderId = "gemini_search",
                reasoningModels = listOf(
                    LlmModelOption("gemini-4-carbon", "Gemini 4 Carbon"),
                    LlmModelOption("gemini-4-neon", "Gemini 4 Neon"),
                    LlmModelOption("gemini-4-hydrogen", "Gemini 4 Hydrogen"),
                ),
                fastModels = listOf(
                    LlmModelOption("gemini-4-carbon", "Gemini 4 Carbon"),
                    LlmModelOption("gemini-4-neon", "Gemini 4 Neon"),
                    LlmModelOption("gemini-4-hydrogen", "Gemini 4 Hydrogen"),
                ),
            ),
            LlmProviderSpec(
                id = "chatgpt",
                name = "ChatGPT",
                vendor = "OpenAI",
                tier = "primary",
                tagline = "OpenAI",
                apiKeyField = "chatgpt_api_key",
                reasoningModelField = "chatgpt_model",
                fastModelField = "chatgpt_fast_model",
                baseUrlField = "chatgpt_base_url",
                proxyField = "chatgpt_proxy",
                enableSearchField = "chatgpt_enable_search",
                defaultBaseUrl = "https://api.openai.com/v1",
                keyPlaceholder = "输入 OpenAI API Key",
                searchProviderId = "chatgpt_search",
                reasoningModels = listOf(
                    LlmModelOption("gpt-6.3-astra", "GPT-6.3 Astra"),
                    LlmModelOption("gpt-6.2-sol", "GPT-6.2 Sol"),
                    LlmModelOption("gpt-6.1-terra", "GPT-6.1 Terra"),
                ),
                fastModels = listOf(
                    LlmModelOption("gpt-6.3-astra", "GPT-6.3 Astra"),
                    LlmModelOption("gpt-6.2-sol", "GPT-6.2 Sol"),
                    LlmModelOption("gpt-6.1-terra", "GPT-6.1 Terra"),
                ),
            ),
            LlmProviderSpec(
                id = "claude",
                name = "Claude",
                vendor = "Anthropic",
                tier = "primary",
                tagline = "Anthropic",
                apiKeyField = "claude_api_key",
                reasoningModelField = "claude_model",
                fastModelField = "claude_fast_model",
                baseUrlField = "claude_base_url",
                proxyField = "claude_proxy",
                enableSearchField = "claude_enable_search",
                defaultBaseUrl = "https://api.anthropic.com/v1",
                keyPlaceholder = "输入 Claude API Key",
                searchProviderId = "claude_search",
                reasoningModels = listOf(
                    LlmModelOption("claude-opus-5-5", "Claude Opus 5.5"),
                    LlmModelOption("claude-fable-5-2", "Claude Fable 5.2"),
                    LlmModelOption("claude-sonnet-5-5", "Claude Sonnet 5.5"),
                ),
                fastModels = listOf(
                    LlmModelOption("claude-opus-5-5", "Claude Opus 5.5"),
                    LlmModelOption("claude-fable-5-2", "Claude Fable 5.2"),
                    LlmModelOption("claude-sonnet-5-5", "Claude Sonnet 5.5"),
                ),
            ),
            LlmProviderSpec(
                id = "kimi",
                name = "Kimi",
                vendor = "月之暗面",
                tier = "more",
                tagline = "Moonshot AI",
                apiKeyField = "kimi_api_key",
                reasoningModelField = "kimi_model",
                fastModelField = "kimi_fast_model",
                baseUrlField = "kimi_base_url",
                proxyField = "kimi_proxy",
                enableSearchField = "kimi_enable_search",
                defaultBaseUrl = "https://api.moonshot.cn/v1",
                keyPlaceholder = "输入 Kimi API Key",
                searchProviderId = "kimi_search",
                reasoningModels = listOf(
                    LlmModelOption("kimi-k3.1-pro", "Kimi K3.1 Pro"),
                ),
                fastModels = listOf(
                    LlmModelOption("kimi-k3.1-pro", "Kimi K3.1 Pro"),
                ),
            ),
            LlmProviderSpec(
                id = "qwen",
                name = "千问",
                vendor = "阿里云百炼",
                tier = "more",
                tagline = "DashScope",
                apiKeyField = "qwen_api_key",
                reasoningModelField = "qwen_model",
                fastModelField = "qwen_fast_model",
                baseUrlField = "qwen_base_url",
                proxyField = "qwen_proxy",
                enableSearchField = "qwen_enable_search",
                defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
                keyPlaceholder = "输入千问 API Key",
                searchProviderId = "qwen_search",
                reasoningModels = listOf(
                    LlmModelOption("qwen4-max", "Qwen 4 Max"),
                ),
                fastModels = listOf(
                    LlmModelOption("qwen4-max", "Qwen 4 Max"),
                ),
            ),
            LlmProviderSpec(
                id = "deepseek",
                name = "DeepSeek",
                vendor = "深度求索",
                tier = "more",
                tagline = "DeepSeek",
                apiKeyField = "deepseek_api_key",
                reasoningModelField = "deepseek_reasoning_model",
                fastModelField = "deepseek_fast_model",
                baseUrlField = "deepseek_base_url",
                proxyField = "deepseek_proxy",
                enableSearchField = "deepseek_enable_search",
                defaultBaseUrl = "https://api.deepseek.com/v1",
                keyPlaceholder = "输入 DeepSeek API Key",
                searchProviderId = "deepseek_search",
                reasoningModels = listOf(
                    LlmModelOption("deepseek-v4-pro", "DeepSeek V4 Pro"),
                ),
                fastModels = listOf(
                    LlmModelOption("deepseek-v4-pro", "DeepSeek V4 Pro"),
                ),
            ),
            LlmProviderSpec(
                id = "glm",
                name = "智谱",
                vendor = "智谱清言",
                tier = "more",
                tagline = "BigModel",
                apiKeyField = "glm_api_key",
                reasoningModelField = "glm_model",
                fastModelField = "glm_fast_model",
                baseUrlField = "glm_base_url",
                proxyField = "glm_proxy",
                enableSearchField = "glm_enable_search",
                defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
                keyPlaceholder = "输入智谱 API Key",
                searchProviderId = "glm_search",
                reasoningModels = listOf(
                    LlmModelOption("glm-5.4", "GLM-5.4"),
                ),
                fastModels = listOf(
                    LlmModelOption("glm-5.4", "GLM-5.4"),
                ),
            ),
            LlmProviderSpec(
                id = "volcengine",
                name = "豆包",
                vendor = "火山方舟",
                tier = "more",
                tagline = "Volcengine Ark",
                apiKeyField = "volcengine_api_key",
                reasoningModelField = "volcengine_model",
                fastModelField = "volcengine_fast_model",
                baseUrlField = "volcengine_base_url",
                proxyField = "volcengine_proxy",
                enableSearchField = "volcengine_enable_search",
                defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
                keyPlaceholder = "输入豆包 API Key",
                searchProviderId = "volcengine_search",
                reasoningModels = listOf(
                    LlmModelOption("doubao-seed-2-1-pro-260915", "Doubao Seed 2.1 Pro"),
                ),
                fastModels = listOf(
                    LlmModelOption("doubao-seed-2-1-pro-260915", "Doubao Seed 2.1 Pro"),
                ),
            ),
        )
    }
}

@Immutable
data class CloudAccountState(
    val computeMode: String = "byok",
    val loggedIn: Boolean = false,
    val email: String = "",
    val balanceCredits: Int = 0,
    val baseUrl: String = "https://stop-dreaming.com/lights-pay",
    val storeUrl: String = "https://stop-dreaming.com/lights-pay",
    val hasGeminiKey: Boolean = false,
    val geminiModel: String = "gemini-4-carbon",
    val cleaningModel: String = "gemini-4-carbon",
    val geminiProxy: String = "",
    val resolvedProvider: String = "gemini",
    val resolvedStressProvider: String = "gemini",
    val stressTesterProvider: String = "same",
    val settingsValues: Map<String, String> = emptyMap(),
    val configuredFlags: Map<String, Boolean> = emptyMap(),
    val providers: List<LlmProviderSpec> = LlmProviderSpec.defaultCatalog(),
    val unrecommendedWarning: String = DEFAULT_UNRECOMMENDED_MODELS_WARNING,
) {
    fun isProviderConfigured(spec: LlmProviderSpec): Boolean {
        if (configuredFlags["has_${spec.apiKeyField}"] == true) return true
        if (spec.id == "gemini" && hasGeminiKey) return true
        if (spec.id == "chatgpt" && configuredFlags["has_reasoning_api_key"] == true) return true
        return false
    }

    fun configuredProviders(): List<LlmProviderSpec> = providers.filter { isProviderConfigured(it) }

    fun findProvider(providerId: String): LlmProviderSpec =
        providers.firstOrNull { it.id == providerId } ?: providers.first()

    fun formatCleanProviderModelOption(spec: LlmProviderSpec): String {
        val mId = (settingsValues[spec.reasoningModelField] ?: "").trim()
            .ifEmpty { spec.unifiedModels().firstOrNull()?.id ?: "" }
        val preset = spec.unifiedModels().firstOrNull { it.id == mId }
        val rawLabel = (preset?.label ?: mId).replace(Regex("\\s*[（(][^）)]*[）)]"), "").trim()
            .ifEmpty { spec.name }
        val low = rawLabel.lowercase()
        val knownPrefixes = listOf("gemini", "gpt", "o1", "o3", "o4", "claude", "deepseek", "qwen", "kimi", "glm", "doubao")
        return if (low.contains(spec.name.lowercase()) || knownPrefixes.any { low.startsWith(it) }) {
            rawLabel
        } else {
            "${spec.name} · $rawLabel"
        }
    }
}
