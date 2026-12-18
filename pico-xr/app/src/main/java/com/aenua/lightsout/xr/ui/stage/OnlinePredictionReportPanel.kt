package com.aenua.lightsout.xr.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aenua.lightsout.xr.model.NearStageState
import com.aenua.lightsout.xr.theme.AppColors
import com.aenua.lightsout.xr.ui.components.*
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private data class SubStageSpec(
    val key: String,
    val idx: String,
    val label: String,
    val fullLabel: String,
)

private data class CheckGroupSpec(
    val key: String,
    val anchorVer: JSONObject,
    val checksAsc: List<JSONObject>,
)

private data class ParsedClaimItem(
    val claim: String,
    val evidence: String,
    val refs: List<String>,
    val kindTag: String = "",
    val conf: Int? = null,
)

private data class ParsedMagRow(
    val mainLabel: String,
    val subLabel: String,
    val body: String,
    val tone: String, // "up" | "down" | "neutral" | "warn" | "ok" | "err"
    val refs: List<String> = emptyList(),
)

private val V3_SUB_STAGES = listOf(
    SubStageSpec("gather", "1", "采集", "信息采集与基准率锚"),
    SubStageSpec("thesis", "2", "立论", "全景因果立论"),
    SubStageSpec("stress", "3", "压测", "满血极限压测"),
    SubStageSpec("arbiter", "4", "终裁", "贝叶斯三态终裁"),
    SubStageSpec("verdict", "5", "结论", "核心结论与执行"),
)

private val V2_SUB_STAGES = listOf(
    SubStageSpec("gather", "1", "采集", "信息采集"),
    SubStageSpec("r1_thesis", "2", "立论", "多空立论"),
    SubStageSpec("judge_r1", "3", "一审", "裁判一审"),
    SubStageSpec("r2_rebuttal", "4", "辩论", "多空辩论"),
    SubStageSpec("judge_r2", "5", "终审", "裁判终审"),
    SubStageSpec("verdict", "6", "结论", "核心结论与执行"),
)

/**
 * 1:1 Spatial Port of Online `#prediction-report-view` (`renderPredictionReportPage` in `src/app/static/app.js`):
 * - Top `.report-page-bar`: back chevron `‹`, `股票名 26-W51`, `代码 · 窗口 · vX · 时间`, and `快检 / 更新推演 / 周末复盘 / 日志 / 删除 / ✕` actions
 * - Two-tier `.ed-nav-hierarchy`:
 *   * L1 `.ed-macro-rail`: `[● 推演 MM/DD] → [● 快检 MM/DD] → [● 推演 ...] → [● 复盘]`
 *   * L2 `.ed-subnode-row`: `采集 · 立论 · 压测 · 终裁 · 结论` (`stresstest_v3`) or `采集 · 立论 · 一审 · 辩论 · 终审 · 结论` (`mad_v2`)
 * - Full stage views for `结论`, `采集` (filterable ledger), V3 `立论 / 压测 / 终裁`, legacy v2 `立论 / 一审 / 辩论 / 终审`, `快检`, `复盘` (multi-version compare), and `运行日志`, plus bottom `← 上一环节 / 下一环节 →` stepper.
 */
