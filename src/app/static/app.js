const state = {
  watchlist: [],
  settings: {},
  predictions: [],
  currentPrediction: null,
  drawerSymbol: null,
  searchTimer: null,
  debateRunning: false,
};

const TRADE_LABELS = {
  BUY: { text: "买入", cls: "pill-up" },
  SELL: { text: "卖出", cls: "pill-down" },
  INIT: { text: "期初", cls: "pill-muted" },
  DIVIDEND: { text: "分红", cls: "pill-up" },
  BONUS: { text: "送转", cls: "pill-muted" },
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

function colorClass(v) {
  const num = Number(v || 0);
  if (num > 0) return "up";
  if (num < 0) return "down";
  return "flat";
}

function ratingBadge(rating) {
  if (!rating) return `<span class="pill pill-muted">未推演</span>`;
  if (rating.includes("肉")) return `<span class="pill pill-up">🔴 ${esc(rating)}</span>`;
  if (rating.includes("关灯")) return `<span class="pill pill-down">🟢 ${esc(rating)}</span>`;
  return `<span class="pill pill-muted">🟡 ${esc(rating)}</span>`;
}

function ratingClass(rating) {
  if (!rating) return "neutral";
  if (rating.includes("肉")) return "bullish";
  if (rating.includes("关灯")) return "bearish";
  return "neutral";
}

function showToast(msg) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.classList.add("show");
  clearTimeout(el._timer);
  el._timer = setTimeout(() => el.classList.remove("show"), 3200);
}

async function api(url, options = {}) {
  const res = await fetch(url, {
    headers: { "Content-Type": "application/json" },
    ...options,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(data.detail || `请求失败 (${res.status})`);
  }
  return data;
}

function switchView(viewName) {
  document.querySelectorAll(".nav-item").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.view === viewName);
  });
  document.querySelectorAll(".view").forEach((sec) => {
    sec.classList.toggle("active", sec.id === `view-${viewName}`);
  });
  if (viewName === "debate") {
    syncDebateStockSelector();
    loadPredictions();
  } else if (viewName === "tracking") {
    loadTrackingAndScoreboard();
  }
}

function openModal(id) {
  document.getElementById(id).classList.add("open");
}

function closeModal(id) {
  document.getElementById(id).classList.remove("open");
}

// =====================================================================
// Market Indices & Watchlist
// =====================================================================

async function loadIndices() {
  const strip = document.getElementById("indices-strip");
  try {
    const data = await api("/api/market/indices");
    if (!data.indices || data.indices.length === 0) {
      strip.innerHTML = `<span class="muted small">暂未获取到指数行情</span>`;
      return;
    }
    strip.innerHTML = data.indices
      .map((idx) => {
        const cls = colorClass(idx.change_pct);
        return `
          <div class="index-chip">
            <span class="idx-name">${esc(idx.name)}</span>
            <span class="idx-price ${cls}">${fmtPrice(idx.price)}</span>
            <span class="${cls}">${fmtPct(idx.change_pct)}</span>
          </div>
        `;
      })
      .join("");
  } catch (_) {
    strip.innerHTML = `<span class="muted small">指数加载失败</span>`;
  }
}

async function loadWatchlist() {
  try {
    const data = await api("/api/watchlist?refresh_quotes=true");
    state.watchlist = data.items || [];
    renderSummary(data.summary);
    renderWatchlistTable(state.watchlist);
    syncDebateStockSelector();
    document.getElementById("last-sync-time").textContent =
      "更新于 " + new Date().toLocaleTimeString("zh-CN", { hour12: false });
  } catch (e) {
    showToast("加载自选股失败：" + e.message);
  }
}

function renderSummary(s) {
  document.getElementById("kpi-mv").textContent = fmtMoney(s.total_market_value);
  document.getElementById("kpi-cost").textContent = `持仓成本 ¥${fmtMoney(s.total_cost_basis)}`;

  const dayEl = document.getElementById("kpi-day-pnl");
  dayEl.textContent = fmtMoney(s.total_day_pnl, true);
  dayEl.className = "kpi-value " + colorClass(s.total_day_pnl);
  document.getElementById("kpi-holding-count").textContent = `持仓 ${s.holding_count} / 自选 ${s.stock_count}`;

  const unEl = document.getElementById("kpi-unrealized");
  unEl.textContent = fmtMoney(s.total_unrealized_pnl, true);
  unEl.className = "kpi-value " + colorClass(s.total_unrealized_pnl);
  document.getElementById("kpi-unrealized-pct").textContent = `收益率 ${fmtPct(s.total_unrealized_pct)}`;

  const reEl = document.getElementById("kpi-realized");
  reEl.textContent = fmtMoney(s.total_realized_pnl, true);
  reEl.className = "kpi-value " + colorClass(s.total_realized_pnl);
  document.getElementById("kpi-total-pnl").textContent = `累计总盈亏 ${fmtMoney(s.total_pnl, true)}`;
}

