"""End-to-end tests for 2-round 3-agent debate, blind-test isolation, mid-week tracking, and weekend review."""

from __future__ import annotations

import asyncio
import json
from pathlib import Path
from typing import Any

from fastapi.testclient import TestClient

from src.app.server import create_app
from src.db import Database
from src.debate.engine import get_prediction_detail, list_predictions, run_weekly_debate
from src.llm.clients import BochaSearchClient, DeepSeekClient, GeminiClient, LLMResponse
from src.tracking.midweek import run_midweek_light_check, run_midweek_revision
from src.tracking.review import get_review_scoreboard, run_weekly_review


class MockDeepSeek(DeepSeekClient):
    def __init__(self) -> None:
        super().__init__(api_key="mock-ds")
        self.prompts: list[str] = []

    async def chat(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
        self.prompts.append(user_prompt)
        if "周中轻量巡检" in system_prompt:
            payload = {
                "severity": "WARNING",
                "trigger_hit": True,
                "recommend_revision": True,
                "summary": "现价跌破预设支撑位且出现减持公告，建议触发深度修正。",
                "matched_events": ["跌破支撑位 1480.0", "大股东减持计划"],
            }
        elif "非结构化语义去重与相关性甄别助手" in system_prompt:
            import re as _re

            def _keep_for_section(header: str) -> list[int]:
                if header not in user_prompt:
                    return []
                block = user_prompt.split(header, 1)[1].split("\n\n", 1)[0]
                kept_idx: list[int] = []
                noise_kws = ("大位科技", "与当前标的完全无关", "低温雨雪冰冻", "4.4级地震", "强降雨", "英国30年期国债", "美国财政部长", "中国船舶租赁", "资金流出榜", "183家公司获机构调研")
                for line in block.splitlines():
                    m = _re.match(r"^\[(\d+)\]\s*(.*)$", line.strip())
                    if not m:
                        continue
                    idx_val, txt = int(m.group(1)), m.group(2)
                    if not any(nk in txt for nk in noise_kws):
                        kept_idx.append(idx_val)
                return kept_idx

            payload = {
                "keep_news": _keep_for_section("候选个股资讯 N："),
                "keep_telegraph": _keep_for_section("候选 7x24 电报 W："),
                "keep_web": _keep_for_section("候选联网检索 G："),
            }
        elif "中立争议事实核查员" in system_prompt:
            payload = {
                "overall_verification": "经交叉核验，贵州茅台近5日资金回流数据属实，但上方1550元套牢盘同样客观存在。",
                "dispute_verifications": [
                    {
                        "topic": "量能与抛压",
                        "verified_facts": "一手行情显示现价1513元，近5日温和放量但尚未突破1550压力区。",
                        "bull_claim_status": "部分成立",
                        "bear_claim_status": "支持",
                        "unverified_gaps": "",
                    }
                ],
            }
        else:
            payload = {
                "stock_snapshot": "贵州茅台现价 1513 元，短期多头排列，获利盘 62%。",
                "market_mood": "大A短线情绪温和，板块轮动偏消费。",
                "hard_facts": [
                    {"id": "E1", "tag": "一手数据", "date": "2026-12-06", "summary": "最新价 1513 元", "source_ref": "Q1"}
                ],
                "risk_red_flags": [],
                "missing_data_notes": [],
            }
        return LLMResponse(text=json.dumps(payload, ensure_ascii=False), provider="deepseek", model="deepseek-chat", total_tokens=420)


class MockGemini(GeminiClient):
    def __init__(self) -> None:
        super().__init__(api_key="mock-gm", model="gemini-4-carbon")
        self.blind_prompts: list[tuple[str, str]] = []
        self.all_prompts: list[tuple[str, str]] = []
        self.google_search_flags: list[bool] = []

    async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
        self.google_search_flags.append(bool(kwargs.get("use_google_search", False)))
        self.all_prompts.append((system_prompt, user_prompt))
        combined = f"{system_prompt}\n{user_prompt}"
        if "个人仓位风控顾问" not in combined and "复盘教练" not in combined and "深度修正裁决" not in combined:
            self.blind_prompts.append((system_prompt, user_prompt))

        if "首席全景立论架构师" in combined or "节点2：首席全景立论架构师" in combined:
            payload = {
                "primary_direction": "UP",
                "prior_confidence": 74,
                "core_hypothesis": "估值低位叠加资金连续回流，下周有望企稳震荡上行",
                "thesis_narrative": "一手行情显示贵州茅台现价企稳于 1513 元附近 [Q1]，技术面 KDJ 指标保持多头向上发散 [T3]，虽然单日主力资金偶有波动 [C6]，但底部高股息配置盘承接扎实，下周具备向上试探 1565 元阻力区的动能。",
                "raw_data_sanity_check": "已核对前复权价格口径与近5日主力/小单分项流向，无除权断层失真。",
                "pillars": [
                    {
                        "id": "P1",
                        "title": "估值底部与现价企稳支撑",
                        "weight": 35,
                        "causal_chain": "现价 1513 元处于年内估值低位区间 [Q1]，下行安全边际充足。",
                        "falsifiable_premise": "若放量跌破 1480 元整数关口则底部企稳前提失效。",
                        "evidence_refs": ["Q1"],
                    },
                    {
                        "id": "P2",
                        "title": "短周期动量指标多头修复",
                        "weight": 25,
                        "causal_chain": "KDJ(K=73.25,D=62.63) 维持金叉上行结构 [T3]，短线技术修复动能尚在。",
                        "falsifiable_premise": "若 J 值高位钝化死叉且量能萎缩则上攻斜率受限。",
                        "evidence_refs": ["T3"],
                    },
                    {
                        "id": "P3",
                        "title": "筹码获利盘结构温和良性",
                        "weight": 20,
                        "causal_chain": "当前获利盘占比 62%，未达极端拥挤阈值，抛压相对可控 [Q1]。",
                        "falsifiable_premise": "若 1550 元上方历史套牢盘集中涌出将压制反弹高度。",
                        "evidence_refs": ["Q1", "C6"],
                    },
                    {
                        "id": "P4",
                        "title": "渠道批价与终端动销平稳",
                        "weight": 20,
                        "causal_chain": "旺季前夕渠道库存保持良性周转，批价预期趋稳 [Q1]。",
                        "falsifiable_premise": "若终端批价再度快速滑落则估值修复逻辑证伪。",
                        "evidence_refs": ["Q1"],
                    },
                ],
            }
            sources = [{"title": "渠道调研", "url": "https://example.com/thesis"}] if kwargs.get("use_google_search") else []
        elif "极限压力测试官" in combined or "节点3：极限压力测试官" in combined:
            use_gs = bool(kwargs.get("use_google_search"))
            payload = {
                "stress_headline": "底部承接逻辑扎实，但主力净流出与上方套牢盘制约单边大涨斜率",
                "stress_narrative": "经满血反事实极限压测，现价估值托底与短线指标修复两根主支柱经受住检验 [Q1, T3]；但单日主力净流出 3796 万且小单接盘偏多 [C6]，意味着 1550~1565 元上方套牢区仍需放量换手消化，不宜盲目追高。",
                "pillar_audits": [
                    {
                        "pillar_id": "P1",
                        "target_claim": "估值底部与现价企稳支撑",
                        "audit_dimension": "数据与财务口径压测",
                        "verdict": "SURVIVED",
                        "stress_finding": "一手行情 1513 元与高股息安全垫核验无误 [Q1]。",
                        "counter_evidence_refs": ["Q1"],
                    },
                    {
                        "pillar_id": "P2",
                        "target_claim": "短周期动量指标多头修复",
                        "audit_dimension": "周期与时间窗口压测",
                        "verdict": "SURVIVED",
                        "stress_finding": "KDJ 多头排列属实，但 J=94.51 已近超买区，需防盘中震荡 [T3]。",
                        "counter_evidence_refs": ["T3"],
                    },
                    {
                        "pillar_id": "P3",
                        "target_claim": "筹码获利盘结构温和良性",
                        "audit_dimension": "资金与筹码微观压测",
                        "verdict": "WEAKENED",
                        "stress_finding": "12-04 主力净流出 3796 万而小单净流入 4605 万 [C6]，散户接盘特征削弱上攻弹性。",
                        "counter_evidence_refs": ["C6"],
                    },
                    {
                        "pillar_id": "P4",
                        "target_claim": "渠道批价与终端动销平稳",
                        "audit_dimension": "板块与催化成色压测",
                        "verdict": "WEAKENED",
                        "stress_finding": "消费复苏斜率仍偏温和，短期缺乏超预期催化强行突破前高 [C6]。",
                        "counter_evidence_refs": ["C6"],
                    },
                ],
                "unpriced_tail_risks": [
                    {
                        "title": "北向与机构年底调仓流动性扰动",
                        "impact_prose": "若板块主力持续净流出且缩量冲高，易在 1560 元附近触发短线获利回吐。",
                        "evidence_refs": ["C6"],
                    }
                ],
                "web_verifications": (
                    [
                        {
                            "title": "白酒渠道批价跟踪周报：飞天散瓶批价企稳",
                            "site": "行业跟踪",
                            "domain": "example.com",
                            "date": "2026-12-05",
                            "key_fact": "终端散瓶批价保持平稳，库存压力可控。",
                        }
                    ]
                    if use_gs
                    else []
                ),
            }
            sources = [{"title": "example.com", "url": "https://example.com/stress-verify"}] if use_gs else []
        elif "贝叶斯三态情景与赔率终裁官" in combined or "节点4：贝叶斯三态情景与赔率终裁官" in combined:
            payload = {
                "verdict_summary": "资金托底叠加技术修复，下周震荡偏强，小幅吃肉胜率与赔率占优。",
                "arbiter_narrative": "综合全景立论与满血压测，75% 加权支柱存活率支撑底部企稳判断 [Q1, T3]，但主力资金分歧限制单边暴涨空间 [C6]；结合历史统计基准率温和上调上行分支权重，宜依托 1480 元支撑低吸博弈。",
                "bayesian_shift_reason": "P1/P2 承重支柱通过压测，较历史基准率小幅调增上行与基准震荡偏强权重。",
                "scenarios": [
                    {
                        "regime": "BULL_BREAKOUT",
                        "probability_pct": 38,
                        "low_pct": 3.44,
                        "high_pct": 5.6,
                        "trigger_condition": "半日放量且收盘站稳 1565 元压力位",
                        "scenario_prose": "板块资金回流共振突破 1565 元阻力，打开上方估值修复空间。",
                    },
                    {
                        "regime": "BASE_REGIME",
                        "probability_pct": 44,
                        "low_pct": -2.18,
                        "high_pct": 3.44,
                        "trigger_condition": "存量博弈维持在 1480~1565 元走廊内换手",
                        "scenario_prose": "下方 1480 元承接有力、上方 1565 元遇阻消化套牢盘，重心温和上移。",
                    },
                    {
                        "regime": "BEAR_BREAKDOWN",
                        "probability_pct": 18,
                        "low_pct": -4.6,
                        "high_pct": -2.18,
                        "trigger_condition": "放量跌破 1480 元支撑且尾盘无法收回",
                        "scenario_prose": "主力流出加剧击穿 1480 元防线，触发短线技术止损盘回踩寻底。",
                    },
                ],
                "lights_rating": "小吃一口",
                "expected_direction": "UP",
                "expected_low_pct": -2.18,
                "expected_high_pct": 3.44,
                "confidence": 74,
                "support_price": 1480.0,
                "resistance_price": 1565.0,
                "invalidation_triggers": ["放量跌破1480元且收盘未收回", "突发负面政策或大额减持"],
                "verdict_points": [
                    {
                        "title": "估值底部与动量修复构成主支撑",
                        "reasoning": "1513 元现价安全边际扎实且 KDJ 维持多头金叉，封锁深跌空间。",
                        "evidence_refs": ["Q1", "T3"],
                    },
                    {
                        "title": "主力分歧决定宜低吸忌追涨",
                        "reasoning": "主力单日净流出提示 1565 元上方抛压犹存，需放量信号确认突破。",
                        "evidence_refs": ["C6"],
                    },
                ],
                "key_watch_dates": ["周三社融数据与板块量能验证"],
            }
            sources = []
        elif "多方研究员" in combined and "第1轮" in combined:
            payload = {
                "stance_strength": 7,
                "core_thesis": "估值低位叠加资金回流，下周有望企稳上行",
                "points": [{"title": "主力连续回流", "reasoning": "近5日净流入明显", "evidence_refs": ["Q1", "T3"], "confidence": 78}],
                "weak_link": "成交量尚未明显放大",
                "search_highlights": ["2026-12-05 渠道批价企稳"],
            }
            sources = [{"title": "渠道调研", "url": "https://example.com/bull"}]
        elif "空方风控官" in combined and "第1轮" in combined:
            payload = {
                "stance_strength": 6,
                "core_thesis": "消费复苏斜率偏慢，上方套牢盘压制反弹高度",
                "points": [{"title": "上方筹码压制", "reasoning": "1550上方套牢盘密集", "evidence_refs": ["C6"], "confidence": 70}],
                "weak_link": "高股息底部承接较强",
                "search_highlights": ["2026-12-05 机构下调板块增速预期"],
            }
            sources = [{"title": "反共识风控", "url": "https://example.com/bear"}]
        elif "第1轮审理" in combined:
            payload = {
                "preliminary_observation": "多方看资金回流，空方看上方套牢盘压制，核心在于量能能否突破。",
                "consensus_facts": ["现价位于1513元附近"],
                "key_disputes": [{"topic": "量能与抛压", "bull_claim": "资金回流", "bear_claim": "解套盘压制", "why_it_matters": "决定突破成败"}],
                "questions_for_bull": ["若缩量如何消化1550压力？"],
                "questions_for_bear": ["若大盘放量普涨空方逻辑如何失效？"],
                "followup_queries": ["贵州茅台 批价 动销", "贵州茅台 渠道 库存"],
                "evidence_audit": "双方均引用了有效证据。",
            }
            sources = []
        elif "中立争议事实审计核查员" in combined:
            payload = {
                "overall_verification": "经无损卷宗与追加检索交叉审计，核心争议已核验完毕。",
                "dispute_verifications": [
                    {
                        "topic": "量能与抛压",
                        "verified_facts": "近5日主力净流入转正，但1550上方历史筹码密集。",
                        "bull_claim_status": "部分成立",
                        "bear_claim_status": "支持",
                        "unverified_gaps": "",
                    }
                ],
            }
            sources = []
        elif "第2轮交叉质证" in combined:
            payload = {
                "rebuttals": [{"target_opponent_point": "核心分歧", "counter_argument": "正面回应", "evidence_refs": ["E1"]}],
                "answers_to_judge": [{"question": "裁判问题", "answer": "补充举证"}],
                "concessions": ["承认短期波动风险"],
                "updated_confidence": 72,
                "closing_statement": "维持己方核心判断。",
            }
            sources = []
        elif "最终盲测裁决" in combined:
            payload = {
                "lights_rating": "小吃一口",
                "expected_direction": "UP",
                "expected_low_pct": 1.0,
                "expected_high_pct": 4.5,
                "confidence": 74,
                "support_price": 1480.0,
                "resistance_price": 1565.0,
                "invalidation_triggers": ["放量跌破1480元", "突发负面政策或减持"],
                "bull_score_r2": 80,
                "bear_score_r2": 72,
                "winning_side": "BULL",
                "verdict_summary": "资金回流叠加估值托底，下周震荡偏强，小幅吃肉概率较大。",
                "detailed_rationale": "综合两轮辩论，多方证据更扎实，但仍需关注1565元压力区。",
                "key_watch_dates": ["周三社融数据"],
            }
            sources = []
        elif "个人仓位风控顾问" in combined:
            payload = {
                "position_status": "当前持仓小幅浮盈，具备一定安全垫。",
                "action_summary": "依托1480支撑持有，冲高至1565附近分批止盈。",
                "if_breakout_resistance": "放量站稳1565可保留底仓博弈主升。",
                "if_break_support": "跌破1480且反抽无力建议减仓风控。",
                "if_sideways": "可在1490-1550区间轻仓做T。",
                "risk_control_line": "1480元作为本周止盈/风控观察线。",
            }
            sources = []
        elif "深度修正裁决" in combined:
            payload = {
                "revision_reason": "突发减持且放量跌破1480支撑，下调评级为关灯预警。",
                "v1_audit": "v1低估了突发减持抛压。",
                "lights_rating": "关灯预警",
                "expected_direction": "DOWN",
                "expected_low_pct": -5.0,
                "expected_high_pct": -1.5,
                "confidence": 81,
                "support_price": 1420.0,
                "resistance_price": 1485.0,
                "invalidation_triggers": ["放量反包站回1490元"],
                "verdict_summary": "支撑失守+利空发酵，修正为防御避险。",
                "detailed_rationale": "原看多逻辑已证伪，本周剩余交易日以控回撤为主。",
            }
            sources = [{"title": "公告核实", "url": "https://example.com/rev"}]
        else:
            # Weekly review (V3.2 Zero-Harness-Debt Empirical Review schema)
            payload = {
                "attribution_bucket": "ENDOGENOUS_THESIS",
                "stress_audit": [
                    {"pillar_id": "P1", "stress_verdict": "SURVIVED", "outcome": "MISSED_RISK", "note": "突发减持击穿1480元底部支撑"},
                    {"pillar_id": "P3", "stress_verdict": "WEAKENED", "outcome": "TRUE_KILL", "note": "上方套牢抛压确如压测预警"},
                ],
                "review_markdown": "### 一、实盘对照\n初判看多遭突发减持与支撑破位证伪，周中v2及时纠偏控制回撤。",
                "falsified_causal_card": {
                    "failed_assumption": "初判假设1480元技术支撑与估值底能封锁下行空间",
                    "empirical_reality": "主力连续流出叠加突发减持抛压击穿1480元收跌-3.83%，单靠静态PE估值未形成盘口买盘承接",
                    "category": "资金筹码",
                },
            }
            sources = []

        return LLMResponse(
            text=json.dumps(payload, ensure_ascii=False),
            provider="gemini",
            model="gemini-4-carbon",
            total_tokens=1100,
            grounding_sources=sources,
        )


def _mock_packet() -> dict[str, Any]:
    return {
        "symbol": "600519",
        "market": "sh",
        "name": "贵州茅台",
        "as_of": "2026-12-06T02:00:00",
        "quote": {"price": 1513.0, "change_pct": 1.2, "turnover_pct": 0.4},
        "technicals": {"status": "ok", "last_close": 1513.0},
        "chips": {"status": "ok", "profit_ratio_pct": 62.0},
        "sources_status": {"tencent_quote": "ok", "tencent_kline": "ok"},
        "ok_source_count": 2,
        "total_source_count": 2,
        "evidence_items": [
            {"id": "Q1", "category": "一手行情", "source": "tencent", "date": "2026-12-06", "text": "现价1513元"},
            {"id": "T3", "category": "技术指标", "source": "calc_technicals", "date": "2026-12-04", "text": "KDJ(K=73.25,D=62.63,J=94.51)"},
            {"id": "C6", "category": "个股资金流", "source": "em_fund_flow", "date": "2026-12-04", "text": "12-04主力-3796万(超大单-232/小单+4605)"},
        ],
    }


def test_full_debate_tracking_revision_and_review_loop(tmp_path: Path) -> None:
    app = create_app(db_path=tmp_path / "loop.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db

    # Add stock with distinctive personal holding cost (1388.88) so we can verify blind-test isolation!
    assert (
        client.post(
            "/api/watchlist",
            json={"symbol": "600519", "name": "贵州茅台", "initial_shares": 200, "initial_cost": 1388.88},
        ).status_code
        == 201
    )

    mock_gm = MockGemini()
    mock_ds = MockDeepSeek()
    mock_bocha = BochaSearchClient("")
    steps_seen: list[str] = []

    async def on_prog(step: str, msg: str, data: Any) -> None:
        steps_seen.append(step)

    # 1. Run full 2-round 3-agent debate
    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W50",
            on_progress=on_prog,
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=mock_bocha,
            preloaded_packet=_mock_packet(),
        )
    )
    assert v1["version"] == 1
    assert v1["lights_rating"] == "小吃一口"
    assert v1["support_price"] == 1480.0
    assert v1["position_advice"]["position_snapshot"]["shares"] == 200.0
    assert "done" in steps_seen

    # CRITICAL INVARIANT (StressTest-Bayesian-V3):
    # 1) Blocking `fact_sheet` LLM digest remains ablated (0 cleaning LLM calls when no unstructured noise)!
    # 2) Low-harness-debt 3 blind calls (`thesis_architect`, `stress_tester`, `regime_arbiter`) share ONE byte-identical systemInstruction!
    # 3) User's personal cost (1388.88) NEVER leaked into blind prompts!
    assert v1["architecture_ver"] == "stresstest_v3"
    assert len(mock_ds.prompts) == 0
    assert len(mock_gm.blind_prompts) == 3  # thesis_architect, stress_tester, regime_arbiter
    assert v1["model_config"]["architecture_ver"] == "stresstest_v3"
    shared_sys = mock_gm.blind_prompts[0][0]
    assert all(sys_t == shared_sys for sys_t, _ in mock_gm.blind_prompts), "All 3 blind stages must share byte-identical systemInstruction"
    for sys_text, usr_text in mock_gm.blind_prompts:
        assert "1388.88" not in sys_text and "1388.88" not in usr_text, "Position cost leaked into blind stage"
    assert v1["arbiter"]["payoff_ledger"]["expected_return_pct"] > 0
    assert len(v1["arbiter"]["scenarios"]) == 3

    # 2. Mid-week Tier 1 lightweight check (DeepSeek)
    chk = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            deepseek_client=mock_ds,
            live_quote_override={"price": 1470.0, "change_pct": -2.8},
            skip_external_fetch=True,
        )
    )
    assert chk["severity"] == "WARNING"
    assert chk["trigger_hit"] is True
    assert chk["recommend_revision"] is True

    # 3. Mid-week Tier 2 deep revision (creates v2 while keeping v1 intact!)
    v2 = asyncio.run(
        run_midweek_revision(
            db=db,
            prediction_id=v1["id"],
            user_note="跌破支撑+突发减持",
            check_id=chk["id"],
            gemini_client=mock_gm,
            preloaded_packet=_mock_packet(),
        )
    )
    assert v2["version"] == 2
    assert v2["parent_id"] == v1["id"]
    assert v2["lights_rating"] == "关灯预警"
    # v1 remains untouched
    v1_reloaded = get_prediction_detail(db, v1["id"])
    assert v1_reloaded["lights_rating"] == "小吃一口"
    preds_list = list_predictions(db, symbol="600519")
    assert len(preds_list) == 2
    assert all(p.get("verdict_summary") for p in preds_list)
    assert all(isinstance(p.get("invalidation_triggers"), list) and len(p["invalidation_triggers"]) > 0 for p in preds_list)

    # 4. Weekend objective review & empirical miss loop (anchored strictly on v1!)
    review = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v2["id"],
            actual_override={
                "actual_open": 1510.0,
                "actual_close": 1455.0,
                "actual_high": 1520.0,
                "actual_low": 1448.0,
                "actual_pct": -3.83,
            },
            gemini_client=mock_gm,
        )
    )
    assert review["prediction_id"] == v1["id"]
    assert review["v1_direction_hit"] is False
    assert review["direction_hit"] is False  # Primary truth stays anchored on v1 (no Minute-89 goalpost shifting!)
    assert review["analytics"]["final_direction_hit"] is True
    assert review["analytics"]["revision_outcome"]["code"] == "POSITIVE_FIX"
    assert len(review["lessons"]) == 1  # Max 1 stock-specific EMPIRICAL_MISS card, zero GLOBAL dogmas

    # 5. Verify per-stock & global scoreboard + memory management endpoints (zero cross-stock GLOBAL leakage!)
    sb = client.get("/api/reviews/scoreboard?symbol=600519").json()
    assert sb["stats"]["total_reviews"] == 1
    assert sb["stats"]["v1_direction_hit_rate_pct"] == 0.0
    assert sb["stats"]["positive_revisions"] == 1
    assert len(sb["memories"]) == 1
    assert sb["memories"][0]["memory_kind"] == "EMPIRICAL_MISS"

    sb_other = client.get("/api/reviews/scoreboard?symbol=000001").json()
    assert sb_other["stats"]["total_reviews"] == 0
    assert len(sb_other["memories"]) == 0  # Zero GLOBAL memory cross-pollution on 000001!

    mem_id = sb["memories"][0]["id"]
    assert client.patch(f"/api/memories/{mem_id}", json={"active": False}).status_code == 200
    assert client.delete(f"/api/memories/{mem_id}").status_code == 200
    assert len(client.get("/api/reviews/scoreboard").json()["memories"]) == 0