@Composable
fun OnlinePredictionReportPanel(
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
    val pageShape = RoundedCornerShape(32.dp)
    if (nearStage == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(pageShape)
                .background(Color(0xF81C1C1E))
                .border(1.dp, AppColors.borderMedium, pageShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "正在加载推演报告...",
                style = PicoTheme.typography.bodyMedium,
                color = AppColors.textSecondary,
            )
        }
        return
    }

    val p = remember(nearStage.predictionDetailRaw, nearStage.selectedPredictionId, nearStage.cards) {
        val raw = nearStage.predictionDetailJson()
        if (raw.optInt("id", 0) != 0) raw else synthesizeFallbackDetailFromCards(nearStage)
    }
    val predId = p.optInt("id", nearStage.selectedPredictionId ?: 0)
    val isV3 = p.optString("architecture_ver", "") == "stresstest_v3"
    val subStages = if (isV3) V3_SUB_STAGES else V2_SUB_STAGES
    val subStageKeys = remember(isV3) { subStages.map { it.key }.toSet() }

    val versionsAsc = remember(p) {
        val arr = p.optJSONArray("versions")
        val list = ArrayList<JSONObject>()
        if (arr != null && arr.length() > 0) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(it) }
            }
        }
        if (list.isEmpty()) list.add(p)
        list.sortedWith(
            compareBy<JSONObject> { it.optInt("version", 1) }
                .thenBy { abs(it.optInt("id", 0)) }
        )
    }

    val checksAsc = remember(p) {
        val arr = p.optJSONArray("midweek_checks")
        val list = ArrayList<JSONObject>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(it) }
            }
        }
        list.sortedWith(
            compareBy<JSONObject> { normTs(it.optString("check_time")) }
                .thenBy { abs(it.optInt("id", 0)) }
        )
    }

    val checkGroupsByVerId = remember(versionsAsc, checksAsc) {
        val buckets = LinkedHashMap<Int, MutableList<JSONObject>>()
        versionsAsc.forEach { v -> buckets[v.optInt("id", 0)] = ArrayList() }
        val hasVerTs = versionsAsc.any { normTs(it.optString("created_at")).isNotEmpty() }
        for (c in checksAsc) {
            val cTs = normTs(c.optString("check_time"))
            var assignedId = versionsAsc.lastOrNull()?.optInt("id", 0) ?: 0
            val cPid = c.optInt("prediction_id", 0)
            val directMatch = versionsAsc.firstOrNull { it.optInt("id", 0) == cPid }
            if (cTs.isNotEmpty() && hasVerTs) {
                var winVer: JSONObject? = null
                for (i in versionsAsc.indices) {
                    val vCur = versionsAsc[i]
                    val vNext = versionsAsc.getOrNull(i + 1)
                    val tCur = normTs(vCur.optString("created_at"))
                    val tNext = vNext?.let { normTs(it.optString("created_at")) }.orEmpty()
                    if ((tCur.isEmpty() || cTs >= tCur) && (tNext.isEmpty() || cTs < tNext)) {
                        winVer = vCur
                        break
                    }
                }
                assignedId = when {
                    winVer != null -> winVer.optInt("id", 0)
                    directMatch != null -> directMatch.optInt("id", 0)
                    cTs < normTs(versionsAsc.first().optString("created_at")) -> versionsAsc.first().optInt("id", 0)
                    else -> assignedId
                }
            } else if (directMatch != null) {
                assignedId = directMatch.optInt("id", 0)
            }
            buckets[assignedId]?.add(c)
        }
        val out = LinkedHashMap<String, CheckGroupSpec>()
        versionsAsc.forEach { v ->
            val vid = v.optInt("id", 0)
            val b = buckets[vid].orEmpty()
            if (b.isNotEmpty()) {
                val gKey = "checks_$vid"
                out[gKey] = CheckGroupSpec(key = gKey, anchorVer = v, checksAsc = b)
            }
        }
        out
    }

    val latestCheckGroupKey = checkGroupsByVerId.keys.lastOrNull()
    val rev = p.optJSONObject("weekly_review")
    val runLogsArr = p.optJSONArray("run_logs") ?: JSONArray()

    fun mapExternalCardKeyToNode(extKey: String?): String = when (extKey) {
        "BULL" -> if (isV3) "thesis" else "r1_thesis"
        "BEAR" -> if (isV3) "stress" else "r2_rebuttal"
        "PLAYBOOK_T1" -> latestCheckGroupKey ?: "verdict"
        "REVIEW" -> "review"
        else -> "verdict"
    }

    var activeNode by remember(predId, expandedCardKey) {
        mutableStateOf(mapExternalCardKeyToNode(expandedCardKey))
    }
    var lastSubNode by remember(predId) {
        mutableStateOf(if (activeNode in subStageKeys) activeNode else "verdict")
    }
    var prevNonLogNode by remember(predId) { mutableStateOf("verdict") }
    var confirmDeleteArmed by remember(predId) { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    LaunchedEffect(activeNode, predId) {
        if (activeNode in subStageKeys) {
            lastSubNode = activeNode
        }
        if (activeNode != "__logs__") {
            prevNonLogNode = activeNode
        }
        scrollState.scrollTo(0)
    }

    val stockName = p.optString("stock_name").ifBlank { nearStage.stockName.ifBlank { nearStage.symbol } }
    val symbol = p.optString("symbol").ifBlank { nearStage.symbol }
    val rawWeekLabel = p.optString("week_label").ifBlank { nearStage.weekLabel }
    val shortWeekTag = extractShortWeekTag(rawWeekLabel)
    val weekWindowSub = extractParenSubtitle(rawWeekLabel)
    val verNum = p.optInt("version", nearStage.version)
    val createdShort = fmtTimestampShort(p.optString("created_at"))
    val metaSub = listOfNotNull(
        symbol.takeIf { it.isNotBlank() },
        weekWindowSub.takeIf { it.isNotBlank() },
        "v$verNum",
        createdShort.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(pageShape)
            .background(Color(0xF81C1C1E))
            .border(1.dp, AppColors.borderStrong, pageShape)
            .padding(horizontal = 26.dp, vertical = 18.dp),
    ) {
        // 1. Top `.report-page-bar` (Exact online title bar + right actions)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0x14FFFFFF))
                        .subtleSpatialHover()
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "‹",
                        style = PicoTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = Color(0xFFF2F2F7),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (shortWeekTag.isNotBlank()) "$stockName $shortWeekTag" else stockName,
                        style = PicoTheme.typography.titleMedium.copy(
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color(0xFFF5F5F7),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = metaSub,
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = Color(0xFF868692),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (!busyLabel.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x24F6D38B))
                            .border(0.8.dp, Color(0x55F6D38B), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = busyLabel,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                            color = AppColors.amberEditorialTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (predId > 0) {
                    ReportTopActionBtn(label = "周中快检", onClick = onRunMidweekCheck)
                    ReportTopActionBtn(label = "更新推演", onClick = onRunMidweekRevise)
                    ReportTopActionBtn(
                        label = if (rev != null) "重新复盘" else "周末复盘",
                        emphasized = rev == null,
                        onClick = onRunWeekendReview,
                    )
                }
                if (runLogsArr.length() > 0) {
                    ReportTopActionBtn(
                        label = if (activeNode == "__logs__") "返回报告" else "日志",
                        active = activeNode == "__logs__",
                        onClick = {
                            activeNode = if (activeNode == "__logs__") prevNonLogNode else "__logs__"
                        },
                    )
                }
                if (onDeleteCurrentVersion != null && predId != 0) {
                    ReportTopActionBtn(
                        label = if (confirmDeleteArmed) "确认删除?" else "删除",
                        danger = true,
                        active = confirmDeleteArmed,
                        onClick = {
                            if (confirmDeleteArmed) {
                                confirmDeleteArmed = false
                                onDeleteCurrentVersion(predId)
                            } else {
                                confirmDeleteArmed = true
                            }
                        },
                    )
                }
                IconSquareBtn(glyph = "✕", size = 28.dp, onClick = onClose)
            }
        }

        EditorialHairline(Color(0x16FFFFFF))

        // 2. Two-Tier `.ed-nav-hierarchy` (Row 1 Macro Timeline + Row 2 Sub-stage Rail)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Row 1: `.ed-macro-rail` ([推演 MM/DD] -> [快检 MM/DD] -> ... -> [复盘])
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val multiVer = versionsAsc.size > 1
                versionsAsc.forEachIndexed { vIdx, vObj ->
                    if (vIdx > 0) {
                        MacroConnectorLine()
                    }
                    val vid = vObj.optInt("id", 0)
                    val isCurVer = vid == predId
                    val isDeduceActive = isCurVer && activeNode in subStageKeys
                    val vRating = vObj.optString("lights_rating", p.optString("lights_rating", ""))
                    val vTone = AppColors.ratingTone(vRating)
                    val vDate = fmtMdShort(vObj.optString("created_at"))
                    MacroTimelineNode(
                        title = if (multiVer) "推演 v${vObj.optInt("version", vIdx + 1)}" else "推演",
                        subDate = vDate.ifBlank { "--" },
                        dotColor = macroDotColorForTone(vTone, active = isDeduceActive, isCurrentVer = isCurVer),
                        active = isDeduceActive,
                        onClick = {
                            confirmDeleteArmed = false
                            if (isCurVer) {
                                activeNode = lastSubNode
                            } else if (vid != 0) {
                                onSelectVersion(vid)
                            }
                        },
                    )

                    val gKey = "checks_$vid"
                    val chkGroup = checkGroupsByVerId[gKey]
                    if (chkGroup != null) {
                        MacroConnectorLine()
                        val hasAlert = chkGroup.checksAsc.any {
                            it.optBoolean("recommend_revision") ||
                                !it.optString("severity", "NORMAL").equals("NORMAL", ignoreCase = true)
                        }
                        val lastChkDate = fmtMdShort(chkGroup.checksAsc.last().optString("check_time"))
                        val isChkActive = activeNode == gKey
                        MacroTimelineNode(
                            title = if (chkGroup.checksAsc.size > 1) "快检×${chkGroup.checksAsc.size}" else "快检",
                            subDate = lastChkDate.ifBlank { "--" },
                            dotColor = if (hasAlert) Color(0xFFF5A623) else Color(0xFF64D2FF),
                            active = isChkActive,
                            onClick = {
                                confirmDeleteArmed = false
                                activeNode = gKey
                            },
                        )
                    }
                }

                MacroConnectorLine()
                val revDone = rev != null
                val revDate = if (revDone) fmtMdShort(rev!!.optString("created_at")).ifBlank { "已完成" } else "待执行"
                MacroTimelineNode(
                    title = "复盘",
                    subDate = revDate,
                    dotColor = if (revDone) Color(0xFF4ADE80) else Color(0x45FFFFFF),
                    hollowDot = !revDone,
                    active = activeNode == "review",
                    onClick = {
                        confirmDeleteArmed = false
                        activeNode = "review"
                    },
                )
            }

            // Row 2: `.ed-subnode-row` (`采集 · 立论 · 压测 · 终裁 · 结论` or v2 6-stage)
            if (activeNode in subStageKeys) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    subStages.forEachIndexed { idx, st ->
                        if (idx > 0) {
                            Text(
                                text = "·",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                                color = Color(0x38FFFFFF),
                            )
                        }
                        val isSubActive = activeNode == st.key
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (isSubActive) Color(0x1EFFFFFF) else Color.Transparent)
                                .subtleSpatialHover()
                                .clickable { activeNode = st.key }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "${st.idx} ${st.label}",
                                style = PicoTheme.typography.labelMedium.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSubActive) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (isSubActive) Color(0xFFF5F5F7) else Color(0xFF8E8E98),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        EditorialHairline(Color(0x16FFFFFF))

        // 3. Scrollable `.ed-stage-wrap` Body + Bottom Prev/Next Stage Stepper
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(top = 14.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                activeNode == "__logs__" -> OnlineStageRunLogsView(
                    runLogs = runLogsArr,
                    onBackToReport = { activeNode = prevNonLogNode },
                )

                activeNode == "gather" -> OnlineStageGatherView(
                    p = p,
                    isV3 = isV3,
                )

                activeNode == "thesis" -> OnlineStageV3ThesisView(
                    p = p,
                    onJumpToGather = { activeNode = "gather" },
                )

                activeNode == "stress" -> OnlineStageV3StressView(
                    p = p,
                    onJumpToGather = { activeNode = "gather" },
                )

                activeNode == "arbiter" -> OnlineStageV3ArbiterView(
                    p = p,
                    onJumpToGather = { activeNode = "gather" },
                )

                activeNode == "r1_thesis" -> OnlineStageV2ThesisView(
                    p = p,
                    onJumpToGather = { activeNode = "gather" },
                )

                activeNode == "judge_r1" -> OnlineStageV2JudgeR1View(p = p)

                activeNode == "r2_rebuttal" -> OnlineStageV2RebuttalView(
                    p = p,
                    onJumpToGather = { activeNode = "gather" },
                )

                activeNode == "judge_r2" -> OnlineStageV2JudgeR2View(p = p)

                activeNode == "verdict" -> OnlineStageVerdictView(
                    p = p,
                    nearStage = nearStage,
                    isV3 = isV3,
                )

                checkGroupsByVerId.containsKey(activeNode) -> OnlineStageMidweekChecksView(
                    p = p,
                    group = checkGroupsByVerId.getValue(activeNode),
                    onTriggerRevise = onRunMidweekRevise,
                )

                activeNode == "review" -> OnlineStageWeekendReviewView(
                    p = p,
                    versionsAsc = versionsAsc,
                    isV3 = isV3,
                    busyLabel = busyLabel,
                    onTriggerWeekendReview = onRunWeekendReview,
                )

                else -> OnlineStageVerdictView(
                    p = p,
                    nearStage = nearStage,
                    isV3 = isV3,
                )
            }

            // Bottom `.ed-stage-nav` Prev / Next Stepper for reasoning sub-nodes
            if (activeNode in subStageKeys) {
                val curIdx = subStages.indexOfFirst { it.key == activeNode }
                val prevSpec = subStages.getOrNull(curIdx - 1)
                val nextSpec = subStages.getOrNull(curIdx + 1)
                if (prevSpec != null || nextSpec != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    EditorialHairline(Color(0x16FFFFFF))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (prevSpec != null) {
                            StageStepperButton(
                                arrow = "←",
                                meta = "上一环节",
                                title = prevSpec.fullLabel,
                                isNext = false,
                                onClick = { activeNode = prevSpec.key },
                            )
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        if (nextSpec != null) {
                            StageStepperButton(
                                arrow = "→",
                                meta = "下一环节",
                                title = nextSpec.fullLabel,
                                isNext = true,
                                onClick = { activeNode = nextSpec.key },
                            )
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// Stage 5/6: 结论 (`verdict`) — Exact online `.ed-front` layout
// ============================================================================
@Composable
private fun OnlineStageVerdictView(
    p: JSONObject,
    nearStage: NearStageState,
    isV3: Boolean,
) {
    val dp = p.optJSONObject("data_packet") ?: JSONObject()
    val arb = p.optJSONObject("arbiter") ?: JSONObject()
    val j2 = p.optJSONObject("judge_r2") ?: JSONObject()
    val stress = p.optJSONObject("stress_test") ?: JSONObject()
    val pa = p.optJSONObject("position_advice") ?: JSONObject()

    val rating = p.optString("lights_rating").ifBlank { nearStage.lightsRating.ifBlank { "--" } }
    val verdictTone = AppColors.ratingTone(rating)
    val headlineColor = AppColors.toneEditorialHeadline(verdictTone)

    val dirUpper = p.optString("expected_direction", "").uppercase(Locale.US)
    val dirDisplay = when (dirUpper) {
        "UP" -> "看多上行"
        "DOWN" -> "看空防守"
        "SIDEWAYS" -> "区间震荡"
        else -> p.optString("expected_direction").ifBlank { "--" }
    }
    val confVal = p.opt("confidence")?.toString()?.toIntOrNull()
    val activeBars = if (confVal != null) ((confVal / 20.0).roundToInt()).coerceIn(1, 5) else 0

    val activeVerdictObj = if (isV3 && arb.length() > 0) arb else j2
    val standfirst = stripDisclaimer(
        activeVerdictObj.optString("verdict_summary")
            .ifBlank { activeVerdictObj.optString("arbiter_narrative") }
            .ifBlank { activeVerdictObj.optString("revision_reason") }
    )

    val failedSources = extractFailedSourceNames(dp.optJSONObject("sources_status"))
    if (failedSources.isNotEmpty()) {
        ReportDataWarnBanner(failedSources)
    }

    // 1. `.ed-front-head`: Kicker + Signal Bars -> 34sp Title -> Standfirst
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(headlineColor)
            )
            Text(
                text = dirDisplay,
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = Color(0xFFD6D6DE),
            )
            if (confVal != null) {
                Text(text = "·", color = Color(0x55FFFFFF), style = PicoTheme.typography.bodyTiny)
                Text(
                    text = "置信度 $confVal%",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0xFFA8A8B3),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    for (b in 1..5) {
                        Box(
                            modifier = Modifier
                                .width(3.5.dp)
                                .height((6 + b * 2).dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(if (b <= activeBars) headlineColor else Color(0x28FFFFFF))
                        )
                    }
                }
            }
        }

        Text(
            text = rating,
            style = PicoTheme.typography.headlineMedium.copy(
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = headlineColor,
        )

        if (standfirst.isNotBlank()) {
            FormattedProseText(text = standfirst, fontSizeSp = 15f, lineHeightSp = 23.5f, color = Color(0xFFE6E6EE))
        }
    }

    // 2. `.ed-front-figures`: 3-column key figures (`预测区间` | `压力位` | `支撑位`)
    val lowPct = p.optDoubleOrNull("expected_low_pct")
    val highPct = p.optDoubleOrNull("expected_high_pct")
    val resPrice = p.optDoubleOrNull("resistance_price")
    val supPrice = p.optDoubleOrNull("support_price")
    val refPrice = dp.optJSONObject("quote")?.optDoubleOrNull("price")

    val lowPx = if (refPrice != null && refPrice > 0 && lowPct != null) refPrice * (1.0 + lowPct / 100.0) else null
    val highPx = if (refPrice != null && refPrice > 0 && highPct != null) refPrice * (1.0 + highPct / 100.0) else null
    val resDist = if (refPrice != null && refPrice > 0 && resPrice != null && resPrice > 0) {
        "距推演价 ${fmtSignedPct(((resPrice - refPrice) / refPrice) * 100.0)}"
    } else "上方阻力"
    val supDist = if (refPrice != null && refPrice > 0 && supPrice != null && supPrice > 0) {
        "距推演价 ${fmtSignedPct(((supPrice - refPrice) / refPrice) * 100.0)}"
    } else "下方承接"

    OnlineThreeFiguresBlock(
        k1 = "预测区间",
        v1 = "${fmtSignedPct(lowPct)} ~ ${fmtSignedPct(highPct)}",
        v1Color = Color(0xFFF5F5F7),
        s1 = if (lowPx != null && highPx != null) "≈ ¥${fmtPrice2(lowPx)} – ¥${fmtPrice2(highPx)}" else "本周交易窗口",
        k2 = "压力位",
        v2 = if (resPrice != null) "¥${fmtPrice2(resPrice)}" else "--",
        v2Color = AppColors.bullEditorialTitle,
        s2 = resDist,
        k3 = "支撑位",
        v3 = if (supPrice != null) "¥${fmtPrice2(supPrice)}" else "--",
        v3Color = AppColors.bearEditorialTitle,
        s3 = supDist,
    )

    // 3. V3 `.v3-payoff-ribbon` (`数学期望 E[R]` | `盈亏不对称赔率比` | `支柱压测存活率`)
    val payoff = arb.optJSONObject("payoff_ledger")
    if (isV3 && payoff != null && payoff.optDoubleOrNull("expected_return_pct") != null) {
        val erNum = payoff.optDouble("expected_return_pct", 0.0)
        val prNum = payoff.optDouble("payoff_asymmetry_ratio", 1.0)
        val survObj = stress.optJSONObject("survival") ?: stress.optJSONObject("survival_ledger") ?: JSONObject()
        val survPct = survObj.optDoubleOrNull("weighted_survival_pct") ?: arb.optDoubleOrNull("pillar_survival_pct")
        val human = payoff.optJSONObject("human_interpretations")
        val erNote = human?.optString("er").orEmpty().ifBlank { "三态连续情景概率加权精算" }
        val prNote = human?.optString("asymmetry").orEmpty().ifBlank {
            "上行加权 +${payoff.optString("weighted_upside_pct", "--")}% / 下行 -${payoff.optString("weighted_downside_pct", "--")}%"
        }
        val survNote = survObj.optString("human_interpretation").ifBlank { "满血极限压测核验" }

        OnlineThreeFiguresBlock(
            dashedTop = true,
            k1 = "数学期望 E[R]",
            v1 = fmtSignedPct(erNum),
            v1Color = when {
                erNum > 0.15 -> AppColors.bullEditorialTitle
                erNum < -0.15 -> AppColors.bearEditorialTitle
                else -> Color(0xFFF5F5F7)
            },
            s1 = erNote,
            k2 = "盈亏不对称赔率比",
            v2 = String.format(Locale.US, "%.2fx", prNum),
            v2Color = when {
                prNum >= 1.25 -> AppColors.bullEditorialTitle
                prNum <= 0.80 -> AppColors.bearEditorialTitle
                else -> Color(0xFFF5F5F7)
            },
            s2 = prNote,
            k3 = "支柱压测存活率",
            v3 = if (survPct != null) "${survPct.roundToInt()}%" else "--",
            v3Color = Color(0xFFF5F5F7),
            s3 = survNote,
        )
    }

    if (refPrice != null && refPrice > 0) {
        val asOfShort = fmtTimestampShort(dp.optString("as_of"))
        Text(
            text = "推演价 ¥${fmtPrice2(refPrice)}" + if (asOfShort.isNotBlank()) " · $asOfShort" else "",
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
            ),
            color = Color(0xFF7C7C88),
        )
    }

    // 4. `怎么做` (`position_advice` + live T+1 snapshot)
    val actionSummary = stripDisclaimer(
        pa.optString("action_summary").ifBlank { pa.optString("core_strategy") }
    )
    val posStatus = stripDisclaimer(
        pa.optString("position_status").ifBlank { pa.optString("current_position_assessment") }
    )
    val paScenarios = buildPlaybookScenarioRows(pa)
    val posSnap = pa.optJSONObject("position_snapshot")
    val liveShares = nearStage.position.shares.toInt()
    val snapShares = posSnap?.optDouble("shares", 0.0)?.toInt() ?: liveShares
    val posChip = when {
        liveShares > 0 -> {
            val sellable = nearStage.position.sellableShares.toInt()
            val locked = nearStage.position.t1LockedShares.toInt()
            val lockTail = if (locked > 0) " · T+1锁${locked}股" else ""
            "持仓 ${liveShares} 股 · 可卖 ${sellable} 股$lockTail · 成本 ¥${fmtPrice2(nearStage.position.dilutedCost)}"
        }
        snapShares > 0 -> "持仓 $snapShares 股 · 均价 ¥${fmtPrice2(posSnap?.optDoubleOrNull("avg_cost"))}"
        else -> "当前空仓"
    }

    if (actionSummary.isNotBlank() || posStatus.isNotBlank() || paScenarios.isNotEmpty()) {
        OnlineMagSection(title = "怎么做", subtitle = posChip) {
            if (actionSummary.isNotBlank()) {
                OnlineLeftBorderDirective(text = actionSummary)
            }
            if (posStatus.isNotBlank()) {
                Text(
                    text = posStatus,
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 20.sp),
                    color = Color(0xFFA2A2AE),
                )
            }
            if (paScenarios.isNotEmpty()) {
                OnlineMagRowList(rows = paScenarios)
            }
        }
    }

    // 5. `何时认错` (`invalidation_triggers`)
    val triggerArr = p.optJSONArray("invalidation_triggers")
        ?: activeVerdictObj.optJSONArray("invalidation_triggers")
    val parsedTriggers = remember(triggerArr?.toString()) {
        val out = ArrayList<ParsedMagRow>()
        if (triggerArr != null) {
            for (i in 0 until triggerArr.length()) {
                val raw = triggerArr.optString(i).trim()
                if (raw.isNotEmpty()) {
                    out += parseInvalidationTriggerRow(raw, i)
                }
            }
        }
        out
    }
    if (parsedTriggers.isNotEmpty()) {
        OnlineMagSection(title = "何时认错", subtitle = "证伪条件 · 触发任一即改变判断") {
            OnlineMagRowList(rows = parsedTriggers)
        }
    }
}