function renderWatchlistTable(items) {
  const tbody = document.getElementById("watchlist-tbody");
  if (!items.length) {
    tbody.innerHTML = `
      <tr>
        <td colspan="8" class="empty-cell">
          还没有添加自选股，点击右上角 <strong>+ 添加自选股</strong> 开始记录持仓与推演下周行情。
        </td>
      </tr>
    `;
    return;
  }

  tbody.innerHTML = items
    .map((item) => {
      const q = item.quote;
      const p = item.position;
      const lp = item.latest_prediction;
      const priceHtml = q
        ? `
          <div class="${colorClass(q.change_pct)}" style="font-weight:700;">${fmtPrice(q.price)}</div>
          <div class="sub-val ${colorClass(q.change_pct)}">${fmtPct(q.change_pct)}</div>
        `
        : `<div class="muted">--</div>`;

      const sharesHtml =
        p.shares > 0
          ? `
            <div style="font-weight:600;">${Number(p.shares).toLocaleString()} 股</div>
            <div class="sub-val">¥${fmtMoney(p.market_value)}</div>
          `
          : `<span class="muted">空仓观察</span>`;

      const costHtml =
        p.shares > 0
          ? `
            <div>${fmtCost(p.avg_cost)}</div>
            <div class="sub-val">摊薄 ${fmtCost(p.diluted_cost)}</div>
          `
          : `<span class="muted">--</span>`;

      const unHtml =
        p.shares > 0
          ? `
            <div class="${colorClass(p.unrealized_pnl)}" style="font-weight:600;">${fmtMoney(p.unrealized_pnl, true)}</div>
            <div class="sub-val ${colorClass(p.unrealized_pnl_pct)}">${fmtPct(p.unrealized_pnl_pct)}</div>
          `
          : `<span class="muted">--</span>`;

      const reHtml = `<span class="${colorClass(p.realized_pnl)}">${fmtMoney(p.realized_pnl, true)}</span>`;

      const predHtml = lp
        ? `
          <div style="cursor:pointer;" onclick="openPredictionDetail(${lp.id})">
            ${ratingBadge(lp.lights_rating)} <span class="muted small">v${lp.version}</span>
            <div class="sub-val">${fmtPct(lp.expected_low_pct)} ~ ${fmtPct(lp.expected_high_pct)}</div>
          </div>
        `
        : `<span class="pill pill-muted">未推演</span>`;

      return `
        <tr>
          <td>
            <div class="stock-name">${esc(item.name)}</div>
            <div class="stock-meta">
              <span class="mkt-tag">${esc(item.market)}</span>
              <span>${esc(item.symbol)}</span>
              ${item.note ? `<span>· ${esc(item.note)}</span>` : ""}
            </div>
          </td>
          <td class="num">${priceHtml}</td>
          <td class="num">${sharesHtml}</td>
          <td class="num">${costHtml}</td>
          <td class="num">${unHtml}</td>
          <td class="num">${reHtml}</td>
          <td>${predHtml}</td>
          <td class="right">
            <div class="row-actions">
              <button class="btn btn-ghost btn-xs" onclick="openQuickTradeFor('${item.symbol}')">记一笔</button>
              <button class="btn btn-ghost btn-xs" onclick="openHistoryDrawer('${item.symbol}')">流水</button>
              <button class="btn btn-primary btn-xs" onclick="jumpToDebate('${item.symbol}')">推演下周</button>
              <button class="btn btn-danger-ghost btn-xs" onclick="removeStock('${item.symbol}', '${esc(item.name)}')">删</button>
            </div>
          </td>
        </tr>
      `;
    })
    .join("");
}

// =====================================================================
// Add Stock & Quick Trade & History Drawer
// =====================================================================

const searchInput = document.getElementById("stock-search-input");
const searchDropdown = document.getElementById("stock-search-dropdown");

searchInput.addEventListener("input", () => {
  clearTimeout(state.searchTimer);
  const q = searchInput.value.trim();
  if (!q) {
    searchDropdown.classList.remove("open");
    return;
  }
  state.searchTimer = setTimeout(async () => {
    try {
      const data = await api(`/api/stocks/search?q=${encodeURIComponent(q)}`);
      if (!data.items || !data.items.length) {
        searchDropdown.classList.remove("open");
        return;
      }
      searchDropdown.innerHTML = data.items
        .map(
          (s) => `
          <div class="search-item" data-symbol="${s.symbol}" data-name="${esc(s.name)}">
            <span><strong>${esc(s.name)}</strong> <span class="muted">${s.symbol}</span></span>
            <span class="mkt-tag">${s.market}</span>
          </div>
        `
        )
        .join("");
      searchDropdown.classList.add("open");
    } catch (_) {
      searchDropdown.classList.remove("open");
    }
  }, 260);
});

searchDropdown.addEventListener("click", (e) => {
  const row = e.target.closest(".search-item");
  if (!row) return;
  document.getElementById("add-symbol").value = row.dataset.symbol;
  document.getElementById("add-name").value = row.dataset.name;
  searchInput.value = `${row.dataset.name} (${row.dataset.symbol})`;
  searchDropdown.classList.remove("open");
});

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
    await api("/api/watchlist", { method: "POST", body: JSON.stringify(payload) });
    closeModal("modal-add-stock");
    e.target.reset();
    searchInput.value = "";
    showToast(`已添加自选股 ${payload.symbol}`);
    await loadWatchlist();
  } catch (err) {
    showToast(err.message);
  }
});

window.removeStock = async function (symbol, name) {
  if (!confirm(`确定删除自选股「${name} (${symbol})」以及它的全部本地交易流水和推演记录吗？`)) return;
  try {
    await api(`/api/watchlist/${symbol}`, { method: "DELETE" });
    showToast(`已移除 ${name}`);
    await loadWatchlist();
  } catch (err) {
    showToast(err.message);
  }
};