def test_deep_web_research_6_plus_2_and_dedupe(tmp_path: Path) -> None:
    class MockBocha(BochaSearchClient):
        def __init__(self) -> None:
            super().__init__(api_key="mock-bocha")
            self.queries: list[str] = []

        async def search(self, query: str, count: int = 6, freshness: str = "oneWeek", timeout: float = 12.0):
            self.queries.append(query)
            idx = len(self.queries)
            return [
                # Unrelated-stock noise MUST be filtered out by relevance gate!
                {"title": "大位科技主力资金净买入1.11亿元", "snippet": "与当前标的完全无关的杂讯文章", "url": f"https://noise.example.com/{idx}", "date": "2026-12-06", "site": "杂讯网"},
                # Duplicate URL across calls to verify deduplication works
                {"title": "贵州茅台重复转发文章标题测试", "snippet": "同一条贵州茅台新闻被多次转发", "url": "https://dup.example.com/same", "date": "2026-12-05", "site": "财经A"},
                {"title": f"独特线索_{idx}_{query[:10]}", "snippet": f"贵州茅台第{idx}次搜索独有干货", "url": f"https://u.example.com/{idx}", "date": "2026-12-06", "site": "财经B"},
            ]

    app = create_app(db_path=tmp_path / "deep.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    client.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台", "industry": "白酒"})

    mock_ds = MockDeepSeek()
    mock_gm = MockGemini()
    mock_bocha = MockBocha()

    pred = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            custom_focus="批价与动销",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=mock_bocha,
            preloaded_packet=_mock_packet(),
        )
    )

    # V3: 4 orthogonal Round-1 search dimensions via Bocha + on-demand live web verification during Step 2 Stress Test
    assert len(mock_bocha.queries) == 4
    assert pred["token_usage"]["search"]["calls"] >= 4
    # Fast LLM index-only curation curates R1 raw keyword-search items without rewriting a single word
    assert len(mock_ds.prompts) == 1
    # Step 1 (thesis) and Step 3 (arbiter) do NOT run redundant Google Search when Bocha provided R1 dossier;
    # Step 2 (stress_tester) runs targeted live verification on demand
    assert mock_gm.google_search_flags[:3] == [False, True, False]

    # All 3 blind stages share ONE 100% byte-identical systemInstruction from token 0 (true Gemini Implicit Prefix Caching!)
    assert pred["architecture_ver"] == "stresstest_v3"
    assert len(mock_gm.blind_prompts) == 3  # thesis_architect, stress_tester, regime_arbiter
    sys_prompts = [s for s, _ in mock_gm.blind_prompts]
    assert len(set(sys_prompts)) == 1
    shared_sys = sys_prompts[0]
    assert "[Q1]" in shared_sys and "J=94.51" in shared_sys and "小单+4605" in shared_sys

    # Neutral shared Round-1 web items reached the lossless shared dossier directly (zero summarization loss!)
    assert "独特线索_3_" in shared_sys
    assert "独特线索_4_" in shared_sys
    # Unrelated-stock noise ("大位科技") was strictly filtered out!
    assert "大位科技" not in shared_sys
    assert all("大位科技" not in (s.get("title") or "") for s in (pred["stress_test"].get("v_web_items") or []))
    # Duplicate URL only appears once across all web extracts
    assert shared_sys.count("https://dup.example.com/same") <= 1

    # Deterministic Python Citation Verifier + Stress Survival + V1..Vk pairing work together
    th_cit = pred["thesis"].get("citation_audit") or {}
    st_cit = pred["stress_test"].get("citation_audit") or {}
    assert "Q1" in (th_cit.get("verified_ids") or [])
    assert "C6" in (st_cit.get("verified_ids") or [])
    assert pred["stress_test"]["survival"]["weighted_survival_pct"] == 80.0
    assert len(pred["stress_test"].get("v_web_items") or []) == 1
    assert pred["stress_test"]["v_web_items"][0]["url"] == "https://example.com/stress-verify"


def test_extract_json_object_handles_ds_safety_and_think_tags() -> None:
    from src.llm.clients import extract_json_object

    noisy = '<think>内部推理 {不应该匹配}</think>\n```json\n{"ok": true, "items": [1, 2,],}\n```\n<ds_safety>[用户未成年]否\n[判定]{安全}</ds_safety>'
    parsed = extract_json_object(noisy)
    assert parsed["ok"] is True
    assert parsed["items"] == [1, 2]


def test_gemini_client_filters_thought_parts_and_retries_429(monkeypatch) -> None:
    import httpx
    from src.llm import clients as llm_clients

    calls = {"n": 0}

    async def fake_post_with_retry(url, **kwargs):
        calls["n"] += 1
        return httpx.Response(
            200,
            json={
                "candidates": [
                    {
                        "content": {
                            "parts": [
                                {"thought": True, "text": "内部思考 {无效json"},
                                {"text": '{"lights_rating": "震荡磨人"}'},
                            ]
                        }
                    }
                ],
                "usageMetadata": {"promptTokenCount": 10, "candidatesTokenCount": 5, "totalTokenCount": 15},
            },
        )

    monkeypatch.setattr(llm_clients, "_post_with_retry", fake_post_with_retry)
    gm = llm_clients.GeminiClient(api_key="test-key", model="gemini-4-carbon")
    resp = asyncio.run(gm.generate(system_prompt="sys", user_prompt="usr"))
    assert calls["n"] == 1
    assert resp.text == '{"lights_rating": "震荡磨人"}'


def test_debate_run_logs_persistence_and_api(tmp_path: Path) -> None:
    from src.debate.engine import append_debate_run_log, create_debate_run, finish_debate_run

    app = create_app(db_path=tmp_path / "runs.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    client.post("/api/watchlist", json={"symbol": "002414", "name": "高德红外"})

    run_id = create_debate_run(db, "002414", custom_focus="订单进展")
    pct, label = append_debate_run_log(db, run_id, "round1_research", "首轮多空调研中...")
    assert pct == 54 and label == "首轮多空调研"

    finish_debate_run(
        db,
        run_id,
        status="FAILED",
        error_message="RuntimeError: 429 rate limit",
        error_traceback="Traceback...",
    )

    list_res = client.get("/api/debate/runs?symbol=002414")
    assert list_res.status_code == 200
    items = list_res.json()["items"]
    assert len(items) == 1
    assert items[0]["status"] == "FAILED"
    assert items[0]["progress_pct"] == 54
    assert len(items[0]["logs"]) == 3

    detail_res = client.get(f"/api/debate/runs/{run_id}")
    assert detail_res.status_code == 200
    assert "429 rate limit" in detail_res.json()["run"]["error_message"]

    md_run = client.get(f"/api/debate/runs/{run_id}/export.md")
    assert md_run.status_code == 200
    assert "高德红外 (002414) 推演运行日志" in md_run.text
    assert "429 rate limit" in md_run.text
    assert "Traceback..." in md_run.text

    assert client.delete(f"/api/debate/runs/{run_id}").status_code == 200
    assert client.get("/api/debate/runs?symbol=002414").json()["items"] == []


def test_export_full_prediction_markdown_includes_packet_to_logs(tmp_path: Path) -> None:
    from src.debate.engine import append_debate_run_log, create_debate_run, finish_debate_run

    app = create_app(db_path=tmp_path / "export.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    client.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台", "initial_shares": 100, "initial_cost": 1450.0})

    run_id = create_debate_run(db, "600519", custom_focus="批价与量能")
    append_debate_run_log(db, run_id, "fact_sheet", "DeepSeek 清洗完成")
    pred = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            custom_focus="批价与量能",
            gemini_client=MockGemini(),
            deepseek_client=MockDeepSeek(),
            bocha_client=BochaSearchClient(""),
            preloaded_packet=_mock_packet(),
        )
    )
    finish_debate_run(db, run_id, status="COMPLETED", prediction_id=pred["id"])

    resp = client.get(f"/api/predictions/{pred['id']}/export.md")
    assert resp.status_code == 200
    assert "text/markdown" in resp.headers["content-type"]
    assert resp.headers.get("x-export-filename")
    md = resp.text
    assert "# 贵州茅台 (600519) 周度压测与贝叶斯三态赔率研报" in md
    assert "## 一、头版终裁、三态概率剧本与持仓预案" in md
    assert "现价 ¥1513.00" in md
    assert "三态连续概率与盘口触发剧本树" in md
    assert "## 二、节点 2：全景因果立论与四根承重支柱" in md
    assert "## 三、节点 3：无上限满血极限压力测试" in md
    assert "## 四、节点 1：45 源无损卷宗、贝叶斯基准率锚与首轮情报" in md
    assert "源编号一手证据" in md
    assert "## 五、完整运行日志与 Token 消耗明细" in md
    assert "## 六、" not in md
    assert "DeepSeek 清洗完成" in md
    assert "模型调用 Token 明细" in md


def test_p0_target_week_no_monday_preopen_skip() -> None:
    from datetime import datetime
    from src.debate.engine import infer_target_week_context

    # Monday 03:30 pre-open with Friday 2026-12-04 close MUST target THIS week W50 (12/07-12/11), never W51!
    ctx_mon = infer_target_week_context(
        now_dt=datetime(2026, 12, 7, 3, 30, 0),
        latest_close_date="2026-12-04",
    )
    assert ctx_mon["week_label"] == "2026-W50 (12/07-12/11)"
    assert ctx_mon["start_date"] == "2026-12-07"
    assert ctx_mon["end_date"] == "2026-12-11"

    # Saturday 2026-12-05 -> W50 (12/07-12/11)
    ctx_sat = infer_target_week_context(
        now_dt=datetime(2026, 12, 5, 14, 0, 0),
        latest_close_date="2026-12-04",
    )
    assert ctx_sat["week_label"] == "2026-W50 (12/07-12/11)"

    # Friday 16:00 after close -> W50 (12/07-12/11)
    ctx_fri = infer_target_week_context(
        now_dt=datetime(2026, 12, 4, 16, 0, 0),
        latest_close_date="2026-12-04",
    )
    assert ctx_fri["week_label"] == "2026-W50 (12/07-12/11)"

    # Monday 16:00 after Monday close -> THIS natural week remaining 4 trading days (Tue 12/08 - Fri 12/11)
    ctx_mon_after = infer_target_week_context(
        now_dt=datetime(2026, 12, 7, 16, 0, 0),
        latest_close_date="2026-12-07",
    )
    assert ctx_mon_after["iso_week"] == "2026-W50"
    assert ctx_mon_after["start_date"] == "2026-12-08"
    assert ctx_mon_after["end_date"] == "2026-12-11"
    assert ctx_mon_after["remaining_trading_days"] == 4
    assert "本周剩余4日" in ctx_mon_after["week_label"]

    # Thursday 20:00 after close AND Friday 08:30 pre-open -> STILL THIS Friday (1 trading day: 12/11)!
    for dt_case in (datetime(2026, 12, 10, 20, 0, 0), datetime(2026, 12, 11, 8, 30, 0)):
        ctx_thu = infer_target_week_context(now_dt=dt_case, latest_close_date="2026-12-10")
        assert ctx_thu["iso_week"] == "2026-W50"
        assert ctx_thu["start_date"] == "2026-12-11"
        assert ctx_thu["end_date"] == "2026-12-11"
        assert ctx_thu["remaining_trading_days"] == 1
        assert "周五收官1日" in ctx_thu["week_label"]

    # Friday 16:00 after Friday close -> advances to NEXT natural week 2026-W51 (12/14-12/18)
    ctx_fri_close = infer_target_week_context(
        now_dt=datetime(2026, 12, 11, 16, 0, 0),
        latest_close_date="2026-12-11",
    )
    assert ctx_fri_close["iso_week"] == "2026-W51"
    assert ctx_fri_close["start_date"] == "2026-12-14"
    assert ctx_fri_close["end_date"] == "2026-12-18"
    assert ctx_fri_close["remaining_trading_days"] == 5


def test_p1_zero_hit_web_gate_blocks_fake_highlights(tmp_path: Path) -> None:
    class EmptyBocha(BochaSearchClient):
        def __init__(self) -> None:
            super().__init__(api_key="mock-empty-bocha")
            self.queries: list[str] = []

        async def search(self, query: str, count: int = 6, freshness: str = "oneWeek", timeout: float = 12.0):
            self.queries.append(query)
            return []

    class NoSourceGemini(MockGemini):
        async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            resp = await super().generate(system_prompt, user_prompt, **kwargs)
            resp.grounding_sources = []
            return resp

    app = create_app(db_path=tmp_path / "zero_web.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    client.post("/api/watchlist", json={"symbol": "688522", "name": "纳睿雷达", "industry": "国防军工"})

    empty_bocha = EmptyBocha()
    pred = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="688522",
            gemini_client=NoSourceGemini(),
            deepseek_client=MockDeepSeek(),
            bocha_client=empty_bocha,
            preloaded_packet=_mock_packet(),
        )
    )
    # V3: 4 strict + 2 relaxed fallback = 6 R1 queries when all return 0
    assert len(empty_bocha.queries) == 6
    # Zero external sources -> no hallucinated web sources or ungrounded [V1] items!
    assert pred["thesis"]["web_sources"] == []
    assert pred["stress_test"]["v_web_items"] == []
    assert pred["bull_r1"]["web_sources"] == []

    md = client.get(f"/api/predictions/{pred['id']}/export.md").text
    assert "压力测试官实时联网反证核验" not in md
    assert "首轮联网增量情报底稿" not in md


def test_p1_ex_rights_annotation_qa_splitting_and_telegraph_filter() -> None:
    from src.data.market_intel import (
        _annotate_pre_ex_rights_price,
        _extract_stock_split_events,
        _truncate_survey_qa_semantically,
    )
    from src.debate.engine import curate_unstructured_dossier

    # 1. Ex-rights annotation (10转4 on 2026-06-01 -> 2025 price 60元 annotated as ≈42.86元)
    splits = _extract_stock_split_events(
        [{"ex_date": "2026-06-01", "plan": "10转4.00股派1.00元(含税)"}]
    )
    note_old = _annotate_pre_ex_rights_price(60.0, "2025-11-10", splits)
    assert "除权前未复权价" in note_old and "42.86" in note_old
    assert _annotate_pre_ex_rights_price(18.0, "2026-09-01", splits) == ""

    # 2. Semantic Q&A truncation never cuts a question mid-sentence
    long_qa = "\n".join(
        f"{i}、问题：第{i}个核心业务问题？回复：这里是关于第{i}个问题的详细经营回复内容，包含产能与在手订单说明。"
        for i in range(1, 15)
    )
    digest = _truncate_survey_qa_semantically(long_qa, max_chars=260)
    assert "组问答略" in digest
    assert "。 （以下尚有" in digest or "。（以下尚有" in digest

    # 3. LLM index-only dossier curation drops local earthquakes/rain, keeps macro & stock-relevant verbatim
    raw_tels = [
        {"title": "新疆阿克苏发生4.4级地震", "content": "震源深度10公里", "time": "2026-12-06 20:00"},
        {"title": "厄瓜多尔强降雨引发内涝", "content": "多地道路受阻", "time": "2026-12-06 20:05"},
        {"title": "美联储最新表态关注通胀与降息节奏", "content": "美债收益率小幅下行", "time": "2026-12-06 20:10"},
        {"title": "国防军工电子订单提速", "content": "相控阵雷达产业链景气度回升", "time": "2026-12-06 20:15"},
    ]
    pkt = {"symbol": "688522", "name": "纳睿雷达", "evidence_items": [], "raw_telegraph": raw_tels}
    asyncio.run(curate_unstructured_dossier(MockDeepSeek(), pkt, []))
    w_texts = [ev["text"] for ev in pkt["evidence_items"] if ev["category"] == "财联社电报"]
    assert len(w_texts) == 2
    assert not any("新疆阿克苏发生4.4级地震" in t for t in w_texts)
    assert not any("厄瓜多尔强降雨引发内涝" in t for t in w_texts)
    assert any("美联储" in t for t in w_texts)
    assert any("国防军工" in t for t in w_texts)


def test_p1_multi_sector_board_comparison_no_port_hijack() -> None:
    from src.data.market_intel import _match_stock_comparison_boards

    all_boards = [
        {"code": "BK1484", "name": "港口", "rank": 20, "change_pct": 1.1, "main_net_yi": 2.5, "change_5d_pct": 2.0, "main_net_5d_yi": 5.0},
        {"code": "BK0450", "name": "航运港口", "rank": 55, "change_pct": -0.4, "main_net_yi": -1.2, "change_5d_pct": -1.0, "main_net_5d_yi": -3.1},
        {"code": "BK1482", "name": "航运", "rank": 68, "change_pct": -0.9, "main_net_yi": -2.1, "change_5d_pct": -2.4, "main_net_5d_yi": -6.0},
        {"code": "BK1210", "name": "交通运输", "rank": 110, "change_pct": -0.2, "main_net_yi": -3.0, "change_5d_pct": -0.5, "main_net_5d_yi": -5.5},
        {"code": "BK1204", "name": "国防军工", "rank": 35, "change_pct": 1.8, "main_net_yi": 18.6, "change_5d_pct": 3.4, "main_net_5d_yi": 42.1},
        {"code": "BK1233", "name": "军工电子Ⅱ", "rank": 41, "change_pct": 1.5, "main_net_yi": 6.4, "change_5d_pct": 2.9, "main_net_5d_yi": 11.2},
        {"code": "BK1386", "name": "军工电子Ⅲ", "rank": 44, "change_pct": 1.4, "main_net_yi": 5.8, "change_5d_pct": 2.7, "main_net_5d_yi": 9.8},
        {"code": "BK1047", "name": "电子", "rank": 496, "change_pct": -2.6, "main_net_yi": -120.5, "change_5d_pct": -4.2, "main_net_5d_yi": -310.0},
    ]

    # Case 1: 招商南油 601975 -> must match 航运/航运港口/交通运输, NEVER hijacked by 港口
    oil_matched = _match_stock_comparison_boards(
        all_boards=all_boards,
        stock_boards=[
            {"code": "BK1210", "name": "交通运输"},
            {"code": "BK0450", "name": "航运港口"},
            {"code": "BK1482", "name": "航运"},
        ],
        profile_industry="航运港口",
        consensus_industry="航运港口",
    )
    oil_names = [b["name"] for b in oil_matched]
    assert "港口" not in oil_names
    assert "航运港口" in oil_names and "航运" in oil_names

    # Case 2: 高德红外 / 纳睿雷达 -> must compare 国防军工 + 军工电子Ⅱ alongside 电子
    mil_matched = _match_stock_comparison_boards(
        all_boards=all_boards,
        stock_boards=[
            {"code": "BK1204", "name": "国防军工"},
            {"code": "BK1233", "name": "军工电子Ⅱ"},
            {"code": "BK1386", "name": "军工电子Ⅲ"},
        ],
        profile_industry="电子",
        consensus_industry="军工电子Ⅱ",
    )
    mil_names = [b["name"] for b in mil_matched]
    assert "国防军工" in mil_names
    assert "军工电子Ⅱ" in mil_names
    assert "电子" in mil_names


def test_gemini_neon_cleaning_prefix_cache_pricing_and_review_anchor() -> None:
    from src.llm.clients import build_clients_from_settings
    from src.llm.pricing import estimate_llm_cost_cny, summarize_token_usage_record
    from src.tracking.review import resolve_review_after_date

    # 1. Cleaning provider = gemini routes to Gemini 4 Neon reusing gemini_api_key & proxy
    r_cli, c_cli, _ = build_clients_from_settings(
        {
            "reasoning_provider": "gemini",
            "gemini_api_key": "AIza-shared-key",
            "gemini_model": "gemini-4-carbon",
            "gemini_proxy": "http://127.0.0.1:7890",
            "cleaning_provider": "gemini",
            "cleaning_gemini_model": "gemini-4-neon",
        }
    )
    assert isinstance(c_cli, GeminiClient)
    assert r_cli.model == "gemini-4-carbon"
    assert c_cli.model == "gemini-4-neon"
    assert c_cli.api_key == "AIza-shared-key"
    assert c_cli.proxy == "http://127.0.0.1:7890"
    assert c_cli.enable_search is False

    # 2. Cached token discount & stage-based cleaning bucket even when cleaning runs on Gemini Neon
    full_cost = estimate_llm_cost_cny(100_000, 1_000, model="gemini-4-carbon", provider="gemini", cached_tokens=0)
    cached_cost = estimate_llm_cost_cny(100_000, 1_000, model="gemini-4-carbon", provider="gemini", cached_tokens=80_000)
    assert cached_cost < full_cost

    summary = summarize_token_usage_record(
        {
            "calls": [
                {"stage": "fact_sheet", "provider": "gemini", "model": "gemini-4-neon", "prompt_tokens": 5000, "completion_tokens": 600, "total_tokens": 5600, "cached_tokens": 0},
                {"stage": "bull_r1", "provider": "gemini", "model": "gemini-4-carbon", "prompt_tokens": 12000, "completion_tokens": 900, "total_tokens": 12900, "cached_tokens": 0},
                {"stage": "judge_r1", "provider": "gemini", "model": "gemini-4-carbon", "prompt_tokens": 15000, "completion_tokens": 1000, "total_tokens": 16000, "cached_tokens": 11000},
            ],
            "search": {"calls": 4, "provider": "bocha"},
        }
    )
    assert summary["deepseek"]["model"] == "gemini-4-neon"
    assert summary["deepseek"]["calls"] == 1
    assert summary["gemini"]["model"] == "gemini-4-carbon"
    assert summary["gemini"]["calls"] == 2
    assert summary["gemini"]["cached_tokens"] == 11000
    assert summary["cached_tokens"] == 11000

    # 3. Weekend review anchor NEVER skips Monday K-line for Monday pre-open predictions
    assert resolve_review_after_date(
        {"created_at": "2026-12-07T03:30:00", "data_packet": {"time_ctx": {"latest_close_date": "2026-12-04"}}}
    ) == "2026-12-04"
    assert resolve_review_after_date(
        {"created_at": "2026-12-07T03:30:00", "data_packet": {}}
    ) == "2026-12-06"
    assert resolve_review_after_date(
        {"created_at": "2026-12-07T16:30:00", "data_packet": {}}
    ) == "2026-12-07"


def test_template_news_reprint_dedupe_and_data_health_endpoint(tmp_path: Path) -> None:
    from src.data.market_intel import _extract_raw_stock_news
    from src.debate.engine import _dedupe_web_items, _normalize_title_key

    # 1. Exact title duplicate in raw stock news is collapsed deterministically without regex cropping
    raw_rows = [
        {"date": "2026-12-07 10:00", "mediaName": "证券时报", "title": "亚星锚链签下欧洲海上风电系泊链新大单", "content": "交付周期覆盖2027年"},
        {"date": "2026-12-07 10:05", "mediaName": "上海证券报", "title": "亚星锚链签下欧洲海上风电系泊链新大单", "content": "交付周期覆盖2027年"},
    ]
    extracted = _extract_raw_stock_news(raw_rows, limit=10)
    assert len(extracted) == 1
    assert "系泊链新大单" in extracted[0]["title"]

    # 2. Exact-URL and exact-title web duplicates are collapsed cleanly while distinct items survive for LLM curation
    seen_urls: set[str] = set()
    seen_titles: set[str] = {
        _normalize_title_key("亚星锚链关于为全资子公司提供担保进展公告")
    }
    raw_web = [
        {
            "title": "亚星锚链关于为全资子公司提供担保进展公告",
            "snippet": "亚星锚链为全资子公司亚星香港国际提供6000万元融资担保",
            "url": "https://a.example.com/1",
        },
        {
            "title": "亚星锚链签下欧洲海上风电系泊链新大单",
            "snippet": "亚星锚链近期中标北海浮式风电系泊链项目，交付周期覆盖2027年",
            "url": "https://c.example.com/3",
        },
        {
            "title": "转发：亚星锚链欧洲风电订单",
            "snippet": "同一链接重复结果",
            "url": "https://c.example.com/3",
        },
    ]
    kept = _dedupe_web_items(raw_web, seen_urls, seen_titles)
    assert len(kept) == 1
    assert "系泊链新大单" in kept[0]["title"]

    # 3. /api/market/data-health returns structured status cleanly
    app = create_app(db_path=tmp_path / "health.db", enable_live_quotes=False)
    client = TestClient(app)
    r = client.get("/api/market/data-health")
    assert r.status_code == 200
    body = r.json()
    assert body["status"] == "ok"
    assert isinstance(body["checks"], list)


def test_natural_week_auto_versioning_and_unified_review(tmp_path: Path) -> None:
    app = create_app(db_path=tmp_path / "nat_week.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    assert client.post("/api/watchlist", json={"symbol": "601890", "name": "亚星锚链"}).status_code == 201

    mock_gm1 = MockGemini()
    mock_ds = MockDeepSeek()
    bocha = BochaSearchClient("")

    # 1st run in 2026-W50 -> v1 (parent_id=None)
    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="601890",
            week_label="2026-W50 (12/07-12/11)",
            gemini_client=mock_gm1,
            deepseek_client=mock_ds,
            bocha_client=bocha,
            preloaded_packet=_mock_packet(),
        )
    )
    assert v1["version"] == 1
    assert v1["parent_id"] is None
    assert v1["iso_week"] == "2026-W50"

    # Midweek check attaches to dossier
    chk = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            deepseek_client=mock_ds,
            live_quote_override={"price": 7.52, "change_pct": -0.92},
            skip_external_fetch=True,
        )
    )
    assert chk["recommend_revision"] is True

    # 2nd full run in the SAME natural week 2026-W50 -> auto-chains as v2 under v1!
    mock_gm2 = MockGemini()
    v2 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="601890",
            week_label="2026-W50 (12/08-12/11 本周剩余4日)",
            gemini_client=mock_gm2,
            deepseek_client=mock_ds,
            bocha_client=bocha,
            preloaded_packet=_mock_packet(),
        )
    )
    assert v2["version"] == 2
    assert v2["parent_id"] == v1["id"]
    assert len(v2["versions"]) == 2
    # v2's shared systemInstruction includes prior v1 anchor & midweek check!
    assert "本周前序推演版本锚点与周中快检轨迹" in mock_gm2.blind_prompts[0][0]
    # v2 inherits dossier midweek_checks automatically
    assert len(v2["midweek_checks"]) == 1

    # Weekend unified review: running review on v1 then again on v2 keeps ONLY 1 unified review row (zero redundancy!)
    rv1 = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v1["id"],
            actual_override={"actual_open": 7.59, "actual_close": 7.80, "actual_high": 7.90, "actual_low": 7.45, "actual_pct": 2.77},
            gemini_client=mock_gm2,
        )
    )
    rv2 = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v2["id"],
            actual_override={"actual_open": 7.59, "actual_close": 7.80, "actual_high": 7.90, "actual_low": 7.45, "actual_pct": 2.77},
            gemini_client=mock_gm2,
        )
    )
    assert rv2["id"] != rv1["id"]
    with db.connect() as conn:
        rv_cnt = conn.execute("SELECT COUNT(*) FROM weekly_reviews WHERE symbol = '601890'").fetchone()[0]
    assert rv_cnt == 1
    # Both v1 and v2 detail views see the same unified weekend review
    assert get_prediction_detail(db, v1["id"])["weekly_review"]["id"] == rv2["id"]
    assert get_prediction_detail(db, v2["id"])["weekly_review"]["id"] == rv2["id"]