// ============================================================================
// Stage 1: 采集 (`gather`) — Bayesian Prior Banner + Filterable Evidence Ledger
// ============================================================================
@Composable
private fun OnlineStageGatherView(
    p: JSONObject,
    isV3: Boolean,
) {
    val dp = p.optJSONObject("data_packet") ?: JSONObject()
    val arb = p.optJSONObject("arbiter") ?: JSONObject()
    val allEv = remember(dp) { jsonObjectList(dp.optJSONArray("evidence_items")) }
    val r1Web = remember(dp) { jsonObjectList(dp.optJSONArray("r1_web_items")) }
    val stockEv = remember(allEv) { allEv.filterNot { classifyEvidenceBucket(it.optString("id")) == "macro" } }
    val macroEv = remember(allEv) { allEv.filter { classifyEvidenceBucket(it.optString("id")) == "macro" } }

    var activeBucket by remember(p.optInt("id")) { mutableStateOf("all") }
    val expandedRowIds = remember(p.optInt("id")) { mutableStateMapOf<String, Boolean>() }

    val bucketCounts = remember(stockEv, macroEv, r1Web) {
        val m = LinkedHashMap<String, Int>()
        m["qt"] = 0; m["chip"] = 0; m["fin"] = 0; m["risk"] = 0; m["news"] = 0
        stockEv.forEach { ev ->
            val b = classifyEvidenceBucket(ev.optString("id"))
            m[b] = (m[b] ?: 0) + 1
        }
        m["web"] = r1Web.size
        m["macro"] = macroEv.size
        m
    }
    val totalCount = allEv.size + r1Web.size
    val okSrc = dp.optInt("ok_source_count", 0)
    val totalSrc = dp.optInt("total_source_count", 0)

    OnlineChapterHeader(
        title = "信息采集",
        countBadge = totalCount.takeIf { it > 0 }?.toString(),
        subtitle = "所有量化行情、财报筹码、公告资讯及前置联网材料原件，支持按维度筛选核查",
        rightStat = if (totalSrc > 0) "数据源 $okSrc / $totalSrc 连通" else null,
    )

    // V3 Python Bayesian Prior Anchor Banner
    val bp = dp.optJSONObject("bayesian_prior") ?: arb.optJSONObject("bayesian_prior")
    if (isV3 && bp != null && bp.length() > 0) {
        val sampleCnt = bp.optString("sample_count").ifBlank { bp.optString("sample_size", "--") }
        val horizon = bp.optString("horizon_days").ifBlank { bp.optString("window_days", "5") }
        val thresh = bp.optString("threshold_pct", "--")
        val pBull = bp.optString("prior_bull_pct").ifBlank { bp.optString("up_pct", "--") }
        val pBase = bp.optString("prior_base_pct").ifBlank { bp.optString("flat_pct", "--") }
        val pBear = bp.optString("prior_bear_pct").ifBlank { bp.optString("down_pct", "--") }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF232327))
                .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "PYTHON 历史基准率锚（0 Token 外部视角先验）",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = AppColors.amberEditorialTitle,
                )
                Text(
                    text = "近 $sampleCnt 个滚动 $horizon 日窗口实证统计 · 波动分界 ±$thresh%",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                    color = Color(0xFF9A9AA6),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PriorRatePill("上行突破", "$pBull%", AppColors.bullEditorialTitle)
                PriorRatePill("基准震荡", "$pBase%", Color(0xFFE6C88A))
                PriorRatePill("下行回撤", "$pBear%", AppColors.bearEditorialTitle)
            }
        }
    }

    // Filter Bar
    val filters = remember(totalCount, bucketCounts) {
        listOf(
            "all" to ("全部材料" to totalCount),
            "qt" to ("行情与技术" to (bucketCounts["qt"] ?: 0)),
            "chip" to ("资金与筹码" to (bucketCounts["chip"] ?: 0)),
            "fin" to ("财务与估值" to (bucketCounts["fin"] ?: 0)),
            "risk" to ("风控与治理" to (bucketCounts["risk"] ?: 0)),
            "news" to ("公告与资讯" to (bucketCounts["news"] ?: 0)),
            "web" to ("前置联网检索" to (bucketCounts["web"] ?: 0)),
            "macro" to ("宏观与市场生态" to (bucketCounts["macro"] ?: 0)),
        ).filter { it.first == "all" || it.second.second > 0 }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        filters.forEach { (bKey, pair) ->
            val sel = activeBucket == bKey
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (sel) Color(0xFFF2F2F7) else Color(0x14FFFFFF))
                    .clickable { activeBucket = bKey }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "${pair.first} ${pair.second}",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.5.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (sel) Color(0xFF18181B) else Color(0xFFC8C8D2),
                )
            }
        }
    }

    val filteredStockEv = remember(stockEv, activeBucket) {
        when (activeBucket) {
            "all" -> stockEv
            "web", "macro" -> emptyList()
            else -> stockEv.filter { classifyEvidenceBucket(it.optString("id")) == activeBucket }
        }
    }

    if (filteredStockEv.isNotEmpty()) {
        OnlinePanelCard(sectionLabel = "个股专属一手证据 (${filteredStockEv.size})") {
            filteredStockEv.forEachIndexed { idx, ev ->
                if (idx > 0) EditorialHairline(Color(0x10FFFFFF))
                val evId = ev.optString("id", "E${idx + 1}")
                val isExp = expandedRowIds[evId] == true
                LedgerEvidenceRow(
                    idCode = evId,
                    category = ev.optString("category", "一手数据"),
                    body = ev.optString("text", ""),
                    expanded = isExp,
                    onToggle = { expandedRowIds[evId] = !isExp },
                )
            }
        }
    }

    if ((activeBucket == "all" || activeBucket == "web") && r1Web.isNotEmpty()) {
        OnlinePanelCard(sectionLabel = "首轮前置联网增量检索 (G1 ~ G${r1Web.size})") {
            r1Web.forEachIndexed { idx, w ->
                if (idx > 0) EditorialHairline(Color(0x10FFFFFF))
                val rowId = "G${idx + 1}"
                val isExp = expandedRowIds[rowId] == true
                val title = w.optString("title").ifBlank { w.optString("url", "外部参考来源") }
                val dt = w.optString("date")
                val site = w.optString("site").ifBlank { w.optString("source") }
                val snip = w.optString("snippet")
                val combined = buildString {
                    append(title)
                    if (dt.isNotBlank()) append(" ($dt)")
                    if (site.isNotBlank()) append(" · $site")
                    if (snip.isNotBlank() && snip != title) append("\n").append(snip)
                }
                LedgerEvidenceRow(
                    idCode = rowId,
                    category = w.optString("kind").ifBlank { "联网检索" },
                    body = combined,
                    expanded = isExp,
                    onToggle = { expandedRowIds[rowId] = !isExp },
                )
            }
        }
    }

    if ((activeBucket == "all" || activeBucket == "macro") && macroEv.isNotEmpty()) {
        OnlinePanelCard(sectionLabel = "市场与宏观环境 (${macroEv.size})") {
            macroEv.forEachIndexed { idx, ev ->
                if (idx > 0) EditorialHairline(Color(0x10FFFFFF))
                val evId = ev.optString("id", "M${idx + 1}")
                val isExp = expandedRowIds[evId] == true
                LedgerEvidenceRow(
                    idCode = evId,
                    category = ev.optString("category", "宏观生态"),
                    body = ev.optString("text", ""),
                    expanded = isExp,
                    onToggle = { expandedRowIds[evId] = !isExp },
                )
            }
        }
    }
}

// ============================================================================
// V3 Stage 2: 全景因果立论 (`thesis`) — Narrative + 2-Column Pillars Grid
// ============================================================================
@Composable
private fun OnlineStageV3ThesisView(
    p: JSONObject,
    onJumpToGather: () -> Unit,
) {
    val thesis = p.optJSONObject("thesis") ?: JSONObject()
    val thDir = thesis.optString("primary_direction", p.optString("expected_direction", "SIDEWAYS")).uppercase(Locale.US)
    val thDirLabel = when (thDir) {
        "UP" -> "看多上行假设"
        "DOWN" -> "看空防守假设"
        else -> "区间震荡假设"
    }
    val priorConf = thesis.opt("prior_confidence")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
    val pillars = remember(thesis) { jsonObjectList(thesis.optJSONArray("pillars")) }
    val citAudit = thesis.optJSONObject("citation_audit")
    val verifiedCnt = citAudit?.optJSONArray("verified_ids")?.length()

    OnlineChapterHeader(
        title = "全景因果立论",
        subtitle = "无预设立场通盘审视 45 源证据与历史基准率锚，提炼 4 根附带可证伪前提的承重支柱",
        rightStat = thDirLabel + if (priorConf != null) " · 初始把握 $priorConf%" else "",
    )

    OnlineNarrativeCard(
        dotTone = if (thDir == "UP") "bull" else if (thDir == "DOWN") "bear" else "judge",
        cardTitle = "立论主叙事与核心假说",
        rightMeta = if (verifiedCnt != null) "一手引证命中 $verifiedCnt 项" else null,
        headline = thesis.optString("core_hypothesis"),
        headlineColor = when (thDir) {
            "UP" -> AppColors.bullEditorialTitle
            "DOWN" -> AppColors.bearEditorialTitle
            else -> Color(0xFFF5F5F7)
        },
        prose = thesis.optString("thesis_narrative"),
    )

    if (pillars.isNotEmpty()) {
        TwoColumnCardGrid(items = pillars) { pl, idx ->
            val pid = pl.optString("id").ifBlank { "P${idx + 1}" }
            val rawW = pl.optDouble("weight", Double.NaN)
            val wPct = if (!rawW.isNaN()) {
                (if (rawW > 0.0 && rawW <= 1.0) rawW * 100.0 else rawW).roundToInt()
            } else null
            val refs = jsonStringList(pl.optJSONArray("evidence_refs"))

            OnlinePillarCard(
                pillarId = pid,
                title = pl.optString("title", "核心承重支柱"),
                rightBadgeText = wPct?.let { "权重 $it%" },
                rightBadgeTone = "neutral",
                footnoteKey = null,
                footnoteVal = null,
                body = pl.optString("causal_chain"),
                premisePrefix = "可证伪前提：",
                premiseBody = pl.optString("falsifiable_premise"),
                refs = refs,
                onClickRef = onJumpToGather,
            )
        }
    }

    val sanityNotes = remember(thesis) {
        val arr = thesis.optJSONArray("raw_data_sanity_check")
        if (arr != null) jsonStringList(arr)
        else thesis.optString("raw_data_sanity_check").trim().takeIf { it.isNotEmpty() }?.let { listOf(it) }.orEmpty()
    }
    if (sanityNotes.isNotEmpty()) {
        OnlineCollapsibleFold(title = "底层数据常识校验与口径排雷", meta = "${sanityNotes.size} 项") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sanityNotes.forEach { note ->
                    FootnoteKeyValueRow(keyLabel = "口径核查", text = note)
                }
            }
        }
    }
}