function setTradeType(type) {
  document.getElementById("trade-type").value = type;
  document.querySelectorAll(".type-tab").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.type === type);
  });
  const isDividend = type === "DIVIDEND";
  const isBonus = type === "BONUS";
  document.getElementById("trade-shares-price-row").style.display = isDividend ? "none" : "grid";
  document.getElementById("field-trade-price").style.display = isBonus ? "none" : "flex";
  document.getElementById("field-trade-amount").style.display = isDividend ? "flex" : "none";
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
    preview.textContent = amount > 0 ? `现金分红 ¥${fmtMoney(amount)}（将自动摊薄持仓成本并计入已实现盈亏）` : "请输入现金分红金额";
    return;
  }
  if (type === "BONUS") {
    preview.textContent = shares > 0 ? `送转增加 ${shares} 股（将自动按比例摊薄持仓均价）` : "请输入送转增加的股数";
    return;
  }
  if (shares <= 0 || price <= 0) {
    preview.textContent = "填写股数与价格后将自动预览成交额与预估费用";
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

window.openQuickTradeFor = function (symbol) {
  if (!state.watchlist.length) {
    showToast("请先添加自选股");
    return;
  }
  const select = document.getElementById("trade-symbol");
  select.innerHTML = state.watchlist
    .map((item) => `<option value="${item.symbol}">${esc(item.name)} (${item.symbol})</option>`)
    .join("");
  if (symbol) select.value = symbol;
  document.getElementById("trade-date").value = new Date().toISOString().slice(0, 10);

  const current = state.watchlist.find((i) => i.symbol === select.value);
  document.getElementById("trade-price").value = current?.quote?.price ? Number(current.quote.price).toFixed(2) : "";
  document.getElementById("trade-shares").value = "";
  document.getElementById("trade-fee").value = "";
  setTradeType("BUY");
  openModal("modal-quick-trade");
};

document.getElementById("trade-symbol").addEventListener("change", (e) => {
  const current = state.watchlist.find((i) => i.symbol === e.target.value);
  if (current?.quote?.price) {
    document.getElementById("trade-price").value = Number(current.quote.price).toFixed(2);
    updateTradePreview();
  }
});

document.getElementById("trade-type-tabs").addEventListener("click", (e) => {
  const btn = e.target.closest(".type-tab");
  if (!btn) return;
  setTradeType(btn.dataset.type);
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
    await loadWatchlist();
    if (state.drawerSymbol === payload.symbol && document.getElementById("drawer-history").classList.contains("open")) {
      await openHistoryDrawer(payload.symbol);
    }
  } catch (err) {
    showToast(err.message);
  }
});

window.openHistoryDrawer = async function (symbol) {
  state.drawerSymbol = symbol;
  try {
    const data = await api(`/api/trades/${symbol}`);
    const p = data.position;
    document.getElementById("drawer-title").textContent = `${data.name} (${data.symbol})`;
    document.getElementById("drawer-sub").textContent = `共 ${p.trade_count} 条操作记录 · 累计费用 ¥${fmtMoney(p.total_fees)}`;
    document.getElementById("drawer-stats").innerHTML = `
      <div class="stat-box"><div class="k">当前持仓股数</div><div class="v">${Number(p.shares).toLocaleString()}</div></div>
      <div class="stat-box"><div class="k">持仓均价 / 摊薄成本</div><div class="v">${fmtCost(p.avg_cost)} / ${fmtCost(p.diluted_cost)}</div></div>
      <div class="stat-box"><div class="k">当前浮动盈亏</div><div class="v ${colorClass(p.unrealized_pnl)}">${fmtMoney(p.unrealized_pnl, true)}</div></div>
      <div class="stat-box"><div class="k">累计已实现盈亏</div><div class="v ${colorClass(p.realized_pnl)}">${fmtMoney(p.realized_pnl, true)}</div></div>
    `;

    const listEl = document.getElementById("drawer-history-list");
    if (!data.trades.length) {
      listEl.innerHTML = `<div class="muted small">暂无交易流水，点击上方按钮记一笔。</div>`;
    } else {
      listEl.innerHTML = data.trades
        .map((t) => {
          const tag = TRADE_LABELS[t.trade_type] || { text: t.trade_type, cls: "pill-muted" };
          const detail =
            t.trade_type === "DIVIDEND"
              ? `分红 ¥${fmtMoney(t.amount)} · 税费 ¥${fmtMoney(t.fee)}`
              : t.trade_type === "BONUS"
              ? `送转 +${t.shares} 股`
              : `${t.shares} 股 @ ¥${fmtCost(t.price)} · 额 ¥${fmtMoney(t.amount)} · 费 ¥${fmtMoney(t.fee)}`;
          return `
            <div class="history-item">
              <div class="history-left">
                <div class="history-top">
                  <span class="pill ${tag.cls}">${tag.text}</span>
                  <span>${t.trade_date}</span>
                </div>
                <div class="history-meta">${detail}</div>
                ${t.note ? `<div class="history-meta">备注：${esc(t.note)}</div>` : ""}
              </div>
              <button class="btn btn-danger-ghost btn-xs" onclick="deleteTrade(${t.id})">删除</button>
            </div>
          `;
        })
        .join("");
    }
    openModal("drawer-history");
  } catch (err) {
    showToast(err.message);
  }
};

window.deleteTrade = async function (tradeId) {
  if (!confirm("确定删除这条交易记录吗？持仓成本将自动重算。")) return;
  try {
    await api(`/api/trades/${tradeId}`, { method: "DELETE" });
    showToast("已删除并重算持仓");
    await loadWatchlist();
    if (state.drawerSymbol) await openHistoryDrawer(state.drawerSymbol);
  } catch (err) {
    showToast(err.message);
  }
};