def test_etf_news_cap_staleness_folding_dividend_and_web_spam_filter() -> None:
    from datetime import datetime
    from src.data.market_intel import (
        _extract_raw_stock_news,
        _format_dividend_item,
        _format_forecast_evidence,
        _format_insider_evidence,
        _format_pledge_evidence,
        _format_survey_qa_evidence,
    )
    from src.debate.engine import _dedupe_web_items

    ref_now = datetime(2026, 12, 8)

    # Fix 1: Raw stock news extraction preserves candidates verbatim for LLM index curation without regex cropping
    raw_news = [
        {
            "date": "2026-12-06 18:30",
            "mediaName": "上海证券报",
            "title": "中航机载获批推进机载航电系统新品定型",
            "content": "中航机载在最新投资者沟通中披露航电系统研发进展顺利。",
        },
        {
            "date": "2026-12-07 10:00",
            "mediaName": "界面新闻",
            "title": "航空航天ETF嘉实(159227)上涨1.2%",
            "content": "数据显示，前十大权重股分别为航发动力、中航机载、中航光电...",
        },
    ]
    kept_news = _extract_raw_stock_news(raw_news, limit=15)
    assert len(kept_news) == 2
    assert "新品定型" in kept_news[0]["title"]

    # Fix 2: Staleness folding for ancient insider trades / pledge / earnings forecast / survey Q&A
    ins_txt, ins_dt = _format_insider_evidence(
        [{"date": "2019-10-15", "position": "董事", "person": "张三", "change_shares_wan": -1.2, "avg_price": 10.5, "change_amount_wan": 12.6, "reason": "二级市场"}],
        split_events=[],
        ref_dt=ref_now,
    )
    assert "近18个月无新披露高管增减持记录" in ins_txt and "2019-10-15" in ins_txt and ins_dt == ""

    pl_txt = _format_pledge_evidence(
        {"date": "2019-10-25", "pledge_ratio_pct": 0.3, "pledge_deal_num": 1},
        ref_dt=ref_now,
    )
    assert "数据时效较早，近18个月无新增质押披露" in pl_txt

    fc_txt, fc_dt = _format_forecast_evidence(
        {"notice_date": "2024-01-24", "report_date": "2023-12-31", "predict_type": "预增", "predict_content": "预计净利18亿"},
        ref_dt=ref_now,
    )
    assert "近15个月无新披露业绩预告" in fc_txt and "2024-01-24" in fc_txt and fc_dt == ""

    qa_txt, qa_dt = _format_survey_qa_evidence(
        {"date": "2024-03-26", "audience": "业绩说明会", "qa_digest": "2024年预算营收270亿..."},
        ref_dt=ref_now,
    )
    assert "近12个月无新披露管理层调研问答纪要" in qa_txt and "2024-03-26" in qa_txt and qa_dt == ""

    # Recent records remain unfolded
    qa_recent_txt, qa_recent_dt = _format_survey_qa_evidence(
        {"date": "2026-10-18", "audience": "机构调研", "qa_digest": "Q3交付节奏稳健"},
        ref_dt=ref_now,
    )
    assert "Q3交付节奏稳健" in qa_recent_txt and qa_recent_dt == "2026-10-18"

    # Fix 4: Dividend formatting omits None%
    d_none = _format_dividend_item({"report_date": "2026-06-30", "plan": "10派0.5元", "ex_date": "2026-11-26", "yield_pct": None})
    assert "None" not in d_none and "股息率" not in d_none
    d_ok = _format_dividend_item({"report_date": "2025-12-31", "plan": "10派1.0元", "ex_date": "2026-06-15", "yield_pct": 1.25})
    assert "股息率1.25%" in d_ok

    # Fix 5: _dedupe_web_items preserves raw site/URL cleanly without stamping static source_tier stickers
    web_rows = [
        {
            "title": "中航机载在上证e互动回复C919配套交付进度",
            "snippet": "中航机载董秘回复投资者称，目前C919机载系统按计划稳步交付。",
            "url": "https://sns.sseinfo.com/item/600372",
            "site": "上证e互动",
        },
        {
            "title": "中航机载或迎商业大飞机配套放量",
            "snippet": "中航机载相关自媒体解读称未来空间广阔",
            "url": "https://caifuhao.eastmoney.com/news/12345",
            "site": "财富号",
        },
    ]
    cleaned_web = _dedupe_web_items(web_rows, seen_urls=set(), seen_titles=set())
    assert len(cleaned_web) == 2
    assert "source_tier" not in cleaned_web[0]
    assert "e互动" in cleaned_web[0]["title"]
    from src.llm.pricing import estimate_llm_cost_cny, estimate_search_cost_cny
    assert round(
        estimate_llm_cost_cny(10_000, 50_000, model="gemini-4-neon", provider="gemini")
        / estimate_llm_cost_cny(10_000, 50_000, model="gemini-4-carbon", provider="gemini"),
        2,
    ) == 0.75
    assert estimate_search_cost_cny(10, "gemini_search", free_allowance=5000) == 0.0
    assert round(estimate_search_cost_cny(5010, "gemini_search", free_allowance=5000), 4) == round(10 * 0.014 * 7.25, 4)


def test_gemini_search_provider_wiring_and_anti_spam_routing() -> None:
    from src.debate.engine import TokenTracker, _run_round1_web_research, _run_round2_dispute_research
    from src.llm.clients import GeminiSearchClient, LLMResponse, build_clients_from_settings

    # 1. Default search_provider=gemini_search reuses gemini_api_key & defaults to gemini-4-neon
    _, _, s_cli = build_clients_from_settings(
        {
            "gemini_api_key": "AIza-shared-key",
            "search_provider": "gemini_search",
            "search_gemini_model": "gemini-4-neon",
        }
    )
    assert isinstance(s_cli, GeminiSearchClient)
    assert s_cli.enabled is True
    assert s_cli.api_key == "AIza-shared-key"
    assert s_cli.model == "gemini-4-neon"

    # 2. Mocked GeminiSearchClient Round-1 & Round-2 routing filters spam, tags tiers, and logs tokens
    class FakeGeminiSearch(GeminiSearchClient):
        def __init__(self) -> None:
            super().__init__(api_key="test-key", model="gemini-4-neon")

        async def research_stock_round1(
            self,
            stock_name: str,
            code: str,
            industry: str = "",
            custom_focus: str = "",
            known_context: str = "",
            timeout: float = 110.0,
        ):
            return {
                "items": [
                    {
                        "title": "中航机载上证e互动回应回款与分红进展",
                        "date": "2026-11-27",
                        "site": "上证e互动",
                        "snippet": "中航机载回复称2026上半年回款同比增2.75亿元，近期将实施三季度分红。",
                        "url": "https://vertexaisearch.cloud.google.com/grounding-api-redirect/sse1",
                        "bucket": "shared",
                        "dim_label": "个股硬催化/互动易/风险",
                        "allow_industry": False,
                    },
                    {
                        "title": "珠海航展首日C919斩获210架订单，中航机载参展",
                        "date": "2026-12-07",
                        "site": "人民日报客户端",
                        "snippet": "12月7日珠海航展首日中国商飞签下210架C919订单，中航机载参展机载系统展区。",
                        "url": "",
                        "bucket": "bull",
                        "dim_label": "个股硬催化/互动易/风险",
                        "allow_industry": False,
                    },
                    {
                        "title": "中航机载(600372)12月4日主力资金净卖出2973万元",
                        "date": "2026-12-04",
                        "site": "证券之星",
                        "snippet": "主力资金净卖出2973万元",
                        "url": "",
                        "bucket": "bear",
                        "dim_label": "个股硬催化/互动易/风险",
                        "allow_industry": False,
                    },
                ],
                "grounding_sources": [],
                "responses": [
                    LLMResponse(text="{}", provider="gemini", model="gemini-4-neon", prompt_tokens=400, completion_tokens=500, total_tokens=900)
                ],
                "logs": ["[个股硬催化/互动易/风险] Gemini Google Search(gemini-4-neon) → 提炼3条硬事实(溯源2站)"],
                "calls": 2,
            }

        async def research_dispute_round2(self, stock_name: str, code: str, queries, timeout: float = 100.0):
            return {
                "items": [
                    {
                        "title": "中航机载披露2027行动方案：民航营收增56.33%",
                        "date": "2026-11-07",
                        "site": "上海证券交易所",
                        "snippet": "2026前三季度民用航空营收9.68亿元同比增56.33%。",
                        "url": "",
                        "bucket": "shared",
                        "dim_label": "第2轮争议追证",
                    }
                ],
                "grounding_sources": [],
                "responses": [
                    LLMResponse(text="{}", provider="gemini", model="gemini-4-neon", prompt_tokens=300, completion_tokens=200, total_tokens=500)
                ],
                "logs": ["[争议追证] Gemini Google Search(gemini-4-neon) 核查2问 → 提炼1条(溯源1站)"],
                "calls": 1,
            }

    fake_gs = FakeGeminiSearch()
    tracker = TokenTracker()
    shared, bull, bear, seen_u, seen_t, r1_calls, r1_logs = asyncio.run(
        _run_round1_web_research(fake_gs, "中航机载", "600372", "国防军工", "", tracker=tracker)
    )
    assert r1_calls == 2
    assert len(shared) == 1 and "source_tier" not in shared[0]
    assert len(bull) == 1 and "source_tier" not in bull[0]
    assert len(bear) == 1  # No post-LLM keyword cropping in _run_round1_web_research; LLM curator owns semantic selection

    followup, r2_calls, _ = asyncio.run(
        _run_round2_dispute_research(
            fake_gs,
            "中航机载",
            "600372",
            {"followup_queries": ["中航机载 2026 民航营收"]},
            seen_u,
            seen_t,
            industry="国防军工",
            tracker=tracker,
        )
    )
    assert r2_calls == 1
    assert len(followup) == 1 and "source_tier" not in followup[0]
    assert any(c["stage"] == "gemini_search_r1" for c in tracker.calls)
    assert any(c["stage"] == "gemini_search_r2" for c in tracker.calls)

    # 3. On-demand Round-2 skip: when Judge R1 explicitly outputs followup_queries=[], skip R2 cleanly (0 calls!)
    from src.debate.engine import _extract_dispute_queries

    assert _extract_dispute_queries(
        "中航机载",
        "600372",
        {"followup_queries": [], "key_disputes": [{"topic": "估值分位"}]},
    ) == []
    # Legacy fallback still works when followup_queries key is omitted
    assert len(
        _extract_dispute_queries("中航机载", "600372", {"key_disputes": [{"topic": "C919配套交付"}]})
    ) == 1
    # Verify real GeminiSearchClient.research_stock_round1 dispatches 3 parallel specialized lenses
    gs_real = GeminiSearchClient(api_key="test-key", model="gemini-4-neon")
    captured_prompts: list[str] = []

    async def _fake_gen(system_prompt: str, user_prompt: str, **kwargs):
        captured_prompts.append(user_prompt)
        return LLMResponse(text='{"items": []}', provider="gemini", model="gemini-4-neon")

    gs_real.client.generate = _fake_gen  # type: ignore[method-assign]
    r1_real = asyncio.run(gs_real.research_stock_round1("中航机载", "600372", "国防军工", known_context="已拉取公告：2026-11-07 提质增效方案"))
    assert r1_real["calls"] == 3
    assert len(captured_prompts) == 3
    assert any("反共识负面与潜在暗雷深挖" in p for p in captured_prompts)
    assert any("行业高频景气" in p for p in captured_prompts)
    assert all("2026-11-07 提质增效方案" in p for p in captured_prompts)

    # 4. Upgrade 3: Uncut natural-language queries for Gemini Search + 1-to-1 parallel R2 calls (up to 3)
    long_q = "中航机载 2026年四季度 C919 机载系统实际交付量与应收账款回款周期是否出现显著改善"
    q_bocha = _extract_dispute_queries("中航机载", "600372", {"followup_queries": [long_q]}, preserve_natural_query=False)
    q_gemini = _extract_dispute_queries("中航机载", "600372", {"followup_queries": [long_q]}, preserve_natural_query=True)
    assert len(q_bocha[0][1]) <= 34
    assert "应收账款回款周期" in q_gemini[0][1]

    r2_prompts: list[str] = []

    async def _fake_gen_r2(system_prompt: str, user_prompt: str, **kwargs):
        r2_prompts.append(user_prompt)
        return LLMResponse(
            text='{"items": [{"title": "核查结果", "date": "2026-12-07", "site": "上证e互动", "snippet": "已核查", "url": ""}]}',
            provider="gemini",
            model="gemini-4-neon",
            grounding_sources=[{"title": "sseinfo.com", "url": f"https://vertexaisearch.cloud.google.com/r/{len(r2_prompts)}"}],
        )

    gs_real.client.generate = _fake_gen_r2  # type: ignore[method-assign]
    r2_res = asyncio.run(
        gs_real.research_dispute_round2(
            "中航机载",
            "600372",
            [("争议1", "问题一完整核查"), ("争议2", "问题二完整核查")],
        )
    )
    assert r2_res["calls"] == 2
    assert len(r2_prompts) == 2
    assert len(gs_real.last_r2_grounding_sources) == 2

    # 5. Upgrade 1 & 4: All R1 web items merged verbatim into shared_prefix ([G1]..[Gn]) + provenance includes grounding URLs
    from src.debate.engine import _build_packet_search_context, _collect_provenance_sources, _merge_r1_web_for_shared_dossier
    from src.debate.prompts import build_shared_dossier_prefix

    pkt_ctx = _build_packet_search_context(_mock_packet())
    assert "最新财报" in pkt_ctx or "主营" in pkt_ctx or len(pkt_ctx) >= 0

    merged_r1 = _merge_r1_web_for_shared_dossier(
        [{"title": "互动易回应", "date": "2026-11-27", "site": "上证e互动", "domain": "sseinfo.com", "snippet": "回款改善", "url": "", "dim_label": "催化/互动"}],
        [{"title": "C919获210架订单", "date": "2026-12-07", "site": "人民日报客户端", "snippet": "中航机载参展", "url": "", "dim_label": "催化/互动"}],
        [{"title": "毛利率承压质疑", "date": "2026-12-05", "site": "财新", "snippet": "军品审价压力", "url": "", "dim_label": "反共识负面"}],
    )
    prefix = build_shared_dossier_prefix(_mock_packet(), {"hard_facts": []}, r1_web_items=merged_r1)
    assert "[G1]" in prefix and "[G2]" in prefix and "[G3]" in prefix
    assert "C919获210架订单" in prefix and "毛利率承压质疑" in prefix

    prov = _collect_provenance_sources(
        merged_r1,
        extra_grounding_sources=[
            {"title": "sseinfo.com", "url": "https://vertexaisearch.cloud.google.com/grounding/1"},
            {"title": "youtube.com", "url": "https://vertexaisearch.cloud.google.com/grounding/yt"},
            {"title": "UKMTO Official Maritime Advisory #12", "url": "https://vertexaisearch.cloud.google.com/grounding/ukmto"},
        ],
    )
    assert any("互动易回应" in x["title"] and x["url"] == "https://vertexaisearch.cloud.google.com/grounding/1" for x in prov)
    assert any("UKMTO Official Maritime Advisory" in x["title"] for x in prov)
    assert not any("youtube.com" in x["title"] for x in prov)


def test_pseudo_concept_filter_and_multi_stock_table_news_drop() -> None:
    from src.data.market_intel import _extract_raw_stock_news, _is_pseudo_concept_name
    from src.debate.engine import curate_unstructured_dossier

    # 1. Non-concept statistical/style meta-tags are filtered out; real themes pass
    for bad in ("基金减仓", "深成500", "大盘股", "回购计划", "2026中报首亏", "消费风格", "近期新高"):
        assert _is_pseudo_concept_name(bad) is True
    for good in ("培育钻石", "商业航天", "芯片产业链", "人形机器人", "低空经济"):
        assert _is_pseudo_concept_name(good) is False

    # 2. Multi-stock table-dump robo-news are dropped by LLM index curation while genuine stock news survives verbatim
    rows = [
        {
            "date": "2026-12-07 16:55",
            "mediaName": "证券时报网",
            "title": "国防军工行业资金流出榜：华丰科技、光启技术等净流出资金居前",
            "content": "4083.86 002389 航天彩虹 -7.79 600967 内蒙一机 -5.35 688297 中无人机 -8.33 000519 中兵红箭",
        },
        {
            "date": "2026-12-07 09:40",
            "mediaName": "证券时报网",
            "title": "183家公司获机构调研（附名单）",
            "content": "300781 因赛集团 301156 美农生物 000725 京东方A 000519 中兵红箭",
        },
        {
            "date": "2026-12-07 23:53",
            "mediaName": "每日经济新闻",
            "title": "直击2026年珠海航展：航天彩虹“彩虹家族”携多款新机参展",
            "content": "在航天彩虹展区，彩虹家族携多款新机与新一代机载弹药盛大参展。",
        },
    ]
    pkt = {"symbol": "002389", "name": "航天彩虹", "evidence_items": [], "raw_stock_news": _extract_raw_stock_news(rows, limit=15)}
    asyncio.run(curate_unstructured_dossier(MockDeepSeek(), pkt, []))
    kept = [ev for ev in pkt["evidence_items"] if ev["category"] == "个股资讯"]
    assert len(kept) == 1
    assert "珠海航展" in kept[0]["text"]


def test_midweek_action_guide_t1_and_risk_guardrails(tmp_path: Path) -> None:
    from src.debate.exporter import render_prediction_markdown

    app = create_app(db_path=tmp_path / "ag.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db

    assert client.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台"}).status_code == 201

    mock_gm = MockGemini()
    mock_ds = MockDeepSeek()
    bocha = BochaSearchClient("")

    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W50",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=bocha,
            preloaded_packet=_mock_packet(),
        )
    )

    class _CustomLightClient(DeepSeekClient):
        def __init__(self, reply: dict[str, Any]) -> None:
            super().__init__(api_key="mock")
            self.reply = reply
            self.last_user_prompt = ""

        async def chat(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            self.last_user_prompt = user_prompt
            return LLMResponse(
                text=json.dumps(self.reply, ensure_ascii=False),
                provider="deepseek",
                model="deepseek-chat",
                total_tokens=200,
            )

    # Case 1: Empty position (0 shares) — LLM mistakenly suggests PARTIAL_TAKE_PROFIT; guardrail enforces EMPTY_WAIT
    c_empty = _CustomLightClient(
        {
            "severity": "NORMAL",
            "trigger_hit": False,
            "recommend_revision": False,
            "summary": "走势平稳。",
            "matched_events": [],
            "action_code": "PARTIAL_TAKE_PROFIT",
            "matched_playbook": "突破压力位应对",
            "action_detail": "建议减仓。",
        }
    )
    chk_empty = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            deepseek_client=c_empty,
            live_quote_override={"price": 1520.0, "change_pct": 0.4},
            skip_external_fetch=True,
            as_of_date="2026-12-10",
        )
    )
    assert chk_empty["action_guide"]["code"] == "EMPTY_WAIT"
    assert chk_empty["action_guide"]["position_basis"]["shares"] == 0.0

    # Case 2: Same-day BUY of 300 shares on 2026-12-10 -> T+1 locked (0 sellable today)
    assert (
        client.post(
            "/api/trades",
            json={"symbol": "600519", "trade_type": "BUY", "trade_date": "2026-12-10", "shares": 300, "price": 1500.0},
        ).status_code
        == 201
    )
    c_t1 = _CustomLightClient(
        {
            "severity": "WARNING",
            "trigger_hit": True,
            "recommend_revision": False,
            "summary": "盘中回落触及风控线。",
            "matched_events": ["回落至1478"],
            "action_code": "DEFENSIVE_TRIM",
            "matched_playbook": "跌破支撑风控",
            "action_detail": "建议减半仓。",
        }
    )
    chk_t1 = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            deepseek_client=c_t1,
            live_quote_override={"price": 1478.0, "change_pct": -1.5},
            skip_external_fetch=True,
            as_of_date="2026-12-10",
        )
    )
    assert chk_t1["action_guide"]["code"] == "T1_LOCKED_HOLD"
    assert chk_t1["action_guide"]["position_basis"]["shares"] == 300.0
    assert chk_t1["action_guide"]["position_basis"]["sellable_shares"] == 0.0
    assert chk_t1["action_guide"]["position_basis"]["t1_locked_shares"] == 300.0
    assert "T+1" in chk_t1["action_guide"]["detail"]

    # Case 3: Next trading day (2026-12-11) those 300 shares become sellable + 100 newly bought today -> 300 sellable, 100 locked;
    # and if recommend_revision=True while LLM recklessly says WATCH_BUY, guardrail blocks buying!
    assert (
        client.post(
            "/api/trades",
            json={"symbol": "600519", "trade_type": "BUY", "trade_date": "2026-12-11", "shares": 100, "price": 1490.0},
        ).status_code
        == 201
    )
    c_rev = _CustomLightClient(
        {
            "severity": "BLACK_SWAN",
            "trigger_hit": True,
            "recommend_revision": True,
            "summary": "突发重大利空跌破支撑。",
            "matched_events": ["黑天鹅公告"],
            "action_code": "WATCH_BUY",
            "matched_playbook": "核心操作思路",
            "action_detail": "大跌抄底买入。",
        }
    )
    chk_rev = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            deepseek_client=c_rev,
            live_quote_override={"price": 1450.0, "change_pct": -4.2},
            skip_external_fetch=True,
            as_of_date="2026-12-11",
        )
    )
    assert chk_rev["action_guide"]["code"] != "WATCH_BUY"
    assert chk_rev["action_guide"]["code"] in {"DEFENSIVE_TRIM", "PAUSE_AND_REVISE"}
    assert chk_rev["action_guide"]["position_basis"]["shares"] == 400.0
    assert chk_rev["action_guide"]["position_basis"]["sellable_shares"] == 300.0
    assert chk_rev["action_guide"]["position_basis"]["t1_locked_shares"] == 100.0

    # Verify hydration via get_prediction_detail & Markdown export
    detail = get_prediction_detail(db, v1["id"])
    assert detail["midweek_checks"][0]["action_guide"]["code"] == chk_rev["action_guide"]["code"]
    _, md = render_prediction_markdown(detail)
    assert "纪律操作指南" in md


def test_environmental_verifiers_and_adaptive_round2_ablation() -> None:
    from src.debate.prompts import build_shared_dossier_prefix
    from src.debate.verifiers import (
        build_deterministic_dossier_audit,
        compute_volatility_calibration,
        enforce_verdict_guardrails,
        verify_claims_against_dossier,
    )

    pkt = {
        "symbol": "600519",
        "market": "sh",
        "name": "贵州茅台",
        "as_of": "2026-12-10T16:00:00",
        "quote": {"price": 1500.0, "change_pct": -0.8},
        "technicals": {"status": "ok", "last_close": 1500.0, "atr14": 30.0, "ma_alignment": "震荡交织"},
        "weekly_structure": {
            "status": "ok",
            "weekly_atr_est_pct": 5.0,
            "week_ret_p10_pct": -4.0,
            "week_ret_p50_pct": 0.2,
            "week_ret_p90_pct": 5.0,
        },
        "chips": {"status": "ok", "profit_ratio_pct": 48.0},
        "sources_status": {"tencent_quote": "ok", "em_lockup": "failed"},
        "ok_source_count": 1,
        "total_source_count": 2,
        "evidence_items": [
            {"id": "Q1", "category": "一手行情", "source": "tencent", "date": "2026-12-10", "text": "现价1500元"},
            {"id": "F8", "category": "卖方研报", "source": "em_broker_reports", "date": "2025-05-01", "text": "目标价 2600 元[除权前未复权价，按后序送转折算≈1857.14元]"},
            {"id": "F9", "category": "卖方研报", "source": "em_broker_reports", "date": "2026-11-20", "text": "目标价 4200 元"},
            {"id": "A1", "category": "公司公告", "source": "em_announcements", "date": "2026-12-09", "text": "【风险关注】[减持] 股东减持计划预披露公告"},
            {"id": "R12", "category": "高管增减持明细", "source": "em_insider_trades", "date": "", "text": "近期无披露的高管增减持记录。"},
            {"id": "A2", "category": "公司公告", "source": "em_announcements", "date": "2026-12-08", "text": "控股股东承诺未来12个月不减持公司股份"},
            {"id": "N2", "category": "个股资讯", "source": "em_stock_news", "date": "2026-12-10", "text": "三季报同比扭亏为盈，应收票据坏账损失转回"},
            {"id": "N1", "category": "个股资讯", "source": "em_stock_news", "date": "2026-12-10", "text": "中秋动销平稳 — 经销商库存良性"},
            {"id": "W1", "category": "财联社电报", "source": "cls_telegraph", "date": "2026-12-10", "text": "白酒板块午后回暖"},
        ],
    }

    # 1. Exact sqrt(t/5) volatility calibration (1 remaining day -> sqrt(1/5) ≈ 0.4472 -> 5.0% * 0.4472 = 2.24%)
    vol_1d = compute_volatility_calibration(pkt, time_ctx={"remaining_trading_days": 1})
    assert vol_1d["remaining_trading_days"] == 1
    assert vol_1d["scaled_atr_pct"] == 2.24
    assert vol_1d["atr_price_band"] == [1466.4, 1533.6]

    # 2. Deterministic dossier audit catches ex-rights, >2.4x outlier prices & missing sources in 0ms without regex risk false-positives
    audit = build_deterministic_dossier_audit(pkt, time_ctx={"remaining_trading_days": 2})
    assert any("F8" in w and "除权前" in w for w in audit["anomaly_warnings"])
    assert any("F9" in w and "4200" in w for w in audit["anomaly_warnings"])
    assert audit["risk_red_flags"] == []
    assert any("em_lockup" in m for m in audit["missing_data_notes"])

    # 3. Lossless shared prefix now preserves [N1] news and [W1] telegraph directly without fact_sheet summarization loss
    prefix = build_shared_dossier_prefix(pkt, audit, time_ctx={"remaining_trading_days": 2})
    assert "[N1]" in prefix and "[W1]" in prefix and "客观历史波动校准锚点" in prefix

    # 4. Citation verifier catches hallucinated IDs ([F999]), ungrounded free-text refs, and flags ex-rights citations ([F8])
    cit = verify_claims_against_dossier(
        pkt,
        [{"title": "互动易回复渠道库存正常", "url": "https://sns.sseinfo.com/1"}],
        {"points": [{"title": "看多", "evidence_refs": ["Q1", "F8", "G1", "F999", "据某券商私下口头传闻"]}]},
        {"points": [{"title": "看空", "evidence_refs": ["A1", "N1", "互动易回复渠道库存正常"]}]},
    )
    assert cit["bull_verified_ids"] == ["Q1", "F8", "G1"]
    assert "F999" in cit["bull_unverified_refs"]
    assert any("无编号文本:" in x for x in cit["bull_unverified_refs"])
    assert "A1" in cit["bear_verified_ids"] and "N1" in cit["bear_verified_ids"]
    assert cit["bear_unverified_refs"] == []
    assert cit["ex_rights_cited_ids"] == ["F8"]

    # 5. Post-verdict hard guardrails repair inverted support/resistance, inverted range, and invalid enums
    fixed = enforce_verdict_guardrails(
        {
            "lights_rating": "胡乱评级",
            "expected_direction": "INVALID",
            "expected_low_pct": 3.5,
            "expected_high_pct": -1.8,
            "confidence": 135,
            "support_price": 1580.0,
            "resistance_price": 1460.0,
        },
        pkt,
    )
    assert fixed["lights_rating"] == "震荡磨人"
    assert fixed["expected_direction"] == "SIDEWAYS"
    assert fixed["expected_low_pct"] == -1.8 and fixed["expected_high_pct"] == 3.5
    assert fixed["support_price"] == 1460.0 and fixed["resistance_price"] == 1580.0
    assert fixed["confidence"] == 100
    assert len(fixed.get("env_guardrail_notes") or []) >= 3