// ============================================================================
// V3 Stage 3: 满血极限压测 (`stress`) — Survival Hero + Pillar Audits + Tail Risks
// ============================================================================
@Composable
private fun OnlineStageV3StressView(
    p: JSONObject,
    onJumpToGather: () -> Unit,
) {
    val stress = p.optJSONObject("stress_test") ?: JSONObject()
    val thesis = p.optJSONObject("thesis") ?: JSONObject()
    val dp = p.optJSONObject("data_packet") ?: JSONObject()
    val surv = stress.optJSONObject("survival") ?: stress.optJSONObject("survival_ledger") ?: JSONObject()
    val counts = surv.optJSONObject("counts") ?: JSONObject()
    val audits = remember(stress) { jsonObjectList(stress.optJSONArray("pillar_audits")) }
    val tailRisks = remember(stress) { jsonAnyList(stress.optJSONArray("unpriced_tail_risks")) }
    val vWeb = remember(dp) { jsonObjectList(dp.optJSONArray("v_web_items")) }

    val thTitleByPillarId = remember(thesis) {
        val map = HashMap<String, String>()
        jsonObjectList(thesis.optJSONArray("pillars")).forEachIndexed { i, pl ->
            val pid = pl.optString("id", "P${i + 1}").uppercase(Locale.US)
            map[pid] = pl.optString("title")
        }
        map
    }

    val stressModel = stress.optString("stress_model").ifBlank { stress.optString("stress_provider_name") }
    OnlineChapterHeader(
        title = "满血极限压测",
        subtitle = "无上限深度推理 + 按需实时联网搜证，对主假设做方向对称的反向破坏性压力测试",
        rightStat = stressModel.takeIf { it.isNotBlank() }?.let { "压测引擎：$it" },
    )

    // `.v3-survival-hero`
    val survPct = surv.optDoubleOrNull("weighted_survival_pct")
    val cSurv = counts.optInt("SURVIVED", surv.optInt("survived_count", 0))
    val cWeak = counts.optInt("WEAKENED", surv.optInt("weakened_count", 0))
    val cFals = counts.optInt("FALSIFIED", surv.optInt("falsified_count", 0))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF232327))
            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "支柱加权压测存活率",
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                color = Color(0xFF9A9AA6),
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = if (survPct != null) "${survPct.roundToInt()}%" else "--",
                    style = PicoTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0xFFF5F5F7),
                )
                val interp = surv.optString("human_interpretation")
                if (interp.isNotBlank()) {
                    Text(
                        text = interp,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                        color = Color(0xFFA2A2AE),
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StressStampBadge("✓ 压测通过 $cSurv", "survived")
            StressStampBadge("⚠ 承压预警 $cWeak", "weakened")
            StressStampBadge("✗ 压测未过 $cFals", "falsified")
        }
    }

    if (stress.optString("stress_headline").isNotBlank() || stress.optString("stress_narrative").isNotBlank()) {
        OnlineNarrativeCard(
            dotTone = "bear",
            cardTitle = "压力测试总评与反事实推演",
            rightMeta = if (vWeb.isNotEmpty()) "联网增量搜证 ${vWeb.size} 条" else null,
            headline = stress.optString("stress_headline"),
            headlineColor = Color(0xFFF5F5F7),
            prose = stress.optString("stress_narrative"),
        )
    }

    if (audits.isNotEmpty()) {
        TwoColumnCardGrid(items = audits) { au, idx ->
            val pid = au.optString("pillar_id").ifBlank { "P${idx + 1}" }.uppercase(Locale.US)
            val verdictUpper = au.optString("verdict", "SURVIVED").uppercase(Locale.US)
            val (stampTxt, stampTone) = when (verdictUpper) {
                "FALSIFIED" -> "✗ 压测未过" to "falsified"
                "WEAKENED" -> "⚠ 承压预警" to "weakened"
                else -> "✓ 压测通过" to "survived"
            }
            val pTitle = au.optString("target_claim")
                .ifBlank { au.optString("pillar_title") }
                .ifBlank { thTitleByPillarId[pid].orEmpty() }
                .ifBlank { "立论支柱核查" }
            val attackDim = au.optString("audit_dimension").ifBlank { au.optString("attack_angle") }
            val refs = jsonStringList(au.optJSONArray("counter_evidence_refs") ?: au.optJSONArray("evidence_refs"))

            OnlinePillarCard(
                pillarId = pid,
                title = pTitle,
                rightBadgeText = stampTxt,
                rightBadgeTone = stampTone,
                footnoteKey = if (attackDim.isNotBlank()) "施压切口" else null,
                footnoteVal = attackDim.takeIf { it.isNotBlank() },
                body = au.optString("stress_finding"),
                premisePrefix = "对主逻辑冲击：",
                premiseBody = au.optString("impact_on_thesis"),
                refs = refs,
                onClickRef = onJumpToGather,
            )
        }
    }

    if (tailRisks.isNotEmpty()) {
        val rows = tailRisks.mapIndexed { idx, tr ->
            when (tr) {
                is JSONObject -> ParsedMagRow(
                    mainLabel = tr.optString("title").ifBlank { tr.optString("risk", "暗礁 0${idx + 1}") },
                    subLabel = "尾部风险",
                    body = tr.optString("impact_prose")
                        .ifBlank { tr.optString("mechanism") }
                        .ifBlank { tr.optString("detail") }
                        .ifBlank { tr.optString("impact") },
                    tone = "down",
                    refs = jsonStringList(tr.optJSONArray("evidence_refs")),
                )
                else -> ParsedMagRow(
                    mainLabel = "暗礁 0${idx + 1}",
                    subLabel = "尾部风险",
                    body = tr.toString(),
                    tone = "down",
                )
            }
        }
        OnlineMagSection(title = "立论遗漏的未定价暗礁", subtitle = "立论支柱之外潜在的流动性、制度或日历催化冲击") {
            OnlineMagRowList(rows = rows)
        }
    }

    if (vWeb.isNotEmpty()) {
        OnlinePanelCard(sectionLabel = "压测阶段实时联网搜证台账 (V1 ~ V${vWeb.size})") {
            vWeb.forEachIndexed { idx, w ->
                if (idx > 0) EditorialHairline(Color(0x10FFFFFF))
                val title = w.optString("title").ifBlank { w.optString("url", "压测核查来源") }
                val snip = w.optString("snippet")
                LedgerEvidenceRow(
                    idCode = "V${idx + 1}",
                    category = w.optString("kind").ifBlank { "压测核查" },
                    body = if (snip.isNotBlank() && snip != title) "$title\n$snip" else title,
                    expanded = true,
                    onToggle = {},
                )
            }
        }
    }
}

// ============================================================================
// V3 Stage 4: 贝叶斯三态终裁 (`arbiter`) — Regime Bar + 3 Scenario Cards + Watch Calendar
// ============================================================================
@Composable
private fun OnlineStageV3ArbiterView(
    p: JSONObject,
    onJumpToGather: () -> Unit,
) {
    val arb = p.optJSONObject("arbiter") ?: JSONObject()
    val payoff = arb.optJSONObject("payoff_ledger") ?: JSONObject()
    val scenarios = remember(arb, payoff) {
        val s1 = jsonObjectList(payoff.optJSONArray("scenarios"))
        if (s1.isNotEmpty()) s1 else jsonObjectList(arb.optJSONArray("scenarios"))
    }
    val human = payoff.optJSONObject("human_interpretations") ?: JSONObject()
    val rationaleClaims = remember(arb) { extractVerdictClaimsList(arb) }
    val watchDates = remember(arb) { jsonStringList(arb.optJSONArray("key_watch_dates")) }

    val erVal = payoff.optDoubleOrNull("expected_return_pct")
    val asymVal = payoff.optDoubleOrNull("payoff_asymmetry_ratio")
    OnlineChapterHeader(
        title = "贝叶斯三态终裁",
        subtitle = "以历史基准率为锚，按支柱压测存活率完成贝叶斯概率位移与连续无断层赔率树精算",
        rightStat = if (erVal != null) {
            "期望 E[R] ${fmtSignedPct(erVal)}" + (asymVal?.let { String.format(Locale.US, " · 赔率比 %.2fx", it) } ?: "")
        } else null,
    )

    if (arb.optString("arbiter_narrative").isNotBlank() ||
        arb.optString("bayesian_shift_reason").isNotBlank() ||
        arb.optString("prior_version_audit").isNotBlank()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF232327))
                .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(AppColors.amberEditorialTitle))
                Text(
                    text = "终裁概率位移与裁决综述",
                    style = PicoTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                    color = Color(0xFFF2F2F7),
                )
            }
            val narr = arb.optString("arbiter_narrative")
            if (narr.isNotBlank()) {
                FormattedProseText(text = narr)
            }
            val shift = arb.optString("bayesian_shift_reason")
            if (shift.isNotBlank()) {
                FootnoteKeyValueRow(keyLabel = "先验位移", text = shift)
            }
            val priorAudit = arb.optString("prior_version_audit")
            if (priorAudit.isNotBlank()) {
                FootnoteKeyValueRow(keyLabel = "版本修正", text = priorAudit)
            }
        }
    }

    if (scenarios.isNotEmpty()) {
        val byReg = scenarios.associateBy { it.optString("regime").uppercase(Locale.US) }
        val specs = listOf(
            Triple("BULL_BREAKOUT", "上行突破分支", "up"),
            Triple("BASE_REGIME", "基准运行分支", "neutral"),
            Triple("BEAR_BREAKDOWN", "下行破位分支", "down"),
        )

        // 3-segment proportional probability bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x18FFFFFF)),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            specs.forEach { (rKey, _, tone) ->
                val sc = byReg[rKey]
                val w = max(2f, (sc?.optDouble("probability_pct", 0.0) ?: 0.0).toFloat())
                val segColor = when (tone) {
                    "up" -> Color(0xFFD64545)
                    "down" -> Color(0xFF28A86B)
                    else -> Color(0xFFD8A648)
                }
                Box(
                    modifier = Modifier
                        .weight(w)
                        .fillMaxHeight()
                        .background(segColor)
                )
            }
        }

        // 3-Column Scenario Cards
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            specs.forEach { (rKey, fallbackName, tone) ->
                val sc = byReg[rKey]
                if (sc != null) {
                    val accent = when (tone) {
                        "up" -> AppColors.bullEditorialTitle
                        "down" -> AppColors.bearEditorialTitle
                        else -> AppColors.amberEditorialTitle
                    }
                    val prob = sc.opt("probability_pct")?.toString()?.takeIf { it != "null" } ?: "--"
                    val lo = sc.optDoubleOrNull("low_pct")
                    val hi = sc.optDoubleOrNull("high_pct")
                    val bandArr = sc.optJSONArray("price_band")
                    val pxBand = if (bandArr != null && bandArr.length() == 2) {
                        "（¥${fmtPrice2(bandArr.optDoubleOrNull(0))} ~ ¥${fmtPrice2(bandArr.optDoubleOrNull(1))}）"
                    } else ""
                    val delta = sc.optDoubleOrNull("prior_delta_pct")

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF232327))
                            .border(1.dp, accent.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = sc.optString("label").ifBlank { fallbackName },
                                style = PicoTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                                color = Color(0xFFF2F2F7),
                            )
                            Text(
                                text = "$prob%",
                                style = PicoTheme.typography.titleMedium.copy(
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = accent,
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "区间 ${fmtSignedPct(lo)} ~ ${fmtSignedPct(hi)} $pxBand",
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = Color(0xFFD8D8E2),
                            )
                            if (delta != null) {
                                Text(
                                    text = String.format(Locale.US, "较历史先验 %+.1f%%", delta),
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                                    color = Color(0xFF8C8C98),
                                )
                            }
                        }

                        val trig = sc.optString("trigger_condition")
                        if (trig.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x14FFFFFF))
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "盘口触发：$trig",
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, lineHeight = 17.sp),
                                    color = Color(0xFFD4D4DE),
                                )
                            }
                        }

                        val prose = sc.optString("scenario_prose")
                        if (prose.isNotBlank()) {
                            Text(
                                text = prose,
                                style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
                                color = Color(0xFFB8B8C4),
                            )
                        }
                    }
                }
            }
        }
    }

    val erNote = human.optString("er")
    val asymNote = human.optString("asymmetry")
    val bayNote = human.optString("bayesian")
    if (erNote.isNotBlank() || asymNote.isNotBlank() || bayNote.isNotBlank()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x10FFFFFF))
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (erNote.isNotBlank()) FootnoteKeyValueRow("期望解读", erNote)
            if (asymNote.isNotBlank()) FootnoteKeyValueRow("赔率解读", asymNote)
            if (bayNote.isNotBlank()) FootnoteKeyValueRow("先验校准", bayNote)
        }
    }

    if (rationaleClaims.isNotEmpty()) {
        OnlinePanelCard(sectionLabel = "分项终裁依据 (${rationaleClaims.size})") {
            OnlineClaimRowsList(claims = rationaleClaims, tone = "judge", onClickRef = onJumpToGather)
        }
    }

    if (watchDates.isNotEmpty()) {
        val watchRows = watchDates.mapIndexed { idx, w -> parseWatchDateRow(w, idx) }
        OnlineMagSection(title = "本周关键盯盘日历", subtitle = "按交易日拆解的盘中量价与事件核验节点") {
            OnlineMagRowList(rows = watchRows)
        }
    }
}

// ============================================================================
// Legacy MAD-v2 Stages (`r1_thesis`, `judge_r1`, `r2_rebuttal`, `judge_r2`)
// ============================================================================
@Composable
private fun OnlineStageV2ThesisView(
    p: JSONObject,
    onJumpToGather: () -> Unit,
) {
    OnlineChapterHeader(
        title = "多空立论",
        subtitle = "多空双方基于同一份一手证据卷宗独立构建核心逻辑，点击文内证据标号可回溯采集原件",
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        V2SideArgumentColumn(
            modifier = Modifier.weight(1f),
            tone = "bull",
            title = "多方立论",
            data = p.optJSONObject("bull_r1"),
            isRound2 = false,
            onClickRef = onJumpToGather,
        )
        V2SideArgumentColumn(
            modifier = Modifier.weight(1f),
            tone = "bear",
            title = "空方风控",
            data = p.optJSONObject("bear_r1"),
            isRound2 = false,
            onClickRef = onJumpToGather,
        )
    }
}