document.getElementById("btn-drawer-add-trade").addEventListener("click", () => {
  if (state.drawerSymbol) openQuickTradeFor(state.drawerSymbol);
});

// =====================================================================
// Debate Theater (Stage 2 & 3)
// =====================================================================

function syncDebateStockSelector(preferredSymbol = null) {
  const sel = document.getElementById("debate-symbol-select");
  const prev = preferredSymbol || sel.value;
  if (!state.watchlist.length) {
    sel.innerHTML = `<option value="">请先添加自选股</option>`;
    return;
  }
  sel.innerHTML = state.watchlist
    .map((i) => `<option value="${i.symbol}">${esc(i.name)} (${i.symbol})</option>`)
    .join("");
  if (prev && state.watchlist.some((i) => i.symbol === prev)) {
    sel.value = prev;
  }
}

window.jumpToDebate = function (symbol) {
  switchView("debate");
  syncDebateStockSelector(symbol);
};

window.openPredictionDetail = async function (predId) {
  switchView("debate");
  await loadPredictionById(predId);
};

async function loadPredictions() {
  try {
    const data = await api("/api/predictions?limit=40");
    state.predictions = data.items || [];
    const listEl = document.getElementById("prediction-history-list");
    if (!state.predictions.length) {
      listEl.innerHTML = `<div class="muted small">暂无历史推演，选择股票立即开始推演吧。</div>`;
      return;
    }
    listEl.innerHTML = state.predictions
      .map((p) => {
        const activeCls = state.currentPrediction && state.currentPrediction.id === p.id ? "active" : "";
        return `
          <div class="pred-item ${activeCls}" onclick="loadPredictionById(${p.id})">
            <div class="pred-item-top">
              <span>${esc(p.stock_name || p.symbol)} <span class="muted small">v${p.version}</span></span>
              ${ratingBadge(p.lights_rating)}
            </div>
            <div class="pred-item-sub">
              <span>${esc(p.week_label)}</span>
              <span>${fmtPct(p.expected_low_pct)}~${fmtPct(p.expected_high_pct)}</span>
            </div>
          </div>
        `;
      })
      .join("");
  } catch (err) {
    showToast("加载推演记录失败：" + err.message);
  }
}

window.loadPredictionById = async function (predId) {
  try {
    const data = await api(`/api/predictions/${predId}`);
    state.currentPrediction = data.prediction;
    renderPredictionDetail(data.prediction);
    loadPredictions();
  } catch (err) {
    showToast(err.message);
  }
};