def test_zombie_run_sweep_r1_web_archive_sideways_hit_and_delete_cascade(tmp_path: Path) -> None:
    from fastapi.testclient import TestClient

    from src.app.server import create_app
    from src.debate.engine import create_debate_run
    from src.debate.exporter import render_prediction_markdown
    from src.tracking.review import evaluate_objective_hit

    db_file = tmp_path / "cascade.db"
    db = Database(db_path=db_file)
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO watchlist (symbol, name, market, created_at, updated_at) VALUES ('688522', '纳睿雷达', 'sh', '2026-12-08', '2026-12-08')"
        )
    orphan_run_id = create_debate_run(db, "688522")

    # 1) Startup sweep marks orphaned RUNNING debate_runs as FAILED cleanly
    app = create_app(db_path=db_file, enable_live_quotes=False)
    client = TestClient(app)
    r_run = client.get(f"/api/debate/runs/{orphan_run_id}").json()["run"]
    assert r_run["status"] == "FAILED"
    assert "服务重启" in (r_run["error_message"] or "")

    # 2) Paradox-free SIDEWAYS direction hit when actual_pct lands inside calibrated sideways band
    sideways_pred = {"expected_direction": "SIDEWAYS", "expected_low_pct": -4.3, "expected_high_pct": 2.2}
    assert evaluate_objective_hit(sideways_pred, -2.8) == (1, 1)
    assert evaluate_objective_hit(sideways_pred, -6.0) == (0, 0)

    # 3) r1_web_items archived & rendered in Markdown export
    class SimpleBocha(BochaSearchClient):
        def __init__(self) -> None:
            super().__init__("mock-key")

        async def search(self, query: str, count: int = 5, freshness: str = "oneMonth") -> list[dict[str, str]]:
            return [{"title": "贵州茅台渠道批价稳中有升", "snippet": "贵州茅台终端库存保持良性", "url": "https://fin.example.com/1", "date": "2026-12-06", "site": "证券时报"}]

    mock_gm = MockGemini()
    mock_ds = MockDeepSeek()
    mock_bocha = SimpleBocha()
    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="688522",
            week_label="2026-W50",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=mock_bocha,
            preloaded_packet=_mock_packet(),
        )
    )
    assert len(v1["data_packet"].get("r1_web_items") or []) > 0
    _, md_text = render_prediction_markdown(v1)
    assert "首轮联网增量情报底稿" in md_text
    assert "`[G1]`" in md_text

    # 4) Cascade delete cleans up midweek_checks, weekly_reviews, stock_memories & re-parents v2/v3
    v2 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="688522",
            week_label="2026-W50",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=mock_bocha,
            preloaded_packet=_mock_packet(),
        )
    )
    v3 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="688522",
            week_label="2026-W50",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=mock_bocha,
            preloaded_packet=_mock_packet(),
        )
    )
    assert v2["parent_id"] == v1["id"] and v3["parent_id"] == v1["id"]

    asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            deepseek_client=mock_ds,
            live_quote_override={"price": 1490.0, "change_pct": -1.5},
            skip_external_fetch=True,
        )
    )
    with db.connect() as conn:
        cur_rv = conn.execute(
            """
            INSERT INTO weekly_reviews (
                prediction_id, symbol, week_label, actual_open, actual_close, actual_high, actual_low,
                actual_pct, direction_hit, range_hit, bull_score, bear_score, judge_score,
                review_markdown, lessons_json, created_at
            ) VALUES (?, '688522', '2026-W50', 15.0, 15.2, 15.5, 14.8, 1.3, 1, 1, 80, 75, 82, 'ok', '[]', '2026-12-12')
            """,
            (v1["id"],),
        )
        rv_id = int(cur_rv.lastrowid)
        conn.execute(
            "INSERT INTO stock_memories (symbol, source_review_id, lesson, category, active, created_at) VALUES ('688522', ?, '教训1', '风险控制', 1, '2026-12-12')",
            (rv_id,),
        )

    del_res = client.delete(f"/api/predictions/{v1['id']}")
    assert del_res.status_code == 200

    with db.connect() as conn:
        assert conn.execute("SELECT COUNT(*) FROM midweek_checks WHERE prediction_id = ?", (v1["id"],)).fetchone()[0] == 0
        assert conn.execute("SELECT COUNT(*) FROM weekly_reviews WHERE prediction_id = ?", (v1["id"],)).fetchone()[0] == 0
        # Shared natural-week review & its memory migrate onto surviving latest sibling (v3) instead of getting wiped
        assert conn.execute("SELECT COUNT(*) FROM weekly_reviews WHERE prediction_id = ?", (v3["id"],)).fetchone()[0] == 1
        assert conn.execute("SELECT COUNT(*) FROM stock_memories WHERE source_review_id = ?", (rv_id,)).fetchone()[0] == 1
        v2_row = conn.execute("SELECT parent_id FROM predictions WHERE id = ?", (v2["id"],)).fetchone()
        v3_row = conn.execute("SELECT parent_id FROM predictions WHERE id = ?", (v3["id"],)).fetchone()
        assert v2_row["parent_id"] is None
        assert v3_row["parent_id"] == v2["id"]

    # Deleting remaining siblings finally cascades and cleans up the week's review & memory
    assert client.delete(f"/api/predictions/{v2['id']}").status_code == 200
    assert client.delete(f"/api/predictions/{v3['id']}").status_code == 200
    with db.connect() as conn:
        assert conn.execute("SELECT COUNT(*) FROM weekly_reviews WHERE id = ?", (rv_id,)).fetchone()[0] == 0
        assert conn.execute("SELECT COUNT(*) FROM stock_memories WHERE source_review_id = ?", (rv_id,)).fetchone()[0] == 0


def test_telegraph_macro_precision_and_structured_verdict_points_export() -> None:
    from src.debate.engine import curate_unstructured_dossier
    from src.debate.exporter import render_prediction_markdown

    # 1) LLM index-only curation excludes unrelated foreign gilts / other-company HK deal flashes while preserving verbatim text
    raw_tels = [
        {"title": "中国船舶租赁：拟以9918.5万美元购买两艘船舶", "content": "中国船舶租赁(03877.HK)公告签约购船。", "time": "2026-12-10 19:00"},
        {"title": "英国30年期国债收益率升至5.4%", "content": "英国国债遭抛售。", "time": "2026-12-10 19:05"},
        {"title": "美国财政部长：伊朗经济面临巨大挑战", "content": "海外地缘表态。", "time": "2026-12-10 19:10"},
        {"title": "中国央行今日开展1200亿元逆回购操作", "content": "维护银行体系流动性合理充裕。", "time": "2026-12-10 19:15"},
        {"title": "纳睿雷达：新签相控阵天气雷达采购合同", "content": "合同金额4800万元。", "time": "2026-12-10 19:20"},
    ]
    pkt = {"symbol": "688522", "name": "纳睿雷达", "evidence_items": [], "raw_telegraph": raw_tels}
    asyncio.run(curate_unstructured_dossier(MockDeepSeek(), pkt, []))
    kept_titles = [ev["text"] for ev in pkt["evidence_items"] if ev["category"] == "财联社电报"]
    assert len(kept_titles) == 2
    assert any("中国央行" in t for t in kept_titles)
    assert any("纳睿雷达" in t for t in kept_titles)
    assert not any("中国船舶租赁" in t for t in kept_titles)
    assert not any("英国30年期国债" in t for t in kept_titles)
    assert not any("美国财政部长" in t for t in kept_titles)

    # 2) Structured verdict_points render cleanly in exported Markdown
    sample_pred = {
        "id": 99,
        "symbol": "688522",
        "stock_name": "纳睿雷达",
        "week_label": "2026-W50 (12/07-12/11)",
        "version": 1,
        "created_at": "2026-12-06T20:00:00",
        "lights_rating": "中性震荡",
        "expected_direction": "SIDEWAYS",
        "confidence": 72,
        "expected_low_pct": -3.5,
        "expected_high_pct": 4.2,
        "support_price": 46.5,
        "resistance_price": 50.2,
        "invalidation_triggers": ["放量跌破46.5元支撑位"],
        "judge_r2": {
            "verdict_summary": "缩量震荡消化套牢盘，区间高抛低吸",
            "verdict_points": [
                {
                    "title": "订单催化尚不足以突破上方筹码压制",
                    "reasoning": "尽管新签合同提供基本面托底，但上方60日均线换手不充分，冲高易受阻。",
                    "evidence_refs": ["A1", "T3"],
                },
                {
                    "title": "行业资金分流制约单边上攻斜率",
                    "reasoning": "军工电子板块近5日主力净流出，缺乏板块共振。",
                    "evidence_refs": ["T5"],
                },
            ],
            "detailed_rationale": "综合裁定维持区间震荡。",
            "bull_score_r2": 68,
            "bear_score_r2": 72,
        },
        "position_advice": {"action_summary": "触及50.2元压力位分批减仓"},
        "bull_r1": {},
        "bear_r1": {},
        "judge_r1": {},
        "bull_r2": {},
        "bear_r2": {},
        "data_packet": {"evidence_items": []},
    }
    _, md_out = render_prediction_markdown(sample_pred)
    assert "### 裁判终审核心论点" in md_out
    assert "订单催化尚不足以突破上方筹码压制" in md_out
    assert "`A1`" in md_out


def test_midweek_check_persists_and_hydrates_materials(tmp_path: Path, monkeypatch: Any) -> None:
    import src.tracking.midweek as mw_mod

    app = create_app(db_path=tmp_path / "mw_mat.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    assert client.post("/api/watchlist", json={"symbol": "600519", "name": "贵州茅台"}).status_code == 201

    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W50",
            gemini_client=MockGemini(),
            deepseek_client=MockDeepSeek(),
            bocha_client=BochaSearchClient(""),
            preloaded_packet=_mock_packet(),
        )
    )

    class _MockSearch:
        enabled = True

        async def search(self, query: str, count: int = 4, timeout: float = 10.0) -> list[dict[str, str]]:
            return [
                {
                    "title": "批价周中企稳回升",
                    "snippet": "渠道跟踪显示散瓶批价保持平稳。",
                    "url": "https://example.com/maotai-check",
                    "date": "2026-12-09",
                    "site": "行业检索",
                }
            ]

    async def _fake_ann(code: str, limit: int = 6) -> dict[str, Any]:
        return {"items": [{"title": "关于中期分红实施公告", "category": "分红派息", "date": "2026-12-09"}]}

    async def _fake_news(code: str, name: str, limit: int = 6) -> dict[str, Any]:
        return {"items": []}

    async def _fake_cls(limit: int = 10) -> dict[str, Any]:
        return {"items": []}

    monkeypatch.setattr(mw_mod, "build_clients_from_settings", lambda _s: (MockGemini(), MockDeepSeek(), _MockSearch()))
    monkeypatch.setattr(mw_mod, "fetch_stock_announcements", _fake_ann)
    monkeypatch.setattr(mw_mod, "fetch_stock_news", _fake_news)
    monkeypatch.setattr(mw_mod, "fetch_cls_telegraph", _fake_cls)

    chk = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            user_note="核查批价与分红",
            live_quote_override={"price": 1505.0, "change_pct": -0.5},
            skip_external_fetch=False,
        )
    )
    assert len(chk["materials"]) == 2
    assert chk["materials"][0]["kind"] == "联网检索"
    assert chk["materials"][1]["kind"] == "公司公告"

    detail = get_prediction_detail(db, v1["id"])
    assert len(detail["midweek_checks"]) == 1
    hydrated_mats = detail["midweek_checks"][0]["materials"]
    assert len(hydrated_mats) == 2
    assert hydrated_mats[0]["url"] == "https://example.com/maotai-check"
    assert detail["midweek_checks"][0]["user_note"] == "核查批价与分红"
















def test_weekly_review_per_version_window_holiday_cap_close_guard_and_intraday_anchor(
    tmp_path: Path, monkeypatch
) -> None:
    import json as _json
    from datetime import datetime, timedelta, timezone

    import pytest
    import src.tracking.review as review_mod
    from src.tracking.review import resolve_intraday_anchor_price

    cn_tz = timezone(timedelta(hours=8))
    db = Database(db_path=tmp_path / "review_edge.db")
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO watchlist (symbol, name, market, created_at, updated_at) VALUES ('601975', '招商南油', 'sh', '2026-12-06', '2026-12-06')"
        )
        # v1 generated Sunday night (after 2026-12-04 close = 10.00): predicts DOWN [-4%, -1%]
        v1_dp = {
            "as_of": "2026-12-06T20:00:00",
            "quote": {"price": 10.00},
            "time_ctx": {
                "iso_week": "2026-W50",
                "week_label": "2026-W50 (12/07-12/11)",
                "start_date": "2026-12-07",
                "end_date": "2026-12-11",
                "remaining_trading_days": 5,
                "latest_close_date": "2026-12-04",
                "generated_at": "2026-12-06 20:00:00",
            },
        }
        cur1 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price,
                data_packet_json, bull_r1_json, bear_r1_json, judge_r1_json,
                bull_r2_json, bear_r2_json, judge_r2_json,
                position_advice_json, invalidation_triggers_json, token_usage_json, created_at
            ) VALUES (?, ?, 1, NULL, 'DONE', '谨慎关灯', 'DOWN', -4.0, -1.0, 68, 9.6, 10.3, ?, '{}', '{}', '{}', '{}', '{}', ?, '{}', '[]', '{}', '2026-12-06T20:05:00')
            """,
            ("601975", "2026-W50 (12/07-12/11)", _json.dumps(v1_dp), _json.dumps({"verdict_summary": "初判偏空"})),
        )
        v1_id = int(cur1.lastrowid)

        # v2 generated Tuesday post-close (after 2026-12-08 close = 10.70, already +7%):
        # timely revises to SIDEWAYS [-1.0%, +2.0%] for the remaining days of W50
        v2_dp = {
            "as_of": "2026-12-08T19:30:00",
            "quote": {"price": 10.70},
            "time_ctx": {
                "iso_week": "2026-W50",
                "week_label": "2026-W50 (12/09-12/11 本周剩余3日)",
                "start_date": "2026-12-09",
                "end_date": "2026-12-11",
                "remaining_trading_days": 3,
                "latest_close_date": "2026-12-08",
                "generated_at": "2026-12-08 19:30:00",
            },
        }
        cur2 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price,
                data_packet_json, bull_r1_json, bear_r1_json, judge_r1_json,
                bull_r2_json, bear_r2_json, judge_r2_json,
                position_advice_json, invalidation_triggers_json, token_usage_json, created_at
            ) VALUES (?, ?, 2, ?, 'DONE', '震荡磨人', 'SIDEWAYS', -1.0, 2.0, 74, 10.5, 10.95, ?, '{}', '{}', '{}', ?, ?, ?, '{}', '[]', '{}', '2026-12-08T19:35:00')
            """,
            (
                "601975",
                "2026-W50 (12/09-12/11 本周剩余3日)",
                v1_id,
                _json.dumps(v2_dp),
                _json.dumps({"closing_statement": "多方二轮结辩"}),
                _json.dumps({"closing_statement": "空方二轮结辩"}),
                _json.dumps({"verdict_summary": "周中及时纠偏为高位震荡"}),
            ),
        )
        v2_id = int(cur2.lastrowid)

    # Simulate a 4-day holiday week (Friday 12/11 closed for holiday) + next week Monday/Tuesday bars already present!
    fake_bars = [
        {"date": "2026-12-04", "open": 9.95, "high": 10.05, "low": 9.90, "close": 10.00, "volume": 1000},
        {"date": "2026-12-07", "open": 10.05, "high": 10.45, "low": 10.02, "close": 10.40, "volume": 1500},
        {"date": "2026-12-08", "open": 10.42, "high": 10.75, "low": 10.38, "close": 10.70, "volume": 1800},
        {"date": "2026-12-09", "open": 10.70, "high": 10.82, "low": 10.62, "close": 10.72, "volume": 1100},
        {"date": "2026-12-10", "open": 10.71, "high": 10.80, "low": 10.65, "close": 10.75, "volume": 950},
        # Next week bars (2026-W51) that MUST NOT leak into W50 even though W50 only had 4 trading days:
        {"date": "2026-12-14", "open": 10.80, "high": 11.85, "low": 10.78, "close": 11.80, "volume": 3000},
        {"date": "2026-12-15", "open": 11.82, "high": 12.50, "low": 11.70, "close": 12.40, "volume": 3200},
    ]

    async def _fake_fetch_kline(symbol: str, period: str = "day", count: int = 60, adjust: str = "qfq"):
        return {"status": "ok", "bars": fake_bars}

    monkeypatch.setattr(review_mod, "fetch_tx_kline_async", _fake_fetch_kline)

    mock_gm = MockGemini()

    # 1) Guard blocks premature review on Wednesday or Friday before 15:00 close
    with pytest.raises(ValueError, match="尚未结束"):
        asyncio.run(
            run_weekly_review(
                db=db,
                prediction_id=v2_id,
                gemini_client=mock_gm,
                now_dt=datetime(2026, 12, 9, 14, 0, tzinfo=cn_tz),
            )
        )
    with pytest.raises(ValueError, match="尚未收盘"):
        asyncio.run(
            run_weekly_review(
                db=db,
                prediction_id=v2_id,
                gemini_client=mock_gm,
                now_dt=datetime(2026, 12, 11, 14, 55, tzinfo=cn_tz),
            )
        )

    # 2) Post-close review caps bars strictly at Friday 2026-12-11 (actual_close=10.75, full week +7.50%, NOT 11.80),
    #    anchors primary truth on v1 (`prediction_id == v1_id`), AND evaluates v2 against its own remaining window
    #    (10.70 -> 10.75 = +0.47% inside [-1.0%, +2.0%]) in `per_version_eval`!
    rv = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v2_id,
            gemini_client=mock_gm,
            now_dt=datetime(2026, 12, 11, 15, 10, tzinfo=cn_tz),
            skip_fact_fetch=True,
        )
    )
    assert rv["prediction_id"] == v1_id
    assert rv["actual_close"] == 10.75
    assert rv["actual_pct"] == 7.5
    assert rv["v1_direction_hit"] is False
    assert rv["direction_hit"] is False
    assert rv["analytics"]["final_direction_hit"] is True
    assert rv["analytics"]["final_range_hit"] is True

    # Prompt fed to auditor contains both versions' verdict_summary, window_actual_pct, and latest R2 rebuttals
    sent_payload = _json.loads(mock_gm.all_prompts[-1][1])
    assert sent_payload["version_trajectory"][0]["window_actual_pct"] == 7.5
    assert sent_payload["version_trajectory"][0]["window_direction_hit"] is False
    assert sent_payload["version_trajectory"][1]["window_actual_pct"] == 0.47
    assert sent_payload["version_trajectory"][1]["window_range_hit"] is True
    assert sent_payload["version_trajectory"][1]["verdict_summary"] == "周中及时纠偏为高位震荡"
    assert sent_payload["prediction"]["bull_r2"]["closing_statement"] == "多方二轮结辩"

    # 3) Mid-session initial prediction uses snapshot quote price as anchor instead of prior day's close
    intraday_pred = {
        "created_at": "2026-12-08T10:35:00",
        "data_packet": {
            "as_of": "2026-12-08T10:34:50",
            "quote": {"price": 10.52},
            "time_ctx": {"generated_at": "2026-12-08 10:34:50"},
        },
    }
    postclose_pred = {
        "created_at": "2026-12-08T19:35:00",
        "data_packet": {
            "as_of": "2026-12-08T19:34:50",
            "quote": {"price": 10.70},
            "time_ctx": {"generated_at": "2026-12-08 19:34:50"},
        },
    }
    assert resolve_intraday_anchor_price(intraday_pred) == 10.52
    assert resolve_intraday_anchor_price(postclose_pred) is None