@Composable
private fun OnlineStageV2JudgeR1View(p: JSONObject) {
    val j1 = p.optJSONObject("judge_r1") ?: JSONObject()
    val disputes = remember(j1) { jsonObjectList(j1.optJSONArray("key_disputes")) }
    val fcData = j1.optJSONObject("dispute_fact_check")
        ?: p.optJSONObject("data_packet")?.optJSONObject("dispute_fact_check")
        ?: JSONObject()
    val fcByTopic = remember(fcData) {
        jsonObjectList(fcData.optJSONArray("dispute_verifications"))
            .associateBy { it.optString("topic").trim() }
    }
    val qBull = remember(j1) { jsonStringList(j1.optJSONArray("questions_for_bull")) }
    val qBear = remember(j1) { jsonStringList(j1.optJSONArray("questions_for_bear")) }

    OnlineChapterHeader(
        title = "裁判一审",
        subtitle = "审计首轮多空证据真实性，针对核心分歧发起联网追证，并向双方下达二轮必答题",
        rightStat = if (disputes.isNotEmpty()) "提炼 ${disputes.size} 项核心分歧" else null,
    )

    val obs = j1.optString("preliminary_observation")
    if (obs.isNotBlank() || fcData.optString("overall_verification").isNotBlank()) {
        OnlineNarrativeCard(
            dotTone = "judge",
            cardTitle = "一审庭审综述与引证审计",
            rightMeta = null,
            headline = "",
            headlineColor = Color.White,
            prose = obs.ifBlank { fcData.optString("overall_verification") },
        )
    }

    if (disputes.isNotEmpty()) {
        OnlinePanelCard(sectionLabel = "核心争议焦点逐项核验 (${disputes.size})") {
            disputes.forEachIndexed { idx, d ->
                if (idx > 0) EditorialHairline(Color(0x14FFFFFF))
                val topic = d.optString("topic", "核心争议 ${idx + 1}")
                val fcItem = fcByTopic[topic.trim()]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = String.format(Locale.US, "%02d", idx + 1),
                            style = PicoTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = AppColors.amberEditorialTitle,
                        )
                        Text(
                            text = topic,
                            style = PicoTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                            color = Color(0xFFF2F2F7),
                        )
                    }
                    d.optString("bull_claim").takeIf { it.isNotBlank() }?.let {
                        FootnoteKeyValueRow("多方主张", it, keyColor = AppColors.bullEditorialTitle)
                    }
                    d.optString("bear_claim").takeIf { it.isNotBlank() }?.let {
                        FootnoteKeyValueRow("空方主张", it, keyColor = AppColors.bearEditorialTitle)
                    }
                    fcItem?.optString("verified_facts")?.takeIf { it.isNotBlank() }?.let {
                        FootnoteKeyValueRow("裁判核实", it, keyColor = AppColors.amberEditorialTitle)
                    }
                    d.optString("why_it_matters").takeIf { it.isNotBlank() }?.let {
                        FootnoteKeyValueRow("胜负权重", it)
                    }
                }
            }
        }
    }

    if (qBull.isNotEmpty() || qBear.isNotEmpty()) {
        OnlineCollapsibleFold(title = "二轮必答题", meta = "${qBull.size + qBear.size} 问", initiallyOpen = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("质证多方 (${qBull.size})", style = PicoTheme.typography.labelMedium, color = AppColors.bullEditorialTitle)
                    qBull.forEachIndexed { i, q ->
                        Text("${i + 1}. $q", style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp), color = Color(0xFFD4D4DE))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("质证空方 (${qBear.size})", style = PicoTheme.typography.labelMedium, color = AppColors.bearEditorialTitle)
                    qBear.forEachIndexed { i, q ->
                        Text("${i + 1}. $q", style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp), color = Color(0xFFD4D4DE))
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineStageV2RebuttalView(
    p: JSONObject,
    onJumpToGather: () -> Unit,
) {
    OnlineChapterHeader(
        title = "多空辩论",
        subtitle = "双方结合一审追证新事实正面反驳对方漏洞，并逐条回答裁判质证",
    )
    val bullR2 = p.optJSONObject("bull_r2")
    val bearR2 = p.optJSONObject("bear_r2")
    val hasR2 = (bullR2 != null && bullR2.length() > 0) || (bearR2 != null && bearR2.length() > 0)
    if (!hasR2) {
        Text("本场为单轮直裁记录（无第 2 轮交叉反驳数据）。", style = PicoTheme.typography.bodyMedium, color = Color(0xFF8E8E98))
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        V2SideArgumentColumn(
            modifier = Modifier.weight(1f),
            tone = "bull",
            title = "多方反击",
            data = bullR2,
            isRound2 = true,
            onClickRef = onJumpToGather,
        )
        V2SideArgumentColumn(
            modifier = Modifier.weight(1f),
            tone = "bear",
            title = "空方反击",
            data = bearR2,
            isRound2 = true,
            onClickRef = onJumpToGather,
        )
    }
}

@Composable
private fun OnlineStageV2JudgeR2View(p: JSONObject) {
    val j2 = p.optJSONObject("judge_r2") ?: JSONObject()
    val bullScore = j2.optDoubleOrNull("bull_score_r2")
    val bearScore = j2.optDoubleOrNull("bear_score_r2")
    val winUpper = j2.optString("winning_side").uppercase(Locale.US)
    val (winLabel, winColor) = when {
        winUpper == "BULL" || (winUpper.isEmpty() && bullScore != null && bearScore != null && bullScore > bearScore + 2) ->
            "采信多方逻辑" to AppColors.bullEditorialTitle
        winUpper == "BEAR" || (winUpper.isEmpty() && bullScore != null && bearScore != null && bearScore > bullScore + 2) ->
            "采信空方风控" to AppColors.bearEditorialTitle
        else -> "多空均衡采信" to Color(0xFFF5F5F7)
    }
    val claims = remember(j2) { extractVerdictClaimsList(j2) }
    val watchDates = remember(j2) { jsonStringList(j2.optJSONArray("key_watch_dates")) }

    OnlineChapterHeader(
        title = "裁判终审",
        subtitle = "二轮交锋后的证据采信权重、分项推理过程与本周关键验证窗口",
    )

    if (bullScore != null || bearScore != null) {
        OnlineThreeFiguresBlock(
            k1 = "庭审采信倾向",
            v1 = winLabel,
            v1Color = winColor,
            s1 = j2.optString("prior_version_audit").ifBlank { "双轮盲测综合裁定" },
            k2 = "多方二轮得分",
            v2 = bullScore?.let { "${it.roundToInt()} / 100" } ?: "--",
            v2Color = AppColors.bullEditorialTitle,
            s2 = "立论与反驳证据权重",
            k3 = "空方二轮得分",
            v3 = bearScore?.let { "${it.roundToInt()} / 100" } ?: "--",
            v3Color = AppColors.bearEditorialTitle,
            s3 = "风险排查与质证权重",
        )
    }

    if (claims.isNotEmpty()) {
        OnlinePanelCard(sectionLabel = "分项裁定与采信论据 (${claims.size})") {
            OnlineClaimRowsList(claims = claims, tone = "judge", onClickRef = {})
        }
    }

    if (watchDates.isNotEmpty()) {
        val watchRows = watchDates.mapIndexed { idx, w -> parseWatchDateRow(w, idx) }
        OnlineMagSection(title = "本周关键盯盘日历", subtitle = "按交易日拆解的盘中量价与事件核验节点") {
            OnlineMagRowList(rows = watchRows)
        }
    }
}

// ============================================================================
// Macro Stage: 周中快检 (`checks_<verId>`)
// ============================================================================
@Composable
private fun OnlineStageMidweekChecksView(
    p: JSONObject,
    group: CheckGroupSpec,
    onTriggerRevise: () -> Unit,
) {
    val checksDesc = remember(group) {
        group.checksAsc.mapIndexed { i, c -> (i + 1) to c }.reversed()
    }
    val anchorVer = group.anchorVer
    val refSup = anchorVer.optDoubleOrNull("support_price") ?: p.optDoubleOrNull("support_price")
    val refRes = anchorVer.optDoubleOrNull("resistance_price") ?: p.optDoubleOrNull("resistance_price")

    checksDesc.forEachIndexed { idx, (seq, c) ->
        if (idx > 0) {
            EditorialHairline(Color(0x1EFFFFFF))
        }
        val sev = c.optString("severity", "NORMAL").uppercase(Locale.US)
        val sevText = when (sev) {
            "BLACK_SWAN" -> "重大异动"
            "WARNING" -> "偏离预警"
            else -> "走势正常"
        }
        val sevColor = when (sev) {
            "BLACK_SWAN" -> AppColors.bullEditorialTitle
            "WARNING" -> AppColors.amberEditorialTitle
            else -> Color(0xFF82E3AF)
        }
        val checkTime = fmtTimestampShort(c.optString("check_time"))
        val regime = when (c.optString("active_regime").uppercase(Locale.US)) {
            "BULL_BREAKOUT" -> "上行突破分支"
            "BASE_REGIME" -> "基准运行分支"
            "BEAR_BREAKDOWN" -> "下行破位分支"
            else -> c.optString("active_regime")
        }
        val recRev = c.optBoolean("recommend_revision")

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(sevColor))
                Text(
                    text = if (group.checksAsc.size > 1) "第 $seq 次快检" else "周中快检",
                    style = PicoTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = Color(0xFFD6D6DE),
                )
                if (checkTime.isNotBlank()) {
                    Text("· $checkTime", style = PicoTheme.typography.bodyTiny.copy(fontFamily = FontFamily.Monospace), color = Color(0xFF9A9AA6))
                }
                if (regime.isNotBlank()) {
                    Text("· 当前落位：$regime", style = PicoTheme.typography.bodyTiny, color = Color(0xFFB6B6C2))
                }
                Text(
                    text = if (recRev) "· 建议更新推演" else "· 维持原预案",
                    style = PicoTheme.typography.bodyTiny,
                    color = if (recRev) AppColors.amberEditorialTitle else Color(0xFF8E8E98),
                )
            }

            Text(
                text = sevText,
                style = PicoTheme.typography.headlineMedium.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold),
                color = sevColor,
            )

            FormattedProseText(text = c.optString("summary", "周中盘中巡检已完成"))

            val curPx = c.optDoubleOrNull("current_price")
            val pctSince = c.optDoubleOrNull("pct_since_pred")
            OnlineThreeFiguresBlock(
                k1 = "快检现价",
                v1 = if (curPx != null) "¥${fmtPrice2(curPx)}" else "--",
                v1Color = Color(0xFFF5F5F7),
                s1 = "对照 v${anchorVer.optInt("version", 1)} 推演",
                k2 = "较推演涨跌",
                v2 = fmtSignedPct(pctSince),
                v2Color = AppColors.signedColor(pctSince),
                s2 = "盘中实时偏离",
                k3 = "支撑 / 压力",
                v3 = "¥${fmtPrice2(refSup)} / ¥${fmtPrice2(refRes)}",
                v3Color = Color(0xFFF5F5F7),
                s3 = "防守与突破走廊",
            )

            // V3 Pillar Health Strip
            val phList = jsonObjectList(c.optJSONArray("pillar_health"))
            if (phList.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    phList.forEach { ph ->
                        val st = ph.optString("status", "INTACT").uppercase(Locale.US)
                        val (stTxt, stCol) = when (st) {
                            "BROKEN" -> "击穿" to AppColors.bullEditorialTitle
                            "CHALLENGED" -> "承压" to AppColors.amberEditorialTitle
                            else -> "完好" to AppColors.bearEditorialTitle
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF232327))
                                .border(1.dp, stCol.copy(alpha = 0.38f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${ph.optString("pillar_id")} · $stTxt",
                                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                color = stCol,
                            )
                            val note = ph.optString("note")
                            if (note.isNotBlank()) {
                                Text(
                                    text = note,
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                                    color = Color(0xFFB6B6C2),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Action Guide
            val ag = c.optJSONObject("action_guide")
            if (ag != null && ag.optString("label").isNotBlank()) {
                OnlineMagSection(title = "盘中怎么做", subtitle = ag.optString("matched_playbook")) {
                    OnlineLeftBorderDirective(text = ag.optString("label"))
                    val agDetail = ag.optString("detail")
                    if (agDetail.isNotBlank()) {
                        FormattedProseText(text = agDetail)
                    }
                    if (recRev) {
                        Box(modifier = Modifier.padding(top = 6.dp)) {
                            ReportTopActionBtn(label = "立即更新本周推演（生成新版）", emphasized = true, onClick = onTriggerRevise)
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// Terminal Macro Stage: 周末复盘 (`review`) — Multi-version Switch + Brier Calibration
// ============================================================================
@Composable
private fun OnlineStageWeekendReviewView(
    p: JSONObject,
    versionsAsc: List<JSONObject>,
    isV3: Boolean,
    busyLabel: String?,
    onTriggerWeekendReview: () -> Unit,
) {
    val rev = p.optJSONObject("weekly_review")
    if (rev == null || rev.length() == 0) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF8E8E98)))
                Text("周末复盘 · 待执行", style = PicoTheme.typography.labelMedium, color = Color(0xFFB0B0BC))
            }
            Text(
                text = if (!busyLabel.isNullOrBlank()) "正在执行复盘..." else "待收盘复盘",
                style = PicoTheme.typography.headlineMedium.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold),
                color = Color(0xFFE4E4EC),
            )
            Text(
                text = "本周尚未生成终局复盘。周五 15:00 收盘后可执行复盘，系统将自动补抓周内公告与对标指数 K 线，核验 ATR 自适应命中率、超额 Alpha 与盘中止损路径，并提炼结构性反思纪律。",
                style = PicoTheme.typography.bodyMediumMultiline.copy(fontSize = 14.5.sp, lineHeight = 23.sp),
                color = Color(0xFFB8B8C4),
            )
            if (p.optInt("id", 0) > 0) {
                Box(modifier = Modifier.padding(top = 6.dp)) {
                    ReportTopActionBtn(
                        label = if (!busyLabel.isNullOrBlank()) "周末复盘中..." else "立即执行周末复盘",
                        emphasized = true,
                        onClick = onTriggerWeekendReview,
                    )
                }
            }
        }
        return
    }

    val an = rev.optJSONObject("analytics") ?: JSONObject()
    val popCal = an.optJSONObject("popperian_calibration")
    val pathAudit = an.optJSONObject("path_audit")
    val isRevV3 = isV3 || an.optString("architecture_ver") == "stresstest_v3" || popCal != null
    val actPct = rev.optDoubleOrNull("actual_pct")
    val alphaPct = rev.optDoubleOrNull("alpha_pct") ?: an.optDoubleOrNull("alpha_pct")
    val benchPct = rev.optDoubleOrNull("benchmark_pct") ?: an.optDoubleOrNull("benchmark_pct")
    val benchName = an.optString("benchmark_name").ifBlank { "基准指数" }

    val perVerList = remember(an, versionsAsc) {
        val rawArr = jsonObjectList(an.optJSONArray("per_version_eval"))
        if (rawArr.isNotEmpty()) rawArr else versionsAsc
    }
    val hasMultiVer = perVerList.size > 1
    var revMode by remember(rev.optInt("id")) { mutableStateOf(if (hasMultiVer) "compare" else "1") }

    val dirHit = rev.optInt("direction_hit", -1) == 1
    val rngHit = rev.optInt("range_hit", -1) == 1
    val whipsaw = pathAudit?.optBoolean("stop_whipsaw_risk") == true
    val headline = when {
        whipsaw && dirHit -> "方向命中 · 中途破位洗盘"
        dirHit && rngHit -> "方向与区间命中"
        dirHit && !rngHit -> "方向命中 · 区间越界"
        !dirHit && rngHit -> "区间命中"
        else -> "推演偏差"
    }
    val headlineCol = if (dirHit && rngHit && !whipsaw) Color(0xFF82E3AF) else AppColors.amberEditorialTitle

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(headlineCol))
            Text(
                text = "周末复盘 · ${fmtTimestampShort(rev.optString("created_at"))}",
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                color = Color(0xFFB0B0BC),
            )
        }

        if (hasMultiVer) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val modes = listOf("compare" to "对比") + perVerList.mapIndexed { idx, v ->
                    val vn = v.optInt("version", idx + 1).toString()
                    vn to "v$vn"
                }
                modes.forEach { (mKey, mLbl) ->
                    val sel = revMode == mKey
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (sel) Color(0xFFF2F2F7) else Color(0x14FFFFFF))
                            .clickable { revMode = mKey }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = mLbl,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = if (sel) Color(0xFF18181B) else Color(0xFFC6C6D0),
                        )
                    }
                }
            }
        }
    }

    Text(
        text = headline,
        style = PicoTheme.typography.headlineMedium.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold),
        color = headlineCol,
    )

    val bullSc = rev.optDoubleOrNull("bull_score")?.roundToInt()?.toString() ?: "--"
    val bearSc = rev.optDoubleOrNull("bear_score")?.roundToInt()?.toString() ?: "--"
    val judgeSc = rev.optDoubleOrNull("judge_score")?.roundToInt()?.toString() ?: "--"

    OnlineThreeFiguresBlock(
        k1 = "实盘周涨跌",
        v1 = fmtSignedPct(actPct),
        v1Color = AppColors.signedColor(actPct),
        s1 = if (alphaPct != null && benchPct != null) "超额 Alpha ${fmtSignedPct(alphaPct)}（$benchName ${fmtSignedPct(benchPct)}）" else "自然周真实收盘涨跌",
        k2 = "实盘高低区间",
        v2 = "¥${fmtPrice2(rev.optDoubleOrNull("actual_low"))} ~ ¥${fmtPrice2(rev.optDoubleOrNull("actual_high"))}",
        v2Color = Color(0xFFF5F5F7),
        s2 = "预期 ${fmtSignedPct(p.optDoubleOrNull("expected_low_pct"))} ~ ${fmtSignedPct(p.optDoubleOrNull("expected_high_pct"))}",
        k3 = if (isRevV3) "立论 / 压测 / 终裁评分" else "多 / 空 / 裁判评分",
        v3 = "$bullSc / $bearSc / $judgeSc",
        v3Color = Color(0xFFF5F5F7),
        s3 = "客观校准打分",
    )

    if (popCal != null && popCal.optDoubleOrNull("brier_score") != null) {
        OnlineThreeFiguresBlock(
            dashedTop = true,
            k1 = "实盘兑现分支",
            v1 = popCal.optString("realized_regime_label").ifBlank { popCal.optString("realized_regime", "--") },
            v1Color = Color(0xFFF5F5F7),
            s1 = popCal.optString("calibration_label").ifBlank { "三态分支落位" },
            k2 = "兑现分支事前赋权",
            v2 = "${popCal.optString("realized_branch_prob_pct", "--")}%",
            v2Color = Color(0xFFF5F5F7),
            s2 = popCal.optDoubleOrNull("expected_return_pct")?.let { "事前期望 E[R] ${fmtSignedPct(it)}" } ?: "三态后验概率核验",
            k3 = "三态 Brier 校准分",
            v3 = String.format(Locale.US, "%.3f", popCal.optDouble("brier_score", 0.0)),
            v3Color = Color(0xFF82E3AF),
            s3 = "0 为完美校准 · 越低代表概率分布越准",
        )
    }

    if (hasMultiVer && revMode == "compare") {
        OnlineMagSection(title = "版本轨迹实盘对照", subtitle = an.optJSONObject("revision_outcome")?.optString("label").orEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                perVerList.forEachIndexed { idx, it ->
                    val vn = it.optInt("version", idx + 1)
                    val vr = it.optString("lights_rating", "--")
                    val wPct = it.optDoubleOrNull("window_actual_pct") ?: actPct
                    val dH = it.optBoolean("direction_hit")
                    val rH = it.optBoolean("range_hit")
                    val hitStr = when {
                        dH && rH -> "方向与区间命中"
                        dH -> "方向命中 · 区间越界"
                        rH -> "区间命中"
                        else -> "未命中"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF232327))
                            .clickable { revMode = vn.toString() }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("v$vn", style = PicoTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold), color = Color(0xFFF2F2F7))
                            Text(vr, style = PicoTheme.typography.labelMedium, color = AppColors.toneEditorialHeadline(AppColors.ratingTone(vr)))
                            Text(
                                text = "预期 ${fmtSignedPct(it.optDoubleOrNull("expected_low_pct"))} ~ ${fmtSignedPct(it.optDoubleOrNull("expected_high_pct"))} · 窗口实盘 ${fmtSignedPct(wPct)}",
                                style = PicoTheme.typography.bodyTiny.copy(fontFamily = FontFamily.Monospace),
                                color = Color(0xFFA6A6B2),
                            )
                        }
                        Text(
                            text = hitStr,
                            style = PicoTheme.typography.bodyTiny.copy(fontWeight = FontWeight.Bold),
                            color = if (dH || rH) Color(0xFF82E3AF) else Color(0xFF9A9AA6),
                        )
                    }
                }
            }
        }
    }

    if (pathAudit != null && pathAudit.optString("label").isNotBlank()) {
        OnlineMagSection(title = "路径与预案核验", subtitle = "") {
            OnlineLeftBorderDirective(text = pathAudit.optString("label"), isWarn = whipsaw)
            val pSum = pathAudit.optString("summary")
            if (pSum.isNotBlank()) {
                Text(pSum, style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 20.sp), color = Color(0xFFB0B0BC))
            }
        }
    }

    val md = rev.optString("review_markdown")
    if (md.isNotBlank()) {
        OnlineMagSection(title = "实盘归因复盘", subtitle = p.optString("week_label")) {
            FormattedMarkdownBlocks(markdown = md)
        }
    }

    val stressAudits = jsonObjectList(an.optJSONArray("stress_audit"))
    if (stressAudits.isNotEmpty()) {
        val rows = stressAudits.map { sa ->
            val oc = sa.optString("outcome").uppercase(Locale.US)
            ParsedMagRow(
                mainLabel = sa.optString("outcome_label").ifBlank { oc },
                subLabel = "${sa.optString("pillar_id")} · ${sa.optString("stress_verdict")}",
                body = sa.optString("note", "--"),
                tone = if (oc == "TRUE_SURVIVAL" || oc == "TRUE_KILL") "up" else "warn",
            )
        }
        OnlineMagSection(title = "压测精准度复盘", subtitle = "真金火炼 / 精准排雷 / 过度防卫 / 漏检暗礁") {
            OnlineMagRowList(rows = rows)
        }
    }

    val lessons = jsonAnyList(rev.optJSONArray("lessons"))
    if (lessons.isNotEmpty()) {
        val rows = lessons.mapNotNull { ls ->
            when (ls) {
                is JSONObject -> {
                    val txt = ls.optString("lesson").ifBlank { ls.optString("text") }.trim()
                    if (txt.isEmpty()) null else ParsedMagRow(
                        mainLabel = ls.optString("category", "风控核查"),
                        subLabel = "${if (ls.optString("scope").equals("GLOBAL", true)) "全局" else "本股"} · ${ls.optString("regime_tag", "通用")}",
                        body = txt,
                        tone = "neutral",
                    )
                }
                else -> ls.toString().trim().takeIf { it.isNotEmpty() }?.let {
                    ParsedMagRow("风控核查", "本股 · 通用", it, "neutral")
                }
            }
        }
        if (rows.isNotEmpty()) {
            OnlineMagSection(title = "新增盲区核查清单", subtitle = "注入裁判防漏查核对 · 不污染首轮事实池") {
                OnlineMagRowList(rows = rows)
            }
        }
    }
}