function renderPredictionDetail(p) {
  document.getElementById("debate-empty-state").style.display = "none";
  document.getElementById("debate-detail-container").style.display = "block";

  document.getElementById("rep-title").textContent = `${p.stock_name} (${p.symbol}) · v${p.version} 下周推演报告`;
  const tok = p.token_usage?.total_tokens ? ` · 消耗 ${Number(p.token_usage.total_tokens).toLocaleString()} tokens` : "";
  document.getElementById("rep-meta").textContent = `推演周期：${p.week_label} · 生成于 ${p.created_at}${tok}`;

  const j2 = p.judge_r2 || {};
  const pa = p.position_advice || {};
  const triggers = p.invalidation_triggers || [];

  // Tab 1: Verdict & Position Advice
  const verdictHtml = `
    <div class="verdict-hero">
      <div class="lights-box ${ratingClass(p.lights_rating)}">
        <div class="muted small">盲测关灯评级</div>
        <div class="lights-rating-text">${esc(p.lights_rating || "--")}</div>
        <div class="muted small" style="margin-top:4px;">置信度 ${p.confidence ?? "--"}%</div>
      </div>
      <div>
        <div style="font-size:15px; font-weight:650; line-height:1.5;">${esc(j2.verdict_summary || j2.revision_reason || "暂无摘要")}</div>
        <div class="metric-row">
          <div class="mini-box"><div class="k">预测方向</div><div class="v">${esc(p.expected_direction || "--")}</div></div>
          <div class="mini-box"><div class="k">预期周涨跌区间</div><div class="v">${fmtPct(p.expected_low_pct)} ~ ${fmtPct(p.expected_high_pct)}</div></div>
          <div class="mini-box"><div class="k">关键支撑位</div><div class="v down">¥${fmtPrice(p.support_price)}</div></div>
          <div class="mini-box"><div class="k">关键压力位</div><div class="v up">¥${fmtPrice(p.resistance_price)}</div></div>
        </div>
      </div>
    </div>

    <div class="section-block">
      <h4>🚨 核心证伪条件（周中追踪监控红线）</h4>
      <ul class="trigger-list">
        ${triggers.length ? triggers.map((t) => `<li>${esc(t)}</li>`).join("") : "<li>未列出证伪条件</li>"}
      </ul>
    </div>

    <div class="section-block">
      <h4>📜 裁判终审裁决书（严格盲测，不受持仓成本影响）</h4>
      <div class="prose-pre">${esc(j2.detailed_rationale || "")}</div>
      ${j2.v1_audit ? `<div class="muted small" style="margin-top:10px;"><strong>与 v1 原判对照：</strong>${esc(j2.v1_audit)}</div>` : ""}
    </div>

    <div class="section-block" style="border-color: rgba(245,158,11,0.35);">
      <h4>💼 个性化持仓应对预案（客观裁决锁定后结合您的实际持仓生成）</h4>
      <div class="muted small" style="margin-bottom:8px;">${esc(pa.position_status || "")}</div>
      <div style="font-weight:650; color:#fde68a; margin-bottom:10px;">核心思路：${esc(pa.action_summary || "--")}</div>
      <div class="two-col">
        <div class="mini-box"><div class="k">若放量突破压力位</div><div class="small" style="margin-top:4px;">${esc(pa.if_breakout_resistance || "--")}</div></div>
        <div class="mini-box"><div class="k">若跌破支撑 / 触证伪线</div><div class="small" style="margin-top:4px;">${esc(pa.if_break_support || "--")}</div></div>
        <div class="mini-box"><div class="k">若缩量震荡</div><div class="small" style="margin-top:4px;">${esc(pa.if_sideways || "--")}</div></div>
        <div class="mini-box"><div class="k">风控纪律线</div><div class="small" style="margin-top:4px;">${esc(pa.risk_control_line || "--")}</div></div>
      </div>
    </div>
  `;
  document.getElementById("tab-verdict").innerHTML = verdictHtml;

  // Tab 2: Full 2-Round Debate
  const renderSideR1 = (roleCls, title, data) => {
    const pts = data?.points || [];
    const srcs = data?.web_sources || [];
    return `
      <div class="side-card ${roleCls}">
        <div style="display:flex; justify-content:space-between; align-items:center;">
          <h4>${title}</h4>
          <span class="pill pill-muted">力度 ${data?.stance_strength ?? "--"}/10</span>
        </div>
        <div class="small" style="margin:6px 0 8px;">${esc(data?.core_thesis || "")}</div>
        ${pts
          .map(
            (pt) => `
          <div class="point-card">
            <div class="point-title"><span>${esc(pt.title)}</span><span class="muted small">信心 ${pt.confidence ?? "--"}%</span></div>
            <div class="point-body">${esc(pt.reasoning)}</div>
            <div>${(pt.evidence_refs || []).map((r) => `<span class="ev-chip">${esc(r)}</span>`).join("")}</div>
          </div>
        `
          )
          .join("")}
        ${data?.weak_link ? `<div class="muted small" style="margin-top:8px;"><strong>坦承薄弱点：</strong>${esc(data.weak_link)}</div>` : ""}
        ${
          srcs.length
            ? `<div style="margin-top:8px;"><span class="muted small">联网来源：</span>${srcs
                .slice(0, 6)
                .map((s) => `<a class="ev-chip" href="${esc(s.url)}" target="_blank">${esc((s.title || s.url).slice(0, 22))}</a>`)
                .join("")}</div>`
            : ""
        }
      </div>
    `;
  };

  const renderSideR2 = (roleCls, title, data) => {
    const rebs = data?.rebuttals || [];
    const ans = data?.answers_to_judge || [];
    return `
      <div class="side-card ${roleCls}">
        <div style="display:flex; justify-content:space-between;">
          <h4>${title}</h4>
          <span class="pill pill-muted">二轮信心 ${data?.updated_confidence ?? "--"}%</span>
        </div>
        ${rebs
          .map(
            (r) => `
          <div class="point-card">
            <div class="point-title">反驳：${esc(r.target_opponent_point)}</div>
            <div class="point-body">${esc(r.counter_argument)}</div>
          </div>
        `
          )
          .join("")}
        ${ans
          .map(
            (a) => `
          <div class="point-card">
            <div class="point-title">答裁判：${esc(a.question)}</div>
            <div class="point-body">${esc(a.answer)}</div>
          </div>
        `
          )
          .join("")}
        ${data?.closing_statement ? `<div class="small" style="margin-top:8px; color:#93c5fd;"><strong>结辩：</strong>${esc(data.closing_statement)}</div>` : ""}
      </div>
    `;
  };

  const j1 = p.judge_r1 || {};
  const roundsHtml = `
    <div class="muted small" style="margin-bottom:8px;">第一轮：独立联网调研与核心举证（信息隔离）</div>
    <div class="versus-grid">
      ${renderSideR1("bull", "🔴 多方第 1 轮（看多催化）", p.bull_r1)}
      ${renderSideR1("bear", "🟢 空方第 1 轮（反共识风控）", p.bear_r1)}
    </div>

    <div class="section-block">
      <h4>⚖️ 裁判第 1 轮审理：争议焦点与质证清单（不提前站队）</h4>
      <div class="small" style="margin-bottom:8px;">${esc(j1.preliminary_observation || "")}</div>
      <div class="two-col">
        <div class="mini-box">
          <div class="k">向多方质证</div>
          <div class="small" style="margin-top:4px;">${(j1.questions_for_bull || []).map((q, i) => `${i + 1}. ${esc(q)}`).join("<br/>") || "--"}</div>
        </div>
        <div class="mini-box">
          <div class="k">向空方质证</div>
          <div class="small" style="margin-top:4px;">${(j1.questions_for_bear || []).map((q, i) => `${i + 1}. ${esc(q)}`).join("<br/>") || "--"}</div>
        </div>
      </div>
      ${j1.evidence_audit ? `<div class="muted small" style="margin-top:8px;"><strong>证据核查：</strong>${esc(j1.evidence_audit)}</div>` : ""}
    </div>

    <div class="muted small" style="margin-bottom:8px;">第二轮：交叉反驳与回答裁判质证</div>
    <div class="versus-grid">
      ${renderSideR2("bull", "🔴 多方第 2 轮反击", p.bull_r2)}
      ${renderSideR2("bear", "🟢 空方第 2 轮反击", p.bear_r2)}
    </div>
  `;
  document.getElementById("tab-rounds").innerHTML = roundsHtml;

  // Tab 3: Evidence Packet
  const dp = p.data_packet || {};
  const fs = dp.fact_sheet || {};
  const evItems = dp.evidence_items || [];
  const srcStatus = dp.sources_status || {};
  const evHtml = `
    <div class="section-block">
      <h4>📡 数据源健康度 (${dp.ok_source_count ?? "--"}/${dp.total_source_count ?? "--"})</h4>
      <div>${Object.entries(srcStatus)
        .map(([k, v]) => `<span class="ev-chip" style="color:${v === "ok" ? "#4ade80" : "#f05252"}">${esc(k)}: ${esc(v)}</span>`)
        .join("")}</div>
    </div>
    ${
      fs.stock_snapshot
        ? `<div class="section-block">
            <h4>🧹 DeepSeek 清洗事实概要</h4>
            <div class="small"><strong>个股快照：</strong>${esc(fs.stock_snapshot)}</div>
            <div class="small" style="margin-top:4px;"><strong>大盘情绪：</strong>${esc(fs.market_mood || "")}</div>
           </div>`
        : ""
    }
    <div class="section-block">
      <h4>📑 编号一手证据清单 (${evItems.length} 条)</h4>
      ${evItems
        .map(
          (ev) => `
        <div class="check-row" style="margin-bottom:6px;">
          <span class="ev-chip">${esc(ev.id)}</span>
          <strong>[${esc(ev.category)}]</strong>
          ${ev.date ? `<span class="muted">(${esc(ev.date)})</span>` : ""}
          <span>${esc(ev.text)}</span>
        </div>
      `
        )
        .join("")}
    </div>
  `;
  document.getElementById("tab-evidence").innerHTML = evHtml;
}

// Start Streaming Debate via Fetch SSE
document.getElementById("btn-start-debate").addEventListener("click", async () => {
  if (state.debateRunning) return;
  const symbol = document.getElementById("debate-symbol-select").value;
  if (!symbol) {
    showToast("请先在「自选与持仓」添加自选股");
    return;
  }
  const customFocus = document.getElementById("debate-custom-focus").value.trim();
  const logEl = document.getElementById("debate-progress-log");
  logEl.style.display = "flex";
  logEl.innerHTML = `<div class="log-line"><span>⏳</span><span>正在启动满血两轮辩论引擎...</span></div>`;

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
          renderPredictionDetail(evt.data.prediction);
          showToast("本周推演完成并已存档！");
          loadPredictions();
          loadWatchlist();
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
    btn.textContent = "开始满血两轮推演";
  }
});

// Free data packet preview (zero LLM tokens)
document.getElementById("btn-preview-packet").addEventListener("click", async () => {
  const symbol = document.getElementById("debate-symbol-select").value;
  if (!symbol) return showToast("请先选择自选股");
  showToast("正在拉取 17 项一手 A 股数据...");
  try {
    const packet = await api(`/api/data/packet/${symbol}?fresh=true`);
    document.getElementById("debate-empty-state").style.display = "none";
    document.getElementById("debate-detail-container").style.display = "block";
    document.getElementById("rep-title").textContent = `${packet.name} (${packet.symbol}) · 一手数据证据包预览`;
    document.getElementById("rep-meta").textContent = `采集于 ${packet.as_of} · ${packet.ok_source_count}/${packet.total_source_count} 源正常（未消耗 LLM Token）`;
    renderPredictionDetail({
      id: 0,
      symbol: packet.symbol,
      stock_name: packet.name,
      week_label: "数据预览",
      version: 0,
      lights_rating: "数据就绪",
      expected_direction: "--",
      data_packet: packet,
      judge_r2: { verdict_summary: "已拉取最新 17 项 A 股一手数据，点击左侧「开始满血两轮推演」即可进入辩论。" },
    });
    document.querySelector('[data-tab="evidence"]').click();
  } catch (err) {
    showToast("预览数据失败：" + err.message);
  }
});

document.getElementById("report-tabs").addEventListener("click", (e) => {
  const btn = e.target.closest(".tab-btn");
  if (!btn) return;
  document.querySelectorAll(".tab-btn").forEach((b) => b.classList.toggle("active", b === btn));
  document.querySelectorAll(".tab-pane").forEach((p) => p.classList.toggle("active", p.id === `tab-${btn.dataset.tab}`));
});

document.getElementById("btn-goto-track").addEventListener("click", () => switchView("tracking"));
document.getElementById("btn-refresh-preds").addEventListener("click", loadPredictions);

// =====================================================================
// Mid-Week Tracking & Weekend Review (Stage 4)
// =====================================================================

async function loadTrackingAndScoreboard() {
  try {
    const [predsData, sbData] = await Promise.all([
      api("/api/predictions?limit=25"),
      api("/api/reviews/scoreboard"),
    ]);
    const stats = sbData.stats;
    document.getElementById("sb-total").textContent = stats.total_reviews;
    document.getElementById("sb-range").textContent = `区间命中率 ${stats.range_hit_rate_pct}%`;
    document.getElementById("sb-dir-rate").textContent = stats.total_reviews ? `${stats.direction_hit_rate_pct}%` : "--";
    document.getElementById("sb-bull-bear").textContent = stats.total_reviews
      ? `${stats.avg_bull_score} / ${stats.avg_bear_score}`
      : "-- / --";
    document.getElementById("sb-judge").textContent = stats.total_reviews ? `${stats.avg_judge_score}` : "--";
    const activeMems = (sbData.memories || []).filter((m) => m.active).length;
    document.getElementById("sb-mem-count").textContent = `活跃经验记忆 ${activeMems} 条`;

    // Build review map by prediction_id
    const reviewByPred = {};
    (sbData.reviews || []).forEach((r) => {
      reviewByPred[r.prediction_id] = r;
    });

    const cardsEl = document.getElementById("tracking-cards-list");
    const items = predsData.items || [];
    if (!items.length) {
      cardsEl.innerHTML = `<div class="muted small">暂无推演记录，请先在「周度推演剧场」生成本周推演。</div>`;
    } else {
      cardsEl.innerHTML = items
        .map((p) => {
          const rev = reviewByPred[p.id];
          const revBadge = rev
            ? `<span class="pill ${rev.direction_hit ? "pill-up" : "pill-down"}">已复盘 · 实盘 ${fmtPct(rev.actual_pct)} (${rev.direction_hit ? "方向命中" : "方向偏离"})</span>`
            : `<span class="pill pill-muted">待周末复盘</span>`;
          return `
            <div class="track-card" id="track-card-${p.id}">
              <div class="track-card-header">
                <div>
                  <strong>${esc(p.stock_name || p.symbol)} (${p.symbol})</strong>
                  <span class="mkt-tag">v${p.version}</span>
                  ${ratingBadge(p.lights_rating)}
                  ${revBadge}
                  <div class="muted small" style="margin-top:4px;">
                    周期：${esc(p.week_label)} · 预期 ${fmtPct(p.expected_low_pct)}~${fmtPct(p.expected_high_pct)} · 支撑 ¥${fmtPrice(p.support_price)} / 压力 ¥${fmtPrice(p.resistance_price)} · 已巡检 ${p.check_count} 次
                  </div>
                </div>
                <div class="btn-group">
                  <button class="btn btn-ghost btn-xs" onclick="openPredictionDetail(${p.id})">看推演</button>
                  <button class="btn btn-primary btn-xs" onclick="triggerMidweekCheck(${p.id})">🔍 轻量巡检</button>
                  <button class="btn btn-accent btn-xs" onclick="triggerMidweekRevision(${p.id})">🚨 黑天鹅修正(v${p.version + 1})</button>
                  <button class="btn btn-ghost btn-xs" onclick="triggerWeeklyReview(${p.id})">📝 周末复盘</button>
                </div>
              </div>
              <div id="track-output-${p.id}" class="check-timeline" style="${rev ? "" : "display:none;"}">
                ${
                  rev
                    ? `<div class="check-row"><strong>周末复盘（多 ${rev.bull_score} / 空 ${rev.bear_score} / 裁判 ${rev.judge_score}）：</strong><div class="prose-pre" style="margin-top:6px;">${esc(rev.review_markdown)}</div></div>`
                    : ""
                }
              </div>
            </div>
          `;
        })
        .join("");
    }

    // Memories
    const memEl = document.getElementById("memory-list");
    const mems = sbData.memories || [];
    if (!mems.length) {
      memEl.innerHTML = `<div class="muted small">暂无已沉淀的复盘记忆，完成一次周末复盘后会自动提炼入库。</div>`;
    } else {
      memEl.innerHTML = mems
        .map(
          (m) => `
          <div class="memory-item ${m.active ? "" : "inactive"}">
            <div>
              <div>
                <span class="mkt-tag">${m.symbol ? esc(m.stock_name || m.symbol) : "全局通用"}</span>
                <span class="pill pill-muted">${esc(m.category)}</span>
                <span style="margin-left:6px;">${esc(m.lesson)}</span>
              </div>
              <div class="muted small" style="margin-top:3px;">沉淀于 ${m.created_at}</div>
            </div>
            <div class="btn-group">
              <button class="btn btn-ghost btn-xs" onclick="toggleMemory(${m.id}, ${!m.active})">${m.active ? "停用" : "启用"}</button>
              <button class="btn btn-danger-ghost btn-xs" onclick="deleteMemory(${m.id})">删</button>
            </div>
          </div>
        `
        )
        .join("");
    }
  } catch (err) {
    showToast("加载追踪与复盘失败：" + err.message);
  }
}

window.triggerMidweekCheck = async function (predId) {
  const note = prompt("（可选）输入您看到的突发消息或备注，留空则直接由 DeepSeek 拉最新价与快讯巡检：", "") ?? "";
  showToast("DeepSeek 正在执行周中轻量巡检...");
  try {
    const res = await api(`/api/tracking/check/${predId}`, {
      method: "POST",
      body: JSON.stringify({ user_note: note }),
    });
    const c = res.check;
    const outEl = document.getElementById(`track-output-${predId}`);
    outEl.style.display = "flex";
    const sevCls = c.severity === "BLACK_SWAN" ? "pill-up" : c.severity === "WARNING" ? "pill-down" : "pill-muted";
    outEl.innerHTML =
      `<div class="check-row">
        <span class="pill ${sevCls}">${c.severity}</span>
        <span>现价 ¥${fmtPrice(c.current_price)} (较推演 ${fmtPct(c.pct_since_pred)})</span>
        ${c.recommend_revision ? `<span class="pill pill-up">建议触发深度修正!</span>` : ""}
        <div style="margin-top:5px;">${esc(c.summary)}</div>
      </div>` + outEl.innerHTML;
    showToast(`轻量巡检完成：${c.severity}`);
  } catch (err) {
    showToast("巡检失败：" + err.message);
  }
};

window.triggerMidweekRevision = async function (predId) {
  const note = prompt("请输入触发深度修正的原因（如突发公告/政策/跌破支撑），系统将保留原判并生成新版本：", "周中异动复评");
  if (note === null) return;
  showToast("Gemini 4 Carbon 正在刷新数据并生成修正版本（约 20~40 秒）...");
  try {
    const res = await api(`/api/tracking/revise/${predId}`, {
      method: "POST",
      body: JSON.stringify({ user_note: note }),
    });
    showToast(`已生成修正版 v${res.prediction.version}（原版已保留）`);
    await loadTrackingAndScoreboard();
    await loadWatchlist();
  } catch (err) {
    showToast("深度修正失败：" + err.message);
  }
};

window.triggerWeeklyReview = async function (predId) {
  showToast("正在拉取真实周 K 并由 Gemini 4 Carbon 生成周末复盘...");
  try {
    const res = await api(`/api/reviews/${predId}`, {
      method: "POST",
      body: JSON.stringify({}),
    });
    showToast(`周末复盘完成！已沉淀 ${res.review.lessons.length} 条经验进入记忆库`);
    await loadTrackingAndScoreboard();
  } catch (err) {
    showToast("复盘失败：" + err.message);
  }
};

window.toggleMemory = async function (id, active) {
  try {
    await api(`/api/memories/${id}`, { method: "PATCH", body: JSON.stringify({ active }) });
    await loadTrackingAndScoreboard();
  } catch (err) {
    showToast(err.message);
  }
};

window.deleteMemory = async function (id) {
  if (!confirm("确定删除这条复盘经验记忆吗？")) return;
  try {
    await api(`/api/memories/${id}`, { method: "DELETE" });
    await loadTrackingAndScoreboard();
  } catch (err) {
    showToast(err.message);
  }
};

document.getElementById("btn-refresh-tracking").addEventListener("click", loadTrackingAndScoreboard);

// =====================================================================
// Settings & Connectivity Test
// =====================================================================

async function loadSettings() {
  try {
    const data = await api("/api/settings");
    state.settings = data.settings || {};
    const form = document.getElementById("settings-form");
    for (const [k, v] of Object.entries(state.settings)) {
      const input = form.elements.namedItem(k);
      if (input) input.value = v ?? "";
    }

    const setBadge = (id, ok, fallbackText) => {
      const el = document.getElementById(id);
      el.textContent = ok ? "已配置" : fallbackText;
      el.classList.toggle("ok", !!ok);
    };
    setBadge("badge-gemini", state.settings.has_gemini_api_key, "未配置");
    setBadge("badge-deepseek", state.settings.has_deepseek_api_key, "未配置");
    setBadge("badge-bocha", state.settings.has_bocha_api_key, "未配置（可选）");

    const hint = document.getElementById("api-status-hint");
    if (state.settings.has_gemini_api_key && state.settings.has_deepseek_api_key) {
      hint.textContent = "Gemini & DeepSeek 已就绪";
    } else {
      hint.textContent = "请前往「设置」填入 API Key";
    }
  } catch (err) {
    showToast("加载设置失败：" + err.message);
  }
}

document.getElementById("settings-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const values = {};
  for (const [k, v] of fd.entries()) {
    values[k] = v;
  }
  try {
    await api("/api/settings", { method: "PUT", body: JSON.stringify({ values }) });
    showToast("设置已保存到本地数据库");
    await loadSettings();
  } catch (err) {
    showToast("保存失败：" + err.message);
  }
});

document.getElementById("btn-test-conn").addEventListener("click", async () => {
  const out = document.getElementById("conn-test-result");
  out.style.display = "block";
  out.textContent = "正在并发测试 Gemini / DeepSeek / 博查 连通性，请稍候...";
  try {
    const res = await api("/api/settings/test", { method: "POST" });
    const fmt = (name, r) =>
      r.ok
        ? `✅ ${name}：正常${r.latency_ms ? ` (${r.latency_ms}ms)` : ""}${r.skipped ? ` - ${r.message}` : ""}`
        : `❌ ${name}：失败 - ${r.message || "未知错误"}`;
    out.innerHTML = [
      fmt("Gemini", res.gemini),
      fmt("DeepSeek", res.deepseek),
      fmt("博查搜索", res.bocha),
    ].join("<br/>");
  } catch (err) {
    out.textContent = "测试请求失败：" + err.message;
  }
});

// =====================================================================
// Navigation & Global Bindings
// =====================================================================

document.querySelectorAll(".nav-item").forEach((btn) => {
  btn.addEventListener("click", () => switchView(btn.dataset.view));
});

document.querySelectorAll("[data-close-modal]").forEach((btn) => {
  btn.addEventListener("click", () => closeModal(btn.dataset.closeModal));
});

document.querySelectorAll(".modal-backdrop").forEach((bg) => {
  bg.addEventListener("click", (e) => {
    if (e.target === bg) bg.classList.remove("open");
  });
});

document.getElementById("btn-open-add-stock").addEventListener("click", () => openModal("modal-add-stock"));
document.getElementById("btn-open-quick-trade").addEventListener("click", () => openQuickTradeFor(null));
document.getElementById("btn-refresh-all").addEventListener("click", async () => {
  await Promise.all([loadIndices(), loadWatchlist()]);
  showToast("实时行情已刷新");
});

(async function boot() {
  await loadSettings();
  await Promise.all([loadIndices(), loadWatchlist()]);
})();
