const state = {
  watchlist: [],
  settings: {},
  selectedSymbol: null,
  activePane: "stock", // 'stock' | 'scoreboard' | 'settings'
  chartDays: 65,
  overviewCache: {},
  currentPrediction: null,
  stockPredictions: [],
  debateRunning: false,
  drawerSymbol: null,
};

const TRADE_LABELS = {
  BUY: { text: "买入", cls: "tag-up" },
  SELL: { text: "卖出", cls: "tag-down" },
  INIT: { text: "期初", cls: "tag-neutral" },
  DIVIDEND: { text: "分红", cls: "tag-up" },
  BONUS: { text: "送转", cls: "tag-neutral" },
};

function esc(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function fmtMoney(v, signed = false) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return "--";
  const num = Number(v);
  const sign = signed && num > 0 ? "+" : "";
  return sign + num.toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function fmtPrice(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return "--";
  return Number(v).toFixed(2);
}

function fmtCost(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return "--";
  return Number(v).toFixed(3);
}

function fmtPct(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return "--";
  const num = Number(v);
  return (num > 0 ? "+" : "") + num.toFixed(2) + "%";
}

function fmtYi(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return "--";
  return Number(v).toFixed(2) + " 亿";
}

function colorClass(v) {
  const num = Number(v || 0);
  if (num > 0) return "up";
  if (num < 0) return "down";
  return "flat";
}

function ratingClass(rating) {
  if (!rating) return "neutral";
  if (rating.includes("肉")) return "bullish";
  if (rating.includes("关灯")) return "bearish";
  return "neutral";
}

function ratingTag(rating) {
  if (!rating) return `<span class="tag-pill tag-neutral">未推演</span>`;
  if (rating.includes("肉")) return `<span class="tag-pill tag-up">🔴 ${esc(rating)}</span>`;
  if (rating.includes("关灯")) return `<span class="tag-pill tag-down">🟢 ${esc(rating)}</span>`;
  return `<span class="tag-pill tag-neutral">🟡 ${esc(rating)}</span>`;
}

function showToast(msg) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.classList.add("show");
  clearTimeout(el._timer);
  el._timer = setTimeout(() => el.classList.remove("show"), 3000);
}