// ============================================================================
// Standalone Stage: 运行日志 (`__logs__`)
// ============================================================================
@Composable
private fun OnlineStageRunLogsView(
    runLogs: JSONArray,
    onBackToReport: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OnlineChapterHeader(
            title = "运行日志",
            countBadge = runLogs.length().toString(),
            subtitle = "记录本次多智能体推演各阶段耗时与接口进度",
        )
        ReportTopActionBtn(label = "← 返回报告", onClick = onBackToReport)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF232327))
            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (i in 0 until runLogs.length()) {
            val lg = runLogs.optJSONObject(i) ?: continue
            val isErr = lg.optString("step") == "error"
            val ts = lg.optString("ts").replace("T", " ").takeLast(8)
            val pct = lg.optInt("pct", -1)
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = ts.ifBlank { "--:--:--" },
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace),
                    color = Color(0xFF888894),
                )
                if (pct >= 0) {
                    Text(
                        text = String.format(Locale.US, "%3d%%", pct),
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                        color = if (isErr) AppColors.bullEditorialTitle else AppColors.accentBlue,
                    )
                }
                Text(
                    text = lg.optString("message").ifBlank { lg.optString("label") },
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
                    color = if (isErr) AppColors.bullEditorialTitle else Color(0xFFDDDDE6),
                )
            }
        }
    }
}

// ============================================================================
// Shared Editorial Building Blocks (1:1 visual match with online `styles.css`)
// ============================================================================
@Composable
private fun ReportTopActionBtn(
    label: String,
    emphasized: Boolean = false,
    active: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    val bg = when {
        danger && active -> Color(0x55E5484D)
        danger -> Color(0x22E5484D)
        emphasized -> Color(0xFFF2F2F7)
        active -> Color(0x2AFFFFFF)
        else -> Color(0x14FFFFFF)
    }
    val fg = when {
        danger -> Color(0xFFFF9E9C)
        emphasized -> Color(0xFF18181B)
        else -> Color(0xFFEAEAF0)
    }
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(shape)
            .background(bg)
            .border(
                width = 0.8.dp,
                color = if (danger) Color(0x66E5484D) else Color(0x24FFFFFF),
                shape = shape,
            )
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.5.sp,
                fontWeight = if (emphasized || active) FontWeight.Bold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun MacroConnectorLine() {
    Box(
        modifier = Modifier
            .width(18.dp)
            .height(1.dp)
            .background(Color(0x26FFFFFF))
    )
}

@Composable
private fun MacroTimelineNode(
    title: String,
    subDate: String,
    dotColor: Color,
    hollowDot: Boolean = false,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Column(
        modifier = Modifier
            .clip(shape)
            .background(if (active) Color(0x1EFFFFFF) else Color.Transparent)
            .then(
                if (active) Modifier.border(0.8.dp, Color(0x36FFFFFF), shape) else Modifier
            )
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .then(
                        if (hollowDot) Modifier.border(1.3.dp, dotColor, CircleShape)
                        else Modifier.background(dotColor)
                    )
            )
            Text(
                text = title,
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (active) Color(0xFFF5F5F7) else Color(0xFFA6A6B2),
                maxLines = 1,
            )
        }
        Text(
            text = subDate,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
            ),
            color = if (active) Color(0xFFC8C8D4) else Color(0xFF72727E),
            maxLines = 1,
            modifier = Modifier.padding(start = 13.dp),
        )
    }
}

@Composable
private fun StageStepperButton(
    arrow: String,
    meta: String,
    title: String,
    isNext: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFFFFF))
            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(12.dp))
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!isNext) {
            Text(arrow, style = PicoTheme.typography.bodyMedium, color = Color(0xFFA8A8B4))
        }
        Text(meta, style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp), color = Color(0xFF8E8E9A))
        Text(
            text = title,
            style = PicoTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
            color = Color(0xFFF2F2F7),
        )
        if (isNext) {
            Text(arrow, style = PicoTheme.typography.bodyMedium, color = Color(0xFFA8A8B4))
        }
    }
}