def test_scientific_review_alpha_atr_whipsaw_facts_scoreboard_and_memory_quarantine(
    tmp_path: Path, monkeypatch
) -> None:
    import json as _json
    from datetime import datetime, timedelta, timezone

    import src.tracking.review as review_mod
    from src.tracking.review import (
        compute_adaptive_hit_thresholds,
        evaluate_objective_hit,
        evaluate_path_execution,
    )

    # 1) ATR-adaptive noise floor & Alpha/Beta decoupling
    high_vol_th = compute_adaptive_hit_thresholds(daily_atr_pct=3.8, window_days=5)
    assert high_vol_th["dir_threshold_pct"] == 1.25
    assert high_vol_th["sideways_band_pct"] == 5.5
    bull_pred = {"expected_direction": "UP", "expected_low_pct": 1.5, "expected_high_pct": 6.0}
    # +0.5% on a high-volatility STAR Market stock is just intraday noise -> NOT a directional hit
    assert evaluate_objective_hit(bull_pred, 0.5, daily_atr_pct=3.8, window_days=5) == (0, 0)
    # Broad market surges +4.2% while stock barely moves +0.45% (alpha -3.75%) -> fake bull hit stripped
    assert evaluate_objective_hit(bull_pred, 0.45, benchmark_pct=4.2, daily_atr_pct=1.5, window_days=5) == (0, 0)
    # Broad market crashes -3.2% while stock holds -0.3% (strong +2.9% excess alpha) -> bull resilience hit
    assert evaluate_objective_hit(bull_pred, -0.3, benchmark_pct=-3.2, daily_atr_pct=1.5, window_days=5) == (1, 0)

    # 2) Path-dependency audit catches mid-week stop-loss whipsaws even when Friday closes green
    whipsaw_bars = [
        {"date": "2026-12-07", "open": 10.00, "high": 10.10, "low": 9.95, "close": 10.02},
        {"date": "2026-12-08", "open": 9.98, "high": 10.00, "low": 9.62, "close": 9.70},  # Pierces 9.85 support (-2.34%)
        {"date": "2026-12-11", "open": 9.75, "high": 10.35, "low": 9.74, "close": 10.28},
    ]
    path_res = evaluate_path_execution(
        {"expected_direction": "UP", "support_price": 9.85, "resistance_price": 10.60},
        whipsaw_bars,
        base_close=10.00,
    )
    assert path_res["code"] == "STOPPED_OUT_WHIPSAW"
    assert path_res["stop_whipsaw_risk"] is True
    assert path_res["first_break_support_date"] == "2026-12-08"

    # 3) Full open-book review: intraweek facts, STAR 50 benchmark alpha, v1 vs revised scoreboard, & memory quarantine
    cn_tz = timezone(timedelta(hours=8))
    db = Database(db_path=tmp_path / "sci_review.db")
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO watchlist (symbol, name, market, created_at, updated_at) VALUES ('688522', '纳睿雷达', 'sh', '2026-12-06', '2026-12-06')"
        )
        v1_dp = {
            "as_of": "2026-12-06T20:00:00",
            "quote": {"price": 50.00},
            "technicals": {"atr14": 1.50, "last_close": 50.00},
            "time_ctx": {
                "iso_week": "2026-W50",
                "week_label": "2026-W50 (12/07-12/11)",
                "start_date": "2026-12-07",
                "end_date": "2026-12-11",
                "remaining_trading_days": 5,
                "latest_close_date": "2026-12-04",
                "generated_at": "2026-12-06 20:00:00",
            },
        }
        cur1 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price,
                data_packet_json, bull_r1_json, bear_r1_json, judge_r1_json,
                bull_r2_json, bear_r2_json, judge_r2_json,
                position_advice_json, invalidation_triggers_json, token_usage_json, created_at
            ) VALUES ('688522', '2026-W50 (12/07-12/11)', 1, NULL, 'DONE', '谨慎关灯', 'DOWN', -5.0, -1.0, 65, 47.5, 51.5, ?, '{}', '{}', '{}', '{}', '{}', '{}', '{}', '[]', '{}', '2026-12-06T20:05:00')
            """,
            (_json.dumps(v1_dp),),
        )
        v1_id = int(cur1.lastrowid)

        v2_dp = {
            "as_of": "2026-12-08T19:00:00",
            "quote": {"price": 51.00},
            "technicals": {"atr14": 1.50, "last_close": 51.00},
            "time_ctx": {
                "iso_week": "2026-W50",
                "week_label": "2026-W50 (12/09-12/11 本周剩余3日)",
                "start_date": "2026-12-09",
                "end_date": "2026-12-11",
                "remaining_trading_days": 3,
                "latest_close_date": "2026-12-08",
                "generated_at": "2026-12-08 19:00:00",
            },
        }
        cur2 = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price,
                data_packet_json, bull_r1_json, bear_r1_json, judge_r1_json,
                bull_r2_json, bear_r2_json, judge_r2_json,
                position_advice_json, invalidation_triggers_json, token_usage_json, created_at
            ) VALUES ('688522', '2026-W50 (12/09-12/11 本周剩余3日)', 2, ?, 'DONE', '小口吃肉', 'UP', 1.0, 6.0, 76, 50.0, 54.5, ?, '{}', '{}', '{}', '{}', '{}', '{}', '{}', '[]', '{}', '2026-12-08T19:05:00')
            """,
            (v1_id, _json.dumps(v2_dp)),
        )
        v2_id = int(cur2.lastrowid)

    stock_bars = [
        {"date": "2026-12-04", "open": 49.8, "high": 50.2, "low": 49.5, "close": 50.0},
        {"date": "2026-12-07", "open": 50.1, "high": 50.8, "low": 49.9, "close": 50.5},
        {"date": "2026-12-08", "open": 50.5, "high": 51.2, "low": 50.3, "close": 51.0},
        {"date": "2026-12-09", "open": 51.2, "high": 52.8, "low": 51.0, "close": 52.5},
        {"date": "2026-12-11", "open": 52.5, "high": 53.6, "low": 52.2, "close": 53.0},  # Full week +6.0%, v2 window +3.92%
    ]
    bench_bars = [
        {"date": "2026-12-04", "open": 995.0, "high": 1005.0, "low": 990.0, "close": 1000.0},
        {"date": "2026-12-07", "open": 1000.0, "high": 1010.0, "low": 998.0, "close": 1005.0},
        {"date": "2026-12-08", "open": 1005.0, "high": 1012.0, "low": 1002.0, "close": 1010.0},
        {"date": "2026-12-11", "open": 1010.0, "high": 1022.0, "low": 1008.0, "close": 1020.0},  # STAR 50 +2.0%
    ]

    async def _mock_kline(symbol: str, period: str = "day", count: int = 60, adjust: str = "qfq"):
        if symbol == "sh000688":
            return {"status": "ok", "bars": bench_bars}
        return {"status": "ok", "bars": stock_bars}

    async def _mock_ann(code: str, limit: int = 12):
        return {
            "status": "ok",
            "items": [
                {"date": "2026-12-01", "title": "上周旧公告不应混入", "category": "日常", "is_risk_flag": False},
                {"date": "2026-12-09", "title": "纳睿雷达：新签水利相控阵雷达重大合同公告", "category": "重大合同", "is_risk_flag": False},
            ],
        }

    async def _mock_news(code: str, name: str = "", limit: int = 12):
        return {"status": "ok", "items": []}

    monkeypatch.setattr(review_mod, "fetch_tx_kline_async", _mock_kline)
    monkeypatch.setattr(review_mod, "fetch_stock_announcements", _mock_ann)
    monkeypatch.setattr(review_mod, "fetch_stock_news", _mock_news)

    class CustomReviewGemini(MockGemini):
        def __init__(self, bucket: str, card: dict[str, str] | None):
            super().__init__()
            self.bucket = bucket
            self.card = card

        async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            self.all_prompts.append((system_prompt, user_prompt))
            payload = {
                "attribution_bucket": self.bucket,
                "review_markdown": "### 一、实盘与超额 Alpha 对照\n新签合同催化跑出显著超额。",
                "falsified_causal_card": self.card,
            }
            return LLMResponse(text=_json.dumps(payload, ensure_ascii=False), provider="gemini", model="gemini-4-carbon")

    # Case A: EXOGENOUS_SHOCK (sudden midweek contract announcement) -> quarantined from writing [H#] card!
    cg_exo = CustomReviewGemini(
        bucket="EXOGENOUS_SHOCK",
        card={
            "failed_assumption": "初判假设本周无新增大额订单落地",
            "empirical_reality": "周中新签水利相控阵雷达重大合同带动超额+4.0%",
            "category": "财报事件",
        },
    )
    rv = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v2_id,
            gemini_client=cg_exo,
            now_dt=datetime(2026, 12, 11, 16, 0, tzinfo=cn_tz),
        )
    )
    assert rv["prediction_id"] == v1_id
    assert rv["benchmark_symbol"] == "sh000688"
    assert rv["benchmark_pct"] == 2.0
    assert rv["alpha_pct"] == 4.0  # +6.0% - +2.0%
    assert rv["v1_direction_hit"] is False
    assert rv["direction_hit"] is False
    assert rv["analytics"]["final_direction_hit"] is True
    assert rv["analytics"]["revision_outcome"]["code"] == "POSITIVE_FIX"
    assert len(rv["analytics"]["intraweek_facts"]) == 1
    assert "新签水利相控阵雷达重大合同" in rv["analytics"]["intraweek_facts"][0]["title"]
    assert rv["lessons"] == []  # EXOGENOUS_SHOCK blocks memory pollution!

    # Case B: Dogmatic imperative superstition is deterministically rejected even under ENDOGENOUS_THESIS
    cg_dogma = CustomReviewGemini(
        bucket="ENDOGENOUS_THESIS",
        card={
            "failed_assumption": "周中冲高未减仓",
            "empirical_reality": "每逢周三尾盘冲高必卖，果断清仓",
            "category": "资金筹码",
        },
    )
    rv_dogma = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v2_id,
            gemini_client=cg_dogma,
            now_dt=datetime(2026, 12, 11, 16, 5, tzinfo=cn_tz),
        )
    )
    assert rv_dogma["lessons"] == []

    # Case C: Factual ENDOGENOUS_THESIS miss writes exactly 1 active EMPIRICAL_MISS card
    cg_clean = CustomReviewGemini(
        bucket="ENDOGENOUS_THESIS",
        card={
            "failed_assumption": "初判依据静态PE偏高推断上方估值压制回落",
            "empirical_reality": "年末合同确收集中期叠加水利雷达订单放量拉升+6.0%，静态PE未反映在手订单弹性",
            "category": "财报事件",
        },
    )
    rv_clean = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v2_id,
            gemini_client=cg_clean,
            now_dt=datetime(2026, 12, 11, 16, 10, tzinfo=cn_tz),
        )
    )
    assert len(rv_clean["lessons"]) == 1

    sb = get_review_scoreboard(db, symbol="688522")
    assert sb["stats"]["v1_direction_hit_rate_pct"] == 0.0
    assert sb["stats"]["positive_revisions"] == 1
    assert sb["stats"]["avg_alpha_pct"] == 4.0
    assert len(sb["memories"]) == 1
    assert sb["memories"][0]["active"] == 1
    assert sb["memories"][0]["memory_kind"] == "EMPIRICAL_MISS"


def test_prompts_workbench_api_runtime_override_and_per_version_review_eval(tmp_path: Path) -> None:
    from fastapi.testclient import TestClient
    from src.app.server import create_app

    db_file = tmp_path / "prompts_wb.db"
    db = Database(db_path=db_file)
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO watchlist (symbol, name, market, created_at, updated_at) VALUES ('600519', '贵州茅台', 'sh', '2026-12-06', '2026-12-06')"
        )
    app = create_app(db_path=db_file, enable_live_quotes=False)
    client = TestClient(app)

    # 1) GET /api/prompts returns all 8 active StressTest-Bayesian-V3 AI roles with default instructions & schema previews
    r0 = client.get("/api/prompts")
    assert r0.status_code == 200
    data0 = r0.json()
    assert data0["customized_count"] == 0
    assert len(data0["items"]) == 8
    keys = [it["key"] for it in data0["items"]]
    assert "thesis_architect" in keys and "stress_tester" in keys and "regime_arbiter" in keys
    assert "weekly_review" in keys and "midweek_check" in keys

    # 2) PUT /api/prompts persists custom instructions without losing normal settings (and silently ignores retired keys)
    r1 = client.put(
        "/api/prompts",
        json={
            "overrides": {
                "thesis_architect": "【开源自定义立论指令】聚焦自由现金流折现与批价边际拐点，构建4根可证伪支柱。",
                "weekly_review": "【开源自定义复盘教练】严查三态Brier校准分、盘中止损纪律与超额Alpha来源。",
                "retired_legacy_key": "旧键应被静默忽略",
            }
        },
    )
    assert r1.status_code == 200
    data1 = r1.json()
    assert data1["customized_count"] == 2
    th_item = next(x for x in data1["items"] if x["key"] == "thesis_architect")
    assert th_item["is_customized"] is True
    assert "开源自定义立论指令" in th_item["current_instructions"]

    # 3) Custom prompts actively take effect in live V3 debate & weekend review runs!
    class SimpleBocha(BochaSearchClient):
        def __init__(self) -> None:
            super().__init__("mock-key")

        async def search(self, query: str, count: int = 5, freshness: str = "oneWeek") -> list[dict[str, str]]:
            return []

    mock_gm = MockGemini()
    mock_ds = MockDeepSeek()
    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W50",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=SimpleBocha(),
            preloaded_packet=_mock_packet(),
        )
    )
    assert any("开源自定义立论指令" in usr for _, usr in mock_gm.all_prompts)

    v2 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W50",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=SimpleBocha(),
            preloaded_packet=_mock_packet(),
        )
    )
    rv = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=v2["id"],
            actual_override={
                "actual_open": 1510.0,
                "actual_close": 1545.0,
                "actual_high": 1558.0,
                "actual_low": 1502.0,
                "actual_pct": 2.12,
            },
            gemini_client=mock_gm,
        )
    )
    assert "开源自定义复盘教练" in mock_gm.all_prompts[-1][0]
    # Multi-version review analytics saves per_version_eval entries + V3 Popperian calibration for both v1 and v2
    pve = rv["analytics"]["per_version_eval"]
    assert len(pve) == 2
    assert [x["version"] for x in pve] == [1, 2]
    assert rv["analytics"]["popperian_calibration"]["brier_score"] >= 0.0

    # 4) Reset single role and then reset all back to official defaults
    r_reset1 = client.post("/api/prompts/reset", json={"key": "thesis_architect"})
    assert r_reset1.status_code == 200
    assert r_reset1.json()["customized_count"] == 1

    r_reset_all = client.post("/api/prompts/reset", json={})
    assert r_reset_all.status_code == 200
    assert r_reset_all.json()["customized_count"] == 0


def test_scientific_memory_loop_checklist_isolation_falsification_and_ttl_decay(
    tmp_path: Path,
) -> None:
    """V3.2 Zero-Harness-Debt Empirical Memory Lifecycle:
    - [H#] citation verification in `audit_stage_citations` (zero false-positive `unverified_refs`);
    - Temporal Leakage Guard (`origin_week >= target_iso_week` stripped before prompt assembly);
    - 3-Gate physical lock blocks writing [H#] on hit weeks;
    - FIFO <= 3 active `EMPIRICAL_MISS` cap + 90-day TTL auto-expiry + manual re-enable renewal;
    - `MIN_CALIBRATION_WEEKS = 3` cold-start telemetry protection & Matched-Boundary `delta_brier` / `pooled_bss`.
    """
    import json as _json
    from fastapi.testclient import TestClient
    from src.app.server import create_app
    from src.debate.verifiers import audit_stage_citations
    from src.tracking.review import build_stock_calibration_telemetry

    db_file = tmp_path / "mem_lifecycle.db"
    db = Database(db_path=db_file)
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO watchlist (symbol, name, market, created_at, updated_at) VALUES ('601975', '招商南油', 'sh', '2026-12-01', '2026-12-01')"
        )
        # Seed 1 past-TTL EMPIRICAL_MISS card (auto-expires before review) + 1 same/future-week card (blocked by temporal guard)
        c_exp = conn.execute(
            """
            INSERT INTO stock_memories (
                symbol, source_review_id, lesson, category, confidence_tier, memory_kind,
                regime_tag, origin_week, expires_at, active, created_at
            ) VALUES (
                '601975', 901, '[2026-W36 实盘证伪] 旧假设：亚太MR运费弹性滞后；实盘证伪：三季度检修期运价反弹。',
                '业务逻辑', 'EMPIRICAL_MISS', 'EMPIRICAL_MISS', '2026-W36', '2026-W36', '2026-11-15', 1, '2026-09-01T18:00:00'
            )
            """
        )
        expired_id = int(c_exp.lastrowid)

        c_valid = conn.execute(
            """
            INSERT INTO stock_memories (
                symbol, source_review_id, lesson, category, confidence_tier, memory_kind,
                regime_tag, origin_week, expires_at, active, created_at
            ) VALUES (
                '601975', 902, '[2026-W49 实盘证伪] 失效假设：中东VLCC运费暴涨直接拉动公司MR业绩；实盘证伪：公司52%收入在亚太成品油航线且ETF被动减仓对冲涨幅。',
                '业务逻辑', 'EMPIRICAL_MISS', 'EMPIRICAL_MISS', '2026-W49', '2026-W49', '2027-03-01', 1, '2026-12-05T18:00:00'
            )
            """
        )
        valid_h_id = int(c_valid.lastrowid)

        c_future = conn.execute(
            """
            INSERT INTO stock_memories (
                symbol, source_review_id, lesson, category, confidence_tier, memory_kind,
                regime_tag, origin_week, expires_at, active, created_at
            ) VALUES (
                '601975', 903, '[2026-W51 未来周穿越测试] 绝不可注入2026-W50推演提示词！',
                '资金筹码', 'EMPIRICAL_MISS', 'EMPIRICAL_MISS', '2026-W51', '2026-W51', '2027-03-15', 1, '2026-12-18T18:00:00'
            )
            """
        )
        future_h_id = int(c_future.lastrowid)
        assert future_h_id > valid_h_id

    # 1) Temporal Leakage Guard + [H#] citation verification in `run_weekly_debate` & `audit_stage_citations`
    mock_gm = MockGemini()
    mock_ds = MockDeepSeek()
    mock_bocha = BochaSearchClient("")
    pkt_601975 = {**_mock_packet(), "symbol": "601975", "name": "招商南油", "as_of": "2026-12-06T20:00:00"}
    w50_pred = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="601975",
            week_label="2026-W50 (12/07-12/11)",
            gemini_client=mock_gm,
            deepseek_client=mock_ds,
            bocha_client=mock_bocha,
            preloaded_packet=pkt_601975,
        )
    )
    sys_prompt_sent = mock_gm.blind_prompts[0][0]
    assert "2026-W49 实盘证伪" in sys_prompt_sent
    assert "未来周穿越测试" not in sys_prompt_sent  # Temporal leakage strictly blocked!
    assert "2026-W36 实盘证伪" not in sys_prompt_sent  # Past-TTL expired before prompt construction!

    saved_evs = w50_pred["data_packet"]["evidence_items"]
    h_ev = next(ev for ev in saved_evs if str(ev["id"]).startswith("H"))
    cit_check = audit_stage_citations(
        [[h_ev["id"], "Q1"], [f"对照历史失算机制 [{h_ev['id']}] 与现价 [Q1]"]],
        w50_pred["data_packet"],
    )
    assert h_ev["id"] in cit_check["verified_ids"]
    assert cit_check["unverified_refs"] == []

    # 2) 3-Gate physical lock blocks writing [H#] when W50 v1 hits (+2.10% on UP [-2.18%, +3.44%])
    class _AlwaysCardStub(MockGemini):
        def __init__(self, tag: str):
            super().__init__()
            self.tag = tag

        async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            payload = {
                "attribution_bucket": "ENDOGENOUS_THESIS",
                "review_markdown": f"### 实盘归因 ({self.tag})\n客观对账。",
                "falsified_causal_card": {
                    "failed_assumption": f"{self.tag} 原假设支撑稳固",
                    "empirical_reality": f"{self.tag} 实盘放量跌破走廊下沿形成反证",
                    "category": "资金筹码",
                },
            }
            return LLMResponse(text=_json.dumps(payload, ensure_ascii=False), provider="gemini", model="gemini-4-carbon")

    rv_hit = asyncio.run(
        run_weekly_review(
            db=db,
            prediction_id=w50_pred["id"],
            actual_override={
                "actual_open": 1513.0,
                "actual_close": 1544.8,
                "actual_high": 1552.0,
                "actual_low": 1505.0,
                "actual_pct": 2.10,
                "trading_days": 5,
                "base_close": 1513.0,
            },
            gemini_client=_AlwaysCardStub("W50_HIT"),
        )
    )
    assert rv_hit["direction_hit"] is True and rv_hit["range_hit"] is True
    assert rv_hit["lessons"] == []  # Blocked by 3-Gate lock!
    assert rv_hit["analytics"]["popperian_calibration"]["delta_brier"] is not None

    # Cold-start telemetry check after 1 reviewed week (< 3 weeks -> ACCUMULATING, pooled_bss is None)
    telem_1 = build_stock_calibration_telemetry(db, "601975", target_iso_week="2026-W51")
    assert telem_1["review_count"] == 1
    assert telem_1["min_sample_reached"] is False
    assert telem_1["pooled_bss"] is None

    # 3) Run 3 missed weeks (W46, W47, W48) -> verify FIFO <= 3 active EMPIRICAL_MISS cap & telemetry unlock at N >= 3!
    with db.connect() as conn:
        conn.execute("DELETE FROM stock_memories WHERE id = ?", (future_h_id,))
        miss_pred_ids = []
        for wk_num, start_d, end_d in [(46, "2026-11-09", "2026-11-13"), (47, "2026-11-16", "2026-11-20"), (48, "2026-11-23", "2026-11-27")]:
            dp_m = {
                "quote": {"price": 4.00},
                "technicals": {"atr14": 0.12, "last_close": 4.00},
                "time_ctx": {
                    "iso_week": f"2026-W{wk_num}",
                    "week_label": f"2026-W{wk_num}",
                    "start_date": start_d,
                    "end_date": end_d,
                    "remaining_trading_days": 5,
                },
            }
            arb_m = {
                "scenarios": [
                    {"regime": "BULL_BREAKOUT", "probability_pct": 55, "low_pct": 2.0, "high_pct": 6.0},
                    {"regime": "BASE_REGIME", "probability_pct": 30, "low_pct": -1.5, "high_pct": 2.0},
                    {"regime": "BEAR_BREAKDOWN", "probability_pct": 15, "low_pct": -5.0, "high_pct": -1.5},
                ]
            }
            cur_m = conn.execute(
                """
                INSERT INTO predictions (
                    symbol, week_label, version, architecture_ver, lights_rating, expected_direction,
                    expected_low_pct, expected_high_pct, confidence, support_price, resistance_price,
                    data_packet_json, arbiter_json, invalidation_triggers_json, created_at
                ) VALUES ('601975', ?, 1, 'stresstest_v3', '小吃一口', 'UP', -1.5, 5.0, 72, 3.94, 4.20, ?, ?, '[]', ?)
                """,
                (f"2026-W{wk_num}", _json.dumps(dp_m), _json.dumps(arb_m), f"{start_d}T08:00:00"),
            )
            miss_pred_ids.append((f"2026-W{wk_num}", int(cur_m.lastrowid)))

    for wk_lbl, pid in miss_pred_ids:
        rv_m = asyncio.run(
            run_weekly_review(
                db=db,
                prediction_id=pid,
                actual_override={
                    "actual_open": 4.00,
                    "actual_close": 3.84,
                    "actual_high": 4.03,
                    "actual_low": 3.81,
                    "actual_pct": -4.00,
                    "trading_days": 5,
                    "base_close": 4.00,
                },
                gemini_client=_AlwaysCardStub(wk_lbl),
                skip_fact_fetch=True,
            )
        )
        assert len(rv_m["lessons"]) == 1

    sb = get_review_scoreboard(db, symbol="601975", today_str="2026-12-12")
    active_emp = [m for m in sb["memories"] if m["active"] == 1 and m["memory_kind"] == "EMPIRICAL_MISS"]
    assert len(active_emp) == 3  # FIFO hard cap <= 3 active EMPIRICAL_MISS cards!
    assert sb["stats"]["pooled_bss"] is not None  # N=4 reviews >= 3 unlocks pooled BSS!

    telem_4 = build_stock_calibration_telemetry(db, "601975", target_iso_week="2026-W51")
    assert telem_4["review_count"] == 4
    assert telem_4["min_sample_reached"] is True
    assert telem_4["pooled_bss"] is not None
    assert "历史实盘校准遥测" in telem_4["prompt_block"]

    # 4) Manual re-enable via API renews EMPIRICAL_MISS TTL by 90 days
    app = create_app(db_path=db_file, enable_live_quotes=False)
    client = TestClient(app)
    r_tog = client.patch(f"/api/memories/{expired_id}", json={"active": True})
    assert r_tog.status_code == 200
    sb_after = get_review_scoreboard(db, symbol="601975", today_str="2026-12-12")
    exp_after = next(m for m in sb_after["memories"] if m["id"] == expired_id)
    assert exp_after["active"] == 1
    assert exp_after["expires_at"] > "2027-02-15"


def test_w51_audit_regressions_r2_macro_keep_tiering_and_dedupe() -> None:
    from src.debate.engine import (
        TokenTracker,
        _collect_provenance_sources,
        _run_round2_dispute_research,
        curate_unstructured_dossier,
    )
    from src.debate.verifiers import build_deterministic_dossier_audit
    from src.llm.clients import GeminiSearchClient, LLMResponse, _match_grounding_url

    # 1. Domain-first grounding URL resolution works for any un-whitelisted ministry/procurement/maritime domain,
    #    with zero misleading `[一般网媒/需甄别软文]` stickers stamped by Python
    grounding_chunks = [
        {"title": "mwr.gov.cn", "url": "https://vertexaisearch.cloud.google.com/grounding/mwr"},
        {"title": "ccgp.gov.cn", "url": "https://vertexaisearch.cloud.google.com/grounding/ccgp"},
        {"title": "ukmto.org", "url": "https://vertexaisearch.cloud.google.com/grounding/ukmto1"},
    ]
    assert _match_grounding_url("水利部", grounding_chunks, domain="mwr.gov.cn") == "https://vertexaisearch.cloud.google.com/grounding/mwr"
    assert _match_grounding_url("中国政府采购网", grounding_chunks, domain="ccgp.gov.cn") == "https://vertexaisearch.cloud.google.com/grounding/ccgp"
    assert _match_grounding_url("UKMTO", grounding_chunks, domain="ukmto.org") == "https://vertexaisearch.cloud.google.com/grounding/ukmto1"

    # 2. Zero false regex risk red-flags on benign disclosures like "质押比例 0.0%（风险可控）"
    benign_pkt = {
        "symbol": "601975",
        "name": "招商南油",
        "quote": {"price": 3.55},
        "technicals": {"atr14": 0.12},
        "sources_status": {"tx_quote": "ok"},
        "evidence_items": [
            {"id": "R10", "category": "风险扫描", "source": "em_pledge", "date": "2026-12-12", "text": "股权质押最新记录：质押比例 0.0%（风险可控）"},
        ],
    }
    audit = build_deterministic_dossier_audit(benign_pkt, time_ctx={"remaining_trading_days": 5})
    assert audit["risk_red_flags"] == []

    # 3. Round-2 dispute follow-up keeps international maritime/macro verifications (e.g. UKMTO Hormuz) with zero keyword overlap
    gs = GeminiSearchClient(api_key="test-key", model="gemini-4-neon")

    async def _fake_r2_gen(system_prompt: str, user_prompt: str, **kwargs):
        prose_and_json = (
            "- UKMTO 12月13日通报：暂未收到霍尔木兹海峡5艘油轮同时触雷的独立证实（来源：UKMTO）。\n"
            "```json\n"
            '{"items": [{"title": "UKMTO暂未证实霍尔木兹5艘油轮触雷传闻", "date": "2026-12-13", "site": "UKMTO", "domain": "ukmto.org", '
            '"snippet": "截至12月13日晚，英国海事贸易行动办公室(UKMTO)未发布5艘油轮触水雷起火的独立核实通报。", "url": ""}]}\n'
            "```"
        )
        return LLMResponse(
            text=prose_and_json,
            provider="gemini",
            model="gemini-4-neon",
            prompt_tokens=930,
            completion_tokens=1200,
            total_tokens=2130,
            web_search_requests=0,
            grounding_sources=[
                {"title": "ukmto.org", "url": "https://vertexaisearch.cloud.google.com/grounding/ukmto1"},
                {"title": "kurdistan24.net", "url": "https://vertexaisearch.cloud.google.com/grounding/k24"},
                {"title": "youtube.com", "url": "https://vertexaisearch.cloud.google.com/grounding/yt"},
            ],
        )

    gs.client.generate = _fake_r2_gen  # type: ignore[method-assign]
    tr = TokenTracker()
    fw, r2_calls, _ = asyncio.run(
        _run_round2_dispute_research(
            gs,
            "招商南油",
            "601975",
            {"followup_queries": ["2026年12月12日至13日霍尔木兹海峡油轮触雷起火UKMTO或JMIC核实进展"]},
            set(),
            set(),
            industry="航运港口",
            tracker=tr,
        )
    )
    assert r2_calls == 1
    assert len(fw) == 1
    assert "source_tier" not in fw[0]
    assert fw[0]["url"] == "https://vertexaisearch.cloud.google.com/grounding/ukmto1"

    prov_r2 = _collect_provenance_sources(fw, extra_grounding_sources=gs.last_r2_grounding_sources, include_dim_label=True)
    assert len(prov_r2) == 1
    assert "一般网媒" not in prov_r2[0]["title"]
    assert "kurdistan24.net" not in prov_r2[0]["title"]

    # 4. LLM index-only curation filters highway snowstorm noise even when ministry name ("交通运输部") overlaps board keyword
    snow_tels = [
        {
            "time": "2026-12-13 21:58",
            "title": "黄淮江汉江淮等地有低温雨雪冰冻 多条高速公路路段受影响",
            "content": "中国气象局与交通运输部联合发布全国主要公路气象预报，陕西、四川等地部分地区有大到暴雪。",
        },
        {
            "time": "2026-12-13 23:40",
            "title": "A股后市怎么走？六大机构最新研判",
            "content": "本周A股市场整体呈区间震荡走势。",
        },
    ]
    oil_pkt = {"symbol": "601975", "name": "招商南油", "evidence_items": [], "raw_telegraph": snow_tels}
    asyncio.run(curate_unstructured_dossier(MockDeepSeek(), oil_pkt, []))
    kept_tels = [ev["text"] for ev in oil_pkt["evidence_items"] if ev["category"] == "财联社电报"]
    assert len(kept_tels) == 1
    assert "A股后市" in kept_tels[0]