async function api(url, options = {}) {
  const res = await fetch(url, {
    headers: { "Content-Type": "application/json" },
    ...options,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.detail || `请求失败 (${res.status})`);
  return data;
}

window.openModal = function (id) {
  document.getElementById(id).classList.add("open");
};

window.closeModal = function (id) {
  document.getElementById(id).classList.remove("open");
};

function showPane(name) {
  state.activePane = name;
  document.querySelectorAll(".pane").forEach((el) => el.classList.toggle("active", el.id === `pane-${name}`));
  document.getElementById("nav-scoreboard").classList.toggle("active", name === "scoreboard");
  document.getElementById("nav-settings").classList.toggle("active", name === "settings");
  if (name === "scoreboard") loadScoreboard();
}

// =====================================================================
// Collapsible Indices (SH default + 7 global/A-share on click) & 15s Market-Hours Refresh
// =====================================================================

function isAnyIndexMarketOpen() {
  // Evaluate in Beijing time (UTC+8)
  const now = new Date();
  const utcMs = now.getTime() + now.getTimezoneOffset() * 60000;
  const bj = new Date(utcMs + 8 * 3600000);
  const day = bj.getDay(); // 0=Sun, 1=Mon ... 6=Sat
  const hm = bj.getHours() * 60 + bj.getMinutes();

  // CN A-share: Mon-Fri 09:15-11:35, 12:55-15:05
  const cnOpen = day >= 1 && day <= 5 && ((hm >= 555 && hm <= 695) || (hm >= 775 && hm <= 905));
  // HKEX: Mon-Fri 09:15-12:05, 12:55-16:10
  const hkOpen = day >= 1 && day <= 5 && ((hm >= 555 && hm <= 725) || (hm >= 775 && hm <= 970));
  // US (covers both DST 21:30-04:00 and Standard 22:30-05:00 Beijing time)
  const usEvening = day >= 1 && day <= 5 && hm >= 1285;
  const usEarlyMorning = day >= 2 && day <= 6 && hm <= 305;

  return cnOpen || hkOpen || usEvening || usEarlyMorning;
}

async function loadIndices() {
  try {
    const data = await api("/api/market/indices");
    const items = data.indices || [];
    const sh = items.find((x) => x.tx_code === "sh000001") || items[0];
    const others = items.filter((x) => !sh || x.tx_code !== sh.tx_code);

    if (sh) {
      const cls = colorClass(sh.change_pct);
      const priceEl = document.getElementById("sh-price");
      const pctEl = document.getElementById("sh-pct");
      priceEl.textContent = fmtPrice(sh.price);
      pctEl.textContent = fmtPct(sh.change_pct);
      pctEl.className = "idx-pct " + cls;
    }

    const grid = document.getElementById("indices-popover-grid");
    grid.innerHTML = others.length
      ? others
          .map((idx) => {
            const cls = colorClass(idx.change_pct);
            return `
              <div class="pop-idx-card">
                <div>
                  <div class="pop-idx-name">${esc(idx.short_name || idx.name)}</div>
                  <div class="pop-idx-price">${fmtPrice(idx.price)}</div>
                </div>
                <div class="pct-pill ${cls}" style="min-width:58px; font-size:11.5px;">${fmtPct(idx.change_pct)}</div>
              </div>
            `;
          })
          .join("")
      : `<div class="muted small">暂无更多指数数据</div>`;

    const statusEl = document.getElementById("indices-market-status");
    const open = isAnyIndexMarketOpen();
    const ts = new Date().toLocaleTimeString("zh-CN", { hour12: false });
    statusEl.textContent = open ? `● 开盘时段 · 每15秒刷新 (${ts})` : `休市 · 更新于 ${ts}`;
  } catch (_) {
    document.getElementById("sh-price").textContent = "--";
  }
}

async function loadWatchlist(keepSelection = true) {
  try {
    const data = await api("/api/watchlist?refresh_quotes=true");
    state.watchlist = data.items || [];
    renderMiniSummary(data.summary);
    renderWatchlistCards();

    const exists = keepSelection && state.selectedSymbol && state.watchlist.some((x) => x.symbol === state.selectedSymbol);
    if (!exists) {
      state.selectedSymbol = null;
      document.getElementById("stock-empty-welcome").style.display = "flex";
      document.getElementById("stock-detail-content").style.display = "none";
      renderWatchlistCards();
      return;
    }

    if (state.activePane === "stock") {
      await selectStock(state.selectedSymbol, false);
    } else {
      renderWatchlistCards();
    }
  } catch (err) {
    showToast("加载自选股失败：" + err.message);
  }
}

function renderMiniSummary(s) {
  const miniEl = document.getElementById("portfolio-mini");
  if (!state.watchlist.length) {
    miniEl.style.display = "none";
    return;
  }
  miniEl.style.display = "flex";
  document.getElementById("mini-mv").textContent = `¥${fmtMoney(s.total_market_value)}`;
  const dCls = colorClass(s.total_day_pnl);
  const uCls = colorClass(s.total_unrealized_pnl);
  document.getElementById("mini-pnl").innerHTML =
    `<span class="${dCls}">${fmtMoney(s.total_day_pnl, true)}</span> / <span class="${uCls}">${fmtMoney(s.total_unrealized_pnl, true)}</span>`;
}

function renderWatchlistCards() {
  const container = document.getElementById("watchlist-cards");
  const cardsHtml = state.watchlist
    .map((item) => {
      const active = state.activePane === "stock" && state.selectedSymbol === item.symbol ? "active" : "";
      const price = item.quote?.price;
      const pct = item.quote?.change_pct;
      const pillCls = colorClass(pct);
      const heldDot = item.position.shares > 0 ? `<span class="sc-hold-dot" title="当前持仓 ${item.position.shares} 股"></span>` : "";
      const lp = item.latest_prediction ? `· ${esc(item.latest_prediction.lights_rating)}` : "";

      return `
        <div class="stock-card ${active}" onclick="selectStock('${item.symbol}', true)">
          <div class="sc-left">
            <div class="sc-name">${esc(item.name)}</div>
            <div class="sc-code-row">
              ${heldDot}
              <span>${item.symbol}</span>
              ${lp ? `<span style="color:var(--text-muted);">${lp}</span>` : ""}
            </div>
          </div>
          <div class="sc-right">
            <div class="sc-price">${price != null ? "¥" + fmtPrice(price) : "--"}<span class="sc-currency">CNY</span></div>
            <div class="pct-pill ${pillCls}">${pct != null ? fmtPct(pct) : "--"}</div>
          </div>
        </div>
      `;
    })
    .join("");

  const addBtnHtml = `
    <button type="button" class="add-stock-card" onclick="openModal('modal-add-stock')">
      <span>＋</span>
      <span>添加自选</span>
    </button>
  `;

  container.innerHTML = cardsHtml + addBtnHtml;
}

// =====================================================================
// Right Detail Pane: Hero + Interactive SVG Line Chart + Key Stats + News
// =====================================================================

window.selectStock = async function (symbol, switchToStockPane = true) {
  state.selectedSymbol = symbol;
  if (switchToStockPane) showPane("stock");
  renderWatchlistCards();

  const item = state.watchlist.find((x) => x.symbol === symbol);
  if (!item) return;

  document.getElementById("stock-empty-welcome").style.display = "none";
  document.getElementById("stock-detail-content").style.display = "block";

  // Instant optimistic render from watchlist cache
  renderHeroAndPosition(item, null);

  // Parallel load: overview (K-line + news + 52w) + predictions for this symbol
  try {
    const [overview, predList] = await Promise.all([
      api(`/api/stocks/${symbol}/overview?count=260`),
      api(`/api/predictions?symbol=${symbol}&limit=10`),
    ]);
    state.overviewCache[symbol] = overview;
    state.stockPredictions = predList.items || [];

    renderHeroAndPosition(item, overview);
    renderStockNews(overview.news || [], overview.announcements || []);

    if (state.stockPredictions.length) {
      const detail = await api(`/api/predictions/${state.stockPredictions[0].id}`);
      state.currentPrediction = detail.prediction;
      renderStockPredictionsUI();
    } else {
      state.currentPrediction = null;
      renderStockPredictionsUI();
    }

    renderPriceChart(overview.bars || [], state.chartDays, state.currentPrediction);
  } catch (err) {
    showToast("加载个股详情失败：" + err.message);
  }
};

function renderHeroAndPosition(item, overview) {
  const q = overview?.quote || item.quote || {};
  const p = item.position || {};
  const name = overview?.name || item.name || item.symbol;
  const exMap = { sh: "SSE · 上交所", sz: "SZSE · 深交所", bj: "BSE · 北交所" };

  document.getElementById("hero-avatar").textContent = name.replace(/[*ST]/g, "").slice(0, 1) || "股";
  document.getElementById("hero-symbol").textContent = item.symbol;
  document.getElementById("hero-name").textContent = name;
  document.getElementById("hero-exchange").textContent = `${exMap[item.market] || item.market.toUpperCase()}${item.note ? " · " + item.note : ""}`;

  const price = q.price;
  const change = q.change;
  const pct = q.change_pct;
  const cls = colorClass(pct);

  document.getElementById("hero-price").textContent = price != null ? `¥${fmtPrice(price)}` : "--";
  const deltaEl = document.getElementById("hero-delta");
  deltaEl.textContent = change != null ? `${change > 0 ? "+" : ""}${fmtPrice(change)}` : "";
  deltaEl.className = "price-delta " + cls;
  const pctEl = document.getElementById("hero-pct");
  pctEl.textContent = pct != null ? fmtPct(pct) : "--";
  pctEl.className = "pct-pill " + cls;

  document.getElementById("stats-quote-time").textContent = q.quote_time ? `行情时点 ${q.quote_time}` : "";

  const amtText = q.amount_wan != null ? (q.amount_wan >= 10000 ? `${(q.amount_wan / 10000).toFixed(2)} 亿` : `${q.amount_wan.toFixed(0)} 万`) : "--";

  // 3-Column Borderless Key Stats Grid (matches reference image)
  const keyStats = [
    ["今开", fmtPrice(q.open)],
    ["52周低", fmtPrice(overview?.low_52w)],
    ["总市值", fmtYi(q.total_mv_yi)],
    ["最低", fmtPrice(q.low)],
    ["52周高", fmtPrice(overview?.high_52w)],
    ["流通市值", fmtYi(q.circ_mv_yi)],
    ["最高", fmtPrice(q.high)],
    ["市盈率 (TTM)", q.pe_ttm != null ? q.pe_ttm.toFixed(2) : "--"],
    ["换手率 / 成交额", `${q.turnover_pct != null ? q.turnover_pct.toFixed(2) + "%" : "--"} · ${amtText}`],
  ];
  document.getElementById("key-stats-grid").innerHTML = keyStats
    .map(([k, v]) => `<div class="ks-row"><span class="ks-label">${k}</span><span class="ks-val">${v}</span></div>`)
    .join("");

  // My Position 3-Column Grid
  const posStats = [
    ["持仓股数", p.shares > 0 ? `${Number(p.shares).toLocaleString()} 股` : "空仓观察"],
    ["持仓均价", p.shares > 0 ? `¥${fmtCost(p.avg_cost)}` : "--"],
    ["浮动盈亏", p.shares > 0 ? `<span class="${colorClass(p.unrealized_pnl)}">${fmtMoney(p.unrealized_pnl, true)} (${fmtPct(p.unrealized_pnl_pct)})</span>` : "--"],
    ["持仓市值", p.shares > 0 ? `¥${fmtMoney(p.market_value)}` : "--"],
    ["摊薄成本", p.shares > 0 ? `¥${fmtCost(p.diluted_cost)}` : "--"],
    ["累计已实现", `<span class="${colorClass(p.realized_pnl)}">${fmtMoney(p.realized_pnl, true)}</span>`],
  ];
  document.getElementById("position-stats-grid").innerHTML = posStats
    .map(([k, v]) => `<div class="ks-row"><span class="ks-label">${k}</span><span class="ks-val">${v}</span></div>`)
    .join("");
}

function renderPriceChart(allBars, days, prediction = null) {
  const svg = document.getElementById("price-chart-svg");
  const tooltip = document.getElementById("chart-tooltip");
  tooltip.style.display = "none";

  const bars = (allBars || []).slice(-days);
  if (bars.length < 2) {
    svg.innerHTML = `<text x="50%" y="50%" text-anchor="middle" fill="#6e6e73" font-size="13">暂无足够历史 K 线数据</text>`;
    return;
  }

  const W = 880, H = 240;
  const padL = 50, padR = 16, padT = 16, padB = 26;
  const plotW = W - padL - padR;
  const plotH = H - padT - padB;

  const closes = bars.map((b) => Number(b.close));
  let minV = Math.min(...closes);
  let maxV = Math.max(...closes);

  // Include support/resistance in scale only if close enough
  const sup = prediction?.support_price;
  const res = prediction?.resistance_price;
  if (sup && sup >= minV * 0.85 && sup <= maxV * 1.15) minV = Math.min(minV, sup);
  if (res && res >= minV * 0.85 && res <= maxV * 1.15) maxV = Math.max(maxV, res);

  const range = maxV - minV || 1;
  minV -= range * 0.08;
  maxV += range * 0.08;

  const xOf = (i) => padL + (i / (bars.length - 1)) * plotW;
  const yOf = (v) => padT + ((maxV - v) / (maxV - minV)) * plotH;

  const isUp = closes[closes.length - 1] >= closes[0];
  const strokeColor = isUp ? "#e24c4b" : "#2eb86b";
  const gradId = isUp ? "gradUp" : "gradDown";

  const pts = bars.map((b, i) => `${xOf(i).toFixed(1)},${yOf(Number(b.close)).toFixed(1)}`).join(" ");
  const areaPts = `${xOf(0).toFixed(1)},${(padT + plotH).toFixed(1)} ${pts} ${xOf(bars.length - 1).toFixed(1)},${(padT + plotH).toFixed(1)}`;

  // 4 clean Y-axis ticks
  const ticks = [0, 0.33, 0.66, 1].map((t) => minV + (maxV - minV) * t);
  const yLabels = ticks
    .map((val) => {
      const y = yOf(val);
      return `
        <line x1="${padL}" y1="${y.toFixed(1)}" x2="${W - padR}" y2="${y.toFixed(1)}" stroke="rgba(255,255,255,0.04)" stroke-width="1" />
        <text x="${padL - 8}" y="${(y + 4).toFixed(1)}" text-anchor="end" fill="#6e6e73" font-size="11">${val.toFixed(2)}</text>
      `;
    })
    .join("");

  // Optional Support / Resistance subtle dashed lines
  let srLines = "";
  if (sup && sup >= minV && sup <= maxV) {
    const y = yOf(sup);
    srLines += `
      <line x1="${padL}" y1="${y.toFixed(1)}" x2="${W - padR}" y2="${y.toFixed(1)}" stroke="rgba(46,184,107,0.55)" stroke-dasharray="4 4" stroke-width="1" />
      <text x="${W - padR - 4}" y="${(y - 4).toFixed(1)}" text-anchor="end" fill="#2eb86b" font-size="10">支撑 ¥${Number(sup).toFixed(2)}</text>
    `;
  }
  if (res && res >= minV && res <= maxV) {
    const y = yOf(res);
    srLines += `
      <line x1="${padL}" y1="${y.toFixed(1)}" x2="${W - padR}" y2="${y.toFixed(1)}" stroke="rgba(226,76,75,0.55)" stroke-dasharray="4 4" stroke-width="1" />
      <text x="${W - padR - 4}" y="${(y - 4).toFixed(1)}" text-anchor="end" fill="#e24c4b" font-size="10">压力 ¥${Number(res).toFixed(2)}</text>
    `;
  }

  svg.innerHTML = `
    <defs>
      <linearGradient id="${gradId}" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stop-color="${strokeColor}" stop-opacity="0.22" />
        <stop offset="100%" stop-color="${strokeColor}" stop-opacity="0.0" />
      </linearGradient>
    </defs>
    ${yLabels}
    <line x1="${padL}" y1="${padT}" x2="${padL}" y2="${padT + plotH}" stroke="rgba(255,255,255,0.12)" stroke-width="1" />
    <line x1="${padL}" y1="${padT + plotH}" x2="${W - padR}" y2="${padT + plotH}" stroke="rgba(255,255,255,0.12)" stroke-width="1" />
    ${srLines}
    <polygon points="${areaPts}" fill="url(#${gradId})" />
    <polyline points="${pts}" fill="none" stroke="${strokeColor}" stroke-width="2" stroke-linejoin="round" stroke-linecap="round" />
    <line id="chart-cross-x" x1="0" y1="${padT}" x2="0" y2="${padT + plotH}" stroke="rgba(255,255,255,0.28)" stroke-dasharray="3 3" style="display:none;" />
    <circle id="chart-cross-dot" cx="0" cy="0" r="4" fill="${strokeColor}" stroke="#fff" stroke-width="1.5" style="display:none;" />
  `;

  // Interactive hover crosshair
  svg.onmousemove = (evt) => {
    const rect = svg.getBoundingClientRect();
    const relX = ((evt.clientX - rect.left) / rect.width) * W;
    const ratio = Math.max(0, Math.min(1, (relX - padL) / plotW));
    const idx = Math.round(ratio * (bars.length - 1));
    const b = bars[idx];
    const cx = xOf(idx);
    const cy = yOf(Number(b.close));

    const crossX = svg.querySelector("#chart-cross-x");
    const dot = svg.querySelector("#chart-cross-dot");
    if (crossX && dot) {
      crossX.setAttribute("x1", cx.toFixed(1));
      crossX.setAttribute("x2", cx.toFixed(1));
      crossX.style.display = "block";
      dot.setAttribute("cx", cx.toFixed(1));
      dot.setAttribute("cy", cy.toFixed(1));
      dot.style.display = "block";
    }
    tooltip.style.display = "block";
    tooltip.innerHTML = `<strong>${b.date}</strong> · 收 ¥${fmtPrice(b.close)} · 开 ¥${fmtPrice(b.open)} · 高 ¥${fmtPrice(b.high)} · 低 ¥${fmtPrice(b.low)}`;
  };
  svg.onmouseleave = () => {
    const crossX = svg.querySelector("#chart-cross-x");
    const dot = svg.querySelector("#chart-cross-dot");
    if (crossX) crossX.style.display = "none";
    if (dot) dot.style.display = "none";
    tooltip.style.display = "none";
  };
}

function renderStockNews(news, announcements) {
  const grid = document.getElementById("stock-news-grid");
  const merged = [
    ...(announcements || []).slice(0, 2).map((a) => ({
      meta: `交易所公告 · ${a.date}${a.is_risk_flag ? " · ⚠️风险关注" : ""}`,
      title: a.title,
      snippet: a.category || "上市公司公告",
      url: "",
    })),
    ...(news || []).slice(0, 6).map((n) => ({
      meta: `${n.source || "东财资讯"} · ${n.date}`,
      title: n.title,
      snippet: n.snippet || "",
      url: n.url || "",
    })),
  ].slice(0, 6);

  if (!merged.length) {
    grid.innerHTML = `<div class="muted small">暂无最新资讯与公告</div>`;
    return;
  }

  grid.innerHTML = merged
    .map((card) => {
      const tag = card.url ? "a" : "div";
      const attrs = card.url ? `href="${esc(card.url)}" target="_blank"` : "";
      return `
        <${tag} class="news-card" ${attrs}>
          <div class="news-meta">${esc(card.meta)}</div>
          <div class="news-title">${esc(card.title)}</div>
          ${card.snippet ? `<div class="news-snippet">${esc(card.snippet)}</div>` : ""}
        </${tag}>
      `;
    })
    .join("");
}

// =====================================================================
// Inline Stock Predictions, Streaming Debate & Tracking
// =====================================================================

function renderStockPredictionsUI() {
  const pillsEl = document.getElementById("stock-version-pills");
  const area = document.getElementById("stock-prediction-area");

  if (!state.stockPredictions.length && !state.currentPrediction) {
    pillsEl.innerHTML = "";
    area.innerHTML = `<div class="muted small">当前标的还没有下周推演记录，点击上方「🚀 满血两轮推演」即可开启多空两轮对抗推演。</div>`;
    return;
  }

  pillsEl.innerHTML = state.stockPredictions
    .slice(0, 6)
    .map((p) => {
      const active = state.currentPrediction && state.currentPrediction.id === p.id ? "active" : "";
      return `<button class="ver-pill ${active}" onclick="switchStockPrediction(${p.id})">${esc(p.week_label.split(" ")[0])} v${p.version}</button>`;
    })
    .join("");

  const p = state.currentPrediction;
  if (!p) return;
  const j2 = p.judge_r2 || {};
  const j1 = p.judge_r1 || {};
  const pa = p.position_advice || {};
  const triggers = p.invalidation_triggers || [];
  const dp = p.data_packet || {};
  const checks = p.midweek_checks || [];
  const rev = p.weekly_review;

  const renderSideR1 = (cls, title, data) => `
    <div class="side-box ${cls}">
      <div style="display:flex; justify-content:space-between; align-items:center;">
        <strong>${title}</strong>
        <span class="tag-pill tag-neutral">力度 ${data?.stance_strength ?? "--"}/10</span>
      </div>
      <div class="small" style="margin:6px 0;">${esc(data?.core_thesis || "")}</div>
      ${(data?.points || [])
        .map(
          (pt) => `
        <div class="point-item">
          <div style="display:flex; justify-content:space-between; font-weight:650; font-size:12.5px;">
            <span>${esc(pt.title)}</span><span class="muted">${pt.confidence ?? "--"}%</span>
          </div>
          <div class="muted small" style="margin-top:4px;">${esc(pt.reasoning)}</div>
          <div>${(pt.evidence_refs || []).map((r) => `<span class="ev-tag">${esc(r)}</span>`).join("")}</div>
        </div>
      `
        )
        .join("")}
      ${
        (data?.web_sources || []).length
          ? `<div style="margin-top:8px;">${data.web_sources
              .slice(0, 5)
              .map((s) => `<a class="ev-tag" href="${esc(s.url)}" target="_blank">🔗 ${esc((s.title || s.url).slice(0, 20))}</a>`)
              .join("")}</div>`
          : ""
      }
    </div>
  `;

  const renderSideR2 = (cls, title, data) => `
    <div class="side-box ${cls}">
      <div style="display:flex; justify-content:space-between;">
        <strong>${title}</strong>
        <span class="tag-pill tag-neutral">二轮信心 ${data?.updated_confidence ?? "--"}%</span>
      </div>
      ${(data?.rebuttals || [])
        .map(
          (r) => `
        <div class="point-item">
          <div style="font-weight:650; font-size:12.5px;">反驳：${esc(r.target_opponent_point)}</div>
          <div class="muted small" style="margin-top:3px;">${esc(r.counter_argument)}</div>
        </div>
      `
        )
        .join("")}
      ${(data?.answers_to_judge || [])
        .map(
          (a) => `
        <div class="point-item">
          <div style="font-weight:650; font-size:12.5px;">答裁判：${esc(a.question)}</div>
          <div class="muted small" style="margin-top:3px;">${esc(a.answer)}</div>
        </div>
      `
        )
        .join("")}
      ${data?.closing_statement ? `<div class="small" style="margin-top:8px; color:var(--text-primary);"><strong>结辩：</strong>${esc(data.closing_statement)}</div>` : ""}
    </div>
  `;

  const actionButtons =
    p.id > 0
      ? `
      <div style="display:flex; gap:8px; flex-wrap:wrap; margin-bottom:12px;">
        <button class="pill-btn sm" onclick="triggerMidweekCheck(${p.id})">🔍 周中轻量巡检 (DeepSeek)</button>
        <button class="pill-btn sm accent" onclick="triggerMidweekRevision(${p.id})">🚨 黑天鹅深度修正 (生成 v${p.version + 1})</button>
        <button class="pill-btn sm" onclick="triggerWeeklyReview(${p.id})">📝 周末客观复盘</button>
      </div>
    `
      : "";

  area.innerHTML = `
    <div class="sub-tabs" id="inline-pred-tabs">
      <button class="sub-tab-btn active" data-sub="verdict">终审与持仓预案</button>
      <button class="sub-tab-btn" data-sub="rounds">两轮辩论实录</button>
      <button class="sub-tab-btn" data-sub="track">周中追踪 (${checks.length}) & 复盘</button>
      <button class="sub-tab-btn" data-sub="evidence">17源一手证据 (${(dp.evidence_items || []).length})</button>
    </div>

    <div class="sub-pane active" id="sub-verdict">
      <div class="verdict-banner">
        <div class="lights-tile ${ratingClass(p.lights_rating)}">
          <span class="muted small">盲测关灯评级 · v${p.version}</span>
          <div class="lights-big">${esc(p.lights_rating || "--")}</div>
          <span class="muted small" style="margin-top:3px;">置信度 ${p.confidence ?? "--"}%</span>
        </div>
        <div>
          <div style="font-size:14.5px; font-weight:650; line-height:1.5;">${esc(j2.verdict_summary || j2.revision_reason || "--")}</div>
          <div class="mini-metrics">
            <div class="mini-metric"><div class="k">预测方向</div><div class="v">${esc(p.expected_direction || "--")}</div></div>
            <div class="mini-metric"><div class="k">预期区间</div><div class="v">${fmtPct(p.expected_low_pct)}~${fmtPct(p.expected_high_pct)}</div></div>
            <div class="mini-metric"><div class="k">支撑位</div><div class="v down">¥${fmtPrice(p.support_price)}</div></div>
            <div class="mini-metric"><div class="k">压力位</div><div class="v up">¥${fmtPrice(p.resistance_price)}</div></div>
          </div>
        </div>
      </div>

      ${
        triggers.length
          ? `<div class="inner-block">
              <h4>🚨 核心证伪红线（周中追踪标尺）</h4>
              <ul class="trigger-ul">${triggers.map((t) => `<li>${esc(t)}</li>`).join("")}</ul>
            </div>`
          : ""
      }

      ${
        j2.detailed_rationale
          ? `<div class="inner-block">
              <h4>📜 裁判终审裁决书（严格盲测）</h4>
              <div class="prose-pre">${esc(j2.detailed_rationale)}</div>
            </div>`
          : ""
      }

      ${
        pa.action_summary
          ? `<div class="inner-block" style="border-color: rgba(245,166,35,0.35);">
              <h4>💼 个性化持仓应对预案（盲测裁决后结合您的持仓生成）</h4>
              <div class="muted small" style="margin-bottom:6px;">${esc(pa.position_status || "")}</div>
              <div style="font-weight:650; color:var(--amber); margin-bottom:10px;">${esc(pa.action_summary)}</div>
              <div class="two-col">
                <div class="mini-metric"><div class="k">若突破压力位</div><div class="small" style="margin-top:3px;">${esc(pa.if_breakout_resistance || "--")}</div></div>
                <div class="mini-metric"><div class="k">若跌破支撑 / 证伪线</div><div class="small" style="margin-top:3px;">${esc(pa.if_break_support || "--")}</div></div>
                <div class="mini-metric"><div class="k">若缩量震荡</div><div class="small" style="margin-top:3px;">${esc(pa.if_sideways || "--")}</div></div>
                <div class="mini-metric"><div class="k">风控纪律线</div><div class="small" style="margin-top:3px;">${esc(pa.risk_control_line || "--")}</div></div>
              </div>
            </div>`
          : ""
      }
    </div>

    <div class="sub-pane" id="sub-rounds">
      <div class="versus-grid">
        ${renderSideR1("bull", "🔴 多方第 1 轮（看多催化）", p.bull_r1)}
        ${renderSideR1("bear", "🟢 空方第 1 轮（反共识风控）", p.bear_r1)}
      </div>
      <div class="inner-block">
        <h4>⚖️ 裁判第 1 轮质证清单（不提前站队）</h4>
        <div class="small" style="margin-bottom:8px;">${esc(j1.preliminary_observation || "")}</div>
        <div class="two-col">
          <div class="mini-metric"><div class="k">质证多方</div><div class="small" style="margin-top:4px;">${(j1.questions_for_bull || []).map((q, i) => `${i + 1}. ${esc(q)}`).join("<br/>") || "--"}</div></div>
          <div class="mini-metric"><div class="k">质证空方</div><div class="small" style="margin-top:4px;">${(j1.questions_for_bear || []).map((q, i) => `${i + 1}. ${esc(q)}`).join("<br/>") || "--"}</div></div>
        </div>
      </div>
      <div class="versus-grid">
        ${renderSideR2("bull", "🔴 多方第 2 轮反击", p.bull_r2)}
        ${renderSideR2("bear", "🟢 空方第 2 轮反击", p.bear_r2)}
      </div>
    </div>

    <div class="sub-pane" id="sub-track">
      ${actionButtons}
      ${
        checks.length
          ? checks
              .map(
                (c) => `
              <div class="inner-block">
                <div style="display:flex; justify-content:space-between; margin-bottom:5px;">
                  <span class="tag-pill ${c.severity === "BLACK_SWAN" ? "tag-up" : c.severity === "WARNING" ? "tag-down" : "tag-neutral"}">${c.severity}</span>
                  <span class="muted small">${c.check_time} · 现价 ¥${fmtPrice(c.current_price)} (${fmtPct(c.pct_since_pred)})</span>
                </div>
                <div class="small">${esc(c.summary)}</div>
              </div>`
              )
              .join("")
          : `<div class="muted small" style="margin-bottom:10px;">暂无周中巡检记录。</div>`
      }
      ${
        rev
          ? `<div class="inner-block">
              <h4>📝 周末复盘（实盘 ${fmtPct(rev.actual_pct)} · 多 ${rev.bull_score} / 空 ${rev.bear_score} / 裁判 ${rev.judge_score}）</h4>
              <div class="prose-pre">${esc(rev.review_markdown)}</div>
            </div>`
          : ""
      }
    </div>

    <div class="sub-pane" id="sub-evidence">
      <div class="inner-block">
        <h4>📡 数据源健康度 (${dp.ok_source_count ?? "--"}/${dp.total_source_count ?? "--"})</h4>
        <div>${Object.entries(dp.sources_status || {})
          .map(([k, v]) => `<span class="ev-tag" style="color:${v === "ok" ? "#2eb86b" : "#e24c4b"}">${esc(k)}: ${esc(v)}</span>`)
          .join("")}</div>
      </div>
      <div class="inner-block">
        <h4>📑 编号一手证据</h4>
        ${(dp.evidence_items || [])
          .map(
            (ev) => `<div style="padding:6px 0; border-bottom:1px solid var(--border-subtle); font-size:12.5px;">
              <span class="ev-tag">${esc(ev.id)}</span> <strong>[${esc(ev.category)}]</strong> ${esc(ev.text)}
            </div>`
          )
          .join("")}
      </div>
    </div>
  `;

  area.querySelector("#inline-pred-tabs").addEventListener("click", (e) => {
    const btn = e.target.closest(".sub-tab-btn");
    if (!btn) return;
    area.querySelectorAll(".sub-tab-btn").forEach((b) => b.classList.toggle("active", b === btn));
    area.querySelectorAll(".sub-pane").forEach((sp) => sp.classList.toggle("active", sp.id === `sub-${btn.dataset.sub}`));
  });
}

window.switchStockPrediction = async function (predId) {
  try {
    const detail = await api(`/api/predictions/${predId}`);
    state.currentPrediction = detail.prediction;
    renderStockPredictionsUI();
    const ov = state.overviewCache[state.selectedSymbol];
    if (ov) renderPriceChart(ov.bars || [], state.chartDays, state.currentPrediction);
  } catch (err) {
    showToast(err.message);
  }
};

async function startDebateForSelected() {
  if (state.debateRunning || !state.selectedSymbol) return;
  const symbol = state.selectedSymbol;
  const customFocus = document.getElementById("debate-custom-focus").value.trim();
  const logEl = document.getElementById("debate-progress-log");
  logEl.style.display = "flex";
  logEl.innerHTML = `<div class="log-line"><span>⏳</span><span>正在启动 ${symbol} 满血两轮推演...</span></div>`;
  logEl.scrollIntoView({ behavior: "smooth", block: "nearest" });

  state.debateRunning = true;
  const btn = document.getElementById("btn-start-debate");
  btn.disabled = true;
  btn.textContent = "推演进行中...";

  try {
    const res = await fetch("/api/debate/stream", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ symbol, custom_focus: customFocus }),
    });
    if (!res.ok) throw new Error(`启动失败 (${res.status})`);

    const reader = res.body.getReader();
    const decoder = new TextDecoder("utf-8");
    let buffer = "";

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const parts = buffer.split("\n\n");
      buffer = parts.pop() || "";

      for (const chunk of parts) {
        const line = chunk.split("\n").find((l) => l.startsWith("data: "));
        if (!line) continue;
        const evt = JSON.parse(line.slice(6));
        const cls = evt.step === "done" ? "done" : evt.step === "error" ? "err" : "";
        const icon = evt.step === "done" ? "✅" : evt.step === "error" ? "❌" : "▸";
        logEl.innerHTML += `<div class="log-line ${cls}"><span>${icon}</span><span>${esc(evt.message)}</span></div>`;
        logEl.scrollTop = logEl.scrollHeight;

        if (evt.step === "done" && evt.data?.prediction) {
          state.currentPrediction = evt.data.prediction;
          showToast("本周推演完成并已存档！");
          await loadWatchlist(true);
        } else if (evt.step === "error") {
          showToast("推演中断：" + evt.message);
        }
      }
    }
  } catch (err) {
    logEl.innerHTML += `<div class="log-line err"><span>❌</span><span>${esc(err.message)}</span></div>`;
    showToast("推演失败：" + err.message);
  } finally {
    state.debateRunning = false;
    btn.disabled = false;
    btn.textContent = "🚀 满血两轮推演";
  }
}

document.getElementById("btn-start-debate").addEventListener("click", startDebateForSelected);
document.getElementById("btn-hero-debate").addEventListener("click", () => {
  document.getElementById("btn-start-debate").scrollIntoView({ behavior: "smooth", block: "center" });
  startDebateForSelected();
});

document.getElementById("btn-preview-packet").addEventListener("click", async () => {
  if (!state.selectedSymbol) return;
  showToast("正在免费拉取 17 项一手 A 股数据...");
  try {
    const packet = await api(`/api/data/packet/${state.selectedSymbol}?fresh=true`);
    state.currentPrediction = {
      id: 0,
      symbol: packet.symbol,
      stock_name: packet.name,
      week_label: "数据预览",
      version: 0,
      lights_rating: "数据就绪",
      expected_direction: "--",
      data_packet: packet,
      judge_r2: { verdict_summary: `已实时拉取 ${packet.ok_source_count}/${packet.total_source_count} 源一手数据（共 ${packet.evidence_items.length} 条证据，0 Token 消耗）。` },
      midweek_checks: [],
    };
    renderStockPredictionsUI();
    const evBtn = document.querySelector('[data-sub="evidence"]');
    if (evBtn) evBtn.click();
  } catch (err) {
    showToast("预览数据失败：" + err.message);
  }
});

// =====================================================================
// Rail Search (Filter + Live Eastmoney Quick Add) & Modals
// =====================================================================

function bindStockSearch(inputEl, dropdownEl, onSelect) {
  let timer = null;
  inputEl.addEventListener("input", () => {
    const q = inputEl.value.trim();
    clearTimeout(timer);
    if (!q) {
      dropdownEl.classList.remove("open");
      return;
    }
    timer = setTimeout(async () => {
      try {
        const data = await api(`/api/stocks/search?q=${encodeURIComponent(q)}`);
        if (!data.items?.length) {
          dropdownEl.classList.remove("open");
          return;
        }
        dropdownEl.innerHTML = data.items
          .map(
            (s) => `
            <div class="search-item" data-symbol="${s.symbol}" data-name="${esc(s.name)}">
              <span><strong>${esc(s.name)}</strong> <span class="muted">${s.symbol}</span></span>
              <span class="tag-pill tag-neutral">${s.market.toUpperCase()}</span>
            </div>`
          )
          .join("");
        dropdownEl.classList.add("open");
      } catch (_) {
        dropdownEl.classList.remove("open");
      }
    }, 250);
  });

  dropdownEl.addEventListener("click", (e) => {
    const row = e.target.closest(".search-item");
    if (!row) return;
    dropdownEl.classList.remove("open");
    onSelect(row.dataset.symbol, row.dataset.name);
  });
}

bindStockSearch(
  document.getElementById("modal-search-input"),
  document.getElementById("modal-search-dropdown"),
  (symbol, name) => {
    document.getElementById("add-symbol").value = symbol;
    document.getElementById("add-name").value = name;
    document.getElementById("modal-search-input").value = `${name} (${symbol})`;
  }
);

document.getElementById("form-add-stock").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const payload = {
    symbol: fd.get("symbol"),
    name: fd.get("name"),
    initial_shares: Number(fd.get("initial_shares") || 0),
    initial_cost: Number(fd.get("initial_cost") || 0),
    note: fd.get("note") || "",
  };
  try {
    const res = await api("/api/watchlist", { method: "POST", body: JSON.stringify(payload) });
    closeModal("modal-add-stock");
    e.target.reset();
    document.getElementById("modal-search-input").value = "";
    showToast(`已添加 ${res.name} (${res.symbol})`);
    state.selectedSymbol = res.symbol;
    state.activePane = "stock";
    await loadWatchlist(true);
  } catch (err) {
    showToast(err.message);
  }
});

document.getElementById("btn-hero-remove").addEventListener("click", async () => {
  if (!state.selectedSymbol) return;
  const item = state.watchlist.find((x) => x.symbol === state.selectedSymbol);
  if (!confirm(`确定将「${item?.name || state.selectedSymbol}」移出自选（含其本地流水与推演）吗？`)) return;
  try {
    await api(`/api/watchlist/${state.selectedSymbol}`, { method: "DELETE" });
    showToast("已移出自选");
    await loadWatchlist(false);
  } catch (err) {
    showToast(err.message);
  }
});

// =====================================================================
// Quick Trade & History Drawer
// =====================================================================

function setTradeType(type) {
  document.getElementById("trade-type").value = type;
  document.querySelectorAll(".type-tab").forEach((btn) => btn.classList.toggle("active", btn.dataset.type === type));
  const isDiv = type === "DIVIDEND";
  const isBon = type === "BONUS";
  document.getElementById("trade-shares-price-row").style.display = isDiv ? "none" : "grid";
  document.getElementById("field-trade-price").style.display = isBon ? "none" : "flex";
  document.getElementById("field-trade-amount").style.display = isDiv ? "flex" : "none";
  updateTradePreview();
}

function updateTradePreview() {
  const type = document.getElementById("trade-type").value;
  const shares = Number(document.getElementById("trade-shares").value || 0);
  const price = Number(document.getElementById("trade-price").value || 0);
  const amount = Number(document.getElementById("trade-amount").value || 0);
  const feeInput = document.getElementById("trade-fee").value;
  const preview = document.getElementById("trade-preview");

  if (type === "DIVIDEND") {
    preview.textContent = amount > 0 ? `现金分红 ¥${fmtMoney(amount)}（自动摊薄成本并计入已实现盈亏）` : "请输入现金分红金额";
    return;
  }
  if (type === "BONUS") {
    preview.textContent = shares > 0 ? `送转增加 ${shares} 股（按比例摊薄持仓均价）` : "请输入送转股数";
    return;
  }
  if (shares <= 0 || price <= 0) {
    preview.textContent = "填写股数与价格后自动预览成交额与预估费用";
    return;
  }
  const gross = shares * price;
  let estFee = 0;
  if (feeInput !== "") {
    estFee = Number(feeInput);
  } else if (type === "BUY" || type === "SELL") {
    const commRate = Number(state.settings.default_commission_rate || 0.00025);
    const minComm = Number(state.settings.min_commission || 5);
    const stamp = type === "SELL" ? Number(state.settings.stamp_duty_rate || 0.0005) : 0;
    const transfer = Number(state.settings.transfer_fee_rate || 0.00001);
    estFee = Math.max(gross * commRate, minComm) + gross * (stamp + transfer);
  }
  preview.textContent = `成交额 ¥${fmtMoney(gross)} · 预估费用 ¥${fmtMoney(estFee)}`;
}

function openQuickTradeFor(symbol) {
  if (!state.watchlist.length) return showToast("请先添加自选股");
  const select = document.getElementById("trade-symbol");
  select.innerHTML = state.watchlist.map((i) => `<option value="${i.symbol}">${esc(i.name)} (${i.symbol})</option>`).join("");
  select.value = symbol || state.selectedSymbol || state.watchlist[0].symbol;
  document.getElementById("trade-date").value = new Date().toISOString().slice(0, 10);
  const cur = state.watchlist.find((i) => i.symbol === select.value);
  document.getElementById("trade-price").value = cur?.quote?.price ? Number(cur.quote.price).toFixed(2) : "";
  document.getElementById("trade-shares").value = "";
  document.getElementById("trade-fee").value = "";
  setTradeType("BUY");
  openModal("modal-quick-trade");
}

document.getElementById("trade-symbol").addEventListener("change", (e) => {
  const cur = state.watchlist.find((i) => i.symbol === e.target.value);
  if (cur?.quote?.price) {
    document.getElementById("trade-price").value = Number(cur.quote.price).toFixed(2);
    updateTradePreview();
  }
});

document.getElementById("trade-type-tabs").addEventListener("click", (e) => {
  const btn = e.target.closest(".type-tab");
  if (btn) setTradeType(btn.dataset.type);
});

["trade-shares", "trade-price", "trade-amount", "trade-fee"].forEach((id) => {
  document.getElementById(id).addEventListener("input", updateTradePreview);
});

document.getElementById("form-quick-trade").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const type = fd.get("trade_type");
  const feeRaw = fd.get("fee");
  const payload = {
    symbol: fd.get("symbol"),
    trade_type: type,
    trade_date: fd.get("trade_date"),
    shares: Number(fd.get("shares") || 0),
    price: Number(fd.get("price") || 0),
    amount: type === "DIVIDEND" ? Number(fd.get("amount") || 0) : null,
    fee: feeRaw === "" ? null : Number(feeRaw),
    note: fd.get("note") || "",
  };
  try {
    await api("/api/trades", { method: "POST", body: JSON.stringify(payload) });
    closeModal("modal-quick-trade");
    showToast("操作已记入本地账本");
    await loadWatchlist(true);
    if (state.drawerSymbol === payload.symbol && document.getElementById("drawer-history").classList.contains("open")) {
      await openHistoryDrawer(payload.symbol);
    }
  } catch (err) {
    showToast(err.message);
  }
});

async function openHistoryDrawer(symbol) {
  if (!symbol) return;
  state.drawerSymbol = symbol;
  try {
    const data = await api(`/api/trades/${symbol}`);
    const p = data.position;
    document.getElementById("drawer-title").textContent = `${data.name} (${data.symbol})`;
    document.getElementById("drawer-sub").textContent = `共 ${p.trade_count} 条流水 · 累计费用 ¥${fmtMoney(p.total_fees)}`;
    document.getElementById("drawer-stats").innerHTML = `
      <div class="mini-metric"><div class="k">持仓股数</div><div class="v">${Number(p.shares).toLocaleString()}</div></div>
      <div class="mini-metric"><div class="k">持仓均价 / 摊薄</div><div class="v">${fmtCost(p.avg_cost)} / ${fmtCost(p.diluted_cost)}</div></div>
      <div class="mini-metric"><div class="k">浮动盈亏</div><div class="v ${colorClass(p.unrealized_pnl)}">${fmtMoney(p.unrealized_pnl, true)}</div></div>
      <div class="mini-metric"><div class="k">累计已实现</div><div class="v ${colorClass(p.realized_pnl)}">${fmtMoney(p.realized_pnl, true)}</div></div>
    `;
    const listEl = document.getElementById("drawer-history-list");
    listEl.innerHTML = data.trades.length
      ? data.trades
          .map((t) => {
            const tag = TRADE_LABELS[t.trade_type] || { text: t.trade_type, cls: "tag-neutral" };
            const detail =
              t.trade_type === "DIVIDEND"
                ? `分红 ¥${fmtMoney(t.amount)} · 税 ¥${fmtMoney(t.fee)}`
                : t.trade_type === "BONUS"
                ? `送转 +${t.shares} 股`
                : `${t.shares} 股 @ ¥${fmtCost(t.price)} · 额 ¥${fmtMoney(t.amount)} · 费 ¥${fmtMoney(t.fee)}`;
            return `
              <div class="history-row">
                <div>
                  <div><span class="tag-pill ${tag.cls}">${tag.text}</span> <strong style="margin-left:6px;">${t.trade_date}</strong></div>
                  <div class="muted small" style="margin-top:3px;">${detail}</div>
                  ${t.note ? `<div class="muted small">备注：${esc(t.note)}</div>` : ""}
                </div>
                <button class="pill-btn ghost sm" onclick="deleteTrade(${t.id})">删</button>
              </div>
            `;
          })
          .join("")
      : `<div class="muted small">暂无操作流水</div>`;
    openModal("drawer-history");
  } catch (err) {
    showToast(err.message);
  }
}

window.deleteTrade = async function (tradeId) {
  if (!confirm("确定删除该记录并重算持仓成本吗？")) return;
  try {
    await api(`/api/trades/${tradeId}`, { method: "DELETE" });
    showToast("已删除并重算");
    await loadWatchlist(true);
    if (state.drawerSymbol) await openHistoryDrawer(state.drawerSymbol);
  } catch (err) {
    showToast(err.message);
  }
};

// =====================================================================
// Mid-week Tracking, Weekend Review & Scoreboard
// =====================================================================

window.triggerMidweekCheck = async function (predId) {
  const note = prompt("（可选）输入突发消息或备注，留空则由 DeepSeek 自动拉最新价与快讯巡检：", "") ?? "";
  showToast("DeepSeek 正在轻量巡检...");
  try {
    const res = await api(`/api/tracking/check/${predId}`, { method: "POST", body: JSON.stringify({ user_note: note }) });
    showToast(`巡检完成：${res.check.severity}`);
    if (state.activePane === "stock" && state.currentPrediction?.id === predId) {
      await switchStockPrediction(predId);
      const tBtn = document.querySelector('[data-sub="track"]');
      if (tBtn) tBtn.click();
    } else {
      await loadScoreboard();
    }
  } catch (err) {
    showToast("巡检失败：" + err.message);
  }
};

window.triggerMidweekRevision = async function (predId) {
  const note = prompt("输入触发深度修正的原因（保留原判 v1 并生成新版本）：", "周中异动复评");
  if (note === null) return;
  showToast("Gemini 4 Carbon 正在生成修正版...");
  try {
    const res = await api(`/api/tracking/revise/${predId}`, { method: "POST", body: JSON.stringify({ user_note: note }) });
    showToast(`已生成修正版 v${res.prediction.version}`);
    await loadWatchlist(true);
    if (state.activePane === "scoreboard") await loadScoreboard();
  } catch (err) {
    showToast("修正失败：" + err.message);
  }
};

window.triggerWeeklyReview = async function (predId) {
  showToast("正在拉取真实周 K 并生成周末复盘...");
  try {
    const res = await api(`/api/reviews/${predId}`, { method: "POST", body: JSON.stringify({}) });
    showToast(`复盘完成！沉淀 ${res.review.lessons.length} 条记忆`);
    if (state.activePane === "scoreboard") await loadScoreboard();
    else await switchStockPrediction(predId);
  } catch (err) {
    showToast("复盘失败：" + err.message);
  }
};

async function loadScoreboard() {
  try {
    const [predsData, sb] = await Promise.all([api("/api/predictions?limit=30"), api("/api/reviews/scoreboard")]);
    const st = sb.stats;
    document.getElementById("sb-total").textContent = st.total_reviews;
    document.getElementById("sb-range").textContent = `区间命中率 ${st.range_hit_rate_pct}%`;
    document.getElementById("sb-dir-rate").textContent = st.total_reviews ? `${st.direction_hit_rate_pct}%` : "--";
    document.getElementById("sb-bull-bear").textContent = st.total_reviews ? `${st.avg_bull_score} / ${st.avg_bear_score}` : "-- / --";
    document.getElementById("sb-judge").textContent = st.total_reviews ? `${st.avg_judge_score}` : "--";
    const activeMems = (sb.memories || []).filter((m) => m.active).length;
    document.getElementById("sb-mem-count").textContent = `活跃记忆 ${activeMems} 条`;

    const reviewMap = {};
    (sb.reviews || []).forEach((r) => (reviewMap[r.prediction_id] = r));

    const listEl = document.getElementById("all-tracking-list");
    const items = predsData.items || [];
    listEl.innerHTML = items.length
      ? items
          .map((p) => {
            const rv = reviewMap[p.id];
            return `
              <div class="surface-card" style="padding:14px 16px; margin-bottom:10px;">
                <div style="display:flex; justify-content:space-between; align-items:center; flex-wrap:wrap; gap:8px;">
                  <div>
                    <strong>${esc(p.stock_name || p.symbol)} (${p.symbol})</strong>
                    <span class="tag-pill tag-neutral">v${p.version}</span>
                    ${ratingTag(p.lights_rating)}
                    ${rv ? `<span class="tag-pill ${rv.direction_hit ? "tag-up" : "tag-down"}">实盘 ${fmtPct(rv.actual_pct)}</span>` : ""}
                    <div class="muted small" style="margin-top:4px;">${esc(p.week_label)} · 预期 ${fmtPct(p.expected_low_pct)}~${fmtPct(p.expected_high_pct)} · 巡检 ${p.check_count} 次</div>
                  </div>
                  <div style="display:flex; gap:6px;">
                    <button class="pill-btn sm" onclick="selectStock('${p.symbol}', true)">详情</button>
                    <button class="pill-btn sm" onclick="triggerMidweekCheck(${p.id})">🔍 巡检</button>
                    <button class="pill-btn sm accent" onclick="triggerMidweekRevision(${p.id})">🚨 修正</button>
                    <button class="pill-btn sm" onclick="triggerWeeklyReview(${p.id})">📝 复盘</button>
                  </div>
                </div>
              </div>`;
          })
          .join("")
      : `<div class="muted small">暂无历史推演记录</div>`;

    const memEl = document.getElementById("memory-list");
    const mems = sb.memories || [];
    memEl.innerHTML = mems.length
      ? mems
          .map(
            (m) => `
            <div class="memory-row ${m.active ? "" : "inactive"}">
              <div>
                <span class="tag-pill tag-neutral">${m.symbol ? esc(m.stock_name || m.symbol) : "全局通用"}</span>
                <span class="tag-pill tag-neutral">${esc(m.category)}</span>
                <span style="margin-left:6px; font-size:13px;">${esc(m.lesson)}</span>
              </div>
              <div style="display:flex; gap:6px;">
                <button class="pill-btn ghost sm" onclick="toggleMemory(${m.id}, ${!m.active})">${m.active ? "停用" : "启用"}</button>
                <button class="pill-btn ghost sm" onclick="deleteMemory(${m.id})">删</button>
              </div>
            </div>`
          )
          .join("")
      : `<div class="muted small">暂无复盘记忆，完成周末复盘后自动沉淀。</div>`;
  } catch (err) {
    showToast(err.message);
  }
}

window.toggleMemory = async function (id, active) {
  await api(`/api/memories/${id}`, { method: "PATCH", body: JSON.stringify({ active }) });
  await loadScoreboard();
};

window.deleteMemory = async function (id) {
  if (!confirm("确定删除该条复盘记忆吗？")) return;
  await api(`/api/memories/${id}`, { method: "DELETE" });
  await loadScoreboard();
};

// =====================================================================
// Settings & Connectivity Test
// =====================================================================

async function loadSettings() {
  try {
    const data = await api("/api/settings");
    state.settings = data.settings || {};
    const form = document.getElementById("settings-form");
    for (const [k, v] of Object.entries(state.settings)) {
      const inp = form.elements.namedItem(k);
      if (inp) inp.value = v ?? "";
    }
    const setB = (id, ok, defTxt) => {
      const el = document.getElementById(id);
      el.textContent = ok ? "已配置" : defTxt;
      el.classList.toggle("ok", !!ok);
    };
    setB("badge-gemini", state.settings.has_gemini_api_key, "未配置");
    setB("badge-deepseek", state.settings.has_deepseek_api_key, "未配置");
    setB("badge-bocha", state.settings.has_bocha_api_key, "未配置（可选）");
  } catch (err) {
    showToast(err.message);
  }
}

document.getElementById("settings-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const values = {};
  for (const [k, v] of fd.entries()) values[k] = v;
  try {
    await api("/api/settings", { method: "PUT", body: JSON.stringify({ values }) });
    showToast("设置已保存到本地数据库");
    await loadSettings();
  } catch (err) {
    showToast(err.message);
  }
});

document.getElementById("btn-test-conn").addEventListener("click", async () => {
  const out = document.getElementById("conn-test-result");
  out.style.display = "block";
  out.textContent = "正在测试 Gemini / DeepSeek / 博查 连通性...";
  try {
    const res = await api("/api/settings/test", { method: "POST" });
    const f = (n, r) =>
      r.ok ? `✅ ${n}：正常${r.latency_ms ? ` (${r.latency_ms}ms)` : ""}${r.skipped ? ` - ${r.message}` : ""}` : `❌ ${n}：${r.message || "失败"}`;
    out.innerHTML = [f("Gemini", res.gemini), f("DeepSeek", res.deepseek), f("博查搜索", res.bocha)].join("<br/>");
  } catch (err) {
    out.textContent = "测试失败：" + err.message;
  }
});

// =====================================================================
// Event Bindings, Window Controls & Boot
// =====================================================================

document.getElementById("btn-hero-trade").addEventListener("click", () => openQuickTradeFor(state.selectedSymbol));
document.getElementById("btn-pos-trade").addEventListener("click", () => openQuickTradeFor(state.selectedSymbol));
document.getElementById("btn-drawer-add-trade").addEventListener("click", () => openQuickTradeFor(state.drawerSymbol));
document.getElementById("btn-hero-history").addEventListener("click", () => openHistoryDrawer(state.selectedSymbol));
document.getElementById("btn-pos-history").addEventListener("click", () => openHistoryDrawer(state.selectedSymbol));
document.getElementById("btn-refresh-scoreboard").addEventListener("click", loadScoreboard);

// Collapsible SH Index Popover
const shTrigger = document.getElementById("sh-index-trigger");
const idxPopover = document.getElementById("indices-popover");
shTrigger.addEventListener("click", (e) => {
  e.stopPropagation();
  const isOpen = idxPopover.classList.toggle("open");
  shTrigger.classList.toggle("open", isOpen);
  if (isOpen) loadIndices();
});
document.getElementById("btn-refresh-indices").addEventListener("click", async (e) => {
  e.stopPropagation();
  await loadIndices();
});
document.addEventListener("click", (e) => {
  if (!e.target.closest(".index-dropdown-anchor")) {
    idxPopover.classList.remove("open");
    shTrigger.classList.remove("open");
  }
});

// Frameless Desktop Window Controls (Minimize / Close)
document.getElementById("btn-win-min").addEventListener("click", () => {
  if (window.pywebview?.api?.minimize) {
    window.pywebview.api.minimize();
  }
});
document.getElementById("btn-win-close").addEventListener("click", () => {
  if (window.pywebview?.api?.close) {
    window.pywebview.api.close();
  } else {
    window.close();
  }
});

document.getElementById("nav-scoreboard").addEventListener("click", () => {
  showPane("scoreboard");
  renderWatchlistCards();
});
document.getElementById("nav-settings").addEventListener("click", () => {
  showPane("settings");
  renderWatchlistCards();
});

document.getElementById("chart-range-tabs").addEventListener("click", (e) => {
  const btn = e.target.closest(".range-btn");
  if (!btn) return;
  state.chartDays = Number(btn.dataset.days);
  document.querySelectorAll(".range-btn").forEach((b) => b.classList.toggle("active", b === btn));
  const ov = state.overviewCache[state.selectedSymbol];
  if (ov) renderPriceChart(ov.bars || [], state.chartDays, state.currentPrediction);
});

document.querySelectorAll("[data-close-modal]").forEach((btn) => {
  btn.addEventListener("click", () => closeModal(btn.dataset.closeModal));
});
document.querySelectorAll(".modal-backdrop").forEach((bg) => {
  bg.addEventListener("click", (e) => {
    if (e.target === bg) bg.classList.remove("open");
  });
});

// Auto-refresh indices every 15s ONLY during active trading sessions (CN / HK / US)
setInterval(() => {
  if (isAnyIndexMarketOpen()) {
    loadIndices();
  }
}, 15000);

(async function boot() {
  await loadSettings();
  await Promise.all([loadIndices(), loadWatchlist(false)]);
})();