@Composable
private fun OnlineThreeFiguresBlock(
    dashedTop: Boolean = false,
    k1: String,
    v1: String,
    v1Color: Color,
    s1: String,
    k2: String,
    v2: String,
    v2Color: Color,
    s2: String,
    k3: String,
    v3: String,
    v3Color: Color,
    s3: String,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!dashedTop) {
            EditorialHairline(Color(0x18FFFFFF))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 13.dp),
            verticalAlignment = Alignment.Top,
        ) {
            OnlineFigureCell(k = k1, v = v1, vColor = v1Color, s = s1, modifier = Modifier.weight(1f))
            Box(modifier = Modifier.width(1.dp).height(46.dp).background(Color(0x18FFFFFF)))
            OnlineFigureCell(k = k2, v = v2, vColor = v2Color, s = s2, modifier = Modifier.weight(1f).padding(start = 18.dp))
            Box(modifier = Modifier.width(1.dp).height(46.dp).background(Color(0x18FFFFFF)))
            OnlineFigureCell(k = k3, v = v3, vColor = v3Color, s = s3, modifier = Modifier.weight(1f).padding(start = 18.dp))
        }
        EditorialHairline(Color(0x18FFFFFF))
    }
}

@Composable
private fun OnlineFigureCell(
    k: String,
    v: String,
    vColor: Color,
    s: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = k,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
            color = Color(0xFF8C8C98),
            maxLines = 1,
        )
        Text(
            text = v,
            style = PicoTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            ),
            color = vColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (s.isNotBlank()) {
            Text(
                text = s,
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                color = Color(0xFF848490),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun OnlineMagSection(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = title,
                style = PicoTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                color = Color(0xFFF5F5F7),
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                    color = Color(0xFF8A8A96),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        content()
    }
}

@Composable
private fun OnlineLeftBorderDirective(
    text: String,
    isWarn: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .background(if (isWarn) AppColors.amberEditorialTitle else Color(0xFFF2F2F7))
        )
        Text(
            text = text,
            style = PicoTheme.typography.bodyMediumMultiline.copy(
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 22.sp,
            ),
            color = Color(0xFFF2F2F7),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun OnlineMagRowList(rows: List<ParsedMagRow>) {
    Column(modifier = Modifier.fillMaxWidth()) {
        rows.forEach { row ->
            EditorialHairline(Color(0x14FFFFFF))
            val labelCol = when (row.tone) {
                "up" -> AppColors.bullEditorialTitle
                "down" -> AppColors.bearEditorialTitle
                "warn" -> AppColors.amberEditorialTitle
                else -> Color(0xFFE2E2EA)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.width(142.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = row.mainLabel,
                        style = PicoTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                        color = labelCol,
                        maxLines = 2,
                    )
                    if (row.subLabel.isNotBlank()) {
                        Text(
                            text = row.subLabel,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                            color = Color(0xFF82828E),
                            maxLines = 1,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FormattedProseText(text = row.body, fontSizeSp = 13.5f, lineHeightSp = 21f, color = Color(0xFFDCDCE6))
                    if (row.refs.isNotEmpty()) {
                        EvidenceRefPillsRow(refs = row.refs, onClickRef = {})
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineChapterHeader(
    title: String,
    countBadge: String? = null,
    subtitle: String = "",
    rightStat: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = PicoTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
                    color = Color(0xFFF5F5F7),
                )
                if (!countBadge.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x18FFFFFF))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = countBadge,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                            color = Color(0xFFC2C2CE),
                        )
                    }
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                    color = Color(0xFF8C8C98),
                )
            }
        }
        if (!rightStat.isNullOrBlank()) {
            Text(
                text = rightStat,
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace),
                color = Color(0xFFA8A8B4),
            )
        }
    }
}

@Composable
private fun OnlineNarrativeCard(
    dotTone: String,
    cardTitle: String,
    rightMeta: String?,
    headline: String,
    headlineColor: Color,
    prose: String,
) {
    val dotCol = when (dotTone) {
        "bull" -> AppColors.bullEditorialTitle
        "bear" -> AppColors.bearEditorialTitle
        else -> AppColors.amberEditorialTitle
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF232327))
            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(16.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotCol))
                Text(
                    text = cardTitle,
                    style = PicoTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    color = Color(0xFFD8D8E2),
                )
            }
            if (!rightMeta.isNullOrBlank()) {
                Text(
                    text = rightMeta,
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                    color = Color(0xFF9494A0),
                )
            }
        }
        if (headline.isNotBlank()) {
            Text(
                text = headline,
                style = PicoTheme.typography.titleMedium.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp),
                color = headlineColor,
            )
        }
        if (prose.isNotBlank()) {
            FormattedProseText(text = prose)
        }
    }
}

@Composable
private fun <T> TwoColumnCardGrid(
    items: List<T>,
    cardContent: @Composable (item: T, index: Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        var i = 0
        while (i < items.size) {
            val leftIdx = i
            val rightIdx = i + 1
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    cardContent(items[leftIdx], leftIdx)
                }
                if (rightIdx < items.size) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        cardContent(items[rightIdx], rightIdx)
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
            i += 2
        }
    }
}

@Composable
private fun OnlinePillarCard(
    pillarId: String,
    title: String,
    rightBadgeText: String?,
    rightBadgeTone: String,
    footnoteKey: String?,
    footnoteVal: String?,
    body: String,
    premisePrefix: String,
    premiseBody: String,
    refs: List<String>,
    onClickRef: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF232327))
            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(14.dp))
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x1FFFFFFF))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = pillarId,
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = Color(0xFFF2F2F7),
                    )
                }
                Text(
                    text = title,
                    style = PicoTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    color = Color(0xFFF2F2F7),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!rightBadgeText.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                StressStampBadge(text = rightBadgeText, cls = rightBadgeTone)
            }
        }

        if (!footnoteKey.isNullOrBlank() && !footnoteVal.isNullOrBlank()) {
            FootnoteKeyValueRow(keyLabel = footnoteKey, text = footnoteVal)
        }

        if (body.isNotBlank()) {
            Text(
                text = body,
                style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 20.sp),
                color = Color(0xFFD6D6E0),
            )
        }

        if (premiseBody.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x16F5C77E))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(AppColors.amberEditorialTitle))
                Text(
                    text = "$premisePrefix$premiseBody",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = Color(0xFFECD8B0),
                )
            }
        }

        if (refs.isNotEmpty()) {
            EvidenceRefPillsRow(refs = refs, onClickRef = onClickRef)
        }
    }
}

@Composable
private fun StressStampBadge(text: String, cls: String) {
    val (bg, fg, bd) = when (cls) {
        "survived" -> Triple(Color(0x2034C759), Color(0xFF82E3AF), Color(0x4534C759))
        "weakened" -> Triple(Color(0x22F5A623), Color(0xFFF6D38B), Color(0x48F5A623))
        "falsified" -> Triple(Color(0x24FF453A), Color(0xFFFF9E9C), Color(0x4DFF453A))
        else -> Triple(Color(0x18FFFFFF), Color(0xFFC8C8D4), Color(0x2EFFFFFF))
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(0.8.dp, bd, RoundedCornerShape(999.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun PriorRatePill(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0x14FFFFFF))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp), color = Color(0xFFA0A0AC))
        Text(
            value,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
            color = valueColor,
        )
    }
}

@Composable
private fun OnlinePanelCard(
    sectionLabel: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF232327))
            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = sectionLabel,
            style = PicoTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
            color = Color(0xFFA2A2AE),
            modifier = Modifier.padding(bottom = 4.dp),
        )
        content()
    }
}

@Composable
private fun LedgerEvidenceRow(
    idCode: String,
    category: String,
    body: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = idCode,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
            ),
            color = AppColors.accentBlue,
            modifier = Modifier.width(68.dp),
            maxLines = 1,
        )
        Text(
            text = category,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
            color = Color(0xFF9494A0),
            modifier = Modifier.width(108.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = body,
            style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
            color = Color(0xFFDDDDE6),
            modifier = Modifier.weight(1f),
            maxLines = if (expanded) 40 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OnlineClaimRowsList(
    claims: List<ParsedClaimItem>,
    tone: String,
    onClickRef: () -> Unit,
) {
    val numColor = when (tone) {
        "bull" -> AppColors.bullEditorialTitle
        "bear" -> AppColors.bearEditorialTitle
        else -> AppColors.amberEditorialTitle
    }
    claims.forEachIndexed { idx, c ->
        if (idx > 0) EditorialHairline(Color(0x12FFFFFF))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = String.format(Locale.US, "%02d", idx + 1),
                style = PicoTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                color = numColor,
                modifier = Modifier.padding(top = 2.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (c.kindTag.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0x1AFFFFFF))
                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        ) {
                            Text(c.kindTag, style = PicoTheme.typography.bodyTiny.copy(fontSize = 10.5.sp), color = numColor)
                        }
                    }
                    Text(
                        text = c.claim,
                        style = PicoTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        color = Color(0xFFF2F2F7),
                    )
                }
                if (c.evidence.isNotBlank()) {
                    Text(
                        text = c.evidence,
                        style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 20.sp),
                        color = Color(0xFFD4D4DE),
                    )
                }
                if (c.refs.isNotEmpty()) {
                    EvidenceRefPillsRow(refs = c.refs, onClickRef = onClickRef)
                }
            }
        }
    }
}

@Composable
private fun V2SideArgumentColumn(
    modifier: Modifier,
    tone: String,
    title: String,
    data: JSONObject?,
    isRound2: Boolean,
    onClickRef: () -> Unit,
) {
    val dotCol = if (tone == "bull") AppColors.bullEditorialTitle else AppColors.bearEditorialTitle
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF232327))
            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotCol))
                Text(title, style = PicoTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold), color = Color(0xFFF2F2F7))
            }
            val meta = if (isRound2) {
                data?.opt("updated_confidence")?.toString()?.takeIf { it != "null" }?.let { "修正置信度 $it%" }
            } else {
                data?.opt("stance_strength")?.toString()?.takeIf { it != "null" }?.let { "立场强度 $it / 10" }
            }
            if (!meta.isNullOrBlank()) {
                Text(meta, style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace), color = Color(0xFF9494A0))
            }
        }

        if (data == null || data.length() == 0) {
            Text("暂无数据", style = PicoTheme.typography.bodySmall, color = Color(0xFF888894))
            return
        }

        val banner = if (isRound2) data.optString("closing_statement") else data.optString("core_thesis")
        if (banner.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(dotCol.copy(alpha = 0.12f))
                    .padding(11.dp),
            ) {
                Text(banner, style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.5.sp), color = Color(0xFFECECF2))
            }
        }

        val claims = if (isRound2) {
            val out = ArrayList<ParsedClaimItem>()
            jsonObjectList(data.optJSONArray("rebuttals")).forEach { r ->
                out += ParsedClaimItem(
                    claim = r.optString("target_opponent_point", "反驳对方论点"),
                    evidence = r.optString("counter_argument"),
                    refs = jsonStringList(r.optJSONArray("evidence_refs")),
                    kindTag = "反驳",
                )
            }
            jsonObjectList(data.optJSONArray("answers_to_judge")).forEach { a ->
                out += ParsedClaimItem(
                    claim = a.optString("question", "回应裁判质证"),
                    evidence = a.optString("answer"),
                    refs = emptyList(),
                    kindTag = "答质证",
                )
            }
            out
        } else {
            jsonObjectList(data.optJSONArray("points")).map { pt ->
                ParsedClaimItem(
                    claim = pt.optString("title", "核心论点"),
                    evidence = pt.optString("reasoning"),
                    refs = jsonStringList(pt.optJSONArray("evidence_refs")),
                    conf = pt.opt("confidence")?.toString()?.toIntOrNull(),
                )
            }
        }

        if (claims.isNotEmpty()) {
            OnlineClaimRowsList(claims = claims, tone = tone, onClickRef = onClickRef)
        }
    }
}

@Composable
private fun EvidenceRefPillsRow(
    refs: List<String>,
    onClickRef: () -> Unit,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        refs.distinct().take(7).forEach { r ->
            val clean = r.trim().removePrefix("[").removeSuffix("]")
            if (clean.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x1664D2FF))
                        .border(0.8.dp, Color(0x3664D2FF), RoundedCornerShape(6.dp))
                        .clickable(onClick = onClickRef)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = clean,
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = Color(0xFF9ADFFF),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun FootnoteKeyValueRow(
    keyLabel: String,
    text: String,
    keyColor: Color = Color(0xFFA0A0AC),
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = keyLabel,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
            color = keyColor,
            modifier = Modifier.width(64.dp),
        )
        Text(
            text = text,
            style = PicoTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
            color = Color(0xFFD6D6E0),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun OnlineCollapsibleFold(
    title: String,
    meta: String,
    initiallyOpen: Boolean = false,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF232327))
            .border(1.dp, AppColors.borderSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = !open },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = PicoTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold), color = Color(0xFFE6E6EE))
            Text(
                text = "$meta ${if (open) "▴" else "▾"}",
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                color = Color(0xFF9494A0),
            )
        }
        if (open) {
            content()
        }
    }
}

@Composable
private fun ReportDataWarnBanner(failedSources: List<String>) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x1EF5A623))
            .border(0.8.dp, Color(0x45F5A623), RoundedCornerShape(10.dp))
            .padding(horizontal = 13.dp, vertical = 8.dp),
    ) {
        Text(
            text = "本次推演采集时有 ${failedSources.size} 项基础数据接口暂不可用（${failedSources.joinToString("、")}），相关维度未计入推演。",
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, lineHeight = 17.sp),
            color = Color(0xFFF6D38B),
        )
    }
}