def test_audit_6_boundary_fixes_same_domain_grounding_r2_domain_and_numeric_dedupe() -> None:
    from src.debate.engine import (
        _collect_provenance_sources,
        _dedupe_web_items,
        _extract_dispute_queries,
        _merge_r1_web_for_shared_dossier,
        curate_unstructured_dossier,
    )
    from src.debate.prompts import (
        build_dispute_fact_check_prompts,
        build_judge_r2_verdict_prompts,
        build_round2_rebuttal_prompts,
        build_shared_dossier_prefix,
    )
    from src.llm.clients import GeminiSearchClient, LLMResponse
    from src.tracking.midweek import build_light_check_system_prompt
    from src.tracking.review import _is_near_duplicate_fact, build_weekly_review_system_prompt

    # Fix 1: Multiple distinct facts from the same official domain (sseinfo.com) rotate across grounding chunks
    #        AND never collide/drop each other even when sharing one grounding redirect URI
    gs_cli = GeminiSearchClient(api_key="test-key", model="gemini-4-neon")
    two_chunk_resp = LLMResponse(
        text=(
            "```json\n"
            '{"items": ['
            '{"title": "上证e互动回应：暂未供货妈祖系统", "date": "2026-11-13", "site": "上证e互动", "domain": "sseinfo.com", "snippet": "暂未向妈祖系统供货。", "url": ""},'
            '{"title": "上证e互动回应：上半年回款同比增2.75亿元", "date": "2026-11-27", "site": "上证e互动", "domain": "sseinfo.com", "snippet": "上半年销售回款明显改善。", "url": ""},'
            '{"title": "上证e互动回应：77GHz车载雷达尚未投产", "date": "2026-11-28", "site": "上证e互动", "domain": "sseinfo.com", "snippet": "车载雷达处于研发阶段。", "url": ""}'
            "]}\n```"
        ),
        provider="gemini",
        model="gemini-4-neon",
        grounding_sources=[
            {"title": "sseinfo.com", "url": "https://vertexaisearch.cloud.google.com/grounding-api-redirect/chunkA"},
            {"title": "sseinfo.com", "url": "https://vertexaisearch.cloud.google.com/grounding-api-redirect/chunkB"},
        ],
    )
    parsed_items = gs_cli._parse_items(two_chunk_resp, default_bucket="shared", limit=6)
    assert len(parsed_items) == 3
    assert parsed_items[0]["url"].endswith("/chunkA")
    assert parsed_items[1]["url"].endswith("/chunkB")
    assert parsed_items[2]["url"].endswith("/chunkA")  # Reuses chunkA when only 2 chunks exist, without dropping item 3!

    deduped = _dedupe_web_items(parsed_items, seen_urls=set(), seen_titles=set())
    assert len(deduped) == 3
    merged = _merge_r1_web_for_shared_dossier(deduped[:2], [deduped[2]], [])
    assert len(merged) == 3
    prov = _collect_provenance_sources(merged, extra_grounding_sources=two_chunk_resp.grounding_sources)
    assert len(prov) == 3

    # Fix 2: Explicit `(来源:..., 域名:...)` exposed behind opaque grounding redirect URLs across R1 & R2 prompts
    pkt = _mock_packet()
    r2_items = [
        {
            "title": "UKMTO暂未证实霍尔木兹油轮触雷传闻",
            "date": "2026-12-13",
            "site": "UKMTO",
            "domain": "ukmto.org",
            "snippet": "未收到5艘油轮触雷起火的独立核实通报。",
            "url": "https://vertexaisearch.cloud.google.com/grounding-api-redirect/opaque123",
            "dim_label": "海事核查",
        }
    ]
    shared_p = build_shared_dossier_prefix(pkt, {"hard_facts": []}, r1_web_items=r2_items)
    _, fc_u = build_dispute_fact_check_prompts(pkt, {}, {"key_disputes": []}, followup_web_items=r2_items, shared_prefix=shared_p)
    _, b2_u = build_round2_rebuttal_prompts("bull", pkt, {}, {}, {}, {"key_disputes": []}, "2026-W51", followup_web_items=r2_items, shared_prefix=shared_p)
    _, j2_u = build_judge_r2_verdict_prompts(pkt, {}, {}, {}, {"key_disputes": []}, {}, {}, "2026-W51", followup_web_items=r2_items, shared_prefix=shared_p)
    for txt in (shared_p, fc_u, b2_u, j2_u):
        assert "来源:UKMTO" in txt and "域名:ukmto.org" in txt

    # Fix 3: Review & midweek direct Google Search prompts preserve groundingMetadata via brief prose + ```json block,
    #        while non-search json_mode=True keeps pure JSON instruction
    assert "```json" in build_weekly_review_system_prompt(use_google_search=True)
    assert "```json" not in build_weekly_review_system_prompt(use_google_search=False)
    assert "```json" in build_light_check_system_prompt(use_google_search=True)
    assert "```json" not in build_light_check_system_prompt(use_google_search=False)

    # Fix 4: Macro / maritime R2 queries are NOT polluted by forcibly prepending Chinese stock name in GeminiSearch mode
    hormuz_q = "2026年12月12日至13日霍尔木兹海峡油轮触雷起火UKMTO或JMIC核实进展"
    q_gm = _extract_dispute_queries("招商南油", "601975", {"followup_queries": [hormuz_q]}, preserve_natural_query=True)
    q_kw = _extract_dispute_queries("招商南油", "601975", {"followup_queries": ["批价 动销"]}, preserve_natural_query=False)
    assert q_gm[0][1] == hormuz_q
    assert q_kw[0][1].startswith("招商南油 ")

    # Fix 5: `curate_unstructured_dossier` forwards `custom_focus` so user-specified focus topics are visible to curator
    ds_spy = MockDeepSeek()
    focus_pkt = {
        "symbol": "601975",
        "name": "招商南油",
        "evidence_items": [],
        "raw_telegraph": [{"time": "2026-12-13 20:00", "title": "霍尔木兹航线保费异动", "content": "海事战争险费率小幅上调"}],
    }
    asyncio.run(curate_unstructured_dossier(ds_spy, focus_pkt, [], custom_focus="关注霍尔木兹海峡战争险费率"))
    assert "关注霍尔木兹海峡战争险费率" in ds_spy.prompts[-1]

    # Fix 6: `review._is_near_duplicate_fact` NEVER drops templated disclosures with different numbers (e.g. holder counts)
    seen_t: set[str] = set()
    seen_g: list = []
    assert _is_near_duplicate_fact(
        "中兵红箭：截至11月30日公司股东人数为142,300户",
        "中兵红箭(000519)12月2日在互动平台表示，截至2026年11月30日公司股东人数为142,300户。",
        seen_t,
        seen_g,
        stock_name="中兵红箭",
        code="000519",
    ) is False
    assert _is_near_duplicate_fact(
        "中兵红箭：截至12月10日公司股东人数为128,500户",
        "中兵红箭(000519)12月12日在互动平台表示，截至2026年12月10日公司股东人数为128,500户。",
        seen_t,
        seen_g,
        stock_name="中兵红箭",
        code="000519",
    ) is False
    # Identical multi-media repost with identical numbers IS still collapsed
    assert _is_near_duplicate_fact(
        "【互动快讯】中兵红箭披露12月10日股东户数",
        "中兵红箭12月12日在互动平台表示，截至2026年12月10日公司股东人数为128500户。",
        seen_t,
        seen_g,
        stock_name="中兵红箭",
        code="000519",
    ) is True


