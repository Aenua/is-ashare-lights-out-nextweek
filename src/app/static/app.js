const state = {
  watchlist: [],
  settings: {},
  drawerSymbol: null,
  searchTimer: null,
};

const TRADE_LABELS = {
  BUY: { text: "买入", cls: "pill-up" },
  SELL: { text: "卖出", cls: "pill-down" },
  INIT: { text: "期初", cls: "pill-muted" },
  DIVIDEND: { text: "分红", cls: "pill-up" },
  BONUS: { text: "送转", cls: "pill-muted" },
};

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

function showToast(msg) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.classList.add("show");
  clearTimeout(el._timer);
  el._timer = setTimeout(() => el.classList.remove("show"), 2600);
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
}

function openModal(id) {
  document.getElementById(id).classList.add("open");
}

function closeModal(id) {
  document.getElementById(id).classList.remove("open");
}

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
            <span class="idx-name">${idx.name}</span>
            <span class="idx-price ${cls}">${fmtPrice(idx.price)}</span>
            <span class="${cls}">${fmtPct(idx.change_pct)}</span>
          </div>
        `;
      })
      .join("");
  } catch (e) {
    strip.innerHTML = `<span class="muted small">指数加载失败</span>`;
  }
}

async function loadWatchlist() {
  try {
    const data = await api("/api/watchlist?refresh_quotes=true");
    state.watchlist = data.items || [];
    renderSummary(data.summary);
    renderWatchlistTable(state.watchlist);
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

      return `
        <tr>
          <td>
            <div class="stock-name">${item.name}</div>
            <div class="stock-meta">
              <span class="mkt-tag">${item.market}</span>
              <span>${item.symbol}</span>
              ${item.note ? `<span>· ${item.note}</span>` : ""}
            </div>
          </td>
          <td class="num">${priceHtml}</td>
          <td class="num">${sharesHtml}</td>
          <td class="num">${costHtml}</td>
          <td class="num">${unHtml}</td>
          <td class="num">${reHtml}</td>
          <td><span class="pill pill-muted">待接入推演</span></td>
          <td class="right">
            <div class="row-actions">
              <button class="btn btn-ghost btn-xs" onclick="openQuickTradeFor('${item.symbol}')">记一笔</button>
              <button class="btn btn-ghost btn-xs" onclick="openHistoryDrawer('${item.symbol}')">流水</button>
              <button class="btn btn-primary btn-xs" onclick="openDebatePlaceholder('${item.symbol}', '${item.name}')">推演下周</button>
              <button class="btn btn-danger-ghost btn-xs" onclick="removeStock('${item.symbol}', '${item.name}')">删</button>
            </div>
          </td>
        </tr>
      `;
    })
    .join("");
}

// ---------- Add Stock & Search ----------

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
          <div class="search-item" data-symbol="${s.symbol}" data-name="${s.name}">
            <span><strong>${s.name}</strong> <span class="muted">${s.symbol}</span></span>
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
  if (!confirm(`确定删除自选股「${name} (${symbol})」以及它的全部本地交易流水吗？`)) return;
  try {
    await api(`/api/watchlist/${symbol}`, { method: "DELETE" });
    showToast(`已移除 ${name}`);
    await loadWatchlist();
  } catch (err) {
    showToast(err.message);
  }
};

// ---------- Quick Trade ----------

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
    .map((item) => `<option value="${item.symbol}">${item.name} (${item.symbol})</option>`)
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

// ---------- History Drawer ----------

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
                ${t.note ? `<div class="history-meta">备注：${t.note}</div>` : ""}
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

window.openDebatePlaceholder = function (symbol, name) {
  switchView("debate");
  document.getElementById("selected-debate-hint").innerHTML =
    `已选中 <strong>${name} (${symbol})</strong>：下一阶段（阶段 2–3）接入 A 股 15+ 核心数据接口与 Gemini 4 Carbon / DeepSeek 两轮三角色辩论引擎后，即可一键推演下周行情！`;
};

// ---------- Settings ----------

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

// ---------- Navigation & Modal Bindings ----------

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

// Initial boot
(async function boot() {
  await loadSettings();
  await Promise.all([loadIndices(), loadWatchlist()]);
})();