@Composable
private fun FormattedProseText(
    text: String,
    fontSizeSp: Float = 14f,
    lineHeightSp: Float = 22f,
    color: Color = Color(0xFFDDDDE6),
) {
    val paragraphs = remember(text) {
        text.replace("**", "")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        paragraphs.forEach { para ->
            Text(
                text = para,
                style = PicoTheme.typography.bodyMediumMultiline.copy(
                    fontSize = fontSizeSp.sp,
                    lineHeight = lineHeightSp.sp,
                ),
                color = color,
            )
        }
    }
}

@Composable
private fun FormattedMarkdownBlocks(markdown: String) {
    val lines = remember(markdown) {
        markdown.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        lines.forEach { raw ->
            when {
                raw.startsWith("### ") || raw.startsWith("## ") || raw.startsWith("# ") -> {
                    val h = raw.trimStart('#', ' ').replace("**", "")
                    Text(
                        text = h,
                        style = PicoTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                        color = Color(0xFFF2F2F7),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                raw.startsWith("- ") || raw.startsWith("* ") -> {
                    val item = raw.drop(2).replace("**", "")
                    Text(
                        text = "• $item",
                        style = PicoTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 21.sp),
                        color = Color(0xFFDCDCE6),
                    )
                }
                else -> {
                    Text(
                        text = raw.replace("**", ""),
                        style = PicoTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 21.sp),
                        color = Color(0xFFDCDCE6),
                    )
                }
            }
        }
    }
}

// ============================================================================
// Pure Parsing & Formatting Utilities (mirroring `src/app/static/app.js`)
// ============================================================================
private fun JSONObject.optDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val d = optDouble(key, Double.NaN)
    return if (d.isNaN() || d.isInfinite()) null else d
}

private fun JSONArray.optDoubleOrNull(index: Int): Double? {
    if (index < 0 || index >= length() || isNull(index)) return null
    val d = optDouble(index, Double.NaN)
    return if (d.isNaN() || d.isInfinite()) null else d
}

private fun jsonObjectList(arr: JSONArray?): List<JSONObject> {
    if (arr == null || arr.length() == 0) return emptyList()
    val out = ArrayList<JSONObject>(arr.length())
    for (i in 0 until arr.length()) {
        arr.optJSONObject(i)?.let { out.add(it) }
    }
    return out
}

private fun jsonStringList(arr: JSONArray?): List<String> {
    if (arr == null || arr.length() == 0) return emptyList()
    val out = ArrayList<String>(arr.length())
    for (i in 0 until arr.length()) {
        val s = arr.optString(i).trim()
        if (s.isNotEmpty() && s != "null") out.add(s)
    }
    return out
}

private fun jsonAnyList(arr: JSONArray?): List<Any> {
    if (arr == null || arr.length() == 0) return emptyList()
    val out = ArrayList<Any>(arr.length())
    for (i in 0 until arr.length()) {
        arr.opt(i)?.takeIf { it != JSONObject.NULL }?.let { out.add(it) }
    }
    return out
}

private fun normTs(raw: String?): String = raw.orEmpty().trim().replace(" ", "T")

private fun fmtMdShort(raw: String?): String {
    val s = raw.orEmpty()
    val m = Regex("""\d{4}-(\d{2})-(\d{2})""").find(s)
    return if (m != null) "${m.groupValues[1]}/${m.groupValues[2]}" else ""
}

private fun fmtTimestampShort(raw: String?): String {
    val s = raw.orEmpty().trim().replace("T", " ")
    return if (s.length >= 16) s.substring(5, 16) else s
}

private fun extractShortWeekTag(weekLabel: String): String {
    val m = Regex("""20(\d{2}-W\d{2})""").find(weekLabel)
    return if (m != null) m.groupValues[1] else weekLabel.take(10)
}

private fun extractParenSubtitle(weekLabel: String): String {
    val m = Regex("""[（(]([^）)]+)[）)]""").find(weekLabel)
    return m?.groupValues?.getOrNull(1)?.trim().orEmpty()
}

private fun fmtSignedPct(v: Double?): String =
    if (v == null) "--" else String.format(Locale.US, "%+.2f%%", v)

private fun fmtPrice2(v: Double?): String =
    if (v == null) "--" else String.format(Locale.US, "%.2f", v)

private fun macroDotColorForTone(tone: String, active: Boolean, isCurrentVer: Boolean): Color {
    val base = when (tone) {
        "bull" -> Color(0xFFFF6B65)
        "bear" -> Color(0xFF3ED58C)
        else -> Color(0xFFF5C77E)
    }
    return if (active || isCurrentVer) base else base.copy(alpha = 0.65f)
}

private fun stripDisclaimer(raw: String): String =
    raw.replace(Regex("""（?注：以上[^）\n]*仅供参考[^）\n]*）?"""), "")
        .replace(Regex("""本报告不构成投资建议[。！.]?"""), "")
        .trim()

private fun classifyEvidenceBucket(evId: String): String {
    val s = evId.trim().uppercase(Locale.US)
    return when {
        s.startsWith("Q") || s.startsWith("T") -> "qt"
        s.startsWith("C") -> "chip"
        s.startsWith("F") -> "fin"
        s.startsWith("R") -> "risk"
        s.startsWith("A") || s.startsWith("N") -> "news"
        s.startsWith("G") || s.startsWith("V") -> "web"
        s.startsWith("M") || s.startsWith("W") -> "macro"
        else -> "other"
    }
}

private val SOURCE_CN_LABELS = mapOf(
    "tencent_quote" to "实时行情",
    "tencent_kline" to "K线行情",
    "em_stock_info" to "个股概况",
    "em_fund_flow" to "个股资金流",
    "market_breadth" to "两市涨跌广度",
    "shortline_emotion" to "短线涨停情绪",
    "board_fund_flow" to "行业板块资金流",
    "concept_fund_flow" to "概念题材资金流",
    "style_indices" to "大小盘风格",
    "em_balance_sheet" to "资产负债表",
    "em_financials" to "财报指标",
    "em_announcements" to "公司公告",
    "em_stock_news" to "个股资讯",
    "cls_telegraph" to "财联社电报",
)

private fun extractFailedSourceNames(statusObj: JSONObject?): List<String> {
    if (statusObj == null) return emptyList()
    val out = ArrayList<String>()
    val iter = statusObj.keys()
    while (iter.hasNext()) {
        val k = iter.next()
        if (statusObj.optString(k) == "failed") {
            out += SOURCE_CN_LABELS[k] ?: k
        }
    }
    return out
}

private fun buildPlaybookScenarioRows(pa: JSONObject): List<ParsedMagRow> {
    val v3Defs = listOf(
        Triple("区间震荡", "基准应对" to "neutral", pa.optString("if_sideways")),
        Triple("突破压力", "右侧转强" to "up", pa.optString("if_breakout_resistance")),
        Triple("跌破支撑", "破位防守" to "down", pa.optString("if_break_support")),
        Triple("风控底线", "刚性纪律" to "warn", pa.optString("risk_control_line")),
    )
    val rows = ArrayList<ParsedMagRow>()
    for ((lbl, meta, raw) in v3Defs) {
        val txt = stripDisclaimer(raw)
        if (txt.isNotBlank()) {
            rows += ParsedMagRow(mainLabel = lbl, subLabel = meta.first, body = txt, tone = meta.second)
        }
    }
    if (rows.isNotEmpty()) return rows

    val legacyDefs = listOf(
        Triple("上攻应对", "右侧转强" to "up", pa.optString("upside_plan").ifBlank { pa.optString("breakout_plan") }),
        Triple("回撤防守", "破位纪律" to "down", pa.optString("downside_plan").ifBlank { pa.optString("breakdown_defense") }),
        Triple("区间震荡", "基准应对" to "neutral", pa.optString("range_bound_plan").ifBlank { pa.optString("sideways_plan") }),
    )
    for ((lbl, meta, raw) in legacyDefs) {
        val txt = stripDisclaimer(raw)
        if (txt.isNotBlank()) {
            rows += ParsedMagRow(mainLabel = lbl, subLabel = meta.first, body = txt, tone = meta.second)
        }
    }
    return rows
}

private fun findSemanticColon(text: String): Int {
    for (i in text.indices) {
        val ch = text[i]
        if (ch == '：') return i
        if (ch == ':') {
            val prevDigit = i > 0 && text[i - 1].isDigit()
            val nextDigit = i + 1 < text.length && text[i + 1].isDigit()
            if (!(prevDigit && nextDigit)) return i
        }
    }
    return -1
}

private fun parseInvalidationTriggerRow(rawTrigger: String, idx: Int): ParsedMagRow {
    val text = stripDisclaimer(rawTrigger)
    val colonIdx = findSemanticColon(text)
    var badge = ""
    var body = text
    if (colonIdx in 2..24 && colonIdx < text.length - 4) {
        badge = text.substring(0, colonIdx).trim()
        body = text.substring(colonIdx + 1).trim()
    }
    val probe = badge.ifBlank { body.take(18) }
    val tone = when {
        Regex("""(向上|转强|突破|站稳|上移|上攻)""").containsMatchIn(probe) -> "up"
        Regex("""(向下|转弱|破位|跌破|击穿|止损)""").containsMatchIn(probe) -> "down"
        else -> "neutral"
    }
    var mainLabel = badge.ifBlank {
        when (tone) {
            "up" -> "向上变盘"
            "down" -> "向下破位"
            else -> String.format(Locale.US, "条件 %02d", idx + 1)
        }
    }
    var subLabel = ""
    val pm = Regex("""^([^（(]+)[（(]([^）)]+)[）)]$""").find(mainLabel)
    if (pm != null) {
        mainLabel = pm.groupValues[1].trim()
        subLabel = pm.groupValues[2].trim()
    }
    if (subLabel.isBlank()) {
        subLabel = when (tone) {
            "up" -> "转强边界"
            "down" -> "防守边界"
            else -> "关键变量"
        }
    } else if (subLabel.length <= 2) {
        subLabel = "${subLabel}边界"
    }
    return ParsedMagRow(mainLabel = mainLabel, subLabel = subLabel, body = body, tone = tone)
}

private fun parseWatchDateRow(rawWatch: String, idx: Int): ParsedMagRow {
    val text = stripDisclaimer(rawWatch)
    val colonIdx = findSemanticColon(text)
    if (colonIdx in 2..46 && colonIdx < text.length - 4) {
        var head = text.substring(0, colonIdx).trim().replace(Regex("""20\d{2}-"""), "")
        var sub = "观察窗口"
        val pm = Regex("""^([^（(]+)[（(]([^）)]+)[）)]$""").find(head)
        if (pm != null) {
            head = pm.groupValues[1].trim()
            sub = pm.groupValues[2].trim()
        }
        return ParsedMagRow(mainLabel = head, subLabel = sub, body = text.substring(colonIdx + 1).trim(), tone = "neutral")
    }
    return ParsedMagRow(
        mainLabel = String.format(Locale.US, "节点 %02d", idx + 1),
        subLabel = "观察窗口",
        body = text,
        tone = "neutral",
    )
}

private fun extractVerdictClaimsList(verdictObj: JSONObject): List<ParsedClaimItem> {
    val vp = jsonObjectList(verdictObj.optJSONArray("verdict_points"))
    if (vp.isNotEmpty()) {
        return vp.mapNotNull { pt ->
            val title = stripDisclaimer(pt.optString("title"))
            val reasoning = stripDisclaimer(pt.optString("reasoning"))
            if (title.isBlank() && reasoning.isBlank()) null
            else ParsedClaimItem(
                claim = title.ifBlank { "核心裁定" },
                evidence = reasoning,
                refs = jsonStringList(pt.optJSONArray("evidence_refs")),
            )
        }
    }
    val kd = jsonObjectList(verdictObj.optJSONArray("key_drivers"))
    if (kd.isNotEmpty()) {
        return kd.mapNotNull { pt ->
            val title = pt.optString("point").ifBlank { pt.optString("title") }
            val detail = pt.optString("detail").ifBlank { pt.optString("reasoning") }
            if (title.isBlank() && detail.isBlank()) null
            else ParsedClaimItem(claim = title.ifBlank { "核心论据" }, evidence = detail, refs = emptyList())
        }
    }
    val rationale = stripDisclaimer(verdictObj.optString("detailed_rationale"))
    if (rationale.isBlank()) return emptyList()
    return rationale.split("\n")
        .map { it.trim().removePrefix("- ").removePrefix("* ") }
        .filter { it.length >= 6 }
        .take(6)
        .map { line ->
            val cIdx = findSemanticColon(line)
            if (cIdx in 2..28) {
                ParsedClaimItem(
                    claim = line.substring(0, cIdx).trim(),
                    evidence = line.substring(cIdx + 1).trim(),
                    refs = emptyList(),
                )
            } else {
                ParsedClaimItem(claim = line.take(26), evidence = line, refs = emptyList())
            }
        }
}

private fun synthesizeFallbackDetailFromCards(nearStage: NearStageState): JSONObject {
    val out = JSONObject()
    out.put("id", nearStage.selectedPredictionId ?: 0)
    out.put("symbol", nearStage.symbol)
    out.put("stock_name", nearStage.stockName)
    out.put("week_label", nearStage.weekLabel)
    out.put("version", nearStage.version)
    out.put("lights_rating", nearStage.lightsRating)
    for (card in nearStage.cards) {
        val dj = card.detailJson()
        val iter = dj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            if (!out.has(k)) out.put(k, dj.opt(k))
        }
    }
    return out
}