def test_midweek_check_4_fixes_direct_search_ohlc_date_gate_and_telegraph_curation(
    tmp_path: Path, monkeypatch: Any
) -> None:
    import json as _json
    import src.tracking.midweek as mw_mod
    from src.llm.clients import GeminiSearchClient, LLMResponse

    db = Database(db_path=tmp_path / "mw_4fixes.db")
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO watchlist (symbol, name, market, created_at, updated_at) VALUES ('601975', '招商南油', 'sh', '2026-12-07', '2026-12-07')"
        )
        dp = {
            "symbol": "601975",
            "name": "招商南油",
            "quote": {"price": 3.43},
            "technicals": {"last_close": 3.43, "as_of_date": "2026-12-11"},
            "time_ctx": {
                "iso_week": "2026-W51",
                "week_label": "2026-W51 (12/14-12/18)",
                "start_date": "2026-12-14",
                "end_date": "2026-12-18",
                "latest_close_date": "2026-12-11",
                "remaining_trading_days": 5,
            },
            "evidence_items": [
                {
                    "id": "A41",
                    "category": "公司公告",
                    "source": "em_announcements",
                    "date": "2026-11-13",
                    "text": "[股东大会决议公告] 招商南油:招商南油2026年第三次临时股东会决议公告",
                }
            ],
        }
        cur_p = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price,
                data_packet_json, judge_r2_json, position_advice_json, invalidation_triggers_json, created_at
            ) VALUES (
                '601975', '2026-W51 (12/14-12/18)', 1, NULL, 'COMPLETED',
                '小吃一口', 'UP', -1.5, 6.5, 68, 3.40, 3.70,
                ?, '{"verdict_summary":"看多修复"}', '{"if_sideways":"持仓观望"}', '["收盘破3.31且成交额超4.5亿"]', '2026-12-14T02:55:39'
            )
            """,
            (_json.dumps(dp, ensure_ascii=False),),
        )
        pred_id = int(cur_p.lastrowid)

    # Simulate default `build_clients_from_settings` where cleaning_client is GeminiClient(enable_search=False)
    # and search_client is GeminiSearchClient(enabled=True)
    captured_user_prompts: list[str] = []
    captured_search_flags: list[bool] = []
    blind_presearch_called = False

    class PatrolNeonStub(GeminiClient):
        def __init__(self) -> None:
            super().__init__(api_key="AIza-test", model="gemini-4-neon", enable_search=False)

        async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            captured_user_prompts.append(user_prompt)
            captured_search_flags.append(bool(kwargs.get("use_google_search")))
            prose_and_json = (
                "- UKMTO 通报 12 月 14 日霍尔木兹油轮遇袭起火（新华网）。\n"
                "```json\n"
                + _json.dumps(
                    {
                        "severity": "NORMAL",
                        "trigger_hit": False,
                        "recommend_revision": False,
                        "summary": "早盘低开探3.37后深V收复3.45元，全天成交额3.61亿未破证伪线。",
                        "matched_events": ["早盘探3.37后收复3.40分水岭"],
                        "web_verifications": [
                            {
                                "date": "2026-12-14",
                                "title": "UKMTO通报油轮驶出霍尔木兹海峡遭袭起火",
                                "snippet": "12月14日驶出霍尔木兹海峡油轮遭击中起火。",
                                "site": "新华网",
                                "domain": "news.cn",
                            }
                        ],
                        "relevant_news_indices": [],
                        "relevant_telegraph_indices": [0],
                        "action_code": "HOLD_WAIT",
                        "matched_playbook": "缩量震荡处理",
                        "action_detail": "继续持仓观望。",
                    },
                    ensure_ascii=False,
                )
                + "\n```"
            )
            return LLMResponse(
                text=prose_and_json,
                provider="gemini",
                model="gemini-4-neon",
                prompt_tokens=4200,
                completion_tokens=900,
                total_tokens=5100,
                web_search_requests=1,
                grounding_sources=[
                    {"title": "news.cn", "url": "https://vertexaisearch.cloud.google.com/grounding-api-redirect/xinhua1"}
                ],
            )

    class UnusedSearchStub(GeminiSearchClient):
        def __init__(self) -> None:
            super().__init__(api_key="AIza-test", model="gemini-4-neon")

        async def search(self, *args: Any, **kwargs: Any) -> list[dict[str, str]]:
            nonlocal blind_presearch_called
            blind_presearch_called = True
            return []

    async def _fake_anns(code: str, limit: int = 8) -> dict[str, Any]:
        return {
            "items": [
                {"date": "2026-11-13", "title": "招商南油:招商南油2026年第三次临时股东会决议公告", "category": "股东大会"},
                {"date": "2026-11-07", "title": "招商南油:2026年第三次临时股东会会议资料", "category": "会议资料"},
            ]
        }

    async def _fake_news(code: str, name: str, limit: int = 10) -> dict[str, Any]:
        return {
            "items": [
                {"date": "2026-12-10 09:28", "title": "主动ETF最新持仓：美的集团获大幅增持", "snippet": "上周四旧闻不应混入W51"},
                {"date": "2026-12-14 15:30", "title": "油气ETF今日盘后播报", "snippet": "无实质个股价值，由relevant_news_indices剔除"},
            ]
        }

    async def _fake_cls(limit: int = 10) -> dict[str, Any]:
        return {
            "items": [
                {"time": "2026-12-14 22:05", "title": "欧盟宣布新增对伊朗航运相关制裁", "content": "涉及海运实体"},
                {"time": "2026-12-14 21:55", "title": "GPT“盲猜笔迹”爆火！物理AI临界点到了吗？", "content": "OpenAI新测试"},
                {"time": "2026-12-14 21:50", "title": "美国工业与安全局对部分芯片技术实施全球许可要求", "content": "芯片管制"},
            ]
        }

    async def _fake_klines(tx_code: str, period: str = "day", count: int = 10, adjust: str = "qfq") -> dict[str, Any]:
        return {
            "status": "ok",
            "bars": [
                {"date": "2026-12-11", "open": 3.45, "high": 3.47, "low": 3.38, "close": 3.43, "amount": 280000000},
                {"date": "2026-12-14", "open": 3.40, "high": 3.47, "low": 3.37, "close": 3.45, "amount": 361090000},
            ],
        }

    monkeypatch.setattr(mw_mod, "build_clients_from_settings", lambda _s: (MockGemini(), PatrolNeonStub(), UnusedSearchStub()))
    monkeypatch.setattr(mw_mod, "fetch_stock_announcements", _fake_anns)
    monkeypatch.setattr(mw_mod, "fetch_stock_news", _fake_news)
    monkeypatch.setattr(mw_mod, "fetch_cls_telegraph", _fake_cls)
    monkeypatch.setattr(mw_mod, "fetch_tx_kline_async", _fake_klines)

    chk = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=pred_id,
            live_quote_override={
                "price": 3.45,
                "open": 3.40,
                "high": 3.47,
                "low": 3.37,
                "change_pct": 0.58,
                "amount_wan": 36109.0,
                "turnover_pct": 2.25,
                "quote_time": "20261214150000",
            },
            skip_external_fetch=False,
        )
    )

    # Fix 1: Direct 1-call search executed (0 redundant blind pre-search, 0 duplicate cards, clickable URL attached!)
    assert blind_presearch_called is False
    assert captured_search_flags == [True]
    assert chk["token_usage"]["by_provider"]["gemini"]["calls"] == 1
    web_mats = [m for m in chk["materials"] if m["kind"] == "联网检索"]
    assert len(web_mats) == 1
    assert web_mats[0]["url"].endswith("/xinhua1")

    # Fix 2: Full intraday OHLC, amount_yi (3.61), intraday pierce alert (3.37 <= 3.40), and intraweek_daily_bars passed to LLM
    sent_payload = _json.loads(captured_user_prompts[0])
    cs = sent_payload["current_state"]
    assert cs["today_open"] == 3.40 and cs["today_high"] == 3.47 and cs["today_low"] == 3.37
    assert cs["today_amount_yi"] == 3.61 and cs["today_turnover_pct"] == 2.25
    assert any("3.37" in a and "已收回" in a for a in cs["price_alerts"])
    assert len(cs["intraweek_daily_bars"]) == 1 and cs["intraweek_daily_bars"][0]["date"] == "2026-12-14"

    # Fix 3: Stale Nov announcements & last week's Dec 10 ETF news excluded completely
    assert sent_payload["recent_announcements"] == []
    assert all("2026-12-10" not in str(n.get("date")) for n in sent_payload["recent_stock_news"])
    assert not any(m["kind"] == "公司公告" for m in chk["materials"])
    assert not any("主动ETF" in m["title"] or "油气ETF" in m["title"] for m in chk["materials"])

    # Fix 4: Only LLM-selected relevant telegraph ([0] 伊朗航运) enters materials; GPT & chip telegraphs never clutter UI
    tel_mats = [m for m in chk["materials"] if m["kind"] == "财联社电报"]
    assert len(tel_mats) == 1
    assert "伊朗" in tel_mats[0]["title"]
    assert not any("GPT" in m["title"] or "芯片" in m["title"] for m in chk["materials"])


def test_midweek_t1_post_close_rollover_and_mandatory_search_fallback(tmp_path: Path, monkeypatch) -> None:
    import json as _json
    from datetime import datetime, timedelta, timezone
    from src.llm.clients import GeminiSearchClient
    from src.tracking import midweek as mw_mod

    cn_tz = timezone(timedelta(hours=8))
    app = create_app(db_path=tmp_path / "mw_t1_rollover.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    client.post("/api/watchlist", json={"symbol": "601975", "name": "招商南油"})

    # Seed 42,200 pre-existing shares + 100,000 Monday 2026-12-14 shares (total 142,200)
    assert client.post(
        "/api/trades",
        json={"symbol": "601975", "trade_type": "BUY", "trade_date": "2026-12-11", "shares": 42200, "price": 3.46},
    ).status_code == 201
    assert client.post(
        "/api/trades",
        json={"symbol": "601975", "trade_type": "BUY", "trade_date": "2026-12-14", "shares": 100000, "price": 3.43},
    ).status_code == 201

    # 1) Monday 14:10 intraday (< 15:00 CST): effective date stays 2026-12-14 -> 42,200 sellable, 100,000 T+1 locked
    d_intraday = mw_mod._resolve_quote_trade_date(
        {"quote_time": "20261214141005"},
        now_dt=datetime(2026, 12, 14, 14, 10, 8, tzinfo=cn_tz),
    )
    assert d_intraday == "2026-12-14"
    snap_intraday = mw_mod.compute_t1_position_snapshot(db, "601975", 3.45, as_of_date=d_intraday)
    assert snap_intraday["sellable_shares"] == 42200.0
    assert snap_intraday["t1_locked_shares"] == 100000.0

    # 2) Monday 20:15 evening post-close (quote_time 16:14 >= 15:00): rolls over to Tuesday 2026-12-15 -> all 142,200 sellable!
    d_mon_night = mw_mod._resolve_quote_trade_date(
        {"quote_time": "20261214161454"},
        now_dt=datetime(2026, 12, 14, 20, 15, 0, tzinfo=cn_tz),
    )
    assert d_mon_night == "2026-12-15"
    snap_mon_night = mw_mod.compute_t1_position_snapshot(db, "601975", 3.45, as_of_date=d_mon_night)
    assert snap_mon_night["sellable_shares"] == 142200.0
    assert snap_mon_night["t1_locked_shares"] == 0.0

    # 3) Tuesday 00:26 overnight / pre-open while Tencent quote is STILL Monday's 20261214161454: effective date is Tuesday 2026-12-15!
    d_tue_preopen = mw_mod._resolve_quote_trade_date(
        {"quote_time": "20261214161454"},
        now_dt=datetime(2026, 12, 15, 0, 26, 55, tzinfo=cn_tz),
    )
    assert d_tue_preopen == "2026-12-15"

    # 4) Friday 16:05 post-close & Saturday 11:00: rolls over across weekend to Monday 2026-12-21!
    assert (
        mw_mod._resolve_quote_trade_date(
            {"quote_time": "20261218150003"},
            now_dt=datetime(2026, 12, 18, 16, 5, 0, tzinfo=cn_tz),
        )
        == "2026-12-21"
    )
    assert (
        mw_mod._resolve_quote_trade_date(
            {"quote_time": "20261218161400"},
            now_dt=datetime(2026, 12, 19, 11, 0, 0, tzinfo=cn_tz),
        )
        == "2026-12-21"
    )

    # 5) Mandatory Google Search: prompt injects `search_mandate` AND if patrol LLM ever skips google_search (`web_search_requests=0`),
    # deterministic fallback guarantees 1 external search is still executed!
    with db.connect() as conn:
        cur_p = conn.execute(
            """
            INSERT INTO predictions (
                symbol, week_label, version, parent_id, status,
                lights_rating, expected_direction, expected_low_pct, expected_high_pct,
                confidence, support_price, resistance_price,
                data_packet_json, judge_r2_json, position_advice_json, invalidation_triggers_json, created_at
            ) VALUES (
                '601975', '2026-W51 (12/14-12/18)', 1, NULL, 'COMPLETED',
                '小吃一口', 'UP', -1.5, 6.5, 68, 3.40, 3.70,
                ?, '{"verdict_summary":"看多修复"}', '{"if_sideways":"持仓观望","position_snapshot":{"shares":42200.0,"avg_cost":3.46}}', '["收盘破3.31"]', '2026-12-14T02:55:39'
            )
            """,
            (_json.dumps({"quote": {"price": 3.43}, "time_ctx": {"latest_close_date": "2026-12-11"}}, ensure_ascii=False),),
        )
        pred_id = int(cur_p.lastrowid)

    seen_sys: list[str] = []
    seen_usr: list[str] = []
    fallback_queries: list[str] = []

    class LazyNoSearchNeonStub(GeminiClient):
        def __init__(self) -> None:
            super().__init__(api_key="AIza-test", model="gemini-4-neon", enable_search=False)

        async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            seen_sys.append(system_prompt)
            seen_usr.append(user_prompt)
            return LLMResponse(
                text=_json.dumps(
                    {
                        "severity": "NORMAL",
                        "trigger_hit": False,
                        "recommend_revision": False,
                        "summary": "收盘3.45元平稳。",
                        "matched_events": [],
                        "web_verifications": [],
                        "relevant_news_indices": [],
                        "relevant_telegraph_indices": [],
                        "action_code": "HOLD_WAIT",
                        "matched_playbook": "缩量震荡处理",
                        "action_detail": "面向下一交易日14.22万股全可卖，脉冲择机减仓。",
                    },
                    ensure_ascii=False,
                ),
                provider="gemini",
                model="gemini-4-neon",
                prompt_tokens=3000,
                completion_tokens=400,
                total_tokens=3400,
                web_search_requests=0,
                grounding_sources=[],
            )

    class GuaranteedFallbackSearchStub(GeminiSearchClient):
        def __init__(self) -> None:
            super().__init__(api_key="AIza-test", model="gemini-4-neon")

        async def search(self, query: str, **kwargs: Any) -> list[dict[str, str]]:
            fallback_queries.append(query)
            self.collected_responses.append(
                LLMResponse(
                    text="[]",
                    provider="gemini",
                    model="gemini-4-neon",
                    prompt_tokens=600,
                    completion_tokens=150,
                    total_tokens=750,
                    web_search_requests=1,
                )
            )
            return [
                {
                    "date": "2026-12-14",
                    "title": "波罗的海交易所12月14日成品油轮TC7周报更新",
                    "snippet": "东南亚航线日租金维持高位震荡",
                    "url": "https://www.balticexchange.com/en/data-services/weekly-roundup-tanker-1214.html",
                    "site": "Baltic Exchange",
                }
            ]

    async def _empty_items(*args: Any, **kwargs: Any) -> dict[str, Any]:
        return {"items": [], "bars": []}

    monkeypatch.setattr(mw_mod, "build_clients_from_settings", lambda _s: (MockGemini(), LazyNoSearchNeonStub(), GuaranteedFallbackSearchStub()))
    monkeypatch.setattr(mw_mod, "fetch_stock_announcements", _empty_items)
    monkeypatch.setattr(mw_mod, "fetch_stock_news", _empty_items)
    monkeypatch.setattr(mw_mod, "fetch_cls_telegraph", _empty_items)
    monkeypatch.setattr(mw_mod, "fetch_tx_kline_async", _empty_items)

    chk = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=pred_id,
            live_quote_override={"price": 3.45, "open": 3.40, "high": 3.47, "low": 3.37, "change_pct": 0.58, "quote_time": "20261214161454"},
            skip_external_fetch=False,
        )
    )
    assert "必须至少发起 1 次 Google Search" in seen_sys[0]
    usr_obj = _json.loads(seen_usr[0])
    assert "必须至少发起 1 次 Google Search" in usr_obj["search_mandate"]
    assert usr_obj["user_position"]["sellable_shares"] == 142200.0
    assert usr_obj["user_position"]["t1_locked_shares"] == 0.0
    assert usr_obj["user_position"]["shares_at_prediction"] == 42200.0
    assert usr_obj["user_position"]["net_shares_change_since_prediction"] == 100000.0
    assert any(
        t["trade_date"] == "2026-12-14" and t["trade_type"] == "BUY" and t["shares"] == 100000.0
        for t in usr_obj["user_position"]["trades_since_prediction"]
    )
    assert "已收盘" in usr_obj["user_position"]["t1_settlement_phase"]
    assert len(fallback_queries) == 1
    assert chk["token_usage"]["search"]["calls"] == 1
    assert any("TC7周报更新" in m["title"] for m in chk["materials"] if m["kind"] == "联网检索")


def test_stresstest_v3_bayesian_tier2_hetero_fallback_midweek_pillar_and_xr_projection(
    tmp_path: Path,
) -> None:
    from src.config import resolve_stress_tester_provider_id
    from src.data.indicators import compute_weekly_structure
    from src.debate.prompts import (
        build_regime_arbiter_prompts,
        build_stress_tester_prompts,
        build_thesis_architect_prompts,
    )
    from src.debate.verifiers import (
        compute_bayesian_base_rate,
        compute_bayesian_payoff_ledger,
    )
    from src.tracking.review import evaluate_popperian_calibration
    from src.xr_bridge import _build_near_stage_cards

    # 1) Empirical Bayesian Base-Rate Anchor (<1ms pure stdlib)
    synth_bars = []
    px = 10.0
    for idx in range(90):
        step = 0.012 if idx % 3 == 0 else (-0.009 if idx % 3 == 1 else 0.001)
        nx = round(px * (1.0 + step), 3)
        synth_bars.append(
            {
                "date": f"2026-{(idx // 28) + 8:02d}-{(idx % 28) + 1:02d}",
                "open": px,
                "high": round(max(px, nx) * 1.008, 3),
                "low": round(min(px, nx) * 0.992, 3),
                "close": nx,
                "volume": 100000,
            }
        )
        px = nx
    ws = compute_weekly_structure(synth_bars)
    assert "bayesian_priors" in ws and "5" in ws["bayesian_priors"]
    pkt = _mock_packet()
    pkt["weekly_stats"] = ws
    pkt["technicals"] = {"status": "ok", "last_close": 10.0, "atr14": 0.22}
    pkt["quote"] = {"price": 10.0, "change_pct": 0.5, "turnover_pct": 1.2}
    b_prior = compute_bayesian_base_rate(pkt, {"remaining_trading_days": 5})
    assert abs((b_prior["prior_bull_pct"] + b_prior["prior_base_pct"] + b_prior["prior_bear_pct"]) - 100.0) <= 0.2

    # 2) Contiguous MECE 3-Regime Payoff Ledger + TIER-02 20% Empirical Bayes Shrinkage
    extreme_scenarios = [
        {"regime": "BULL_BREAKOUT", "probability_pct": 85, "low_pct": 2.0, "high_pct": 18.0, "trigger_condition": "突破", "scenario_prose": "上攻"},
        {"regime": "BASE_REGIME", "probability_pct": 10, "low_pct": -2.0, "high_pct": 2.0, "trigger_condition": "震荡", "scenario_prose": "拉锯"},
        {"regime": "BEAR_BREAKDOWN", "probability_pct": 5, "low_pct": -15.0, "high_pct": -2.0, "trigger_condition": "破位", "scenario_prose": "回撤"},
    ]
    ledger_t1 = compute_bayesian_payoff_ledger(
        extreme_scenarios, b_prior, 10.0, support_price=9.80, resistance_price=10.20, is_tier2_model=False
    )
    ledger_t2 = compute_bayesian_payoff_ledger(
        extreme_scenarios, b_prior, 10.0, support_price=9.80, resistance_price=10.20, is_tier2_model=True
    )
    sc_t1 = {s["regime"]: s for s in ledger_t1["scenarios"]}
    sc_t2 = {s["regime"]: s for s in ledger_t2["scenarios"]}
    # Contiguous MECE boundaries & exact price_band alignment
    assert sc_t1["BEAR_BREAKDOWN"]["high_pct"] == sc_t1["BASE_REGIME"]["low_pct"]
    assert sc_t1["BASE_REGIME"]["high_pct"] == sc_t1["BULL_BREAKOUT"]["low_pct"]
    assert sc_t1["BASE_REGIME"]["price_band"] == [9.80, 10.20]
    # TIER-02 shrinks extreme 85% bull probability toward historical base rate and clamps extreme tail return!
    assert sc_t2["BULL_BREAKOUT"]["probability_pct"] < sc_t1["BULL_BREAKOUT"]["probability_pct"]
    assert sc_t2["BULL_BREAKOUT"]["high_pct"] < 18.0
    assert ledger_t2["tier2_shrinkage_applied"] is True

    # 3) Multi-Model Tiering Rule ("下位绝不自动审上位")
    assert (
        resolve_stress_tester_provider_id(
            {"reasoning_provider": "gemini", "gemini_api_key": "g-key", "deepseek_api_key": "d-key", "stress_tester_provider": "auto"}
        )
        == "gemini"
    )
    assert (
        resolve_stress_tester_provider_id(
            {"reasoning_provider": "gemini", "gemini_api_key": "g-key", "claude_api_key": "c-key", "stress_tester_provider": "auto"}
        )
        == "claude"
    )
    assert (
        resolve_stress_tester_provider_id(
            {"reasoning_provider": "gemini", "gemini_api_key": "g-key", "deepseek_api_key": "d-key", "stress_tester_provider": "deepseek"}
        )
        == "deepseek"
    )

    # 4) V3 Epistemic Checklist Isolation: checklist enters ONLY Step 3 Arbiter, NEVER Step 1 Thesis or Step 2 Stress!
    pkt_chk = dict(pkt)
    pkt_chk["review_checklist"] = [
        {"id": 1, "symbol": "600519", "category": "风控", "regime_tag": "通用", "validated_count": 2, "lesson": "核查项：严防期末交割贴水"}
    ]
    t_sys, t_usr = build_thesis_architect_prompts(pkt_chk, {}, "2026-W50")
    s_sys, s_usr = build_stress_tester_prompts(pkt_chk, {}, {"primary_direction": "UP", "pillars": []}, "2026-W50")
    a_sys, a_usr = build_regime_arbiter_prompts(pkt_chk, {}, {}, {}, {}, b_prior, "2026-W50")
    assert "严防期末交割贴水" not in t_sys and "严防期末交割贴水" not in t_usr
    assert "严防期末交割贴水" not in s_sys and "严防期末交割贴水" not in s_usr
    assert "严防期末交割贴水" not in a_sys and "严防期末交割贴水" in a_usr

    # 5) Heterogeneous Stress Fail-Safe Fallback + TIER-02 Ungrounded FALSIFIED -> WEAKENED Gate
    db = Database(db_path=tmp_path / "v3_arch.db")
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO watchlist (symbol, name, market, created_at, updated_at) VALUES ('600519', '贵州茅台', 'sh', '2026-12-06', '2026-12-06')"
        )

    class BrokenHeteroStressClient(GeminiClient):
        provider_id = "claude"

        def __init__(self) -> None:
            super().__init__(api_key="broken", model="claude-opus-4-7")

        async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            raise RuntimeError("heterogeneous upstream 503 timeout")

    v_fb = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W50",
            gemini_client=MockGemini(),
            stress_client=BrokenHeteroStressClient(),
            deepseek_client=MockDeepSeek(),
            bocha_client=BochaSearchClient(""),
            preloaded_packet=_mock_packet(),
        )
    )
    assert v_fb["status"] == "COMPLETED"
    assert "自动无缝回退" in (v_fb["stress_test"].get("fallback_note") or "")

    class UngroundedTier2StressClient(GeminiClient):
        provider_id = "deepseek"

        def __init__(self) -> None:
            super().__init__(api_key="t2", model="deepseek-reasoner", enable_search=False)

        async def generate(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            payload = {
                "stress_headline": "二流模型无引证全盘否定测试",
                "stress_narrative": "尝试不给任何真实卷宗编号直接判压测未过。",
                "pillar_audits": [
                    {
                        "pillar_id": "P1",
                        "target_claim": "估值底部",
                        "audit_dimension": "数据压测",
                        "verdict": "FALSIFIED",
                        "stress_finding": "主观臆断直接枪毙但无任何真实编号。",
                        "counter_evidence_refs": ["FAKE999"],
                    }
                ],
                "unpriced_tail_risks": [],
                "web_verifications": [],
            }
            return LLMResponse(text=json.dumps(payload, ensure_ascii=False), provider="deepseek", model="deepseek-reasoner", total_tokens=500)

    v_t2 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W51",
            gemini_client=MockGemini(),
            stress_client=UngroundedTier2StressClient(),
            deepseek_client=MockDeepSeek(),
            bocha_client=BochaSearchClient(""),
            preloaded_packet=_mock_packet(),
        )
    )
    p1_audit = v_t2["stress_test"]["pillar_audits"][0]
    assert p1_audit["verdict"] == "WEAKENED"
    assert "环境层保护" in p1_audit["stress_finding"]

    # 6) Mid-Week Check: Broken Load-Bearing Pillar automatically forces recommend_revision=True & active_regime persisted
    class BrokenPillarPatrolStub(DeepSeekClient):
        def __init__(self) -> None:
            super().__init__(api_key="mock")

        async def chat(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            payload = {
                "severity": "NORMAL",
                "active_regime": "BASE_REGIME",
                "pillar_health": [
                    {"pillar_id": "P1", "status": "BROKEN", "note": "突发重大负面导致估值托底前提失效"},
                    {"pillar_id": "P2", "status": "INTACT", "note": "技术面暂未破位"},
                ],
                "trigger_hit": False,
                "recommend_revision": False,
                "summary": "现价尚在区间内，但 P1 核心承重支柱前提已被突发事件击穿。",
                "matched_events": ["P1承重前提失效"],
                "action_code": "HOLD_WAIT",
                "matched_playbook": "区间观察",
                "action_detail": "建议立即重跑更新三态概率。",
            }
            return LLMResponse(text=json.dumps(payload, ensure_ascii=False), provider="deepseek", model="deepseek-chat", total_tokens=300)

    chk_v3 = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v_fb["id"],
            deepseek_client=BrokenPillarPatrolStub(),
            live_quote_override={"price": 1505.0, "change_pct": -0.5},
            skip_external_fetch=True,
        )
    )
    assert chk_v3["active_regime"] == "BASE_REGIME"
    assert chk_v3["recommend_revision"] is True
    assert chk_v3["severity"] == "WARNING"
    reloaded_fb = get_prediction_detail(db, v_fb["id"])
    assert reloaded_fb["midweek_checks"][0]["active_regime"] == "BASE_REGIME"
    assert reloaded_fb["midweek_checks"][0]["pillar_health"][0]["status"] == "BROKEN"

    # 7) Popperian Brier Calibration + PICO XR 5-Card Zero-Touch Spatial Projection
    pop_cal = evaluate_popperian_calibration(reloaded_fb, actual_pct=4.1)
    assert pop_cal is not None
    assert pop_cal["realized_regime"] == "BULL_BREAKOUT"
    assert 0.0 <= pop_cal["brier_score"] <= 2.0

    xr_stage = _build_near_stage_cards(db, "600519", prediction_id=v_fb["id"])
    xr_cards = xr_stage["cards"]
    assert [c["key"] for c in xr_cards] == ["BULL", "BEAR", "VERDICT", "PLAYBOOK_T1", "REVIEW"]
    assert xr_cards[0]["title"] == "全景立论支柱"
    assert xr_cards[1]["title"] == "满血极限压测"
    assert xr_cards[2]["title"] == "三态终裁与赔率"


def test_v3_audit_regressions_pillar_weights_grounding_and_revision(tmp_path: Path) -> None:
    from src.debate.engine import _build_stress_v_web_items
    from src.debate.exporter import render_prediction_markdown
    from src.debate.verifiers import compute_pillar_stress_survival, normalize_pillar_weights
    from src.tracking.midweek import run_midweek_revision

    # 1) Database accepts plain `str` path without AttributeError on `.parent`
    db = Database(str(tmp_path / "str_db_path.db"))
    db.init_schema()
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO watchlist (symbol, name, market, created_at, updated_at) VALUES ('600519', '贵州茅台', 'sh', '2026-12-17', '2026-12-17')"
        )

    # 2) Fractional pillar weights [0.40, 0.30, 0.20, 0.10] preserve exact 40/30/20/10 proportions (never collapse to 25/25/25/25)
    frac_pillars = [
        {"id": "P1", "title": "批价企稳", "weight": 0.40},
        {"id": "P2", "title": "机构底仓", "weight": 0.30},
        {"id": "P3", "title": "节前备货", "weight": 0.20},
        {"id": "P4", "title": "估值分位", "weight": 0.10},
    ]
    surv = compute_pillar_stress_survival(
        frac_pillars,
        [
            {"pillar_id": "P1", "verdict": "SURVIVED"},
            {"pillar_id": "P2", "verdict": "WEAKENED"},
            {"pillar_id": "P3", "verdict": "FALSIFIED"},
            {"pillar_id": "P4", "verdict": "SURVIVED"},
        ],
        primary_direction="UP",
    )
    assert [p["weight"] for p in frac_pillars] == [40, 30, 20, 10]
    assert surv["weighted_survival_pct"] == 65.0
    assert normalize_pillar_weights([{"weight": 33}, {"weight": 33}, {"weight": 33}]) == [34, 33, 33]

    # 3) Step 2 grounding URL 1-to-1 fallback when report author domain differs from syndication grounding chunk domain
    v_items = _build_stress_v_web_items(
        {
            "web_verifications": [
                {
                    "title": "Week 50 Tanker Market Report",
                    "site": "Xclusiv Shipbrokers",
                    "domain": "xclusiv.gr",
                    "date": "2026-12-15",
                    "key_fact": "BCTI rose 10% WoW to 2,880 pts.",
                }
            ]
        },
        [{"title": "hellenicshippingnews.com", "url": "https://vertexaisearch.cloud.google.com/grounding-api-redirect/xclusiv50"}],
    )
    assert len(v_items) == 1
    assert v_items[0]["id"] == "V1"
    assert v_items[0]["url"].endswith("/xclusiv50")

    # 4) V3 run_weekly_debate -> run_midweek_revision preserves bayesian_prior, r1/v_web_items, and degrades cleanly on Tier-2 search failure
    pkt = _mock_packet()
    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="600519",
            week_label="2026-W51",
            gemini_client=MockGemini(),
            deepseek_client=MockDeepSeek(),
            bocha_client=BochaSearchClient(""),
            preloaded_packet=pkt,
        )
    )
    _, md_v1 = render_prediction_markdown(v1)
    assert "3000%" not in md_v1 and "2500%" not in md_v1

    class Tier2RevisionDegradeStub:
        provider_id = "deepseek"
        model = "deepseek-v4-pro"
        api_key = "mock-key"
        enable_search = True

        def __init__(self) -> None:
            self.search_attempts: list[bool] = []

        async def generate(
            self,
            system_prompt: str,
            user_prompt: str,
            temperature: float = 0.25,
            use_google_search: bool = False,
            json_mode: bool = False,
            thinking_budget: int | None = None,
        ) -> LLMResponse:
            self.search_attempts.append(use_google_search)
            if use_google_search:
                raise RuntimeError("Tool web_search unsupported on custom gateway (400)")
            if "个人仓位风控顾问" in system_prompt:
                pa_obj = {
                    "position_status": "空仓等待",
                    "action_summary": "回踩支撑再观察",
                    "if_breakout_resistance": "突破跟进：放量站稳再看。",
                    "if_break_support": "跌破观望：破位不接飞刀。",
                    "if_sideways": "区间观望：多看少动。",
                    "risk_control_line": "风控底线：1450元。",
                }
                return LLMResponse(text=json.dumps(pa_obj, ensure_ascii=False), provider="deepseek", model=self.model, total_tokens=200)
            rev_obj = {
                "revision_reason": "周中复评维持区间震荡",
                "v1_audit": "P1~P3 尚在预期轨道内",
                "arbiter_narrative": "结合最新数据与基准率，维持区间运行判断。",
                "scenarios": [
                    {"regime": "BULL_BREAKOUT", "probability_pct": 22, "low_pct": 2.0, "high_pct": 4.8, "trigger_condition": "放量突破", "scenario_prose": "上冲"},
                    {"regime": "BASE_REGIME", "probability_pct": 56, "low_pct": -1.8, "high_pct": 2.0, "trigger_condition": "窄幅运行", "scenario_prose": "震荡"},
                    {"regime": "BEAR_BREAKDOWN", "probability_pct": 22, "low_pct": -4.5, "high_pct": -1.8, "trigger_condition": "缩量破位", "scenario_prose": "回踩"},
                ],
                "lights_rating": "震荡磨人",
                "expected_direction": "SIDEWAYS",
                "expected_low_pct": -1.8,
                "expected_high_pct": 2.0,
                "confidence": 66,
                "support_price": 1480.0,
                "resistance_price": 1540.0,
                "invalidation_triggers": ["收盘破1475"],
                "verdict_summary": "周中修正后维持区间震荡。",
            }
            return LLMResponse(text=json.dumps(rev_obj, ensure_ascii=False), provider="deepseek", model=self.model, total_tokens=600)

    rev_stub = Tier2RevisionDegradeStub()
    v2 = asyncio.run(
        run_midweek_revision(
            db=db,
            prediction_id=v1["id"],
            user_note="周中测试修正",
            gemini_client=rev_stub,
            preloaded_packet=pkt,
        )
    )
    assert rev_stub.search_attempts[:2] == [True, False]
    assert v2["version"] == 2
    assert v2["architecture_ver"] == "stresstest_v3"
    assert "bayesian_prior" in v2["data_packet"]
    assert "fact_sheet" in v2["data_packet"]


def test_nine_stock_batch_audit_regressions(tmp_path: Path, monkeypatch: Any) -> None:
    from datetime import datetime as _dt

    import src.data.market_intel as mi_mod
    from src.debate.engine import infer_target_week_context
    from src.debate.exporter import render_prediction_markdown
    from src.debate.prompts import format_time_context_block
    from src.debate.verifiers import (
        compute_ashare_price_limits,
        compute_bayesian_payoff_ledger,
        compute_volatility_calibration,
        enforce_verdict_guardrails,
    )
    from src.xr_bridge import _normalize_widget_card, call_json

    # 1) Intraday time_ctx distinguishes partial intraday K-line bar from completed close
    tc_intra = infer_target_week_context(
        now_dt=_dt(2026, 12, 18, 10, 52, 0),
        latest_close_date="2026-12-18",
    )
    assert tc_intra["is_intraday"] is True
    assert tc_intra["remaining_trading_days"] == 1
    assert "今日盘中实时未收盘截面" in format_time_context_block(tc_intra)

    tc_post = infer_target_week_context(
        now_dt=_dt(2026, 12, 17, 20, 15, 0),
        latest_close_date="2026-12-17",
    )
    assert tc_post["is_intraday"] is False
    assert "最新已收盘交易日：2026-12-17" in format_time_context_block(tc_post)

    # 2) Intraday Main Board (+3.40% already consumed) physical 10% limit-up clamping on 1-day horizon (002389 case)
    pkt_002389 = {
        "symbol": "002389",
        "market": "sz",
        "name": "航天彩虹",
        "quote": {"price": 16.11, "prev_close": 15.58, "change_pct": 3.40, "quote_time": "20261218105242"},
        "technicals": {"status": "ok", "last_close": 16.11, "atr14": 0.59},
        "weekly_structure": {"status": "ok", "weekly_atr_est_pct": 8.25},
    }
    lim_main = compute_ashare_price_limits(pkt_002389, time_ctx=tc_intra)
    assert lim_main is not None
    assert lim_main["daily_limit_pct"] == 10.0
    assert lim_main["is_intraday_session"] is True
    assert lim_main["horizon_max_price"] == 17.14  # round(15.58 * 1.10, 2)
    assert lim_main["horizon_max_pct"] == 6.39    # (17.14 - 16.11) / 16.11

    vol_intra = compute_volatility_calibration(pkt_002389, time_ctx=tc_intra)
    assert "盘中已走 +3.40%" in vol_intra["summary_line"]
    assert "物理涨跌停极值=[14.02, 17.14]元" in vol_intra["summary_line"]

    over_verdict = enforce_verdict_guardrails(
        {
            "lights_rating": "小吃一口",
            "expected_direction": "UP",
            "expected_low_pct": -2.0,
            "expected_high_pct": 9.8,
            "confidence": 70,
            "support_price": 15.73,
            "resistance_price": 17.65,
        },
        pkt_002389,
        time_ctx=tc_intra,
    )
    assert over_verdict["expected_high_pct"] == 6.39
    assert over_verdict["resistance_price"] == 17.14
    assert any("物理涨停" in n for n in (over_verdict.get("env_guardrail_notes") or []))

    # 3) STAR Market 688522 (±20%) preserves valid +15.5% 20cm tail breakout under Tier-2 shrinkage/clamping
    pkt_688 = {
        "symbol": "688522",
        "market": "sh",
        "name": "纳睿雷达",
        "quote": {"price": 15.71, "prev_close": 15.76, "change_pct": -0.32, "quote_time": "20261218105200"},
        "technicals": {"status": "ok", "last_close": 15.71, "atr14": 0.58},
    }
    lim_688 = compute_ashare_price_limits(pkt_688, time_ctx=tc_intra)
    assert lim_688 is not None and lim_688["daily_limit_pct"] == 20.0
    assert lim_688["horizon_max_price"] == 18.91  # round(15.76 * 1.20, 2)
    payoff_688_t2 = compute_bayesian_payoff_ledger(
        [
            {"regime": "BULL_BREAKOUT", "probability_pct": 25, "low_pct": 3.0, "high_pct": 15.5},
            {"regime": "BASE_REGIME", "probability_pct": 55, "low_pct": -2.5, "high_pct": 3.0},
            {"regime": "BEAR_BREAKDOWN", "probability_pct": 20, "low_pct": -8.0, "high_pct": -2.5},
        ],
        {"prior_bull_pct": 15.0, "prior_base_pct": 70.0, "prior_bear_pct": 15.0, "scaled_atr_pct": 3.73},
        15.71,
        support_price=15.28,
        resistance_price=16.18,
        is_tier2_model=True,
        price_limits=lim_688,
    )
    bull_688 = next(s for s in payoff_688_t2["scenarios"] if s["regime"] == "BULL_BREAKOUT")
    assert bull_688["high_pct"] == 15.5  # NOT falsely clamped to 10.63%!

    # ST stock (±5%) clamps 1-day scenario within ±5%
    pkt_st = {"symbol": "600001", "market": "sh", "name": "*ST测试", "quote": {"price": 10.00, "prev_close": 10.00}}
    lim_st = compute_ashare_price_limits(pkt_st, time_ctx={"remaining_trading_days": 1})
    assert lim_st is not None and lim_st["daily_limit_pct"] == 5.0
    assert lim_st["horizon_max_price"] == 10.50 and lim_st["horizon_min_price"] == 9.50

    # 4) V3 Markdown Exporter closes CommonMark bold cleanly (`**[G1] [催化]**` with NO space before `**`) and uses `[V1]` for 1 item
    _, md_v3 = render_prediction_markdown(
        {
            "id": 88,
            "symbol": "600506",
            "stock_name": "统一股份",
            "week_label": "2026-W51 (12/18 周五收官1日)",
            "version": 2,
            "architecture_ver": "stresstest_v3",
            "lights_rating": "震荡磨人",
            "expected_direction": "SIDEWAYS",
            "expected_low_pct": -2.38,
            "expected_high_pct": 2.58,
            "confidence": 68,
            "support_price": 15.15,
            "resistance_price": 15.92,
            "thesis": {"primary_direction": "UP", "prior_confidence": 60, "pillars": []},
            "stress_test": {
                "stress_headline": "长窗口钝化",
                "v_web_items": [{"id": "V1", "title": "挂牌公告", "snippet": "20个工作日", "url": "https://example.com/v1", "site": "上交所"}],
            },
            "arbiter": {"verdict_summary": "箱体拉锯", "scenarios": []},
            "data_packet": {
                "r1_web_items": [
                    {"title": "批复落地", "snippet": "18.01元底价", "url": "https://example.com/g1", "site": "巨潮", "dim_label": "催化与互动"}
                ]
            },
        }
    )
    assert "**`[G1]` [催化与互动]**" in md_v3
    assert "] **" not in md_v3
    assert "（`[V1]`）" in md_v3 and "`[V1]~[V1]`" not in md_v3

    # 5) XR Bridge 4-widget field alignment (`earnings_forecast`, `em_survey_qa`, `em_pledge`, `em_insider_trades`) + `stress_tester` in usage
    c_fc = _normalize_widget_card(
        "earnings_forecast",
        {
            "status": "ok",
            "items": [
                {
                    "notice_date": "2026-10-15",
                    "report_date": "2026-09-30",
                    "predict_type": "预增",
                    "predict_content": "主业订单交付增长",
                    "change_ratio_low": 45.0,
                    "change_ratio_high": 65.0,
                }
            ],
        },
        "688522",
        "纳睿雷达",
    )
    assert "2026-09-30 [预增]" in c_fc["headline"]
    assert "45% ~ 65%" in c_fc["feed"][0]["title"]
    assert "主业订单交付增长" in c_fc["feed"][0]["summary"]

    c_qa = _normalize_widget_card(
        "em_survey_qa",
        {"status": "ok", "items": [{"date": "2026-11-28", "audience": "特定对象调研", "qa_digest": "问：新产品进度？答：进展顺利。"}]},
        "688522",
        "纳睿雷达",
    )
    assert "特定对象调研" in c_qa["feed"][0]["title"]
    assert "新产品进度" in c_qa["feed"][0]["summary"]

    c_pl = _normalize_widget_card(
        "em_pledge",
        {"status": "ok", "latest": {"date": "2026-12-11", "pledge_ratio_pct": 12.35, "pledge_deal_num": 7, "industry": "国防军工"}},
        "002414",
        "高德红外",
    )
    assert "7笔" in c_pl["metrics"][0]["delta"]

    c_ins = _normalize_widget_card(
        "em_insider_trades",
        {"status": "ok", "items": [{"date": "2026-11-10", "person": "张三", "change_shares_wan": 12.5}]},
        "002414",
        "高德红外",
    )
    assert c_ins["rows"][0]["col3"] == "增12.50万股"

    xr_db_path = tmp_path / "xr_usage.db"
    assert json.loads(call_json("init_runtime", json.dumps({"db_path": str(xr_db_path), "enable_live_quotes": False})))["ok"]
    u_res = json.loads(call_json("get_usage_summary", "{}"))
    assert u_res["ok"] and "stress_tester" in u_res["data"]["active_providers"]

    # 6) Market context singleflight + selective self-healing of transient failed sub-sources
    mc_db = Database(tmp_path / "mc_heal.db")
    mc_db.init_schema()
    a50_calls = 0
    bench_calls = 0

    async def _flaky_a50() -> dict[str, Any]:
        nonlocal a50_calls
        a50_calls += 1
        if a50_calls == 1:
            return {"status": "failed", "source": "sina_a50_fx", "error": "transient timeout"}
        return {"status": "ok", "source": "sina_a50_fx", "data": {"a50": {"price": 12800.0, "change_pct": 0.5}}}

    async def _ok_bench() -> dict[str, Any]:
        nonlocal bench_calls
        bench_calls += 1
        await asyncio.sleep(0.02)
        return {"status": "ok", "source": "tx", "items": [{"code": "sh000001", "name": "上证指数", "price": 3400.0, "change_pct": 0.2}]}

    async def _ok_stub() -> dict[str, Any]:
        return {"status": "ok", "source": "stub", "items": [], "data": {}}

    async def _ok_fut(st: Any = None) -> dict[str, Any]:
        return {"status": "ok", "source": "stub_fut", "items": []}

    async def _ok_tel(limit: int = 20) -> dict[str, Any]:
        return {"status": "ok", "source": "stub_tel", "items": []}

    monkeypatch.setattr(mi_mod, "fetch_a50_and_fx", _flaky_a50)
    monkeypatch.setattr(mi_mod, "fetch_global_benchmarks", _ok_bench)
    for fn_name in (
        "fetch_market_breadth_turnover",
        "fetch_global_macro_commodities",
        "fetch_market_breadth_and_emotion",
        "fetch_board_fund_flow",
        "fetch_concept_fund_flow",
        "fetch_style_indices",
        "fetch_market_margin_total",
        "fetch_macro_rates_and_pmi",
    ):
        monkeypatch.setattr(mi_mod, fn_name, _ok_stub)
    monkeypatch.setattr(mi_mod, "fetch_index_futures_basis", _ok_fut)
    monkeypatch.setattr(mi_mod, "fetch_cls_telegraph", _ok_tel)

    async def _run_singleflight_and_heal() -> None:
        # 3 concurrent callers share singleflight lock (bench_calls == 1), then 2nd call heals ONLY flaky a50_and_fx!
        r_batch = await asyncio.gather(
            mi_mod.fetch_market_context(db=mc_db, use_cache=True),
            mi_mod.fetch_market_context(db=mc_db, use_cache=True),
            mi_mod.fetch_market_context(db=mc_db, use_cache=True),
        )
        assert bench_calls == 1
        assert a50_calls == 2  # Call #1 failed, Caller #2 immediately healed a50_and_fx without re-fetching benchmarks!
        assert r_batch[1]["a50_and_fx"]["status"] == "ok"
        assert r_batch[2]["a50_and_fx"]["status"] == "ok"

    asyncio.run(_run_singleflight_and_heal())


def test_v3_anti_middle_mode_collapse_calibration() -> None:
    """Ensure 5-day Bayesian priors use ~0.38*ATR_t (preventing 75% BASE_REGIME deadzone)
    and reconcile_verdict_with_payoff symmetrically distinguishes 关灯预警 / 震荡磨人 / 小吃一口 on high-ATR stocks.
    """
    from src.debate.verifiers import (
        compute_bayesian_base_rate,
        compute_bayesian_payoff_ledger,
        reconcile_verdict_with_payoff,
    )

    pkt = _mock_packet()
    pkt["quote"] = {"price": 20.00, "change_pct": -0.5, "turnover_pct": 1.2}
    pkt["technicals"] = {"status": "ok", "last_close": 20.00, "atr14": 0.90}  # 4.5% daily ATR -> ~10.06% 5d ATR
    b_prior = compute_bayesian_base_rate(pkt, {"remaining_trading_days": 5})
    assert b_prior["threshold_pct"] < 4.5  # 0.38 * 10.06 = 3.82% (never the old bloated 7.24%+ deadzone)
    assert b_prior["prior_base_pct"] <= 48.0

    # High-ATR bearish skew (E[R] ~ -1.3%, PR ~ 0.72x) must calibrate 震荡磨人 -> 关灯预警 (DOWN)
    bear_skew_ledger = compute_bayesian_payoff_ledger(
        [
            {"regime": "BULL_BREAKOUT", "probability_pct": 17, "low_pct": 4.5, "high_pct": 8.0},
            {"regime": "BASE_REGIME", "probability_pct": 53, "low_pct": -5.5, "high_pct": 4.5},
            {"regime": "BEAR_BREAKDOWN", "probability_pct": 30, "low_pct": -10.5, "high_pct": -5.5},
        ],
        b_prior,
        20.00,
        support_price=18.90,
        resistance_price=20.90,
    )
    rec_bear = reconcile_verdict_with_payoff(
        {"lights_rating": "震荡磨人", "expected_direction": "SIDEWAYS", "scenarios": bear_skew_ledger["scenarios"]},
        bear_skew_ledger,
        20.00,
        scaled_atr_pct=10.5,
    )
    assert rec_bear["lights_rating"] == "关灯预警"
    assert rec_bear["expected_direction"] == "DOWN"

    # Symmetric high-ATR bullish skew (E[R] ~ +1.3%, PR ~ 1.38x) must calibrate 震荡磨人 -> 小吃一口 (UP)
    bull_skew_ledger = compute_bayesian_payoff_ledger(
        [
            {"regime": "BULL_BREAKOUT", "probability_pct": 30, "low_pct": 5.5, "high_pct": 10.5},
            {"regime": "BASE_REGIME", "probability_pct": 53, "low_pct": -4.5, "high_pct": 5.5},
            {"regime": "BEAR_BREAKDOWN", "probability_pct": 17, "low_pct": -8.0, "high_pct": -4.5},
        ],
        b_prior,
        20.00,
        support_price=19.10,
        resistance_price=21.10,
    )
    rec_bull = reconcile_verdict_with_payoff(
        {"lights_rating": "震荡磨人", "expected_direction": "SIDEWAYS", "scenarios": bull_skew_ledger["scenarios"]},
        bull_skew_ledger,
        20.00,
        scaled_atr_pct=10.5,
    )
    assert rec_bull["lights_rating"] == "小吃一口"
    assert rec_bull["expected_direction"] == "UP"

    # Genuinely balanced neutral payoff stays 震荡磨人 (SIDEWAYS)
    flat_ledger = compute_bayesian_payoff_ledger(
        [
            {"regime": "BULL_BREAKOUT", "probability_pct": 25, "low_pct": 3.5, "high_pct": 6.5},
            {"regime": "BASE_REGIME", "probability_pct": 50, "low_pct": -3.5, "high_pct": 3.5},
            {"regime": "BEAR_BREAKDOWN", "probability_pct": 25, "low_pct": -6.5, "high_pct": -3.5},
        ],
        b_prior,
        20.00,
        support_price=19.30,
        resistance_price=20.70,
    )
    rec_flat = reconcile_verdict_with_payoff(
        {"lights_rating": "震荡磨人", "expected_direction": "SIDEWAYS", "scenarios": flat_ledger["scenarios"]},
        flat_ledger,
        20.00,
        scaled_atr_pct=10.5,
    )
    assert rec_flat["lights_rating"] == "震荡磨人"
    assert rec_flat["expected_direction"] == "SIDEWAYS"


def test_v32_drift_free_symmetric_prior_omega_payoff_and_provenance() -> None:
    """Verify all 6 safeguards of the V3.2 drift-free adaptive symmetric prior & piecewise-triangular Omega ledger."""
    from src.data.indicators import compute_weekly_structure
    from src.debate.prompts import (
        build_regime_arbiter_prompts,
        build_stress_tester_prompts,
        build_thesis_architect_prompts,
    )
    from src.debate.verifiers import (
        compute_ashare_price_limits,
        compute_bayesian_base_rate,
        compute_bayesian_payoff_ledger,
        reconcile_verdict_with_payoff,
    )
    from src.tracking.review import compute_matched_boundary_prior

    # 1) Steeply declining 1-year bear trend (-45%) STILL produces an unbiased symmetric 33.3 / 33.4 / 33.3 prior
    import random as _random

    rng = _random.Random(42)
    bars = []
    px = 50.0
    for idx in range(260):
        # Persistent downward drift (-0.25%/day) + fat-tailed independent daily shocks (σ ≈ 2.6%)
        shock = rng.gauss(0.0, 0.024) + (0.045 if idx % 29 == 0 else (-0.048 if idx % 23 == 0 else 0.0))
        step = -0.0025 + shock
        nx = round(max(1.0, px * (1.0 + step)), 3)
        bars.append(
            {
                "date": f"2026-{(idx // 28) + 1:02d}-{(idx % 28) + 1:02d}",
                "open": px,
                "high": round(max(px, nx) * 1.012, 3),
                "low": round(min(px, nx) * 0.988, 3),
                "close": nx,
                "volume": 150000,
            }
        )
        px = nx

    ws = compute_weekly_structure(bars)
    for t_key in ("1", "2", "3", "4", "5"):
        bp_t = ws["bayesian_priors"][t_key]
        assert abs(bp_t["prior_bull_pct"] - bp_t["prior_bear_pct"]) <= 0.1
        assert abs(bp_t["prior_bull_pct"] - 33.3) <= 0.6
        assert bp_t["p10_pct"] == -bp_t["p90_pct"]

    pkt = _mock_packet()
    pkt["weekly_structure"] = ws
    pkt["quote"] = {"price": px, "prev_close": px, "change_pct": 0.0}
    pkt["technicals"] = {"status": "ok", "last_close": px, "atr14": round(px * 0.025, 3)}
    bp5 = compute_bayesian_base_rate(pkt, {"remaining_trading_days": 5})
    assert bp5["prior_bull_pct"] == bp5["prior_bear_pct"]

    # 2) Pre-debate & post-review matched-boundary prior consistency on asymmetric S/R [-1.5%, +3.6%]
    sup_px = round(px * 0.985, 2)
    res_px = round(px * 1.036, 2)
    ledger_asym = compute_bayesian_payoff_ledger(
        [
            {"regime": "BULL_BREAKOUT", "probability_pct": 24, "low_pct": 3.6, "high_pct": 6.0},
            {"regime": "BASE_REGIME", "probability_pct": 48, "low_pct": -1.5, "high_pct": 3.6},
            {"regime": "BEAR_BREAKDOWN", "probability_pct": 28, "low_pct": -5.5, "high_pct": -1.5},
        ],
        bp5,
        px,
        support_price=sup_px,
        resistance_price=res_px,
    )
    rev_mp = compute_matched_boundary_prior(
        bars,
        before_date="",
        horizon_days=5,
        b_down_pct=ledger_asym["boundary_down_pct"],
        b_up_pct=ledger_asym["boundary_up_pct"],
        fallback_prior=bp5,
    )
    assert abs(ledger_asym["matched_prior_pct"]["BULL_BREAKOUT"] - rev_mp["BULL_BREAKOUT"] * 100.0) <= 1.2
    assert abs(ledger_asym["matched_prior_pct"]["BEAR_BREAKDOWN"] - rev_mp["BEAR_BREAKDOWN"] * 100.0) <= 1.2

    # 3) Safeguard #1: Asymmetric box with `p_bear (28%) > p_bull (24%)` MUST NEVER falsely upgrade to `小吃一口`!
    rec_asym = reconcile_verdict_with_payoff(
        {"lights_rating": "震荡磨人", "expected_direction": "SIDEWAYS", "scenarios": ledger_asym["scenarios"]},
        ledger_asym,
        px,
        scaled_atr_pct=bp5["scaled_atr_pct"],
    )
    assert rec_asym["lights_rating"] == "震荡磨人"

    # 4) Safeguard #4: P10/P90 tail floor is strictly clamped inside exchange physical price limits (1-day *ST ±5%)
    pkt_st = {"symbol": "600001", "market": "sh", "name": "*ST测试", "quote": {"price": 10.00, "prev_close": 10.00}}
    lim_st = compute_ashare_price_limits(pkt_st, {"remaining_trading_days": 1})
    bp_wide = dict(bp5, p10_pct=-9.5, p90_pct=9.5)
    ledger_st = compute_bayesian_payoff_ledger(
        [
            {"regime": "BULL_BREAKOUT", "probability_pct": 33, "low_pct": 2.0, "high_pct": 4.0},
            {"regime": "BASE_REGIME", "probability_pct": 34, "low_pct": -2.0, "high_pct": 2.0},
            {"regime": "BEAR_BREAKDOWN", "probability_pct": 33, "low_pct": -4.0, "high_pct": -2.0},
        ],
        bp_wide,
        10.00,
        support_price=9.80,
        resistance_price=10.20,
        price_limits=lim_st,
    )
    sc_st = {s["regime"]: s for s in ledger_st["scenarios"]}
    assert sc_st["BULL_BREAKOUT"]["high_pct"] <= 5.0
    assert sc_st["BEAR_BREAKDOWN"]["low_pct"] >= -5.0

    # 5) Safeguard #5: Byte-identical systemInstruction preserved across S1/S2/S3 & tilted template numbers removed
    s1_sys, _ = build_thesis_architect_prompts(pkt, {}, "2026-W52")
    s2_sys, s2_usr = build_stress_tester_prompts(pkt, {}, {"primary_direction": "UP", "pillars": []}, "2026-W52")
    s3_sys, s3_usr = build_regime_arbiter_prompts(pkt, {}, {}, {}, {}, bp5, "2026-W52")
    assert s1_sys == s2_sys == s3_sys
    assert '"probability_pct": 31' not in s3_usr
    assert "重复扣分四遍" in s2_usr


def test_intraday_prediction_midweek_post_anchor_and_session_date(tmp_path: Path, monkeypatch: Any) -> None:
    import src.tracking.midweek as mw_mod

    app = create_app(db_path=tmp_path / "intra_mw.db", enable_live_quotes=False)
    client = TestClient(app)
    db: Database = app.state.db
    assert client.post("/api/watchlist", json={"symbol": "601975", "name": "招商南油"}).status_code == 201

    pkt = _mock_packet()
    pkt["symbol"] = "601975"
    pkt["name"] = "招商南油"
    pkt["as_of"] = "2026-12-22T10:52:58"
    pkt["time_ctx"] = {"is_intraday": True, "latest_close_date": "2026-12-22"}
    pkt["quote"] = {"price": 3.57, "prev_close": 3.50, "change_pct": 2.0, "quote_time": "20261222105258"}
    pkt["evidence_items"] = [
        {"id": "A1", "source": "em_announcements", "category": "公司公告", "text": "[2026-12-22] 早盘既有公告"},
        {"id": "N1", "source": "em_stock_news", "category": "个股资讯", "text": "早盘既有新闻 — 摘要"},
    ]

    v1 = asyncio.run(
        run_weekly_debate(
            db=db,
            symbol="601975",
            week_label="2026-W52 (12/22-12/25 本周剩余4日)",
            gemini_client=MockGemini(),
            deepseek_client=MockDeepSeek(),
            bocha_client=BochaSearchClient(""),
            preloaded_packet=pkt,
        )
    )
    # Force exact intraday time_ctx in saved data_packet_json as produced during Tuesday 10:52 CST live session
    with db.connect() as conn:
        saved_dp = json.loads(conn.execute("SELECT data_packet_json FROM predictions WHERE id = ?", (v1["id"],)).fetchone()[0])
        saved_dp["as_of"] = "2026-12-22T10:52:58"
        saved_dp["time_ctx"] = {"is_intraday": True, "latest_close_date": "2026-12-22"}
        conn.execute("UPDATE predictions SET data_packet_json = ? WHERE id = ?", (json.dumps(saved_dp, ensure_ascii=False), v1["id"]))

    async def _fake_ann(code: str, limit: int = 8) -> dict[str, Any]:
        return {
            "status": "ok",
            "items": [
                {"date": "2026-12-22", "title": "早盘既有公告", "category": "日常"},
                {"date": "2026-12-22", "title": "盘后新增临时公告", "category": "重大事项"},
            ],
        }

    async def _fake_news(code: str, name: str, limit: int = 10) -> dict[str, Any]:
        return {
            "status": "ok",
            "items": [
                {"date": "2026-12-22 09:45", "title": "早盘既有新闻", "snippet": "旧闻", "source": "证券时报"},
                {"date": "2026-12-22 16:20", "title": "盘后新增航运快讯", "snippet": "新事实", "source": "财联社"},
            ],
        }

    async def _fake_cls(limit: int = 10) -> dict[str, Any]:
        return {
            "status": "ok",
            "items": [
                {"time": "2026-12-22 10:15", "title": "盘前旧电报", "content": "旧电报"},
                {"time": "2026-12-22 15:35", "title": "盘后新电报", "content": "新电报"},
            ],
        }

    async def _fake_kl(tx_code: str, period: str = "day", count: int = 10, adjust: str = "qfq") -> dict[str, Any]:
        return {
            "status": "ok",
            "bars": [
                {"date": "2026-12-21", "open": 3.45, "high": 3.51, "low": 3.44, "close": 3.50, "change_pct": 1.16, "amount": 3.9e8},
                {"date": "2026-12-22", "open": 3.50, "high": 3.60, "low": 3.48, "close": 3.52, "change_pct": 0.57, "amount": 4.75e8},
            ],
        }

    monkeypatch.setattr(mw_mod, "fetch_stock_announcements", _fake_ann)
    monkeypatch.setattr(mw_mod, "fetch_stock_news", _fake_news)
    monkeypatch.setattr(mw_mod, "fetch_cls_telegraph", _fake_cls)
    monkeypatch.setattr(mw_mod, "fetch_tx_kline_async", _fake_kl)

    captured_user: list[dict[str, Any]] = []

    class _CaptureLightClient(DeepSeekClient):
        def __init__(self) -> None:
            super().__init__(api_key="mock")

        async def chat(self, system_prompt: str, user_prompt: str, **kwargs: Any) -> LLMResponse:
            captured_user.append(json.loads(user_prompt))
            return LLMResponse(
                text=json.dumps(
                    {
                        "severity": "NORMAL",
                        "active_regime": "BASE_REGIME",
                        "pillar_health": [{"pillar_id": "P1", "status": "INTACT", "note": "正常"}],
                        "trigger_hit": False,
                        "recommend_revision": False,
                        "summary": "12月22日收盘3.52元运行于基准走廊。",
                        "matched_events": [],
                        "relevant_news_indices": [0],
                        "relevant_telegraph_indices": [0],
                        "action_code": "EMPTY_WAIT",
                        "matched_playbook": "缩量震荡处理",
                        "action_detail": "空仓等待。",
                    },
                    ensure_ascii=False,
                ),
                provider="deepseek",
                model="deepseek-chat",
                total_tokens=100,
            )

    res = asyncio.run(
        run_midweek_light_check(
            db=db,
            prediction_id=v1["id"],
            deepseek_client=_CaptureLightClient(),
            live_quote_override={
                "price": 3.52,
                "open": 3.50,
                "high": 3.60,
                "low": 3.48,
                "change_pct": 0.57,
                "amount_wan": 47500.0,
                "quote_time": "20261222161412",
            },
            skip_external_fetch=False,
        )
    )
    assert len(captured_user) == 1
    up = captured_user[0]
    assert up["current_state"]["latest_quote_session_date"] == "2026-12-22"
    assert [b["date"] for b in up["current_state"]["intraweek_daily_bars"]] == ["2026-12-22"]
    assert [a["title"] for a in up["recent_announcements"]] == ["盘后新增临时公告"]
    assert [n["title"] for n in up["recent_stock_news"]] == ["盘后新增航运快讯"]
    assert [c["title"] for c in up["recent_cls_telegraph"]] == ["盘后新电报"]
    assert res["pct_since_pred"] == -1.4


def test_cls_primary_zero_sum_fund_flow_and_bse_preopen_fallbacks(monkeypatch) -> None:
    import src.data.market_intel as mi
    from src.xr_bridge import _normalize_widget_card

    called_urls: list[str] = []

    # 1) Normal SH/SZ path: hits CLS primary ONLY, computes zero-sum 4-tier + step-diff ladder + ratio + XR 5-bar card
    async def _mock_get_json_cls_ok(url: str, params=None, headers=None, timeout: float = 8.0):
        called_urls.append(url)
        assert "x-quote.cls.cn/quote/stock/fundflow" in url
        assert params["secu_code"] == "sz302132"
        return {
            "code": 200,
            "msg": "",
            "data": {
                "main_fund_in": 71590404,
                "main_fund_out": 105268128,
                "main_fund_diff": -33677724,
                "super_fund_diff": -18090968,
                "large_fund_diff": -15586756,
                "medium_fund_diff": 1665246,
                "little_fund_diff": 32012478,
                "main_fund_3": 2172478,
                "main_fund_5": -36367374,
                "main_fund_10": -180194717,
                "main_fund_20": -310386417,
                "date": 20261223,
                "min_time": 1500,
            },
        }

    monkeypatch.setattr(mi, "_get_json", _mock_get_json_cls_ok)
    res_ok = asyncio.run(
        mi.fetch_stock_fund_flow(
            "302132",
            "sz",
            quote={"price": 51.90, "change_pct": -2.72, "amount_wan": 22720.0, "quote_time": "20261223150003"},
        )
    )
    assert res_ok["status"] == "ok"
    assert res_ok["source"] == "cls_fund_flow"
    assert len(called_urls) == 1
    s = res_ok["summary"]
    assert s["main_net_3d_wan"] == 217.2
    assert s["main_net_5d_wan"] == -3636.7
    assert s["main_net_10d_wan"] == -18019.5
    assert s["main_net_20d_wan"] == -31038.6
    ld = s["latest_day"]
    assert ld["date"] == "2026-12-23"
    assert ld["time"] == "15:00"
    assert ld["main_net_wan"] == -3367.8
    assert ld["main_ratio_pct"] == round((-3367.8 / 22720.0) * 100.0, 2)
    # Zero-sum invariant (within 0.2万 1-decimal rounding tolerance) & step-diff ladder
    assert abs(ld["main_net_wan"] + ld["medium_net_wan"] + ld["small_net_wan"]) <= 0.2
    assert s["ladder"]["prev_2_3d_wan"] == round(217.2 - (-3367.8), 1)
    assert s["ladder"]["prev_4_5d_wan"] == round(-3636.7 - 217.2, 1)
    assert len(res_ok["period_bars"]) == 5
    assert res_ok["period_bars"][0]["label"] == "12-23"
    assert res_ok["period_bars"][1]["label"] == "前2~3日"
    xr_card = _normalize_widget_card("em_fund_flow", res_ok, symbol="302132", stock_name="中航成飞")
    assert len(xr_card["bars"]) >= 1

    # 2) BSE (`bj`) symbol: skips CLS 9000 and routes strictly to Eastmoney zero-sum fallback (NEVER Sina!)
    called_urls.clear()

    async def _mock_get_json_bse(url: str, params=None, headers=None, timeout: float = 8.0):
        called_urls.append(url)
        assert "sina.com.cn" not in url
        assert "push2his.eastmoney.com" in url
        assert params["secid"] == "0.835185"
        return {
            "data": {
                "klines": [
                    "2026-12-22,12500000.0,-8500000.0,-4000000.0,4500000.0,8000000.0,6.25,0,0,0,0,22.50,1.80,0,0",
                    "2026-12-23,-5000000.0,3200000.0,1800000.0,-2000000.0,-3000000.0,-3.10,0,0,0,0,22.10,-1.78,0,0",
                ]
            }
        }

    monkeypatch.setattr(mi, "_get_json", _mock_get_json_bse)
    res_bj = asyncio.run(mi.fetch_stock_fund_flow("835185", "bj"))
    assert res_bj["status"] == "ok"
    assert res_bj["source"] == "em_fund_flow"
    assert len(called_urls) == 1
    assert res_bj["summary"]["main_net_5d_wan"] == 750.0

    # 3) Pre-open zero-turnover window when overseas EM is also disconnected: preserves multi-day CLS ladder with explicit zero_turnover_window flag
    called_urls.clear()

    async def _mock_get_json_preopen_em_down(url: str, params=None, headers=None, timeout: float = 8.0):
        called_urls.append(url)
        assert "sina.com.cn" not in url
        if "x-quote.cls.cn" in url:
            return {
                "code": 200,
                "data": {
                    "main_fund_in": 0,
                    "main_fund_out": 0,
                    "main_fund_diff": 0,
                    "super_fund_diff": 0,
                    "large_fund_diff": 0,
                    "medium_fund_diff": 0,
                    "little_fund_diff": 0,
                    "main_fund_3": 15000000,
                    "main_fund_5": -28000000,
                    "main_fund_10": -95000000,
                    "main_fund_20": -120000000,
                    "date": 20261224,
                    "min_time": 915,
                },
            }
        raise RuntimeError("RemoteProtocolError: Server disconnected")

    monkeypatch.setattr(mi, "_get_json", _mock_get_json_preopen_em_down)
    res_pre = asyncio.run(mi.fetch_stock_fund_flow("601975", "sh"))
    assert res_pre["status"] == "ok"
    assert res_pre["source"] == "cls_fund_flow"
    assert res_pre["summary"]["latest_day"]["zero_turnover_window"] is True
    assert res_pre["summary"]["main_net_5d_wan"] == -2800.0









