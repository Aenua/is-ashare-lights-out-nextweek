package com.aenua.lightsout.xr.ui.stage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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

private data class EvLookupEntry(
    val id: String,
    val category: String,
    val shortCategory: String,
    val text: String,
    val targetNode: String,
)

private data class DisputeKeyRow(
    val keyLabel: String,
    val keyTone: String = "neutral", // "bull" | "bear" | "judge" | "neutral"
    val body: String,
)

private data class ParsedClaimItem(
    val claim: String,
    val evidence: String = "",
    val disputeRows: List<DisputeKeyRow> = emptyList(),
    val refs: List<String> = emptyList(),
    val kindTag: String = "",
    val conf: Int? = null,
    val rightMeta: String = "",
    val rightMetaTone: String = "", // "" | "ok" | "warn" | "err"
)

private data class ParsedMagRow(
    val mainLabel: String,
    val subLabel: String,
    val body: String,
    val tone: String, // "up" | "down" | "neutral" | "warn" | "ok" | "err"
    val footnoteKey: String = "",
    val footnoteVal: String = "",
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

// Exact Web Editorial Palette (`src/app/static/styles.css` lines 7415-9543)
private val EdUpValue = Color(0xFFFF8F8D)
private val EdDownValue = Color(0xFF6FDCA4)
private val EdBullTitle = Color(0xFFFF9E9C)
private val EdBearTitle = Color(0xFF82E3AF)
private val EdJudgeTitle = Color(0xFFF6D38B)
private val EdBullRule = Color(0xFFE55E5C)
private val EdBearRule = Color(0xFF36BE74)
private val EdJudgeRule = Color(0xFFE5AD4C)
private val EdBullNum = Color(0xFFE8807E)
private val EdBearNum = Color(0xFF5FCF95)
private val EdJudgeNum = Color(0xFFE5B866)
private val EdHairlineSubtle = Color(0x12FFFFFF) // rgba(255, 255, 255, 0.07)
private val EdHairlineMedium = Color(0x16FFFFFF) // rgba(255, 255, 255, 0.085)
private val EdHairlineStrong = Color(0x1FFFFFFF) // rgba(255, 255, 255, 0.12)

/**
 * 1:1 Spatial Port of Live Web/Desktop `#prediction-report-view`
 * (`renderPredictionReportPage` in `src/app/static/app.js` & `Report Editorial System v2` + `Navigation v5` in `styles.css`):
 * - Pure open-canvas `#1C1C1E` editorial magazine layout (ZERO heavy `#232327` nested boxes; sections divided by typography & hairlines)
 * - Top `.report-page-bar`: circular `‹` back button, `股票名 26-W52`, `代码 · 窗口 · vX · YYYY-MM-DD HH:mm`, circular glass SVG action buttons (`快检 / 更新推演 / 周末复盘 / 日志 / 删除`), and ergonomic `✕ 关闭` capsule
 * - Ultra-minimalist `Navigation v5`:
 *   * L1 `.ed-macro-rail`: plain dot + label + date (`推演`, `快检`, `复盘`) with 26dp spacing, no lines, no pill boxes
 *   * L2 `.ed-subnode-row`: plain text stage rail (`采集   立论   压测   终裁   结论`)
 * - Pixel-aligned 3-column vertical-hairline `.ed-front-figures` grids, open `.ed-prior-strip`, numbered `.ed-hairline-claims` with `收起全部 / 展开全部`, `.ed-mag-section` rows, and quiet bottom stage stepper.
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
                .background(Color(0xFA1C1C1E))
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

    val evLookup = remember(p, isV3) { buildEvidenceLookupMap(p, isV3) }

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
        null -> if (rev != null && rev.length() > 0) "review" else "verdict"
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

    val jumpToRefTarget: (String) -> Unit = { refCode ->
        val target = evLookup[refCode]?.targetNode
            ?: if (isV3 && (refCode.startsWith("V", ignoreCase = true) || refCode.startsWith("压测新证"))) "stress" else "gather"
        activeNode = target
    }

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
    val rawWeekStr = p.optString("iso_week").ifBlank { p.optString("week_label").ifBlank { nearStage.weekLabel } }
    val rawWeekLabel = p.optString("week_label").ifBlank { nearStage.weekLabel }
    val shortWeekTag = extractShortWeekTag(rawWeekStr)
    val weekWindowSub = extractParenSubtitle(rawWeekLabel)
    val verNum = p.optInt("version", nearStage.version)
    val createdFull = fmtTimestampFull16(p.optString("created_at"))
    val metaSub = listOfNotNull(
        symbol.takeIf { it.isNotBlank() },
        weekWindowSub.takeIf { it.isNotBlank() },
        "v$verNum",
        createdFull.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(pageShape)
            .background(Color(0xFA1C1C1E))
            .border(1.dp, AppColors.borderStrong, pageShape)
            .padding(horizontal = 32.dp, vertical = 20.dp),
    ) {
        // 1. Top `.report-page-bar` (Exact Web title bar + `.circle-icon-btn` vector actions + reliable close)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                ReportCircleIconBtn(
                    kind = ReportActionIconKind.BACK,
                    instantDown = true,
                    a11yLabel = "返回",
                    onClick = onClose,
                )

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (shortWeekTag.isNotBlank()) "$stockName $shortWeekTag" else stockName,
                        style = PicoTheme.typography.titleMedium.copy(
                            fontSize = 18.5.sp,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!busyLabel.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x2960A5FA))
                            .border(1.dp, Color(0x5993C5FD), RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF60A5FA)),
                        )
                        Text(
                            text = busyLabel,
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color(0xFFDBEAFE),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (predId > 0) {
                    ReportCircleIconBtn(
                        kind = ReportActionIconKind.MIDWEEK_CHECK,
                        a11yLabel = "周中快检",
                        onClick = onRunMidweekCheck,
                    )
                    ReportCircleIconBtn(
                        kind = ReportActionIconKind.REVISE_DEBATE,
                        a11yLabel = "更新推演",
                        onClick = onRunMidweekRevise,
                    )
                    ReportCircleIconBtn(
                        kind = ReportActionIconKind.WEEKEND_REVIEW,
                        a11yLabel = "周末复盘",
                        onClick = onRunWeekendReview,
                    )
                }
                if (runLogsArr.length() > 0) {
                    val isLogsActive = activeNode == "__logs__"
                    ReportCircleIconBtn(
                        kind = ReportActionIconKind.RUN_LOGS,
                        activeLogHighlight = isLogsActive,
                        a11yLabel = if (isLogsActive) "返回报告" else "运行日志",
                        onClick = {
                            confirmDeleteArmed = false
                            activeNode = if (isLogsActive) prevNonLogNode else "__logs__"
                        },
                    )
                }
                if (onDeleteCurrentVersion != null && predId != 0) {
                    if (confirmDeleteArmed) {
                        ReportPillBtn(
                            label = "确认删除",
                            danger = true,
                            onClick = {
                                confirmDeleteArmed = false
                                onDeleteCurrentVersion(predId)
                            },
                        )
                    } else {
                        ReportCircleIconBtn(
                            kind = ReportActionIconKind.DELETE_TRASH,
                            warnStyle = true,
                            a11yLabel = "删除推演记录",
                            onClick = { confirmDeleteArmed = true },
                        )
                    }
                }

                StageReliableCloseButton(onClick = onClose)
            }
        }

        EditorialHairline(Color(0x14FFFFFF))

        // 2. Navigation v5 (`.ed-nav-hierarchy` — Ultra-minimalist plain dot, no lines, no pill boxes)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
        ) {
            // Row 1: `.ed-macro-rail`
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 2.dp, bottom = 10.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                val multiVer = versionsAsc.size > 1
                versionsAsc.forEachIndexed { vIdx, vObj ->
                    val vid = vObj.optInt("id", 0)
                    val isCurVer = vid == predId
                    val isDeduceActive = isCurVer && activeNode in subStageKeys
                    val vDate = fmtMdShort(vObj.optString("created_at"))
                    MacroTimelineNodeV5(
                        title = if (multiVer) "推演 v${vObj.optInt("version", vIdx + 1)}" else "推演",
                        subDate = vDate.ifBlank { "--" },
                        active = isDeduceActive,
                        isPending = false,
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
                        val lastChkDate = fmtMdShort(chkGroup.checksAsc.last().optString("check_time"))
                        val isChkActive = activeNode == gKey
                        MacroTimelineNodeV5(
                            title = "快检",
                            subDate = lastChkDate.ifBlank { "--" },
                            active = isChkActive,
                            isPending = false,
                            onClick = {
                                confirmDeleteArmed = false
                                activeNode = gKey
                            },
                        )
                    }
                }

                val revDone = rev != null && rev.length() > 0
                val revDate = if (revDone) fmtMdShort(rev!!.optString("created_at")).ifBlank { "已完成" } else "待执行"
                MacroTimelineNodeV5(
                    title = "复盘",
                    subDate = revDate,
                    active = activeNode == "review",
                    isPending = !revDone,
                    onClick = {
                        confirmDeleteArmed = false
                        activeNode = "review"
                    },
                )
            }

            // Row 2: `.ed-subnode-row` (`采集   立论   压测   终裁   结论` — plain text labels without numbers/dots/boxes)
            if (activeNode in subStageKeys) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 13.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    subStages.forEach { st ->
                        val isSubActive = activeNode == st.key
                        Box(
                            modifier = Modifier
                                .clickable {
                                    confirmDeleteArmed = false
                                    activeNode = st.key
                                }
                                .padding(vertical = 2.dp),
                        ) {
                            Text(
                                text = st.label,
                                style = PicoTheme.typography.labelMedium.copy(
                                    fontSize = 13.sp,
                                    fontWeight = if (isSubActive) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (isSubActive) Color.White else Color(0xFF72727E),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        EditorialHairline(EdHairlineSubtle)

        // 3. Scrollable Open-Canvas `.ed-stage-wrap` Body + Quiet Bottom Stage Stepper
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(top = 18.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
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
                    evLookup = evLookup,
                    onClickRef = jumpToRefTarget,
                )

                activeNode == "stress" -> OnlineStageV3StressView(
                    p = p,
                    evLookup = evLookup,
                    onClickRef = jumpToRefTarget,
                )

                activeNode == "arbiter" -> OnlineStageV3ArbiterView(
                    p = p,
                    evLookup = evLookup,
                    onClickRef = jumpToRefTarget,
                )

                activeNode == "r1_thesis" -> OnlineStageV2ThesisView(
                    p = p,
                    evLookup = evLookup,
                    onClickRef = jumpToRefTarget,
                )

                activeNode == "judge_r1" -> OnlineStageV2JudgeR1View(
                    p = p,
                    evLookup = evLookup,
                    onClickRef = jumpToRefTarget,
                )

                activeNode == "r2_rebuttal" -> OnlineStageV2RebuttalView(
                    p = p,
                    evLookup = evLookup,
                    onClickRef = jumpToRefTarget,
                )

                activeNode == "judge_r2" -> OnlineStageV2JudgeR2View(
                    p = p,
                    evLookup = evLookup,
                    onClickRef = jumpToRefTarget,
                )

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

            // Bottom `.ed-stage-nav` Quiet Text Stepper (`← 上一环节` / `下一环节 →`)
            if (activeNode in subStageKeys) {
                val curIdx = subStages.indexOfFirst { it.key == activeNode }
                val prevSpec = subStages.getOrNull(curIdx - 1)
                val nextSpec = subStages.getOrNull(curIdx + 1)
                if (prevSpec != null || nextSpec != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp),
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
// Stage 5/6: 结论 (`verdict`) — Exact Web `.ed-front` Front-Page Layout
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
    val headlineColor = when (verdictTone) {
        "bull" -> EdBullTitle
        "bear" -> EdBearTitle
        else -> EdJudgeTitle
    }
    val dotColor = when (verdictTone) {
        "bull" -> EdBullRule
        "bear" -> EdBearRule
        else -> EdJudgeRule
    }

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
    val standfirst = cleanReadableProse(
        activeVerdictObj.optString("verdict_summary")
            .ifBlank { activeVerdictObj.optString("arbiter_narrative") }
            .ifBlank { activeVerdictObj.optString("revision_reason") }
    )

    val failedSources = extractFailedSourceNames(dp.optJSONObject("sources_status"))
    if (failedSources.isNotEmpty()) {
        ReportDataWarnBanner(failedSources)
    }

    // 1. `.ed-front-head`: Kicker -> 38sp Display Title -> Standfirst
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = dirDisplay,
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = Color(0xFF8E8E99),
            )
            if (confVal != null) {
                FrontKickerSeparator()
                Text(
                    text = "置信度 $confVal%",
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0xFF8E8E99),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    for (b in 1..5) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height((5 + b * 2).dp)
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
                fontSize = 38.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = headlineColor,
        )

        if (standfirst.isNotBlank()) {
            Box(modifier = Modifier.padding(top = 4.dp).widthIn(max = 700.dp)) {
                FormattedProseText(
                    text = standfirst,
                    fontSizeSp = 16f,
                    lineHeightSp = 27.5f,
                    color = Color(0xFFE6E6EC),
                )
            }
        }
    }

    // 2. `.ed-front-figures` + `.ed-front-figures.is-sub-row` (Exact 1:1 vertical-hairline column alignment!)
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

    Column(modifier = Modifier.fillMaxWidth()) {
        EditorialFrontFiguresRow(
            isSubRow = false,
            isStageStrip = false,
            k1 = "预测区间",
            v1 = buildRangeAnnotated(fmtSignedPct(lowPct), "~", fmtSignedPct(highPct)),
            s1 = if (lowPx != null && highPx != null) "≈ ¥${fmtPrice2(lowPx)} – ¥${fmtPrice2(highPx)}" else "本周剩余交易日",
            k2 = "压力位",
            v2 = buildColoredAnnotated(if (resPrice != null) "¥${fmtPrice2(resPrice)}" else "--", EdUpValue),
            s2 = resDist,
            k3 = "支撑位",
            v3 = buildColoredAnnotated(if (supPrice != null) "¥${fmtPrice2(supPrice)}" else "--", EdDownValue),
            s3 = supDist,
        )

        val payoff = arb.optJSONObject("payoff_ledger")
        if (isV3 && payoff != null && payoff.optDoubleOrNull("expected_return_pct") != null) {
            val erNum = payoff.optDouble("expected_return_pct", 0.0)
            val erCol = when {
                erNum > 0.15 -> EdUpValue
                erNum < -0.15 -> EdDownValue
                else -> Color(0xFFF5F5F7)
            }
            val prNum = payoff.optDouble("payoff_asymmetry_ratio", 1.0)
            val prCol = when {
                prNum >= 1.25 -> EdUpValue
                prNum <= 0.80 -> EdDownValue
                else -> Color(0xFFF5F5F7)
            }
            val survObj = stress.optJSONObject("survival") ?: stress.optJSONObject("survival_ledger") ?: JSONObject()
            val survPct = survObj.optDoubleOrNull("weighted_survival_pct") ?: arb.optDoubleOrNull("pillar_survival_pct")
            val sCounts = survObj.optJSONObject("counts")

            val scMap = jsonObjectList(payoff.optJSONArray("scenarios"))
                .associateBy { it.optString("regime").uppercase(Locale.US) }
            val bUpP = scMap["BULL_BREAKOUT"]?.opt("probability_pct")?.toString()?.takeIf { it != "null" }
            val bMidP = scMap["BASE_REGIME"]?.opt("probability_pct")?.toString()?.takeIf { it != "null" }
            val bDnP = scMap["BEAR_BREAKDOWN"]?.opt("probability_pct")?.toString()?.takeIf { it != "null" }

            val erSub = if (bUpP != null && bMidP != null && bDnP != null) {
                "三态概率 ${bUpP}% · ${bMidP}% · ${bDnP}%"
            } else "三态情景概率加权精算"

            val wUp = payoff.opt("weighted_upside_pct")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
            val wDn = payoff.opt("weighted_downside_pct")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
            val prSub = if (wUp != null && wDn != null) {
                "上行 +${wUp}% / 下行 -${wDn}%"
            } else "潜在盈亏空间对称度"

            val survSub = if (sCounts != null) {
                "通过 ${sCounts.optInt("SURVIVED", 0)} · 承压 ${sCounts.optInt("WEAKENED", 0)} · 未过 ${sCounts.optInt("FALSIFIED", 0)}"
            } else "承重支柱加权存活"

            EditorialFrontFiguresRow(
                isSubRow = true,
                isStageStrip = false,
                k1 = "数学期望 E[R]",
                v1 = buildColoredAnnotated(fmtSignedPct(erNum), erCol),
                s1 = erSub,
                k2 = "盈亏赔率比",
                v2 = buildColoredAnnotated(String.format(Locale.US, "%.2fx", prNum), prCol),
                s2 = prSub,
                k3 = "压测存活率",
                v3 = buildColoredAnnotated(if (survPct != null) "${survPct.roundToInt()}%" else "--", Color(0xFFF5F5F7)),
                s3 = survSub,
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
                color = Color(0xFF64646E),
                textAlign = TextAlign.End,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            )
        }
    }

    // 3. `怎么做` (`position_advice` + live T+1 snapshot)
    val actionSummary = cleanReadableProse(
        pa.optString("action_summary").ifBlank { pa.optString("core_strategy") }
    )
    val posStatus = cleanReadableProse(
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
            "持仓 ${liveShares} 股 · 可卖 ${sellable} 股$lockTail · 均价 ¥${fmtPrice2(nearStage.position.dilutedCost)}"
        }
        snapShares > 0 -> "持仓 $snapShares 股 · 均价 ¥${fmtPrice2(posSnap?.optDoubleOrNull("avg_cost"))}"
        posSnap != null -> "当前空仓"
        else -> ""
    }

    if (actionSummary.isNotBlank() || posStatus.isNotBlank() || paScenarios.isNotEmpty()) {
        OnlineMagSection(title = "怎么做", subtitle = posChip, extraTopPadding = 12.dp) {
            if (actionSummary.isNotBlank()) {
                OnlineLeftBorderDirective(text = actionSummary)
            }
            if (posStatus.isNotBlank()) {
                Text(
                    text = posStatus,
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 22.sp),
                    color = Color(0xFF9A9AA5),
                    modifier = Modifier.padding(start = 18.5.dp, top = 2.dp),
                )
            }
            if (paScenarios.isNotEmpty()) {
                OnlineMagRowList(rows = paScenarios)
            }
        }
    }

    // 4. `何时认错` (`invalidation_triggers`)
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
        OnlineMagSection(title = "何时认错", subtitle = "证伪条件 · 触发任一即改变判断", extraTopPadding = 12.dp) {
            OnlineMagRowList(rows = parsedTriggers)
        }
    }
}

// ============================================================================
// Stage 1: 采集 (`gather`) — Open Hairline `.ed-prior-strip` + Filterable Ledger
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
    val stockEv = remember(allEv) {
        allEv.filterNot {
            val idStr = it.optString("id").uppercase(Locale.US)
            idStr.startsWith("M") || idStr.startsWith("W")
        }
    }
    val macroEv = remember(allEv) {
        allEv.filter {
            val idStr = it.optString("id").uppercase(Locale.US)
            idStr.startsWith("M") || idStr.startsWith("W")
        }
    }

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
    val sourcesStatus = dp.optJSONObject("sources_status")
    val failedSources = extractFailedSourceNames(sourcesStatus)

    if (failedSources.isNotEmpty()) {
        ReportDataWarnBanner(failedSources)
    }

    EditorialChapterHead(
        title = "信息采集",
        countText = totalCount.takeIf { it > 0 }?.toString(),
        rightStat = if (totalSrc > 0) "数据源 $okSrc / $totalSrc 连通" else null,
    )

    // Open-canvas `.ed-prior-strip` (`Python 历史基准`)
    val bp = dp.optJSONObject("bayesian_prior") ?: arb.optJSONObject("bayesian_prior")
    if (bp != null && bp.length() > 0) {
        val sampleCnt = bp.optString("sample_count").ifBlank { bp.optString("sample_size", "--") }
        val horizon = bp.optString("horizon_days").ifBlank { bp.optString("window_days", "--") }
        val thresh = bp.optString("threshold_pct", "--")
        val pBull = bp.optString("prior_bull_pct").ifBlank { bp.optString("up_pct", "--") }
        val pBase = bp.optString("prior_base_pct").ifBlank { bp.optString("flat_pct", "--") }
        val pBear = bp.optString("prior_bear_pct").ifBlank { bp.optString("down_pct", "--") }

        val p10 = bp.optDoubleOrNull("p10_pct")
        val p90 = bp.optDoubleOrNull("p90_pct")
        val histEv = bp.optDoubleOrNull("historical_ev_pct")
        val iqrArr = bp.optJSONArray("empirical_iqr_pct")
        val priorRangeText = when {
            p10 != null && p90 != null -> {
                val evTail = if (histEv != null) " · 样本均值 ${fmtSignedPct(histEv)}" else ""
                "历史 P10 ~ P90 区间 ${fmtSignedPct(p10)} ~ ${fmtSignedPct(p90)}$evTail"
            }
            iqrArr != null && iqrArr.length() == 2 ->
                "历史四分位带 ${fmtSignedPct(iqrArr.optDoubleOrNull(0))} ~ ${fmtSignedPct(iqrArr.optDoubleOrNull(1))}"
            else -> ""
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            EditorialHairline(EdHairlineMedium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Python 历史基准",
                            style = PicoTheme.typography.titleSmall.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = Color(0xFFF5F5F7),
                        )
                        Text(
                            text = "近 $sampleCnt 个 $horizon 日滚动窗口 · 波动分界 ±$thresh%",
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = Color(0xFF848490),
                        )
                    }
                    if (priorRangeText.isNotBlank()) {
                        Text(
                            text = priorRangeText,
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = Color(0xFF6C6C78),
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    PriorVerticalRateCell(label = "上行突破", value = "$pBull%", valueColor = EdUpValue, showLeftDivider = false)
                    PriorVerticalRateCell(label = "基准震荡", value = "$pBase%", valueColor = Color(0xFFF2F2F6), showLeftDivider = true)
                    PriorVerticalRateCell(label = "下行回撤", value = "$pBear%", valueColor = EdDownValue, showLeftDivider = true)
                }
            }
            EditorialHairline(EdHairlineMedium)
        }
    }

    // Minimalist `.ed-filter-bar`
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
            val pillShape = RoundedCornerShape(999.dp)
            Row(
                modifier = Modifier
                    .clip(pillShape)
                    .background(if (sel) Color(0x1AFFFFFF) else Color.Transparent)
                    .then(
                        if (!sel) Modifier.border(1.dp, Color(0x1AFFFFFF), pillShape) else Modifier
                    )
                    .clickable { activeBucket = bKey }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = pair.first,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.5.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (sel) Color.White else Color(0xFFA2A2AE),
                )
                Text(
                    text = pair.second.toString(),
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = if (sel) Color(0xFFD4D4DE) else Color(0xFF6E6E79),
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
        EditorialOpenSection(sectionTitle = "个股专属一手证据 (${filteredStockEv.size})") {
            Column(modifier = Modifier.fillMaxWidth()) {
                filteredStockEv.forEachIndexed { idx, ev ->
                    if (idx > 0) EditorialHairline(Color(0x0EFFFFFF))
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
    }

    if ((activeBucket == "all" || activeBucket == "web") && r1Web.isNotEmpty()) {
        EditorialOpenSection(sectionTitle = "首轮前置联网增量检索 (G1 ~ G${r1Web.size})") {
            WebSourcesLedgerList(
                items = r1Web,
                prefix = "G",
                defaultCat = "联网检索",
                expandedRowIds = expandedRowIds,
            )
        }
    }

    if (activeBucket == "macro" && macroEv.isNotEmpty()) {
        EditorialOpenSection(sectionTitle = "市场与宏观环境 (${macroEv.size})") {
            Column(modifier = Modifier.fillMaxWidth()) {
                macroEv.forEachIndexed { idx, ev ->
                    if (idx > 0) EditorialHairline(Color(0x0EFFFFFF))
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
    } else if (activeBucket == "all" && macroEv.isNotEmpty()) {
        EditorialFoldSection(title = "市场与宏观环境", meta = "${macroEv.size} 条") {
            Column(modifier = Modifier.fillMaxWidth()) {
                macroEv.forEachIndexed { idx, ev ->
                    if (idx > 0) EditorialHairline(Color(0x0EFFFFFF))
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

    if (sourcesStatus != null && sourcesStatus.length() > 0) {
        val entries = remember(sourcesStatus.toString()) {
            val list = ArrayList<Pair<String, String>>()
            val keys = sourcesStatus.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                list += (SOURCE_CN_LABELS[k] ?: k) to sourcesStatus.optString(k, "ok")
            }
            list
        }
        if (entries.isNotEmpty()) {
            EditorialFoldSection(
                title = "查看底层接口连通明细（${if (okSrc > 0) okSrc else "--"} / ${if (totalSrc > 0) totalSrc else entries.size} 正常）",
                meta = "",
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    entries.forEach { (name, st) ->
                        val ok = st == "ok"
                        OutlineEvTag(
                            text = "$name: $st",
                            textColor = if (ok) Color(0xFF9A9AA6) else EdBullTitle,
                            borderColor = if (ok) Color(0x1AFFFFFF) else Color(0x4DE25352),
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// V3 Stage 2: 全景立论 (`thesis`) — Open Side-Box + Hairline Numbered Pillars
// ============================================================================
@Composable
private fun OnlineStageV3ThesisView(
    p: JSONObject,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    val thesis = p.optJSONObject("thesis") ?: JSONObject()
    val thDir = thesis.optString("primary_direction", p.optString("expected_direction", "SIDEWAYS")).uppercase(Locale.US)
    val thDirLabel = when (thDir) {
        "UP" -> "看多上行假说"
        "DOWN" -> "看空防守假说"
        else -> "区间震荡假说"
    }
    val thSideTone = when (thDir) {
        "UP" -> "bull"
        "DOWN" -> "bear"
        else -> "judge"
    }
    val priorConf = thesis.opt("prior_confidence")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
    val citAudit = thesis.optJSONObject("citation_audit")
    val verifiedCnt = citAudit?.optJSONArray("verified_ids")?.length()
    val unverifiedCnt = citAudit?.optJSONArray("unverified_refs")?.length() ?: 0
    val thMeta = listOfNotNull(
        priorConf?.let { "初始把握 $it%" },
        verifiedCnt?.let { "引证命中 $it 项" + if (unverifiedCnt > 0) " · 存疑 $unverifiedCnt" else "" },
    ).joinToString(" · ")

    val pillars = remember(thesis) { jsonObjectList(thesis.optJSONArray("pillars")) }
    var allExpanded by remember(p.optInt("id")) { mutableStateOf(true) }
    var toggleEpoch by remember(p.optInt("id")) { mutableIntStateOf(0) }

    EditorialChapterHead(
        title = "全景立论",
        toggleAllText = if (pillars.isNotEmpty()) (if (allExpanded) "收起全部" else "展开全部") else null,
        onToggleAll = {
            allExpanded = !allExpanded
            toggleEpoch++
        },
    )

    EditorialOpenSection(
        sectionTitle = thDirLabel,
        sideTone = thSideTone,
        rightMeta = thMeta.takeIf { it.isNotBlank() },
    ) {
        val coreHyp = cleanReadableProse(thesis.optString("core_hypothesis"))
        if (coreHyp.isNotBlank()) {
            EditorialThesisBanner(text = coreHyp, sideTone = thSideTone)
        }
        val narrative = cleanReadableProse(thesis.optString("thesis_narrative"))
        if (narrative.isNotBlank()) {
            Box(modifier = Modifier.padding(top = 6.dp)) {
                FormattedProseText(text = narrative, fontSizeSp = 14.5f, lineHeightSp = 25f, color = Color(0xFFD9D9E1))
            }
        }
    }

    if (pillars.isNotEmpty()) {
        val pillarClaims = remember(pillars) {
            pillars.mapIndexed { idx, pl ->
                val pid = pl.optString("id").ifBlank { "P${idx + 1}" }
                val rawW = pl.optDouble("weight", Double.NaN)
                val wPct = if (!rawW.isNaN()) {
                    (if (rawW > 0.0 && rawW <= 1.0) rawW * 100.0 else rawW).roundToInt()
                } else null
                val premise = cleanReadableProse(pl.optString("falsifiable_premise"))
                val causal = cleanReadableProse(pl.optString("causal_chain"))
                val rawRefs = jsonStringList(pl.optJSONArray("evidence_refs"))
                val refs = rawRefs.ifEmpty { extractInlineRefs("${pl.optString("causal_chain")} ${pl.optString("falsifiable_premise")}") }

                ParsedClaimItem(
                    claim = pl.optString("title", "核心承重支柱"),
                    evidence = causal,
                    disputeRows = if (premise.isNotBlank()) {
                        listOf(DisputeKeyRow(keyLabel = "证伪前提", keyTone = "judge", body = premise))
                    } else emptyList(),
                    refs = refs,
                    kindTag = pid,
                    rightMeta = wPct?.let { "权重 $it%" }.orEmpty(),
                )
            }
        }

        EditorialOpenSection(
            sectionTitle = "承重逻辑支柱 (${pillarClaims.size})",
            rightMeta = "点击文内标号可溯源原件",
        ) {
            EditorialHairlineClaimsList(
                claims = pillarClaims,
                tone = thSideTone,
                defaultExpanded = allExpanded,
                syncEpoch = toggleEpoch,
                evLookup = evLookup,
                onClickRef = onClickRef,
            )
        }
    } else {
        Text(
            text = "当前记录未包含结构化立论支柱明细。",
            style = PicoTheme.typography.bodySmall,
            color = Color(0xFF7F7F8A),
        )
    }

    val sanityNotes = remember(thesis) {
        val arr = thesis.optJSONArray("raw_data_sanity_check")
        if (arr != null) jsonStringList(arr)
        else thesis.optString("raw_data_sanity_check").trim().takeIf { it.isNotEmpty() }?.let { listOf(it) }.orEmpty()
    }
    if (sanityNotes.isNotEmpty()) {
        EditorialFoldSection(title = "数据口径与排雷核查", meta = "${sanityNotes.size} 项") {
            Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                sanityNotes.forEach { note ->
                    FootnoteKeyValueRow(keyLabel = "口径核查", text = cleanReadableProse(note))
                }
            }
        }
    }
}

// ============================================================================
// V3 Stage 3: 压力测试 (`stress`) — 3-Col Strip + Open Narrative + Hairline Audits
// ============================================================================
@Composable
private fun OnlineStageV3StressView(
    p: JSONObject,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    val stress = p.optJSONObject("stress_test") ?: JSONObject()
    val thesis = p.optJSONObject("thesis") ?: JSONObject()
    val dp = p.optJSONObject("data_packet") ?: JSONObject()
    val surv = stress.optJSONObject("survival") ?: stress.optJSONObject("survival_ledger") ?: JSONObject()
    val counts = surv.optJSONObject("counts") ?: JSONObject()
    val audits = remember(stress) { jsonObjectList(stress.optJSONArray("pillar_audits")) }
    val tailRisks = remember(stress) { jsonAnyList(stress.optJSONArray("unpriced_tail_risks")) }
    val vWeb = remember(dp, stress) {
        val fromDp = jsonObjectList(dp.optJSONArray("v_web_items"))
        if (fromDp.isNotEmpty()) fromDp else jsonObjectList(stress.optJSONArray("v_web_items"))
    }
    val expandedWebIds = remember(p.optInt("id")) { mutableStateMapOf<String, Boolean>() }

    val thTitleByPillarId = remember(thesis) {
        val map = HashMap<String, String>()
        jsonObjectList(thesis.optJSONArray("pillars")).forEachIndexed { i, pl ->
            val pid = pl.optString("id", "P${i + 1}").uppercase(Locale.US)
            map[pid] = pl.optString("title")
        }
        map
    }

    var allExpanded by remember(p.optInt("id")) { mutableStateOf(true) }
    var toggleEpoch by remember(p.optInt("id")) { mutableIntStateOf(0) }

    EditorialChapterHead(
        title = "压力测试",
        toggleAllText = if (audits.isNotEmpty()) (if (allExpanded) "收起全部" else "展开全部") else null,
        onToggleAll = {
            allExpanded = !allExpanded
            toggleEpoch++
        },
    )

    // 1. `.ed-front-figures.is-stage-strip` (`加权压测存活率` | `支柱核验分布` | `实时联网追证`)
    val survPct = surv.optDoubleOrNull("weighted_survival_pct")
    val cSurv = counts.optInt("SURVIVED", surv.optInt("survived_count", 0))
    val cWeak = counts.optInt("WEAKENED", surv.optInt("weakened_count", 0))
    val cFail = counts.optInt("FALSIFIED", surv.optInt("falsified_count", 0))
    val stressModelStr = stress.optString("stress_model").ifBlank { stress.optString("stress_provider_name") }
    val collabLabel = if (stressModelStr.isNotBlank()) {
        val tail = when {
            stress.optString("fallback_note").isNotBlank() || stress.optBoolean("stress_fallback_used") -> " · 回退主引擎"
            stress.optBoolean("is_heterogeneous") || stress.optBoolean("stress_heterogeneous") -> " · 异构盲审"
            else -> ""
        }
        "$stressModelStr$tail"
    } else "深度反向破坏性核查"

    EditorialFrontFiguresRow(
        isSubRow = false,
        isStageStrip = true,
        k1 = "加权压测存活率",
        v1 = buildColoredAnnotated(if (survPct != null) "${survPct.roundToInt()}%" else "--", Color(0xFFF5F5F7)),
        s1 = "按立论支柱权重折算",
        k2 = "支柱核验分布",
        v2 = buildTripletSlashAnnotated(
            first = cSurv.toString(),
            firstColor = EdDownValue,
            second = cWeak.toString(),
            secondColor = Color(0xFFF5F5F7),
            third = cFail.toString(),
            thirdColor = EdUpValue,
        ),
        s2 = "通过 · 承压 · 未过",
        k3 = "实时联网追证",
        v3 = buildAnnotatedString {
            withStyle(SpanStyle(color = Color(0xFFF5F5F7))) { append("${vWeb.size} ") }
            withStyle(SpanStyle(color = Color(0xFF6A6A75), fontSize = 14.sp, fontWeight = FontWeight.Normal)) { append("条") }
        },
        s3 = collabLabel,
    )

    // 2. `反向压测总评与反事实推演`
    val headline = cleanReadableProse(stress.optString("stress_headline"))
    val narrative = cleanReadableProse(stress.optString("stress_narrative"))
    val survInterp = surv.optString("human_interpretation").trim()
    if (headline.isNotBlank() || narrative.isNotBlank() || survInterp.isNotBlank()) {
        EditorialOpenSection(
            sectionTitle = "反向压测总评与反事实推演",
            sideTone = "bear",
            rightMeta = "逐项审计 ${audits.size} 根支柱",
        ) {
            if (headline.isNotBlank()) {
                EditorialThesisBanner(text = headline, sideTone = "bear")
            }
            if (narrative.isNotBlank()) {
                Box(modifier = Modifier.padding(top = 6.dp)) {
                    FormattedProseText(text = narrative, fontSizeSp = 14.5f, lineHeightSp = 25f, color = Color(0xFFD9D9E1))
                }
            }
            if (survInterp.isNotBlank()) {
                EditorialAuditStrip(keyLabel = "存活评估", text = survInterp)
            }
        }
    }

    // 3. `承重支柱逐项核验 (N)` (`.ed-hairline-claims`)
    if (audits.isNotEmpty()) {
        val auditClaims = remember(audits, thTitleByPillarId) {
            audits.mapIndexed { idx, au ->
                val pid = au.optString("pillar_id").ifBlank { "P${idx + 1}" }.uppercase(Locale.US)
                val vUpper = au.optString("verdict", "SURVIVED").uppercase(Locale.US)
                val (numTone, metaTone, metaText) = when (vUpper) {
                    "FALSIFIED" -> Triple("bull", "err", "压测未过")
                    "WEAKENED" -> Triple("judge", "warn", "承压预警")
                    else -> Triple("bear", "ok", "压测通过")
                }
                val pTitle = au.optString("target_claim")
                    .ifBlank { au.optString("pillar_title") }
                    .ifBlank { thTitleByPillarId[pid].orEmpty() }
                    .ifBlank { "立论支柱核查" }
                val attackDim = au.optString("audit_dimension").ifBlank { au.optString("attack_angle") }
                val finding = cleanReadableProse(au.optString("stress_finding"))
                val impact = cleanReadableProse(au.optString("impact_on_thesis"))
                val rawRefs = jsonStringList(au.optJSONArray("counter_evidence_refs") ?: au.optJSONArray("evidence_refs"))
                val refs = rawRefs.ifEmpty {
                    extractInlineRefs("${au.optString("stress_finding")} ${au.optString("impact_on_thesis")}")
                }
                val rows = buildList {
                    if (attackDim.isNotBlank()) add(DisputeKeyRow("施压切口", "neutral", attackDim))
                    if (finding.isNotBlank()) add(DisputeKeyRow("核查发现", "bear", finding))
                    if (impact.isNotBlank()) add(DisputeKeyRow("逻辑冲击", "judge", impact))
                }
                numTone to ParsedClaimItem(
                    claim = pTitle,
                    disputeRows = rows,
                    refs = refs,
                    kindTag = pid,
                    rightMeta = metaText,
                    rightMetaTone = metaTone,
                )
            }
        }

        EditorialOpenSection(
            sectionTitle = "承重支柱逐项核验 (${auditClaims.size})",
            rightMeta = "点击标号可跳转原件",
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                auditClaims.forEachIndexed { idx, (itemTone, claimItem) ->
                    EditorialHairlineClaimRow(
                        index = idx + 1,
                        item = claimItem,
                        tone = itemTone,
                        defaultExpanded = allExpanded,
                        syncEpoch = toggleEpoch,
                        evLookup = evLookup,
                        onClickRef = onClickRef,
                    )
                }
            }
        }
    }

    // 4. `立论遗漏的未定价暗礁`
    if (tailRisks.isNotEmpty()) {
        val rows = tailRisks.mapIndexed { idx, tr ->
            when (tr) {
                is JSONObject -> ParsedMagRow(
                    mainLabel = tr.optString("title").ifBlank { tr.optString("risk", "暗礁 0${idx + 1}") },
                    subLabel = "尾部风险",
                    body = cleanReadableProse(
                        tr.optString("impact_prose")
                            .ifBlank { tr.optString("mechanism") }
                            .ifBlank { tr.optString("detail") }
                            .ifBlank { tr.optString("impact") }
                    ),
                    tone = "down",
                    refs = jsonStringList(tr.optJSONArray("evidence_refs")),
                )
                else -> ParsedMagRow(
                    mainLabel = "暗礁 0${idx + 1}",
                    subLabel = "尾部风险",
                    body = cleanReadableProse(tr.toString()),
                    tone = "down",
                )
            }
        }
        OnlineMagSection(title = "立论遗漏的未定价暗礁", subtitle = "支柱之外潜在的流动性、制度或日历催化冲击") {
            OnlineMagRowList(rows = rows, evLookup = evLookup, onClickRef = onClickRef)
        }
    }

    // 5. Collapsible fold `压测实时联网追证`
    if (vWeb.isNotEmpty()) {
        EditorialFoldSection(title = "压测实时联网追证", meta = "${vWeb.size} 条") {
            WebSourcesLedgerList(
                items = vWeb,
                prefix = "V",
                defaultCat = "压测核查",
                expandedRowIds = expandedWebIds,
            )
        }
    }
}

// ============================================================================
// V3 Stage 4: 三态终裁 (`arbiter`) — 3-Col Strip + Open Narrative + Scenario Rows
// ============================================================================
@Composable
private fun OnlineStageV3ArbiterView(
    p: JSONObject,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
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
    val verdictWebSources = remember(arb) { jsonObjectList(arb.optJSONArray("web_sources")) }
    val expandedWebIds = remember(p.optInt("id")) { mutableStateMapOf<String, Boolean>() }

    var allExpanded by remember(p.optInt("id")) { mutableStateOf(true) }
    var toggleEpoch by remember(p.optInt("id")) { mutableIntStateOf(0) }

    EditorialChapterHead(
        title = "三态终裁",
        toggleAllText = if (rationaleClaims.isNotEmpty()) (if (allExpanded) "收起全部" else "展开全部") else null,
        onToggleAll = {
            allExpanded = !allExpanded
            toggleEpoch++
        },
    )

    val byReg = remember(scenarios) {
        scenarios.associateBy { it.optString("regime").uppercase(Locale.US) }
    }
    val bullProb = byReg["BULL_BREAKOUT"]?.opt("probability_pct")?.toString()?.takeIf { it != "null" }
    val baseProb = byReg["BASE_REGIME"]?.opt("probability_pct")?.toString()?.takeIf { it != "null" }
    val bearProb = byReg["BEAR_BREAKDOWN"]?.opt("probability_pct")?.toString()?.takeIf { it != "null" }
    val erVal = payoff.optDoubleOrNull("expected_return_pct")
    val prVal = payoff.optDoubleOrNull("payoff_asymmetry_ratio")

    // 1. `.ed-front-figures.is-stage-strip` (`数学期望 E[R]` | `盈亏赔率比` | `后验三态分布`)
    if (erVal != null || scenarios.isNotEmpty()) {
        val erCol = when {
            erVal == null -> Color(0xFFF5F5F7)
            erVal > 0.15 -> EdUpValue
            erVal < -0.15 -> EdDownValue
            else -> Color(0xFFF5F5F7)
        }
        val prCol = when {
            prVal == null -> Color(0xFFF5F5F7)
            prVal >= 1.25 -> EdUpValue
            prVal <= 0.80 -> EdDownValue
            else -> Color(0xFFF5F5F7)
        }
        val wUp = payoff.opt("weighted_upside_pct")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
        val wDn = payoff.opt("weighted_downside_pct")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
        val prSub = if (wUp != null && wDn != null) "上行 +${wUp}% / 下行 -${wDn}%" else "潜在盈亏空间对称度"

        EditorialFrontFiguresRow(
            isSubRow = false,
            isStageStrip = true,
            k1 = "数学期望 E[R]",
            v1 = buildColoredAnnotated(fmtSignedPct(erVal), erCol),
            s1 = "三态连续概率加权",
            k2 = "盈亏赔率比",
            v2 = buildColoredAnnotated(prVal?.let { String.format(Locale.US, "%.2fx", it) } ?: "--", prCol),
            s2 = prSub,
            k3 = "后验三态分布",
            v3 = buildTripletSlashAnnotated(
                first = "${bullProb ?: "--"}%",
                firstColor = EdUpValue,
                second = "${baseProb ?: "--"}%",
                secondColor = Color(0xFFF5F5F7),
                third = "${bearProb ?: "--"}%",
                thirdColor = EdDownValue,
            ),
            s3 = "上行 · 基准 · 下行",
        )
    }

    // 2. `概率位移与终裁综述`
    val narr = cleanReadableProse(arb.optString("arbiter_narrative"))
    val shift = cleanReadableProse(arb.optString("bayesian_shift_reason"))
    val bayNote = human.optString("bayesian").trim()
    val priorAudit = arb.optString("prior_version_audit").trim()
    val confVal = p.opt("confidence")?.toString()?.takeIf { it != "null" && it.isNotBlank() }

    if (narr.isNotBlank() || shift.isNotBlank() || bayNote.isNotBlank() || priorAudit.isNotBlank()) {
        EditorialOpenSection(
            sectionTitle = "概率位移与终裁综述",
            sideTone = "judge",
            rightMeta = confVal?.let { "终裁置信度 $it%" },
        ) {
            if (narr.isNotBlank()) {
                FormattedProseText(text = narr, fontSizeSp = 14.5f, lineHeightSp = 25f, color = Color(0xFFD9D9E1))
            }
            if (shift.isNotBlank()) {
                EditorialAuditStrip(keyLabel = "先验位移", text = shift)
            } else if (bayNote.isNotBlank()) {
                EditorialAuditStrip(keyLabel = "先验校准", text = bayNote)
            }
            if (priorAudit.isNotBlank()) {
                Box(modifier = Modifier.padding(top = 6.dp)) {
                    FootnoteKeyValueRow(keyLabel = "版本修正", text = priorAudit)
                }
            }
        }
    }

    // 3. `三态情景与触发边界` (`.ed-mag-section` with `.ed-mag-row.ed-scenario-row`)
    if (scenarios.isNotEmpty()) {
        val orderedSpecs = listOf(
            Triple("BULL_BREAKOUT", "上行突破", "up"),
            Triple("BASE_REGIME", "基准运行", "warn"),
            Triple("BEAR_BREAKDOWN", "下行破位", "down"),
        )
        val scenarioRows = orderedSpecs.mapNotNull { (rKey, fallbackLbl, tone) ->
            val sc = byReg[rKey] ?: return@mapNotNull null
            val prob = sc.opt("probability_pct")?.toString()?.takeIf { it != "null" } ?: "--"
            val lo = sc.optDoubleOrNull("low_pct")
            val hi = sc.optDoubleOrNull("high_pct")
            val delta = sc.optDoubleOrNull("prior_delta_pct")
            val deltaStr = if (delta != null) String.format(Locale.US, " · 较先验 %+.1f%%", delta) else ""
            val bandArr = sc.optJSONArray("price_band")
            val pxBand = if (bandArr != null && bandArr.length() == 2) {
                " （¥${fmtPrice2(bandArr.optDoubleOrNull(0))} ~ ¥${fmtPrice2(bandArr.optDoubleOrNull(1))}）"
            } else ""
            val trig = sc.optString("trigger_condition").trim()

            ParsedMagRow(
                mainLabel = "${sc.optString("label").ifBlank { fallbackLbl }} · ${prob}%",
                subLabel = "${fmtSignedPct(lo)} ~ ${fmtSignedPct(hi)}$deltaStr",
                body = cleanReadableProse(sc.optString("scenario_prose")),
                tone = tone,
                footnoteKey = if (trig.isNotBlank()) "盘口触发" else "",
                footnoteVal = if (trig.isNotBlank()) "$trig$pxBand" else "",
            )
        }
        if (scenarioRows.isNotEmpty()) {
            OnlineMagSection(title = "三态情景与触发边界", subtitle = "连续无断层赔率走廊 · 后验概率合计 100%") {
                OnlineMagRowList(rows = scenarioRows, sideColumnWidth = 172.dp, evLookup = evLookup, onClickRef = onClickRef)
            }
        }
    }

    // 4. `分项终裁依据 (N)`
    if (rationaleClaims.isNotEmpty()) {
        EditorialOpenSection(
            sectionTitle = "分项终裁依据 (${rationaleClaims.size})",
            rightMeta = "综合立论与压测后的采信要点",
        ) {
            EditorialHairlineClaimsList(
                claims = rationaleClaims,
                tone = "judge",
                defaultExpanded = allExpanded,
                syncEpoch = toggleEpoch,
                evLookup = evLookup,
                onClickRef = onClickRef,
            )
        }
    }

    // 5. `本周关键盯盘日历`
    if (watchDates.isNotEmpty()) {
        val watchRows = watchDates.mapIndexed { idx, w -> parseWatchDateRow(w, idx) }
        OnlineMagSection(title = "本周关键盯盘日历", subtitle = "按交易日拆解的盘中量价与事件核验节点") {
            OnlineMagRowList(rows = watchRows, evLookup = evLookup, onClickRef = onClickRef)
        }
    }

    // 6. Optional `终裁修正检索`
    if (verdictWebSources.isNotEmpty()) {
        EditorialFoldSection(title = "终裁修正检索", meta = "${verdictWebSources.size} 条") {
            WebSourcesLedgerList(
                items = verdictWebSources,
                prefix = "R",
                defaultCat = "修正检索",
                expandedRowIds = expandedWebIds,
            )
        }
    }
}

// ============================================================================
// Legacy MAD-v2 Stages (`r1_thesis`, `judge_r1`, `r2_rebuttal`, `judge_r2`)
// Aligned with Web `Report Editorial System v2` stacked open-canvas layout
// ============================================================================
@Composable
private fun OnlineStageV2ThesisView(
    p: JSONObject,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    var allExpanded by remember(p.optInt("id")) { mutableStateOf(true) }
    var toggleEpoch by remember(p.optInt("id")) { mutableIntStateOf(0) }

    EditorialChapterHead(
        title = "多空立论",
        toggleAllText = if (allExpanded) "收起全部" else "展开全部",
        onToggleAll = {
            allExpanded = !allExpanded
            toggleEpoch++
        },
    )

    V2OpenSideSection(
        tone = "bull",
        title = "多方立论",
        data = p.optJSONObject("bull_r1"),
        isRound2 = false,
        defaultExpanded = allExpanded,
        syncEpoch = toggleEpoch,
        evLookup = evLookup,
        onClickRef = onClickRef,
    )
    V2OpenSideSection(
        tone = "bear",
        title = "空方风控",
        data = p.optJSONObject("bear_r1"),
        isRound2 = false,
        defaultExpanded = allExpanded,
        syncEpoch = toggleEpoch,
        evLookup = evLookup,
        onClickRef = onClickRef,
    )
}

@Composable
private fun OnlineStageV2JudgeR1View(
    p: JSONObject,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    val j1 = p.optJSONObject("judge_r1") ?: JSONObject()
    val disputes = remember(j1) { jsonObjectList(j1.optJSONArray("key_disputes")) }
    val fcData = j1.optJSONObject("dispute_fact_check")
        ?: p.optJSONObject("data_packet")?.optJSONObject("dispute_fact_check")
        ?: JSONObject()
    val fcList = remember(fcData) { jsonObjectList(fcData.optJSONArray("dispute_verifications")) }
    val fcByTopic = remember(fcList) { fcList.associateBy { it.optString("topic").trim() } }
    val followupSources = remember(j1) { jsonObjectList(j1.optJSONArray("followup_web_sources")) }
    val qBull = remember(j1) { jsonStringList(j1.optJSONArray("questions_for_bull")) }
    val qBear = remember(j1) { jsonStringList(j1.optJSONArray("questions_for_bear")) }
    val expandedWebIds = remember(p.optInt("id")) { mutableStateMapOf<String, Boolean>() }

    var allExpanded by remember(p.optInt("id")) { mutableStateOf(true) }
    var toggleEpoch by remember(p.optInt("id")) { mutableIntStateOf(0) }

    EditorialChapterHead(
        title = "裁判一审",
        toggleAllText = if (disputes.isNotEmpty()) (if (allExpanded) "收起全部" else "展开全部") else null,
        onToggleAll = {
            allExpanded = !allExpanded
            toggleEpoch++
        },
    )

    val obs = cleanReadableProse(j1.optString("preliminary_observation"))
    val overallVer = fcData.optString("overall_verification").trim()
    val evAudit = j1.optString("evidence_audit").trim()
    if (obs.isNotBlank() || overallVer.isNotBlank() || evAudit.isNotBlank()) {
        EditorialOpenSection(
            sectionTitle = "一审庭审综述与引证审计",
            sideTone = "judge",
            rightMeta = "提炼 ${disputes.size} 项核心分歧",
        ) {
            if (obs.isNotBlank()) {
                FormattedProseText(text = obs, fontSizeSp = 14.5f, lineHeightSp = 25f, color = Color(0xFFD9D9E1))
            }
            if (overallVer.isNotBlank()) {
                FootnoteKeyValueRow(keyLabel = "核验结论", text = overallVer)
            }
            if (evAudit.isNotBlank()) {
                FootnoteKeyValueRow(keyLabel = "引证审查", text = evAudit)
            }
        }
    }

    if (disputes.isNotEmpty()) {
        val disputeClaims = remember(disputes, fcByTopic, fcList) {
            disputes.mapIndexed { idx, d ->
                val topic = d.optString("topic", "核心争议")
                val fcItem = fcByTopic[topic.trim()] ?: fcList.getOrNull(idx)
                val fcTag = if (fcItem != null) {
                    "多方${fcItem.optString("bull_claim_status", "--")} · 空方${fcItem.optString("bear_claim_status", "--")}"
                } else ""
                val rows = buildList {
                    d.optString("bull_claim").takeIf { it.isNotBlank() }?.let {
                        add(DisputeKeyRow("多方主张", "bull", cleanReadableProse(it)))
                    }
                    d.optString("bear_claim").takeIf { it.isNotBlank() }?.let {
                        add(DisputeKeyRow("空方主张", "bear", cleanReadableProse(it)))
                    }
                    fcItem?.optString("verified_facts")?.takeIf { it.isNotBlank() }?.let {
                        add(DisputeKeyRow("裁判核实", "judge", cleanReadableProse(it)))
                    }
                    d.optString("why_it_matters").takeIf { it.isNotBlank() }?.let {
                        add(DisputeKeyRow("胜负权重", "neutral", cleanReadableProse(it)))
                    }
                    fcItem?.optString("unverified_gaps")?.takeIf { it.isNotBlank() }?.let {
                        add(DisputeKeyRow("待查盲区", "neutral", cleanReadableProse(it)))
                    }
                }
                ParsedClaimItem(claim = topic, disputeRows = rows, kindTag = fcTag)
            }
        }
        EditorialOpenSection(sectionTitle = "核心争议焦点逐项核验 (${disputeClaims.size})") {
            EditorialHairlineClaimsList(
                claims = disputeClaims,
                tone = "judge",
                defaultExpanded = allExpanded,
                syncEpoch = toggleEpoch,
                evLookup = evLookup,
                onClickRef = onClickRef,
            )
        }
    }

    if (followupSources.isNotEmpty()) {
        EditorialFoldSection(title = "定向联网追证", meta = "${followupSources.size} 条") {
            WebSourcesLedgerList(
                items = followupSources,
                prefix = "追证",
                defaultCat = "争议追证",
                expandedRowIds = expandedWebIds,
            )
        }
    }

    if (qBull.isNotEmpty() || qBear.isNotEmpty()) {
        EditorialFoldSection(title = "二轮必答题", meta = "${qBull.size + qBear.size} 问") {
            Column(
                modifier = Modifier.padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (qBull.isNotEmpty()) {
                    EditorialQuestionBlock(title = "质证多方 (${qBull.size})", sideTone = "bull", questions = qBull)
                }
                if (qBear.isNotEmpty()) {
                    EditorialQuestionBlock(title = "质证空方 (${qBear.size})", sideTone = "bear", questions = qBear)
                }
            }
        }
    }
}

@Composable
private fun OnlineStageV2RebuttalView(
    p: JSONObject,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    val bullR2 = p.optJSONObject("bull_r2")
    val bearR2 = p.optJSONObject("bear_r2")
    val hasR2 = (bullR2 != null && bullR2.length() > 0) || (bearR2 != null && bearR2.length() > 0)

    var allExpanded by remember(p.optInt("id")) { mutableStateOf(true) }
    var toggleEpoch by remember(p.optInt("id")) { mutableIntStateOf(0) }

    EditorialChapterHead(
        title = "多空辩论",
        toggleAllText = if (hasR2) (if (allExpanded) "收起全部" else "展开全部") else null,
        onToggleAll = {
            allExpanded = !allExpanded
            toggleEpoch++
        },
    )

    if (!hasR2) {
        Text(
            text = "本场为单轮直裁记录（无第 2 轮交叉反驳数据）。",
            style = PicoTheme.typography.bodyMedium,
            color = Color(0xFF7F7F8A),
        )
        return
    }

    V2OpenSideSection(
        tone = "bull",
        title = "多方反击",
        data = bullR2,
        isRound2 = true,
        defaultExpanded = allExpanded,
        syncEpoch = toggleEpoch,
        evLookup = evLookup,
        onClickRef = onClickRef,
    )
    V2OpenSideSection(
        tone = "bear",
        title = "空方反击",
        data = bearR2,
        isRound2 = true,
        defaultExpanded = allExpanded,
        syncEpoch = toggleEpoch,
        evLookup = evLookup,
        onClickRef = onClickRef,
    )
}

@Composable
private fun OnlineStageV2JudgeR2View(
    p: JSONObject,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    val j2 = p.optJSONObject("judge_r2") ?: JSONObject()
    val bullScore = j2.optDoubleOrNull("bull_score_r2")
    val bearScore = j2.optDoubleOrNull("bear_score_r2")
    val winUpper = j2.optString("winning_side").uppercase(Locale.US)
    val (winLabel, winColor) = when {
        winUpper == "BULL" || (winUpper.isEmpty() && bullScore != null && bearScore != null && bullScore > bearScore + 2) ->
            "采信多方逻辑" to EdUpValue
        winUpper == "BEAR" || (winUpper.isEmpty() && bullScore != null && bearScore != null && bearScore > bullScore + 2) ->
            "采信空方风控" to EdDownValue
        else -> "多空均衡采信" to Color(0xFFF5F5F7)
    }
    val claims = remember(j2) { extractVerdictClaimsList(j2) }
    val watchDates = remember(j2) { jsonStringList(j2.optJSONArray("key_watch_dates")) }

    var allExpanded by remember(p.optInt("id")) { mutableStateOf(true) }
    var toggleEpoch by remember(p.optInt("id")) { mutableIntStateOf(0) }

    EditorialChapterHead(
        title = "裁判终审",
        toggleAllText = if (claims.isNotEmpty()) (if (allExpanded) "收起全部" else "展开全部") else null,
        onToggleAll = {
            allExpanded = !allExpanded
            toggleEpoch++
        },
    )

    if (bullScore != null || bearScore != null) {
        EditorialFrontFiguresRow(
            isSubRow = false,
            isStageStrip = true,
            k1 = "庭审采信倾向",
            v1 = buildColoredAnnotated(winLabel, winColor),
            s1 = j2.optString("prior_version_audit").ifBlank { "双轮盲测综合裁定" },
            k2 = "多方二轮得分",
            v2 = buildColoredAnnotated(bullScore?.let { "${it.roundToInt()} / 100" } ?: "--", EdUpValue),
            s2 = "立论与反驳证据权重",
            k3 = "空方二轮得分",
            v3 = buildColoredAnnotated(bearScore?.let { "${it.roundToInt()} / 100" } ?: "--", EdDownValue),
            s3 = "风险排查与质证权重",
        )
    }

    if (claims.isNotEmpty()) {
        EditorialOpenSection(sectionTitle = "分项裁定与采信论据 (${claims.size})") {
            EditorialHairlineClaimsList(
                claims = claims,
                tone = "judge",
                defaultExpanded = allExpanded,
                syncEpoch = toggleEpoch,
                evLookup = evLookup,
                onClickRef = onClickRef,
            )
        }
    }

    if (watchDates.isNotEmpty()) {
        val watchRows = watchDates.mapIndexed { idx, w -> parseWatchDateRow(w, idx) }
        OnlineMagSection(title = "本周关键盯盘日历", subtitle = "按交易日拆解的盘中量价与事件核验节点") {
            OnlineMagRowList(rows = watchRows, evLookup = evLookup, onClickRef = onClickRef)
        }
    }
}

// ============================================================================
// Macro Stage: 周中快检 (`checks_<verId>`) — Exact Web `.ed-check-record`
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
    val expandedMatIds = remember(p.optInt("id")) { mutableStateMapOf<String, Boolean>() }

    checksDesc.forEachIndexed { idx, (seq, c) ->
        if (idx > 0) {
            Spacer(modifier = Modifier.height(12.dp))
            EditorialHairline(Color(0x14FFFFFF))
            Spacer(modifier = Modifier.height(12.dp))
        }
        val sev = c.optString("severity", "NORMAL").uppercase(Locale.US)
        val sevText = when (sev) {
            "BLACK_SWAN" -> "重大异动"
            "WARNING" -> "偏离预警"
            else -> "走势正常"
        }
        val sevHeadlineColor = when (sev) {
            "BLACK_SWAN" -> EdBullTitle
            "WARNING" -> EdJudgeTitle
            else -> Color(0xFFF5F5F7) // `.ed-front-title.tone-calm`
        }
        val sevDotColor = when (sev) {
            "BLACK_SWAN" -> EdBullRule
            "WARNING" -> EdJudgeRule
            else -> Color(0xFFB4B4BF) // `.ed-front-dot.tone-calm`
        }
        val checkTime = fmtTimestampShort(c.optString("check_time"))
        val regime = when (c.optString("active_regime").uppercase(Locale.US)) {
            "BULL_BREAKOUT" -> "上行突破分支"
            "BASE_REGIME" -> "基准运行分支"
            "BEAR_BREAKDOWN" -> "下行破位分支"
            else -> c.optString("active_regime")
        }
        val recRev = c.optBoolean("recommend_revision")

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(sevDotColor))
                Text(
                    text = if (group.checksAsc.size > 1) "第 $seq 次快检" else "周中快检",
                    style = PicoTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    color = Color(0xFF8E8E99),
                )
                if (checkTime.isNotBlank()) {
                    FrontKickerSeparator()
                    Text(
                        text = checkTime,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                        color = Color(0xFF8E8E99),
                    )
                }
                if (regime.isNotBlank()) {
                    FrontKickerSeparator()
                    Text("当前落位：$regime", style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp), color = Color(0xFF8E8E99))
                }
                FrontKickerSeparator()
                Text(
                    text = if (recRev) "建议更新推演" else "维持原预案",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                    color = if (recRev) EdJudgeTitle else Color(0xFF8E8E99),
                )
            }

            Text(
                text = sevText,
                style = PicoTheme.typography.headlineMedium.copy(fontSize = 36.sp, fontWeight = FontWeight.Bold),
                color = sevHeadlineColor,
            )

            Box(modifier = Modifier.widthIn(max = 700.dp)) {
                FormattedProseText(
                    text = cleanReadableProse(c.optString("summary", "周中盘中巡检已完成")),
                    fontSizeSp = 15.5f,
                    lineHeightSp = 26.5f,
                    color = Color(0xFFE6E6EC),
                )
            }

            val userNote = c.optString("user_note").trim()
            if (userNote.isNotBlank()) {
                Text(
                    text = "巡检备注：$userNote",
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                    color = Color(0xFF9A9AA5),
                )
            }

            val curPx = c.optDoubleOrNull("current_price")
            val pctSince = c.optDoubleOrNull("pct_since_pred")
            val pctCol = when {
                pctSince == null -> Color(0xFFF5F5F7)
                pctSince > 0.0001 -> EdUpValue
                pctSince < -0.0001 -> EdDownValue
                else -> Color(0xFFF5F5F7)
            }
            val distSup = if (curPx != null && curPx > 0 && refSup != null && refSup > 0) {
                "距支撑 ${fmtSignedPct(((refSup - curPx) / curPx) * 100.0)}"
            } else ""
            val distRes = if (curPx != null && curPx > 0 && refRes != null && refRes > 0) {
                "距压力 ${fmtSignedPct(((refRes - curPx) / curPx) * 100.0)}"
            } else ""
            val corridorSub = listOf(distSup, distRes).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "参考支撑 / 压力" }

            EditorialFrontFiguresRow(
                isSubRow = false,
                isStageStrip = false,
                k1 = "快检现价",
                v1 = buildColoredAnnotated(if (curPx != null) "¥${fmtPrice2(curPx)}" else "--", Color(0xFFF5F5F7)),
                s1 = "对照 v${anchorVer.optInt("version", 1)} 推演",
                k2 = "较推演涨跌",
                v2 = buildColoredAnnotated(fmtSignedPct(pctSince), pctCol),
                s2 = "盘中实时偏离",
                k3 = "支撑 / 压力",
                v3 = buildPairSlashAnnotated(
                    left = "¥${fmtPrice2(refSup)}",
                    leftColor = EdDownValue,
                    right = "¥${fmtPrice2(refRes)}",
                    rightColor = EdUpValue,
                ),
                s3 = corridorSub,
            )

            // `.ed-check-signals`: `支柱状态`
            val phList = jsonObjectList(c.optJSONArray("pillar_health"))
            if (phList.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "支柱状态",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                        color = Color(0xFF7C7C88),
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        phList.forEach { ph ->
                            val st = ph.optString("status", "INTACT").uppercase(Locale.US)
                            val (stTxt, stCol) = when (st) {
                                "BROKEN" -> "击穿" to EdBullTitle
                                "CHALLENGED" -> "承压" to EdJudgeTitle
                                else -> "完好" to EdBearTitle
                            }
                            val note = ph.optString("note").trim()
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .border(1.dp, Color(0x1CFFFFFF), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                BasicText(
                                    text = buildAnnotatedString {
                                        withStyle(SpanStyle(color = stCol, fontWeight = FontWeight.SemiBold)) {
                                            append("${ph.optString("pillar_id")} · $stTxt")
                                        }
                                        if (note.isNotBlank()) {
                                            withStyle(SpanStyle(color = Color(0xFFA8A8B4))) {
                                                append(" · $note")
                                            }
                                        }
                                    },
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // `.ed-check-signals`: `命中信号`
            val evTags = (jsonStringList(c.optJSONArray("price_alerts")) + jsonStringList(c.optJSONArray("matched_events")))
                .filter { it.isNotBlank() }
            if (evTags.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "命中信号",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                        color = Color(0xFF7C7C88),
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        evTags.forEach { ev -> OutlineEvTag(text = ev) }
                    }
                }
            }

            // `盘中怎么做`
            val ag = c.optJSONObject("action_guide")
            if (ag != null && ag.optString("label").isNotBlank()) {
                val pb = ag.optJSONObject("position_basis") ?: JSONObject()
                val shNum = pb.optInt("shares", 0)
                val sellNum = pb.optInt("sellable_shares", shNum)
                val lockNum = pb.optInt("t1_locked_shares", 0)
                val posMetaStr = if (shNum > 0) {
                    val lockPart = if (lockNum > 0) " (T+1锁${lockNum}股)" else ""
                    "持仓 ${shNum}股 · 可卖 ${sellNum}股$lockPart · 均价 ¥${fmtPrice2(pb.optDoubleOrNull("avg_cost"))} (${fmtSignedPct(pb.optDoubleOrNull("unrealized_pnl_pct"))})"
                } else "当前空仓 (0股)"

                OnlineMagSection(title = "盘中怎么做", subtitle = posMetaStr, extraTopPadding = 10.dp) {
                    OnlineLeftBorderDirective(
                        text = ag.optString("label"),
                        trailingTag = ag.optString("matched_playbook"),
                    )
                    val agDetail = cleanReadableProse(ag.optString("detail"))
                    if (agDetail.isNotBlank()) {
                        Box(modifier = Modifier.padding(start = 18.5.dp, top = 4.dp).widthIn(max = 700.dp)) {
                            FormattedProseText(text = agDetail, fontSizeSp = 14.5f, lineHeightSp = 25f, color = Color(0xFFC8C8D2))
                        }
                    }
                    if (recRev && p.optInt("id", 0) > 0) {
                        Box(modifier = Modifier.padding(start = 18.5.dp, top = 8.dp)) {
                            ReportPillBtn(label = "立即更新本周推演（生成新版）", emphasized = true, onClick = onTriggerRevise)
                        }
                    }
                }
            }

            // Collapsible fold `快检资讯材料`
            val mats = jsonObjectList(c.optJSONArray("materials"))
            if (mats.isNotEmpty()) {
                EditorialFoldSection(title = "快检资讯材料", meta = "${mats.size} 条") {
                    WebSourcesLedgerList(
                        items = mats,
                        prefix = "M",
                        defaultCat = "快检材料",
                        expandedRowIds = expandedMatIds,
                    )
                }
            }
        }
    }
}

// ============================================================================
// Terminal Macro Stage: 周末复盘 (`review`) — Multi-version + V3.2 Empirical Review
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
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFB4B4BF)))
                Text("周末复盘", style = PicoTheme.typography.labelMedium.copy(fontSize = 12.5.sp), color = Color(0xFF8E8E99))
                FrontKickerSeparator()
                Text(
                    text = if (!busyLabel.isNullOrBlank()) "正在拉取真实周 K 与周内公告复盘..." else "待执行",
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                    color = Color(0xFF8E8E99),
                )
            }
            Text(
                text = if (!busyLabel.isNullOrBlank()) "周末复盘中..." else "待收盘复盘",
                style = PicoTheme.typography.headlineMedium.copy(fontSize = 36.sp, fontWeight = FontWeight.Bold),
                color = Color(0xFFF5F5F7),
            )
            Box(modifier = Modifier.widthIn(max = 680.dp)) {
                Text(
                    text = "本周尚未生成终局复盘。周五 15:00 收盘后可执行复盘，系统将自动补抓周内公告与对标指数 K 线，核验 ATR 自适应命中率、超额 Alpha 与盘中止损路径，并提炼结构性反思纪律。",
                    style = PicoTheme.typography.bodyMediumMultiline.copy(fontSize = 15.5.sp, lineHeight = 26.sp),
                    color = Color(0xFFE6E6EC),
                )
            }
            if (p.optInt("id", 0) > 0) {
                Box(modifier = Modifier.padding(top = 6.dp)) {
                    ReportPillBtn(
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
    val corridorGeom = an.optJSONObject("corridor_geometry")
    val pathAudit = an.optJSONObject("path_audit")
    val atrTh = an.optJSONObject("atr_thresholds")
    val revOutcome = an.optJSONObject("revision_outcome")
    val isRevV32 = an.optString("review_engine_ver") == "zero_debt_v32"
    val isRevV3 = isRevV32 || isV3 || an.optString("architecture_ver") == "stresstest_v3" || popCal != null
    val actPct = rev.optDoubleOrNull("actual_pct")
    val alphaPct = rev.optDoubleOrNull("alpha_pct") ?: an.optDoubleOrNull("alpha_pct")
    val benchPct = rev.optDoubleOrNull("benchmark_pct") ?: an.optDoubleOrNull("benchmark_pct")
    val benchName = an.optString("benchmark_name").ifBlank { "基准指数" }
    val expandedFactIds = remember(p.optInt("id")) { mutableStateMapOf<String, Boolean>() }

    val perVerList = remember(an, versionsAsc) {
        val rawArr = jsonObjectList(an.optJSONArray("per_version_eval"))
        if (rawArr.isNotEmpty()) rawArr else versionsAsc
    }
    val hasMultiVer = perVerList.size > 1
    var revMode by remember(rev.optInt("id")) {
        mutableStateOf(if (hasMultiVer) "compare" else perVerList.firstOrNull()?.optInt("version", 1)?.toString() ?: "1")
    }

    val isCompare = revMode == "compare"
    val primaryAnchor = if (isRevV32) perVerList.firstOrNull() else perVerList.lastOrNull()
    val targetVer = if (isCompare) {
        primaryAnchor
    } else {
        perVerList.firstOrNull { it.optInt("version", 1).toString() == revMode } ?: primaryAnchor
    } ?: p

    val dirHit = if (isCompare) {
        rev.optInt("direction_hit", -1) == 1 || rev.optBoolean("direction_hit")
    } else {
        targetVer.optBoolean("direction_hit") || targetVer.optInt("direction_hit", 0) == 1
    }
    val rngHit = if (isCompare) {
        rev.optInt("range_hit", -1) == 1 || rev.optBoolean("range_hit")
    } else {
        targetVer.optBoolean("range_hit") || targetVer.optInt("range_hit", 0) == 1
    }
    val curPath = if (isCompare) pathAudit else (targetVer.optJSONObject("path_audit") ?: pathAudit)
    val whipsaw = curPath?.optBoolean("stop_whipsaw_risk") == true
    val headline = when {
        whipsaw && dirHit -> "方向命中 · 中途破位洗盘"
        dirHit && rngHit -> "方向与区间命中"
        dirHit && !rngHit -> "方向命中 · 区间越界"
        !dirHit && rngHit -> "区间命中"
        else -> "推演偏差"
    }
    val isCalmHit = dirHit && rngHit && !whipsaw
    val headlineCol = if (isCalmHit) Color(0xFFF5F5F7) else EdJudgeTitle
    val dotCol = if (isCalmHit) Color(0xFFB4B4BF) else EdJudgeRule

    val revTimeStr = fmtTimestampShort(rev.optString("created_at"))
    val scopeKickerTxt = if (hasMultiVer && isCompare) {
        val chain = perVerList.joinToString(" → ") { "v${it.optInt("version", 1)}" }
        "全周轨迹（$chain）"
    } else {
        val tv = targetVer.optInt("version", 1)
        "对照 v$tv ${if (tv == 1 && hasMultiVer) "初判" else "裁决"}（${targetVer.optString("lights_rating", "--")}）"
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotCol))
                Text("周末复盘", style = PicoTheme.typography.labelMedium.copy(fontSize = 12.5.sp), color = Color(0xFF8E8E99))
                if (revTimeStr.isNotBlank()) {
                    FrontKickerSeparator()
                    Text(revTimeStr, style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, fontFamily = FontFamily.Monospace), color = Color(0xFF8E8E99))
                }
                FrontKickerSeparator()
                Text(scopeKickerTxt, style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp), color = Color(0xFF8E8E99), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (hasMultiVer && isCompare && !revOutcome?.optString("label").isNullOrBlank()) {
                    FrontKickerSeparator()
                    Text(revOutcome!!.optString("label"), style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp), color = Color(0xFF8E8E99))
                }
            }

            if (hasMultiVer) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val modes = listOf("compare" to "对比") + perVerList.mapIndexed { idx, v ->
                        val vn = v.optInt("version", idx + 1).toString()
                        vn to "v$vn"
                    }
                    modes.forEach { (mKey, mLbl) ->
                        val sel = revMode == mKey
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (sel) Color(0x1AFFFFFF) else Color.Transparent)
                                .clickable { revMode = mKey }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = mLbl,
                                style = PicoTheme.typography.bodyTiny.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (sel) Color.White else Color(0xFF7C7C88),
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = headline,
            style = PicoTheme.typography.headlineMedium.copy(fontSize = 36.sp, fontWeight = FontWeight.Bold),
            color = headlineCol,
        )
    }

    val displayPct = if (isCompare) actPct else (targetVer.optDoubleOrNull("window_actual_pct") ?: actPct)
    val displayPctCol = when {
        displayPct == null -> Color(0xFFF5F5F7)
        displayPct > 0.0001 -> EdUpValue
        displayPct < -0.0001 -> EdDownValue
        else -> Color(0xFFF5F5F7)
    }
    val tvNum = targetVer.optInt("version", 1)
    val fig1Label = if (isCompare || tvNum == 1) "实盘周涨跌" else "v$tvNum 窗口实盘"
    val fig1Sub = if (isCompare || tvNum == 1) {
        if (alphaPct != null && benchPct != null) "超额 Alpha ${fmtSignedPct(alphaPct)}（$benchName ${fmtSignedPct(benchPct)}）"
        else "预期 ${fmtSignedPct(targetVer.optDoubleOrNull("expected_low_pct"))} ~ ${fmtSignedPct(targetVer.optDoubleOrNull("expected_high_pct"))}"
    } else "整周实盘 ${fmtSignedPct(actPct)}"

    val tSup = targetVer.optDoubleOrNull("support_price")
    val tRes = targetVer.optDoubleOrNull("resistance_price")
    val fig2Sub = "预期 ${fmtSignedPct(targetVer.optDoubleOrNull("expected_low_pct"))} ~ ${fmtSignedPct(targetVer.optDoubleOrNull("expected_high_pct"))}" +
        if (tSup != null && tRes != null) " · 走廊 ¥${fmtPrice2(tSup)}~¥${fmtPrice2(tRes)}" else ""

    val bullSc = rev.optDoubleOrNull("bull_score")?.roundToInt()?.toString() ?: "--"
    val bearSc = rev.optDoubleOrNull("bear_score")?.roundToInt()?.toString() ?: "--"
    val judgeSc = rev.optDoubleOrNull("judge_score")?.roundToInt()?.toString() ?: "--"
    val scoreSubStr = if (atrTh != null && (atrTh.optDoubleOrNull("daily_atr_pct") ?: 0.0) > 0.0) {
        "ATR 阈值 ±${atrTh.optString("dir_threshold_pct")}% · 震荡带 ±${atrTh.optString("sideways_band_pct")}%"
    } else "复盘客观打分"

    val fig3Key = when {
        isRevV32 -> "归因分类与走廊核验"
        isRevV3 -> "立论 / 压测 / 终裁评分"
        else -> "多 / 空 / 裁判评分"
    }
    val fig3Val = if (isRevV32) {
        buildColoredAnnotated(
            an.optString("attribution_label").ifBlank { an.optString("attribution_bucket", "客观实证归因") },
            Color(0xFFF5F5F7),
        )
    } else {
        buildTripletSlashAnnotated(bullSc, Color(0xFFF5F5F7), bearSc, Color(0xFFF5F5F7), judgeSc, Color(0xFFF5F5F7))
    }
    val fig3Sub = if (isRevV32 && !corridorGeom?.optString("label").isNullOrBlank()) {
        val wr = corridorGeom!!.opt("width_ratio")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
        corridorGeom.optString("label") + if (wr != null) " (${wr}x 历史波幅)" else ""
    } else scoreSubStr

    Column(modifier = Modifier.fillMaxWidth()) {
        EditorialFrontFiguresRow(
            isSubRow = false,
            isStageStrip = false,
            k1 = fig1Label,
            v1 = buildColoredAnnotated(fmtSignedPct(displayPct), displayPctCol),
            s1 = fig1Sub,
            k2 = "实盘高低区间",
            v2 = if (rev.optDoubleOrNull("actual_low") != null && rev.optDoubleOrNull("actual_high") != null) {
                buildRangeAnnotated("¥${fmtPrice2(rev.optDoubleOrNull("actual_low"))}", "~", "¥${fmtPrice2(rev.optDoubleOrNull("actual_high"))}")
            } else buildColoredAnnotated("--", Color(0xFFF5F5F7)),
            s2 = fig2Sub,
            k3 = fig3Key,
            v3 = fig3Val,
            s3 = fig3Sub,
        )

        if (popCal != null && popCal.optDoubleOrNull("brier_score") != null) {
            val erPre = popCal.optDoubleOrNull("expected_return_pct")
            val erErr = popCal.optDoubleOrNull("er_error_pct")
            val erSub = if (erPre != null) {
                "事前期望 ${fmtSignedPct(erPre)}" + if (erErr != null) " · 偏差 ${fmtSignedPct(erErr)}" else ""
            } else "三态后验概率核验"

            val priorBrier = popCal.optDoubleOrNull("prior_brier_score")
            val deltaBrier = popCal.optDoubleOrNull("delta_brier")
            val brierSub = if (priorBrier != null && deltaBrier != null) {
                String.format(Locale.US, "基准 %.3f · Δ %+.3f", priorBrier, deltaBrier)
            } else "0 为完美校准 · 越低越准"

            EditorialFrontFiguresRow(
                isSubRow = true,
                isStageStrip = false,
                k1 = "实盘兑现分支",
                v1 = buildColoredAnnotated(
                    popCal.optString("realized_regime_label").ifBlank { popCal.optString("realized_regime", "--") },
                    Color(0xFFF5F5F7),
                ),
                s1 = popCal.optString("calibration_label").ifBlank { "三态分支落位" },
                k2 = "兑现分支事前赋权",
                v2 = buildColoredAnnotated("${popCal.optString("realized_branch_prob_pct", "--")}%", Color(0xFFF5F5F7)),
                s2 = erSub,
                k3 = "三态 Brier 校准分",
                v3 = buildColoredAnnotated(String.format(Locale.US, "%.3f", popCal.optDouble("brier_score", 0.0)), Color(0xFFF5F5F7)),
                s3 = brierSub,
            )
        }
    }

    // Open-canvas `.ed-rev-compare-list`
    if (hasMultiVer && isCompare) {
        OnlineMagSection(
            title = "版本轨迹实盘对照",
            subtitle = revOutcome?.optString("label").orEmpty().ifBlank { "点击任意版本可切换单版核验视角" },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                perVerList.forEachIndexed { idx, it ->
                    EditorialHairline(EdHairlineSubtle)
                    val vn = it.optInt("version", idx + 1)
                    val vr = it.optString("lights_rating", "--")
                    val vrTone = AppColors.ratingTone(vr)
                    val vrCol = when (vrTone) {
                        "bull" -> EdBullTitle
                        "bear" -> EdBearTitle
                        else -> EdJudgeTitle
                    }
                    val wPct = it.optDoubleOrNull("window_actual_pct") ?: actPct
                    val wCol = when {
                        wPct == null -> Color(0xFFC8C8D2)
                        wPct > 0.0001 -> EdUpValue
                        wPct < -0.0001 -> EdDownValue
                        else -> Color(0xFFC8C8D2)
                    }
                    val dH = it.optBoolean("direction_hit") || it.optInt("direction_hit", 0) == 1
                    val rH = it.optBoolean("range_hit") || it.optInt("range_hit", 0) == 1
                    val hitStr = when {
                        dH && rH -> "方向与区间命中"
                        dH -> "方向命中 · 区间越界"
                        rH -> "区间命中"
                        else -> "未命中"
                    }
                    val dtShort = fmtTimestampShort(it.optString("created_at"))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { revMode = vn.toString() }
                            .padding(vertical = 13.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.width(128.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("v$vn", style = PicoTheme.typography.labelMedium.copy(fontSize = 13.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold), color = Color(0xFFE4E4EC))
                                Text(vr, style = PicoTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = vrCol)
                            }
                            if (dtShort.isNotBlank()) {
                                Text(dtShort, style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace), color = Color(0xFF656570))
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(
                                    text = "预期 ${fmtSignedPct(it.optDoubleOrNull("expected_low_pct"))} ~ ${fmtSignedPct(it.optDoubleOrNull("expected_high_pct"))}",
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.5.sp, fontFamily = FontFamily.Monospace),
                                    color = Color(0xFFC8C8D2),
                                )
                                BasicText(
                                    text = buildAnnotatedString {
                                        withStyle(SpanStyle(color = Color(0xFF6E6E79))) { append("窗口实盘 ") }
                                        withStyle(SpanStyle(color = wCol, fontWeight = FontWeight.Bold)) { append(fmtSignedPct(wPct)) }
                                    },
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.5.sp, fontFamily = FontFamily.Monospace),
                                )
                            }
                            val vSum = cleanReadableProse(it.optString("verdict_summary"))
                            if (vSum.isNotBlank()) {
                                Text(
                                    text = vSum,
                                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.5.sp),
                                    color = Color(0xFF858591),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Text(
                            text = hitStr,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = if (dH || rH) Color(0xFFE8E8EF) else Color(0xFF7C7C87),
                        )
                    }
                }
            }
        }
    }

    if (curPath != null && curPath.optString("code") != "NO_BARS" && curPath.optString("label").isNotBlank()) {
        val sub = if (tSup != null && tRes != null) "支撑 ¥${fmtPrice2(tSup)} · 压力 ¥${fmtPrice2(tRes)}" else ""
        OnlineMagSection(
            title = "路径与预案核验" + if (!isCompare && hasMultiVer) " · v$tvNum" else "",
            subtitle = sub,
        ) {
            OnlineLeftBorderDirective(text = curPath.optString("label"), isWarn = whipsaw)
            val pSum = curPath.optString("summary").trim()
            if (pSum.isNotBlank()) {
                Text(
                    text = pSum,
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 22.sp),
                    color = Color(0xFF9A9AA5),
                    modifier = Modifier.padding(start = 18.5.dp),
                )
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
                tone = if (oc == "TRUE_SURVIVAL" || oc == "TRUE_KILL") "ok" else "err",
            )
        }
        OnlineMagSection(title = "压测精准度复盘", subtitle = "对照实盘检验每根支柱压测结论：真金火炼 / 精准排雷 / 过度防卫误杀 / 漏检暗礁") {
            OnlineMagRowList(rows = rows)
        }
    }

    val memoryAudits = jsonObjectList(an.optJSONArray("memory_audits"))
        .filter { it.optString("verdict").isNotBlank() && !it.optString("verdict").equals("IRRELEVANT", ignoreCase = true) }
    if (memoryAudits.isNotEmpty()) {
        val rows = memoryAudits.map { aud ->
            val v = aud.optString("verdict").uppercase(Locale.US)
            val (vLabel, vTone) = when (v) {
                "VALIDATED" -> "验证有效 · 续期" to "ok"
                "FALSIFIED" -> "实盘证伪 · 淘汰" to "err"
                else -> "窗口期满 · 归档" to "warn"
            }
            val reason = aud.optString("reason").trim()
            val body = aud.optString("lesson") + if (reason.isNotBlank()) "（$reason）" else ""
            ParsedMagRow(
                mainLabel = vLabel,
                subLabel = aud.optString("category", "历史核查"),
                body = cleanReadableProse(body),
                tone = vTone,
            )
        }
        OnlineMagSection(title = "历史记忆反向审计", subtitle = "对照本周实盘验证续期或淘汰失效先验") {
            OnlineMagRowList(rows = rows)
        }
    }

    val lessons = jsonAnyList(rev.optJSONArray("lessons"))
    if (lessons.isNotEmpty()) {
        val rows = lessons.mapNotNull { ls ->
            when (ls) {
                is JSONObject -> {
                    val txt = ls.optString("lesson").ifBlank { ls.optString("text") }.trim()
                    if (txt.isEmpty()) null else {
                        val scopeStr = if (ls.optString("scope").equals("GLOBAL", true)) "全局" else "本股"
                        val regStr = ls.optString("regime_tag", "通用").takeIf { it != "通用" && it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        val tierStr = if (ls.optString("confidence_tier").equals("OBSERVATION", true)) "待观察" else "${ls.optInt("ttl_days", 60)}日有效"
                        ParsedMagRow(
                            mainLabel = ls.optString("category", "风控核查"),
                            subLabel = "$scopeStr$regStr · $tierStr",
                            body = cleanReadableProse(txt),
                            tone = "neutral",
                        )
                    }
                }
                else -> ls.toString().trim().takeIf { it.isNotEmpty() }?.let {
                    ParsedMagRow("风控核查", "本股 · 60日有效", cleanReadableProse(it), "neutral")
                }
            }
        }
        if (rows.isNotEmpty()) {
            OnlineMagSection(
                title = if (isRevV32) "新增个股错题实证卡 [H#]" else "新增盲区核查清单",
                subtitle = if (isRevV32) "通过三门物理锁准入 · 事实归档无方向性口诀 · 90日半衰期与 FIFO≤3 上限" else "仅注入裁判防漏查核对 · 不进入首轮多空事实池",
            ) {
                OnlineMagRowList(rows = rows)
            }
        }
    }

    val intraweekFacts = jsonObjectList(an.optJSONArray("intraweek_facts"))
    if (intraweekFacts.isNotEmpty()) {
        EditorialFoldSection(title = "周内增量核验事实", meta = "${intraweekFacts.size} 条") {
            WebSourcesLedgerList(
                items = intraweekFacts,
                prefix = "F",
                defaultCat = "周内事实",
                expandedRowIds = expandedFactIds,
            )
        }
    }
}

// ============================================================================
// Standalone Stage: 运行日志 (`__logs__`) — Open-Canvas Timeline
// ============================================================================
@Composable
private fun OnlineStageRunLogsView(
    runLogs: JSONArray,
    onBackToReport: () -> Unit,
) {
    EditorialChapterHead(
        title = "运行日志",
        countText = runLogs.length().toString(),
        toggleAllText = "← 返回报告",
        onToggleAll = onBackToReport,
    )

    if (runLogs.length() == 0) {
        Text(
            text = "当前推演记录未保存分步运行日志。",
            style = PicoTheme.typography.bodySmall,
            color = Color(0xFF7F7F8A),
        )
        return
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        for (i in 0 until runLogs.length()) {
            val lg = runLogs.optJSONObject(i) ?: continue
            if (i > 0) EditorialHairline(Color(0x0EFFFFFF))
            val isErr = lg.optString("step") == "error"
            val ts = lg.optString("ts").replace("T", " ").let {
                if (it.length >= 19) it.substring(11, 19) else it.takeLast(8)
            }
            val pct = lg.optInt("pct", -1)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = if (isErr) "✕" else "·",
                    style = PicoTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isErr) EdBullTitle else Color(0xFF6E6E79),
                    modifier = Modifier.width(12.dp),
                )
                Text(
                    text = ts.ifBlank { "--:--:--" },
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace),
                    color = Color(0xFF7A7A86),
                    modifier = Modifier.width(64.dp),
                )
                if (pct >= 0) {
                    Text(
                        text = String.format(Locale.US, "%3d%%", pct),
                        style = PicoTheme.typography.bodyTiny.copy(
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (isErr) EdBullTitle else Color(0xFFA0A0AC),
                        modifier = Modifier.width(42.dp),
                    )
                }
                Text(
                    text = lg.optString("message").ifBlank { lg.optString("label") },
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 20.sp),
                    color = if (isErr) EdBullTitle else Color(0xFFD9D9E1),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// ============================================================================
// Shared Editorial Building Blocks (`Report Editorial System v2` + `Navigation v5`)
// ============================================================================
private enum class ReportActionIconKind {
    BACK,
    MIDWEEK_CHECK,
    REVISE_DEBATE,
    WEEKEND_REVIEW,
    RUN_LOGS,
    DELETE_TRASH,
}

@Composable
private fun ReportCircleIconBtn(
    kind: ReportActionIconKind,
    activeLogHighlight: Boolean = false,
    warnStyle: Boolean = false,
    instantDown: Boolean = false,
    a11yLabel: String,
    onClick: () -> Unit,
) {
    val latestOnClick by rememberUpdatedState(onClick)
    val bg = when {
        activeLogHighlight -> Color(0xFFF5F5F7)
        warnStyle -> Color(0x16E25352)
        else -> Color(0x0DFFFFFF) // rgba(255, 255, 255, 0.05)
    }
    val borderCol = when {
        activeLogHighlight -> Color(0xFFF5F5F7)
        warnStyle -> Color(0x45E25352)
        else -> Color(0x1CFFFFFF) // rgba(255, 255, 255, 0.11)
    }
    val tint = when {
        activeLogHighlight -> Color(0xFF18181B)
        warnStyle -> Color(0xFFFDA4AF)
        else -> Color(0xCCF5F5F7)
    }

    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderCol, CircleShape)
            .subtleSpatialHover(scaleOnHover = 1.07f)
            .then(
                if (instantDown) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            latestOnClick()
                            waitForUpOrCancellation()?.consume()
                        }
                    }
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            )
            .semantics { contentDescription = a11yLabel },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(15.dp)) {
            val w = size.width
            val h = size.height
            val sw = 1.6.dp.toPx()
            when (kind) {
                ReportActionIconKind.BACK -> {
                    val p = Path().apply {
                        moveTo(w * 0.62f, h * 0.20f)
                        lineTo(w * 0.32f, h * 0.50f)
                        lineTo(w * 0.62f, h * 0.80f)
                    }
                    drawPath(p, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                ReportActionIconKind.MIDWEEK_CHECK -> {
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
                ReportActionIconKind.REVISE_DEBATE -> {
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
                ReportActionIconKind.WEEKEND_REVIEW -> {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(w * 0.20f, h * 0.18f),
                        size = Size(w * 0.60f, h * 0.72f),
                        cornerRadius = CornerRadius(1.7.dp.toPx(), 1.7.dp.toPx()),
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
                ReportActionIconKind.RUN_LOGS -> {
                    // Exact `>_` terminal prompt icon (`polyline 4 17 -> 10 11 -> 4 5` + `line 12 19 -> 20 19`)
                    val chevron = Path().apply {
                        moveTo(w * 0.16f, h * 0.24f)
                        lineTo(w * 0.44f, h * 0.48f)
                        lineTo(w * 0.16f, h * 0.72f)
                    }
                    drawPath(chevron, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawLine(tint, Offset(w * 0.52f, h * 0.78f), Offset(w * 0.86f, h * 0.78f), strokeWidth = sw, cap = StrokeCap.Round)
                }
                ReportActionIconKind.DELETE_TRASH -> {
                    drawLine(tint, Offset(w * 0.16f, h * 0.25f), Offset(w * 0.84f, h * 0.25f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.38f, h * 0.15f), Offset(w * 0.62f, h * 0.15f), strokeWidth = sw, cap = StrokeCap.Round)
                    val can = Path().apply {
                        moveTo(w * 0.24f, h * 0.27f)
                        lineTo(w * 0.29f, h * 0.84f)
                        lineTo(w * 0.71f, h * 0.84f)
                        lineTo(w * 0.76f, h * 0.27f)
                    }
                    drawPath(can, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

@Composable
private fun ReportPillBtn(
    label: String,
    emphasized: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    val bg = when {
        danger -> Color(0x38E5484D)
        emphasized -> Color(0xFFF2F2F7)
        else -> Color(0x14FFFFFF)
    }
    val fg = when {
        danger -> Color(0xFFFF9E9C)
        emphasized -> Color(0xFF18181B)
        else -> Color(0xFFEAEAF0)
    }
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, if (danger) Color(0x73E5484D) else Color(0x24FFFFFF), shape)
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun MacroTimelineNodeV5(
    title: String,
    subDate: String,
    active: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
) {
    val dotCol = when {
        active -> Color.White
        isPending -> Color(0x24FFFFFF)
        else -> Color(0x42FFFFFF)
    }
    val titleCol = when {
        active -> Color.White
        isPending -> Color(0xFF63636E)
        else -> Color(0xFF82828E)
    }
    val dateCol = if (active) Color(0xFF9E9EA9) else Color(0xFF5B5B65)

    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotCol),
            )
            Text(
                text = title,
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = titleCol,
                maxLines = 1,
            )
        }
        Text(
            text = subDate,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
            ),
            color = dateCol,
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
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(10.dp))
            .subtleSpatialHover()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!isNext) {
            Text(arrow, style = PicoTheme.typography.bodyMedium, color = Color(0xFF8E8E9A))
        }
        Text(meta, style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp), color = Color(0xFF7F7F8A))
        Text(
            text = title,
            style = PicoTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
            color = Color(0xFFF2F2F7),
        )
        if (isNext) {
            Text(arrow, style = PicoTheme.typography.bodyMedium, color = Color(0xFF8E8E9A))
        }
    }
}

@Composable
private fun FrontKickerSeparator() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(11.dp)
            .background(Color(0x29FFFFFF)),
    )
}

@Composable
private fun EditorialChapterHead(
    title: String,
    countText: String? = null,
    rightStat: String? = null,
    toggleAllText: String? = null,
    onToggleAll: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = PicoTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Color(0xFFF5F5F7),
            )
            if (!countText.isNullOrBlank()) {
                Text(
                    text = countText,
                    style = PicoTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0xFF6E6E79),
                    modifier = Modifier.padding(bottom = 1.5.dp),
                )
            }
        }

        when {
            !toggleAllText.isNullOrBlank() && onToggleAll != null -> {
                Text(
                    text = toggleAllText,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = Color(0xFF7F7F8A),
                    modifier = Modifier
                        .clickable(onClick = onToggleAll)
                        .padding(vertical = 4.dp),
                )
            }
            !rightStat.isNullOrBlank() -> {
                Text(
                    text = rightStat,
                    style = PicoTheme.typography.bodyTiny.copy(
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = Color(0xFF7F7F8A),
                )
            }
        }
    }
}

@Composable
private fun EditorialOpenSection(
    sectionTitle: String,
    sideTone: String? = null, // "bull" | "bear" | "judge" | null
    rightMeta: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val titleCol = when (sideTone) {
        "bull" -> EdBullTitle
        "bear" -> EdBearTitle
        "judge" -> EdJudgeTitle
        else -> Color(0xFFF5F5F7)
    }
    val dotCol = when (sideTone) {
        "bull" -> EdBullRule
        "bear" -> EdBearRule
        "judge" -> EdJudgeRule
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (dotCol != null) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotCol),
                        )
                    }
                    Text(
                        text = sectionTitle,
                        style = PicoTheme.typography.titleSmall.copy(
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = titleCol,
                    )
                }
                if (!rightMeta.isNullOrBlank()) {
                    Text(
                        text = rightMeta,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                        color = Color(0xFF7F7F8A),
                    )
                }
            }
            EditorialHairline(EdHairlineStrong)
        }
        content()
    }
}

@Composable
private fun EditorialThesisBanner(
    text: String,
    sideTone: String,
) {
    val ruleCol = when (sideTone) {
        "bull" -> EdBullRule
        "bear" -> EdBearRule
        "judge" -> EdJudgeRule
        else -> Color(0x3DFFFFFF)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .background(ruleCol),
        )
        Box(modifier = Modifier.weight(1f).widthIn(max = 720.dp)) {
            FormattedProseText(
                text = text,
                fontSizeSp = 15.5f,
                lineHeightSp = 26.5f,
                color = Color(0xFFF2F2F6),
            )
        }
    }
}

@Composable
private fun EditorialAuditStrip(
    keyLabel: String,
    text: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(Color(0x29FFFFFF)),
        )
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = keyLabel,
                style = PicoTheme.typography.bodyTiny.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = Color(0xFF8E8E99),
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = text,
                style = PicoTheme.typography.bodySmall.copy(
                    fontSize = 13.2.sp,
                    lineHeight = 21.5.sp,
                ),
                color = Color(0xFFB9B9C3),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun EditorialFrontFiguresRow(
    isSubRow: Boolean,
    isStageStrip: Boolean,
    k1: String,
    v1: AnnotatedString,
    s1: String,
    k2: String,
    v2: AnnotatedString,
    s2: String,
    k3: String,
    v3: AnnotatedString,
    s3: String,
) {
    val valSizeSp = if (isStageStrip) 22.5.sp else 25.sp
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isSubRow) {
            EditorialHairline(EdHairlineSubtle)
        } else if (isStageStrip) {
            EditorialHairline(EdHairlineMedium)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.Top,
        ) {
            EditorialFigureCell(
                k = k1,
                v = v1,
                s = s1,
                valueFontSize = valSizeSp,
                showLeftDivider = false,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            EditorialFigureCell(
                k = k2,
                v = v2,
                s = s2,
                valueFontSize = valSizeSp,
                showLeftDivider = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            EditorialFigureCell(
                k = k3,
                v = v3,
                s = s3,
                valueFontSize = valSizeSp,
                showLeftDivider = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }

        if (isStageStrip) {
            EditorialHairline(EdHairlineMedium)
        }
    }
}

@Composable
private fun EditorialFigureCell(
    k: String,
    v: AnnotatedString,
    s: String,
    valueFontSize: androidx.compose.ui.unit.TextUnit,
    showLeftDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier) {
        if (showLeftDivider) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(EdHairlineSubtle),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(
                    start = if (showLeftDivider) 22.dp else 0.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = k,
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                color = Color(0xFF8A8A95),
                maxLines = 1,
            )
            BasicText(
                text = v,
                style = PicoTheme.typography.titleLarge.copy(
                    fontSize = valueFontSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFFF5F5F7),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (s.isNotBlank()) {
                Text(
                    text = s,
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                    color = Color(0xFF7A7A85),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PriorVerticalRateCell(
    label: String,
    value: String,
    valueColor: Color,
    showLeftDivider: Boolean,
) {
    Row(
        modifier = Modifier.height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showLeftDivider) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(Color(0x14FFFFFF)),
            )
        }
        Column(
            modifier = Modifier.padding(
                start = if (showLeftDivider) 20.dp else 0.dp,
                end = 20.dp,
                top = 2.dp,
                bottom = 2.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                color = Color(0xFF848490),
                maxLines = 1,
            )
            Text(
                text = value,
                style = PicoTheme.typography.titleMedium.copy(
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = valueColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OnlineMagSection(
    title: String,
    subtitle: String,
    extraTopPadding: Dp = 6.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = extraTopPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                    color = Color(0xFF7F7F8A),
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
    trailingTag: String = "",
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .background(if (isWarn) EdJudgeRule else Color(0xFFF5F5F7))
        )
        BasicText(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = if (isWarn) EdJudgeTitle else Color.White, fontWeight = FontWeight.SemiBold)) {
                    append(text)
                }
                if (trailingTag.isNotBlank()) {
                    withStyle(SpanStyle(color = Color(0xFF8E8E99), fontSize = 12.5.sp, fontWeight = FontWeight.Medium)) {
                        append("   $trailingTag")
                    }
                }
            },
            style = PicoTheme.typography.bodyLargeMultiline.copy(
                fontSize = 17.5.sp,
                lineHeight = 27.sp,
                color = Color.White,
            ),
            modifier = Modifier.weight(1f).widthIn(max = 700.dp),
        )
    }
}

@Composable
private fun OnlineMagRowList(
    rows: List<ParsedMagRow>,
    sideColumnWidth: Dp = 146.dp,
    evLookup: Map<String, EvLookupEntry> = emptyMap(),
    onClickRef: (String) -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        rows.forEach { row ->
            EditorialHairline(EdHairlineSubtle)
            val labelCol = when (row.tone) {
                "up", "err" -> EdBullTitle
                "down", "ok" -> EdBearTitle
                "warn" -> EdJudgeTitle
                else -> Color(0xFFE4E4EC)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.width(sideColumnWidth),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = row.mainLabel,
                        style = PicoTheme.typography.labelLarge.copy(fontSize = 13.8.sp, fontWeight = FontWeight.Bold),
                        color = labelCol,
                        maxLines = 2,
                    )
                    if (row.subLabel.isNotBlank()) {
                        Text(
                            text = row.subLabel,
                            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp),
                            color = Color(0xFF7C7C88),
                            maxLines = 2,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (row.body.isNotBlank()) {
                        FormattedProseText(text = row.body, fontSizeSp = 14f, lineHeightSp = 23.5f, color = Color(0xFFD9D9E1))
                    }
                    if (row.footnoteKey.isNotBlank() && row.footnoteVal.isNotBlank()) {
                        FootnoteKeyValueRow(keyLabel = row.footnoteKey, text = row.footnoteVal)
                    }
                    if (row.refs.isNotEmpty()) {
                        EvidenceRefPillsRow(refs = row.refs, evLookup = evLookup, onClickRef = onClickRef)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorialHairlineClaimsList(
    claims: List<ParsedClaimItem>,
    tone: String,
    defaultExpanded: Boolean,
    syncEpoch: Int,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        claims.forEachIndexed { idx, c ->
            EditorialHairlineClaimRow(
                index = idx + 1,
                item = c,
                tone = tone,
                defaultExpanded = defaultExpanded,
                syncEpoch = syncEpoch,
                evLookup = evLookup,
                onClickRef = onClickRef,
            )
        }
    }
}

@Composable
private fun EditorialHairlineClaimRow(
    index: Int,
    item: ParsedClaimItem,
    tone: String,
    defaultExpanded: Boolean,
    syncEpoch: Int,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    val hasDetail = item.evidence.isNotBlank() || item.disputeRows.isNotEmpty() || item.refs.isNotEmpty()
    var expanded by remember(syncEpoch, defaultExpanded) { mutableStateOf(defaultExpanded) }

    val numColor = when (tone) {
        "bull" -> EdBullNum
        "bear" -> EdBearNum
        "judge" -> EdJudgeNum
        else -> Color(0xFF6E6E79)
    }
    val metaText = item.rightMeta.ifBlank { item.conf?.let { "把握 $it%" }.orEmpty() }
    val metaColor = when (item.rightMetaTone) {
        "ok" -> EdDownValue
        "warn" -> EdJudgeNum
        "err" -> EdUpValue
        else -> Color(0xFF6E6E79)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (hasDetail) Modifier.clickable { expanded = !expanded } else Modifier)
                .padding(top = 15.dp, bottom = if (expanded && hasDetail) 8.dp else 15.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = String.format(Locale.US, "%02d", index),
                style = PicoTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = numColor,
                modifier = Modifier.width(22.dp),
            )

            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (item.kindTag.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .border(1.dp, EdHairlineStrong, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = item.kindTag,
                            style = PicoTheme.typography.bodyTiny.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = Color(0xFF8A8A95),
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = item.claim,
                    style = PicoTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color(0xFFF5F5F7),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (metaText.isNotBlank()) {
                    Text(
                        text = metaText,
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                        color = metaColor,
                        maxLines = 1,
                    )
                }
                if (hasDetail) {
                    Text(
                        text = if (expanded) "▴" else "▾",
                        style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
                        color = Color(0xFF6E6E79),
                    )
                }
            }
        }

        if (expanded && hasDetail) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 36.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                if (item.evidence.isNotBlank()) {
                    FormattedProseText(
                        text = item.evidence,
                        fontSizeSp = 14.2f,
                        lineHeightSp = 24.5f,
                        color = Color(0xFFD9D9E1),
                    )
                }
                if (item.disputeRows.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item.disputeRows.forEach { dr ->
                            val kCol = when (dr.keyTone) {
                                "bull" -> EdBullTitle
                                "bear" -> EdBearTitle
                                "judge" -> EdJudgeNum
                                else -> Color(0xFF8A8A96)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = dr.keyLabel,
                                    style = PicoTheme.typography.bodyTiny.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = kCol,
                                    modifier = Modifier.width(64.dp).padding(top = 3.dp),
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    FormattedProseText(
                                        text = dr.body,
                                        fontSizeSp = 14f,
                                        lineHeightSp = 23.5f,
                                        color = Color(0xFFD9D9E1),
                                    )
                                }
                            }
                        }
                    }
                }
                if (item.refs.isNotEmpty()) {
                    EvidenceRefPillsRow(refs = item.refs, evLookup = evLookup, onClickRef = onClickRef)
                }
            }
        }

        EditorialHairline(EdHairlineSubtle)
    }
}

@Composable
private fun V2OpenSideSection(
    tone: String,
    title: String,
    data: JSONObject?,
    isRound2: Boolean,
    defaultExpanded: Boolean,
    syncEpoch: Int,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    val meta = if (isRound2) {
        data?.opt("updated_confidence")?.toString()?.takeIf { it != "null" }?.let { "修正置信度 $it%" }
    } else {
        data?.opt("stance_strength")?.toString()?.takeIf { it != "null" }?.let { "立场强度 $it / 10" }
    }

    EditorialOpenSection(
        sectionTitle = title,
        sideTone = tone,
        rightMeta = meta,
    ) {
        if (data == null || data.length() == 0) {
            Text("暂无数据", style = PicoTheme.typography.bodySmall, color = Color(0xFF7F7F8A))
            return@EditorialOpenSection
        }

        val banner = cleanReadableProse(
            if (isRound2) data.optString("closing_statement") else data.optString("core_thesis")
        )
        if (banner.isNotBlank()) {
            EditorialThesisBanner(text = banner, sideTone = tone)
        }

        val claims = if (isRound2) {
            val out = ArrayList<ParsedClaimItem>()
            jsonObjectList(data.optJSONArray("rebuttals")).forEach { r ->
                val ca = r.optString("counter_argument")
                val rawRefs = jsonStringList(r.optJSONArray("evidence_refs"))
                out += ParsedClaimItem(
                    claim = r.optString("target_opponent_point", "反驳对方论点"),
                    evidence = cleanReadableProse(ca),
                    refs = rawRefs.ifEmpty { extractInlineRefs(ca) },
                    kindTag = "反驳",
                )
            }
            jsonObjectList(data.optJSONArray("answers_to_judge")).forEach { a ->
                val ans = a.optString("answer")
                out += ParsedClaimItem(
                    claim = a.optString("question", "回应裁判质证"),
                    evidence = cleanReadableProse(ans),
                    refs = extractInlineRefs(ans),
                    kindTag = "答质证",
                )
            }
            out
        } else {
            jsonObjectList(data.optJSONArray("points")).map { pt ->
                val rsn = pt.optString("reasoning")
                val rawRefs = jsonStringList(pt.optJSONArray("evidence_refs"))
                ParsedClaimItem(
                    claim = pt.optString("title", "核心论点"),
                    evidence = cleanReadableProse(rsn),
                    refs = rawRefs.ifEmpty { extractInlineRefs(rsn) },
                    conf = pt.opt("confidence")?.toString()?.toIntOrNull(),
                )
            }
        }

        if (claims.isNotEmpty()) {
            EditorialHairlineClaimsList(
                claims = claims,
                tone = tone,
                defaultExpanded = defaultExpanded,
                syncEpoch = syncEpoch,
                evLookup = evLookup,
                onClickRef = onClickRef,
            )
        }

        if (isRound2) {
            val concessions = jsonStringList(data.optJSONArray("concessions"))
            if (concessions.isNotEmpty()) {
                EditorialFoldSection(title = "坦承边界与让步 (${concessions.size})", meta = "") {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        concessions.forEach { c -> FootnoteKeyValueRow(keyLabel = "让步", text = cleanReadableProse(c)) }
                    }
                }
            }
        } else {
            val weakLink = data.optString("weak_link").trim()
            val highlights = jsonStringList(data.optJSONArray("search_highlights"))
            if (weakLink.isNotBlank() || highlights.isNotEmpty()) {
                EditorialFoldSection(title = "短板自省与联网检索依据", meta = "") {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (weakLink.isNotBlank()) FootnoteKeyValueRow(keyLabel = "自省短板", text = weakLink)
                        highlights.forEach { hl -> FootnoteKeyValueRow(keyLabel = "检索要点", text = hl) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorialQuestionBlock(
    title: String,
    sideTone: String,
    questions: List<String>,
) {
    val ruleCol = if (sideTone == "bull") EdBullRule else EdBearRule
    val headCol = if (sideTone == "bull") EdBullTitle else EdBearTitle
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .fillMaxHeight()
                .background(ruleCol),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = PicoTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold), color = headCol)
            questions.forEachIndexed { i, q ->
                Text(
                    text = "${i + 1}. $q",
                    style = PicoTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 23.sp),
                    color = Color(0xFFD9D9E1),
                )
            }
        }
    }
}

@Composable
private fun EditorialFoldSection(
    title: String,
    meta: String,
    initiallyOpen: Boolean = false,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = !open }
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = PicoTheme.typography.titleSmall.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (open) Color(0xFFF5F5F7) else Color(0xFFB8B8C2),
            )
            Text(
                text = if (meta.isNotBlank()) "$meta  ${if (open) "▴" else "▾"}" else (if (open) "▴" else "▾"),
                style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
                color = Color(0xFF7F7F8A),
            )
        }
        EditorialHairline(if (open) EdHairlineStrong else EdHairlineSubtle)
        if (open) {
            content()
        }
    }
}

@Composable
private fun WebSourcesLedgerList(
    items: List<JSONObject>,
    prefix: String,
    defaultCat: String,
    expandedRowIds: MutableMap<String, Boolean>,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        items.forEachIndexed { idx, w ->
            if (idx > 0) EditorialHairline(Color(0x0EFFFFFF))
            val rowId = if (prefix == "追证") "追证${idx + 1}" else "$prefix${idx + 1}"
            val isExp = expandedRowIds[rowId] == true
            val title = w.optString("title").ifBlank { w.optString("url", "外部参考来源") }
            val dt = w.optString("date")
            val site = w.optString("site").ifBlank { w.optString("source") }
            val snip = w.optString("snippet")
            val cat = w.optString("kind").ifBlank { w.optString("source_tier").ifBlank { defaultCat } }
            val combined = buildString {
                append(title)
                if (dt.isNotBlank()) append("  $dt")
                if (site.isNotBlank() && site != cat) append(" · $site")
                if (snip.isNotBlank() && snip != title) append("\n").append(snip)
            }
            LedgerEvidenceRow(
                idCode = rowId,
                category = cat,
                body = combined,
                expanded = isExp,
                onToggle = { expandedRowIds[rowId] = !isExp },
            )
        }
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
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = idCode,
            style = PicoTheme.typography.bodyTiny.copy(
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
            ),
            color = Color(0xFF9A9AA6),
            modifier = Modifier.width(56.dp),
            maxLines = 1,
        )
        Text(
            text = category,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp),
            color = Color(0xFF848490),
            modifier = Modifier.width(124.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = body,
            style = PicoTheme.typography.bodySmall.copy(fontSize = 13.8.sp, lineHeight = 22.sp),
            color = Color(0xFFD9D9E1),
            modifier = Modifier.weight(1f),
            maxLines = if (expanded) 45 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EvidenceRefPillsRow(
    refs: List<String>,
    evLookup: Map<String, EvLookupEntry>,
    onClickRef: (String) -> Unit,
) {
    val expandedTokens = remember(refs) {
        val out = LinkedHashSet<String>()
        refs.forEach { raw ->
            expandRefTokens(raw).forEach { tok ->
                if (tok.isNotBlank()) out.add(tok)
            }
        }
        out.take(9)
    }
    if (expandedTokens.isEmpty()) return

    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        expandedTokens.forEach { code ->
            val info = evLookup[code]
            val shortCat = info?.shortCategory.orEmpty()
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(5.dp))
                    .subtleSpatialHover()
                    .clickable { onClickRef(code) }
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                BasicText(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = Color(0xFFC2C2CE), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)) {
                            append(code)
                        }
                        if (shortCat.isNotBlank()) {
                            withStyle(SpanStyle(color = Color(0xFF7C7C88))) {
                                append(" $shortCat")
                            }
                        }
                    },
                    style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp, color = Color(0xFFC2C2CE)),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun OutlineEvTag(
    text: String,
    textColor: Color = Color(0xFFA8A8B4),
    borderColor: Color = Color(0x1AFFFFFF),
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .border(1.dp, borderColor, RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 2.5.dp),
    ) {
        Text(
            text = text,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.sp),
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun FootnoteKeyValueRow(
    keyLabel: String,
    text: String,
    keyColor: Color = Color(0xFF8E8E99),
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = keyLabel,
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = keyColor,
            modifier = Modifier.width(62.dp).padding(top = 2.dp),
        )
        Text(
            text = text,
            style = PicoTheme.typography.bodySmall.copy(fontSize = 13.2.sp, lineHeight = 21.5.sp),
            color = Color(0xFFB9B9C3),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ReportDataWarnBanner(failedSources: List<String>) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x1EF59E0B))
            .border(1.dp, Color(0x5CEAB308), RoundedCornerShape(10.dp))
            .padding(horizontal = 13.dp, vertical = 9.dp),
    ) {
        Text(
            text = "本次推演采集时有 ${failedSources.size} 项基础数据接口暂不可用（${failedSources.joinToString("、")}），相关维度未计入推演。",
            style = PicoTheme.typography.bodyTiny.copy(fontSize = 12.sp, lineHeight = 18.sp),
            color = Color(0xFFFDE68A),
        )
    }
}

@Composable
private fun FormattedProseText(
    text: String,
    fontSizeSp: Float = 14.2f,
    lineHeightSp: Float = 24f,
    color: Color = Color(0xFFD9D9E1),
) {
    val paragraphs = remember(text) {
        splitReadableParagraphs(text)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
    Column(
        modifier = Modifier.widthIn(max = 740.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        lines.forEach { raw ->
            when {
                raw == "---" || raw == "***" -> {
                    EditorialHairline(Color(0x14FFFFFF))
                }
                raw.startsWith("### ") || raw.startsWith("## ") || raw.startsWith("# ") -> {
                    val isH2 = raw.startsWith("## ") || raw.startsWith("# ")
                    val h = raw.trimStart('#', ' ').replace("**", "")
                    Text(
                        text = h,
                        style = PicoTheme.typography.titleSmall.copy(
                            fontSize = if (isH2) 16.sp else 14.8.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color(0xFFF5F5F7),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                raw.startsWith("> ") -> {
                    val q = raw.drop(2).replace("**", "")
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(Color(0x47FFFFFF)))
                        Text(
                            text = q,
                            style = PicoTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 23.sp),
                            color = Color(0xFFB4B4C0),
                        )
                    }
                }
                raw.startsWith("- ") || raw.startsWith("* ") -> {
                    val item = raw.drop(2).replace("**", "")
                    Text(
                        text = "•  $item",
                        style = PicoTheme.typography.bodySmall.copy(fontSize = 14.2.sp, lineHeight = 24.sp),
                        color = Color(0xFFD6D6DF),
                    )
                }
                else -> {
                    Text(
                        text = raw.replace("**", ""),
                        style = PicoTheme.typography.bodySmall.copy(fontSize = 14.2.sp, lineHeight = 24.5.sp),
                        color = Color(0xFFD6D6DF),
                    )
                }
            }
        }
    }
}

// ============================================================================
// AnnotatedString Builders & Pure Parsing Utilities (mirroring `app.js`)
// ============================================================================
private fun buildColoredAnnotated(text: String, color: Color): AnnotatedString =
    buildAnnotatedString {
        withStyle(SpanStyle(color = color)) { append(text) }
    }

private fun buildRangeAnnotated(left: String, sep: String, right: String): AnnotatedString =
    buildAnnotatedString {
        withStyle(SpanStyle(color = Color(0xFFF5F5F7))) { append(left) }
        withStyle(SpanStyle(color = Color(0xFF6A6A75), fontWeight = FontWeight.Normal)) { append(" $sep ") }
        withStyle(SpanStyle(color = Color(0xFFF5F5F7))) { append(right) }
    }

private fun buildPairSlashAnnotated(
    left: String,
    leftColor: Color,
    right: String,
    rightColor: Color,
): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = leftColor)) { append(left) }
    withStyle(SpanStyle(color = Color(0xFF6A6A75), fontWeight = FontWeight.Normal)) { append(" / ") }
    withStyle(SpanStyle(color = rightColor)) { append(right) }
}

private fun buildTripletSlashAnnotated(
    first: String,
    firstColor: Color,
    second: String,
    secondColor: Color,
    third: String,
    thirdColor: Color,
): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = firstColor)) { append(first) }
    withStyle(SpanStyle(color = Color(0xFF6A6A75), fontWeight = FontWeight.Normal)) { append(" / ") }
    withStyle(SpanStyle(color = secondColor)) { append(second) }
    withStyle(SpanStyle(color = Color(0xFF6A6A75), fontWeight = FontWeight.Normal)) { append(" / ") }
    withStyle(SpanStyle(color = thirdColor)) { append(third) }
}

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

private fun fmtTimestampFull16(raw: String?): String {
    val s = raw.orEmpty().trim().replace("T", " ")
    return if (s.length >= 16) s.substring(0, 16) else s
}

private fun extractShortWeekTag(weekStr: String): String {
    val m = Regex("""(\d{4})-W(\d{1,2})""", RegexOption.IGNORE_CASE).find(weekStr)
    if (m != null) {
        val yy = m.groupValues[1].takeLast(2)
        val ww = m.groupValues[2].padStart(2, '0')
        return "$yy-W$ww"
    }
    return weekStr.substringBefore(' ').substringBefore('(').substringBefore('（').trim()
}

private fun extractParenSubtitle(weekLabel: String): String {
    val m = Regex("""[（(]([^）)]+)[）)]""").find(weekLabel)
    return m?.groupValues?.getOrNull(1)?.trim().orEmpty()
}

private fun fmtSignedPct(v: Double?): String =
    if (v == null) "--" else String.format(Locale.US, "%+.2f%%", v)

private fun fmtPrice2(v: Double?): String =
    if (v == null) "--" else String.format(Locale.US, "%.2f", v)

private fun stripDisclaimer(raw: String): String =
    raw.replace(Regex("""[（(]\s*仅供[^）)]*参考[^）)]*[）)]"""), "")
        .replace(Regex("""（?注：以上[^）\n]*仅供参考[^）\n]*）?"""), "")
        .replace(Regex("""；?\s*仅供研究参考[，,]?不构成投资建议[。.]?"""), "")
        .replace(Regex("""本报告不构成投资建议[。！.]?"""), "")
        .trim()

private fun cleanReadableProse(raw: String): String =
    stripDisclaimer(raw)
        .replace("**", "")
        .replace("__", "")
        .trim()

private fun splitReadableParagraphs(raw: String): List<String> {
    val cleaned = cleanReadableProse(raw)
    if (cleaned.isEmpty()) return emptyList()
    val byNewline = cleaned.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
    if (byNewline.size > 1) return byNewline
    val splitRe = Regex("""(?<=[。；！？])\s*(?=(?:第[一二三四五六七八九十]+[，、:：]|其[一二三四五六七八九十]+[，、:：]|(?:首先|其次|再次|最后)[，、:：]|刚性纪律[：:，]|(?:节奏上|时间节奏上)))""")
    return cleaned.split(splitRe).map { it.trim() }.filter { it.isNotEmpty() }
}

private fun expandRefTokens(rawRef: String): List<String> {
    val inner = rawRef.trim().removePrefix("[").removeSuffix("]").trim()
    if (inner.isEmpty()) return emptyList()
    if (Regex("""^追证\d+(?:[/、,\s]+\d+)*$""").matches(inner)) {
        return inner.removePrefix("追证").split(Regex("""[/、,\s]+""")).filter { it.isNotBlank() }.map { "追证${it.trim()}" }
    }
    if (Regex("""^压测新证\d+(?:[/、,\s]+\d+)*$""").matches(inner)) {
        return inner.removePrefix("压测新证").split(Regex("""[/、,\s]+""")).filter { it.isNotBlank() }.map { "V${it.trim()}" }
    }
    val parts = inner.split(Regex("""[/、,\s]+""")).map { it.trim() }.filter { it.isNotEmpty() }
    val out = ArrayList<String>()
    for (p in parts) {
        when {
            Regex("""^(?:MEM\d+|[QTCFRMANWGVH]\d+|WEB\d+|追证\d+)$""", RegexOption.IGNORE_CASE).matches(p) ->
                out += p.uppercase(Locale.US).replace("追证", "追证")
            Regex("""^压测新证\d+$""").matches(p) ->
                out += "V${p.removePrefix("压测新证")}"
            else -> return listOf(inner)
        }
    }
    return out
}

private fun extractInlineRefs(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val found = LinkedHashSet<String>()
    Regex("""\[([^\]]{2,32})\]""").findAll(text).forEach { m ->
        val inner = m.groupValues[1].trim()
        val toks = expandRefTokens(inner)
        for (t in toks) {
            if (Regex("""^(?:MEM\d+|[QTCFRMANWGVH]\d+|WEB\d+|追证\d+)$""", RegexOption.IGNORE_CASE).matches(t)) {
                found.add(t)
            }
        }
    }
    return found.take(10)
}

private fun shortenEvidenceCategory(cat: String): String {
    val c = cat.trim()
    val map = mapOf(
        "周线结构与波动统计" to "周线统计",
        "多期财报与现金流" to "三季报现金流",
        "十大流通股东与机构持仓" to "十大股东",
        "卖方盈利预测与修正动量" to "盈利预测",
        "资产负债表风控指标" to "资产负债",
        "机构调研与一致预期" to "调研预期",
        "同行估值与相对强弱" to "同行估值",
        "大事提醒与财报排期" to "大事排期",
        "大股东增减持计划" to "股东增减持",
        "高管增减持明细" to "高管增减持",
        "风险排查-限售解禁" to "限售解禁",
        "两市成交额与涨跌广度" to "量能广度",
        "全球商品与宏观风向标" to "商品宏观",
        "热门概念题材资金流" to "题材资金",
        "股指期货升贴水基差" to "期指基差",
        "全市场两融杠杆水位" to "两融水位",
        "宏观利率与PMI景气" to "利率PMI",
    )
    return map[c] ?: if (c.length > 6) c.take(6) else c
}

private fun buildEvidenceLookupMap(p: JSONObject, isV3: Boolean): Map<String, EvLookupEntry> {
    val dp = p.optJSONObject("data_packet") ?: JSONObject()
    val stress = p.optJSONObject("stress_test") ?: JSONObject()
    val j1 = p.optJSONObject("judge_r1") ?: JSONObject()
    val out = HashMap<String, EvLookupEntry>()

    jsonObjectList(dp.optJSONArray("evidence_items")).forEach { ev ->
        val idKey = ev.optString("id").trim()
        if (idKey.isNotEmpty()) {
            val cat = ev.optString("category", "一手证据")
            out[idKey] = EvLookupEntry(
                id = idKey,
                category = cat,
                shortCategory = shortenEvidenceCategory(cat),
                text = ev.optString("text"),
                targetNode = "gather",
            )
        }
    }
    jsonObjectList(dp.optJSONArray("r1_web_items")).forEachIndexed { idx, w ->
        val idKey = "G${idx + 1}"
        if (!out.containsKey(idKey)) {
            out[idKey] = EvLookupEntry(
                id = idKey,
                category = w.optString("kind", "前置检索"),
                shortCategory = "前置检索",
                text = w.optString("title"),
                targetNode = "gather",
            )
        }
    }
    jsonObjectList(j1.optJSONArray("followup_web_sources")).forEachIndexed { idx, w ->
        val num = idx + 1
        val entry = EvLookupEntry(
            id = "追证$num",
            category = "一审争议追证",
            shortCategory = "争议追证",
            text = w.optString("title"),
            targetNode = "judge_r1",
        )
        out["追证$num"] = entry
        out["F_FOLLOW_$num"] = entry
    }
    val vWeb = jsonObjectList(dp.optJSONArray("v_web_items"))
        .ifEmpty { jsonObjectList(stress.optJSONArray("v_web_items")) }
    vWeb.forEachIndexed { idx, w ->
        val num = idx + 1
        val idKey = "V$num"
        val entry = EvLookupEntry(
            id = idKey,
            category = w.optString("kind", "压测核查"),
            shortCategory = "压测新证",
            text = w.optString("title"),
            targetNode = if (isV3) "stress" else "gather",
        )
        out[idKey] = entry
        out["压测新证$num"] = entry
    }
    return out
}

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
        val txt = cleanReadableProse(raw)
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
        val txt = cleanReadableProse(raw)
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
    val text = cleanReadableProse(rawTrigger)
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
    val text = cleanReadableProse(rawWatch)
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

private fun stripInlineBrackets(raw: String): String =
    raw.replace(Regex("""\[(?:MEM\d+|[QTCFRMANWGVH]\d+|WEB\d+|(?:追证|压测新证)[\d/、,\s]+|[QTCFRMANWGVH]\d+(?:[/、,\s]+[QTCFRMANWGVH]\d+)+)\]"""), "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()

private fun extractVerdictClaimsList(verdictObj: JSONObject): List<ParsedClaimItem> {
    val vp = jsonObjectList(verdictObj.optJSONArray("verdict_points"))
    if (vp.isNotEmpty()) {
        return vp.mapNotNull { pt ->
            val title = stripInlineBrackets(cleanReadableProse(pt.optString("title")))
            val reasoning = cleanReadableProse(pt.optString("reasoning"))
            if (title.isBlank() && reasoning.isBlank()) null
            else {
                val rawRefs = jsonStringList(pt.optJSONArray("evidence_refs"))
                ParsedClaimItem(
                    claim = title.ifBlank { "核心裁定" },
                    evidence = reasoning,
                    refs = rawRefs.ifEmpty { extractInlineRefs(pt.optString("reasoning")) },
                )
            }
        }
    }
    val kd = jsonObjectList(verdictObj.optJSONArray("key_drivers"))
    if (kd.isNotEmpty()) {
        return kd.mapNotNull { pt ->
            val title = stripInlineBrackets(cleanReadableProse(pt.optString("point").ifBlank { pt.optString("title") }))
            val detail = cleanReadableProse(pt.optString("detail").ifBlank { pt.optString("reasoning") })
            if (title.isBlank() && detail.isBlank()) null
            else ParsedClaimItem(claim = title.ifBlank { "核心论据" }, evidence = detail, refs = extractInlineRefs(detail))
        }
    }
    val rationale = cleanReadableProse(verdictObj.optString("detailed_rationale"))
    if (rationale.isBlank()) return emptyList()
    val byNewline = rationale.split("\n")
        .map { it.trim().removePrefix("- ").removePrefix("* ") }
        .filter { it.length >= 6 }
    val segments = if (byNewline.size >= 2) {
        byNewline
    } else {
        rationale.split(Regex("""(?<=[。！？])""")).map { it.trim() }.filter { it.length >= 6 }
    }
    return segments.take(6).map { seg ->
        val refs = extractInlineRefs(seg)
        val cIdx = findSemanticColon(seg)
        if (cIdx in 2..28) {
            ParsedClaimItem(
                claim = stripInlineBrackets(seg.substring(0, cIdx).trim()),
                evidence = seg.substring(cIdx + 1).trim(),
                refs = refs,
            )
        } else {
            val cleanTitle = stripInlineBrackets(seg)
            ParsedClaimItem(
                claim = if (cleanTitle.length > 28) cleanTitle.take(26) + "…" else cleanTitle,
                evidence = if (cleanTitle.length > 28) seg else "",
                refs = refs,
            )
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
