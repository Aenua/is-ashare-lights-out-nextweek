const state = {
  watchlist: [],
  settings: {},
  selectedSymbol: null,
  chartPeriod: "intraday",
  chartAdjust: "qfq",
  overviewCache: {},
  overviewCacheTs: {},
  localStockCache: {},
  klineCache: {},
  intradayCache: {},
  inflightIntraday: {},
  inflightKline: {},
  inflightOverview: {},
  inflightLocalBundle: {},
  prewarmTimer: null,
  usageSummary: null,
  lastSeenUsageEventId: null,
  costScope: "latest", // "latest" | "total"
  chartPrediction: null, // strictly latest/current week prediction for K-line & intraday S/R lines
  currentPrediction: null, // currently opened prediction report in #prediction-report-view
  reportActiveNode: "verdict",
  reportPrevNode: "verdict",
  stockPredictions: [],
  stockFailedRuns: [],
  activeDebate: null,
  viewingLiveDebate: null,
  watchlistScrollTop: 0,
  detailScrollTop: 0,
  stockScoreboard: null,
  memoriesOpenForSymbol: null,
  debateRunning: false,
  midweekChecks: {},
  weeklyReviews: {},
  activeWeekStackId: {}, // transient { [wkKey]: predId }, resets to latest version on page refresh
  predDeckPage: 0,
  predDeckPageDir: 0,
  drawerSymbol: null,
  mobilePane: "list", // "list" | "detail" (active on <= 820px viewport)
};

function isMobileViewport() {
  return typeof window !== "undefined" && window.matchMedia("(max-width: 820px)").matches;
}

function isIntradayPeriod(period) {
  return period === "intraday" || period === "intraday_1d" || period === "intraday_5d";
}

function intradayDefaultDaysOf(period) {
  return period === "intraday_5d" ? 5 : 1;
}

function closeTopbarStrips() {
  document.getElementById("indices-expand-strip")?.classList.remove("open");
  document.getElementById("sh-index-trigger")?.classList.remove("open");
  document.getElementById("cost-expand-strip")?.classList.remove("open");
  document.getElementById("cost-trigger")?.classList.remove("open");
}

function syncMobileBodyClass() {
  document.body.classList.toggle("mobile-pane-detail", state.mobilePane === "detail");
}

function enterMobileDetailPane({ pushHistory = true } = {}) {
  const wasList = state.mobilePane !== "detail";
  const cardsEl = document.getElementById("watchlist-cards");
  if (wasList && cardsEl) {
    state.watchlistScrollTop = cardsEl.scrollTop;
  }
  state.mobilePane = "detail";
  syncMobileBodyClass();
  closeTopbarStrips();
  const canvas = document.querySelector(".detail-canvas");
  if (canvas) canvas.scrollTop = 0;
  if (isMobileViewport() && pushHistory && wasList) {
    try {
      window.history.pushState({ loView: "detail", symbol: state.selectedSymbol }, "");
    } catch (_) {}
  }
  requestAnimationFrame(() => {
    if (typeof klineChart !== "undefined" && klineChart.resize) klineChart.resize();
  });
}

function enterMobileListPane({ fromPopState = false } = {}) {
  const reportView = document.getElementById("prediction-report-view");
  if (reportView && reportView.style.display !== "none") {
    closePredictionReportView({ fromPopState: true });
  }
  if (state.mobilePane === "list") return;
  state.mobilePane = "list";
  syncMobileBodyClass();
  const cardsEl = document.getElementById("watchlist-cards");
  if (cardsEl) {
    const savedScroll = state.watchlistScrollTop || 0;
    cardsEl.scrollTop = savedScroll;
    requestAnimationFrame(() => {
      if (cardsEl) cardsEl.scrollTop = savedScroll;
    });
  }
  closeTopbarStrips();
  if (isMobileViewport() && !fromPopState && window.history.state?.loView === "detail") {
    try {
      window.history.back();
    } catch (_) {}
  }
}

function notifyMobileReportOpened() {
  if (!isMobileViewport()) return;
  if (window.history.state?.loView !== "report") {
    try {
      window.history.pushState({ loView: "report", symbol: state.selectedSymbol }, "");
    } catch (_) {}
  }
}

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
  const num = Number(v);
  const s4 = num.toFixed(4);
  return s4.endsWith("0") ? num.toFixed(3) : s4;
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
  if (rating.includes("关灯")) return "bearish";
  if (rating.includes("肉") || rating.includes("吃")) return "bullish";
  return "neutral";
}

function showToast(msg) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.classList.add("show");
  clearTimeout(el._timer);
  el._timer = setTimeout(() => el.classList.remove("show"), 3000);
}

const APP_BASE = (() => {
  const p = window.location.pathname || "/";
  if (p === "/") return "";
  return p.endsWith("/") ? p.slice(0, -1) : p.replace(/\/[^/]*$/, "");
})();

function apiUrl(path) {
  if (!path) return APP_BASE || "/";
  if (/^https?:\/\//i.test(path)) return path;
  const norm = path.startsWith("/") ? path : `/${path}`;
  return `${APP_BASE}${norm}`;
}

function _syncDesktopWindowChrome() {
  const isDesktop = Boolean(window.pywebview?.api?.minimize || window.pywebview?.api?.close);
  document.documentElement.classList.toggle("is-desktop-client", isDesktop);
  const dragLayer = document.querySelector(".topbar-drag-layer");
  if (dragLayer) {
    if (isDesktop) dragLayer.setAttribute("title", "按住空白处拖动窗口");
    else dragLayer.removeAttribute("title");
  }
}
_syncDesktopWindowChrome();
window.addEventListener("pywebviewready", _syncDesktopWindowChrome);

let _redirectingWebAuth = false;
function _handleWebAuthExpired(status, hasJsonDetail = false) {
  if (status === 403 && !hasJsonDetail && !document.documentElement.classList.contains("is-desktop-client")) {
    if (!_redirectingWebAuth) {
      _redirectingWebAuth = true;
      showToast("门禁会话已过期，正在返回验证页...");
      setTimeout(() => {
        window.location.href = "/";
      }, 650);
    }
    return true;
  }
  return false;
}

function promptCloudLoginForPortfolio(customMsg) {
  showToast(customMsg || "请先登录或注册账号，自选股与持仓将自动绑定您的账户");
  setBetaAuthMode("login");
  openModal("modal-beta-token");
}

async function api(url, options = {}) {
  const res = await fetch(apiUrl(url), {
    credentials: "same-origin",
    headers: { "Content-Type": "application/json" },
    ...options,
  });
  let data = null;
  const ct = (res.headers.get("content-type") || "").toLowerCase();
  if (ct.includes("application/json")) {
    data = await res.json().catch(() => null);
  }
  if (_handleWebAuthExpired(res.status, Boolean(data && data.detail))) {
    throw new Error("门禁会话已过期，请重新验证");
  }
  if (res.headers.get("X-Auth-Required") === "cloud_account") {
    const msg = (data && data.detail) || "请先登录或注册账号，自选股与持仓将自动绑定您的账户";
    promptCloudLoginForPortfolio(msg);
    const authErr = new Error(msg);
    authErr.cloudLoginRequired = true;
    throw authErr;
  }
  if (!data) data = {};
  if (!res.ok) throw new Error(data.detail || `请求失败 (${res.status})`);
  return data;
}

window.openModal = function (id) {
  document.getElementById(id).classList.add("open");
};

window.closeModal = function (id) {
  document.getElementById(id).classList.remove("open");
};

let _confirmResolver = null;
let _confirmHasOptions = false;

function resolveConfirmDialog(result) {
  const modal = document.getElementById("modal-confirm");
  const optsEl = document.getElementById("confirm-modal-options");
  const values = {};
  if (_confirmHasOptions && optsEl) {
    optsEl.querySelectorAll('input[data-opt-key]').forEach((inp) => {
      values[inp.dataset.optKey] = !!inp.checked;
    });
  }
  if (modal) modal.classList.remove("open");
  if (_confirmResolver) {
    const fn = _confirmResolver;
    const hasOpts = _confirmHasOptions;
    _confirmResolver = null;
    _confirmHasOptions = false;
    fn(hasOpts ? { confirmed: !!result, values } : !!result);
  }
}

function showConfirmDialog({ title = "确认操作", message = "", html = "", confirmText = "确认", cancelText = "取消", danger = true, options = null, optionType = "checkbox" } = {}) {
  return new Promise((resolve) => {
    if (_confirmResolver) resolveConfirmDialog(false);
    const hasOpts = Array.isArray(options) && options.length > 0;
    const inpType = optionType === "radio" ? "radio" : "checkbox";
    _confirmResolver = resolve;
    _confirmHasOptions = hasOpts;
    const titleEl = document.getElementById("confirm-modal-title");
    const msgEl = document.getElementById("confirm-modal-msg");
    const optsEl = document.getElementById("confirm-modal-options");
    const okBtn = document.getElementById("btn-confirm-ok");
    const cancelBtn = document.getElementById("btn-confirm-cancel");
    if (titleEl) titleEl.textContent = title;
    if (msgEl) {
      if (html) {
        msgEl.innerHTML = html;
      } else {
        msgEl.textContent = message;
      }
    }
    if (cancelBtn) cancelBtn.textContent = cancelText;
    if (optsEl) {
      if (hasOpts) {
        optsEl.innerHTML = options
          .map(
            (opt) => `
            <label class="confirm-option-item">
              <input type="${inpType}" ${inpType === "radio" ? 'name="confirm-modal-radio"' : ""} data-opt-key="${esc(opt.key)}" ${opt.checked ? "checked" : ""} />
              <span class="confirm-option-text">
                <span class="confirm-option-label">${esc(opt.label)}</span>
                ${opt.desc ? `<span class="confirm-option-desc">${esc(opt.desc)}</span>` : ""}
              </span>
            </label>`
          )
          .join("");
        optsEl.style.display = "flex";
      } else {
        optsEl.innerHTML = "";
        optsEl.style.display = "none";
      }
    }
    if (okBtn) {
      okBtn.textContent = confirmText;
      okBtn.className = `pill-btn ${danger ? "danger" : "primary"}`;
    }
    openModal("modal-confirm");
  });
}

let _promptResolver = null;

function resolvePromptDialog(confirmed) {
  const modal = document.getElementById("modal-midweek-prompt");
  const inputEl = document.getElementById("midweek-modal-input");
  const val = inputEl ? inputEl.value.trim() : "";
  if (modal) modal.classList.remove("open");
  if (_promptResolver) {
    const fn = _promptResolver;
    _promptResolver = null;
    fn(confirmed ? val : null);
  }
}

function showPromptDialog({
  title = "周中快检",
  message = "",
  placeholder = "",
  defaultValue = "",
  confirmText = "开始快检",
  cancelText = "取消",
} = {}) {
  return new Promise((resolve) => {
    if (_promptResolver) resolvePromptDialog(false);
    _promptResolver = resolve;
    const titleEl = document.getElementById("midweek-modal-title");
    const descEl = document.getElementById("midweek-modal-desc");
    const inputEl = document.getElementById("midweek-modal-input");
    const okBtn = document.getElementById("btn-midweek-ok");
    const cancelBtn = document.getElementById("btn-midweek-cancel");
    if (titleEl) titleEl.textContent = title;
    if (descEl) {
      descEl.textContent = message;
      descEl.style.display = message ? "block" : "none";
    }
    if (inputEl) {
      inputEl.placeholder = placeholder;
      inputEl.value = defaultValue;
    }
    if (okBtn) okBtn.textContent = confirmText;
    if (cancelBtn) cancelBtn.textContent = cancelText;
    openModal("modal-midweek-prompt");
    if (inputEl) {
      requestAnimationFrame(() => {
        inputEl.focus();
        if (defaultValue) inputEl.select();
      });
    }
  });
}

// =====================================================================
// Rightward-Expanding Indices Bar & 15s Market-Hours Auto Refresh
// =====================================================================

function _getTzWeekdayMinutes(timeZone, now = new Date()) {
  try {
    const parts = new Intl.DateTimeFormat("en-US", {
      timeZone,
      weekday: "short",
      hour: "2-digit",
      minute: "2-digit",
      hour12: false,
    }).formatToParts(now);
    const map = {};
    for (const p of parts) map[p.type] = p.value;
    const dayMap = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };
    const day = dayMap[map.weekday] ?? 0;
    const h = Number(map.hour || 0) % 24;
    const m = Number(map.minute || 0);
    return { day, hm: h * 60 + m };
  } catch (_) {
    const utcMs = now.getTime() + now.getTimezoneOffset() * 60000;
    const offsetH = timeZone === "America/New_York" ? -5 : 8;
    const d = new Date(utcMs + offsetH * 3600000);
    return { day: d.getDay(), hm: d.getHours() * 60 + d.getMinutes() };
  }
}

function isAShareMarketOpen() {
  const { day, hm } = _getTzWeekdayMinutes("Asia/Shanghai");
  return day >= 1 && day <= 5 && ((hm >= 565 && hm <= 692) || (hm >= 778 && hm <= 902));
}

function getOpenIndexMarkets() {
  const now = new Date();
  const open = [];
  const cn = _getTzWeekdayMinutes("Asia/Shanghai", now);
  if (cn.day >= 1 && cn.day <= 5 && ((cn.hm >= 555 && cn.hm <= 695) || (cn.hm >= 775 && cn.hm <= 905))) {
    open.push("A股");
  }
  const hk = _getTzWeekdayMinutes("Asia/Hong_Kong", now);
  if (hk.day >= 1 && hk.day <= 5 && ((hk.hm >= 555 && hk.hm <= 725) || (hk.hm >= 775 && hk.hm <= 970))) {
    open.push("港股");
  }
  // New York local time automatically handles US Daylight Saving Time (EDT 21:30 vs EST 22:30 Beijing time)
  const us = _getTzWeekdayMinutes("America/New_York", now);
  if (us.day >= 1 && us.day <= 5 && us.hm >= 565 && us.hm <= 965) {
    open.push("美股");
  }
  return open;
}

function isAnyIndexMarketOpen() {
  return getOpenIndexMarkets().length > 0;
}

function fmtTokensShort(n) {
  const v = Number(n || 0);
  if (v <= 0) return "0 tok";
  if (v >= 1_000_000) return `${(v / 1_000_000).toFixed(2)}M tok`;
  if (v >= 1_000) return `${(v / 1_000).toFixed(1)}k tok`;
  return `${Math.round(v)} tok`;
}

function fmtCostCny(v, { signedPlus = false } = {}) {
  const num = Number(v || 0);
  if (!Number.isFinite(num) || num <= 0) return signedPlus ? "+¥0.00" : "¥0.00";
  const prefix = signedPlus ? "+" : "";
  if (num < 0.01) return `${prefix}¥${num.toFixed(4)}`;
  return `${prefix}¥${num.toFixed(2)}`;
}

let _costFreshTimer = null;

function renderUsageStrip() {
  const data = state.usageSummary;
  const latest = data?.latest || null;
  const total = data?.total || null;
  const scope = state.costScope === "total" ? "total" : "latest";
  const bucket = scope === "total" ? total : latest;
  const prov = data?.active_providers || {};

  const provNameMap = {
    gemini: "Gemini",
    chatgpt: "ChatGPT",
    claude: "Claude",
    deepseek: "DeepSeek",
    qwen: "千问",
    volcengine: "火山引擎",
    kimi: "Kimi",
    glm: "GLM",
    openai_compat: "推理模型",
  };
  const activePid = prov.provider_id || prov.reasoning || "gemini";
  const baseProvName = prov.provider_name || provNameMap[activePid] || "Gemini";
  const reasoningLabel = activePid === "openai_compat" ? "推理模型" : `${baseProvName} 推理`;
  const cleanPid = prov.cleaning || activePid;
  const cleaningLabel = `${provNameMap[cleanPid] || baseProvName} 轻量`;
  const searchNameMap = {
    gemini_search: "Google Search",
    chatgpt_search: "ChatGPT Search",
    claude_search: "Claude Search",
    deepseek_search: "DeepSeek 联网",
    qwen_search: "千问联网",
    volcengine_search: "火山联网",
    kimi_search: "Kimi 联网",
    glm_search: "GLM 联网",
    native_search: `${baseProvName} 联网`,
    bocha: "博查",
    tavily: "Tavily",
    serper: "Serper",
    disabled: "未开启联网",
  };
  const activeSearchKey = bucket?.search?.provider || prov.search || "gemini_search";
  const searchLabel = searchNameMap[activeSearchKey] || `${baseProvName} 联网`;

  const mainLabelEl = document.getElementById("cost-main-label");
  const deltaMoneyEl = document.getElementById("cost-delta-money");
  const totalMoneyEl = document.getElementById("cost-total-money");
  const triggerEl = document.getElementById("cost-trigger");
  const innerEl = document.getElementById("cost-expand-inner");
  const scopeBtn = document.getElementById("btn-cost-scope");

  const runCount = Number(data?.run_count || 0);
  const opCounts = data?.op_counts || {};
  const latestOpLabel = latest?.op_label || "推演";
  const latestStock = latest?.stock_name || latest?.symbol || "";

  // Top-left trigger card ALWAYS displays:
  // 1) Which operation just finished (e.g. "推演 · 招商南油" / "快检 · 高德红外" / "复盘 · 招商南油")
  // 2) Incremental cost of that latest operation (+¥X.XX)
  // 3) Cumulative total cost across all operations (累计 ¥Y.YY)
  if (mainLabelEl) {
    mainLabelEl.textContent =
      runCount > 0
        ? (latestStock ? `${latestOpLabel}·${latestStock}` : `本次${latestOpLabel}`)
        : "Token 费用";
  }
  if (deltaMoneyEl) {
    deltaMoneyEl.textContent =
      runCount > 0
        ? fmtCostCny(latest?.total_cost_cny || 0, { signedPlus: true })
        : "¥0.00";
  }
  if (totalMoneyEl) {
    totalMoneyEl.textContent = `累计 ${fmtCostCny(total?.total_cost_cny || 0)}`;
  }

  const g = bucket?.gemini || { total_tokens: 0, prompt_tokens: 0, completion_tokens: 0, cached_tokens: 0, thoughts_tokens: 0, cost_cny: 0, calls: 0 };
  const d = bucket?.deepseek || { total_tokens: 0, prompt_tokens: 0, completion_tokens: 0, cached_tokens: 0, thoughts_tokens: 0, cost_cny: 0, calls: 0 };
  const s = bucket?.search || { calls: 0, cost_cny: 0 };

  if (triggerEl) {
    const lg = latest?.gemini || { prompt_tokens: 0, completion_tokens: 0, cached_tokens: 0, thoughts_tokens: 0 };
    const ld = latest?.deepseek || { prompt_tokens: 0, completion_tokens: 0 };
    const ls = latest?.search || { calls: 0 };
    const recentLines = (data?.recent_events || [])
      .slice(0, 5)
      .map((ev) => {
        const t = String(ev.created_at || "").replace("T", " ").slice(5, 16);
        const nm = ev.stock_name || ev.symbol || "";
        return `· ${t ? t + " " : ""}${ev.op_label}${nm ? "·" + nm : ""}：${fmtCostCny(ev.total_cost_cny, { signedPlus: true })} (${fmtTokensShort(ev.total_tokens)})`;
      })
      .join("\n");

    if (runCount > 0) {
      const thinkNote = (latest?.thoughts_tokens || 0) > 0 ? `，含思考 ${Number(latest.thoughts_tokens).toLocaleString()}` : "";
      const cacheNote = (latest?.cached_tokens || 0) > 0 ? `，缓存命中 ${Number(latest.cached_tokens).toLocaleString()}` : "";
      const latestUsdStr = latest?.total_cost_usd != null ? ` (≈ $${Number(latest.total_cost_usd).toFixed(2)})` : "";
      const totalUsdStr = total?.total_cost_usd != null ? ` (≈ $${Number(total.total_cost_usd).toFixed(2)})` : "";
      triggerEl.title =
        `最近操作：${latestOpLabel}${latestStock ? " · " + latestStock : ""} ${fmtCostCny(latest?.total_cost_cny || 0, { signedPlus: true })}${latestUsdStr}\n` +
        `本次用量：共 ${Number(latest?.total_tokens || 0).toLocaleString()} tokens（推理 ${(lg.prompt_tokens + lg.completion_tokens).toLocaleString()} / 轻量 ${(ld.prompt_tokens + ld.completion_tokens).toLocaleString()}${thinkNote}${cacheNote}）· 联网 ${ls.calls || 0} 次\n` +
        `历史累计：${fmtCostCny(total?.total_cost_cny || 0)}${totalUsdStr}（共 ${runCount} 次：推演 ${opCounts.DEBATE || 0} / 快检 ${opCounts.CHECK || 0} / 复盘 ${opCounts.REVIEW || 0}${opCounts.REVISE ? " / 修正 " + opCounts.REVISE : ""}）` +
        (recentLines ? `\n\n最近记录：\n${recentLines}` : "") +
        `\n\n点击展开分项明细`;
    } else {
      triggerEl.title = "基于 Gemini usageMetadata 与联网检索精确计量每次操作新增费用与历史累计费用";
    }
  }

  if (scopeBtn) {
    scopeBtn.textContent = scope === "total" ? "累计" : "本次";
    scopeBtn.classList.toggle("total-mode", scope === "total");
  }

  if (innerEl) {
    const gThink = g.thoughts_tokens > 0 ? `（含思考 ${g.thoughts_tokens.toLocaleString()}）` : "";
    const gCache = g.cached_tokens > 0 ? `，缓存命中 ${g.cached_tokens.toLocaleString()}` : "";
    const summaryTitle = scope === "total" ? "操作统计" : "本次合计";
    const summaryBig =
      scope === "total"
        ? `${runCount} 次`
        : fmtTokensShort(bucket?.total_tokens || 0);
    const summarySub =
      scope === "total"
        ? `推${opCounts.DEBATE || 0}·检${opCounts.CHECK || 0}·复${opCounts.REVIEW || 0}${opCounts.REVISE ? "·修" + opCounts.REVISE : ""}`
        : ((bucket?.cached_tokens || 0) > 0
            ? `缓存 ${fmtTokensShort(bucket.cached_tokens).replace(" tok", "")}`
            : (latestStock ? `${latestOpLabel}·${latestStock}` : "精确计量"));

    innerEl.innerHTML = `
      <div class="idx-vstack-card" title="${esc(reasoningLabel)}：输入 ${g.prompt_tokens.toLocaleString()}${gCache} / 输出 ${g.completion_tokens.toLocaleString()}${gThink} tokens">
        <div class="idx-top-row"><span class="idx-name">${esc(reasoningLabel)}</span></div>
        <div class="idx-price-big">${fmtCostCny(g.cost_cny)}</div>
        <div class="idx-chg-row cost-sub">${fmtTokensShort(g.total_tokens)}</div>
      </div>
      <div class="idx-vstack-card" title="${esc(cleaningLabel)}：输入 ${d.prompt_tokens.toLocaleString()} / 输出 ${d.completion_tokens.toLocaleString()} tokens">
        <div class="idx-top-row"><span class="idx-name">${esc(cleaningLabel)}</span></div>
        <div class="idx-price-big">${fmtCostCny(d.cost_cny)}</div>
        <div class="idx-chg-row cost-sub">${fmtTokensShort(d.total_tokens)}</div>
      </div>
      <div class="idx-vstack-card" title="${esc(searchLabel)} 联网触发 ${s.calls} 次">
        <div class="idx-top-row"><span class="idx-name">${esc(searchLabel)}</span></div>
        <div class="idx-price-big">${fmtCostCny(s.cost_cny)}</div>
        <div class="idx-chg-row cost-sub">${s.calls} 次检索</div>
      </div>
      <div class="idx-vstack-card" title="基于 Gemini usageMetadata 实时计算">
        <div class="idx-top-row"><span class="idx-name">${esc(summaryTitle)}</span></div>
        <div class="idx-price-big">${esc(summaryBig)}</div>
        <div class="idx-chg-row cost-sub">${esc(summarySub)}</div>
      </div>
    `;
  }
}

async function loadUsageSummary({ flashOnNew = false } = {}) {
  if (!document.getElementById("cost-trigger")) return;
  try {
    const prevId = state.lastSeenUsageEventId;
    const summary = await api("/api/usage/summary");
    state.usageSummary = summary;
    const nextId = Number(summary?.latest?.event_id || 0);
    state.lastSeenUsageEventId = nextId;
    const topBetaBtn = document.getElementById("btn-open-beta-token");
    if (topBetaBtn) {
      topBetaBtn.classList.toggle("is-cloud-active", summary?.compute_mode === "cloud" && !!summary?.cloud_account?.logged_in);
    }
    renderUsageStrip();

    if (flashOnNew && nextId > 0 && prevId !== null && nextId !== prevId) {
      const triggerEl = document.getElementById("cost-trigger");
      if (triggerEl) {
        triggerEl.classList.add("cost-delta-fresh");
        clearTimeout(_costFreshTimer);
        _costFreshTimer = setTimeout(() => {
          triggerEl.classList.remove("cost-delta-fresh");
        }, 2200);
      }
    }
  } catch (_) {
    renderUsageStrip();
  }
}

async function loadIndices() {
  try {
    const data = await api("/api/market/indices");
    const items = data.indices || [];
    const sh = items.find((x) => x.tx_code === "sh000001") || items[0];
    const others = items.filter((x) => !sh || x.tx_code !== sh.tx_code);

    if (sh) {
      const cls = colorClass(sh.change_pct);
      const arrow = sh.change_pct > 0 ? "▲ " : sh.change_pct < 0 ? "▼ " : "";
      document.getElementById("sh-price").textContent = fmtPrice(sh.price);
      const pctEl = document.getElementById("sh-pct");
      pctEl.textContent = sh.change_pct != null ? `${arrow}${fmtPct(sh.change_pct)}` : "--";
      pctEl.className = "idx-chg-row " + cls;
    }

    const inner = document.getElementById("indices-expand-inner");
    inner.innerHTML = others
      .map((idx) => {
        const cls = colorClass(idx.change_pct);
        const arrow = idx.change_pct > 0 ? "▲ " : idx.change_pct < 0 ? "▼ " : "";
        return `
          <div class="idx-vstack-card">
            <div class="idx-top-row">
              <span class="idx-name">${esc(idx.short_name || idx.name)}</span>
            </div>
            <div class="idx-price-big">${fmtPrice(idx.price)}</div>
            <div class="idx-chg-row ${cls}">${idx.change_pct != null ? `${arrow}${fmtPct(idx.change_pct)}` : "--"}</div>
          </div>
        `;
      })
      .join("");

    const dot = document.getElementById("indices-live-dot");
    const openMarkets = getOpenIndexMarkets();
    const open = openMarkets.length > 0;
    dot.classList.toggle("live", open);
    const ts = new Date().toLocaleTimeString("zh-CN", { hour12: false });
    dot.title = open ? `${openMarkets.join(" / ")}开盘中 · 每15秒自动刷新 (上次 ${ts})` : `当前全市场休市 (更新于 ${ts})`;
  } catch (_) {
    document.getElementById("sh-price").textContent = "--";
  }
}

// =====================================================================
// Left Floating Watchlist Rail
// =====================================================================

function _storeLocalStockBundle(symbol, bundle) {
  if (!symbol || !bundle) return null;
  const predictions = bundle.predictions || [];
  const allRuns = bundle.runs || [];
  const failedRuns = allRuns.filter((r) => r.status === "FAILED");
  const runningRun = allRuns.find((r) => r.status === "RUNNING") || null;
  const scoreboard = bundle.scoreboard || null;
  const entry = {
    predictions,
    failedRuns,
    runningRun,
    scoreboard,
    ts: Date.now(),
  };
  state.localStockCache[symbol] = entry;
  return entry;
}

async function loadLocalStockBundle(symbol, { forceFresh = false } = {}) {
  const cached = state.localStockCache[symbol];
  if (!forceFresh && cached) return cached;
  if (!forceFresh && state.inflightLocalBundle[symbol]) {
    return state.inflightLocalBundle[symbol];
  }
  const req = api(`/api/stocks/${symbol}/local-bundle`)
    .then((bundle) => _storeLocalStockBundle(symbol, bundle))
    .finally(() => {
      delete state.inflightLocalBundle[symbol];
    });
  state.inflightLocalBundle[symbol] = req;
  return req;
}

window.warmStockOnHover = function (symbol) {
  if (!symbol || symbol === state.selectedSymbol) return;
  if (!state.localStockCache[symbol]) {
    loadLocalStockBundle(symbol).catch(() => {});
  }
  const isIntraday = isIntradayPeriod(state.chartPeriod);
  if (isIntraday && !state.intradayCache[symbol]) {
    loadStockIntraday(symbol, false, true).catch(() => {});
  } else if (!isIntraday && !state.klineCache[`${symbol}_${state.chartPeriod}_${state.chartAdjust}`]) {
    loadStockKline(symbol, state.chartPeriod, state.chartAdjust, true).catch(() => {});
  }
};

async function loadWatchlist(keepSelection = true) {
  try {
    const data = await api("/api/watchlist?refresh_quotes=true");
    state.watchlist = data.items || [];
    for (const it of state.watchlist) {
      if (it?.symbol && it?.local_bundle) {
        _storeLocalStockBundle(it.symbol, it.local_bundle);
      }
    }
    renderMiniSummary(data.summary);
    renderWatchlistCards();

    const exists = keepSelection && state.selectedSymbol && state.watchlist.some((x) => x.symbol === state.selectedSymbol);
    if (!exists) {
      if (state.watchlist.length > 0) {
        state.selectedSymbol = state.watchlist[0].symbol;
      } else {
        state.selectedSymbol = null;
        if (isMobileViewport()) enterMobileListPane({ fromPopState: true });
        document.getElementById("stock-empty-welcome").style.display = "flex";
        document.getElementById("stock-detail-content").style.display = "none";
        const reportView = document.getElementById("prediction-report-view");
        if (reportView) reportView.style.display = "none";
        renderWatchlistCards();
        return;
      }
    }

    await selectStock(state.selectedSymbol);
    schedulePrewarmWatchlist();
  } catch (err) {
    showToast("加载自选失败：" + err.message);
  }
}

function schedulePrewarmWatchlist() {
  if (state.prewarmTimer) clearTimeout(state.prewarmTimer);
  state.prewarmTimer = setTimeout(async () => {
    const targets = state.watchlist
      .map((x) => x.symbol)
      .filter((sym) => sym && sym !== state.selectedSymbol)
      .slice(0, 8);
    if (!targets.length) return;
    const isIntraday = isIntradayPeriod(state.chartPeriod);
    const queue = [...targets];
    const worker = async () => {
      while (queue.length) {
        const sym = queue.shift();
        if (!sym || sym === state.selectedSymbol) continue;
        try {
          await Promise.all([
            !state.localStockCache[sym] ? loadLocalStockBundle(sym) : Promise.resolve(),
            isIntraday
              ? loadStockIntraday(sym, false, true)
              : loadStockKline(sym, state.chartPeriod, state.chartAdjust, true),
            loadStockOverview(sym, { silent: true }),
          ]);
          const topPredId = state.localStockCache[sym]?.predictions?.[0]?.id;
          if (topPredId > 0) prefetchPredictionDetail(topPredId);
        } catch (_) {}
      }
    };
    await Promise.all([worker(), worker()]);
  }, 600);
}

function renderMiniSummary(s) {
  const footerEl = document.getElementById("rail-footer");
  if (!state.watchlist.length) {
    footerEl.style.display = "none";
    return;
  }
  footerEl.style.display = "block";
  document.getElementById("mini-mv").textContent = `¥${fmtMoney(s.total_market_value)}`;
  const dCls = colorClass(s.total_day_pnl);
  const uCls = colorClass(s.total_unrealized_pnl);
  document.getElementById("mini-pnl").innerHTML =
    `<span class="${dCls}">${fmtMoney(s.total_day_pnl, true)}</span> / <span class="${uCls}">${fmtMoney(s.total_unrealized_pnl, true)}</span>`;
}

let _suppressStockClickUntil = 0;

function handleStockCardClick(symbol) {
  if (Date.now() < _suppressStockClickUntil) return;
  const mobile = isMobileViewport();
  const reportView = document.getElementById("prediction-report-view");
  const reportOpen = Boolean(reportView && reportView.style.display !== "none");
  if (!mobile && state.selectedSymbol === symbol && !reportOpen) {
    return;
  }
  if (mobile) {
    const cardsEl = document.getElementById("watchlist-cards");
    if (cardsEl && state.mobilePane !== "detail") {
      state.watchlistScrollTop = cardsEl.scrollTop;
    }
    selectStock(symbol);
    enterMobileDetailPane({ pushHistory: true });
    return;
  }
  selectStock(symbol);
}

function syncWatchlistSelection() {
  const container = document.getElementById("watchlist-cards");
  if (!container) return;
  const activeSym = state.selectedSymbol;
  for (const child of container.children) {
    if (child.classList && child.classList.contains("stock-card")) {
      child.classList.toggle("active", child.dataset.symbol === activeSym);
    }
  }
}

function _createWatchlistCardElement(symbol) {
  const card = document.createElement("div");
  card.className = "stock-card";
  card.dataset.symbol = symbol;
  card.innerHTML = `
    <div class="sc-left">
      <div class="sc-name"></div>
    </div>
    <div class="sc-right">
      <div class="sc-price"><span class="sc-price-val"></span><span class="sc-currency">CNY</span></div>
      <div class="pct-pill flat"></div>
    </div>
  `;
  card.addEventListener("pointerenter", () => {
    const sym = card.dataset.symbol;
    if (sym) warmStockOnHover(sym);
  });
  card.addEventListener("click", () => {
    const sym = card.dataset.symbol;
    if (sym) handleStockCardClick(sym);
  });
  return card;
}

function _patchWatchlistCardElement(card, item) {
  const isActive = state.selectedSymbol === item.symbol;
  card.classList.toggle("active", isActive);
  const shares = Number(item.position?.shares || 0);
  const tip = `${item.name} (${item.symbol})${shares > 0 ? ` · 持仓 ${shares} 股` : ""} · 长按可拖动排序`;
  if (card.title !== tip) card.title = tip;

  const nameEl = card.querySelector(".sc-name");
  const nextName = String(item.name ?? "");
  if (nameEl && nameEl.textContent !== nextName) nameEl.textContent = nextName;

  const price = item.quote?.price;
  const priceText = price != null ? "¥" + fmtPrice(price) : "--";
  const priceValEl = card.querySelector(".sc-price-val");
  if (priceValEl) {
    if (priceValEl.textContent !== priceText) priceValEl.textContent = priceText;
  } else {
    const priceEl = card.querySelector(".sc-price");
    if (priceEl) {
      priceEl.innerHTML = `<span class="sc-price-val">${esc(priceText)}</span><span class="sc-currency">CNY</span>`;
    }
  }

  const pct = item.quote?.change_pct;
  const pillCls = `pct-pill ${colorClass(pct)}`;
  const pctText = pct != null ? fmtPct(pct) : "--";
  const pillEl = card.querySelector(".pct-pill");
  if (pillEl) {
    if (pillEl.className !== pillCls) pillEl.className = pillCls;
    if (pillEl.textContent !== pctText) pillEl.textContent = pctText;
  }
}

function renderWatchlistCards() {
  const container = document.getElementById("watchlist-cards");
  if (!container) return;
  const prevScrollTop = container.scrollTop;

  const existingBySym = new Map();
  let addBtn = null;
  for (const child of Array.from(container.children)) {
    if (child.classList.contains("stock-card") && child.dataset.symbol) {
      existingBySym.set(child.dataset.symbol, child);
    } else if (child.classList.contains("add-stock-card")) {
      addBtn = child;
    }
  }

  if (!addBtn) {
    addBtn = document.createElement("button");
    addBtn.type = "button";
    addBtn.className = "add-stock-card";
    addBtn.innerHTML = "<span>＋</span><span>添加自选</span>";
    addBtn.addEventListener("click", () => {
      if (state.settings?.web_guest_readonly) {
        promptCloudLoginForPortfolio("请先登录或注册账号，添加的自选股将自动绑定您的账户");
        return;
      }
      openModal("modal-add-stock");
    });
  }

  const wantedSymbols = new Set(state.watchlist.map((it) => it.symbol));
  for (const [sym, el] of existingBySym.entries()) {
    if (!wantedSymbols.has(sym) && el.parentNode === container) {
      container.removeChild(el);
      existingBySym.delete(sym);
    }
  }

  let cursor = container.firstElementChild;
  for (const item of state.watchlist) {
    let card = existingBySym.get(item.symbol);
    if (!card) {
      card = _createWatchlistCardElement(item.symbol);
      existingBySym.set(item.symbol, card);
    }
    _patchWatchlistCardElement(card, item);
    if (card !== cursor) {
      container.insertBefore(card, cursor);
    } else {
      cursor = cursor.nextElementSibling;
    }
  }

  if (addBtn.parentNode !== container || container.lastElementChild !== addBtn) {
    container.appendChild(addBtn);
  }

  if (container.scrollTop !== prevScrollTop) {
    container.scrollTop = prevScrollTop;
  }
}

// Long-press pointer drag-to-reorder on the watchlist rail
(function initWatchlistLongPressDrag() {
  const LONG_PRESS_MS = 360;
  const MOVE_CANCEL_PX = 8;

  let pressTimer = null;
  let dragState = null;

  function clearPressTimer() {
    if (pressTimer) {
      clearTimeout(pressTimer);
      pressTimer = null;
    }
  }

  function finishDrag(commit) {
    clearPressTimer();
    if (!dragState) return;
    const st = dragState;
    dragState = null;

    window.removeEventListener("pointermove", onPointerMove);
    window.removeEventListener("pointerup", onPointerUp);
    window.removeEventListener("pointercancel", onPointerCancel);
    document.body.classList.remove("watchlist-dragging");

    let newOrder = null;
    if (st.active) {
      _suppressStockClickUntil = Date.now() + 260;
      if (commit) {
        const container = st.container;
        const ordered = [];
        for (const child of Array.from(container.children)) {
          if (child === st.placeholder) {
            ordered.push(st.symbol);
          } else if (child.classList.contains("stock-card") && child !== st.card && child.dataset.symbol) {
            ordered.push(child.dataset.symbol);
          }
        }
        const oldOrder = state.watchlist.map((x) => x.symbol);
        if (ordered.length === oldOrder.length && ordered.some((s, i) => s !== oldOrder[i])) {
          newOrder = ordered;
        }
      }
      if (st.ghost && st.ghost.parentNode) st.ghost.parentNode.removeChild(st.ghost);
      if (st.placeholder && st.placeholder.parentNode) st.placeholder.parentNode.removeChild(st.placeholder);
      st.card.style.display = "";
    }

    if (newOrder) {
      const bySym = new Map(state.watchlist.map((item) => [item.symbol, item]));
      state.watchlist = newOrder.map((sym) => bySym.get(sym)).filter(Boolean);
      renderWatchlistCards();
      api("/api/watchlist/reorder", {
        method: "PUT",
        body: JSON.stringify({ symbols: newOrder }),
      }).catch((err) => {
        showToast("保存排序失败：" + err.message);
        loadWatchlist(true);
      });
    } else if (st.active) {
      syncWatchlistSelection();
    }
  }

  function activateDrag() {
    if (!dragState || dragState.active) return;
    const st = dragState;
    const rect = st.card.getBoundingClientRect();

    const placeholder = document.createElement("div");
    placeholder.className = "stock-card-placeholder";
    placeholder.style.height = `${rect.height}px`;

    const ghost = st.card.cloneNode(true);
    ghost.removeAttribute("onclick");
    ghost.classList.add("stock-card-drag-ghost");
    ghost.style.left = `${rect.left}px`;
    ghost.style.top = `${rect.top}px`;
    ghost.style.width = `${rect.width}px`;
    ghost.style.height = `${rect.height}px`;
    document.body.appendChild(ghost);

    st.card.parentNode.insertBefore(placeholder, st.card);
    st.card.style.display = "none";
    document.body.classList.add("watchlist-dragging");

    st.active = true;
    st.startRect = rect;
    st.placeholder = placeholder;
    st.ghost = ghost;
  }

  function updatePlaceholderPosition(clientY) {
    const st = dragState;
    if (!st || !st.active) return;
    const container = st.container;

    // Gentle edge auto-scroll when dragging near top/bottom of watchlist rail
    const cRect = container.getBoundingClientRect();
    if (clientY < cRect.top + 36) {
      container.scrollTop -= 10;
    } else if (clientY > cRect.bottom - 36) {
      container.scrollTop += 10;
    }

    const siblings = Array.from(container.children).filter(
      (el) => el.classList.contains("stock-card") && el !== st.card
    );
    const addBtn = container.querySelector(".add-stock-card");

    let targetBefore = addBtn || null;
    for (const sib of siblings) {
      const r = sib.getBoundingClientRect();
      if (clientY < r.top + r.height / 2) {
        targetBefore = sib;
        break;
      }
    }
    if (targetBefore !== st.placeholder.nextSibling) {
      container.insertBefore(st.placeholder, targetBefore);
    }
  }

  function onPointerMove(e) {
    if (!dragState) return;
    const dx = e.clientX - dragState.startX;
    const dy = e.clientY - dragState.startY;
    if (!dragState.active) {
      const cancelLimit = dragState.cancelPx || MOVE_CANCEL_PX;
      if (Math.hypot(dx, dy) > cancelLimit) {
        finishDrag(false);
      }
      return;
    }
    e.preventDefault();
    const clampedDx = Math.max(-12, Math.min(12, dx));
    dragState.ghost.style.left = `${dragState.startRect.left + clampedDx}px`;
    dragState.ghost.style.top = `${dragState.startRect.top + dy}px`;
    updatePlaceholderPosition(e.clientY);
  }

  function onPointerUp() {
    finishDrag(true);
  }

  function onPointerCancel() {
    finishDrag(false);
  }

  const container = document.getElementById("watchlist-cards");
  if (!container) return;
  container.addEventListener("pointerdown", (e) => {
    if (e.button !== 0 || state.watchlist.length < 2) return;
    const card = e.target.closest(".stock-card[data-symbol]");
    if (!card || !container.contains(card)) return;
    const isTouch = e.pointerType === "touch";
    finishDrag(false);
    dragState = {
      container,
      card,
      symbol: card.dataset.symbol,
      startX: e.clientX,
      startY: e.clientY,
      cancelPx: isTouch ? 12 : MOVE_CANCEL_PX,
      active: false,
      startRect: null,
      placeholder: null,
      ghost: null,
    };
    window.addEventListener("pointermove", onPointerMove, { passive: false });
    window.addEventListener("pointerup", onPointerUp);
    window.addEventListener("pointercancel", onPointerCancel);
    pressTimer = setTimeout(activateDrag, isTouch ? 450 : LONG_PRESS_MS);
  });
})();

// =====================================================================
// Right Detail Pane: Hero + Chart + Key Stats + Position + Debate + Per-Stock Scoreboard + News
// =====================================================================

async function loadStockOverview(symbol, { forceFresh = false, silent = false } = {}) {
  const TTL_MS = 120000;
  const cached = state.overviewCache[symbol];
  const ts = state.overviewCacheTs[symbol] || 0;
  if (!forceFresh && cached && Date.now() - ts < TTL_MS) {
    return cached;
  }
  if (!forceFresh && state.inflightOverview[symbol]) {
    return state.inflightOverview[symbol];
  }
  const url = `/api/stocks/${symbol}/overview?count=260${forceFresh ? "&fresh=true" : ""}`;
  const req = api(url)
    .then((ov) => {
      if (ov) {
        state.overviewCache[symbol] = ov;
        state.overviewCacheTs[symbol] = Date.now();
      }
      return ov;
    })
    .catch((err) => {
      if (!silent) showToast("加载个股资讯失败：" + err.message);
      return cached || null;
    })
    .finally(() => {
      delete state.inflightOverview[symbol];
    });
  state.inflightOverview[symbol] = req;
  return req;
}

window.selectStock = async function (symbol) {
  if (state.selectedSymbol !== symbol) {
    state.predDeckPage = 0;
    state.predDeckPageDir = 0;
  }
  state.selectedSymbol = symbol;
  syncWatchlistSelection();

  const item = state.watchlist.find((x) => x.symbol === symbol);
  if (!item) return;

  document.getElementById("stock-empty-welcome").style.display = "none";
  document.getElementById("prediction-report-view").style.display = "none";
  document.getElementById("stock-detail-content").style.display = "block";
  state.viewingLiveDebate = null;
  state.detailScrollTop = 0;
  if (state.memoriesOpenForSymbol && state.memoriesOpenForSymbol !== symbol) {
    state.memoriesOpenForSymbol = null;
  }

  const cachedOv = state.overviewCache[symbol] || null;
  const cachedLocal = state.localStockCache[symbol] || null;
  const isIntraday = isIntradayPeriod(state.chartPeriod);
  syncChartToolbarMode(state.chartPeriod);

  // 0ms synchronous paint from in-memory caches (and immediate clear on cache miss so old stock NEVER flashes!)
  renderHeroAndPosition(item, cachedOv);
  renderStockNews(cachedOv?.news || [], cachedOv?.announcements || []);

  if (cachedLocal) {
    state.stockPredictions = cachedLocal.predictions;
    state.stockFailedRuns = cachedLocal.failedRuns;
    state.stockScoreboard = cachedLocal.scoreboard;
    state.chartPrediction = state.stockPredictions[0] || null;
    state.currentPrediction = state.chartPrediction;
    if (cachedLocal.runningRun && !state.debateRunning) {
      _attachToRunningDebateFromServer(cachedLocal.runningRun, item?.name || symbol);
    }
    renderStockPredictionsUI();
    renderStockScoreboard(cachedLocal.scoreboard);
    if (state.chartPrediction?.id > 0) {
      setTimeout(() => prefetchPredictionDetail(state.chartPrediction.id), 120);
    }
  } else {
    state.stockPredictions = [];
    state.stockFailedRuns = [];
    state.stockScoreboard = null;
    state.chartPrediction = null;
    state.currentPrediction = null;
    renderStockPredictionsUI();
    renderStockScoreboard(null);
  }

  // Synchronous 0ms chart paint on cache hit, or immediate canvas clear on cache miss (never show previous stock's curve!)
  const klineCacheKey = `${symbol}_${state.chartPeriod}_${state.chartAdjust}`;
  const cachedIntra = isIntraday ? state.intradayCache[symbol] : null;
  const cachedKl = !isIntraday ? state.klineCache[klineCacheKey] : null;
  if (isIntraday) {
    klineChart.setIntradayData({
      points1m: cachedIntra?.points_1m || cachedIntra?.points || [],
      points5m: cachedIntra?.points_5m || [],
      dates: cachedIntra?.dates || [],
      dates1m: cachedIntra?.dates_1m || [],
      preClose: cachedIntra?.pre_close ?? cachedOv?.quote?.prev_close ?? item.quote?.prev_close,
      asOf: cachedIntra?.as_of,
      period: state.chartPeriod,
      prediction: state.chartPrediction,
    });
  } else {
    const syncBars = (cachedKl && cachedKl.bars && cachedKl.bars.length) ? cachedKl.bars : (cachedOv?.bars || []);
    klineChart.setData({
      bars: syncBars,
      period: state.chartPeriod,
      adjust: state.chartAdjust,
      asOf: cachedKl?.as_of || cachedOv?.as_of,
      prediction: state.chartPrediction,
      stockName: cachedOv?.name || item.name || symbol,
    });
  }

  // Pipeline 1 (Single-roundtrip Local SQLite Bundle — skip redundant network hit if hydrated <4s ago and no active debate):
  const cacheAgeMs = cachedLocal?.ts ? Date.now() - cachedLocal.ts : Infinity;
  const needLocalFetch = !cachedLocal || cacheAgeMs > 4000 || state.debateRunning;
  const localPromise = needLocalFetch
    ? loadLocalStockBundle(symbol, { forceFresh: true })
        .then((entry) => {
          if (!entry || state.selectedSymbol !== symbol) return;
          state.stockPredictions = entry.predictions;
          state.stockFailedRuns = entry.failedRuns;
          state.stockScoreboard = entry.scoreboard;
          state.chartPrediction = entry.predictions[0] || null;
          state.currentPrediction = state.chartPrediction;
          if (entry.runningRun && !state.debateRunning) {
            _attachToRunningDebateFromServer(entry.runningRun, item?.name || symbol);
          }
          renderStockPredictionsUI();
          renderStockScoreboard(entry.scoreboard);
          klineChart.setPrediction(state.chartPrediction);
          if (entry.predictions[0]?.id > 0) {
            setTimeout(() => prefetchPredictionDetail(entry.predictions[0].id), 150);
          }
        })
        .catch((err) => {
          if (state.selectedSymbol === symbol) showToast("加载推演记录失败：" + err.message);
        })
    : Promise.resolve();

  // Pipeline 2 (Chart — only repaint when network fetch brings new data on cache miss):
  const chartPromise = (isIntraday && cachedIntra) || (!isIntraday && cachedKl)
    ? Promise.resolve()
    : (isIntraday
        ? loadStockIntraday(symbol)
        : loadStockKline(symbol, state.chartPeriod, state.chartAdjust)
      ).then((chartRes) => {
        if (state.selectedSymbol !== symbol) return;
        const ovNow = state.overviewCache[symbol];
        if (isIntraday) {
          klineChart.setIntradayData({
            points1m: chartRes?.points_1m || chartRes?.points || [],
            points5m: chartRes?.points_5m || [],
            dates: chartRes?.dates || [],
            dates1m: chartRes?.dates_1m || [],
            preClose: chartRes?.pre_close ?? ovNow?.quote?.prev_close ?? item.quote?.prev_close,
            asOf: chartRes?.as_of,
            period: state.chartPeriod,
            prediction: state.chartPrediction,
          });
        } else {
          const barsToUse = (chartRes && chartRes.bars && chartRes.bars.length) ? chartRes.bars : (ovNow?.bars || []);
          klineChart.setData({
            bars: barsToUse,
            period: state.chartPeriod,
            adjust: state.chartAdjust,
            asOf: chartRes?.as_of || ovNow?.as_of,
            prediction: state.chartPrediction,
            stockName: ovNow?.name || item.name || symbol,
          });
        }
      });

  // Pipeline 3 (Overview: 52w high/low + News + Announcements — 0ms if fresh, background refresh otherwise):
  loadStockOverview(symbol, { silent: Boolean(cachedOv) }).then((overview) => {
    if (!overview || state.selectedSymbol !== symbol) return;
    renderHeroAndPosition(item, overview);
    renderStockNews(overview.news || [], overview.announcements || []);
  });

  await Promise.all([localPromise, chartPromise]);
};

function renderHeroAndPosition(item, overview) {
  const q = overview?.quote || item.quote || {};
  const p = item.position || {};
  const name = overview?.name || item.name || item.symbol;
  const exMap = { sh: "SSE · 上交所", sz: "SZSE · 深交所", bj: "BSE · 北交所" };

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

  const quoteTimeEl = document.getElementById("stats-quote-time");
  if (quoteTimeEl) {
    quoteTimeEl.title = q.quote_time ? `行情时点 ${q.quote_time}` : "";
  }

  const amtText = q.amount_wan != null ? (q.amount_wan >= 10000 ? `${(q.amount_wan / 10000).toFixed(2)}亿` : `${q.amount_wan.toFixed(0)}万`) : "--";
  const range52w = (overview?.low_52w != null && overview?.high_52w != null)
    ? `${fmtPrice(overview.low_52w)}~${fmtPrice(overview.high_52w)}`
    : "--";
  const dayHiLo = (q.high != null && q.low != null)
    ? `${fmtPrice(q.high)} / ${fmtPrice(q.low)}`
    : "--";

  const keyStats = [
    ["今开", fmtPrice(q.open)],
    ["高/低", dayHiLo],
    ["52周", range52w],
    ["总市值", fmtYi(q.total_mv_yi)],
    ["流通市值", fmtYi(q.circ_mv_yi)],
    ["PE(TTM)", q.pe_ttm != null ? q.pe_ttm.toFixed(2) : "--"],
    ["换手", q.turnover_pct != null ? q.turnover_pct.toFixed(2) + "%" : "--"],
    ["成交额", amtText],
  ];
  document.getElementById("key-stats-grid").innerHTML = keyStats
    .map(([k, v]) => `<div class="strip-item"><span class="strip-k">${k}</span><span class="strip-v">${v}</span></div>`)
    .join("");

  const posStats = [
    ["持仓", p.shares > 0 ? `${Number(p.shares).toLocaleString()}股` : "空仓"],
    ["均价", p.shares > 0 ? `¥${fmtCost(p.avg_cost)}` : "--"],
    ["市值", p.shares > 0 ? `¥${fmtMoney(p.market_value)}` : "--"],
    ["摊薄成本", p.shares > 0 ? `¥${fmtCost(p.diluted_cost)}` : "--"],
    ["浮盈", p.shares > 0 ? `<span class="${colorClass(p.unrealized_pnl)}">${fmtMoney(p.unrealized_pnl, true)} (${fmtPct(p.unrealized_pnl_pct)})</span>` : "--"],
    ["已实现", `<span class="${colorClass(p.realized_pnl)}">${fmtMoney(p.realized_pnl, true)}</span>`],
  ];
  document.getElementById("position-stats-grid").innerHTML = posStats
    .map(([k, v]) => `<div class="strip-item"><span class="strip-k">${k}</span><span class="strip-v">${v}</span></div>`)
    .join("");
}

function renderStockScoreboard(sb) {
  const st = sb?.stats || { total_reviews: 0 };
  const hasRev = st.total_reviews > 0;
  const hasFullWk = Number(st.full_week_reviews || 0) > 0;
  const v1DirRate = hasFullWk
    ? (st.full_week_v1_dir_hit_rate_pct ?? st.v1_direction_hit_rate_pct ?? st.direction_hit_rate_pct)
    : (st.v1_direction_hit_rate_pct ?? st.direction_hit_rate_pct);
  const v1RngRate = hasFullWk
    ? (st.full_week_v1_range_hit_rate_pct ?? st.v1_range_hit_rate_pct ?? st.range_hit_rate_pct)
    : (st.v1_range_hit_rate_pct ?? st.range_hit_rate_pct);
  const wkCountVal =
    hasRev && Number(st.short_window_reviews || 0) > 0
      ? `${st.total_reviews} 周 (完整周 ${st.full_week_reviews || 0} / 短窗 ${st.short_window_reviews || 0})`
      : `${st.total_reviews} 周`;
  const alphaVal =
    hasRev && st.avg_alpha_pct != null
      ? `<span class="${Number(st.avg_alpha_pct) > 0 ? "up" : Number(st.avg_alpha_pct) < 0 ? "down" : ""}">${fmtPct(st.avg_alpha_pct)}</span>`
      : "--";
  const brierVal =
    hasRev && st.avg_brier_score != null
      ? `${Number(st.avg_brier_score).toFixed(3)}`
      : null;
  let calibSkillRow = null;
  if (hasRev && st.pooled_bss != null) {
    const bssPct = Number(st.pooled_bss) * 100;
    const bssCls = bssPct > 0 ? "up" : bssPct < 0 ? "down" : "";
    calibSkillRow = ["累计同尺技能分 BSS", `<span class="${bssCls}">${bssPct >= 0 ? "+" : ""}${bssPct.toFixed(1)}%</span>`];
  } else if (hasRev && st.avg_delta_brier != null) {
    const dbv = Number(st.avg_delta_brier);
    const dbCls = dbv > 0 ? "up" : dbv < 0 ? "down" : "";
    calibSkillRow = [
      "同尺净增益 ΔBrier",
      `<span class="${dbCls}">${dbv >= 0 ? "+" : ""}${dbv.toFixed(3)}</span> · ${esc(st.credibility_label || "样本积累中")}`,
    ];
  }
  const sc = st.stress_confusion && typeof st.stress_confusion === "object" ? st.stress_confusion : {};
  const sTrueKills = Number(sc.true_kills ?? st.stress_true_kills ?? 0);
  const sFalseKills = Number(sc.false_kills ?? st.stress_false_alarms ?? 0);
  const sMissed = Number(sc.missed_blindspots ?? st.stress_missed_risks ?? 0);
  const sSurvivals = Number(sc.true_survivals ?? st.stress_true_survivals ?? 0);
  const stressTotal = sTrueKills + sFalseKills + sMissed + sSurvivals;
  const tailRow =
    hasRev && stressTotal > 0
      ? [
          "压测排雷 / 误杀 / 漏检",
          `排雷 ${sTrueKills} · 误杀 ${sFalseKills} · 漏检 ${sMissed}`,
        ]
      : [
          "立论 / 压测 / 终裁均分",
          hasRev ? `${st.avg_bull_score} / ${st.avg_bear_score} / ${st.avg_judge_score}` : "--",
        ];
  const rows = [
    ["已复盘周次", wkCountVal],
    [hasFullWk ? "完整周初判胜率 (v1)" : "初判方向胜率 (v1)", hasRev && v1DirRate != null ? `${v1DirRate}%` : "--"],
    [hasFullWk ? "完整周区间命中 (v1)" : "初判区间命中 (v1)", hasRev && v1RngRate != null ? `${v1RngRate}%` : "--"],
    ["平均超额 Alpha", alphaVal],
    ...(brierVal !== null ? [["平均 Brier 校准分", brierVal]] : []),
    ...(calibSkillRow ? [calibSkillRow] : []),
    tailRow,
  ];
  document.getElementById("stock-scoreboard-grid").innerHTML = rows
    .map(([k, v]) => `<div class="ks-row"><span class="ks-label">${k}</span><span class="ks-val">${v}</span></div>`)
    .join("");

  const mems = sb?.memories || [];
  const memArea = document.getElementById("stock-memories-area");
  if (!mems.length) {
    memArea.innerHTML = "";
    memArea.style.display = "none";
    return;
  }
  const isOpen = Boolean(state.selectedSymbol && state.memoriesOpenForSymbol === state.selectedSymbol);
  const rowsHtml = mems
    .map((m) => {
      const isEmpMiss = String(m.memory_kind || "").toUpperCase() === "EMPIRICAL_MISS";
      const isObs = String(m.confidence_tier || "").toUpperCase() === "OBSERVATION";
      const valCnt = Number(m.validated_count || 0);
      const contraCnt = Number(m.contradicted_count || 0);
      const regime = String(m.regime_tag || "").trim();
      const origWk = String(m.origin_week || "").trim();
      const note = String(m.status_note || "").trim();
      const exp = String(m.expires_at || "").slice(0, 10);

      const regimeBadge =
        isEmpMiss && origWk
          ? `<span class="tag-pill tag-neutral">${esc(origWk)}</span>`
          : regime && regime !== "通用"
          ? `<span class="tag-pill tag-neutral">${esc(regime)}</span>`
          : "";
      let lifeBadge = "";
      if (!m.active && contraCnt > 0) {
        lifeBadge = `<span class="tag-pill tag-neutral" title="${esc(note || "复盘实盘证伪，已自动淘汰停用")}">已证伪淘汰</span>`;
      } else if (!m.active && /半衰期|60日|90日|期满|归档/.test(note)) {
        lifeBadge = `<span class="tag-pill tag-neutral" title="${esc(note)}">已归档</span>`;
      } else if (isObs && !m.active) {
        lifeBadge = `<span class="tag-pill tag-neutral" title="${esc(note || "单周样本观察，默认不自动注入")}">待观察</span>`;
      } else if (valCnt > 0) {
        lifeBadge = `<span class="tag-pill tag-neutral" title="${esc(note || `经后续复盘实盘再验证 ${valCnt} 次`)}">已验证${valCnt}次</span>`;
      }
      const rowTip = [note, m.active && exp ? `有效期至 ${exp}` : ""].filter(Boolean).join(" · ");
      const kindBadgeTxt = isEmpMiss ? "错题实证卡 [H]" : m.symbol ? "本股核查" : "全局核查";

      return `
      <div class="memory-row ${m.active ? "" : "inactive"}" ${rowTip ? `title="${esc(rowTip)}"` : ""}>
        <div>
          <span class="tag-pill tag-neutral">${kindBadgeTxt}</span>
          <span class="tag-pill tag-neutral">${esc(m.category)}</span>
          ${regimeBadge}
          ${lifeBadge}
          <span style="margin-left:6px; font-size:13px;">${renderInlineMarkdown(m.lesson)}</span>
        </div>
        <div style="display:flex; gap:6px; flex-shrink:0;">
          <button class="pill-btn ghost sm" onclick="toggleMemory(${m.id}, ${!m.active})">${m.active ? "停用" : "启用"}</button>
          <button class="pill-btn ghost sm" onclick="deleteMemory(${m.id})">删</button>
        </div>
      </div>`;
    })
    .join("");

  memArea.style.display = "block";
  memArea.innerHTML = `
    <details class="stock-memories-fold" id="stock-memories-fold" ${isOpen ? "open" : ""}>
      <summary class="stock-memories-summary" aria-label="展开查看记忆">
        <svg class="stock-memories-chevron" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><polyline points="6 9 12 15 18 9"/></svg>
      </summary>
      <div class="stock-memories-list">${rowsHtml}</div>
    </details>
  `;
  const foldEl = document.getElementById("stock-memories-fold");
  if (foldEl) {
    foldEl.addEventListener("toggle", () => {
      state.memoriesOpenForSymbol = foldEl.open ? state.selectedSymbol : null;
    });
  }
}

window.toggleMemory = async function (id, active) {
  await api(`/api/memories/${id}`, { method: "PATCH", body: JSON.stringify({ active }) });
  if (state.selectedSymbol) {
    const sb = await api(`/api/reviews/scoreboard?symbol=${state.selectedSymbol}`);
    state.stockScoreboard = sb;
    if (state.localStockCache[state.selectedSymbol]) {
      state.localStockCache[state.selectedSymbol].scoreboard = sb;
      state.localStockCache[state.selectedSymbol].ts = Date.now();
    }
    renderStockScoreboard(sb);
  }
};

window.deleteMemory = async function (id) {
  const ok = await showConfirmDialog({
    title: "删除经验记忆",
    message: "确定删除该条复盘经验记忆吗？删除后将不再注入后续推演。",
    confirmText: "确认删除",
    danger: true,
  });
  if (!ok) return;
  await api(`/api/memories/${id}`, { method: "DELETE" });
  if (state.selectedSymbol) {
    const sb = await api(`/api/reviews/scoreboard?symbol=${state.selectedSymbol}`);
    state.stockScoreboard = sb;
    if (state.localStockCache[state.selectedSymbol]) {
      state.localStockCache[state.selectedSymbol].scoreboard = sb;
      state.localStockCache[state.selectedSymbol].ts = Date.now();
    }
    renderStockScoreboard(sb);
  }
};

const PERIOD_META = {
  day: { label: "日线", count: 1200, defaultWindow: 120 },
  week: { label: "周线", count: 500, defaultWindow: 100 },
  month: { label: "月线", count: 240, defaultWindow: 80 },
};

const ADJUST_META = {
  qfq: { label: "前复权" },
  hfq: { label: "后复权" },
  none: { label: "不复权" },
};

const MA_SERIES_SPEC = [
  { key: "ma5", period: 5, color: "#a1a1aa" },
  { key: "ma10", period: 10, color: "#e5a93c" },
  { key: "ma20", period: 20, color: "#b07df0" },
  { key: "ma60", period: 60, color: "#4c8bf5" },
];

function fmtSharesVol(handsVal) {
  const shares = Number(handsVal || 0) * 100;
  if (!Number.isFinite(shares) || shares <= 0) return "--";
  if (shares >= 1e8) return (shares / 1e8).toFixed(2) + "亿股";
  if (shares >= 1e4) return (shares / 1e4).toFixed(0) + "万股";
  return Math.round(shares) + "股";
}

function fmtVolAxisTick(shares) {
  if (shares <= 0) return "0";
  if (shares >= 1e8) return (shares / 1e8).toFixed(2) + "亿";
  if (shares >= 1e4) return (shares / 1e4).toFixed(0) + "万";
  return Math.round(shares).toString();
}

function computeSmaSeries(bars, period) {
  const out = new Array(bars.length).fill(null);
  let sum = 0;
  for (let i = 0; i < bars.length; i++) {
    sum += Number(bars[i].close);
    if (i >= period) sum -= Number(bars[i - period].close);
    if (i >= period - 1) out[i] = sum / period;
  }
  return out;
}

function formatAsOfTime(isoStr) {
  if (!isoStr) {
    const d = new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")} ${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
  }
  return String(isoStr).replace("T", " ").slice(0, 16);
}

function fmtYuanAmount(yuanVal) {
  const v = Number(yuanVal || 0);
  if (!Number.isFinite(v) || v <= 0) return "--";
  if (v >= 1e8) return (v / 1e8).toFixed(2) + "亿";
  if (v >= 1e4) return (v / 1e4).toFixed(0) + "万";
  return Math.round(v) + "元";
}

function syncChartToolbarMode(period) {
  const isIntraday = isIntradayPeriod(period);
  const adjEl = document.getElementById("kline-adjust-tabs");
  const maEl = document.getElementById("kline-ma-legend");
  const intraEl = document.getElementById("kline-intraday-legend");
  if (adjEl) adjEl.style.display = isIntraday ? "none" : "inline-flex";
  if (maEl) maEl.style.display = isIntraday ? "none" : "flex";
  if (intraEl) intraEl.style.display = isIntraday ? "flex" : "none";
}

async function loadStockIntraday(symbol, forceFresh = false, silent = false) {
  if (!forceFresh && state.intradayCache[symbol]) return state.intradayCache[symbol];
  if (!forceFresh && state.inflightIntraday[symbol]) {
    const showSpin = !silent && state.selectedSymbol === symbol;
    const loadingEl = document.getElementById("kline-loading");
    if (showSpin && loadingEl) loadingEl.style.display = "flex";
    return state.inflightIntraday[symbol].finally(() => {
      if (showSpin && loadingEl && state.selectedSymbol === symbol) loadingEl.style.display = "none";
    });
  }
  const showSpinner = !forceFresh && !silent && state.selectedSymbol === symbol;
  const loadingEl = document.getElementById("kline-loading");
  if (showSpinner && loadingEl) loadingEl.style.display = "flex";
  const req = api(`/api/stocks/${symbol}/intraday?days=30${forceFresh ? "&fresh=true" : ""}`)
    .then((res) => {
      if (res && ((res.points_5m && res.points_5m.length) || (res.points_1m && res.points_1m.length) || (res.points && res.points.length))) {
        state.intradayCache[symbol] = res;
      }
      return res;
    })
    .catch((err) => {
      if (!forceFresh && !silent && state.selectedSymbol === symbol) showToast("加载分时走势失败：" + err.message);
      return null;
    })
    .finally(() => {
      delete state.inflightIntraday[symbol];
      if (showSpinner && loadingEl && state.selectedSymbol === symbol) loadingEl.style.display = "none";
    });
  state.inflightIntraday[symbol] = req;
  return req;
}

async function loadStockKline(symbol, period = "day", adjust = "qfq", silent = false) {
  const cacheKey = `${symbol}_${period}_${adjust}`;
  if (state.klineCache[cacheKey]) return state.klineCache[cacheKey];
  if (state.inflightKline[cacheKey]) {
    const showSpin = !silent && state.selectedSymbol === symbol;
    const loadingEl = document.getElementById("kline-loading");
    if (showSpin && loadingEl) loadingEl.style.display = "flex";
    return state.inflightKline[cacheKey].finally(() => {
      if (showSpin && loadingEl && state.selectedSymbol === symbol) loadingEl.style.display = "none";
    });
  }
  const showSpinner = !silent && state.selectedSymbol === symbol;
  const loadingEl = document.getElementById("kline-loading");
  if (showSpinner && loadingEl) loadingEl.style.display = "flex";
  const count = (PERIOD_META[period] || PERIOD_META.day).count;
  const req = api(`/api/stocks/${symbol}/kline?period=${period}&adjust=${adjust}&count=${count}`)
    .then((res) => {
      if (res && res.bars && res.bars.length) {
        state.klineCache[cacheKey] = res;
      }
      return res;
    })
    .catch((err) => {
      if (!silent && state.selectedSymbol === symbol) showToast("加载 K 线失败：" + err.message);
      return null;
    })
    .finally(() => {
      delete state.inflightKline[cacheKey];
      if (showSpinner && loadingEl && state.selectedSymbol === symbol) loadingEl.style.display = "none";
    });
  state.inflightKline[cacheKey] = req;
  return req;
}

const klineChart = (() => {
  const ctxState = {
    mode: "kline", // "kline" | "intraday"
    bars: [],
    intraday1m: [],
    intradayDates: [],
    intradayDates1m: [],
    intradayBackboneRes: "1m", // "5m" when 20-day hybrid backbone is active
    intradayPreClose: null,
    ma: { ma5: [], ma10: [], ma20: [], ma60: [] },
    maVisible: { ma5: true, ma10: true, ma20: true, ma60: true },
    period: "day",
    adjust: "qfq",
    asOf: "",
    stockName: "",
    prediction: null,
    startIdx: 0,
    endIdx: 0,
    hoverIdx: null,
    hoverY: null,
    layout: null,
    panDrag: null,
    sliderDrag: null,
    bound: false,
  };

  function getMainCanvas() {
    return document.getElementById("kline-main-canvas");
  }
  function getSliderCanvas() {
    return document.getElementById("kline-slider-canvas");
  }

  function getMinWindowSize() {
    const n = ctxState.bars.length;
    if (ctxState.mode === "intraday") {
      return Math.min(ctxState.intradayBackboneRes === "5m" ? 6 : 30, n);
    }
    return Math.min(20, n);
  }

  function defaultWindowRange() {
    const n = ctxState.bars.length;
    if (n <= 0) return [0, 0];
    if (ctxState.mode === "intraday") {
      // `分时1` ("intraday") defaults to latest 1 trading day; `分时5` ("intraday_5d") defaults to latest 5 trading days
      const defaultDays = intradayDefaultDaysOf(ctxState.period);
      const dates = ctxState.intradayDates.length
        ? ctxState.intradayDates
        : Array.from(new Set(ctxState.bars.map((b) => b.date)));
      const targetStartDate = dates[Math.max(0, dates.length - defaultDays)];
      let start = 0;
      for (let i = 0; i < n; i++) {
        if (ctxState.bars[i].date >= targetStartDate) {
          start = i;
          break;
        }
      }
      return [start, n - 1];
    }
    const win = (PERIOD_META[ctxState.period] || PERIOD_META.day).defaultWindow;
    const end = n - 1;
    const start = Math.max(0, n - win);
    return [start, end];
  }

  function clampWindow(s, e) {
    const n = ctxState.bars.length;
    if (n <= 1) return [0, Math.max(0, n - 1)];
    const minWin = getMinWindowSize();
    let start = Math.round(s);
    let end = Math.round(e);
    if (end - start + 1 < minWin) {
      const mid = Math.round((start + end) / 2);
      start = mid - Math.floor(minWin / 2);
      end = start + minWin - 1;
    }
    if (start < 0) {
      end = Math.min(n - 1, end - start);
      start = 0;
    }
    if (end > n - 1) {
      start = Math.max(0, start - (end - (n - 1)));
      end = n - 1;
    }
    return [start, end];
  }

  /**
   * Hybrid Resolution Selector (Option B):
   * - If the selected slider window lies entirely within the recent 5 days covered by `intraday1m`,
   *   automatically map onto the 1-minute high-precision series.
   * - Once dragged earlier than the 5-day 1-minute window, seamlessly render the 20-day 5-minute series.
   */
  function getActiveIntradayView() {
    const backbone = ctxState.bars;
    const s = ctxState.startIdx;
    const e = ctxState.endIdx;
    if (!backbone.length) return { series: [], s: 0, e: -1, res: "1m" };

    if (
      ctxState.intradayBackboneRes === "5m" &&
      ctxState.intraday1m.length >= 2 &&
      ctxState.intradayDates1m.length > 0
    ) {
      const min1mDate = ctxState.intradayDates1m[0];
      const max1mDate = ctxState.intradayDates1m[ctxState.intradayDates1m.length - 1];
      const startBar = backbone[s];
      const endBar = backbone[e];

      if (startBar && endBar && startBar.date >= min1mDate && endBar.date <= max1mDate) {
        const isDayStart = s === 0 || backbone[s - 1].date !== startBar.date;
        const isDayEnd = e === backbone.length - 1 || backbone[e + 1].date !== endBar.date;
        const startKey = isDayStart ? `${startBar.date} 09:30` : startBar.datetime;
        const endKey = isDayEnd ? `${endBar.date} 15:05` : endBar.datetime;

        const pts1m = ctxState.intraday1m;
        let s1 = 0;
        while (s1 < pts1m.length - 1 && pts1m[s1].datetime < startKey) s1++;
        let e1 = pts1m.length - 1;
        while (e1 > s1 && pts1m[e1].datetime > endKey) e1--;

        if (e1 - s1 >= 2) {
          return { series: pts1m, s: s1, e: e1, res: "1m" };
        }
      }
      return { series: backbone, s, e, res: "5m" };
    }
    return { series: backbone, s, e, res: ctxState.intradayBackboneRes };
  }

  function updateIntradaySpanBadge(view) {
    if (ctxState.mode !== "intraday" || !view || !view.series.length) return;
    const { series, s, e, res } = view;
    const visDates = [];
    for (let i = s; i <= e; i++) {
      const d = series[i].date;
      if (!visDates.length || visDates[visDates.length - 1] !== d) visDates.push(d);
    }
    const firstBar = series[s];
    const refPrev = firstBar?.prev_close ?? ctxState.intradayPreClose;
    const preEl = document.getElementById("intraday-preclose-label");
    if (preEl) preEl.textContent = refPrev != null ? `昨收 ${fmtPrice(refPrev)}` : "昨收 --";

    const badgeEl = document.getElementById("intraday-span-badge");
    if (badgeEl) {
      const cnt = visDates.length;
      const totalDays = ctxState.intradayDates.length || cnt;
      const d0 = visDates[0]?.slice(5) || "";
      const d1 = visDates[visDates.length - 1]?.slice(5) || "";
      const rangeStr = cnt === 1 ? d0 : `${d0} ~ ${d1}`;
      const resLabel = res === "1m" ? "1分钟" : "5分钟";
      const hint = cnt < totalDays ? ` · 拖滑条可看至${totalDays}日` : "";
      badgeEl.textContent = `${cnt}日分时 · ${resLabel} (${rangeStr})${hint}`;
    }
  }

  function updateReadout(idx) {
    const barEl = document.getElementById("kline-ohlcv-bar");
    if (!barEl) return;

    if (ctxState.mode === "intraday") {
      const view = getActiveIntradayView();
      if (!view.series.length) {
        barEl.innerHTML = `<span class="ohlcv-date">--</span><span class="ohlcv-item">暂无分时数据</span>`;
        return;
      }
      updateIntradaySpanBadge(view);
      const i = Math.max(view.s, Math.min(view.e, idx ?? view.e));
      const b = view.series[i];
      const baseClose = Number(b.prev_close || ctxState.intradayPreClose || b.price);
      const pct = baseClose > 0 ? ((Number(b.price) - baseClose) / baseClose) * 100 : 0;
      const cls = colorClass(pct);
      barEl.innerHTML = `
        <span class="ohlcv-date">${esc(b.datetime || b.date)}</span>
        <span class="ohlcv-item">现价 <strong class="ohlcv-close ${cls}">${fmtPrice(b.price)}</strong></span>
        <span class="ohlcv-pct ${cls}">${fmtPct(pct)}</span>
        <span class="ohlcv-item">均价 <strong>${fmtPrice(b.avg_price)}</strong></span>
        <span class="ohlcv-item">量 <strong>${fmtSharesVol(b.volume)}</strong></span>
        <span class="ohlcv-item">额 <strong>${fmtYuanAmount(b.amount)}</strong></span>
      `;
      return;
    }

    const n = ctxState.bars.length;
    if (!n) {
      barEl.innerHTML = `<span class="ohlcv-date">--</span><span class="ohlcv-item">暂无走势数据</span>`;
      MA_SERIES_SPEC.forEach((m) => {
        const el = document.getElementById(`ma-val-${m.key}`);
        if (el) el.textContent = "--";
      });
      return;
    }
    const i = Math.max(0, Math.min(n - 1, idx ?? (n - 1)));
    const b = ctxState.bars[i];

    const prevClose = i > 0 ? Number(ctxState.bars[i - 1].close) : Number(b.open);
    const pct = b.change_pct != null ? Number(b.change_pct) : (prevClose > 0 ? ((Number(b.close) - prevClose) / prevClose) * 100 : 0);
    const cls = colorClass(pct);
    const turnoverStr = b.turnover_pct != null ? `${Number(b.turnover_pct).toFixed(2)}%` : "--";

    barEl.innerHTML = `
      <span class="ohlcv-date">${esc(b.date)}</span>
      <span class="ohlcv-item">收盘 <strong class="ohlcv-close ${cls}">${fmtPrice(b.close)}</strong></span>
      <span class="ohlcv-pct ${cls}">${fmtPct(pct)}</span>
      <span class="ohlcv-item">开 <strong>${fmtPrice(b.open)}</strong></span>
      <span class="ohlcv-item">高 <strong>${fmtPrice(b.high)}</strong></span>
      <span class="ohlcv-item">低 <strong>${fmtPrice(b.low)}</strong></span>
      <span class="ohlcv-item">量 <strong>${fmtSharesVol(b.volume)}</strong></span>
      <span class="ohlcv-item">换手 <strong>${turnoverStr}</strong></span>
    `;

    MA_SERIES_SPEC.forEach((m) => {
      const el = document.getElementById(`ma-val-${m.key}`);
      if (!el) return;
      const val = ctxState.ma[m.key]?.[i];
      el.textContent = val != null ? Number(val).toFixed(2) : "--";
    });
  }

  function setupDprCanvas(canvas) {
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const rect = canvas.getBoundingClientRect();
    const w = Math.max(200, Math.floor(rect.width));
    const h = Math.max(24, Math.floor(rect.height));
    if (canvas.width !== Math.floor(w * dpr) || canvas.height !== Math.floor(h * dpr)) {
      canvas.width = Math.floor(w * dpr);
      canvas.height = Math.floor(h * dpr);
    }
    const ctx = canvas.getContext("2d");
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    return { ctx, w, h };
  }

  function niceStep(range, targetTicks) {
    if (range <= 0 || !Number.isFinite(range)) return 1;
    const rough = range / targetTicks;
    const pow10 = Math.pow(10, Math.floor(Math.log10(rough)));
    const norm = rough / pow10;
    let step = 1;
    if (norm <= 1.2) step = 1;
    else if (norm <= 2.2) step = 2;
    else if (norm <= 5.5) step = 5;
    else step = 10;
    return step * pow10;
  }

  function drawMainIntraday(ctx, w, h) {
    const view = getActiveIntradayView();
    const bars = view.series;
    const s = view.s;
    const e = view.e;
    if (!bars.length || e - s < 1) {
      ctxState.layout = null;
      return;
    }
    const visibleCount = e - s + 1;

    const padL = 54;
    const padR = 46;
    const padT = 10;
    const padB = 22;
    const gapPV = 14;
    const plotW = Math.max(60, w - padL - padR);
    const usableH = h - padT - padB - gapPV;
    const priceH = Math.round(usableH * 0.74);
    const volH = usableH - priceH;
    const priceTop = padT;
    const priceBot = priceTop + priceH;
    const volTop = priceBot + gapPV;
    const volBot = volTop + volH;

    const refPrevClose = Number(bars[s]?.prev_close || ctxState.intradayPreClose || bars[s]?.price || 1);
    let minP = refPrevClose;
    let maxP = refPrevClose;
    let maxVolShares = 0;

    // Track day spans inside visible window
    const daySpans = [];
    for (let i = s; i <= e; i++) {
      const b = bars[i];
      if (b.price < minP) minP = b.price;
      if (b.price > maxP) maxP = b.price;
      if (b.avg_price != null) {
        if (b.avg_price < minP) minP = b.avg_price;
        if (b.avg_price > maxP) maxP = b.avg_price;
      }
      const sh = Number(b.volume || 0) * 100;
      if (sh > maxVolShares) maxVolShares = sh;

      if (!daySpans.length || daySpans[daySpans.length - 1].date !== b.date) {
        daySpans.push({ date: b.date, start: i, end: i });
      } else {
        daySpans[daySpans.length - 1].end = i;
      }
    }

    const sup = Number(ctxState.prediction?.support_price || 0);
    const res = Number(ctxState.prediction?.resistance_price || 0);
    if (sup > 0 && sup >= refPrevClose * 0.72 && sup <= refPrevClose * 1.28) {
      minP = Math.min(minP, sup);
      maxP = Math.max(maxP, sup);
    }
    if (res > 0 && res >= refPrevClose * 0.72 && res <= refPrevClose * 1.28) {
      minP = Math.min(minP, res);
      maxP = Math.max(maxP, res);
    }

    // Symmetric padding around prevClose when single-day view, otherwise tight bounds
    let finalMinP, finalMaxP;
    if (daySpans.length === 1) {
      const halfSpan = Math.max(Math.abs(maxP - refPrevClose), Math.abs(refPrevClose - minP), refPrevClose * 0.008) * 1.12;
      finalMinP = Math.max(0, refPrevClose - halfSpan);
      finalMaxP = refPrevClose + halfSpan;
    } else {
      const rawSpan = maxP - minP || Math.max(refPrevClose * 0.02, 0.2);
      finalMinP = Math.max(0, minP - rawSpan * 0.08);
      finalMaxP = maxP + rawSpan * 0.08;
    }

    const vStep = niceStep(Math.max(maxVolShares, 100), 3);
    const finalMaxV = Math.max(vStep, Math.ceil(maxVolShares / vStep) * vStep);

    const slotW = plotW / Math.max(1, visibleCount);
    const xCenterOf = (absIdx) => padL + (absIdx - s + 0.5) * slotW;
    const yPriceOf = (p) => priceTop + ((finalMaxP - p) / (finalMaxP - finalMinP)) * priceH;
    const yVolOf = (sh) => volBot - (sh / finalMaxV) * volH;

    ctxState.layout = {
      w, h, padL, padR, plotW, priceTop, priceBot, priceH, volTop, volBot, volH,
      finalMinP, finalMaxP, finalMaxV, slotW, s, e,
    };

    // Horizontal price grid + left price labels + right % labels
    const yTicks = 4;
    ctx.font = "11px -apple-system, BlinkMacSystemFont, sans-serif";
    ctx.textBaseline = "middle";
    for (let t = 0; t <= yTicks; t++) {
      const p = finalMinP + ((finalMaxP - finalMinP) * t) / yTicks;
      const y = Math.round(yPriceOf(p)) + 0.5;
      ctx.strokeStyle = "rgba(255, 255, 255, 0.05)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(padL, y);
      ctx.lineTo(w - padR, y);
      ctx.stroke();

      const pct = refPrevClose > 0 ? ((p - refPrevClose) / refPrevClose) * 100 : 0;
      const tickColor = Math.abs(pct) < 0.01 ? "#8e8e93" : (pct > 0 ? "#e25352" : "#2eb86b");

      ctx.textAlign = "right";
      ctx.fillStyle = tickColor;
      ctx.fillText(p.toFixed(2), padL - 7, y);

      ctx.textAlign = "left";
      ctx.fillText(`${pct > 0 ? "+" : ""}${pct.toFixed(2)}%`, w - padR + 5, y);
    }

    // Baseline prevClose dashed line
    if (refPrevClose >= finalMinP && refPrevClose <= finalMaxP) {
      const yRef = Math.round(yPriceOf(refPrevClose)) + 0.5;
      ctx.save();
      ctx.setLineDash([4, 4]);
      ctx.strokeStyle = "rgba(255, 255, 255, 0.28)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(padL, yRef);
      ctx.lineTo(w - padR, yRef);
      ctx.stroke();
      ctx.restore();
    }

    // Vertical day dividers & X-axis labels (auto-skip labels when 10~20 days are shown)
    ctx.textAlign = "center";
    ctx.textBaseline = "top";
    if (daySpans.length > 1) {
      const labelStep = Math.max(1, Math.ceil(daySpans.length / Math.max(4, Math.floor(plotW / 66))));
      for (let d = 0; d < daySpans.length; d++) {
        const sp = daySpans[d];
        if (d > 0) {
          const xDiv = Math.round(xCenterOf(sp.start) - slotW * 0.5) + 0.5;
          ctx.save();
          ctx.setLineDash([3, 3]);
          ctx.strokeStyle = daySpans.length > 10 ? "rgba(255, 255, 255, 0.08)" : "rgba(255, 255, 255, 0.14)";
          ctx.lineWidth = 1;
          ctx.beginPath();
          ctx.moveTo(xDiv, priceTop);
          ctx.lineTo(xDiv, volBot);
          ctx.stroke();
          ctx.restore();
        }
        if (d % labelStep === 0 || d === daySpans.length - 1) {
          const midX = xCenterOf((sp.start + sp.end) / 2);
          ctx.fillStyle = "#8e8e93";
          ctx.fillText(sp.date.slice(5), midX, volBot + 6);
        }
      }
    } else {
      const maxTicks = Math.max(4, Math.floor(plotW / 110));
      const tickStep = Math.max(1, Math.floor((visibleCount - 1) / maxTicks));
      for (let offset = 0; offset < visibleCount; offset += tickStep) {
        const absIdx = s + offset;
        const x = Math.round(xCenterOf(absIdx)) + 0.5;
        ctx.strokeStyle = "rgba(255, 255, 255, 0.035)";
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(x, priceTop);
        ctx.lineTo(x, volBot);
        ctx.stroke();
        ctx.fillStyle = "#8e8e93";
        ctx.fillText(bars[absIdx].time || bars[absIdx].date.slice(5), x, volBot + 6);
      }
    }

    // Volume grid & left ticks
    ctx.textAlign = "right";
    ctx.textBaseline = "middle";
    for (let v = 0; v <= finalMaxV + vStep * 0.001; v += vStep) {
      const y = Math.round(yVolOf(v)) + 0.5;
      if (y < volTop - 2 || y > volBot + 2) continue;
      ctx.strokeStyle = v === 0 ? "rgba(255, 255, 255, 0.12)" : "rgba(255, 255, 255, 0.045)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(padL, y);
      ctx.lineTo(w - padR, y);
      ctx.stroke();
      ctx.fillStyle = "#8e8e93";
      ctx.fillText(fmtVolAxisTick(v), padL - 7, y);
    }

    // Bottom separator of price area
    ctx.strokeStyle = "rgba(255, 255, 255, 0.1)";
    ctx.beginPath();
    ctx.moveTo(padL, priceBot + 0.5);
    ctx.lineTo(w - padR, priceBot + 0.5);
    ctx.stroke();

    // Volume bars
    const barW = Math.max(1, Math.min(6, slotW * 0.72));
    for (let i = s; i <= e; i++) {
      const b = bars[i];
      const prevP = i > 0 ? bars[i - 1].price : (b.prev_close || b.price);
      const isUp = b.price >= prevP;
      const sh = Number(b.volume || 0) * 100;
      const yV = yVolOf(sh);
      const barH = Math.max(1, volBot - yV);
      ctx.fillStyle = isUp ? "rgba(226, 83, 82, 0.62)" : "rgba(46, 184, 107, 0.62)";
      ctx.fillRect(xCenterOf(i) - barW / 2, yV, barW, barH);
    }

    // Intraday price area gradient fill + crisp line
    ctx.save();
    ctx.beginPath();
    ctx.rect(padL, priceTop, plotW, priceH);
    ctx.clip();

    const grad = ctx.createLinearGradient(0, priceTop, 0, priceBot);
    grad.addColorStop(0, "rgba(96, 165, 250, 0.22)");
    grad.addColorStop(1, "rgba(96, 165, 250, 0.0)");

    ctx.beginPath();
    ctx.moveTo(xCenterOf(s), priceBot);
    for (let i = s; i <= e; i++) {
      ctx.lineTo(xCenterOf(i), yPriceOf(bars[i].price));
    }
    ctx.lineTo(xCenterOf(e), priceBot);
    ctx.closePath();
    ctx.fillStyle = grad;
    ctx.fill();

    // Intraday price line
    ctx.beginPath();
    for (let i = s; i <= e; i++) {
      const x = xCenterOf(i);
      const y = yPriceOf(bars[i].price);
      if (i === s) ctx.moveTo(x, y);
      else ctx.lineTo(x, y);
    }
    ctx.strokeStyle = "#60a5fa";
    ctx.lineWidth = 1.6;
    ctx.lineJoin = "round";
    ctx.stroke();

    // Intraday VWAP average line (breaks cleanly between trading days)
    ctx.beginPath();
    let prevDate = null;
    for (let i = s; i <= e; i++) {
      const b = bars[i];
      if (b.avg_price == null) {
        prevDate = null;
        continue;
      }
      const x = xCenterOf(i);
      const y = yPriceOf(b.avg_price);
      if (b.date !== prevDate) {
        ctx.moveTo(x, y);
        prevDate = b.date;
      } else {
        ctx.lineTo(x, y);
      }
    }
    ctx.strokeStyle = "#e5a93c";
    ctx.lineWidth = 1.25;
    ctx.lineJoin = "round";
    ctx.stroke();
    ctx.restore();

    // Prediction support & resistance lines WITH numeric badges on intraday view
    const drawIntradaySR = (val, strokeColor, pillBg, textColor, label, preferBelow = false) => {
      if (!val || val < finalMinP || val > finalMaxP) return;
      const y = Math.round(yPriceOf(val)) + 0.5;
      ctx.save();
      ctx.setLineDash([4, 4]);
      ctx.strokeStyle = strokeColor;
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(padL, y);
      ctx.lineTo(w - padR, y);
      ctx.stroke();
      ctx.restore();

      const txt = `${label} ${Number(val).toFixed(2)}`;
      ctx.save();
      ctx.font = "600 10.5px -apple-system, BlinkMacSystemFont, sans-serif";
      const tw = ctx.measureText(txt).width;
      const pillW = tw + 10;
      const pillH = 16;
      const px = w - padR - pillW - 4;
      let py = preferBelow ? (y + 3) : (y - pillH - 2);
      if (py < priceTop + 2) py = y + 3;
      if (py + pillH > priceBot - 2) py = y - pillH - 2;
      ctx.fillStyle = pillBg;
      ctx.beginPath();
      if (typeof ctx.roundRect === "function") {
        ctx.roundRect(px, py, pillW, pillH, 4);
      } else {
        ctx.rect(px, py, pillW, pillH);
      }
      ctx.fill();
      ctx.fillStyle = textColor;
      ctx.textAlign = "left";
      ctx.textBaseline = "middle";
      ctx.fillText(txt, px + 5, py + pillH / 2 + 0.5);
      ctx.restore();
    };
    drawIntradaySR(sup, "rgba(46, 184, 107, 0.8)", "rgba(20, 52, 36, 0.88)", "#6ee7b7", "推演支撑", true);
    drawIntradaySR(res, "rgba(226, 83, 82, 0.8)", "rgba(62, 24, 26, 0.88)", "#fca5a5", "推演压力", false);

    // Crosshair on hover
    if (ctxState.hoverIdx != null && ctxState.hoverIdx >= s && ctxState.hoverIdx <= e) {
      const b = bars[ctxState.hoverIdx];
      const hx = Math.round(xCenterOf(ctxState.hoverIdx)) + 0.5;
      const hyPrice = Math.round(yPriceOf(b.price)) + 0.5;
      ctx.save();
      ctx.setLineDash([3, 3]);
      ctx.strokeStyle = "rgba(255, 255, 255, 0.34)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(hx, priceTop);
      ctx.lineTo(hx, volBot);
      ctx.stroke();

      const hy = (ctxState.hoverY != null && ctxState.hoverY >= priceTop && ctxState.hoverY <= priceBot)
        ? Math.round(ctxState.hoverY) + 0.5
        : hyPrice;
      ctx.beginPath();
      ctx.moveTo(padL, hy);
      ctx.lineTo(w - padR, hy);
      ctx.stroke();
      ctx.restore();

      // Highlight dot on price line
      ctx.fillStyle = "#60a5fa";
      ctx.strokeStyle = "#ffffff";
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      ctx.arc(hx, hyPrice, 3.5, 0, Math.PI * 2);
      ctx.fill();
      ctx.stroke();

      // Left Y-axis hovered price badge
      const hoverPrice = finalMaxP - ((hy - priceTop) / priceH) * (finalMaxP - finalMinP);
      ctx.fillStyle = "#3a3a3e";
      ctx.fillRect(2, hy - 9, padL - 4, 18);
      ctx.fillStyle = "#f5f5f7";
      ctx.font = "11px sans-serif";
      ctx.textAlign = "right";
      ctx.textBaseline = "middle";
      ctx.fillText(hoverPrice.toFixed(2), padL - 7, hy);

      // Bottom X-axis hovered time badge
      const labelStr = daySpans.length > 1 ? `${b.date.slice(5)} ${b.time}` : (b.time || b.date);
      const tw = ctx.measureText(labelStr).width + 12;
      const bx = Math.max(padL, Math.min(w - padR - tw, hx - tw / 2));
      ctx.fillStyle = "#3a3a3e";
      ctx.fillRect(bx, volBot + 2, tw, 18);
      ctx.fillStyle = "#f5f5f7";
      ctx.textAlign = "center";
      ctx.textBaseline = "middle";
      ctx.fillText(labelStr, bx + tw / 2, volBot + 11);
    }
  }

  function drawMain() {
    const canvas = getMainCanvas();
    if (!canvas) return;
    const { ctx, w, h } = setupDprCanvas(canvas);
    ctx.clearRect(0, 0, w, h);

    const bars = ctxState.bars;
    if (bars.length < 2) {
      ctx.fillStyle = "#6e6e73";
      ctx.font = "13px sans-serif";
      ctx.textAlign = "center";
      ctx.fillText(ctxState.mode === "intraday" ? "暂无分时走势数据" : "暂无足够历史 K 线数据", w / 2, h / 2);
      ctxState.layout = null;
      return;
    }

    if (ctxState.mode === "intraday") {
      drawMainIntraday(ctx, w, h);
      return;
    }

    const s = ctxState.startIdx;
    const e = ctxState.endIdx;
    const visibleCount = e - s + 1;

    const padL = 54;
    const padR = 14;
    const padT = 10;
    const padB = 22;
    const gapPV = 14;
    const plotW = Math.max(60, w - padL - padR);
    const usableH = h - padT - padB - gapPV;
    const priceH = Math.round(usableH * 0.74);
    const volH = usableH - priceH;
    const priceTop = padT;
    const priceBot = priceTop + priceH;
    const volTop = priceBot + gapPV;
    const volBot = volTop + volH;

    // Visible price & volume extents
    let minP = Infinity;
    let maxP = -Infinity;
    let maxVolShares = 0;

    for (let i = s; i <= e; i++) {
      const b = bars[i];
      if (b.low < minP) minP = b.low;
      if (b.high > maxP) maxP = b.high;
      const sh = Number(b.volume || 0) * 100;
      if (sh > maxVolShares) maxVolShares = sh;

      for (const m of MA_SERIES_SPEC) {
        if (!ctxState.maVisible[m.key]) continue;
        const mv = ctxState.ma[m.key][i];
        if (mv != null) {
          if (mv < minP) minP = mv;
          if (mv > maxP) maxP = mv;
        }
      }
    }

    const sup = ctxState.prediction?.support_price;
    const res = ctxState.prediction?.resistance_price;
    if (sup && sup >= minP * 0.85 && sup <= maxP * 1.15) minP = Math.min(minP, sup);
    if (res && res >= minP * 0.85 && res <= maxP * 1.15) maxP = Math.max(maxP, res);

    if (!Number.isFinite(minP) || !Number.isFinite(maxP)) {
      minP = 0;
      maxP = 1;
    }
    const rawSpan = maxP - minP || Math.max(maxP * 0.05, 0.5);
    minP = Math.max(0, minP - rawSpan * 0.06);
    maxP = maxP + rawSpan * 0.06;

    const pStep = niceStep(maxP - minP, 5);
    const gridMinP = Math.floor(minP / pStep) * pStep;
    const gridMaxP = Math.ceil(maxP / pStep) * pStep;
    const finalMinP = Math.max(0, gridMinP);
    const finalMaxP = gridMaxP > finalMinP ? gridMaxP : finalMinP + 1;

    const vStep = niceStep(Math.max(maxVolShares, 100), 3);
    const finalMaxV = Math.max(vStep, Math.ceil(maxVolShares / vStep) * vStep);

    const slotW = plotW / visibleCount;
    const xCenterOf = (absIdx) => padL + (absIdx - s + 0.5) * slotW;
    const yPriceOf = (p) => priceTop + ((finalMaxP - p) / (finalMaxP - finalMinP)) * priceH;
    const yVolOf = (sh) => volBot - (sh / finalMaxV) * volH;

    ctxState.layout = {
      w, h, padL, padR, plotW, priceTop, priceBot, priceH, volTop, volBot, volH,
      finalMinP, finalMaxP, finalMaxV, slotW, s, e,
    };

    // Subtle background horizontal price grid & Y-axis labels
    ctx.font = "11px -apple-system, BlinkMacSystemFont, sans-serif";
    ctx.textAlign = "right";
    ctx.textBaseline = "middle";
    for (let p = finalMinP; p <= finalMaxP + pStep * 0.001; p += pStep) {
      const y = Math.round(yPriceOf(p)) + 0.5;
      if (y < priceTop - 2 || y > priceBot + 2) continue;
      ctx.strokeStyle = "rgba(255, 255, 255, 0.05)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(padL, y);
      ctx.lineTo(w - padR, y);
      ctx.stroke();

      ctx.fillStyle = "#8e8e93";
      const label = p >= 100 ? p.toFixed(1) : p.toFixed(2);
      ctx.fillText(label, padL - 7, y);
    }

    // Subtle vertical date grid & X-axis labels
    const maxTicks = Math.max(3, Math.floor(plotW / 92));
    const tickInterval = Math.max(1, Math.ceil(visibleCount / maxTicks));
    ctx.textAlign = "center";
    ctx.textBaseline = "top";
    for (let offset = Math.floor(tickInterval / 2); offset < visibleCount; offset += tickInterval) {
      const absIdx = s + offset;
      const x = Math.round(xCenterOf(absIdx)) + 0.5;
      ctx.strokeStyle = "rgba(255, 255, 255, 0.035)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(x, priceTop);
      ctx.lineTo(x, volBot);
      ctx.stroke();

      ctx.fillStyle = "#8e8e93";
      ctx.fillText(bars[absIdx].date, x, volBot + 6);
    }

    // Volume grid & Y-axis ticks
    ctx.textAlign = "right";
    ctx.textBaseline = "middle";
    for (let v = 0; v <= finalMaxV + vStep * 0.001; v += vStep) {
      const y = Math.round(yVolOf(v)) + 0.5;
      if (y < volTop - 2 || y > volBot + 2) continue;
      ctx.strokeStyle = v === 0 ? "rgba(255, 255, 255, 0.12)" : "rgba(255, 255, 255, 0.045)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(padL, y);
      ctx.lineTo(w - padR, y);
      ctx.stroke();

      ctx.fillStyle = "#8e8e93";
      ctx.fillText(fmtVolAxisTick(v), padL - 7, y);
    }

    // Bottom border of price panel
    ctx.strokeStyle = "rgba(255, 255, 255, 0.1)";
    ctx.beginPath();
    ctx.moveTo(padL, priceBot + 0.5);
    ctx.lineTo(w - padR, priceBot + 0.5);
    ctx.stroke();

    // Prediction support & resistance dashed lines ONLY (no text or numbers on K-line)
    const drawSR = (val, color) => {
      if (!val || val < finalMinP || val > finalMaxP) return;
      const y = Math.round(yPriceOf(val)) + 0.5;
      ctx.save();
      ctx.setLineDash([4, 4]);
      ctx.strokeStyle = color;
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(padL, y);
      ctx.lineTo(w - padR, y);
      ctx.stroke();
      ctx.restore();
    };
    drawSR(sup, "rgba(46, 184, 107, 0.75)");
    drawSR(res, "rgba(226, 83, 82, 0.75)");

    // Draw Candlesticks + Volume Bars
    const candleW = Math.max(1.5, Math.min(11, slotW * 0.68));
    for (let i = s; i <= e; i++) {
      const b = bars[i];
      const cx = xCenterOf(i);
      const isUp = Number(b.close) >= Number(b.open);
      const color = isUp ? "#e25352" : "#2eb86b";
      const volColor = isUp ? "rgba(226, 83, 82, 0.68)" : "rgba(46, 184, 107, 0.68)";

      // Wick
      const yHigh = yPriceOf(b.high);
      const yLow = yPriceOf(b.low);
      ctx.strokeStyle = color;
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(Math.round(cx) + 0.5, yHigh);
      ctx.lineTo(Math.round(cx) + 0.5, yLow);
      ctx.stroke();

      // Body
      const yOpen = yPriceOf(b.open);
      const yClose = yPriceOf(b.close);
      const bodyTop = Math.min(yOpen, yClose);
      const bodyH = Math.max(1.2, Math.abs(yClose - yOpen));
      ctx.fillStyle = color;
      ctx.fillRect(cx - candleW / 2, bodyTop, candleW, bodyH);

      // Volume bar
      const sh = Number(b.volume || 0) * 100;
      const yV = yVolOf(sh);
      const barH = Math.max(1, volBot - yV);
      ctx.fillStyle = volColor;
      ctx.fillRect(cx - candleW / 2, yV, candleW, barH);
    }

    // Draw MA overlay lines (MA5, MA10, MA20, MA60)
    for (const m of MA_SERIES_SPEC) {
      if (!ctxState.maVisible[m.key]) continue;
      const series = ctxState.ma[m.key];
      ctx.save();
      ctx.beginPath();
      ctx.rect(padL, priceTop, plotW, priceH);
      ctx.clip();
      ctx.strokeStyle = m.color;
      ctx.lineWidth = 1.35;
      ctx.lineJoin = "round";
      let started = false;
      ctx.beginPath();
      for (let i = s; i <= e; i++) {
        const val = series[i];
        if (val == null) {
          started = false;
          continue;
        }
        const x = xCenterOf(i);
        const y = yPriceOf(val);
        if (!started) {
          ctx.moveTo(x, y);
          started = true;
        } else {
          ctx.lineTo(x, y);
        }
      }
      ctx.stroke();
      ctx.restore();
    }

    // Crosshair on hover
    if (ctxState.hoverIdx != null && ctxState.hoverIdx >= s && ctxState.hoverIdx <= e) {
      const hx = Math.round(xCenterOf(ctxState.hoverIdx)) + 0.5;
      ctx.save();
      ctx.setLineDash([3, 3]);
      ctx.strokeStyle = "rgba(255, 255, 255, 0.34)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(hx, priceTop);
      ctx.lineTo(hx, volBot);
      ctx.stroke();

      if (ctxState.hoverY != null && ctxState.hoverY >= priceTop && ctxState.hoverY <= priceBot) {
        const hy = Math.round(ctxState.hoverY) + 0.5;
        ctx.beginPath();
        ctx.moveTo(padL, hy);
        ctx.lineTo(w - padR, hy);
        ctx.stroke();
        ctx.restore();

        // Left Y-axis hovered price badge
        const hoverPrice = finalMaxP - ((ctxState.hoverY - priceTop) / priceH) * (finalMaxP - finalMinP);
        const badgeW = padL - 4;
        const badgeH = 18;
        ctx.fillStyle = "#3a3a3e";
        ctx.fillRect(2, hy - badgeH / 2, badgeW, badgeH);
        ctx.fillStyle = "#f5f5f7";
        ctx.font = "11px sans-serif";
        ctx.textAlign = "right";
        ctx.textBaseline = "middle";
        ctx.fillText(hoverPrice.toFixed(2), padL - 7, hy);
      } else {
        ctx.restore();
      }

      // Bottom X-axis hovered date badge
      const dateStr = bars[ctxState.hoverIdx].date;
      ctx.font = "11px sans-serif";
      const tw = ctx.measureText(dateStr).width + 12;
      const bx = Math.max(padL, Math.min(w - padR - tw, hx - tw / 2));
      ctx.fillStyle = "#3a3a3e";
      ctx.fillRect(bx, volBot + 2, tw, 18);
      ctx.fillStyle = "#f5f5f7";
      ctx.textAlign = "center";
      ctx.textBaseline = "middle";
      ctx.fillText(dateStr, bx + tw / 2, volBot + 11);
    }
  }

  function drawSlider() {
    const canvas = getSliderCanvas();
    if (!canvas) return;
    const { ctx, w, h } = setupDprCanvas(canvas);
    ctx.clearRect(0, 0, w, h);

    const bars = ctxState.bars;
    const padL = 54;
    const padR = ctxState.mode === "intraday" ? 46 : 14;
    const trackW = Math.max(60, w - padL - padR);
    const trackY = 3;
    const trackH = h - 6;

    // Rounded track background
    ctx.fillStyle = "rgba(255, 255, 255, 0.035)";
    ctx.strokeStyle = "rgba(255, 255, 255, 0.1)";
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.roundRect(padL, trackY, trackW, trackH, 5);
    ctx.fill();
    ctx.stroke();

    if (bars.length < 2) return;

    // Full history sparkline inside slider
    let minC = Infinity;
    let maxC = -Infinity;
    for (const b of bars) {
      const v = b.close;
      if (v < minC) minC = v;
      if (v > maxC) maxC = v;
    }
    const span = maxC - minC || 1;
    const xAt = (idx) => padL + (idx / (bars.length - 1)) * trackW;
    const yAt = (c) => trackY + trackH - 2 - ((c - minC) / span) * (trackH - 4);

    // Day boundary ticks & spaced MM-DD labels inside slider when in intraday mode
    if (ctxState.mode === "intraday") {
      const spans = [];
      for (let i = 0; i < bars.length; i++) {
        const d = bars[i].date;
        if (!spans.length || spans[spans.length - 1].date !== d) {
          spans.push({ date: d, start: i, end: i });
        } else {
          spans[spans.length - 1].end = i;
        }
      }
      const labelStep = Math.max(1, Math.ceil(spans.length / Math.max(4, Math.floor(trackW / 86))));
      const min1mDate = ctxState.intradayDates1m[0];
      ctx.font = "10px -apple-system, BlinkMacSystemFont, sans-serif";
      ctx.textAlign = "center";
      ctx.textBaseline = "middle";
      for (let k = 0; k < spans.length; k++) {
        const sp = spans[k];
        if (k > 0) {
          const xDiv = Math.round(xAt(sp.start)) + 0.5;
          const is1mBoundary = min1mDate && sp.date === min1mDate;
          ctx.strokeStyle = is1mBoundary ? "rgba(96, 165, 250, 0.45)" : "rgba(255, 255, 255, 0.08)";
          ctx.beginPath();
          ctx.moveTo(xDiv, trackY);
          ctx.lineTo(xDiv, trackY + trackH);
          ctx.stroke();
        }
        if (k % labelStep === 0 || k === spans.length - 1) {
          ctx.fillStyle = "rgba(161, 161, 170, 0.65)";
          ctx.fillText(sp.date.slice(5), xAt((sp.start + sp.end) / 2), trackY + trackH / 2);
        }
      }
    }

    ctx.beginPath();
    ctx.moveTo(xAt(0), trackY + trackH);
    for (let i = 0; i < bars.length; i++) {
      ctx.lineTo(xAt(i), yAt(bars[i].close));
    }
    ctx.lineTo(xAt(bars.length - 1), trackY + trackH);
    ctx.closePath();
    ctx.fillStyle = "rgba(148, 163, 184, 0.14)";
    ctx.fill();

    ctx.beginPath();
    for (let i = 0; i < bars.length; i++) {
      const x = xAt(i);
      const y = yAt(bars[i].close);
      if (i === 0) ctx.moveTo(x, y);
      else ctx.lineTo(x, y);
    }
    ctx.strokeStyle = "rgba(161, 161, 170, 0.45)";
    ctx.lineWidth = 1;
    ctx.stroke();

    // Selection window
    const selX1 = xAt(ctxState.startIdx);
    const selX2 = Math.max(selX1 + 10, xAt(ctxState.endIdx));
    ctx.fillStyle = "rgba(76, 139, 245, 0.22)";
    ctx.fillRect(selX1, trackY, selX2 - selX1, trackH);
    ctx.strokeStyle = "rgba(116, 169, 255, 0.72)";
    ctx.lineWidth = 1;
    ctx.strokeRect(selX1 + 0.5, trackY + 0.5, selX2 - selX1 - 1, trackH - 1);

    // Left & right handles
    const drawHandle = (hx) => {
      ctx.fillStyle = "#d1d5db";
      ctx.beginPath();
      ctx.roundRect(hx - 3, trackY + 3, 6, trackH - 6, 3);
      ctx.fill();
    };
    drawHandle(selX1);
    drawHandle(selX2);
  }

  function redrawAll() {
    drawMain();
    drawSlider();
    updateReadout(ctxState.hoverIdx != null ? ctxState.hoverIdx : null);
  }

  function bindEventsOnce() {
    if (ctxState.bound) return;
    ctxState.bound = true;

    const mainCanvas = getMainCanvas();
    const stageEl = document.getElementById("kline-stage");
    const sliderCanvas = getSliderCanvas();

    mainCanvas.addEventListener("mousedown", (evt) => {
      if (!ctxState.layout || ctxState.bars.length < 2) return;
      ctxState.panDrag = {
        startX: evt.clientX,
        origStart: ctxState.startIdx,
        origEnd: ctxState.endIdx,
      };
      stageEl.classList.add("grabbing");
    });

    window.addEventListener("mousemove", (evt) => {
      if (ctxState.panDrag && ctxState.layout) {
        const dx = evt.clientX - ctxState.panDrag.startX;
        const span = ctxState.panDrag.origEnd - ctxState.panDrag.origStart;
        const backboneSlotW = ctxState.layout.plotW / Math.max(1, span + 1);
        const barShift = Math.round(-dx / Math.max(backboneSlotW, 1.5));
        const [ns, ne] = clampWindow(ctxState.panDrag.origStart + barShift, ctxState.panDrag.origStart + barShift + span);
        if (ns !== ctxState.startIdx || ne !== ctxState.endIdx) {
          ctxState.startIdx = ns;
          ctxState.endIdx = ne;
          ctxState.hoverIdx = null;
          redrawAll();
        }
        return;
      }

      if (ctxState.sliderDrag && sliderCanvas && ctxState.bars.length >= 2) {
        const rect = sliderCanvas.getBoundingClientRect();
        const padL = 54;
        const padR = ctxState.mode === "intraday" ? 46 : 14;
        const trackW = Math.max(60, rect.width - padL - padR);
        const n = ctxState.bars.length;
        const dxRatio = (evt.clientX - ctxState.sliderDrag.startX) / trackW;
        const deltaBars = Math.round(dxRatio * (n - 1));
        const { mode, origStart, origEnd } = ctxState.sliderDrag;
        const minGap = Math.max(1, getMinWindowSize() - 1);
        let ns = origStart;
        let ne = origEnd;
        if (mode === "move") {
          const span = origEnd - origStart;
          ns = origStart + deltaBars;
          ne = ns + span;
          if (ns < 0) { ns = 0; ne = span; }
          if (ne > n - 1) { ne = n - 1; ns = Math.max(0, ne - span); }
        } else if (mode === "left") {
          ns = Math.min(origEnd - minGap, origStart + deltaBars);
        } else if (mode === "right") {
          ne = Math.max(origStart + minGap, origEnd + deltaBars);
        }
        [ctxState.startIdx, ctxState.endIdx] = clampWindow(ns, ne);
        ctxState.hoverIdx = null;
        redrawAll();
      }
    });

    window.addEventListener("mouseup", () => {
      if (ctxState.panDrag) {
        ctxState.panDrag = null;
        stageEl.classList.remove("grabbing");
      }
      if (ctxState.sliderDrag) {
        ctxState.sliderDrag = null;
      }
    });

    mainCanvas.addEventListener("mousemove", (evt) => {
      if (ctxState.panDrag || !ctxState.layout || !ctxState.bars.length) return;
      const rect = mainCanvas.getBoundingClientRect();
      const mx = evt.clientX - rect.left;
      const my = evt.clientY - rect.top;
      const { padL, slotW, s, e } = ctxState.layout;
      const rel = Math.floor((mx - padL) / slotW);
      const idx = Math.max(s, Math.min(e, s + rel));
      ctxState.hoverIdx = idx;
      ctxState.hoverY = my;
      drawMain();
      updateReadout(idx);
    });

    mainCanvas.addEventListener("mouseleave", () => {
      ctxState.hoverIdx = null;
      ctxState.hoverY = null;
      drawMain();
      updateReadout(null);
    });

    mainCanvas.addEventListener("dblclick", () => {
      if (!ctxState.bars.length) return;
      [ctxState.startIdx, ctxState.endIdx] = defaultWindowRange();
      redrawAll();
    });

    mainCanvas.addEventListener(
      "wheel",
      (evt) => {
        if (!(evt.ctrlKey || evt.metaKey) || !ctxState.layout || ctxState.bars.length < 5) return;
        evt.preventDefault();
        const rect = mainCanvas.getBoundingClientRect();
        const { padL, plotW } = ctxState.layout;
        const anchorRatio = Math.max(0, Math.min(1, (evt.clientX - rect.left - padL) / plotW));
        const curSpan = ctxState.endIdx - ctxState.startIdx + 1;
        const factor = evt.deltaY > 0 ? 1.18 : 0.84;
        const nextSpan = Math.max(getMinWindowSize(), Math.min(ctxState.bars.length, Math.round(curSpan * factor)));
        const anchorIdx = ctxState.startIdx + anchorRatio * (curSpan - 1);
        const newStart = anchorIdx - anchorRatio * (nextSpan - 1);
        const newEnd = newStart + nextSpan - 1;
        [ctxState.startIdx, ctxState.endIdx] = clampWindow(newStart, newEnd);
        ctxState.hoverIdx = null;
        redrawAll();
      },
      { passive: false }
    );

    sliderCanvas.addEventListener("mousedown", (evt) => {
      const n = ctxState.bars.length;
      if (n < 2) return;
      const rect = sliderCanvas.getBoundingClientRect();
      const padL = 54;
      const padR = ctxState.mode === "intraday" ? 46 : 14;
      const trackW = Math.max(60, rect.width - padL - padR);
      const mx = evt.clientX - rect.left;
      const x1 = padL + (ctxState.startIdx / (n - 1)) * trackW;
      const x2 = padL + (ctxState.endIdx / (n - 1)) * trackW;

      let mode = "move";
      if (Math.abs(mx - x1) <= 9) mode = "left";
      else if (Math.abs(mx - x2) <= 9) mode = "right";
      else if (mx < x1 || mx > x2) {
        const clickRatio = Math.max(0, Math.min(1, (mx - padL) / trackW));
        const span = ctxState.endIdx - ctxState.startIdx;
        const center = Math.round(clickRatio * (n - 1));
        [ctxState.startIdx, ctxState.endIdx] = clampWindow(center - Math.floor(span / 2), center + Math.ceil(span / 2));
        redrawAll();
        mode = "move";
      }
      ctxState.sliderDrag = {
        mode,
        startX: evt.clientX,
        origStart: ctxState.startIdx,
        origEnd: ctxState.endIdx,
      };
    });

    // Mobile & Tablet Touch Gestures: 1-finger tap/hold crosshair, horizontal pan, 2-finger pinch zoom & slider drag
    let touchGesture = null;
    let lastMainTapTs = 0;

    function clearTouchHoldTimer() {
      if (touchGesture && touchGesture.holdTimer) {
        clearTimeout(touchGesture.holdTimer);
        touchGesture.holdTimer = null;
      }
    }

    function applyHoverAtClientPoint(clientX, clientY) {
      if (!ctxState.layout || !ctxState.bars.length) return;
      const rect = mainCanvas.getBoundingClientRect();
      const mx = clientX - rect.left;
      const my = clientY - rect.top;
      const { padL, slotW, s, e } = ctxState.layout;
      const rel = Math.floor((mx - padL) / slotW);
      const idx = Math.max(s, Math.min(e, s + rel));
      ctxState.hoverIdx = idx;
      ctxState.hoverY = my;
      drawMain();
      updateReadout(idx);
    }

    mainCanvas.addEventListener(
      "touchstart",
      (evt) => {
        if (!ctxState.layout || ctxState.bars.length < 2) return;
        clearTouchHoldTimer();

        if (evt.touches.length >= 2) {
          evt.preventDefault();
          const t0 = evt.touches[0];
          const t1 = evt.touches[1];
          const dist0 = Math.max(12, Math.hypot(t1.clientX - t0.clientX, t1.clientY - t0.clientY));
          const midX = (t0.clientX + t1.clientX) / 2;
          const rect = mainCanvas.getBoundingClientRect();
          const { padL, plotW } = ctxState.layout;
          const anchorRatio = Math.max(0, Math.min(1, (midX - rect.left - padL) / Math.max(1, plotW)));
          touchGesture = {
            mode: "pinch",
            dist0,
            anchorRatio,
            origStart: ctxState.startIdx,
            origEnd: ctxState.endIdx,
            holdTimer: null,
          };
          return;
        }

        const t = evt.touches[0];
        touchGesture = {
          mode: "pending", // "pending" | "pan" | "scrub" | "scroll"
          startX: t.clientX,
          startY: t.clientY,
          moved: false,
          origStart: ctxState.startIdx,
          origEnd: ctxState.endIdx,
          holdTimer: setTimeout(() => {
            if (touchGesture && touchGesture.mode === "pending" && !touchGesture.moved) {
              touchGesture.mode = "scrub";
              applyHoverAtClientPoint(t.clientX, t.clientY);
            }
          }, 220),
        };
      },
      { passive: false }
    );

    mainCanvas.addEventListener(
      "touchmove",
      (evt) => {
        if (!touchGesture || !ctxState.layout || ctxState.bars.length < 2) return;

        if (evt.touches.length >= 2) {
          clearTouchHoldTimer();
          evt.preventDefault();
          const t0 = evt.touches[0];
          const t1 = evt.touches[1];
          const dist = Math.max(12, Math.hypot(t1.clientX - t0.clientX, t1.clientY - t0.clientY));
          if (touchGesture.mode !== "pinch") {
            const midX = (t0.clientX + t1.clientX) / 2;
            const rect = mainCanvas.getBoundingClientRect();
            const { padL, plotW } = ctxState.layout;
            touchGesture = {
              mode: "pinch",
              dist0: dist,
              anchorRatio: Math.max(0, Math.min(1, (midX - rect.left - padL) / Math.max(1, plotW))),
              origStart: ctxState.startIdx,
              origEnd: ctxState.endIdx,
              holdTimer: null,
            };
            return;
          }
          const origSpan = touchGesture.origEnd - touchGesture.origStart + 1;
          const scale = touchGesture.dist0 / dist;
          const nextSpan = Math.max(getMinWindowSize(), Math.min(ctxState.bars.length, Math.round(origSpan * scale)));
          const anchorIdx = touchGesture.origStart + touchGesture.anchorRatio * (origSpan - 1);
          const newStart = anchorIdx - touchGesture.anchorRatio * (nextSpan - 1);
          const newEnd = newStart + nextSpan - 1;
          const [ns, ne] = clampWindow(newStart, newEnd);
          if (ns !== ctxState.startIdx || ne !== ctxState.endIdx) {
            ctxState.startIdx = ns;
            ctxState.endIdx = ne;
            ctxState.hoverIdx = null;
            redrawAll();
          }
          return;
        }

        const t = evt.touches[0];
        if (!t) return;
        const dx = t.clientX - touchGesture.startX;
        const dy = t.clientY - touchGesture.startY;

        if (touchGesture.mode === "pending") {
          if (Math.hypot(dx, dy) > 7) {
            touchGesture.moved = true;
            clearTouchHoldTimer();
            if (Math.abs(dx) > Math.abs(dy) * 1.05) {
              touchGesture.mode = "pan";
            } else {
              touchGesture.mode = "scroll";
            }
          } else {
            return;
          }
        }

        if (touchGesture.mode === "scroll") {
          return;
        }

        if (touchGesture.mode === "scrub") {
          evt.preventDefault();
          applyHoverAtClientPoint(t.clientX, t.clientY);
          return;
        }

        if (touchGesture.mode === "pan") {
          evt.preventDefault();
          const span = touchGesture.origEnd - touchGesture.origStart;
          const backboneSlotW = ctxState.layout.plotW / Math.max(1, span + 1);
          const barShift = Math.round(-dx / Math.max(backboneSlotW, 1.5));
          const [ns, ne] = clampWindow(touchGesture.origStart + barShift, touchGesture.origStart + barShift + span);
          if (ns !== ctxState.startIdx || ne !== ctxState.endIdx) {
            ctxState.startIdx = ns;
            ctxState.endIdx = ne;
            ctxState.hoverIdx = null;
            redrawAll();
          }
        }
      },
      { passive: false }
    );

    const endMainTouch = (evt) => {
      if (!touchGesture) return;
      clearTouchHoldTimer();
      const finished = touchGesture;
      if (evt.touches && evt.touches.length > 0) return;
      touchGesture = null;

      if (finished.mode === "pending" && !finished.moved) {
        const now = Date.now();
        if (now - lastMainTapTs < 280) {
          lastMainTapTs = 0;
          if (ctxState.bars.length) {
            [ctxState.startIdx, ctxState.endIdx] = defaultWindowRange();
            ctxState.hoverIdx = null;
            ctxState.hoverY = null;
            redrawAll();
            updateReadout(null);
          }
          return;
        }
        lastMainTapTs = now;
        if (ctxState.hoverIdx != null) {
          const rect = mainCanvas.getBoundingClientRect();
          const mx = finished.startX - rect.left;
          const { padL, slotW, s, e } = ctxState.layout || {};
          const tappedIdx = slotW ? Math.max(s, Math.min(e, s + Math.floor((mx - padL) / slotW))) : null;
          if (tappedIdx === ctxState.hoverIdx) {
            ctxState.hoverIdx = null;
            ctxState.hoverY = null;
            drawMain();
            updateReadout(null);
            return;
          }
        }
        applyHoverAtClientPoint(finished.startX, finished.startY);
      }
    };
    mainCanvas.addEventListener("touchend", endMainTouch);
    mainCanvas.addEventListener("touchcancel", () => {
      clearTouchHoldTimer();
      touchGesture = null;
    });

    sliderCanvas.addEventListener(
      "touchstart",
      (evt) => {
        const n = ctxState.bars.length;
        if (n < 2 || !evt.touches.length) return;
        evt.preventDefault();
        const t = evt.touches[0];
        const rect = sliderCanvas.getBoundingClientRect();
        const padL = 54;
        const padR = ctxState.mode === "intraday" ? 46 : 14;
        const trackW = Math.max(60, rect.width - padL - padR);
        const mx = t.clientX - rect.left;
        const x1 = padL + (ctxState.startIdx / (n - 1)) * trackW;
        const x2 = padL + (ctxState.endIdx / (n - 1)) * trackW;

        let mode = "move";
        if (Math.abs(mx - x1) <= 20 && Math.abs(mx - x1) <= Math.abs(mx - x2)) mode = "left";
        else if (Math.abs(mx - x2) <= 20) mode = "right";
        else if (mx < x1 || mx > x2) {
          const clickRatio = Math.max(0, Math.min(1, (mx - padL) / trackW));
          const span = ctxState.endIdx - ctxState.startIdx;
          const center = Math.round(clickRatio * (n - 1));
          [ctxState.startIdx, ctxState.endIdx] = clampWindow(center - Math.floor(span / 2), center + Math.ceil(span / 2));
          redrawAll();
          mode = "move";
        }
        ctxState.sliderDrag = {
          mode,
          startX: t.clientX,
          origStart: ctxState.startIdx,
          origEnd: ctxState.endIdx,
        };
      },
      { passive: false }
    );

    sliderCanvas.addEventListener(
      "touchmove",
      (evt) => {
        if (!ctxState.sliderDrag || !evt.touches.length || ctxState.bars.length < 2) return;
        evt.preventDefault();
        const t = evt.touches[0];
        const rect = sliderCanvas.getBoundingClientRect();
        const padL = 54;
        const padR = ctxState.mode === "intraday" ? 46 : 14;
        const trackW = Math.max(60, rect.width - padL - padR);
        const n = ctxState.bars.length;
        const dxRatio = (t.clientX - ctxState.sliderDrag.startX) / trackW;
        const deltaBars = Math.round(dxRatio * (n - 1));
        const { mode, origStart, origEnd } = ctxState.sliderDrag;
        const minGap = Math.max(1, getMinWindowSize() - 1);
        let ns = origStart;
        let ne = origEnd;
        if (mode === "move") {
          const span = origEnd - origStart;
          ns = origStart + deltaBars;
          ne = ns + span;
          if (ns < 0) { ns = 0; ne = span; }
          if (ne > n - 1) { ne = n - 1; ns = Math.max(0, ne - span); }
        } else if (mode === "left") {
          ns = Math.min(origEnd - minGap, origStart + deltaBars);
        } else if (mode === "right") {
          ne = Math.max(origStart + minGap, origEnd + deltaBars);
        }
        [ctxState.startIdx, ctxState.endIdx] = clampWindow(ns, ne);
        ctxState.hoverIdx = null;
        redrawAll();
      },
      { passive: false }
    );

    const endSliderTouch = () => {
      if (ctxState.sliderDrag) ctxState.sliderDrag = null;
    };
    sliderCanvas.addEventListener("touchend", endSliderTouch);
    sliderCanvas.addEventListener("touchcancel", endSliderTouch);

    if (typeof ResizeObserver !== "undefined") {
      const ro = new ResizeObserver(() => {
        if (ctxState.bars.length) redrawAll();
      });
      ro.observe(stageEl);
    }
  }

  return {
    resize() {
      if (ctxState.bars.length) redrawAll();
    },
    setData({ bars, period, adjust, asOf, prediction, stockName }) {
      bindEventsOnce();
      ctxState.mode = "kline";
      ctxState.bars = Array.isArray(bars) ? bars : [];
      ctxState.period = period || ctxState.period;
      ctxState.adjust = adjust || ctxState.adjust;
      ctxState.asOf = asOf || "";
      if (stockName !== undefined) ctxState.stockName = stockName;
      if (prediction !== undefined) ctxState.prediction = prediction;

      for (const m of MA_SERIES_SPEC) {
        ctxState.ma[m.key] = computeSmaSeries(ctxState.bars, m.period);
      }
      [ctxState.startIdx, ctxState.endIdx] = defaultWindowRange();
      ctxState.hoverIdx = null;
      ctxState.hoverY = null;
      redrawAll();
    },
    resetWindow(period) {
      if (period) ctxState.period = period;
      if (!ctxState.bars.length) return;
      [ctxState.startIdx, ctxState.endIdx] = defaultWindowRange();
      ctxState.hoverIdx = null;
      ctxState.hoverY = null;
      redrawAll();
    },
    setIntradayData({ points1m, points5m, dates, dates1m, preClose, asOf, period, prediction = undefined }) {
      bindEventsOnce();
      ctxState.mode = "intraday";
      ctxState.period = isIntradayPeriod(period) ? period : "intraday";
      if (prediction !== undefined) ctxState.prediction = prediction;
      const normalizePts = (arr) =>
        (Array.isArray(arr) ? arr : []).map((p) => ({
          ...p,
          close: Number(p.price),
          open: Number(p.price),
          high: Number(p.price),
          low: Number(p.price),
        }));
      const norm1m = normalizePts(points1m);
      const norm5m = normalizePts(points5m);
      if (norm5m.length >= 2) {
        ctxState.bars = norm5m;
        ctxState.intraday1m = norm1m;
        ctxState.intradayBackboneRes = "5m";
      } else {
        ctxState.bars = norm1m;
        ctxState.intraday1m = norm1m;
        ctxState.intradayBackboneRes = "1m";
      }
      ctxState.intradayDates = Array.isArray(dates) && dates.length ? dates : Array.from(new Set(ctxState.bars.map((b) => b.date)));
      ctxState.intradayDates1m = Array.isArray(dates1m) && dates1m.length ? dates1m : Array.from(new Set(norm1m.map((b) => b.date)));
      ctxState.intradayPreClose = preClose != null ? Number(preClose) : null;
      ctxState.asOf = asOf || "";
      [ctxState.startIdx, ctxState.endIdx] = defaultWindowRange();
      ctxState.hoverIdx = null;
      ctxState.hoverY = null;
      redrawAll();
    },
    setPrediction(prediction) {
      ctxState.prediction = prediction;
      if (ctxState.bars.length) drawMain();
    },
    patchLivePrice(quote) {
      if (!quote || quote.price == null || !ctxState.bars.length) return;
      const price = Number(quote.price);
      if (!Number.isFinite(price) || price <= 0) return;

      const now = new Date();
      const utcMs = now.getTime() + now.getTimezoneOffset() * 60000;
      const bj = new Date(utcMs + 8 * 3600000);
      const todayStr = `${bj.getFullYear()}-${String(bj.getMonth() + 1).padStart(2, "0")}-${String(bj.getDate()).padStart(2, "0")}`;
      const hhmm = `${String(bj.getHours()).padStart(2, "0")}:${String(bj.getMinutes()).padStart(2, "0")}`;
      const dtKey = `${todayStr} ${hhmm}`;
      const preClose = quote.prev_close != null ? Number(quote.prev_close) : ctxState.intradayPreClose;

      if (ctxState.mode === "intraday") {
        const atRightEdge = ctxState.endIdx >= ctxState.bars.length - 1;
        const patchSeries = (arr, isFiveMin) => {
          if (!arr || !arr.length) return;
          const last = arr[arr.length - 1];
          const targetTime = isFiveMin
            ? `${String(bj.getHours()).padStart(2, "0")}:${String(Math.floor(bj.getMinutes() / 5) * 5).padStart(2, "0")}`
            : hhmm;
          const targetDt = `${todayStr} ${targetTime}`;
          if (last.date === todayStr && last.datetime === targetDt) {
            last.price = price;
            last.close = price;
            last.high = Math.max(Number(last.high || price), price);
            last.low = Math.min(Number(last.low || price), price);
          } else if (targetDt > (last.datetime || "")) {
            arr.push({
              datetime: targetDt,
              date: todayStr,
              time: targetTime,
              price,
              open: price,
              high: price,
              low: price,
              close: price,
              avg_price: last.date === todayStr ? last.avg_price : price,
              prev_close: preClose ?? last.prev_close ?? price,
              volume: 0,
            });
          }
        };

        if (ctxState.intraday1m.length) {
          patchSeries(ctxState.intraday1m, false);
          if (!ctxState.intradayDates1m.includes(todayStr)) ctxState.intradayDates1m.push(todayStr);
        }
        const prevLen = ctxState.bars.length;
        patchSeries(ctxState.bars, ctxState.intradayBackboneRes === "5m");
        if (!ctxState.intradayDates.includes(todayStr)) ctxState.intradayDates.push(todayStr);
        if (atRightEdge && ctxState.bars.length > prevLen) {
          const added = ctxState.bars.length - prevLen;
          ctxState.endIdx = ctxState.bars.length - 1;
          ctxState.startIdx = Math.min(ctxState.startIdx + added, ctxState.endIdx);
        }
        ctxState.asOf = dtKey;
        redrawAll();
        return;
      }

      // Daily K-line live tail update
      if (ctxState.period === "day") {
        const last = ctxState.bars[ctxState.bars.length - 1];
        if (last && last.date === todayStr) {
          last.close = price;
          if (quote.high != null) last.high = Math.max(Number(last.high || price), Number(quote.high));
          if (quote.low != null) last.low = Math.min(Number(last.low || price), Number(quote.low));
          last.high = Math.max(last.high, price);
          last.low = Math.min(last.low, price);
          if (quote.change_pct != null) last.change_pct = Number(quote.change_pct);
          if (quote.turnover_pct != null) last.turnover_pct = Number(quote.turnover_pct);
          for (const m of MA_SERIES_SPEC) {
            ctxState.ma[m.key] = computeSmaSeries(ctxState.bars, m.period);
          }
          redrawAll();
        }
      }
    },
    mergeLive1m(points1m, dates1m, asOf) {
      if (ctxState.mode !== "intraday" || !Array.isArray(points1m) || points1m.length < 2) return;
      const norm1m = points1m.map((p) => ({
        ...p,
        close: Number(p.price),
        open: Number(p.price),
        high: Number(p.price),
        low: Number(p.price),
      }));
      ctxState.intraday1m = norm1m;
      ctxState.intradayDates1m = Array.isArray(dates1m) && dates1m.length
        ? dates1m
        : Array.from(new Set(norm1m.map((b) => b.date)));
      if (ctxState.intradayBackboneRes === "1m") {
        const atRightEdge = ctxState.endIdx >= ctxState.bars.length - 1;
        const span = ctxState.endIdx - ctxState.startIdx;
        ctxState.bars = norm1m;
        ctxState.intradayDates = ctxState.intradayDates1m.slice();
        if (atRightEdge) {
          ctxState.endIdx = ctxState.bars.length - 1;
          ctxState.startIdx = Math.max(0, ctxState.endIdx - span);
        }
      }
      if (asOf) ctxState.asOf = asOf;
      redrawAll();
    },
    toggleMa(maKey) {
      if (!(maKey in ctxState.maVisible)) return;
      ctxState.maVisible[maKey] = !ctxState.maVisible[maKey];
      drawMain();
      return ctxState.maVisible[maKey];
    },
  };
})();

function renderPriceChart(allBars, _unusedDays, prediction = null) {
  klineChart.setData({
    bars: allBars || [],
    period: state.chartPeriod,
    adjust: state.chartAdjust,
    prediction,
  });
}

function renderStockNews(news, announcements) {
  const listEl = document.getElementById("drawer-news-list");
  const merged = [
    ...(announcements || []).slice(0, 6).map((a) => ({
      meta: `交易所公告 · ${a.date}${a.is_risk_flag ? " · 风险关注" : ""}`,
      title: a.title,
      snippet: a.category || "上市公司公告",
      url: "",
    })),
    ...(news || []).slice(0, 10).map((n) => ({
      meta: `${n.source || "东财资讯"} · ${n.date}`,
      title: n.title,
      snippet: n.snippet || "",
      url: n.url || "",
    })),
  ];

  const newsBtn = document.getElementById("btn-hero-news");
  if (newsBtn) {
    newsBtn.title = merged.length ? `最新资讯与公告 (${merged.length})` : "最新资讯与公告";
  }

  if (!listEl) return;
  if (!merged.length) {
    listEl.innerHTML = `<div class="muted small">暂无最新资讯与公告</div>`;
    return;
  }

  listEl.innerHTML = merged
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

function openNewsDrawer() {
  if (!state.selectedSymbol) return;
  const ov = state.overviewCache[state.selectedSymbol];
  const item = state.watchlist.find((x) => x.symbol === state.selectedSymbol);
  const titleEl = document.getElementById("drawer-news-title");
  if (titleEl) titleEl.textContent = `${ov?.name || item?.name || state.selectedSymbol} · 最新资讯与公告`;
  renderStockNews(ov?.news || [], ov?.announcements || []);
  openModal("drawer-news");
}

// =====================================================================
// Stock Prediction Playing-Card Deck, Live Rising-Fill Card & Report View
// =====================================================================

const DEBATE_STAGE_NEXT_CEILING = {
  run_started: 11,
  data_fetch: 19,
  bocha_search: 27,
  bocha_r1_done: 32,
  data_ready: 37,
  fact_sheet: 41,
  bayesian_prior: 49,
  thesis_start: 61,
  thesis_done: 67,
  stress_start: 81,
  stress_done: 87,
  arbiter_start: 93,
  arbiter_done: 96,
  // Legacy mad_v2 ceilings
  round1_research: 63,
  round1_done: 70,
  judge_r1: 75,
  bocha_followup: 79,
  fact_check: 82,
  judge_r1_done: 87,
  round2_debate: 91,
  round2_done: 94,
  judge_r2: 97,
  position_advice: 99,
  done: 100,
};

function fmtElapsedClock(startedAtMs) {
  if (!startedAtMs) return "00:00";
  const sec = Math.max(0, Math.floor((Date.now() - startedAtMs) / 1000));
  const mm = String(Math.floor(sec / 60)).padStart(2, "0");
  const ss = String(sec % 60).padStart(2, "0");
  return `${mm}:${ss}`;
}

function buildRunningCardHtml(run, isActiveObj) {
  const isError = run.status === "FAILED";
  const isDone = run.status === "COMPLETED";
  const doneToneCls = isDone && run.doneTone ? `done-${run.doneTone}` : "";
  const pct = Math.max(4, Math.min(100, Math.round(run.displayPct ?? run.progress_pct ?? run.pct ?? 4)));
  const stageLabel = run.label || run.step_label || (isError ? "推演中断" : "推演中");
  const subTxt = isError
    ? (run.errorMessage || run.error_message || "点击查看详细报错日志")
    : (isActiveObj ? `已用时 ${fmtElapsedClock(run.startedAtMs)}` : (run.started_at || "").replace("T", " ").slice(5, 16));
  const clickAttr = isActiveObj ? "openActiveDebateView()" : `openSavedRunLogView(${run.id})`;
  const dismissBtn = (isError && (run.runId || run.id))
    ? `<button type="button" class="pred-run-dismiss" title="移除此异常记录" onclick="event.stopPropagation(); dismissDebateRun(${run.runId || run.id})">✕</button>`
    : (isError ? `<button type="button" class="pred-run-dismiss" title="关闭" onclick="event.stopPropagation(); dismissActiveDebateCard()">✕</button>` : "");

  return `
    <div class="pred-card pred-running-card ${isError ? "is-error" : ""} ${isDone ? "is-done" : ""} ${doneToneCls}"
         ${isActiveObj ? 'id="pred-active-run-card"' : `data-failed-run-id="${run.id}"`}
         onclick="${clickAttr}" title="${isError ? "点击查看失败步骤与完整日志" : "点击查看实时推演进度与日志"}">
      <div class="pred-fill-layer" style="height:${pct}%;"></div>
      <div class="pred-run-fg">
        <div class="pred-run-top">
          <span class="pred-run-badge">
            <span class="pred-orbit-dot"></span>
            <span>${isError ? "推演中断" : isDone ? "推演完成" : "推演中"}</span>
          </span>
          ${dismissBtn}
        </div>
        <div class="pred-run-center">
          <div class="pred-run-pct">${pct}%</div>
          <div class="pred-run-stage">${esc(stageLabel)}</div>
          <div class="pred-run-sub">${esc(subTxt)}</div>
        </div>
        <div class="pred-run-hint">${isError ? "点击查看失败日志" : "点击查看实时进展"}</div>
      </div>
    </div>
  `;
}

function updateActiveDebateCardInPlace() {
  const run = state.activeDebate;
  if (!run || run.symbol !== state.selectedSymbol) return;
  const cardEl = document.getElementById("pred-active-run-card");
  if (!cardEl) {
    renderStockPredictionsUI();
    return;
  }
  const pct = Math.max(4, Math.min(100, Math.round(run.displayPct ?? run.pct ?? 4)));
  const isError = run.status === "FAILED";
  const isDone = run.status === "COMPLETED";
  cardEl.classList.toggle("is-error", isError);
  cardEl.classList.toggle("is-done", isDone);
  cardEl.classList.toggle("done-bullish", isDone && run.doneTone === "bullish");
  cardEl.classList.toggle("done-bearish", isDone && run.doneTone === "bearish");
  cardEl.classList.toggle("done-neutral", isDone && run.doneTone === "neutral");

  const fillEl = cardEl.querySelector(".pred-fill-layer");
  if (fillEl) fillEl.style.height = `${pct}%`;
  const pctEl = cardEl.querySelector(".pred-run-pct");
  if (pctEl) pctEl.textContent = `${pct}%`;
  const stageEl = cardEl.querySelector(".pred-run-stage");
  if (stageEl) stageEl.textContent = run.label || (isError ? "推演中断" : "推演中");
  const subEl = cardEl.querySelector(".pred-run-sub");
  if (subEl) {
    subEl.textContent = isError
      ? (run.errorMessage || "点击查看详细报错日志")
      : `已用时 ${fmtElapsedClock(run.startedAtMs)}`;
  }
  const badgeSpan = cardEl.querySelector(".pred-run-badge span:last-child");
  if (badgeSpan) badgeSpan.textContent = isError ? "推演中断" : isDone ? "推演完成" : "推演中";
  const hintEl = cardEl.querySelector(".pred-run-hint");
  if (hintEl) hintEl.textContent = isError ? "点击查看失败日志" : "点击查看实时进展";

  if (isError && !cardEl.querySelector(".pred-run-dismiss")) {
    const topEl = cardEl.querySelector(".pred-run-top");
    if (topEl) {
      const btnHtml = run.runId
        ? `<button type="button" class="pred-run-dismiss" title="移除此异常记录" onclick="event.stopPropagation(); dismissDebateRun(${run.runId})">✕</button>`
        : `<button type="button" class="pred-run-dismiss" title="关闭" onclick="event.stopPropagation(); dismissActiveDebateCard()">✕</button>`;
      topEl.insertAdjacentHTML("beforeend", btnHtml);
    }
  }
}

let _predGridResizeBound = false;
let _lastComputedDeckLayoutKey = "";

function _bindPredGridResizeOnce() {
  if (_predGridResizeBound || typeof ResizeObserver === "undefined") return;
  const gridEl = document.getElementById("stock-prediction-grid");
  if (!gridEl) return;
  _predGridResizeBound = true;
  let rafId = null;
  const ro = new ResizeObserver(() => {
    if (rafId) cancelAnimationFrame(rafId);
    rafId = requestAnimationFrame(() => {
      const isPhone = window.matchMedia("(max-width: 560px)").matches;
      const w = gridEl.clientWidth || 0;
      if (!w) return;
      const slots = isPhone ? 2 : Math.max(1, Math.floor((w - 174) / 191));
      const key = `${isPhone ? "m" : "d"}:${slots}`;
      if (_lastComputedDeckLayoutKey && _lastComputedDeckLayoutKey !== key) {
        renderStockPredictionsUI();
      }
      _lastComputedDeckLayoutKey = key;
    });
  });
  ro.observe(gridEl);
}

function getEffectiveStockPredictions(symbol, rawItems) {
  return Array.isArray(rawItems) ? rawItems.slice() : [];
}

const MAX_WEEK_STACK_LAYERS = 2;
const STACK_REST_STEP_PX = 5;

function _computeStackVisibleWindow(items, activeIdx) {
  if (items.length <= 1) return items.slice();
  const nextIdx = (activeIdx + 1) % items.length;
  return [items[activeIdx], items[nextIdx]];
}

function _buildWeekDossiers(symbol) {
  const effectiveItems = getEffectiveStockPredictions(symbol, state.stockPredictions || []);
  const dossierMap = new Map();
  for (const p of effectiveItems) {
    const wkKey = p.iso_week || p.week_label || `id_${p.root_id || p.id}`;
    if (!dossierMap.has(wkKey)) {
      dossierMap.set(wkKey, { wkKey, items: [p], reviewed: (p.review_count || 0) > 0 });
    } else {
      const g = dossierMap.get(wkKey);
      g.items.push(p);
      if ((p.review_count || 0) > 0) g.reviewed = true;
    }
  }
  const dossiers = Array.from(dossierMap.values());
  for (const g of dossiers) {
    g.items.sort((a, b) => ((b.version || 1) - (a.version || 1)) || (Math.abs(b.id) - Math.abs(a.id)));
  }
  return dossiers;
}

function _buildSingleHistoryCardHtml(p, g, { isStacked = false, depth = 0 } = {}) {
  const iconCheck = `<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="22 12 18 12 15 21 9 3 6 12 2 12"/></svg>`;
  const iconRevise = `<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="23 4 23 10 17 10"/><path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10"/></svg>`;
  const iconReview = `<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="8" y="2" width="8" height="4" rx="1"/><path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2"/><path d="m9 14 2 2 4-4"/></svg>`;
  const iconTrash = `<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="3 6 5 6 21 6"/><path d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"/><path d="M10 11v6"/><path d="M14 11v6"/></svg>`;

  const timeShort = (p.created_at || "").replace("T", " ").slice(5, 16);
  const wkShort = p.iso_week || "";
  const verNum = p.version || 1;
  const revTag = g.reviewed ? " · 已复盘" : "";
  const rangeStr = (p.expected_low_pct != null && p.expected_high_pct != null)
    ? `${fmtPct(p.expected_low_pct)} ~ ${fmtPct(p.expected_high_pct)}`
    : "--";
  const supStr = p.support_price != null ? `¥${fmtPrice(p.support_price)}` : "--";
  const resStr = p.resistance_price != null ? `¥${fmtPrice(p.resistance_price)}` : "--";
  const pl = p?.arbiter?.payoff_ledger || p?.judge_r2?.payoff_ledger || null;
  const rawEr = p?.expected_return_pct ?? pl?.expected_return_pct;
  const rawPr = p?.payoff_asymmetry_ratio ?? pl?.payoff_asymmetry_ratio;
  const erVal = rawEr != null && Number.isFinite(Number(rawEr)) ? Number(rawEr) : null;
  const prVal = rawPr != null && Number.isFinite(Number(rawPr)) ? Number(rawPr) : null;
  const erStr = erVal != null ? fmtPct(erVal) : "--";
  const erCls = erVal == null ? "muted" : (erVal > 0.15 ? "up" : erVal < -0.15 ? "down" : "");
  const prStr = prVal != null ? `${prVal.toFixed(2)}x` : "--";
  const prCls = prVal == null ? "muted" : (prVal >= 1.25 ? "up" : prVal <= 0.8 ? "down" : "");

  const mw = state.midweekChecks[p.id] || null;
  const mwTargetId = mw?.targetPredId || p.id;
  const isChecking = mw?.status === "running";
  const isCheckDone = mw?.status === "done";
  const isCheckErr = mw?.status === "error";

  const wr = _getWeeklyReviewTaskState(p, g?.items);
  const wrTargetId = wr?.targetPredId || p.id;
  const isReviewing = wr?.status === "running";
  const isReviewDone = wr?.status === "done";
  const isReviewErr = wr?.status === "error";

  let cardStateCls = "";
  let fxHtml = "";
  let footerHtml = `
        <div class="pred-card-footer">
          <button type="button" class="pred-icon-btn" data-tip="周中快检" aria-label="周中快检" onclick="event.stopPropagation(); triggerMidweekCheck(${p.id})">${iconCheck}</button>
          <button type="button" class="pred-icon-btn warn" data-tip="更新推演" aria-label="更新本周推演" onclick="event.stopPropagation(); triggerUpdateWeekDebate()">${iconRevise}</button>
          <button type="button" class="pred-icon-btn" data-tip="周末复盘" aria-label="本周全轨迹复盘" onclick="event.stopPropagation(); triggerWeeklyReview(${p.id})">${iconReview}</button>
        </div>`;

  if (isReviewing) {
    cardStateCls = " is-checking";
    fxHtml = `
      <div class="pred-check-fx" aria-hidden="true">
        <div class="pred-check-beam"></div>
      </div>`;
    footerHtml = `
        <div class="pred-card-footer pred-check-footer is-running" onclick="event.stopPropagation()">
          <span class="pred-check-status">
            <span class="pred-check-pulse-icon">${iconReview}</span>
            <span>周末复盘中...</span>
          </span>
        </div>`;
  } else if (isChecking) {
    cardStateCls = " is-checking";
    fxHtml = `
      <div class="pred-check-fx" aria-hidden="true">
        <div class="pred-check-beam"></div>
      </div>`;
    footerHtml = `
        <div class="pred-card-footer pred-check-footer is-running" onclick="event.stopPropagation()">
          <span class="pred-check-status">
            <span class="pred-check-pulse-icon">${iconCheck}</span>
            <span>周中快检中...</span>
          </span>
        </div>`;
  } else if (isReviewDone) {
    const rv = wr.review || {};
    const dHit = Boolean(rv.direction_hit);
    const rHit = Boolean(rv.range_hit);
    const whipsaw = Boolean(rv.analytics?.path_audit?.stop_whipsaw_risk);
    const revTone = whipsaw ? "warn" : dHit ? "ok" : "warn";
    const revLabel =
      whipsaw && dHit
        ? "复盘·中途洗盘"
        : dHit && rHit
        ? "复盘·双命中"
        : dHit
        ? "复盘·方向命中"
        : rHit
        ? "复盘·区间命中"
        : "复盘·已完成";
    const alphaPart = rv.alpha_pct != null ? ` · Alpha ${fmtPct(rv.alpha_pct)}` : "";
    const revTip = `实盘 ${fmtPct(rv.actual_pct)}${alphaPart} · 评分 ${Math.round(rv.bull_score || 0)}/${Math.round(rv.bear_score || 0)}/${Math.round(rv.judge_score || 0)}`;
    cardStateCls = ` has-check-result tone-${revTone}`;
    footerHtml = `
        <div class="pred-card-footer pred-check-footer is-done tone-${revTone}" onclick="event.stopPropagation()" title="${esc(revTip)}">
          <span class="pred-check-result-tag">
            <span class="pred-check-dot"></span>
            <span>${esc(revLabel)}</span>
          </span>
          <div class="pred-check-actions">
            <button type="button" class="pred-check-view-btn" onclick="event.stopPropagation(); viewWeeklyReviewResult(${wrTargetId})">查看</button>
            <button type="button" class="pred-check-dismiss-btn" title="收起" aria-label="收起复盘提示" onclick="event.stopPropagation(); dismissWeeklyReviewState(${wrTargetId})">✕</button>
          </div>
        </div>`;
  } else if (isReviewErr) {
    const errMsg = wr.errorMessage || "周末复盘失败";
    const isPremature = /尚未收盘|尚未结束/.test(errMsg);
    cardStateCls = " has-check-result tone-danger";
    footerHtml = `
        <div class="pred-card-footer pred-check-footer is-done tone-danger" onclick="event.stopPropagation()" title="${esc(errMsg)}">
          <span class="pred-check-result-tag">
            <span class="pred-check-dot"></span>
            <span>${isPremature ? "尚未收盘" : "复盘失败"}</span>
          </span>
          <div class="pred-check-actions">
            ${isPremature ? "" : `<button type="button" class="pred-check-view-btn" onclick="event.stopPropagation(); triggerWeeklyReview(${wrTargetId})">重试</button>`}
            <button type="button" class="pred-check-dismiss-btn" title="收起" aria-label="收起提示" onclick="event.stopPropagation(); dismissWeeklyReviewState(${wrTargetId})">✕</button>
          </div>
        </div>`;
  } else if (isCheckDone) {
    const sev = String(mw.check?.severity || "NORMAL").toUpperCase();
    const recRev = Boolean(mw.check?.recommend_revision);
    const sevTone = sev === "BLACK_SWAN" ? "danger" : (sev === "WARNING" || recRev) ? "warn" : "ok";
    const sevLabel = sev === "BLACK_SWAN" ? "快检·黑天鹅" : sev === "WARNING" ? "快检·预警" : recRev ? "快检·需关注" : "快检·正常";
    const ag = mw.check?.action_guide;
    const cardTip = ag?.label
      ? `【${ag.label}】${ag.detail || ""}\n${mw.check?.summary || ""}`.trim()
      : (mw.check?.summary || "周中快检已完成");
    cardStateCls = ` has-check-result tone-${sevTone}`;
    footerHtml = `
        <div class="pred-card-footer pred-check-footer is-done tone-${sevTone}" onclick="event.stopPropagation()" title="${esc(cardTip)}">
          <span class="pred-check-result-tag">
            <span class="pred-check-dot"></span>
            <span>${esc(sevLabel)}</span>
          </span>
          <div class="pred-check-actions">
            <button type="button" class="pred-check-view-btn" onclick="event.stopPropagation(); viewMidweekCheckResult(${mwTargetId})">查看</button>
            <button type="button" class="pred-check-dismiss-btn" title="收起" aria-label="收起快检结果" onclick="event.stopPropagation(); dismissMidweekCheckState(${mwTargetId})">✕</button>
          </div>
        </div>`;
  } else if (isCheckErr) {
    cardStateCls = " has-check-result tone-danger";
    footerHtml = `
        <div class="pred-card-footer pred-check-footer is-done tone-danger" onclick="event.stopPropagation()" title="${esc(mw.errorMessage || "周中快检失败")}">
          <span class="pred-check-result-tag">
            <span class="pred-check-dot"></span>
            <span>快检失败</span>
          </span>
          <div class="pred-check-actions">
            <button type="button" class="pred-check-view-btn" onclick="event.stopPropagation(); triggerMidweekCheck(${mwTargetId})">重试</button>
            <button type="button" class="pred-check-dismiss-btn" title="收起" aria-label="收起提示" onclick="event.stopPropagation(); dismissMidweekCheckState(${mwTargetId})">✕</button>
          </div>
        </div>`;
  }

  const wkKeySafe = esc(g.wkKey).replace(/'/g, "\\'");
  const cardTitle = depth === 0 ? "点击查看完整推演报告" : `点击切换查看 v${verNum}`;
  const subTimeLine = `${esc(wkShort || timeShort || "--")}${p.confidence != null ? ` · ${p.confidence}%` : ""}${esc(revTag)}`;

  return `
    <div class="pred-card pred-history-card${cardStateCls}${isStacked ? " in-stack" : ""}"
         data-pred-id="${p.id}"
         ${isStacked ? `data-stack-depth="${depth}"` : ""}
         onclick="handleHistoryCardClick(event, '${wkKeySafe}', ${p.id})"
         title="${cardTitle}">
      ${fxHtml}
      <div class="pred-card-banner ${ratingClass(p.lights_rating)}">
        <div class="pred-card-head">
          <span class="pred-banner-verdict">${esc(p.lights_rating || "--")}</span>
          <span class="pred-ver-badge">v${verNum}</span>
        </div>
        <div class="pred-card-time-row">
          <span class="pred-card-time">${subTimeLine}</span>
        </div>
      </div>

      <div class="pred-card-content">
        <div class="pred-card-range-box">
          <span class="k">预估区间</span>
          <span class="v">${esc(rangeStr)}</span>
        </div>

        <div class="pred-card-levels">
          <div class="pred-level-row">
            <span class="k">压力位</span>
            <span class="v up">${esc(resStr)}</span>
          </div>
          <div class="pred-level-row">
            <span class="k">支撑位</span>
            <span class="v down">${esc(supStr)}</span>
          </div>
          <div class="pred-level-row">
            <span class="v ${erCls}">${esc(erStr)}</span>
            <span class="v ${prCls}">${esc(prStr)}</span>
          </div>
        </div>

        ${footerHtml}
      </div>
    </div>
  `;
}

function renderStockPredictionsUI() {
  _bindPredGridResizeOnce();
  const gridEl = document.getElementById("stock-prediction-grid");
  if (!gridEl) return;

  // Sync launch card spinning state (only show status text during pre-check; hide once debate enters running stage)
  const launchCard = document.getElementById("pred-launch-card");
  const launchStatus = document.getElementById("pred-launch-status");
  if (launchCard) launchCard.classList.toggle("running", !!(state.debateRunning || _checkingDataHealth));
  if (launchStatus) {
    if (_checkingDataHealth && !state.debateRunning) {
      launchStatus.textContent = "检测接口...";
      launchStatus.style.display = "inline";
    } else {
      launchStatus.textContent = "";
      launchStatus.style.display = "none";
    }
  }

  // Preserve the leftmost launch card; refresh running, failed, and historical cards/stacks
  gridEl.querySelectorAll(".pred-running-card, .pred-history-card, .pred-week-stack").forEach((el) => el.remove());

  const dynamicChunks = [];

  // 1. Live active run card (immediately to the right of the "+" card!)
  const activeRun = state.activeDebate;
  if (activeRun && activeRun.symbol === state.selectedSymbol) {
    dynamicChunks.push(buildRunningCardHtml(activeRun, true));
  }

  // 2. Persisted FAILED run cards from SQLite (deduped against activeRun)
  const failedRuns = (state.stockFailedRuns || []).filter(
    (r) => !(activeRun && activeRun.runId && Number(activeRun.runId) === Number(r.id))
  );
  for (const fr of failedRuns.slice(0, 3)) {
    dynamicChunks.push(buildRunningCardHtml(fr, false));
  }

  // 3. Completed historical prediction playing cards (max 2-card sequential stack per natural week; defaults to latest on refresh!)
  const dossiers = _buildWeekDossiers(state.selectedSymbol || "");

  for (const g of dossiers) {
    if (g.items.length === 1) {
      dynamicChunks.push(_buildSingleHistoryCardHtml(g.items[0], g, { isStacked: false, depth: 0 }));
      continue;
    }
    const selKey = `${state.selectedSymbol || ""}::${g.wkKey}`;
    const chosenId = state.activeWeekStackId[selKey];
    let activeIdx = chosenId != null ? g.items.findIndex((x) => Number(x.id) === Number(chosenId)) : 0;
    if (activeIdx < 0) activeIdx = 0;

    const ordered = _computeStackVisibleWindow(g.items, activeIdx);
    const extraWidth = (ordered.length - 1) * STACK_REST_STEP_PX;

    const cardsHtml = ordered
      .map((item, depth) => _buildSingleHistoryCardHtml(item, g, { isStacked: true, depth }))
      .join("");
    dynamicChunks.push(`
      <div class="pred-week-stack" data-week-key="${esc(g.wkKey)}" data-stack-count="2" data-total-versions="${g.items.length}" style="--stack-extra:${extraWidth}px;">
        ${cardsHtml}
      </div>
    `);
  }

  // 4. Single-row pagination (never wraps to multiple rows)
  const isPhone = typeof window !== "undefined" && window.matchMedia("(max-width: 560px)").matches;
  const gridW = gridEl.clientWidth || gridEl.parentElement?.clientWidth || 980;
  let totalPages = 1;
  let page = 0;
  let visibleChunks = dynamicChunks;

  if (isPhone) {
    _lastComputedDeckLayoutKey = "m:2";
    totalPages = dynamicChunks.length <= 1 ? 1 : 1 + Math.ceil((dynamicChunks.length - 1) / 2);
    page = Math.max(0, Math.min(totalPages - 1, state.predDeckPage || 0));
    state.predDeckPage = page;
    if (launchCard) launchCard.style.display = page === 0 ? "" : "none";
    if (page === 0) {
      visibleChunks = dynamicChunks.slice(0, 1);
    } else {
      const start = 1 + (page - 1) * 2;
      visibleChunks = dynamicChunks.slice(start, start + 2);
    }
  } else {
    if (launchCard) launchCard.style.display = "";
    const perPage = Math.max(1, Math.floor((gridW - 174) / 191));
    _lastComputedDeckLayoutKey = `d:${perPage}`;
    totalPages = Math.max(1, Math.ceil(dynamicChunks.length / perPage));
    page = Math.max(0, Math.min(totalPages - 1, state.predDeckPage || 0));
    state.predDeckPage = page;
    visibleChunks = dynamicChunks.slice(page * perPage, (page + 1) * perPage);
  }

  const pagerEl = document.getElementById("pred-deck-pager");
  if (pagerEl) {
    if (totalPages > 1) {
      pagerEl.style.display = "inline-flex";
      pagerEl.innerHTML = `
        <span class="pred-pager-count">${page + 1} / ${totalPages}</span>
        <button type="button" class="pred-pager-btn" ${page <= 0 ? "disabled" : ""} onclick="switchPredDeckPage(${page - 1})" aria-label="上一页" title="上一页">
          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="15 18 9 12 15 6"/></svg>
        </button>
        <button type="button" class="pred-pager-btn" ${page >= totalPages - 1 ? "disabled" : ""} onclick="switchPredDeckPage(${page + 1})" aria-label="下一页" title="下一页">
          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="9 18 15 12 9 6"/></svg>
        </button>
      `;
    } else {
      pagerEl.style.display = "none";
      pagerEl.innerHTML = "";
    }
  }

  const slideDir = state.predDeckPageDir || 0;
  state.predDeckPageDir = 0;

  if (visibleChunks.length) {
    gridEl.insertAdjacentHTML("beforeend", visibleChunks.join(""));
    if (slideDir !== 0 && typeof Element.prototype.animate === "function") {
      const shiftX = slideDir > 0 ? 18 : -18;
      gridEl.querySelectorAll(".pred-running-card, .pred-history-card:not(.in-stack), .pred-week-stack").forEach((el) => {
        el.animate(
          [
            { opacity: 0.25, transform: `translate3d(${shiftX}px, 0, 0)` },
            { opacity: 1, transform: "translate3d(0, 0, 0)" },
          ],
          { duration: 220, easing: "cubic-bezier(0.22, 1, 0.36, 1)" }
        );
      });
    }
  }
}

window.switchPredDeckPage = function (nextPage) {
  const cur = state.predDeckPage || 0;
  if (nextPage === cur || nextPage < 0) return;
  state.predDeckPageDir = nextPage > cur ? 1 : -1;
  state.predDeckPage = nextPage;
  renderStockPredictionsUI();
};

window.handleHistoryCardClick = function (evt, wkKey, predId) {
  const cardEl = evt.currentTarget;
  if (cardEl && cardEl.classList.contains("in-stack")) {
    const depth = Number(cardEl.dataset.stackDepth || 0);
    if (depth > 0) {
      evt.stopPropagation();
      window.selectWeekStackVersion(wkKey, predId);
      return;
    }
  }
  window.openPredictionReport(predId);
};

window.selectWeekStackVersion = function (wkKey, predId) {
  const sym = state.selectedSymbol || "";
  const selKey = `${sym}::${wkKey}`;
  state.activeWeekStackId[selKey] = Number(predId);

  const dossiers = _buildWeekDossiers(sym);
  const g = dossiers.find((d) => d.wkKey === wkKey);
  const target = g?.items.find((x) => Number(x.id) === Number(predId));
  // Only update chart Support/Resistance lines when switching versions of the CURRENT (latest) week!
  const isCurrentWeek = dossiers.length > 0 && dossiers[0].wkKey === wkKey;
  if (target && isCurrentWeek) {
    state.chartPrediction = target;
    klineChart.setPrediction(target);
  }
  if (!g) {
    renderStockPredictionsUI();
    return;
  }

  const gridEl = document.getElementById("stock-prediction-grid");
  const stackEl = gridEl
    ? Array.from(gridEl.querySelectorAll(".pred-week-stack")).find((el) => el.dataset.weekKey === wkKey)
    : null;
  if (!stackEl) {
    renderStockPredictionsUI();
    return;
  }

  const activeIdx = g.items.findIndex((x) => Number(x.id) === Number(predId));
  if (activeIdx < 0) return;
  const [newActiveItem, newNextItem] = _computeStackVisibleWindow(g.items, activeIdx);

  // Clean up any mid-flight retiring cards & snapshot live transforms
  clearTimeout(stackEl._zTimer);
  stackEl.querySelectorAll(".pred-history-card.is-retiring").forEach((el) => el.remove());

  const prevTopEl = stackEl.querySelector('.pred-history-card.in-stack[data-stack-depth="0"]');
  const targetEl = stackEl.querySelector(`.pred-history-card.in-stack[data-pred-id="${predId}"]`);
  if (!prevTopEl || !targetEl || prevTopEl === targetEl) {
    renderStockPredictionsUI();
    return;
  }

  const oldTopBeforeTf = (() => {
    const tf = getComputedStyle(prevTopEl).transform;
    prevTopEl.getAnimations().forEach((a) => a.cancel());
    prevTopEl.style.zIndex = "";
    return tf === "none" ? "translate3d(0, 0, 0)" : tf;
  })();
  const newTopBeforeTf = (() => {
    const tf = getComputedStyle(targetEl).transform;
    targetEl.getAnimations().forEach((a) => a.cancel());
    targetEl.style.zIndex = "";
    return tf === "none" ? "translate3d(5px, -3px, 0)" : tf;
  })();

  const prevTopId = Number(prevTopEl.dataset.predId);
  const isTwoCardLoop = Number(newNextItem.id) === prevTopId;

  stackEl.classList.add("is-measuring");

  let nextBackEl = null;
  if (isTwoCardLoop) {
    // Exact 2 versions: v2 <-> v1 simply swap depth 0 and depth 1
    targetEl.dataset.stackDepth = "0";
    targetEl.title = "点击查看完整推演报告";
    prevTopEl.dataset.stackDepth = "1";
    prevTopEl.title = `点击切换查看 v${newNextItem.version || 1}`;
    nextBackEl = prevTopEl;
  } else {
    // 3+ versions (e.g. v5->v4->v3...): old front tucks out behind, newNextItem emerges at depth 1
    prevTopEl.removeAttribute("data-stack-depth");
    prevTopEl.classList.add("is-retiring");
    targetEl.dataset.stackDepth = "0";
    targetEl.title = "点击查看完整推演报告";

    const wrap = document.createElement("div");
    wrap.innerHTML = _buildSingleHistoryCardHtml(newNextItem, g, { isStacked: true, depth: 1 }).trim();
    nextBackEl = wrap.firstElementChild;
    stackEl.appendChild(nextBackEl);
  }

  void stackEl.offsetWidth;
  const newTopAfterTf = (() => {
    const tf = getComputedStyle(targetEl).transform;
    return tf === "none" ? "translate3d(0, 0, 0)" : tf;
  })();
  const nextBackAfterTf = (() => {
    const tf = nextBackEl ? getComputedStyle(nextBackEl).transform : "none";
    return tf === "none" ? "translate3d(5px, -3px, 0)" : tf;
  })();

  stackEl.classList.remove("is-measuring");
  void stackEl.offsetWidth;

  if (typeof Element.prototype.animate === "function") {
    const DURATION = 380;
    const EASING = "cubic-bezier(0.22, 1, 0.36, 1)";

    if (isTwoCardLoop) {
      prevTopEl.style.zIndex = "15";
      targetEl.style.zIndex = "8";
      stackEl._zTimer = setTimeout(() => {
        targetEl.style.zIndex = "16";
        prevTopEl.style.zIndex = "7";
      }, 155);

      const oldAnim = prevTopEl.animate(
        [
          { transform: oldTopBeforeTf },
          { transform: "translate3d(-32px, 5px, 0) rotate(-9.5deg) scale(0.97)", offset: 0.42 },
          { transform: nextBackAfterTf },
        ],
        { duration: DURATION, easing: EASING }
      );
      oldAnim.onfinish = () => {
        prevTopEl.style.zIndex = "";
      };
    } else {
      prevTopEl.style.zIndex = "15";
      targetEl.style.zIndex = "8";
      if (nextBackEl) nextBackEl.style.zIndex = "6";

      stackEl._zTimer = setTimeout(() => {
        targetEl.style.zIndex = "16";
        prevTopEl.style.zIndex = "5";
      }, 155);

      const retireAnim = prevTopEl.animate(
        [
          { transform: oldTopBeforeTf, opacity: 1 },
          { transform: "translate3d(-32px, 5px, 0) rotate(-9.5deg) scale(0.97)", opacity: 1, offset: 0.42 },
          { transform: "translate3d(0px, 2px, 0) rotate(0deg) scale(0.94)", opacity: 0 },
        ],
        { duration: DURATION, easing: EASING }
      );
      retireAnim.onfinish = () => prevTopEl.remove();
      retireAnim.oncancel = () => prevTopEl.remove();

      if (nextBackEl) {
        const emergeAnim = nextBackEl.animate(
          [
            { transform: "translate3d(0px, 2px, 0) rotate(0deg) scale(0.95)", opacity: 0 },
            { transform: "translate3d(4px, 1px, 0) rotate(1.4deg) scale(0.97)", opacity: 0.45, offset: 0.38 },
            { transform: nextBackAfterTf, opacity: 1 },
          ],
          { duration: DURATION, easing: EASING }
        );
        emergeAnim.onfinish = () => {
          nextBackEl.style.zIndex = "";
        };
      }
    }

    const promoteAnim = targetEl.animate(
      [
        { transform: newTopBeforeTf },
        { transform: "translate3d(24px, -11px, 0) rotate(3.8deg) scale(1.015)", offset: 0.42 },
        { transform: newTopAfterTf },
      ],
      { duration: DURATION, easing: EASING }
    );
    promoteAnim.onfinish = () => {
      targetEl.style.zIndex = "";
    };
  } else if (!isTwoCardLoop) {
    prevTopEl.remove();
  }
};

function saveDetailScrollIfVisible() {
  const detailView = document.getElementById("stock-detail-content");
  const canvas = document.querySelector(".detail-canvas");
  if (detailView && detailView.style.display !== "none" && canvas) {
    state.detailScrollTop = canvas.scrollTop;
  }
}

function closePredictionReportView({ fromPopState = false } = {}) {
  state.viewingLiveDebate = null;
  const canvas = document.querySelector(".detail-canvas");
  if (canvas && canvas._edScrollSpy) {
    canvas.removeEventListener("scroll", canvas._edScrollSpy);
    canvas._edScrollSpy = null;
  }
  const reportView = document.getElementById("prediction-report-view");
  const detailView = document.getElementById("stock-detail-content");
  if (reportView) reportView.style.display = "none";
  if (detailView && state.selectedSymbol) detailView.style.display = "block";
  const targetScroll = state.detailScrollTop || 0;
  if (canvas) {
    canvas.scrollTop = targetScroll;
    requestAnimationFrame(() => {
      canvas.scrollTop = targetScroll;
      if (typeof klineChart !== "undefined" && klineChart.resize) klineChart.resize();
    });
  }
  if (isMobileViewport() && !fromPopState && window.history.state?.loView === "report") {
    try {
      window.history.back();
    } catch (_) {}
  }
}

function renderLiveDebateView(run, isLiveActive = false) {
  const reportView = document.getElementById("prediction-report-view");
  const detailView = document.getElementById("stock-detail-content");
  const titleEl = document.getElementById("report-page-title");
  const metaEl = document.getElementById("report-page-meta");
  const actionsEl = document.getElementById("report-page-actions");
  const bodyEl = document.getElementById("prediction-report-body");
  if (!reportView || !bodyEl || !run) return;

  const isError = run.status === "FAILED";
  const isDone = run.status === "COMPLETED";
  const pct = Math.max(4, Math.min(100, Math.round(run.displayPct ?? run.progress_pct ?? run.pct ?? 4)));
  const stockName = run.stockName || run.stock_name || run.symbol;
  const runId = run.runId || run.id;
  const logs = run.logs || [];
  const errMsg = run.errorMessage || run.error_message || "";
  const errTb = run.errorTraceback || run.error_traceback || "";

  if (titleEl) {
    titleEl.textContent = `${stockName} (${run.symbol}) · ${isLiveActive && !isError && !isDone ? "实时推演进度" : `推演日志${runId ? ` #${runId}` : ""}`}`;
  }
  if (metaEl) {
    if (isLiveActive && !isError && !isDone) {
      metaEl.textContent = `正在执行：${run.label || "推演中"} · 已用时 ${fmtElapsedClock(run.startedAtMs)}`;
    } else if (isError) {
      const t0 = String(run.started_at || "").replace("T", " ").slice(0, 19);
      metaEl.textContent = `推演中断于 ${pct}% (${run.label || run.step_label || "--"})${t0 ? ` · 启动时间 ${t0}` : ""}`;
    } else {
      metaEl.textContent = `已完成 · 进度 100%`;
    }
  }
  if (actionsEl) {
    const iconExport = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>`;
    if (isError) {
      const iconRetry = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><polyline points="21 3 21 9 15 9"/></svg>`;
      const iconTrash = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="3 6 5 6 21 6"/><path d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"/><path d="M10 11v6"/><path d="M14 11v6"/></svg>`;
      actionsEl.innerHTML = `
        ${runId ? `<button type="button" class="circle-icon-btn" data-tip="导出日志 MD" aria-label="导出日志 Markdown" onclick="exportRunLogMarkdown(${runId})">${iconExport}</button>` : ""}
        <button type="button" class="circle-icon-btn" data-tip="重新推演" aria-label="重新推演" onclick="retryFromLiveView()">${iconRetry}</button>
        ${runId ? `<button type="button" class="circle-icon-btn warn" data-tip="删除记录" aria-label="删除记录" onclick="dismissDebateRun(${runId}, true)">${iconTrash}</button>` : ""}
      `;
    } else if (runId) {
      actionsEl.innerHTML = `<button type="button" class="circle-icon-btn" data-tip="导出日志 MD" aria-label="导出日志 Markdown" onclick="exportRunLogMarkdown(${runId})">${iconExport}</button>`;
    } else {
      actionsEl.innerHTML = "";
    }
  }

  const isLegacyRun = logs.some((lg) => lg.step === "round1_research" || lg.step === "judge_r1");
  const milestones = isLegacyRun
    ? [
        { name: "数据检索", minPct: 12, donePct: 33 },
        { name: "环境校验", minPct: 34, donePct: 48 },
        { name: "首轮辩论", minPct: 49, donePct: 69 },
        { name: "二轮质证", minPct: 70, donePct: 93 },
        { name: "终审落槌", minPct: 94, donePct: 100 },
      ]
    : [
        { name: "数据采集", minPct: 12, donePct: 33 },
        { name: "先验锚定", minPct: 34, donePct: 42 },
        { name: "全景立论", minPct: 43, donePct: 62 },
        { name: "满血压测", minPct: 63, donePct: 82 },
        { name: "贝叶斯终裁", minPct: 83, donePct: 100 },
      ];

  const msHtml = milestones
    .map((m) => {
      let cls = "";
      let glyph = "○";
      if (pct >= m.donePct && (!isError || pct > m.donePct)) {
        cls = "done";
        glyph = "✓";
      } else if (pct >= m.minPct) {
        cls = isError ? "failed" : "active";
        glyph = isError ? "✕" : "●";
      }
      return `<div class="live-ms ${cls}"><span>${glyph}</span><span>${m.name}</span></div>`;
    })
    .join("");

  const logsHtml = logs.length
    ? logs
        .map((lg, idx) => {
          const isErrItem = lg.step === "error";
          const isDoneItem = lg.step === "done";
          const isCurrent = isLiveActive && !isError && !isDone && idx === logs.length - 1;
          const tsShort = String(lg.ts || "").replace("T", " ").slice(11, 19) || "--:--:--";
          const dot = isErrItem
            ? `<span style="color:#f87171;">✕</span>`
            : isDoneItem
            ? `<span style="color:#6ee7b7;">✓</span>`
            : isCurrent
            ? `<span class="pred-orbit-dot" style="margin-top:5px;"></span>`
            : `<span style="color:#6ee7b7;">✓</span>`;
          return `
            <div class="live-log-item ${isErrItem ? "is-error" : ""} ${isDoneItem ? "is-done" : ""}">
              ${dot}
              <span class="live-log-ts">${esc(tsShort)}</span>
              ${lg.pct != null ? `<span class="live-log-pct">${lg.pct}%</span>` : ""}
              <span style="flex:1;">${esc(lg.message || lg.label || "")}</span>
            </div>
          `;
        })
        .join("")
    : `<div class="muted small">等待任务日志写入...</div>`;

  // Optional live intermediate preview when Thesis / Stress-Tester / Arbiter (or legacy Round 1) finishes
  const inter = run.intermediate || {};
  let previewHtml = "";
  if (inter.thesis) {
    previewHtml += `
      <div class="inner-block" style="margin-top:14px;">
        <h4>已产出阶段成果 · 节点 2 全景立论（初判 ${esc(inter.thesis.primary_direction || "--")} · ${esc(String(inter.thesis.prior_confidence ?? "--"))}%）</h4>
        <div class="small" style="margin-top:4px; line-height:1.6;">${esc(inter.thesis.core_hypothesis || inter.thesis.thesis_narrative || "--")}</div>
      </div>
    `;
  }
  if (inter.stress_test) {
    const surv = inter.stress_test.survival || {};
    previewHtml += `
      <div class="inner-block" style="margin-top:10px;">
        <h4>已产出阶段成果 · 节点 3 满血极限压测（加权存活率 ${esc(String(surv.weighted_survival_pct ?? "--"))}%）</h4>
        <div class="small" style="margin-top:4px; line-height:1.6;">${esc(inter.stress_test.stress_headline || surv.human_interpretation || "--")}</div>
      </div>
    `;
  }
  if (inter.arbiter) {
    const pf = inter.arbiter.payoff_ledger || {};
    previewHtml += `
      <div class="inner-block" style="margin-top:10px;">
        <h4>已产出阶段成果 · 节点 4 贝叶斯终裁（${esc(inter.arbiter.lights_rating || "--")} · E[R] ${pf.expected_return_pct != null ? fmtPct(pf.expected_return_pct) : "--"}）</h4>
        <div class="small" style="margin-top:4px; line-height:1.6;">${esc(inter.arbiter.verdict_summary || "--")}</div>
      </div>
    `;
  }
  if (!inter.thesis && (inter.bull_r1 || inter.bear_r1)) {
    previewHtml += `
      <div class="inner-block" style="margin-top:14px;">
        <h4>已产出阶段成果 · 第 1 轮多空核心观点</h4>
        <div class="two-col">
          <div class="mini-metric"><div class="k up">多方核心论点</div><div class="small" style="margin-top:4px;">${esc(inter.bull_r1?.core_thesis || "--")}</div></div>
          <div class="mini-metric"><div class="k down">空方核心风控</div><div class="small" style="margin-top:4px;">${esc(inter.bear_r1?.core_thesis || "--")}</div></div>
        </div>
      </div>
    `;
  }
  if (!inter.stress_test && inter.judge_r1?.preliminary_observation) {
    previewHtml += `
      <div class="inner-block" style="margin-top:10px;">
        <h4>已产出阶段成果 · 裁判一审焦点</h4>
        <div class="small">${esc(inter.judge_r1.preliminary_observation)}</div>
      </div>
    `;
  }

  const errorBlockHtml = isError
    ? `
      <div class="live-traceback-box">
        <div style="font-weight:700; color:#fca5a5; font-size:13px;">失败原因：${esc(errMsg || "未知错误")}</div>
        ${
          errTb
            ? `<details style="margin-top:8px;">
                <summary class="muted small" style="cursor:pointer;">展开完整异常堆栈（已同步保存至 SQLite 与 data/debate_errors.log）</summary>
                <pre class="live-traceback-pre">${esc(errTb)}</pre>
              </details>`
            : ""
        }
      </div>
    `
    : "";

  const doneTone = run.doneTone || "neutral";
  const donePctColor = doneTone === "bullish" ? "#fda4af" : doneTone === "bearish" ? "#6ee7b7" : "#fcd34d";
  bodyEl.innerHTML = `
    <div class="live-progress-hero">
      <div class="live-bar-head">
        <span class="live-bar-stage">
          ${!isError && !isDone ? '<span class="pred-orbit-dot"></span>' : ""}
          <span>${esc(run.label || run.step_label || "推演进度")}</span>
        </span>
        <span class="live-bar-pct" style="${isError ? "color:#fca5a5;" : isDone ? `color:${donePctColor};` : ""}">${pct}%</span>
      </div>
      <div class="live-bar-track">
        <div class="live-bar-fill ${isError ? "is-error" : ""} ${isDone ? `is-done done-${doneTone}` : ""}" style="width:${pct}%;"></div>
      </div>
      <div class="live-milestones">${msHtml}</div>
      ${errorBlockHtml}
    </div>

    <div class="inner-block">
      <h4>完整推演过程日志（共 ${logs.length} 条）</h4>
      <div class="live-log-timeline">${logsHtml}</div>
    </div>
    ${previewHtml}
  `;

  if (detailView) detailView.style.display = "none";
  const wasReportHidden = reportView.style.display === "none";
  reportView.style.display = "block";
  if (wasReportHidden) notifyMobileReportOpened();
}

window.openActiveDebateView = function () {
  if (!state.activeDebate) return;
  saveDetailScrollIfVisible();
  state.viewingLiveDebate = "active";
  renderLiveDebateView(state.activeDebate, true);
  const canvas = document.querySelector(".detail-canvas");
  if (canvas) canvas.scrollTop = 0;
};

window.openSavedRunLogView = async function (runId) {
  try {
    saveDetailScrollIfVisible();
    const res = await api(`/api/debate/runs/${runId}`);
    state.viewingLiveDebate = { type: "saved", runId };
    renderLiveDebateView(res.run, false);
    const canvas = document.querySelector(".detail-canvas");
    if (canvas) canvas.scrollTop = 0;
  } catch (err) {
    showToast("加载推演日志失败：" + err.message);
  }
};

window.dismissActiveDebateCard = function () {
  if (state.activeDebate && state.activeDebate.status !== "RUNNING") {
    state.activeDebate = null;
    renderStockPredictionsUI();
  }
};

window.dismissDebateRun = async function (runId, closeView = false) {
  try {
    await api(`/api/debate/runs/${runId}`, { method: "DELETE" });
    state.stockFailedRuns = (state.stockFailedRuns || []).filter((r) => Number(r.id) !== Number(runId));
    if (state.selectedSymbol && state.localStockCache[state.selectedSymbol]) {
      state.localStockCache[state.selectedSymbol].failedRuns = state.stockFailedRuns;
      state.localStockCache[state.selectedSymbol].ts = Date.now();
    }
    if (state.activeDebate && Number(state.activeDebate.runId) === Number(runId)) {
      state.activeDebate = null;
    }
    if (closeView) closePredictionReportView();
    renderStockPredictionsUI();
  } catch (err) {
    showToast("删除日志失败：" + err.message);
  }
};

window.retryFromLiveView = function () {
  closePredictionReportView();
  startDebateForSelected();
};

async function _downloadMarkdownFromEndpoint(url, fallbackFilename) {
  const res = await fetch(apiUrl(url), { credentials: "same-origin" });
  if (_handleWebAuthExpired(res.status)) {
    throw new Error("门禁会话已过期，请重新验证");
  }
  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new Error(errText || `导出失败 (${res.status})`);
  }
  const mdText = await res.text();
  const headerName = res.headers.get("X-Export-Filename");
  const filename = headerName ? decodeURIComponent(headerName) : fallbackFilename;

  // Prefer native Windows Save-As dialog when running inside PyWebView desktop client
  if (window.pywebview?.api?.save_markdown) {
    const saved = await window.pywebview.api.save_markdown(filename, mdText);
    if (saved?.status === "ok") {
      showToast(`已导出：${saved.path}`);
    } else if (saved?.status === "error") {
      throw new Error(saved.error || "保存文件失败");
    }
    return;
  }

  // Fallback for regular web browser mode
  const blob = new Blob([mdText], { type: "text/markdown;charset=utf-8" });
  const blobUrl = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = blobUrl;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(blobUrl), 1500);
  showToast(`已下载：${filename}`);
}

window.exportPredictionMarkdown = async function (predId) {
  try {
    await _downloadMarkdownFromEndpoint(`/api/predictions/${predId}/export.md`, `prediction_${predId}.md`);
  } catch (err) {
    showToast("导出 Markdown 失败：" + err.message);
  }
};

window.exportRunLogMarkdown = async function (runId) {
  try {
    await _downloadMarkdownFromEndpoint(`/api/debate/runs/${runId}/export.md`, `debate_run_${runId}.md`);
  } catch (err) {
    showToast("导出日志失败：" + err.message);
  }
};

window.deletePrediction = async function (predId, fromReportView = false) {
  if (Number(predId) < 0) {
    showToast("这是 W49 五卡堆叠示例（不写入数据库，确认效果后可随时移除）");
    return;
  }
  const ok = await showConfirmDialog({
    title: "删除推演记录",
    message: "确定删除这条推演记录吗？删除后不可恢复。",
    confirmText: "确认删除",
    danger: true,
  });
  if (!ok) return;
  try {
    await api(`/api/predictions/${predId}`, { method: "DELETE" });
    invalidatePredictionDetailCache();
    state.stockPredictions = (state.stockPredictions || []).filter((x) => Number(x.id) !== Number(predId));
    for (const [k, v] of Object.entries(state.activeWeekStackId || {})) {
      if (Number(v) === Number(predId)) delete state.activeWeekStackId[k];
    }
    if (fromReportView) closePredictionReportView();

    if (state.stockPredictions.length) {
      try {
        const detail = await api(`/api/predictions/${state.stockPredictions[0].id}`);
        state.chartPrediction = detail.prediction;
        state.currentPrediction = detail.prediction;
      } catch (_) {
        state.chartPrediction = state.stockPredictions[0] || null;
        state.currentPrediction = state.chartPrediction;
      }
    } else {
      state.chartPrediction = null;
      state.currentPrediction = null;
    }
    klineChart.setPrediction(state.chartPrediction);
    renderStockPredictionsUI();
    await loadUsageSummary();
    if (state.selectedSymbol) {
      if (state.localStockCache[state.selectedSymbol]) {
        state.localStockCache[state.selectedSymbol].predictions = state.stockPredictions;
        state.localStockCache[state.selectedSymbol].ts = Date.now();
      }
      const sb = await api(`/api/reviews/scoreboard?symbol=${state.selectedSymbol}`).catch(() => null);
      if (sb) {
        state.stockScoreboard = sb;
        if (state.localStockCache[state.selectedSymbol]) {
          state.localStockCache[state.selectedSymbol].scoreboard = sb;
        }
        renderStockScoreboard(sb);
      }
    }
    showToast("推演记录已删除");
  } catch (err) {
    showToast("删除推演失败：" + err.message);
  }
};

function extractInlineEvidenceRefs(text) {
  const s = String(text || "");
  if (!s) return [];
  const found = [];
  const pushUnique = (tag) => {
    if (tag && !found.includes(tag)) found.push(tag);
  };
  const bracketRe = /\[([^\]]{2,32})\]/g;
  let bm;
  while ((bm = bracketRe.exec(s)) !== null) {
    const inner = bm[1].trim();
    if (/^追证\d+(?:[/、,]\d+)+$/.test(inner)) {
      const nums = inner.replace(/^追证/, "").split(/[/、,]/);
      nums.forEach((n) => pushUnique(`追证${n.trim()}`));
      continue;
    }
    if (/^压测新证\d+(?:[/、,]\d+)*$/.test(inner)) {
      const nums = inner.replace(/^压测新证/, "").split(/[/、,]/).filter(Boolean);
      nums.forEach((n) => pushUnique(`V${n.trim()}`));
      continue;
    }
    const parts = inner.split(/[/、,\s]+/);
    for (const part of parts) {
      const p = part.trim();
      if (/^(?:MEM\d+|[QTCFRMANWGVH]\d+|WEB\d+|追证\d+)$/.test(p)) {
        pushUnique(p);
      } else if (/^压测新证\d+$/.test(p)) {
        pushUnique(`V${p.replace(/^压测新证/, "")}`);
      }
    }
  }
  return found.slice(0, 10);
}

function stripDisclaimerNoise(text) {
  return String(text || "")
    .replace(/[（(]\s*仅供[^）)]*参考[^）)]*[）)]/g, "")
    .replace(/；?\s*仅供研究参考[，,]?不构成投资建议[。.]?/g, "")
    .trim();
}

function stripInlineRefBrackets(text) {
  return String(text || "")
    .replace(/\[(?:MEM\d+|[QTCFRMANWGVH]\d+|WEB\d+|(?:追证|压测新证)[\d/、,\s]+|[QTCFRMANWGVH]\d+(?:[/、,\s]+[QTCFRMANWGVH]\d+)+)\]/g, "")
    .replace(/\s{2,}/g, " ")
    .trim();
}

function expandBracketRefTokens(innerRaw) {
  const inner = String(innerRaw || "").trim();
  if (!inner) return null;
  if (/^追证\d+(?:[/、,\s]+\d+)*$/.test(inner)) {
    const nums = inner.replace(/^追证/, "").split(/[/、,\s]+/).filter(Boolean);
    return nums.map((n) => `追证${n.trim()}`);
  }
  if (/^压测新证\d+(?:[/、,\s]+\d+)*$/.test(inner)) {
    const nums = inner.replace(/^压测新证/, "").split(/[/、,\s]+/).filter(Boolean);
    return nums.map((n) => `V${n.trim()}`);
  }
  const parts = inner.split(/[/、,\s]+/).map((p) => p.trim()).filter(Boolean);
  if (!parts.length) return null;
  const expanded = [];
  for (const p of parts) {
    if (/^(?:MEM\d+|[QTCFRMANWGVH]\d+|WEB\d+|追证\d+)$/.test(p)) {
      expanded.push(p);
    } else if (/^压测新证\d+$/.test(p)) {
      expanded.push(`V${p.replace(/^压测新证/, "")}`);
    } else {
      return null;
    }
  }
  return expanded.length ? expanded : null;
}

function formatReadableProseHtml(rawText, evLookup = null) {
  const cleaned = stripDisclaimerNoise(rawText);
  if (!cleaned) return "";

  // Split dense multi-point single-line walls into breathable paragraphs at clear discourse markers
  const paraSplitRe =
    /\n+|(?<=[。；！？])\s*(?=(?:第[一二三四五六七八九十]+[，、:：]|其[一二三四五六七八九十]+[，、:：]|(?:首先|其次|再次|最后)[，、:：]|多方(?:最有力|的核心)[^：:。]{0,10}|空方(?:最犀利|的核心)[^：:。]{0,10}|当前核心盲区|第一保本观察线[：:]|硬性风控止损线[：:]|(?:节奏上|时间节奏上)(?:（[^）]{1,56}）|\([^)]{1,56}\))?[：:，]|刚性纪律[：:，]))/g;

  const paragraphs = cleaned
    .split(paraSplitRe)
    .map((s) => s.trim())
    .filter(Boolean);

  const renderInlineTokens = (paraText) => {
    let safe = esc(paraText);

    // Bold structured lead phrases at start of paragraph for instant visual scanning
    safe = safe.replace(
      /^((?:第[一二三四五六七八九十]+|其[一二三四五六七八九十]+|首先|其次|再次|最后)[，、:：]|(?:多方(?:最有力|的核心)[^：:，。]{0,8}|空方(?:最犀利|的核心)[^：:，。]{0,8}|当前核心盲区[^：:，。]{0,6}|第一保本观察线|硬性风控止损线|刚性纪律|节奏上|时间节奏上)[：:，]?)/,
      '<strong class="ed-prose-lead">$1</strong>'
    );

    // Convert noisy inline [Q1][F18] / [追证1/2] brackets into quiet interactive micro-citations
    safe = safe.replace(/\[([^\]]{2,36})\]/g, (fullMatch, innerGroup) => {
      const tokens = expandBracketRefTokens(innerGroup);
      if (!tokens) return fullMatch;
      return tokens
        .map((tok) => {
          const info = evLookup ? evLookup.get(tok) : null;
          const tipAttr = info
            ? ` data-ev-ref="${esc(tok)}" title="${esc(`${tok} · ${info.category}：${info.text.slice(0, 180)}`)}"`
            : ` data-ev-ref="${esc(tok)}"`;
          return `<cite class="ed-inline-cite ${info ? "is-linked" : ""}"${tipAttr}>${esc(tok)}</cite>`;
        })
        .join("");
    });

    return safe;
  };

  if (paragraphs.length <= 1) {
    return `<p class="ed-prose-p">${renderInlineTokens(paragraphs[0] || cleaned)}</p>`;
  }
  return paragraphs.map((p) => `<p class="ed-prose-p">${renderInlineTokens(p)}</p>`).join("");
}

function renderInlineMarkdown(raw) {
  let s = esc(raw);
  s = s.replace(/`([^`\n]+)`/g, '<code class="ed-md-code">$1</code>');
  s = s.replace(/\*\*([^*\n]+?)\*\*/g, "<strong>$1</strong>");
  s = s.replace(/__([^_\n]+?)__/g, "<strong>$1</strong>");
  s = s.replace(/(?<!\*)\*([^*\n]+?)\*(?!\*)/g, "<em>$1</em>");
  return s;
}

function renderSimpleMarkdownHtml(rawText) {
  const text = String(rawText || "").replace(/\r\n?/g, "\n").trim();
  if (!text) return '<p class="ed-md-p">暂无复盘正文</p>';

  const lines = text.split("\n");
  const blocks = [];
  let listType = null;
  let listItems = [];
  let paraLines = [];

  const flushPara = () => {
    if (!paraLines.length) return;
    blocks.push(`<p class="ed-md-p">${paraLines.map((l) => renderInlineMarkdown(l)).join("<br />")}</p>`);
    paraLines = [];
  };
  const flushList = () => {
    if (!listItems.length) return;
    const tag = listType === "ol" ? "ol" : "ul";
    blocks.push(`<${tag} class="ed-md-list">${listItems.map((it) => `<li>${renderInlineMarkdown(it)}</li>`).join("")}</${tag}>`);
    listItems = [];
    listType = null;
  };

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line) {
      flushPara();
      flushList();
      continue;
    }
    if (/^([-*_])\1{2,}$/.test(line)) {
      flushPara();
      flushList();
      blocks.push('<hr class="ed-md-hr" />');
      continue;
    }
    const hMatch = line.match(/^(#{1,4})\s+(.+)$/);
    if (hMatch) {
      flushPara();
      flushList();
      const lvl = hMatch[1].length;
      const cls = lvl <= 2 ? "ed-md-h ed-md-h2" : "ed-md-h ed-md-h3";
      blocks.push(`<h4 class="${cls}">${renderInlineMarkdown(hMatch[2].trim())}</h4>`);
      continue;
    }
    const qMatch = line.match(/^>\s*(.+)$/);
    if (qMatch) {
      flushPara();
      flushList();
      blocks.push(`<blockquote class="ed-md-quote">${renderInlineMarkdown(qMatch[1].trim())}</blockquote>`);
      continue;
    }
    const ulMatch = line.match(/^[-*•]\s+(.+)$/);
    if (ulMatch) {
      flushPara();
      if (listType && listType !== "ul") flushList();
      listType = "ul";
      listItems.push(ulMatch[1].trim());
      continue;
    }
    const olMatch = line.match(/^\d+[.)、]\s+(.+)$/);
    if (olMatch) {
      flushPara();
      if (listType && listType !== "ol") flushList();
      listType = "ol";
      listItems.push(olMatch[1].trim());
      continue;
    }
    flushList();
    paraLines.push(line);
  }
  flushPara();
  flushList();

  return blocks.join("");
}

function splitRationaleIntoClaims(rawText) {
  const txt = stripDisclaimerNoise(rawText);
  if (!txt) return [];

  // Recognize all structured Judge R2 discourse markers across models:
  // "第一，", "其一，", "首先，/其次，", "1.", "采信空方...：", "同时采纳...：", "但...：", "节奏上（...）：", "刚性纪律："
  const ordinalSplitRe =
    /(?=(?:^|[。；！？\n]\s*)(?:第[一二三四五六七八九十]+[，、:：]|其[一二三四五六七八九十]+[，、:：]|(?:首先|其次|再次|此外|另外|最后)[，、:：]|\d+[.、)）]\s*|[一二三四五六七八九十]+、|（\d+）|\(\d+\)|(?:节奏上|时间节奏上)(?:（[^）]{1,56}）|\([^)]{1,56}\))?[：:，]|刚性纪律[：:，]|(?:采信(?:多方|空方)[^：:。]{0,20}|同时采[纳信][^：:。]{0,20}|但[^：:。]{2,16})[：:]))/;

  let rawSegments = txt
    .split(ordinalSplitRe)
    .map((s) => s.replace(/^[。；！？\s]+/, "").trim())
    .filter(Boolean);

  const hasStructuredPrefix = (s) =>
    /^(?:第[一二三四五六七八九十]+[，、:：]|其[一二三四五六七八九十]+[，、:：]|(?:首先|其次|再次|此外|另外|最后)[，、:：]|\d+[.、)）]|[一二三四五六七八九十]+、|（\d+）|\(\d+\)|(?:节奏上|时间节奏上)(?:（[^）]{1,56}）|\([^)]{1,56}\))?[：:，]|刚性纪律[：:，]|(?:采信(?:多方|空方)|同时采[纳信]|但[^：:。]{2,16}))/.test(
      s
    );

  // Drop opening verdict preamble ("本庭最终裁定...") if followed by >= 2 structured points
  if (rawSegments.length >= 3 && !hasStructuredPrefix(rawSegments[0]) && hasStructuredPrefix(rawSegments[1])) {
    rawSegments = rawSegments.slice(1);
  }

  if (rawSegments.length === 1) {
    const byNewline = txt.split(/\n+/).map((s) => s.trim()).filter(Boolean);
    if (byNewline.length >= 2) {
      rawSegments = byNewline;
    } else {
      const sents = txt
        .split(/(?<=[。！？])/)
        .map((s) => s.trim())
        .filter(Boolean);
      // Drop short preamble sentence when falling back to sentence split
      if (sents.length >= 3 && /^(?:本庭|本场|综合裁定)/.test(sents[0])) {
        rawSegments = sents.slice(1);
      } else {
        rawSegments = sents.length >= 2 ? sents : [txt];
      }
    }
  }

  return rawSegments.map((seg) => {
    const refs = extractInlineEvidenceRefs(seg);

    const rhythmMatch = seg.match(/^(?:节奏上|时间节奏上)(（[^）]{1,56}）|\([^)]{1,56}\))?[：:，]\s*([\s\S]*)$/);
    if (rhythmMatch) {
      const scaleNote = rhythmMatch[1] ? `${rhythmMatch[1].slice(1, -1)}：` : "";
      return { claim: "周期节奏与关键节点", evidence: `${scaleNote}${rhythmMatch[2].trim()}`, refs };
    }

    if (/^刚性纪律[：:，]/.test(seg)) {
      const body = seg.replace(/^刚性纪律[：:，]\s*/, "").trim();
      return { claim: "刚性执行纪律", evidence: body, refs };
    }

    const cleaned = seg
      .replace(
        /^(?:#{1,4}\s*|\*{1,2}|[-•]\s*|第[一二三四五六七八九十]+[，、:：]\s*|其[一二三四五六七八九十]+[，、:：]\s*|(?:首先|其次|再次|此外|另外|最后)[，、:：]\s*|\d+[.、)）]\s*|[一二三四五六七八九十]+、\s*|（\d+）\s*|\(\d+\)\s*)/,
        ""
      )
      .replace(/\*{1,2}/g, "")
      .trim();

    const colonIdx = findSemanticColonIndex(cleaned);
    if (colonIdx >= 2 && colonIdx <= 28) {
      const claim = stripInlineRefBrackets(cleaned.slice(0, colonIdx)).replace(/^但/, "");
      const evidence = cleaned.slice(colonIdx + 1).trim();
      return { claim: claim || "核心论据", evidence: evidence || cleaned, refs };
    }

    const firstSentenceBreak = cleaned.search(/[。！？]/);
    if (firstSentenceBreak >= 6 && firstSentenceBreak <= 32 && firstSentenceBreak < cleaned.length - 8) {
      return {
        claim: stripInlineRefBrackets(cleaned.slice(0, firstSentenceBreak)),
        evidence: cleaned.slice(firstSentenceBreak + 1).trim(),
        refs,
      };
    }

    const cleanForTitle = stripInlineRefBrackets(cleaned)
      .replace(/（[^）]*）/g, "")
      .replace(/\([^)]*\)/g, "")
      .trim();
    const clauseBreak = cleanForTitle.search(/[，；]/);
    if (clauseBreak >= 6 && clauseBreak <= 28 && cleaned.length > clauseBreak + 6) {
      return {
        claim: cleanForTitle.slice(0, clauseBreak).trim(),
        evidence: cleaned,
        refs,
      };
    }
    if (cleanForTitle.length > 30) {
      return { claim: cleanForTitle.slice(0, 26).trim() + "…", evidence: cleaned, refs };
    }
    return { claim: cleanForTitle || cleaned, evidence: "", refs };
  });
}

function extractVerdictClaims(j2) {
  if (Array.isArray(j2?.verdict_points) && j2.verdict_points.length) {
    return j2.verdict_points
      .filter((pt) => pt && (pt.title || pt.reasoning))
      .map((pt) => ({
        claim: stripInlineRefBrackets(stripDisclaimerNoise(pt.title || "核心裁定")),
        evidence: stripDisclaimerNoise(pt.reasoning || ""),
        refs:
          Array.isArray(pt.evidence_refs) && pt.evidence_refs.length
            ? pt.evidence_refs
            : extractInlineEvidenceRefs(pt.reasoning || ""),
      }));
  }
  return splitRationaleIntoClaims(j2?.detailed_rationale);
}

function buildPlaybookScenarios(pa) {
  const defs = [
    { key: "if_sideways", label: "区间震荡", sub: "基准应对", tone: "neutral", raw: pa?.if_sideways },
    { key: "if_breakout_resistance", label: "突破压力", sub: "右侧转强", tone: "up", raw: pa?.if_breakout_resistance },
    { key: "if_break_support", label: "跌破支撑", sub: "破位防守", tone: "down", raw: pa?.if_break_support },
    { key: "risk_control_line", label: "风控底线", sub: "刚性纪律", tone: "warn", raw: pa?.risk_control_line },
  ];
  return defs
    .map((d) => {
      const text = stripDisclaimerNoise(d.raw || "");
      return text ? { ...d, text } : null;
    })
    .filter(Boolean);
}

function findSemanticColonIndex(text) {
  const s = String(text || "");
  for (let i = 0; i < s.length; i++) {
    const ch = s[i];
    if (ch === "：") return i;
    if (ch === ":") {
      const prevIsDigit = i > 0 && s[i - 1] >= "0" && s[i - 1] <= "9";
      const nextIsDigit = i + 1 < s.length && s[i + 1] >= "0" && s[i + 1] <= "9";
      if (!(prevIsDigit && nextIsDigit)) return i;
    }
  }
  return -1;
}

function parseInvalidationTriggerItem(rawTrigger, idx) {
  const text = stripDisclaimerNoise(rawTrigger);
  const colonIdx = findSemanticColonIndex(text);
  let rawBadge = "";
  let body = text;
  if (colonIdx >= 2 && colonIdx <= 24 && colonIdx < text.length - 4) {
    rawBadge = text.slice(0, colonIdx).trim();
    body = text.slice(colonIdx + 1).trim();
  }
  let tone = "neutral";
  const probe = rawBadge || body.slice(0, 18);
  if (/(向上|转强|突破|站稳|上移|上攻)/.test(probe)) tone = "up";
  else if (/(向下|转弱|破位|跌破|击穿|止损)/.test(probe)) tone = "down";

  let mainLabel = rawBadge || (tone === "up" ? "向上变盘" : tone === "down" ? "向下破位" : `条件 ${String(idx + 1).padStart(2, "0")}`);
  let subLabel = "";
  const parenMatch = mainLabel.match(/^([^（(]+)[（(]([^）)]+)[）)]$/);
  if (parenMatch) {
    mainLabel = parenMatch[1].trim();
    subLabel = parenMatch[2].trim();
  }
  if (!subLabel) {
    subLabel = tone === "up" ? "转强边界" : tone === "down" ? "防守边界" : "关键变量";
  } else if (subLabel.length <= 2) {
    subLabel = `${subLabel}边界`;
  }
  return { mainLabel, subLabel, body, tone };
}

function parseWatchDateItem(rawWatch, idx) {
  const text = stripDisclaimerNoise(rawWatch);
  const colonIdx = findSemanticColonIndex(text);
  if (colonIdx >= 2 && colonIdx <= 46 && colonIdx < text.length - 4) {
    let head = text.slice(0, colonIdx).trim().replace(/20\d{2}-/g, "");
    let sub = "";
    const pm = head.match(/^([^（(]+)[（(]([^）)]+)[）)]$/);
    if (pm) {
      head = pm[1].trim();
      sub = pm[2].trim();
    }
    return { mainLabel: head, subLabel: sub || "观察窗口", body: text.slice(colonIdx + 1).trim() };
  }
  const parenTail = text.match(/^([0-9/\-\s:周星期至~～]{4,28})[（(]([\s\S]+)[）)][。.]?$/);
  if (parenTail && parenTail[2].trim().length >= 8) {
    return {
      mainLabel: parenTail[1].trim().replace(/20\d{2}-/g, ""),
      subLabel: "观察窗口",
      body: parenTail[2].trim(),
    };
  }
  return { mainLabel: `节点 0${idx + 1}`, subLabel: "观察窗口", body: text };
}

const CHEVRON_SVG = `<svg class="arg-chevron-svg" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="6 9 12 15 18 9"/></svg>`;

function renderEvidenceRefPills(refs, evLookup) {
  if (!Array.isArray(refs) || !refs.length) return "";
  const seen = new Set();
  const chips = [];
  for (const rawRef of refs) {
    const expanded = expandBracketRefTokens(rawRef) || [String(rawRef || "").trim()];
    for (const r of expanded) {
      if (!r || seen.has(r)) continue;
      seen.add(r);
      const info = evLookup ? evLookup.get(r) : null;
      const shortCat = info?.shortCategory ? ` ${info.shortCategory}` : "";
      const tip = info ? `${r} · ${info.category}：${info.text.slice(0, 200)}` : r;
      chips.push(
        `<button type="button" class="ev-tag ev-ref-btn ${info ? "is-linked" : ""}" data-ev-ref="${esc(r)}" title="${esc(tip)}"><span class="ev-ref-code">${esc(r)}</span>${shortCat ? `<span class="ev-ref-cat">${esc(shortCat.trim())}</span>` : ""}</button>`
      );
    }
  }
  return chips.length ? `<div class="arg-evidence-refs">${chips.join("")}</div>` : "";
}

function renderClaimCard({
  index,
  claim,
  evidence = "",
  evidenceHtml = "",
  refs = [],
  tone = "neutral",
  kindTag = "",
  conf = null,
  rightMeta = "",
  rightMetaTone = "",
  defaultOpen = true,
  evLookup = null,
}) {
  const idxStr = String(index).padStart(2, "0");
  const metaText = rightMeta || (conf != null ? `把握 ${conf}%` : "");
  const metaCls = rightMetaTone ? ` tone-${rightMetaTone}` : "";
  const hasEvidence = Boolean((evidenceHtml && evidenceHtml.trim()) || (evidence && evidence.trim()) || (refs && refs.length));
  if (!hasEvidence) {
    return `
      <div class="arg-static-row">
        <span class="arg-num ${tone}">${idxStr}</span>
        <div class="arg-claim-wrap">
          ${kindTag ? `<span class="arg-kind-tag ${tone}">${esc(kindTag)}</span>` : ""}
          <span class="arg-claim">${esc(claim)}</span>
        </div>
        ${metaText ? `<span class="arg-conf${metaCls}">${esc(metaText)}</span>` : ""}
      </div>
    `;
  }
  const bodyContent = evidenceHtml
    ? evidenceHtml
    : evidence
      ? `<div class="arg-evidence-text">${formatReadableProseHtml(evidence, evLookup)}</div>`
      : "";
  return `
    <article class="arg-card is-clamped" data-clamp>
      <div class="arg-summary">
        <span class="arg-num ${tone}">${idxStr}</span>
        <div class="arg-claim-wrap">
          ${kindTag ? `<span class="arg-kind-tag ${tone}">${esc(kindTag)}</span>` : ""}
          <span class="arg-claim">${esc(claim)}</span>
        </div>
        <div class="arg-right">
          ${metaText ? `<span class="arg-conf${metaCls}">${esc(metaText)}</span>` : ""}
          ${CHEVRON_SVG}
        </div>
      </div>
      <div class="arg-evidence">
        ${bodyContent ? `<div class="arg-clamp-body">${bodyContent}</div>` : ""}
        ${renderEvidenceRefPills(refs, evLookup)}
      </div>
    </article>
  `;
}

function clampBlock(innerHtml, lines = 4) {
  if (!innerHtml) return "";
  return `<div class="ed-clampable is-clamped" style="--clamp-lines:${lines}"><div class="ed-clamp-body">${innerHtml}</div><button type="button" class="ed-clamp-toggle">展开</button></div>`;
}

function foldSection(title, meta, innerHtml, { open = false, attrs = "" } = {}) {
  return `
    <details class="ed-fold" ${open ? "open" : ""} ${attrs}>
      <summary><span class="ed-fold-title">${title}</span><span class="ed-fold-meta">${meta || ""}${CHEVRON_SVG}</span></summary>
      <div class="ed-fold-body">${innerHtml}</div>
    </details>`;
}

function bindToggleAllIn(containerEl) {
  containerEl.querySelectorAll("[data-toggle-scope]").forEach((btn) => {
    const scopeEl = containerEl.querySelector(btn.dataset.toggleScope);
    const items = () => (scopeEl ? Array.from(scopeEl.querySelectorAll(".arg-card.has-more, .ed-clampable.has-more")) : []);
    const sync = () => {
      const list = items();
      btn.style.display = list.length ? "" : "none";
      btn.textContent = list.some((el) => el.classList.contains("is-clamped")) ? "展开全部" : "收起全部";
    };
    btn._sync = sync;
    sync();
    btn.addEventListener("click", () => {
      const list = items();
      if (!list.length) return;
      const expand = list.some((el) => el.classList.contains("is-clamped"));
      list.forEach((el) => {
        el.classList.toggle("is-clamped", !expand);
        const t = el.querySelector(":scope > .ed-clamp-toggle");
        if (t) t.textContent = expand ? "收起" : "展开";
      });
      sync();
    });
  });
}

function refreshClampsIn(root) {
  if (!root) return;
  root.querySelectorAll(".arg-card[data-clamp]").forEach((card) => {
    const body = card.querySelector(".arg-clamp-body");
    const more = Boolean(body && body.scrollHeight > body.clientHeight + 4);
    card.classList.toggle("has-more", more);
    if (!more) card.classList.remove("is-clamped");
  });
  root.querySelectorAll(".ed-clampable").forEach((box) => {
    const body = box.querySelector(":scope > .ed-clamp-body");
    const more = Boolean(body && body.scrollHeight > body.clientHeight + 4);
    box.classList.toggle("has-more", more);
    if (!more) box.classList.remove("is-clamped");
  });
  root.querySelectorAll(".ed-ledger-row").forEach((row) => {
    if (row.offsetParent === null) return;
    const txt = row.querySelector(".ed-ledger-txt");
    row.classList.toggle("has-more", Boolean(txt && txt.scrollHeight > txt.clientHeight + 3));
  });
  root.querySelectorAll("[data-toggle-scope]").forEach((b) => b._sync && b._sync());
  root.dataset.clampReady = "1";
}

function classifyEvidenceBucket(evId) {
  const s = String(evId || "").toUpperCase();
  if (s.startsWith("Q") || s.startsWith("T")) return "qt";
  if (s.startsWith("C")) return "chip";
  if (s.startsWith("F")) return "fin";
  if (s.startsWith("R")) return "risk";
  if (s.startsWith("A") || s.startsWith("N")) return "news";
  if (s.startsWith("G") || s.startsWith("V")) return "web";
  if (s.startsWith("M") || s.startsWith("W")) return "macro";
  return "other";
}

function shortenEvidenceCategory(cat) {
  const c = String(cat || "").trim();
  const map = {
    周线结构与波动统计: "周线统计",
    多期财报与现金流: "三季报现金流",
    十大流通股东与机构持仓: "十大股东",
    卖方盈利预测与修正动量: "盈利预测",
    资产负债表风控指标: "资产负债",
    机构调研与一致预期: "调研预期",
    同行估值与相对强弱: "同行估值",
    大事提醒与财报排期: "大事排期",
    大股东增减持计划: "股东增减持",
    高管增减持明细: "高管增减持",
    "风险排查-限售解禁": "限售解禁",
    两市成交额与涨跌广度: "量能广度",
    全球商品与宏观风向标: "商品宏观",
    热门概念题材资金流: "题材资金",
    股指期货升贴水基差: "期指基差",
    全市场两融杠杆水位: "两融水位",
    宏观利率与PMI景气: "利率PMI",
  };
  return map[c] || (c.length > 6 ? c.slice(0, 6) : c);
}

function renderPredictionReportPage(p, initialTab = "verdict", prevBranchCtx = null) {
  const reportView = document.getElementById("prediction-report-view");
  const detailView = document.getElementById("stock-detail-content");
  const titleEl = document.getElementById("report-page-title");
  const metaEl = document.getElementById("report-page-meta");
  const actionsEl = document.getElementById("report-page-actions");
  const bodyEl = document.getElementById("prediction-report-body");
  if (!reportView || !bodyEl || !p) return;

  const isZeroTokenPreview = !(p.id > 0);
  const isV3 = String(p.architecture_ver || "") === "stresstest_v3";
  const j2 = p.judge_r2 || {};
  const j1 = p.judge_r1 || {};
  const thesis = p.thesis && typeof p.thesis === "object" ? p.thesis : {};
  const stress = p.stress_test && typeof p.stress_test === "object" ? p.stress_test : {};
  const arb = isV3 && p.arbiter && typeof p.arbiter === "object" && Object.keys(p.arbiter).length ? p.arbiter : j2;
  const pa = p.position_advice || {};
  const triggers = p.invalidation_triggers || [];
  const dp = p.data_packet || {};
  const checks = Array.isArray(p.midweek_checks) ? p.midweek_checks : [];
  const rev = p.weekly_review || null;
  const runLogs = Array.isArray(p.run_logs) ? p.run_logs : [];

  const rawWeekStr = String(p.iso_week || p.week_label || "").trim();
  const wkMatch = rawWeekStr.match(/(\d{4})-W(\d{1,2})/i);
  const shortWeekTag = wkMatch
    ? `${wkMatch[1].slice(-2)}-W${String(wkMatch[2]).padStart(2, "0")}`
    : rawWeekStr.split(/\s+/)[0];
  const winMatch = String(p.week_label || "").match(/[（(]([^）)]+)[）)]/);
  const weekWindowSub = winMatch ? winMatch[1].trim() : "";

  if (titleEl) {
    titleEl.textContent = !isZeroTokenPreview
      ? `${p.stock_name || p.symbol}${shortWeekTag ? " " + shortWeekTag : ""}`
      : `${p.stock_name || p.symbol} · 数据预览`;
  }
  if (metaEl) {
    if (!isZeroTokenPreview) {
      const createdShort = p.created_at ? String(p.created_at).replace("T", " ").slice(0, 16) : "";
      const metaParts = [
        p.symbol || "",
        weekWindowSub,
        p.version ? `v${p.version}` : "",
        createdShort,
      ].filter(Boolean);
      metaEl.textContent = metaParts.join(" · ");
    } else {
      metaEl.textContent = [p.symbol || "", "实时一手数据预览（0 Token）"].filter(Boolean).join(" · ");
    }
  }

  const allEvItems = dp.evidence_items || [];
  const stockEvItems = allEvItems.filter((ev) => {
    const idStr = String(ev.id || "");
    return !idStr.startsWith("M") && !idStr.startsWith("W");
  });
  const macroEvItems = allEvItems.filter((ev) => {
    const idStr = String(ev.id || "");
    return idStr.startsWith("M") || idStr.startsWith("W");
  });
  const r1WebItems = Array.isArray(dp.r1_web_items) ? dp.r1_web_items : [];
  const vWebItems =
    Array.isArray(dp.v_web_items) && dp.v_web_items.length
      ? dp.v_web_items
      : Array.isArray(stress.v_web_items)
        ? stress.v_web_items
        : [];
  const followupSources = Array.isArray(j1.followup_web_sources) ? j1.followup_web_sources : [];
  const verdictWebSources = Array.isArray((isV3 ? arb : j2).web_sources) ? (isV3 ? arb : j2).web_sources : [];
  const sourcesEntries = Object.entries(dp.sources_status || {});

  // Build instant evidence lookup map for inline citation tooltips & one-click source jump
  const evLookup = new Map();
  allEvItems.forEach((ev) => {
    if (!ev || !ev.id) return;
    const idKey = String(ev.id).trim();
    evLookup.set(idKey, {
      id: idKey,
      category: ev.category || "一手证据",
      shortCategory: shortenEvidenceCategory(ev.category || "一手证据"),
      text: String(ev.text || ""),
      targetNode: "gather",
      bucket: classifyEvidenceBucket(idKey),
    });
  });
  r1WebItems.forEach((w, idx) => {
    const idKey = `G${idx + 1}`;
    if (!evLookup.has(idKey)) {
      evLookup.set(idKey, {
        id: idKey,
        category: w.kind || "前置检索",
        shortCategory: "前置检索",
        text: `${w.title || ""}${w.snippet ? " — " + w.snippet : ""}`,
        targetNode: "gather",
        bucket: "web",
      });
    }
  });
  followupSources.forEach((w, idx) => {
    const num = idx + 1;
    const entry = {
      id: `追证${num}`,
      category: "一审争议追证",
      shortCategory: "争议追证",
      text: `${w.title || ""}${w.snippet ? " — " + w.snippet : ""}`,
      targetNode: "judge_r1",
      domId: `ev-row-F${num}`,
    };
    evLookup.set(`追证${num}`, entry);
    evLookup.set(`F_FOLLOW_${num}`, entry);
  });
  vWebItems.forEach((w, idx) => {
    const num = idx + 1;
    const idKey = `V${num}`;
    const entry = {
      id: idKey,
      category: w.kind || "压测核查",
      shortCategory: "压测新证",
      text: `${w.title || ""}${w.snippet ? " — " + w.snippet : ""}`,
      targetNode: isV3 ? "stress" : "gather",
      domId: `ev-row-V${num}`,
      bucket: "web",
    };
    evLookup.set(idKey, entry);
    evLookup.set(`压测新证${num}`, entry);
  });

  const renderSideR1 = (cls, labelText, data) => {
    const pts = data?.points || [];
    const sources = (data?.web_sources || []).slice(0, 10);
    const highlights = (data?.search_highlights || []).filter(Boolean);
    const hasDrawer = Boolean(data?.weak_link || highlights.length || sources.length);
    return `
      <div class="side-box ${cls}">
        <div class="ed-side-head">
          <div class="ed-side-title">
            <span class="ed-dot ${cls}"></span>
            <span>${esc(labelText)}</span>
          </div>
          <span class="ed-meta-stat">立场强度 ${data?.stance_strength ?? "--"} / 10</span>
        </div>
        ${
          data?.core_thesis
            ? `<div class="ed-thesis-banner ${cls}">${formatReadableProseHtml(data.core_thesis, evLookup)}</div>`
            : ""
        }
        <div class="ed-hairline-claims">
          ${pts
            .map((pt, idx) =>
              renderClaimCard({
                index: idx + 1,
                claim: pt.title || "核心论点",
                evidence: pt.reasoning || "",
                refs: pt.evidence_refs || [],
                tone: cls,
                conf: pt.confidence ?? null,
                defaultOpen: true,
                evLookup,
              })
            )
            .join("")}
        </div>
        ${
          hasDrawer
            ? `<details class="arg-sub-details">
                <summary><span>短板自省与联网检索依据${sources.length ? ` (${sources.length} 条外链)` : ""}</span>${CHEVRON_SVG}</summary>
                <div class="ed-sub-drawer">
                  ${data?.weak_link ? `<div class="ed-footnote-row"><span class="ed-micro-k">自省短板</span><span>${esc(data.weak_link)}</span></div>` : ""}
                  ${highlights
                    .map((hl) => `<div class="ed-footnote-row"><span class="ed-micro-k">检索要点</span><span>${esc(hl)}</span></div>`)
                    .join("")}
                  ${
                    sources.length
                      ? `<div class="arg-evidence-refs">${sources
                          .map((s) =>
                            s.url
                              ? `<a class="ev-tag ev-link" href="${esc(s.url)}" target="_blank" rel="noopener noreferrer" title="${esc(s.title || s.url)}">${esc((s.title || s.url).slice(0, 32))} ↗</a>`
                              : `<span class="ev-tag">${esc((s.title || "").slice(0, 32))}</span>`
                          )
                          .join("")}</div>`
                      : ""
                  }
                </div>
              </details>`
            : ""
        }
      </div>
    `;
  };

  const renderSideR2 = (cls, labelText, data) => {
    const items = [
      ...(data?.rebuttals || []).map((r) => ({
        kindTag: "反驳",
        claim: r.target_opponent_point || "反驳对方论点",
        evidence: r.counter_argument || "",
        refs: r.evidence_refs || [],
      })),
      ...(data?.answers_to_judge || []).map((a) => ({
        kindTag: "答质证",
        claim: a.question || "回应裁判质证",
        evidence: a.answer || "",
        refs: extractInlineEvidenceRefs(a.answer || ""),
      })),
    ];
    const concessions = (data?.concessions || []).filter(Boolean);
    return `
      <div class="side-box ${cls}">
        <div class="ed-side-head">
          <div class="ed-side-title">
            <span class="ed-dot ${cls}"></span>
            <span>${esc(labelText)}</span>
          </div>
          <span class="ed-meta-stat">修正置信度 ${data?.updated_confidence ?? "--"}%</span>
        </div>
        ${
          data?.closing_statement
            ? `<div class="ed-thesis-banner ${cls}">${formatReadableProseHtml(data.closing_statement, evLookup)}</div>`
            : ""
        }
        <div class="ed-hairline-claims">
          ${items
            .map((it, idx) =>
              renderClaimCard({
                index: idx + 1,
                claim: it.claim,
                evidence: it.evidence,
                refs: it.refs,
                tone: cls,
                kindTag: it.kindTag,
                defaultOpen: true,
                evLookup,
              })
            )
            .join("")}
        </div>
        ${
          concessions.length
            ? `<details class="arg-sub-details">
                <summary><span>坦承边界与让步 (${concessions.length})</span>${CHEVRON_SVG}</summary>
                <div class="ed-sub-drawer">
                  ${concessions.map((c) => `<div class="ed-footnote-row"><span class="ed-micro-k">让步</span><span>${esc(c)}</span></div>`).join("")}
                </div>
              </details>`
            : ""
        }
      </div>
    `;
  };

  const rationaleClaims = extractVerdictClaims(isV3 ? arb : j2);
  const paScenarios = buildPlaybookScenarios(pa);

  const posSnap = pa.position_snapshot || {};
  const snapShares = Number(posSnap.shares || 0);
  const posQuickChip =
    snapShares > 0
      ? `持仓 ${snapShares.toLocaleString("zh-CN")} 股 · 均价 ¥${fmtCost(posSnap.avg_cost)}${
          posSnap.unrealized_pnl_pct != null ? ` · ${fmtPct(posSnap.unrealized_pnl_pct)}` : ""
        }`
      : (pa.position_snapshot ? "当前空仓" : "");
  const cleanActionSummary = stripDisclaimerNoise(pa.action_summary || "");
  const cleanPosStatus = stripDisclaimerNoise(pa.position_status || "");

  const disputes = j1.key_disputes || [];
  const fcData = j1.dispute_fact_check || {};
  const fcMap = {};
  for (const v of (fcData.dispute_verifications || [])) {
    if (v && v.topic) fcMap[String(v.topic).trim()] = v;
  }

  const SOURCE_CN_MAP = {
    tencent_quote: "实时行情",
    tencent_kline: "K线行情",
    em_stock_info: "个股概况",
    em_fund_flow: "个股资金流",
    market_breadth: "两市涨跌广度",
    shortline_emotion: "短线涨停情绪",
    board_fund_flow: "行业板块资金流",
    concept_fund_flow: "概念题材资金流",
    style_indices: "大小盘风格",
    em_balance_sheet: "资产负债表",
    em_financials: "财报指标",
    em_announcements: "公司公告",
    em_stock_news: "个股资讯",
    cls_telegraph: "财联社电报",
  };
  const failedSources = Object.entries(dp.sources_status || {})
    .filter(([, st]) => st === "failed")
    .map(([k]) => SOURCE_CN_MAP[k] || k);
  const reportDataWarnHtml = failedSources.length
    ? `<div class="report-data-warn">本次推演采集时有 <strong>${failedSources.length} 项</strong>基础数据接口暂不可用（${esc(failedSources.join("、"))}），相关维度未计入推演。</div>`
    : "";

  const hasRound2 = Boolean(
    (p.bull_r2 && ((p.bull_r2.rebuttals || []).length || p.bull_r2.closing_statement)) ||
    (p.bear_r2 && ((p.bear_r2.rebuttals || []).length || p.bear_r2.closing_statement))
  );
  const envCit = j1.env_citation_audit || null;
  const envCitSummaryHtml = envCit
    ? `<div class="ed-audit-strip">
        <span class="ed-micro-k">引证核验</span>
        <span>多方命中 ${(envCit.bull_verified_ids || []).length} 项${
          (envCit.bull_unverified_refs || []).length ? `（存疑：${esc(envCit.bull_unverified_refs.join("、"))}）` : ""
        } · 空方命中 ${(envCit.bear_verified_ids || []).length} 项${
          (envCit.bear_unverified_refs || []).length ? `（存疑：${esc(envCit.bear_unverified_refs.join("、"))}）` : ""
        }${
          (envCit.ex_rights_cited_ids || []).length ? ` · 含除权折算项 ${esc(envCit.ex_rights_cited_ids.join("、"))}` : ""
        }</span>
      </div>`
    : "";

  const verdictTone = ratingClass(p.lights_rating);
  const confNum = Math.max(0, Math.min(100, Number(p.confidence || 0)));
  const activeBars = Math.max(1, Math.min(5, Math.round(confNum / 20)));
  const signalBarsHtml = [1, 2, 3, 4, 5]
    .map((b) => `<span class="ed-sig-bar ${b <= activeBars ? "on" : ""}"></span>`)
    .join("");

  // -------------------------------------------------------------------
  // Two-Tier Hierarchical Node Architecture:
  //   Row 1 (Macro): [v1 推演] -> [快检] -> [v2 推演] -> ... -> [复盘]
  //   Row 2 (Sub-nodes): 1 采集 -> 2 立论 -> 3 一审 -> 4 辩论 -> 5 终审 -> 6 结论
  // -------------------------------------------------------------------
  const normTs = (s) => String(s || "").trim().replace(" ", "T");
  const rawVersions = Array.isArray(p.versions) && p.versions.length ? p.versions : [p];
  const versionsAsc = [...rawVersions].sort((a, b) => {
    const dv = Number(a.version || 1) - Number(b.version || 1);
    if (dv !== 0) return dv;
    return Math.abs(Number(a.id || 0)) - Math.abs(Number(b.id || 0));
  });
  const checksAsc = [...checks].sort((a, b) => {
    const ta = normTs(a.check_time);
    const tb = normTs(b.check_time);
    if (ta !== tb) return ta.localeCompare(tb);
    return Math.abs(Number(a.id || 0)) - Math.abs(Number(b.id || 0));
  });

  const checksByVerId = new Map();
  versionsAsc.forEach((v) => checksByVerId.set(Number(v.id), []));

  checksAsc.forEach((c) => {
    const cTs = normTs(c.check_time);
    let assignedVerId = Number(versionsAsc[versionsAsc.length - 1].id);
    const directVer = versionsAsc.find((v) => Number(v.id) === Number(c.prediction_id));

    if (cTs && versionsAsc.some((v) => normTs(v.created_at))) {
      let matchedWindowVer = null;
      for (let i = 0; i < versionsAsc.length; i++) {
        const vCur = versionsAsc[i];
        const vNext = versionsAsc[i + 1];
        const tCur = normTs(vCur.created_at);
        const tNext = vNext ? normTs(vNext.created_at) : "";
        if ((!tCur || cTs >= tCur) && (!tNext || cTs < tNext)) {
          matchedWindowVer = vCur;
          break;
        }
      }
      if (matchedWindowVer) {
        assignedVerId = Number(matchedWindowVer.id);
      } else if (directVer) {
        assignedVerId = Number(directVer.id);
      } else if (cTs < normTs(versionsAsc[0].created_at)) {
        assignedVerId = Number(versionsAsc[0].id);
      }
    } else if (directVer) {
      assignedVerId = Number(directVer.id);
    }

    const bucket = checksByVerId.get(assignedVerId);
    if (bucket) bucket.push(c);
  });

  const checkGroupByKey = new Map();
  let latestCheckGroupKey = null;
  versionsAsc.forEach((v) => {
    const bucket = checksByVerId.get(Number(v.id)) || [];
    if (bucket.length > 0) {
      const gKey = `checks_${v.id}`;
      checkGroupByKey.set(gKey, { anchorVer: v, checks: bucket });
      latestCheckGroupKey = gKey;
    }
  });

  const SUB_REASONING_STEPS = isZeroTokenPreview
    ? [{ key: "gather", idx: "1", label: "采集", fullLabel: "信息采集" }]
    : isV3
      ? [
          { key: "gather", idx: "1", label: "采集", fullLabel: "信息采集与基准率锚" },
          { key: "thesis", idx: "2", label: "立论", fullLabel: "全景因果立论" },
          { key: "stress", idx: "3", label: "压测", fullLabel: "满血极限压测" },
          { key: "arbiter", idx: "4", label: "终裁", fullLabel: "贝叶斯三态终裁" },
          { key: "verdict", idx: "5", label: "结论", fullLabel: "核心结论与执行" },
        ]
      : [
          { key: "gather", idx: "1", label: "采集", fullLabel: "信息采集" },
          { key: "r1_thesis", idx: "2", label: "立论", fullLabel: "多空立论" },
          { key: "judge_r1", idx: "3", label: "一审", fullLabel: "裁判一审" },
          { key: "r2_rebuttal", idx: "4", label: "辩论", fullLabel: "多空辩论" },
          { key: "judge_r2", idx: "5", label: "终审", fullLabel: "裁判终审" },
          { key: "verdict", idx: "6", label: "结论", fullLabel: "核心结论与执行" },
        ];
  const SUB_NODE_KEYS = new Set(SUB_REASONING_STEPS.map((s) => s.key));

  const macroPieces = [];
  const mdShort = (s) => {
    const m = String(s || "").match(/\d{4}-(\d{2})-(\d{2})/);
    return m ? `${m[1]}/${m[2]}` : "";
  };
  if (isZeroTokenPreview) {
    macroPieces.push(`
      <button type="button" class="ed-macro-node active" data-macro-current="1" title="一手数据采集预览（0 Token）">
        <span class="ed-macro-top">
          <span class="ed-node-dot" aria-hidden="true"></span>
          <span class="ed-step-txt">预览</span>
        </span>
        <span class="ed-step-date">0 Token</span>
      </button>
    `);
  } else {
    versionsAsc.forEach((v) => {
      const isCurrentVer = Number(v.id) === Number(p.id);
      const vTone = ratingClass(v.lights_rating);
      const dtShort = String(v.created_at || "").replace("T", " ").slice(5, 16);
      const vDate = mdShort(v.created_at);
      if (isCurrentVer) {
        macroPieces.push(`
          <button
            type="button"
            class="ed-macro-node kind-deduce tone-${vTone}"
            data-macro-current="1"
            data-ver-id="${v.id}"
            title="推演 · ${esc(v.lights_rating || "--")} (${esc(dtShort)})"
          >
            <span class="ed-macro-top">
              <span class="ed-node-dot" aria-hidden="true"></span>
              <span class="ed-step-txt">推演</span>
            </span>
            <span class="ed-step-date">${esc(vDate || "--")}</span>
          </button>
        `);
      } else {
        macroPieces.push(`
          <button
            type="button"
            class="ed-macro-node kind-deduce tone-${vTone}"
            data-ver-id="${v.id}"
            onclick="openPredictionReport(${v.id}, 'verdict_only')"
            title="切换至此版推演 · ${esc(v.lights_rating || "--")} (${esc(dtShort)})"
          >
            <span class="ed-macro-top">
              <span class="ed-node-dot" aria-hidden="true"></span>
              <span class="ed-step-txt">推演</span>
            </span>
            <span class="ed-step-date">${esc(vDate || "--")}</span>
          </button>
        `);
      }

      const vChecks = checksByVerId.get(Number(v.id)) || [];
      if (vChecks.length > 0) {
        const gKey = `checks_${v.id}`;
        const hasWarn = vChecks.some((c) => c.recommend_revision || String(c.severity || "").toUpperCase() !== "NORMAL");
        const lastCheckDate = mdShort(vChecks[vChecks.length - 1]?.check_time);
        macroPieces.push(`
          <button
            type="button"
            class="ed-macro-node kind-check ${hasWarn ? "has-alert" : ""}"
            data-macro-node="${gKey}"
            title="周中快检（共 ${vChecks.length} 次）"
          >
            <span class="ed-macro-top">
              <span class="ed-node-dot" aria-hidden="true"></span>
              <span class="ed-step-txt">快检</span>
            </span>
            <span class="ed-step-date">${esc(lastCheckDate || "--")}</span>
          </button>
        `);
      }
    });

    const revDone = Boolean(rev);
    macroPieces.push(`
      <button
        type="button"
        class="ed-macro-node kind-review ${revDone ? "is-done" : "is-pending"}"
        data-macro-node="review"
        title="${revDone ? `周末复盘 · 实盘 ${fmtPct(rev.actual_pct)}` : "待执行周末复盘"}"
      >
        <span class="ed-macro-top">
          <span class="ed-node-dot" aria-hidden="true"></span>
          <span class="ed-step-txt">复盘</span>
        </span>
        <span class="ed-step-date">${revDone ? esc(mdShort(rev.created_at) || "已完成") : "待执行"}</span>
      </button>
    `);
  }

  const subBarHtml = SUB_REASONING_STEPS.map(
    (st) => `
      <button type="button" class="ed-subnode-btn" data-subnode="${st.key}" title="${esc(st.fullLabel)}">
        <span class="ed-subnode-label">${esc(st.label)}</span>
      </button>`
  ).join("");

  const resolveInitialNode = (tab) => {
    if (isZeroTokenPreview) return "gather";
    if (tab === "verdict_only") return "verdict";
    if (tab === "latest_check") {
      return latestCheckGroupKey || (rev ? "review" : "verdict");
    }
    if (tab === "review") return "review";
    if (tab === "track") {
      return rev ? "review" : (latestCheckGroupKey || "review");
    }
    if (tab === "evidence" || tab === "gather" || tab === "search") return "gather";
    if (tab === "thesis" || tab === "stress" || tab === "arbiter") {
      return SUB_NODE_KEYS.has(tab) ? tab : "verdict";
    }
    if (tab === "rounds" || tab === "r1_thesis") return isV3 ? "thesis" : "r1_thesis";
    if (tab === "judge_r1") return isV3 ? "stress" : "judge_r1";
    if (tab === "r2_rebuttal") return isV3 ? "stress" : "r2_rebuttal";
    if (tab === "judge_r2") return isV3 ? "arbiter" : "judge_r2";
    if (tab === "logs" || tab === "__logs__") {
      return runLogs.length ? "__logs__" : (rev ? "review" : "verdict");
    }
    if (typeof tab === "string" && checkGroupByKey.has(tab)) {
      return tab;
    }
    return rev ? "review" : "verdict";
  };

  const renderSubStageStepperHtml = (nodeKey) => {
    if (isZeroTokenPreview || !SUB_NODE_KEYS.has(nodeKey)) return "";
    const idx = SUB_REASONING_STEPS.findIndex((s) => s.key === nodeKey);
    if (idx < 0) return "";
    const prevNode = idx > 0 ? SUB_REASONING_STEPS[idx - 1] : null;
    const nextNode = idx < SUB_REASONING_STEPS.length - 1 ? SUB_REASONING_STEPS[idx + 1] : null;
    if (!prevNode && !nextNode) return "";
    return `
      <footer class="ed-stage-nav" aria-label="推演环节前后切换">
        <div>
          ${
            prevNode
              ? `<button type="button" class="ed-stage-step-btn" data-step-node="${esc(prevNode.key)}">
                  <span class="ed-step-arrow">←</span>
                  <span class="ed-step-meta">上一环节</span>
                  <strong>${esc(prevNode.fullLabel || prevNode.label)}</strong>
                </button>`
              : ""
          }
        </div>
        <div>
          ${
            nextNode
              ? `<button type="button" class="ed-stage-step-btn is-next" data-step-node="${esc(nextNode.key)}">
                  <span class="ed-step-meta">下一环节</span>
                  <strong>${esc(nextNode.fullLabel || nextNode.label)}</strong>
                  <span class="ed-step-arrow">→</span>
                </button>`
              : ""
          }
        </div>
      </footer>
    `;
  };

  const renderWebSourcesLedgerHtml = (items, prefixChar = "G", defaultCat = "联网检索", bucketAttr = "") => {
    if (!Array.isArray(items) || !items.length) return "";
    return `
      <div class="ed-ledger-box" ${bucketAttr ? `data-ev-group="${esc(bucketAttr)}"` : ""}>
        ${items
          .map((w, idx) => {
            const rowId = prefixChar === "追证" ? `追证${idx + 1}` : `${prefixChar}${idx + 1}`;
            const domId = prefixChar === "追证" ? `ev-row-F${idx + 1}` : `ev-row-${rowId}`;
            const cat = w.kind || w.source_tier || defaultCat;
            const dt = w.date ? ` <span class="ed-ledger-date">${esc(w.date)}</span>` : "";
            const titleStr = w.title || w.url || "外部参考来源";
            const titleHtml = w.url
              ? `<a href="${esc(w.url)}" target="_blank" rel="noopener noreferrer" class="ed-ledger-link">${esc(titleStr)} ↗</a>`
              : `<strong>${esc(titleStr)}</strong>`;
            const srcName = w.site || w.source || "";
            const siteTail = srcName && srcName !== cat ? ` <span class="ed-ledger-site">· ${esc(srcName)}</span>` : "";
            const snip = w.snippet && w.snippet !== titleStr ? `<div class="ed-ledger-snip">${esc(w.snippet)}</div>` : "";
            return `<div class="ed-ledger-row" id="${esc(domId)}" ${bucketAttr ? `data-ev-bucket="${esc(bucketAttr)}"` : ""}>
              <span class="ed-ledger-id">${esc(rowId)}</span>
              <span class="ed-ledger-cat" title="${esc(cat)}">${esc(cat)}</span>
              <div class="ed-ledger-txt"><div>${titleHtml}${dt}${siteTail}</div>${snip}</div>
            </div>`;
          })
          .join("")}
      </div>
    `;
  };

  const renderNodeStageHtml = (nodeKey) => {
    // Standalone Run Logs View
    if (nodeKey === "__logs__") {
      return `
        <section class="ed-chapter ed-stage-panel" id="stage-run-logs">
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">运行日志 <span class="ed-chapter-count">${runLogs.length}</span></h3>
              <div class="ed-chapter-sub">记录本次多智能体推演各阶段耗时与接口进度</div>
            </div>
            <button type="button" class="toggle-all-btn" onclick="toggleReportRunLogsView()">← 返回报告</button>
          </header>
          ${
            runLogs.length
              ? `<div class="live-log-timeline">
                  ${runLogs
                    .map(
                      (lg) => `
                    <div class="live-log-item ${lg.step === "error" ? "is-error" : ""}">
                      <span class="ed-log-mark">${lg.step === "error" ? "✕" : "·"}</span>
                      <span class="live-log-ts">${esc(String(lg.ts || "").replace("T", " ").slice(11, 19))}</span>
                      ${lg.pct != null ? `<span class="live-log-pct">${lg.pct}%</span>` : ""}
                      <span style="flex:1;">${esc(lg.message || lg.label || "")}</span>
                    </div>`
                    )
                    .join("")}
                </div>`
              : `<div class="ed-quiet-note">当前推演记录未保存分步运行日志。</div>`
          }
        </section>
      `;
    }

    // Sub-node 01: 采集 (Categorized, Filterable, Full-Width Readable Evidence Ledger)
    if (nodeKey === "gather") {
      const bucketCounts = { qt: 0, chip: 0, fin: 0, risk: 0, news: 0, web: r1WebItems.length, macro: macroEvItems.length };
      stockEvItems.forEach((ev) => {
        const b = classifyEvidenceBucket(ev.id);
        if (b in bucketCounts) bucketCounts[b] += 1;
      });
      const totalGatherCount = allEvItems.length + r1WebItems.length;
      const filterSpecs = [
        { key: "all", label: "全部材料", count: totalGatherCount },
        { key: "qt", label: "行情与技术", count: bucketCounts.qt },
        { key: "chip", label: "资金与筹码", count: bucketCounts.chip },
        { key: "fin", label: "财务与估值", count: bucketCounts.fin },
        { key: "risk", label: "风控与治理", count: bucketCounts.risk },
        { key: "news", label: "公告与资讯", count: bucketCounts.news },
        { key: "web", label: "前置联网检索", count: bucketCounts.web },
        { key: "macro", label: "宏观与市场生态", count: bucketCounts.macro },
      ].filter((f) => f.key === "all" || f.count > 0);

      const bp = dp.bayesian_prior && typeof dp.bayesian_prior === "object" ? dp.bayesian_prior : (arb.bayesian_prior && typeof arb.bayesian_prior === "object" ? arb.bayesian_prior : null);
      const priorRangeText = bp
        ? bp.p10_pct != null && bp.p90_pct != null
          ? `历史 P10 ~ P90 区间 ${fmtPct(bp.p10_pct)} ~ ${fmtPct(bp.p90_pct)}${bp.historical_ev_pct != null ? ` · 样本均值 ${fmtPct(bp.historical_ev_pct)}` : ""}`
          : Array.isArray(bp.empirical_iqr_pct) && bp.empirical_iqr_pct.length === 2
            ? `历史四分位带 ${fmtPct(bp.empirical_iqr_pct[0])} ~ ${fmtPct(bp.empirical_iqr_pct[1])}`
            : ""
        : "";
      const priorBannerHtml = bp
        ? `<div class="ed-prior-strip" aria-label="Python 历史基准">
            <div class="ed-prior-meta">
              <div class="ed-prior-title-row">
                <span class="ed-prior-title">Python 历史基准</span>
                <span class="ed-prior-window">近 ${bp.sample_count ?? bp.sample_size ?? "--"} 个 ${bp.horizon_days ?? bp.window_days ?? "--"} 日滚动窗口 · 波动分界 ±${bp.threshold_pct ?? "--"}%</span>
              </div>
              ${priorRangeText ? `<div class="ed-prior-range">${esc(priorRangeText)}</div>` : ""}
            </div>
            <div class="ed-prior-rates">
              <div class="ed-prior-rate">
                <span class="ed-prior-rate-k">上行突破</span>
                <span class="ed-prior-rate-v up">${bp.prior_bull_pct ?? bp.up_pct ?? "--"}%</span>
              </div>
              <div class="ed-prior-rate">
                <span class="ed-prior-rate-k">基准震荡</span>
                <span class="ed-prior-rate-v">${bp.prior_base_pct ?? bp.flat_pct ?? "--"}%</span>
              </div>
              <div class="ed-prior-rate">
                <span class="ed-prior-rate-k">下行回撤</span>
                <span class="ed-prior-rate-v down">${bp.prior_bear_pct ?? bp.down_pct ?? "--"}%</span>
              </div>
            </div>
          </div>`
        : "";

      return `
        <section class="ed-chapter ed-stage-panel" id="stage-gather">
          ${reportDataWarnHtml}
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">信息采集 <span class="ed-chapter-count">${totalGatherCount}</span></h3>
              <div class="ed-chapter-sub">所有量化行情、财报筹码、公告资讯及前置联网材料原件，支持按维度筛选核查</div>
            </div>
            ${
              sourcesEntries.length
                ? `<span class="ed-meta-stat">数据源 ${dp.ok_source_count ?? "--"} / ${dp.total_source_count ?? sourcesEntries.length} 连通</span>`
                : ""
            }
          </header>
          ${priorBannerHtml}

          <div class="ed-filter-bar" id="ed-gather-filters" role="tablist" aria-label="采集材料分类筛选">
            ${filterSpecs
              .map(
                (f, i) =>
                  `<button type="button" class="ed-filter-pill ${i === 0 ? "active" : ""}" data-ev-filter="${f.key}">${esc(f.label)} <span class="ed-filter-cnt">${f.count}</span></button>`
              )
              .join("")}
          </div>

          <div class="ed-panel ed-ledger-card" data-ev-section="stock">
            <div class="ed-section-label">个股专属一手证据 (${stockEvItems.length})</div>
            <div class="ed-ledger-box">
              ${
                stockEvItems.length
                  ? stockEvItems
                      .map((ev) => {
                        const b = classifyEvidenceBucket(ev.id);
                        return `<div class="ed-ledger-row" id="ev-row-${esc(ev.id)}" data-ev-bucket="${b}">
                          <span class="ed-ledger-id">${esc(ev.id)}</span>
                          <span class="ed-ledger-cat" title="${esc(ev.category)}">${esc(ev.category)}</span>
                          <div class="ed-ledger-txt">${esc(ev.text)}</div>
                        </div>`;
                      })
                      .join("")
                  : `<div class="muted small" style="padding:12px 0;">暂无结构化个股专属证据条目</div>`
              }
            </div>
          </div>

          ${
            r1WebItems.length
              ? `<div class="ed-panel ed-ledger-card" data-ev-section="web">
                  <div class="ed-section-label">首轮前置联网增量检索 (G1 ~ G${r1WebItems.length})</div>
                  ${renderWebSourcesLedgerHtml(r1WebItems, "G", "联网检索", "web")}
                </div>`
              : ""
          }

          ${
            macroEvItems.length
              ? foldSection(
                  "市场与宏观环境",
                  `${macroEvItems.length} 条`,
                  `<div class="ed-ledger-box">
                    ${macroEvItems
                      .map(
                        (ev) => `<div class="ed-ledger-row" id="ev-row-${esc(ev.id)}" data-ev-bucket="macro">
                          <span class="ed-ledger-id">${esc(ev.id)}</span>
                          <span class="ed-ledger-cat" title="${esc(ev.category)}">${esc(ev.category)}</span>
                          <div class="ed-ledger-txt">${esc(ev.text)}</div>
                        </div>`
                      )
                      .join("")}
                  </div>`,
                  { attrs: 'data-ev-section="macro"' }
                )
              : ""
          }

          ${
            sourcesEntries.length
              ? `<details class="ed-feed-health-bar">
                  <summary>
                    <span>查看底层接口连通明细（${dp.ok_source_count ?? "--"} / ${dp.total_source_count ?? sourcesEntries.length} 正常）</span>
                    ${CHEVRON_SVG}
                  </summary>
                  <div class="ed-feed-tags">
                    ${sourcesEntries
                      .map(([k, v]) => `<span class="ev-tag ${v === "ok" ? "" : "is-failed"}">${esc(SOURCE_CN_MAP[k] || k)}: ${esc(v)}</span>`)
                      .join("")}
                  </div>
                </details>`
              : ""
          }
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    // V3 Sub-node 02: 全景因果立论 ("thesis") — Editorial magazine layout matching original 立论
    if (nodeKey === "thesis") {
      const thDirMap = { UP: "看多上行假说", DOWN: "看空防守假说", SIDEWAYS: "区间震荡假说" };
      const thDir = String(thesis.primary_direction || p.expected_direction || "SIDEWAYS").toUpperCase();
      const thSideCls = thDir === "UP" ? "bull" : thDir === "DOWN" ? "bear" : "judge";
      const pillars = Array.isArray(thesis.pillars) ? thesis.pillars : [];
      const thCit = thesis.citation_audit || null;
      const sanityNotes = Array.isArray(thesis.raw_data_sanity_check)
        ? thesis.raw_data_sanity_check.filter(Boolean)
        : thesis.raw_data_sanity_check
          ? [String(thesis.raw_data_sanity_check)]
          : [];
      const thMetaParts = [
        thesis.prior_confidence != null ? `初始把握 ${thesis.prior_confidence}%` : "",
        thCit
          ? `引证命中 ${(thCit.verified_ids || []).length} 项${
              (thCit.unverified_refs || []).length ? ` · 存疑 ${thCit.unverified_refs.length}` : ""
            }`
          : "",
      ].filter(Boolean);

      return `
        <section class="ed-chapter ed-stage-panel" id="stage-v3-thesis">
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">全景立论</h3>
              <div class="ed-chapter-sub">无预设立场通盘审视 45 源证据与历史基准率锚，提炼 4 根附带可证伪前提的承重支柱</div>
            </div>
            <button type="button" class="toggle-all-btn" data-toggle-scope="#stage-v3-thesis">收起全部</button>
          </header>

          <div class="inner-block ed-panel ed-versus-panel">
            <div class="side-box ${thSideCls}">
              <div class="ed-side-head">
                <div class="ed-side-title">
                  <span class="ed-dot ${thSideCls}"></span>
                  <span>${esc(thDirMap[thDir] || "核心假说与主叙事")}</span>
                </div>
                ${thMetaParts.length ? `<span class="ed-meta-stat">${esc(thMetaParts.join(" · "))}</span>` : ""}
              </div>
              ${
                thesis.core_hypothesis
                  ? `<div class="ed-thesis-banner ${thSideCls}">${formatReadableProseHtml(thesis.core_hypothesis, evLookup)}</div>`
                  : ""
              }
              ${
                thesis.thesis_narrative
                  ? clampBlock(`<div class="ed-observation-prose">${formatReadableProseHtml(thesis.thesis_narrative, evLookup)}</div>`, 5)
                  : ""
              }
            </div>
          </div>

          ${
            pillars.length
              ? `<div class="ed-panel">
                  <div class="ed-section-label">
                    <span>承重逻辑支柱 (${pillars.length})</span>
                    <span class="ed-meta-stat">悬停或点击文内标号可溯源原件</span>
                  </div>
                  <div class="ed-hairline-claims">
                    ${pillars
                      .map((pl, idx) => {
                        const pid = pl.id || `P${idx + 1}`;
                        const rawW = Number(pl.weight);
                        const wPct =
                          pl.weight != null && Number.isFinite(rawW)
                            ? Math.round(rawW > 0 && rawW <= 1.0 ? rawW * 100 : rawW)
                            : null;
                        const detailRows = [
                          pl.causal_chain
                            ? `<div class="arg-evidence-text">${formatReadableProseHtml(pl.causal_chain, evLookup)}</div>`
                            : "",
                          pl.falsifiable_premise
                            ? `<div class="ed-dispute-row ed-premise-row"><span class="ed-dispute-k judge">证伪前提</span><div>${formatReadableProseHtml(pl.falsifiable_premise, evLookup)}</div></div>`
                            : "",
                        ]
                          .filter(Boolean)
                          .join("");
                        return renderClaimCard({
                          index: idx + 1,
                          claim: pl.title || "核心承重支柱",
                          kindTag: pid,
                          evidenceHtml: detailRows,
                          refs: pl.evidence_refs || [],
                          tone: thSideCls,
                          rightMeta: wPct != null ? `权重 ${wPct}%` : "",
                          defaultOpen: true,
                          evLookup,
                        });
                      })
                      .join("")}
                  </div>
                </div>`
              : `<div class="ed-quiet-note">当前记录未包含结构化立论支柱明细。</div>`
          }

          ${
            sanityNotes.length
              ? foldSection(
                  "数据口径与排雷核查",
                  `${sanityNotes.length} 项`,
                  `<div class="ed-sub-drawer">${sanityNotes
                    .map((sn) => `<div class="ed-footnote-row"><span class="ed-micro-k">口径核查</span><span>${formatReadableProseHtml(sn, evLookup)}</span></div>`)
                    .join("")}</div>`
                )
              : ""
          }
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    // V3 Sub-node 03: 满血极限压测 ("stress") — Editorial magazine layout matching original 一审/辩论
    if (nodeKey === "stress") {
      const surv =
        stress.survival && typeof stress.survival === "object"
          ? stress.survival
          : stress.survival_ledger && typeof stress.survival_ledger === "object"
            ? stress.survival_ledger
            : {};
      const survCounts = surv.counts && typeof surv.counts === "object" ? surv.counts : {};
      const cSurv = survCounts.SURVIVED ?? surv.survived_count ?? 0;
      const cWeak = survCounts.WEAKENED ?? surv.weakened_count ?? 0;
      const cFail = survCounts.FALSIFIED ?? surv.falsified_count ?? 0;
      const audits = Array.isArray(stress.pillar_audits) ? stress.pillar_audits : [];
      const tailRisks = Array.isArray(stress.unpriced_tail_risks) ? stress.unpriced_tail_risks.filter(Boolean) : [];
      const thPillarMap = new Map(
        (Array.isArray(thesis.pillars) ? thesis.pillars : []).map((pl, idx) => [String(pl.id || `P${idx + 1}`).toUpperCase(), pl])
      );
      const stampSpec = (verdictStr) => {
        const v = String(verdictStr || "SURVIVED").toUpperCase();
        if (v === "FALSIFIED") return { tone: "bull", metaTone: "err", text: "压测未过" };
        if (v === "WEAKENED") return { tone: "judge", metaTone: "warn", text: "承压预警" };
        return { tone: "bear", metaTone: "ok", text: "压测通过" };
      };
      const stressModelStr = stress.stress_model || stress.stress_provider_name || "";
      const collabLabel = stressModelStr
        ? `${stressModelStr}${stress.fallback_note || stress.stress_fallback_used ? " · 回退主引擎" : stress.is_heterogeneous || stress.stress_heterogeneous ? " · 异构盲审" : ""}`
        : "";

      return `
        <section class="ed-chapter ed-stage-panel" id="stage-v3-stress">
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">压力测试</h3>
              <div class="ed-chapter-sub">无上限深度推理 + 按需实时联网搜证，对主假设做方向对称的反向破坏性压力测试</div>
            </div>
            <button type="button" class="toggle-all-btn" data-toggle-scope="#stage-v3-stress">收起全部</button>
          </header>

          <div class="ed-front-figures is-stage-strip" aria-label="支柱压测概览">
            <div class="ed-front-fig">
              <span class="ed-front-fig-k">加权压测存活率</span>
              <span class="ed-front-fig-v">${surv.weighted_survival_pct != null ? `${surv.weighted_survival_pct}%` : "--"}</span>
              <span class="ed-front-fig-s">按立论支柱权重折算</span>
            </div>
            <div class="ed-front-fig">
              <span class="ed-front-fig-k">支柱核验分布</span>
              <span class="ed-front-fig-v"><span class="down">${cSurv}</span> <i>/</i> <span>${cWeak}</span> <i>/</i> <span class="up">${cFail}</span></span>
              <span class="ed-front-fig-s">通过 · 承压 · 未过</span>
            </div>
            <div class="ed-front-fig">
              <span class="ed-front-fig-k">实时联网追证</span>
              <span class="ed-front-fig-v">${vWebItems.length} <i>条</i></span>
              <span class="ed-front-fig-s">${esc(collabLabel || "深度反向破坏性核查")}</span>
            </div>
          </div>

          ${
            stress.stress_headline || stress.stress_narrative || surv.human_interpretation
              ? `<div class="ed-panel">
                  <div class="ed-side-head">
                    <div class="ed-side-title">
                      <span class="ed-dot bear"></span>
                      <span>反向压测总评与反事实推演</span>
                    </div>
                    <span class="ed-meta-stat">逐项审计 ${audits.length} 根支柱</span>
                  </div>
                  ${
                    stress.stress_headline
                      ? `<div class="ed-thesis-banner bear">${formatReadableProseHtml(stress.stress_headline, evLookup)}</div>`
                      : ""
                  }
                  ${
                    stress.stress_narrative
                      ? clampBlock(`<div class="ed-observation-prose">${formatReadableProseHtml(stress.stress_narrative, evLookup)}</div>`, 5)
                      : ""
                  }
                  ${
                    surv.human_interpretation
                      ? `<div class="ed-audit-strip"><span class="ed-micro-k">存活评估</span><span>${esc(surv.human_interpretation)}</span></div>`
                      : ""
                  }
                </div>`
              : ""
          }

          ${
            audits.length
              ? `<div class="ed-panel">
                  <div class="ed-section-label">
                    <span>承重支柱逐项核验 (${audits.length})</span>
                    <span class="ed-meta-stat">点击标号可跳转原件</span>
                  </div>
                  <div class="ed-hairline-claims">
                    ${audits
                      .map((au, idx) => {
                        const pid = String(au.pillar_id || `P${idx + 1}`).toUpperCase();
                        const origP = thPillarMap.get(pid) || {};
                        const st = stampSpec(au.verdict);
                        const pTitle = au.target_claim || au.pillar_title || origP.title || "立论支柱核查";
                        const attackDim = au.audit_dimension || au.attack_angle || "";
                        const rawRefs = au.counter_evidence_refs || au.evidence_refs || [];
                        const refs = Array.isArray(rawRefs) && rawRefs.length
                          ? rawRefs
                          : extractInlineEvidenceRefs(`${au.stress_finding || ""} ${au.impact_on_thesis || ""}`);
                        const structuredRows = [
                          attackDim
                            ? `<div class="ed-dispute-row"><span class="ed-dispute-k">施压切口</span><div><p class="ed-prose-p">${esc(attackDim)}</p></div></div>`
                            : "",
                          au.stress_finding
                            ? `<div class="ed-dispute-row"><span class="ed-dispute-k bear">核查发现</span><div>${formatReadableProseHtml(au.stress_finding, evLookup)}</div></div>`
                            : "",
                          au.impact_on_thesis
                            ? `<div class="ed-dispute-row"><span class="ed-dispute-k judge">逻辑冲击</span><div>${formatReadableProseHtml(au.impact_on_thesis, evLookup)}</div></div>`
                            : "",
                        ]
                          .filter(Boolean)
                          .join("");
                        return renderClaimCard({
                          index: idx + 1,
                          claim: pTitle,
                          kindTag: pid,
                          evidenceHtml: `<div class="ed-dispute-grid">${structuredRows}</div>`,
                          refs,
                          tone: st.tone,
                          rightMeta: st.text,
                          rightMetaTone: st.metaTone,
                          defaultOpen: true,
                          evLookup,
                        });
                      })
                      .join("")}
                  </div>
                </div>`
              : ""
          }

          ${
            tailRisks.length
              ? `<section class="ed-mag-section" aria-label="未定价尾部暗礁">
                  <header class="ed-mag-head">
                    <h4 class="ed-mag-title">立论遗漏的未定价暗礁</h4>
                    <span class="ed-mag-sub">支柱之外潜在的流动性、制度或日历催化冲击</span>
                  </header>
                  <div class="ed-mag-list">
                    ${tailRisks
                      .map((tr, idx) => {
                        const label = typeof tr === "object" ? (tr.title || tr.risk || `暗礁 0${idx + 1}`) : `暗礁 0${idx + 1}`;
                        const body = typeof tr === "object" ? (tr.impact_prose || tr.mechanism || tr.detail || tr.impact || "") : String(tr);
                        const trRefs = typeof tr === "object" && Array.isArray(tr.evidence_refs) ? tr.evidence_refs : [];
                        return `
                          <div class="ed-mag-row">
                            <div class="ed-mag-side tone-down">
                              <span class="ed-mag-label">${esc(label)}</span>
                              <span class="ed-mag-hint">尾部风险</span>
                            </div>
                            <div class="ed-mag-body">${formatReadableProseHtml(body, evLookup)}${renderEvidenceRefPills(trRefs, evLookup)}</div>
                          </div>`;
                      })
                      .join("")}
                  </div>
                </section>`
              : ""
          }

          ${
            vWebItems.length
              ? foldSection(
                  "压测实时联网追证",
                  `${vWebItems.length} 条`,
                  renderWebSourcesLedgerHtml(vWebItems, "V", "压测核查", "web")
                )
              : ""
          }
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    // V3 Sub-node 04: 贝叶斯三态终裁 ("arbiter") — Editorial magazine layout matching original 终审
    if (nodeKey === "arbiter") {
      const payoff = arb.payoff_ledger && typeof arb.payoff_ledger === "object" ? arb.payoff_ledger : {};
      const scenarios = Array.isArray(payoff.scenarios) && payoff.scenarios.length
        ? payoff.scenarios
        : Array.isArray(arb.scenarios)
          ? arb.scenarios
          : [];
      const humanNotes = payoff.human_interpretations && typeof payoff.human_interpretations === "object" ? payoff.human_interpretations : {};
      const watchDates = Array.isArray(arb.key_watch_dates) ? arb.key_watch_dates.filter(Boolean) : [];

      const byReg = new Map(scenarios.map((s) => [String(s.regime || "").toUpperCase(), s]));
      const orderedRegimes = [
        { key: "BULL_BREAKOUT", fallbackLabel: "上行突破", sideTone: "tone-up" },
        { key: "BASE_REGIME", fallbackLabel: "基准运行", sideTone: "tone-warn" },
        { key: "BEAR_BREAKDOWN", fallbackLabel: "下行破位", sideTone: "tone-down" },
      ];
      const bullProb = byReg.get("BULL_BREAKOUT")?.probability_pct;
      const baseProb = byReg.get("BASE_REGIME")?.probability_pct;
      const bearProb = byReg.get("BEAR_BREAKDOWN")?.probability_pct;
      const erVal = payoff.expected_return_pct != null ? Number(payoff.expected_return_pct) : null;
      const erTone = erVal != null ? (erVal > 0.15 ? "up" : erVal < -0.15 ? "down" : "") : "";
      const prVal = payoff.payoff_asymmetry_ratio != null ? Number(payoff.payoff_asymmetry_ratio) : null;
      const prTone = prVal != null ? (prVal >= 1.25 ? "up" : prVal <= 0.8 ? "down" : "") : "";

      return `
        <section class="ed-chapter ed-stage-panel" id="stage-v3-arbiter">
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">三态终裁</h3>
              <div class="ed-chapter-sub">以历史基准率为锚，按支柱压测存活率完成贝叶斯概率位移与连续无断层赔率树精算</div>
            </div>
            <button type="button" class="toggle-all-btn" data-toggle-scope="#stage-v3-arbiter">收起全部</button>
          </header>

          ${
            erVal != null || scenarios.length
              ? `<div class="ed-front-figures is-stage-strip" aria-label="终裁量化精算概览">
                  <div class="ed-front-fig">
                    <span class="ed-front-fig-k">数学期望 E[R]</span>
                    <span class="ed-front-fig-v ${erTone}">${erVal != null ? fmtPct(erVal) : "--"}</span>
                    <span class="ed-front-fig-s">三态连续概率加权</span>
                  </div>
                  <div class="ed-front-fig">
                    <span class="ed-front-fig-k">盈亏赔率比</span>
                    <span class="ed-front-fig-v ${prTone}">${prVal != null ? `${prVal.toFixed(2)}x` : "--"}</span>
                    <span class="ed-front-fig-s">${
                      payoff.weighted_upside_pct != null && payoff.weighted_downside_pct != null
                        ? `上行 +${payoff.weighted_upside_pct}% / 下行 -${payoff.weighted_downside_pct}%`
                        : "潜在盈亏空间对称度"
                    }</span>
                  </div>
                  <div class="ed-front-fig">
                    <span class="ed-front-fig-k">后验三态分布</span>
                    <span class="ed-front-fig-v"><span class="up">${bullProb ?? "--"}%</span> <i>/</i> <span>${baseProb ?? "--"}%</span> <i>/</i> <span class="down">${bearProb ?? "--"}%</span></span>
                    <span class="ed-front-fig-s">上行 · 基准 · 下行</span>
                  </div>
                </div>`
              : ""
          }

          ${
            arb.arbiter_narrative || arb.bayesian_shift_reason || arb.prior_version_audit || humanNotes.bayesian
              ? `<div class="ed-panel">
                  <div class="ed-side-head">
                    <div class="ed-side-title">
                      <span class="ed-dot judge"></span>
                      <span>概率位移与终裁综述</span>
                    </div>
                    ${p.confidence != null ? `<span class="ed-meta-stat">终裁置信度 ${p.confidence}%</span>` : ""}
                  </div>
                  ${
                    arb.arbiter_narrative
                      ? clampBlock(`<div class="ed-observation-prose">${formatReadableProseHtml(arb.arbiter_narrative, evLookup)}</div>`, 5)
                      : ""
                  }
                  ${
                    arb.bayesian_shift_reason
                      ? `<div class="ed-audit-strip"><span class="ed-micro-k">先验位移</span><span>${formatReadableProseHtml(arb.bayesian_shift_reason, evLookup)}</span></div>`
                      : humanNotes.bayesian
                        ? `<div class="ed-audit-strip"><span class="ed-micro-k">先验校准</span><span>${esc(humanNotes.bayesian)}</span></div>`
                        : ""
                  }
                  ${
                    arb.prior_version_audit
                      ? `<div class="ed-footnote-row" style="margin-top:8px;"><span class="ed-micro-k">版本修正</span><span>${esc(arb.prior_version_audit)}</span></div>`
                      : ""
                  }
                </div>`
              : ""
          }

          ${
            scenarios.length
              ? `<section class="ed-mag-section" aria-label="三态情景与触发边界">
                  <header class="ed-mag-head">
                    <h4 class="ed-mag-title">三态情景与触发边界</h4>
                    <span class="ed-mag-sub">连续无断层赔率走廊 · 后验概率合计 100%</span>
                  </header>
                  <div class="ed-mag-list">
                    ${orderedRegimes
                      .map((rg) => {
                        const sc = byReg.get(rg.key);
                        if (!sc) return "";
                        const deltaVal = sc.prior_delta_pct != null ? Number(sc.prior_delta_pct) : null;
                        const deltaStr =
                          deltaVal != null ? ` · 较先验 ${deltaVal >= 0 ? "+" : ""}${deltaVal.toFixed(1)}%` : "";
                        const pxBand =
                          Array.isArray(sc.price_band) && sc.price_band.length === 2
                            ? `（¥${fmtPrice(sc.price_band[0])} ~ ¥${fmtPrice(sc.price_band[1])}）`
                            : "";
                        return `
                          <div class="ed-mag-row ed-scenario-row">
                            <div class="ed-mag-side ${rg.sideTone}">
                              <span class="ed-mag-label">${esc(sc.label || rg.fallbackLabel)} · ${sc.probability_pct ?? "--"}%</span>
                              <span class="ed-mag-hint">${fmtPct(sc.low_pct)} ~ ${fmtPct(sc.high_pct)}${esc(deltaStr)}</span>
                            </div>
                            <div class="ed-mag-body">
                              ${
                                sc.scenario_prose
                                  ? clampBlock(formatReadableProseHtml(sc.scenario_prose, evLookup), 3)
                                  : ""
                              }
                              ${
                                sc.trigger_condition
                                  ? `<div class="ed-footnote-row" style="margin-top:6px;"><span class="ed-micro-k">盘口触发</span><span>${esc(sc.trigger_condition)}${pxBand ? ` ${esc(pxBand)}` : ""}</span></div>`
                                  : ""
                              }
                            </div>
                          </div>`;
                      })
                      .join("")}
                  </div>
                </section>`
              : ""
          }

          ${
            rationaleClaims.length
              ? `<div class="ed-panel">
                  <div class="ed-section-label">
                    <span>分项终裁依据 (${rationaleClaims.length})</span>
                    <span class="ed-meta-stat">综合立论与压测后的采信要点</span>
                  </div>
                  <div class="ed-hairline-claims" id="verdict-rationale-block">
                    ${rationaleClaims
                      .map((c, idx) =>
                        renderClaimCard({
                          index: idx + 1,
                          claim: c.claim,
                          evidence: c.evidence,
                          refs: c.refs || [],
                          tone: "judge",
                          defaultOpen: true,
                          evLookup,
                        })
                      )
                      .join("")}
                  </div>
                </div>`
              : ""
          }

          ${
            watchDates.length
              ? `<section class="ed-mag-section">
                  <header class="ed-mag-head">
                    <h4 class="ed-mag-title">本周关键盯盘日历</h4>
                    <span class="ed-mag-sub">按交易日拆解的盘中量价与事件核验节点</span>
                  </header>
                  <div class="ed-mag-list">
                    ${watchDates
                      .map((rawW, idx) => {
                        const w = parseWatchDateItem(rawW, idx);
                        return `
                          <div class="ed-mag-row">
                            <div class="ed-mag-side tone-neutral">
                              <span class="ed-mag-label">${esc(w.mainLabel)}</span>
                              <span class="ed-mag-hint">${esc(w.subLabel)}</span>
                            </div>
                            <div class="ed-mag-body">${formatReadableProseHtml(w.body, evLookup)}</div>
                          </div>`;
                      })
                      .join("")}
                  </div>
                </section>`
              : ""
          }

          ${
            verdictWebSources.length
              ? foldSection("终裁修正检索", `${verdictWebSources.length} 条`, renderWebSourcesLedgerHtml(verdictWebSources, "R", "修正检索"))
              : ""
          }
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    // Sub-node 02: 立论 (Unified backdrop, open-by-default crisp arguments & search sources)
    if (nodeKey === "r1_thesis") {
      return `
        <section class="ed-chapter ed-stage-panel" id="stage-r1-thesis">
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">多空立论</h3>
              <div class="ed-chapter-sub">多空双方基于同一份一手证据卷宗独立构建核心逻辑，悬停或点击文内标号可溯源原件</div>
            </div>
            <button type="button" class="toggle-all-btn" data-toggle-scope="#stage-r1-thesis">收起全部</button>
          </header>

          <div class="inner-block ed-panel ed-versus-panel">
            <div class="versus-grid">
              ${renderSideR1("bull", "多方立论", p.bull_r1)}
              ${renderSideR1("bear", "空方风控", p.bear_r1)}
            </div>
          </div>
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    // Sub-node 03: 一审 (Paragraph-formatted Judge R1 Observation + Open Disputes + Followup Search + Questions)
    if (nodeKey === "judge_r1") {
      const qBull = j1.questions_for_bull || [];
      const qBear = j1.questions_for_bear || [];
      return `
        <section class="ed-chapter ed-stage-panel" id="stage-judge-r1">
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">裁判一审</h3>
              <div class="ed-chapter-sub">审计首轮多空证据真实性，针对核心分歧发起联网追证，并向双方下达二轮必答题</div>
            </div>
            ${
              disputes.length
                ? `<button type="button" class="toggle-all-btn" data-toggle-scope="#stage-judge-r1">收起全部</button>`
                : ""
            }
          </header>

          ${
            j1.preliminary_observation || envCitSummaryHtml || fcData.overall_verification || j1.evidence_audit
              ? `<div class="ed-panel">
                  <div class="ed-side-head" style="margin-bottom:10px;">
                    <div class="ed-side-title">
                      <span class="ed-dot judge"></span>
                      <span>一审庭审综述与引证审计</span>
                    </div>
                    <span class="ed-meta-stat">提炼 ${disputes.length} 项核心分歧</span>
                  </div>
                  ${
                    j1.preliminary_observation
                      ? clampBlock(`<div class="ed-observation-prose">${formatReadableProseHtml(j1.preliminary_observation, evLookup)}</div>`, 4)
                      : ""
                  }
                  ${envCitSummaryHtml}
                  ${fcData.overall_verification ? `<div class="ed-footnote-row" style="margin-top:10px;"><span class="ed-micro-k">核验结论</span><span>${esc(fcData.overall_verification)}</span></div>` : ""}
                  ${j1.evidence_audit ? `<div class="ed-footnote-row" style="margin-top:6px;"><span class="ed-micro-k">引证审查</span><span>${esc(j1.evidence_audit)}</span></div>` : ""}
                </div>`
              : ""
          }

          ${
            disputes.length
              ? `<div class="ed-panel">
                  <div class="ed-section-label">核心争议焦点逐项核验 (${disputes.length})</div>
                  <div class="ed-hairline-claims">
                    ${disputes
                      .map((d, idx) => {
                        const topic = d.topic || "核心争议";
                        const fcItem = fcMap[String(topic).trim()] || (fcData.dispute_verifications || [])[idx];
                        const fcTag = fcItem
                          ? `多方${fcItem.bull_claim_status || "--"} · 空方${fcItem.bear_claim_status || "--"}`
                          : "";
                        const structuredRows = [
                          d.bull_claim ? `<div class="ed-dispute-row"><span class="ed-dispute-k bull">多方主张</span><div>${formatReadableProseHtml(d.bull_claim, evLookup)}</div></div>` : "",
                          d.bear_claim ? `<div class="ed-dispute-row"><span class="ed-dispute-k bear">空方主张</span><div>${formatReadableProseHtml(d.bear_claim, evLookup)}</div></div>` : "",
                          fcItem?.verified_facts ? `<div class="ed-dispute-row"><span class="ed-dispute-k judge">裁判核实</span><div>${formatReadableProseHtml(fcItem.verified_facts, evLookup)}</div></div>` : "",
                          d.why_it_matters ? `<div class="ed-dispute-row"><span class="ed-dispute-k">胜负权重</span><div>${formatReadableProseHtml(d.why_it_matters, evLookup)}</div></div>` : "",
                          fcItem?.unverified_gaps ? `<div class="ed-dispute-row"><span class="ed-dispute-k">待查盲区</span><div>${formatReadableProseHtml(fcItem.unverified_gaps, evLookup)}</div></div>` : "",
                        ]
                          .filter(Boolean)
                          .join("");
                        return renderClaimCard({
                          index: idx + 1,
                          claim: topic,
                          kindTag: fcTag,
                          evidenceHtml: `<div class="ed-dispute-grid">${structuredRows}</div>`,
                          tone: "judge",
                          defaultOpen: true,
                          evLookup,
                        });
                      })
                      .join("")}
                  </div>
                </div>`
              : ""
          }

          ${
            followupSources.length
              ? foldSection("定向联网追证", `${followupSources.length} 条`, renderWebSourcesLedgerHtml(followupSources, "追证", "争议追证"))
              : ""
          }

          ${
            qBull.length || qBear.length
              ? foldSection(
                  "二轮必答题",
                  `${qBull.length + qBear.length} 问`,
                  `<div class="two-col">
                    <div class="ed-q-box bull">
                      <div class="ed-q-head">质证多方 (${qBull.length})</div>
                      <div class="ed-q-list">${qBull.map((q, i) => `<div class="ed-q-item"><span class="ed-q-num">${i + 1}.</span><span>${esc(q)}</span></div>`).join("") || "--"}</div>
                    </div>
                    <div class="ed-q-box bear">
                      <div class="ed-q-head">质证空方 (${qBear.length})</div>
                      <div class="ed-q-list">${qBear.map((q, i) => `<div class="ed-q-item"><span class="ed-q-num">${i + 1}.</span><span>${esc(q)}</span></div>`).join("") || "--"}</div>
                    </div>
                  </div>`
                )
              : ""
          }
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    // Sub-node 04: 辩论
    if (nodeKey === "r2_rebuttal") {
      return `
        <section class="ed-chapter ed-stage-panel" id="stage-r2-rebuttal">
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">多空辩论</h3>
              <div class="ed-chapter-sub">双方结合一审追证新事实正面反驳对方漏洞，并逐条回答裁判质证</div>
            </div>
            ${
              hasRound2
                ? `<button type="button" class="toggle-all-btn" data-toggle-scope="#stage-r2-rebuttal">收起全部</button>`
                : ""
            }
          </header>

          ${
            hasRound2
              ? `<div class="inner-block ed-panel ed-versus-panel">
                  <div class="versus-grid">
                    ${renderSideR2("bull", "多方反击", p.bull_r2)}
                    ${renderSideR2("bear", "空方反击", p.bear_r2)}
                  </div>
                </div>`
              : `<div class="ed-quiet-note">本场为单轮直裁记录（无第 2 轮交叉反驳数据）。</div>`
          }
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    const dirCnMap = {
      UP: "看多上行",
      DOWN: "看空防守",
      SIDEWAYS: "区间震荡",
    };
    const dirUpper = String(p.expected_direction || "").toUpperCase();
    const dirDisplay = dirCnMap[dirUpper] || p.expected_direction || "--";
    const activeVerdictObj = isV3 ? arb : j2;
    const cleanVerdictSummary = stripDisclaimerNoise(
      activeVerdictObj.verdict_summary || activeVerdictObj.arbiter_narrative || activeVerdictObj.revision_reason || "--"
    );

    // Sub-node 05: 终审 (Dedicated to Adjudication Process, Debate Scoring, Detailed Rationale & Watch Calendar — Zero Duplication with 结论!)
    if (nodeKey === "judge_r2") {
      const bullScore = j2.bull_score_r2 != null ? Number(j2.bull_score_r2) : null;
      const bearScore = j2.bear_score_r2 != null ? Number(j2.bear_score_r2) : null;
      const winUpper = String(j2.winning_side || "").toUpperCase();
      let winLabel = "多空均衡采信";
      let winToneCls = "";
      if (winUpper === "BULL" || (winUpper === "" && bullScore != null && bearScore != null && bullScore > bearScore + 2)) {
        winLabel = "采信多方逻辑";
        winToneCls = "up";
      } else if (winUpper === "BEAR" || (winUpper === "" && bullScore != null && bearScore != null && bearScore > bullScore + 2)) {
        winLabel = "采信空方风控";
        winToneCls = "down";
      }
      const watchDates = Array.isArray(j2.key_watch_dates) ? j2.key_watch_dates.filter(Boolean) : [];

      return `
        <section class="ed-chapter ed-stage-panel" id="stage-judge-r2">
          <header class="ed-chapter-head">
            <div>
              <h3 class="ed-chapter-title">裁判终审</h3>
              <div class="ed-chapter-sub">二轮交锋后的证据采信权重、分项推理过程与本周关键验证窗口</div>
            </div>
            ${
              rationaleClaims.length
                ? `<button type="button" class="toggle-all-btn" data-toggle-scope="#stage-judge-r2">收起全部</button>`
                : ""
            }
          </header>

          ${
            bullScore != null || bearScore != null || j2.prior_version_audit
              ? `<div class="ed-panel ed-adjudication-strip">
                  <div class="ed-tri-metrics is-compact-strip">
                    <div class="ed-tri-cell">
                      <span class="ed-quant-k">庭审采信倾向</span>
                      <span class="ed-adj-verdict ${winToneCls}">${esc(winLabel)}</span>
                    </div>
                    <div class="ed-tri-cell">
                      <span class="ed-quant-k">多方二轮得分</span>
                      <div class="ed-score-line">
                        <span class="ed-quant-v">${bullScore ?? "--"}<small> / 100</small></span>
                        ${bullScore != null ? `<span class="ed-score-bar"><i class="up" style="width:${Math.min(100, Math.max(0, bullScore))}%"></i></span>` : ""}
                      </div>
                    </div>
                    <div class="ed-tri-cell">
                      <span class="ed-quant-k">空方二轮得分</span>
                      <div class="ed-score-line">
                        <span class="ed-quant-v">${bearScore ?? "--"}<small> / 100</small></span>
                        ${bearScore != null ? `<span class="ed-score-bar"><i class="down" style="width:${Math.min(100, Math.max(0, bearScore))}%"></i></span>` : ""}
                      </div>
                    </div>
                  </div>
                  ${
                    j2.prior_version_audit
                      ? `<div class="ed-prior-delta in-box" style="margin-top:14px;"><span class="ed-micro-k">版本修正依据</span><span>${esc(j2.prior_version_audit)}</span></div>`
                      : ""
                  }
                </div>`
              : ""
          }

          ${
            rationaleClaims.length
              ? `<div class="ed-panel">
                  <div class="ed-section-label">分项裁定与采信论据 (${rationaleClaims.length})</div>
                  <div class="ed-hairline-claims" id="verdict-rationale-block">
                    ${rationaleClaims
                      .map((c, idx) =>
                        renderClaimCard({
                          index: idx + 1,
                          claim: c.claim,
                          evidence: c.evidence,
                          refs: c.refs || [],
                          tone: "judge",
                          defaultOpen: true,
                          evLookup,
                        })
                      )
                      .join("")}
                  </div>
                </div>`
              : ""
          }

          ${
            watchDates.length
              ? `<section class="ed-mag-section">
                  <header class="ed-mag-head">
                    <h4 class="ed-mag-title">本周关键盯盘日历</h4>
                    <span class="ed-mag-sub">按交易日拆解的盘中量价与事件核验节点</span>
                  </header>
                  <div class="ed-mag-list">
                    ${watchDates
                      .map((rawW, idx) => {
                        const w = parseWatchDateItem(rawW, idx);
                        return `
                          <div class="ed-mag-row">
                            <div class="ed-mag-side tone-neutral">
                              <span class="ed-mag-label">${esc(w.mainLabel)}</span>
                              <span class="ed-mag-hint">${esc(w.subLabel)}</span>
                            </div>
                            <div class="ed-mag-body">${formatReadableProseHtml(w.body, evLookup)}</div>
                          </div>`;
                      })
                      .join("")}
                  </div>
                </section>`
              : ""
          }

          ${
            verdictWebSources.length
              ? foldSection("终审修正检索", `${verdictWebSources.length} 条`, renderWebSourcesLedgerHtml(verdictWebSources, "R", "修正检索"))
              : ""
          }
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    // Sub-node 06: 结论 — Front-page layout: kicker → headline → standfirst → 3 key figures → 怎么做 → 何时认错
    if (nodeKey === "verdict") {
      const parsedTriggers = triggers.map((t, idx) => parseInvalidationTriggerItem(t, idx));
      const refPrice = Number(dp?.quote?.price);
      const hasRef = Number.isFinite(refPrice) && refPrice > 0;
      const distPct = (target) => {
        const t = Number(target);
        if (!hasRef || !Number.isFinite(t) || t <= 0) return "";
        return fmtPct(((t - refPrice) / refPrice) * 100);
      };
      const lowPx = hasRef && p.expected_low_pct != null ? refPrice * (1 + Number(p.expected_low_pct) / 100) : null;
      const highPx = hasRef && p.expected_high_pct != null ? refPrice * (1 + Number(p.expected_high_pct) / 100) : null;
      const resDist = distPct(p.resistance_price);
      const supDist = distPct(p.support_price);

      return `
        <section class="ed-chapter ed-stage-panel ed-front" id="stage-verdict">
          ${reportDataWarnHtml}

          <header class="ed-front-head">
            <div class="ed-front-kicker">
              <span class="ed-front-dot tone-${verdictTone}" aria-hidden="true"></span>
              <span>${esc(dirDisplay)}</span>
              ${
                p.confidence != null
                  ? `<span class="ed-front-sep" aria-hidden="true"></span>
                     <span>置信度 ${p.confidence}%</span>
                     <span class="ed-sig-bars" aria-hidden="true">${signalBarsHtml}</span>`
                  : ""
              }
            </div>
            <h2 class="ed-front-title tone-${verdictTone}">${esc(p.lights_rating || "--")}</h2>
            <div class="ed-front-standfirst">${formatReadableProseHtml(cleanVerdictSummary, evLookup)}</div>
          </header>

          <div class="ed-front-figures">
            <div class="ed-front-fig">
              <span class="ed-front-fig-k">预测区间</span>
              <span class="ed-front-fig-v">${fmtPct(p.expected_low_pct)} <i>~</i> ${fmtPct(p.expected_high_pct)}</span>
              <span class="ed-front-fig-s">${lowPx && highPx ? `≈ ¥${fmtPrice(lowPx)} – ¥${fmtPrice(highPx)}` : "本周剩余交易日"}</span>
            </div>
            <div class="ed-front-fig">
              <span class="ed-front-fig-k">压力位</span>
              <span class="ed-front-fig-v up">¥${fmtPrice(p.resistance_price)}</span>
              <span class="ed-front-fig-s">${resDist ? `距推演价 ${resDist}` : "上方阻力"}</span>
            </div>
            <div class="ed-front-fig">
              <span class="ed-front-fig-k">支撑位</span>
              <span class="ed-front-fig-v down">¥${fmtPrice(p.support_price)}</span>
              <span class="ed-front-fig-s">${supDist ? `距推演价 ${supDist}` : "下方承接"}</span>
            </div>
          </div>
          ${
            isV3 && arb.payoff_ledger && arb.payoff_ledger.expected_return_pct != null
              ? (() => {
                  const pl = arb.payoff_ledger;
                  const erNum = Number(pl.expected_return_pct || 0);
                  const erCls = erNum > 0.15 ? "up" : erNum < -0.15 ? "down" : "";
                  const prNum = Number(pl.payoff_asymmetry_ratio || 1);
                  const prCls = prNum >= 1.25 ? "up" : prNum <= 0.8 ? "down" : "";
                  const survObj = stress?.survival || stress?.survival_ledger || {};
                  const survPct = survObj.weighted_survival_pct ?? arb.pillar_survival_pct;
                  const sCounts = survObj.counts && typeof survObj.counts === "object" ? survObj.counts : null;
                  const scArr = Array.isArray(pl.scenarios) ? pl.scenarios : [];
                  const scMap = new Map(scArr.map((s) => [String(s.regime || "").toUpperCase(), s]));
                  const bUpP = scMap.get("BULL_BREAKOUT")?.probability_pct;
                  const bMidP = scMap.get("BASE_REGIME")?.probability_pct;
                  const bDnP = scMap.get("BEAR_BREAKDOWN")?.probability_pct;
                  const erSub =
                    bUpP != null && bMidP != null && bDnP != null
                      ? `三态概率 ${bUpP}% · ${bMidP}% · ${bDnP}%`
                      : "三态情景概率加权精算";
                  const prSub =
                    pl.weighted_upside_pct != null && pl.weighted_downside_pct != null
                      ? `上行 +${pl.weighted_upside_pct}% / 下行 -${pl.weighted_downside_pct}%`
                      : "潜在盈亏空间对称度";
                  const survSub = sCounts
                    ? `通过 ${sCounts.SURVIVED ?? 0} · 承压 ${sCounts.WEAKENED ?? 0} · 未过 ${sCounts.FALSIFIED ?? 0}`
                    : "承重支柱加权存活";
                  return `
                    <div class="ed-front-figures is-sub-row" aria-label="贝叶斯三态赔率精算">
                      <div class="ed-front-fig">
                        <span class="ed-front-fig-k">数学期望 E[R]</span>
                        <span class="ed-front-fig-v ${erCls}">${fmtPct(erNum)}</span>
                        <span class="ed-front-fig-s">${esc(erSub)}</span>
                      </div>
                      <div class="ed-front-fig">
                        <span class="ed-front-fig-k">盈亏赔率比</span>
                        <span class="ed-front-fig-v ${prCls}">${prNum.toFixed(2)}x</span>
                        <span class="ed-front-fig-s">${esc(prSub)}</span>
                      </div>
                      <div class="ed-front-fig">
                        <span class="ed-front-fig-k">压测存活率</span>
                        <span class="ed-front-fig-v">${survPct != null ? `${survPct}%` : "--"}</span>
                        <span class="ed-front-fig-s">${esc(survSub)}</span>
                      </div>
                    </div>`;
                })()
              : ""
          }
          ${hasRef ? `<div class="ed-front-caption">推演价 ¥${fmtPrice(refPrice)}${dp.as_of ? ` · ${esc(String(dp.as_of).replace("T", " ").slice(5, 16))}` : ""}</div>` : ""}

          ${
            cleanActionSummary || paScenarios.length
              ? `<section class="ed-mag-section" id="verdict-pa-block" aria-label="执行操作">
                  <header class="ed-mag-head">
                    <h4 class="ed-mag-title">怎么做</h4>
                    ${posQuickChip ? `<span class="ed-mag-sub">${esc(posQuickChip)}</span>` : ""}
                  </header>
                  ${
                    cleanActionSummary
                      ? `<blockquote class="ed-front-directive">${esc(cleanActionSummary)}</blockquote>`
                      : ""
                  }
                  ${cleanPosStatus ? `<p class="ed-front-note">${esc(cleanPosStatus)}</p>` : ""}
                  ${
                    paScenarios.length
                      ? `<div class="ed-mag-list">
                          ${paScenarios
                            .map(
                              (sc) => `
                              <div class="ed-mag-row">
                                <div class="ed-mag-side tone-${sc.tone}">
                                  <span class="ed-mag-label">${esc(sc.label)}</span>
                                  <span class="ed-mag-hint">${esc(sc.sub)}</span>
                                </div>
                                <div class="ed-mag-body">${clampBlock(formatReadableProseHtml(sc.text, evLookup), 2)}</div>
                              </div>`
                            )
                            .join("")}
                        </div>`
                      : ""
                  }
                </section>`
              : ""
          }

          ${
            parsedTriggers.length
              ? `<section class="ed-mag-section" aria-label="证伪条件">
                  <header class="ed-mag-head">
                    <h4 class="ed-mag-title">何时认错</h4>
                    <span class="ed-mag-sub">证伪条件 · 触发任一即改变判断</span>
                  </header>
                  <div class="ed-mag-list">
                    ${parsedTriggers
                      .map(
                        (item) => `
                        <div class="ed-mag-row">
                          <div class="ed-mag-side tone-${item.tone}">
                            <span class="ed-mag-label">${esc(item.mainLabel)}</span>
                            <span class="ed-mag-hint">${esc(item.subLabel)}</span>
                          </div>
                          <div class="ed-mag-body">${formatReadableProseHtml(item.body, evLookup)}</div>
                        </div>`
                      )
                      .join("")}
                  </div>
                </section>`
              : ""
          }
          ${renderSubStageStepperHtml(nodeKey)}
        </section>
      `;
    }

    // Consolidated Midweek Check Macro Node (`checks_<verId>`) — Front-page editorial layout matching 结论
    if (checkGroupByKey.has(nodeKey)) {
      const { anchorVer, checks: groupChecks } = checkGroupByKey.get(nodeKey);
      const orderedChecks = groupChecks
        .map((c, idx) => ({ c, seq: idx + 1 }))
        .reverse();

      const recordsHtml = orderedChecks
        .map(({ c, seq }) => {
          const ag = c.action_guide && typeof c.action_guide === "object" ? c.action_guide : null;
          const pb = ag?.position_basis || {};
          const sharesNum = Number(pb.shares || 0);
          const sellableNum = Number(pb.sellable_shares ?? sharesNum);
          const lockedNum = Number(pb.t1_locked_shares || 0);
          const posMetaStr =
            sharesNum > 0
              ? `持仓 ${sharesNum.toLocaleString("zh-CN")}股 · 可卖 ${sellableNum.toLocaleString("zh-CN")}股${lockedNum > 0 ? ` (T+1锁${lockedNum}股)` : ""} · 均价 ¥${fmtCost(pb.avg_cost)} (${fmtPct(pb.unrealized_pnl_pct)})`
              : "当前空仓 (0股)";
          const evTags = [...(c.price_alerts || []), ...(c.matched_events || [])].filter(Boolean);
          const mats = Array.isArray(c.materials) ? c.materials : [];
          const sev = String(c.severity || "NORMAL").toUpperCase();
          const sevText = sev === "BLACK_SWAN" ? "重大异动" : sev === "WARNING" ? "偏离预警" : "走势正常";
          const sevTone = sev === "BLACK_SWAN" ? "bullish" : sev === "WARNING" ? "neutral" : "calm";
          const pctNum = Number(c.pct_since_pred || 0);
          const pctCls = pctNum > 0 ? "up" : pctNum < 0 ? "down" : "";
          const refSup = anchorVer?.support_price ?? p.support_price;
          const refRes = anchorVer?.resistance_price ?? p.resistance_price;
          const checkTimeStr = String(c.check_time || "").replace("T", " ").slice(5, 16);
          const curPx = Number(c.current_price);
          const distStr = (target, label) => {
            const t = Number(target);
            if (!Number.isFinite(curPx) || curPx <= 0 || !Number.isFinite(t) || t <= 0) return "";
            return `${label} ${fmtPct(((t - curPx) / curPx) * 100)}`;
          };
          const corridorSub = [distStr(refSup, "距支撑"), distStr(refRes, "距压力")].filter(Boolean).join(" · ") || "参考支撑 / 压力";

          const regimeCnMap = {
            BULL_BREAKOUT: "上行突破分支",
            BASE_REGIME: "基准运行分支",
            BEAR_BREAKDOWN: "下行破位分支",
          };
          const activeRegimeLabel = c.active_regime ? (regimeCnMap[String(c.active_regime).toUpperCase()] || c.active_regime) : "";
          const phList = Array.isArray(c.pillar_health) ? c.pillar_health : [];
          const phStMap = {
            INTACT: { cls: "intact", txt: "完好" },
            CHALLENGED: { cls: "challenged", txt: "承压" },
            BROKEN: { cls: "broken", txt: "击穿" },
          };

          return `
            <article class="ed-check-record">
              <header class="ed-front-head">
                <div class="ed-front-kicker">
                  <span class="ed-front-dot tone-${sevTone}" aria-hidden="true"></span>
                  <span>${groupChecks.length > 1 ? `第 ${seq} 次快检` : "周中快检"}</span>
                  ${
                    checkTimeStr
                      ? `<span class="ed-front-sep" aria-hidden="true"></span><span>${esc(checkTimeStr)}</span>`
                      : ""
                  }
                  ${
                    activeRegimeLabel
                      ? `<span class="ed-front-sep" aria-hidden="true"></span><span>当前落位：${esc(activeRegimeLabel)}</span>`
                      : ""
                  }
                  <span class="ed-front-sep" aria-hidden="true"></span>
                  <span>${c.recommend_revision ? "建议更新推演" : "维持原预案"}</span>
                </div>
                <h2 class="ed-front-title tone-${sevTone}">${esc(sevText)}</h2>
                <div class="ed-front-standfirst">${formatReadableProseHtml(c.summary || "周中盘中巡检已完成")}</div>
                ${
                  c.user_note
                    ? `<p class="ed-front-note">巡检备注：${esc(c.user_note)}</p>`
                    : ""
                }
              </header>

              <div class="ed-front-figures">
                <div class="ed-front-fig">
                  <span class="ed-front-fig-k">快检现价</span>
                  <span class="ed-front-fig-v">¥${fmtPrice(c.current_price)}</span>
                  <span class="ed-front-fig-s">对照 v${anchorVer.version} 推演</span>
                </div>
                <div class="ed-front-fig">
                  <span class="ed-front-fig-k">较推演涨跌</span>
                  <span class="ed-front-fig-v ${pctCls}">${fmtPct(c.pct_since_pred)}</span>
                  <span class="ed-front-fig-s">盘中实时偏离</span>
                </div>
                <div class="ed-front-fig">
                  <span class="ed-front-fig-k">支撑 / 压力</span>
                  <span class="ed-front-fig-v"><span class="down">¥${fmtPrice(refSup)}</span> <i>/</i> <span class="up">¥${fmtPrice(refRes)}</span></span>
                  <span class="ed-front-fig-s">${esc(corridorSub)}</span>
                </div>
              </div>

              ${
                phList.length
                  ? `<div class="ed-check-signals" aria-label="立论承重支柱盘中健康度">
                      <span class="ed-check-signals-k">支柱状态</span>
                      <div class="ed-check-signals-list">
                        ${phList
                          .map((ph) => {
                            const st = phStMap[String(ph.status || "INTACT").toUpperCase()] || phStMap.INTACT;
                            return `<span class="ev-tag ed-ph-tag is-${st.cls}"><strong>${esc(ph.pillar_id || "")} · ${st.txt}</strong>${ph.note ? ` · ${esc(ph.note)}` : ""}</span>`;
                          })
                          .join("")}
                      </div>
                    </div>`
                  : ""
              }

              ${
                evTags.length
                  ? `<div class="ed-check-signals">
                      <span class="ed-check-signals-k">命中信号</span>
                      <div class="ed-check-signals-list">${evTags.map((ev) => `<span class="ev-tag">${esc(ev)}</span>`).join("")}</div>
                    </div>`
                  : ""
              }

              ${
                ag?.label
                  ? `<section class="ed-mag-section" aria-label="盘中应对建议">
                      <header class="ed-mag-head">
                        <h4 class="ed-mag-title">盘中怎么做</h4>
                        <span class="ed-mag-sub">${esc(posMetaStr)}</span>
                      </header>
                      <blockquote class="ed-front-directive">${esc(ag.label)}${ag.matched_playbook ? `<span class="ed-directive-tag">${esc(ag.matched_playbook)}</span>` : ""}</blockquote>
                      ${ag.detail ? `<div class="ed-check-detail">${formatReadableProseHtml(ag.detail)}</div>` : ""}
                      ${
                        c.recommend_revision && p.id > 0
                          ? `<div class="ed-check-cta"><button type="button" class="pill-btn primary sm" onclick="triggerUpdateWeekDebate()">立即更新本周推演（生成新版）</button></div>`
                          : ""
                      }
                    </section>`
                  : ""
              }

              ${
                mats.length
                  ? foldSection("快检资讯材料", `${mats.length} 条`, renderWebSourcesLedgerHtml(mats, "M", "快检材料"))
                  : ""
              }
            </article>
          `;
        })
        .join("");

      return `
        <section class="ed-chapter ed-stage-panel ed-front" id="stage-${esc(nodeKey)}">
          ${recordsHtml}
        </section>
      `;
    }

    // Terminal Macro Node: 周末复盘 ("review") — Front-page editorial layout matching 结论 & 快检
    if (!rev) {
      const wrTask = _getWeeklyReviewTaskState(p, versionsAsc);
      const wrRunning = wrTask?.status === "running";
      const wrErr = wrTask?.status === "error" ? wrTask.errorMessage : "";
      return `
        <section class="ed-chapter ed-stage-panel ed-front" id="stage-review">
          <header class="ed-front-head">
            <div class="ed-front-kicker">
              <span class="ed-front-dot tone-calm" aria-hidden="true"></span>
              <span>周末复盘</span>
              <span class="ed-front-sep" aria-hidden="true"></span>
              <span>${wrRunning ? "正在拉取真实周 K 与周内公告复盘..." : "待执行"}</span>
            </div>
            <h2 class="ed-front-title tone-calm">${wrRunning ? "周末复盘中..." : "待收盘复盘"}</h2>
            <div class="ed-front-standfirst">
              <p class="ed-prose-p">本周尚未生成终局复盘。周五 15:00 收盘后可执行复盘，系统将自动补抓周内公告与对标指数 K 线，核验 ATR 自适应命中率、超额 Alpha 与盘中止损路径，并提炼结构性反思纪律。</p>
            </div>
            ${
              p.id > 0
                ? `<div style="margin-top:20px;">
                    <button type="button" class="pill-btn primary sm" ${wrRunning ? "disabled" : ""} onclick="triggerWeeklyReview(${p.id})">
                      ${wrRunning ? "周末复盘中..." : "立即执行周末复盘"}
                    </button>
                  </div>`
                : ""
            }
            ${
              wrErr
                ? `<p class="ed-front-note" style="margin:12px 0 0; color:#ff9e9c;">${esc(wrErr)}</p>`
                : ""
            }
          </header>
        </section>
      `;
    }

    const actPct = Number(rev.actual_pct || 0);
    const actCls = actPct > 0 ? "up" : actPct < 0 ? "down" : "";
    const an = rev.analytics && typeof rev.analytics === "object" ? rev.analytics : {};
    const pathAudit = an.path_audit && typeof an.path_audit === "object" ? an.path_audit : null;
    const revOutcome = an.revision_outcome && typeof an.revision_outcome === "object" ? an.revision_outcome : null;
    const atrTh = an.atr_thresholds && typeof an.atr_thresholds === "object" ? an.atr_thresholds : null;
    const intraweekFacts = Array.isArray(an.intraweek_facts) ? an.intraweek_facts : [];
    const benchName = an.benchmark_name || "基准指数";
    const benchPct = rev.benchmark_pct ?? an.benchmark_pct;
    const alphaPct = rev.alpha_pct ?? an.alpha_pct;

    const rawLessons = Array.isArray(rev.lessons) ? rev.lessons : [];
    const normalizedLessons = rawLessons
      .map((ls) => {
        if (typeof ls === "string") {
          return { text: ls.trim(), category: "风控核查", scope: "STOCK", tier: "STRUCTURAL", regime: "通用", ttl: 60 };
        }
        if (ls && typeof ls === "object") {
          return {
            text: String(ls.lesson || ls.text || "").trim(),
            category: String(ls.category || "风控核查").trim(),
            scope: String(ls.scope || "STOCK").trim().toUpperCase(),
            tier: String(ls.confidence_tier || "STRUCTURAL").trim().toUpperCase(),
            regime: String(ls.regime_tag || "通用").trim(),
            ttl: Number(ls.ttl_days || 60),
          };
        }
        return null;
      })
      .filter((item) => item && item.text);

    const memoryAudits = (Array.isArray(an.memory_audits) ? an.memory_audits : []).filter(
      (a) => a && a.verdict && a.verdict !== "IRRELEVANT"
    );
    const popCal = an.popperian_calibration && typeof an.popperian_calibration === "object" ? an.popperian_calibration : null;
    const corridorGeom = an.corridor_geometry && typeof an.corridor_geometry === "object" ? an.corridor_geometry : null;
    const stressAuditList = Array.isArray(an.stress_audit) ? an.stress_audit : [];
    const isRevV32 = String(an.review_engine_ver || "") === "zero_debt_v32";
    const isRevV3 = isRevV32 || isV3 || String(an.architecture_ver || "") === "stresstest_v3" || Boolean(popCal);

    const dirHit = rev.direction_hit != null ? Boolean(Number(rev.direction_hit)) : null;
    const rngHit = rev.range_hit != null ? Boolean(Number(rev.range_hit)) : null;
    const fmtScoreInt = (val) => (val != null && Number.isFinite(Number(val)) ? Math.round(Number(val)) : "--");
    const revTimeStr = rev.created_at ? String(rev.created_at).replace("T", " ").slice(5, 16) : "";
    const scoreSubStr =
      atrTh && Number(atrTh.daily_atr_pct) > 0
        ? `ATR 阈值 ±${atrTh.dir_threshold_pct}% · 震荡带 ±${atrTh.sideways_band_pct}%`
        : "复盘客观打分";
    const effectiveVersions = versionsAsc.length > 0 ? versionsAsc : [p];
    const hasMultiVer = effectiveVersions.length > 1;

    // Build normalized per-version evaluation entries (works for both newly generated reviews & historical records)
    const rawPerVer = Array.isArray(an.per_version_eval) ? an.per_version_eval : [];
    const evalById = new Map(rawPerVer.map((x) => [Number(x.id), x]));
    const fallbackHitEval = (verObj, winPct) => {
      const lo = verObj.expected_low_pct != null ? Number(verObj.expected_low_pct) : null;
      const hi = verObj.expected_high_pct != null ? Number(verObj.expected_high_pct) : null;
      const rHit = lo != null && hi != null ? winPct >= Math.min(lo, hi) && winPct <= Math.max(lo, hi) : false;
      const dir = String(verObj.expected_direction || "SIDEWAYS").toUpperCase();
      const dTh = atrTh?.dir_threshold_pct ?? 0.3;
      const sBand = atrTh?.sideways_band_pct ?? 2.5;
      const dHit = dir === "UP" ? winPct > dTh : dir === "DOWN" ? winPct < -dTh : Math.abs(winPct) <= sBand || rHit;
      return { dHit, rHit };
    };

    const versionEvalItems = effectiveVersions.map((v, idx) => {
      const vid = Number(v.id);
      const saved = evalById.get(vid);
      if (saved) {
        return {
          id: vid,
          version: saved.version || v.version || idx + 1,
          created_at: saved.created_at || String(v.created_at || "").slice(0, 16),
          lights_rating: saved.lights_rating || v.lights_rating || "--",
          expected_direction: saved.expected_direction || v.expected_direction || "SIDEWAYS",
          expected_low_pct: saved.expected_low_pct ?? v.expected_low_pct,
          expected_high_pct: saved.expected_high_pct ?? v.expected_high_pct,
          support_price: saved.support_price ?? v.support_price,
          resistance_price: saved.resistance_price ?? v.resistance_price,
          verdict_summary: saved.verdict_summary || v.verdict_summary || "",
          window_actual_pct: saved.window_actual_pct ?? actPct,
          window_alpha_pct: saved.window_alpha_pct ?? alphaPct,
          window_benchmark_pct: saved.window_benchmark_pct ?? benchPct,
          direction_hit: Boolean(saved.direction_hit),
          range_hit: Boolean(saved.range_hit),
          path_audit: saved.path_audit || (idx === effectiveVersions.length - 1 ? pathAudit : null),
        };
      }
      const isFirst = idx === 0;
      const isLast = idx === effectiveVersions.length - 1;
      const winPct = isFirst ? Number(an.v1_window_actual_pct ?? actPct) : isLast ? Number(an.final_window_actual_pct ?? actPct) : actPct;
      const fb = fallbackHitEval(v, winPct);
      const dHit = isFirst && rev.v1_direction_hit != null ? Boolean(Number(rev.v1_direction_hit)) : isLast && rev.direction_hit != null ? Boolean(Number(rev.direction_hit)) : fb.dHit;
      const rHit = isFirst && rev.v1_range_hit != null ? Boolean(Number(rev.v1_range_hit)) : isLast && rev.range_hit != null ? Boolean(Number(rev.range_hit)) : fb.rHit;
      return {
        id: vid,
        version: v.version || idx + 1,
        created_at: String(v.created_at || "").slice(0, 16),
        lights_rating: v.lights_rating || "--",
        expected_direction: v.expected_direction || "SIDEWAYS",
        expected_low_pct: v.expected_low_pct,
        expected_high_pct: v.expected_high_pct,
        support_price: v.support_price,
        resistance_price: v.resistance_price,
        verdict_summary: v.verdict_summary || "",
        window_actual_pct: winPct,
        window_alpha_pct: isFirst ? alphaPct : null,
        window_benchmark_pct: isFirst ? benchPct : null,
        direction_hit: dHit,
        range_hit: rHit,
        path_audit: isLast ? pathAudit : null,
      };
    });

    const headlineForHit = (dHit, rHit, whipsaw) =>
      whipsaw && dHit
        ? "方向命中 · 中途破位洗盘"
        : dHit && rHit
        ? "方向与区间命中"
        : dHit && !rHit
        ? "方向命中 · 区间越界"
        : !dHit && rHit
        ? "区间命中"
        : dHit === false && rHit === false
        ? "推演偏差"
        : "终局复盘";

    const renderReviewPerspective = (modeKey) => {
      const isCompare = modeKey === "compare";
      const primaryAnchorItem = isRevV32 ? versionEvalItems[0] : versionEvalItems[versionEvalItems.length - 1];
      const targetItem = isCompare
        ? primaryAnchorItem
        : versionEvalItems.find((x) => String(x.version) === String(modeKey)) || primaryAnchorItem;

      const curDirHit = isCompare ? dirHit : targetItem.direction_hit;
      const curRngHit = isCompare ? rngHit : targetItem.range_hit;
      const curPath = isCompare ? pathAudit : (targetItem.path_audit || null);
      const curWhipsaw = Boolean(curPath?.stop_whipsaw_risk);
      const curHeadline = headlineForHit(curDirHit, curRngHit, curWhipsaw);
      const curTone = curDirHit && curRngHit && !curWhipsaw ? "calm" : "neutral";

      const verChainStr =
        versionEvalItems.length > 3
          ? `v${versionEvalItems[0].version} → … → v${versionEvalItems[versionEvalItems.length - 1].version}（共${versionEvalItems.length}版）`
          : versionEvalItems.map((x) => `v${x.version}`).join(" → ");
      const scopeKickerTxt =
        hasMultiVer && isCompare
          ? `全周轨迹（${verChainStr}）`
          : `对照 v${targetItem.version} ${targetItem.version === 1 && hasMultiVer ? "初判" : "裁决"}（${targetItem.lights_rating || "--"}）`;

      const displayPct = isCompare ? actPct : Number(targetItem.window_actual_pct ?? actPct);
      const displayPctCls = displayPct > 0 ? "up" : displayPct < 0 ? "down" : "";
      const fig1Label = isCompare || targetItem.version === 1 ? "实盘周涨跌" : `v${targetItem.version} 窗口实盘`;
      const fig1Sub =
        isCompare || targetItem.version === 1
          ? alphaPct != null && benchPct != null
            ? `超额 Alpha ${fmtPct(alphaPct)}（${benchName} ${fmtPct(benchPct)}）`
            : `预期 ${fmtPct(targetItem.expected_low_pct)} ~ ${fmtPct(targetItem.expected_high_pct)}`
          : targetItem.window_alpha_pct != null && targetItem.window_benchmark_pct != null
          ? `窗口 Alpha ${fmtPct(targetItem.window_alpha_pct)} · 整周实盘 ${fmtPct(actPct)}`
          : `整周实盘 ${fmtPct(actPct)}`;

      const fig2Sub = `预期 ${fmtPct(targetItem.expected_low_pct)} ~ ${fmtPct(targetItem.expected_high_pct)}${
        targetItem.support_price != null && targetItem.resistance_price != null
          ? ` · 走廊 ¥${fmtPrice(targetItem.support_price)}~¥${fmtPrice(targetItem.resistance_price)}`
          : ""
      }`;

      const switchBtnsHtml = hasMultiVer
        ? `<div class="ed-rev-ver-switch" role="tablist" aria-label="复盘多版本对照切换">
            <button type="button" class="ed-rev-ver-btn ${isCompare ? "active" : ""}" data-rev-mode="compare">对比</button>
            ${versionEvalItems
              .map(
                (it) =>
                  `<button type="button" class="ed-rev-ver-btn ${!isCompare && String(it.version) === String(targetItem.version) ? "active" : ""}" data-rev-mode="${it.version}">v${it.version}</button>`
              )
              .join("")}
          </div>`
        : "";

      const compareMatrixHtml =
        hasMultiVer && isCompare
          ? `<section class="ed-mag-section" aria-label="各版本轨迹实盘对照">
              <header class="ed-mag-head">
                <h4 class="ed-mag-title">版本轨迹实盘对照</h4>
                <span class="ed-mag-sub">${revOutcome?.label ? esc(revOutcome.label) : "点击任意版本可切换单版核验视角"}</span>
              </header>
              <div class="ed-rev-compare-list">
                ${versionEvalItems
                  .map((it) => {
                    const rTone = ratingClass(it.lights_rating);
                    const wPct = Number(it.window_actual_pct ?? actPct);
                    const wCls = wPct > 0 ? "up" : wPct < 0 ? "down" : "";
                    const dtShort = String(it.created_at || "").replace("T", " ").slice(5, 16);
                    const hitTxt =
                      it.direction_hit && it.range_hit
                        ? "方向与区间命中"
                        : it.direction_hit
                        ? "方向命中 · 区间越界"
                        : it.range_hit
                        ? "区间命中"
                        : "未命中";
                    return `
                      <div class="ed-rev-compare-row" data-rev-mode="${it.version}" title="点击切换至 v${it.version} 单版对照视角">
                        <div class="ed-rev-ver-col">
                          <div class="ed-rev-ver-head">
                            <span class="ed-rev-ver-tag">v${it.version}</span>
                            <span class="ed-rev-ver-rating tone-${rTone}">${esc(it.lights_rating || "--")}</span>
                          </div>
                          ${dtShort ? `<span class="ed-rev-ver-time">${esc(dtShort)}</span>` : ""}
                        </div>
                        <div class="ed-rev-metrics-col">
                          <div class="ed-rev-metrics-line">
                            <span><i>预期</i>${fmtPct(it.expected_low_pct)} ~ ${fmtPct(it.expected_high_pct)}</span>
                            <span><i>窗口实盘</i><strong class="${wCls}">${fmtPct(wPct)}</strong></span>
                            ${
                              it.support_price != null && it.resistance_price != null
                                ? `<span><i>支撑/压力</i>¥${fmtPrice(it.support_price)} / ¥${fmtPrice(it.resistance_price)}</span>`
                                : ""
                            }
                          </div>
                          ${it.verdict_summary ? `<div class="ed-rev-ver-sum">${esc(it.verdict_summary)}</div>` : ""}
                        </div>
                        <div class="ed-rev-hit-col ${it.direction_hit || it.range_hit ? "is-hit" : "is-miss"}">
                          <span>${hitTxt}</span>
                        </div>
                      </div>`;
                  })
                  .join("")}
              </div>
            </section>`
          : "";

      const pathSectionHtml =
        curPath && curPath.code && curPath.code !== "NO_BARS"
          ? `<section class="ed-mag-section" aria-label="周内路径与预案核验">
              <header class="ed-mag-head">
                <h4 class="ed-mag-title">路径与预案核验${!isCompare && hasMultiVer ? ` · v${targetItem.version}` : ""}</h4>
                <span class="ed-mag-sub">支撑 ¥${fmtPrice(targetItem.support_price)} · 压力 ¥${fmtPrice(targetItem.resistance_price)}</span>
              </header>
              <blockquote class="ed-front-directive ${curWhipsaw ? "is-warn" : ""}">${esc(curPath.label)}</blockquote>
              <p class="ed-front-note">${esc(curPath.summary || "")}</p>
            </section>`
          : "";

      return `
        <header class="ed-front-head">
          <div class="ed-front-kicker-row">
            <div class="ed-front-kicker">
              <span class="ed-front-dot tone-${curTone}" aria-hidden="true"></span>
              <span>周末复盘</span>
              ${revTimeStr ? `<span class="ed-front-sep" aria-hidden="true"></span><span>${esc(revTimeStr)}</span>` : ""}
              <span class="ed-front-sep" aria-hidden="true"></span>
              <span>${esc(scopeKickerTxt)}</span>
              ${hasMultiVer && isCompare && revOutcome?.label ? `<span class="ed-front-sep" aria-hidden="true"></span><span>${esc(revOutcome.label)}</span>` : ""}
            </div>
            ${switchBtnsHtml}
          </div>
          <h2 class="ed-front-title tone-${curTone}">${esc(curHeadline)}</h2>
        </header>

        <div class="ed-front-figures">
          <div class="ed-front-fig">
            <span class="ed-front-fig-k">${esc(fig1Label)}</span>
            <span class="ed-front-fig-v ${displayPctCls}">${fmtPct(displayPct)}</span>
            <span class="ed-front-fig-s">${esc(fig1Sub)}</span>
          </div>
          <div class="ed-front-fig">
            <span class="ed-front-fig-k">实盘高低区间</span>
            <span class="ed-front-fig-v">${
              rev.actual_low != null && rev.actual_high != null
                ? `¥${fmtPrice(rev.actual_low)} <i>~</i> ¥${fmtPrice(rev.actual_high)}`
                : "--"
            }</span>
            <span class="ed-front-fig-s">${esc(fig2Sub)}</span>
          </div>
          <div class="ed-front-fig">
            <span class="ed-front-fig-k">${
              isRevV32 ? "归因分类与走廊核验" : isRevV3 ? "立论 / 压测 / 终裁评分" : "多 / 空 / 裁判评分"
            }</span>
            <span class="ed-front-fig-v">${
              isRevV32
                ? esc(an.attribution_label || an.attribution_bucket || "客观实证归因")
                : `${fmtScoreInt(rev.bull_score)} <i>/</i> ${fmtScoreInt(rev.bear_score)} <i>/</i> ${fmtScoreInt(rev.judge_score)}`
            }</span>
            <span class="ed-front-fig-s">${esc(
              isRevV32 && corridorGeom?.label
                ? `${corridorGeom.label}${corridorGeom.width_ratio != null ? ` (${corridorGeom.width_ratio}x 历史波幅)` : ""}`
                : scoreSubStr
            )}</span>
          </div>
        </div>
        ${
          popCal && popCal.brier_score != null
            ? `<div class="ed-front-figures is-sub-row" aria-label="三态概率校准复盘">
                <div class="ed-front-fig">
                  <span class="ed-front-fig-k">实盘兑现分支</span>
                  <span class="ed-front-fig-v">${esc(popCal.realized_regime_label || popCal.realized_regime || "--")}</span>
                  <span class="ed-front-fig-s">${esc(popCal.calibration_label || "三态分支落位")}</span>
                </div>
                <div class="ed-front-fig">
                  <span class="ed-front-fig-k">兑现分支事前赋权</span>
                  <span class="ed-front-fig-v">${popCal.realized_branch_prob_pct ?? "--"}%</span>
                  <span class="ed-front-fig-s">${
                    popCal.expected_return_pct != null
                      ? `事前期望 ${fmtPct(popCal.expected_return_pct)}${popCal.er_error_pct != null ? ` · 偏差 ${fmtPct(popCal.er_error_pct)}` : ""}`
                      : "三态后验概率核验"
                  }</span>
                </div>
                <div class="ed-front-fig">
                  <span class="ed-front-fig-k">三态 Brier 校准分</span>
                  <span class="ed-front-fig-v">${Number(popCal.brier_score).toFixed(3)}</span>
                  <span class="ed-front-fig-s">${esc(
                    popCal.delta_brier != null && popCal.prior_brier_score != null
                      ? `基准 ${Number(popCal.prior_brier_score).toFixed(3)} · Δ ${Number(popCal.delta_brier) >= 0 ? "+" : ""}${Number(popCal.delta_brier).toFixed(3)}`
                      : "0 为完美校准 · 越低越准"
                  )}</span>
                </div>
              </div>`
            : ""
        }

        ${compareMatrixHtml}
        ${pathSectionHtml}
      `;
    };

    const defaultRevMode = hasMultiVer ? "compare" : String(versionEvalItems[0]?.version || 1);
    state._renderReviewPerspective = renderReviewPerspective;

    return `
      <section class="ed-chapter ed-stage-panel ed-front" id="stage-review">
        <div id="ed-rev-dynamic-view">${renderReviewPerspective(defaultRevMode)}</div>

        <section class="ed-mag-section" aria-label="实盘归因复盘">
          <header class="ed-mag-head">
            <h4 class="ed-mag-title">实盘归因复盘</h4>
            <span class="ed-mag-sub">${esc(p.week_label || "")}</span>
          </header>
          ${clampBlock(`<div class="ed-md-body">${renderSimpleMarkdownHtml(rev.review_markdown)}</div>`, 14)}
        </section>

        ${
          stressAuditList.length
            ? `<section class="ed-mag-section" aria-label="压测精准度复盘">
                <header class="ed-mag-head">
                  <h4 class="ed-mag-title">压测精准度复盘</h4>
                  <span class="ed-mag-sub">对照实盘检验每根支柱压测结论：真金火炼 / 精准排雷 / 过度防卫误杀 / 漏检暗礁</span>
                </header>
                <div class="ed-mag-list">
                    ${stressAuditList
                      .map((sa) => {
                        const oc = String(sa.outcome || "").toUpperCase();
                        const ocTone = oc === "TRUE_SURVIVAL" || oc === "TRUE_KILL" ? "ok" : "err";
                        return `
                        <div class="ed-mag-row">
                          <div class="ed-mag-side tone-${ocTone}">
                          <span class="ed-mag-label">${esc(sa.outcome_label || oc)}</span>
                          <span class="ed-mag-hint">${esc(sa.pillar_id || "")} · ${esc(sa.stress_verdict || "")}</span>
                        </div>
                        <div class="ed-mag-body"><p class="ed-prose-p">${esc(sa.note || "--")}</p></div>
                      </div>`;
                    })
                    .join("")}
                </div>
              </section>`
            : ""
        }

        ${
          memoryAudits.length
            ? `<section class="ed-mag-section" aria-label="旧记忆反向证伪审计">
                <header class="ed-mag-head">
                  <h4 class="ed-mag-title">历史记忆反向审计</h4>
                  <span class="ed-mag-sub">对照本周实盘验证续期或淘汰失效先验</span>
                </header>
                <div class="ed-mag-list">
                  ${memoryAudits
                    .map((aud) => {
                      const v = String(aud.verdict || "").toUpperCase();
                      const vLabel = v === "VALIDATED" ? "验证有效 · 续期" : v === "FALSIFIED" ? "实盘证伪 · 淘汰" : "窗口期满 · 归档";
                      const vTone = v === "VALIDATED" ? "ok" : v === "FALSIFIED" ? "err" : "warn";
                      return `
                      <div class="ed-mag-row">
                        <div class="ed-mag-side tone-${vTone}">
                          <span class="ed-mag-label">${vLabel}</span>
                          <span class="ed-mag-hint">${esc(aud.category || "历史核查")}</span>
                        </div>
                        <div class="ed-mag-body">
                          <p class="ed-prose-p">${renderInlineMarkdown(aud.lesson || "")}${aud.reason ? ` <span style="color:#8a8a96;">（${esc(aud.reason)}）</span>` : ""}</p>
                        </div>
                      </div>`;
                    })
                    .join("")}
                </div>
              </section>`
            : ""
        }

        ${
          normalizedLessons.length
            ? `<section class="ed-mag-section" aria-label="个股错题实证档案">
                <header class="ed-mag-head">
                  <h4 class="ed-mag-title">${isRevV32 ? "新增个股错题实证卡 [H#]" : "新增盲区核查清单"}</h4>
                  <span class="ed-mag-sub">${
                    isRevV32
                      ? "通过三门物理锁准入 · 事实归档无方向性口诀 · 90日半衰期与 FIFO≤3 上限"
                      : "仅注入裁判防漏查核对 · 不进入首轮多空事实池"
                  }</span>
                </header>
                <div class="ed-mag-list">
                  ${normalizedLessons
                    .map(
                      (item) => `
                      <div class="ed-mag-row">
                        <div class="ed-mag-side">
                          <span class="ed-mag-label">${esc(item.category)}</span>
                          <span class="ed-mag-hint">${item.scope === "GLOBAL" ? "全局" : "本股"}${item.regime && item.regime !== "通用" ? ` · ${esc(item.regime)}` : ""} · ${item.tier === "OBSERVATION" ? "待观察" : `${item.ttl}日有效`}</span>
                        </div>
                        <div class="ed-mag-body"><p class="ed-prose-p">${renderInlineMarkdown(item.text)}</p></div>
                      </div>`
                    )
                    .join("")}
                </div>
              </section>`
            : ""
        }

        ${
          intraweekFacts.length
            ? foldSection("周内增量核验事实", `${intraweekFacts.length} 条`, renderWebSourcesLedgerHtml(intraweekFacts, "F", "周内事实"))
            : ""
        }
      </section>
    `;
  };

  const initialNodeKey = resolveInitialNode(initialTab);
  state.reportActiveNode = initialNodeKey;
  let lastSubNodeKey = SUB_NODE_KEYS.has(initialNodeKey) ? initialNodeKey : (isZeroTokenPreview ? "gather" : "verdict");
  if (initialNodeKey !== "__logs__") {
    state.reportPrevNode = initialNodeKey;
  }

  bodyEl.innerHTML = `
    <div class="ed-nav-hierarchy" id="ed-nav-hierarchy" role="navigation" aria-label="推演全周期与环节导航">
      <div class="ed-macro-rail" id="ed-macro-rail">${macroPieces.join("")}</div>
      ${
        !isZeroTokenPreview
          ? `<div class="ed-subnode-row" id="ed-subnode-bar" hidden>${subBarHtml}</div>`
          : ""
      }
    </div>
    <div class="ed-stage-wrap" id="ed-node-stage"></div>
  `;

  const canvas = document.querySelector(".detail-canvas");
  if (canvas && canvas._edScrollSpy) {
    canvas.removeEventListener("scroll", canvas._edScrollSpy);
    canvas._edScrollSpy = null;
  }

  const macroRailEl = bodyEl.querySelector("#ed-macro-rail");
  const subBarEl = bodyEl.querySelector("#ed-subnode-bar");
  const stageEl = bodyEl.querySelector("#ed-node-stage");

  if (
    prevBranchCtx &&
    prevBranchCtx.isoWeek &&
    prevBranchCtx.isoWeek === (p.iso_week || p.week_label || "") &&
    macroRailEl &&
    typeof prevBranchCtx.macroScrollLeft === "number"
  ) {
    macroRailEl.scrollLeft = prevBranchCtx.macroScrollLeft;
  }

  let lastCenteredMacroEl = null;
  const centerActiveMacroInRail = () => {
    if (!macroRailEl || macroRailEl.scrollWidth <= macroRailEl.clientWidth + 4) return;
    const activeBtn = macroRailEl.querySelector(".ed-macro-node.active");
    if (!activeBtn || activeBtn === lastCenteredMacroEl) return;
    lastCenteredMacroEl = activeBtn;
    const targetLeft = activeBtn.offsetLeft - (macroRailEl.clientWidth - activeBtn.offsetWidth) / 2;
    macroRailEl.scrollLeft = Math.max(0, targetLeft);
  };

  const bindGatherFiltersIn = (scopeRoot) => {
    if (!scopeRoot) return;
    const filterBar = scopeRoot.querySelector("#ed-gather-filters");
    if (!filterBar) return;
    filterBar.addEventListener("click", (e) => {
      const pill = e.target.closest("[data-ev-filter]");
      if (!pill) return;
      const filterKey = pill.dataset.evFilter;
      filterBar.querySelectorAll(".ed-filter-pill").forEach((b) => b.classList.toggle("active", b === pill));
      scopeRoot.querySelectorAll(".ed-ledger-row[data-ev-bucket]").forEach((row) => {
        row.style.display = filterKey === "all" || row.dataset.evBucket === filterKey ? "" : "none";
      });
      scopeRoot.querySelectorAll("[data-ev-section]").forEach((sec) => {
        const visibleRows = sec.querySelectorAll('.ed-ledger-row[data-ev-bucket]:not([style*="display: none"])');
        sec.style.display = visibleRows.length > 0 ? "" : "none";
      });
    });
  };

  // Keep-Alive Stage DOM Cache: build each stage DOM once, then switch in <1ms via hidden toggle
  const stageSlotCache = new Map();
  let activeStageSlotEl = null;

  const getOrMountStageSlot = (key, animateIn = false) => {
    let slot = stageSlotCache.get(key);
    if (!slot) {
      slot = document.createElement("div");
      slot.className = "ed-stage-slot";
      slot.dataset.stageKey = key;
      slot.hidden = true;
      slot.innerHTML = renderNodeStageHtml(key);
      bindToggleAllIn(slot);
      bindGatherFiltersIn(slot);
      slot.querySelectorAll("details.ed-fold, details.arg-sub-details").forEach((d) => {
        d.addEventListener("toggle", () => {
          if (d.open) requestAnimationFrame(() => refreshClampsIn(d));
        });
      });
      if (stageEl) stageEl.appendChild(slot);
      stageSlotCache.set(key, slot);
    }
    slot.classList.toggle("is-entering", Boolean(animateIn));
    return slot;
  };

  if (actionsEl) {
    renderReportPageActions(p);
  }

  const syncLogsBtnHighlight = (nodeKey) => {
    const logsBtn = document.getElementById("btn-report-runlogs");
    if (!logsBtn) return;
    const isLogs = nodeKey === "__logs__";
    logsBtn.classList.toggle("active-log", isLogs);
    logsBtn.setAttribute("data-tip", isLogs ? "返回报告节点" : "运行日志");
  };

  const activateNode = (nextKey, resetScrollTop = false) => {
    const didChange = state.reportActiveNode !== nextKey || !activeStageSlotEl;
    state.reportActiveNode = nextKey;
    if (nextKey !== "__logs__") {
      state.reportPrevNode = nextKey;
    }
    const isSubNode = SUB_NODE_KEYS.has(nextKey);
    if (isSubNode) {
      lastSubNodeKey = nextKey;
    }

    if (macroRailEl) {
      macroRailEl.querySelectorAll(".ed-macro-node").forEach((btn) => {
        if (btn.hasAttribute("data-macro-current")) {
          btn.classList.toggle("active", isSubNode);
        } else if (btn.dataset.macroNode) {
          btn.classList.toggle("active", btn.dataset.macroNode === nextKey);
        }
      });
    }

    if (subBarEl && !isZeroTokenPreview) {
      subBarEl.hidden = !isSubNode;
      subBarEl.querySelectorAll(".ed-subnode-btn").forEach((btn) => {
        btn.classList.toggle("active", btn.dataset.subnode === nextKey);
      });
    }

    if (stageEl && didChange) {
      const nextSlot = getOrMountStageSlot(nextKey, false);
      if (activeStageSlotEl && activeStageSlotEl !== nextSlot) {
        activeStageSlotEl.hidden = true;
      }
      nextSlot.hidden = false;
      activeStageSlotEl = nextSlot;
      if (!nextSlot.dataset.clampReady) {
        requestAnimationFrame(() => refreshClampsIn(nextSlot));
      }
    }

    syncLogsBtnHighlight(nextKey);

    if (resetScrollTop) {
      if (canvas && canvas.scrollTop > 0) canvas.scrollTop = 0;
      if (typeof window !== "undefined" && window.scrollY > 0) window.scrollTo(0, 0);
      const docScroll = document.scrollingElement || document.documentElement;
      if (docScroll && docScroll.scrollTop > 0) docScroll.scrollTop = 0;
    }
    centerActiveMacroInRail();
  };

  window._switchActiveReportNode = activateNode;

  if (macroRailEl) {
    macroRailEl.addEventListener("click", (e) => {
      const btn = e.target.closest(".ed-macro-node");
      if (!btn) return;
      if (btn.hasAttribute("data-macro-current")) {
        if (!SUB_NODE_KEYS.has(state.reportActiveNode)) {
          activateNode(lastSubNodeKey || "verdict", true);
        }
        return;
      }
      const mKey = btn.dataset.macroNode;
      if (mKey && mKey !== state.reportActiveNode) {
        activateNode(mKey, true);
      }
    });
  }

  if (subBarEl) {
    subBarEl.addEventListener("click", (e) => {
      const btn = e.target.closest(".ed-subnode-btn");
      if (!btn || !btn.dataset.subnode) return;
      if (btn.dataset.subnode !== state.reportActiveNode) {
        activateNode(btn.dataset.subnode, true);
      }
    });
  }

  if (stageEl) {
    stageEl.addEventListener("click", (e) => {
      const refEl = e.target.closest("[data-ev-ref]");
      if (refEl) {
        const refCode = refEl.getAttribute("data-ev-ref");
        const info = refCode ? evLookup.get(refCode) : null;
        if (info && info.targetNode) {
          e.preventDefault();
          e.stopPropagation();
          const domId = info.domId || `ev-row-${info.id}`;
          if (state.reportActiveNode !== info.targetNode) {
            activateNode(info.targetNode, false);
          }
          requestAnimationFrame(() => {
            const rowEl = document.getElementById(domId);
            if (rowEl) {
              if (rowEl.style.display === "none" && activeStageSlotEl) {
                const allBtn = activeStageSlotEl.querySelector('[data-ev-filter="all"]');
                if (allBtn) allBtn.click();
              }
              const fold = rowEl.closest("details");
              if (fold) fold.open = true;
              rowEl.classList.add("is-open");
              rowEl.scrollIntoView({ behavior: "smooth", block: "center" });
              rowEl.classList.remove("is-flash");
              void rowEl.offsetWidth;
              rowEl.classList.add("is-flash");
            }
          });
          return;
        }
      }

      const clampToggle = e.target.closest(".ed-clamp-toggle");
      if (clampToggle) {
        const box = clampToggle.closest(".ed-clampable");
        if (box) {
          box.classList.toggle("is-clamped");
          clampToggle.textContent = box.classList.contains("is-clamped") ? "展开" : "收起";
        }
        return;
      }

      const card = e.target.closest(".arg-card.has-more");
      if (card && !e.target.closest("a, button")) {
        if (card.classList.contains("is-clamped")) {
          card.classList.remove("is-clamped");
        } else if (e.target.closest(".arg-summary")) {
          card.classList.add("is-clamped");
        }
        if (activeStageSlotEl) {
          activeStageSlotEl.querySelectorAll("[data-toggle-scope]").forEach((b) => b._sync && b._sync());
        }
        return;
      }

      const ledgerRow = e.target.closest(".ed-ledger-row.has-more");
      if (ledgerRow && !e.target.closest("a")) {
        ledgerRow.classList.toggle("is-open");
        return;
      }

      const revModeEl = e.target.closest("[data-rev-mode]");
      if (revModeEl && state._renderReviewPerspective) {
        const nextMode = revModeEl.getAttribute("data-rev-mode");
        const dynBox = stageEl.querySelector("#ed-rev-dynamic-view");
        if (dynBox && nextMode) {
          dynBox.innerHTML = state._renderReviewPerspective(nextMode);
        }
        return;
      }

      const stepBtn = e.target.closest("[data-step-node]");
      if (!stepBtn) return;
      const targetNode = stepBtn.getAttribute("data-step-node");
      if (targetNode) activateNode(targetNode, true);
    });
  }

  saveDetailScrollIfVisible();
  if (detailView) detailView.style.display = "none";
  const wasReportHidden = reportView.style.display === "none";
  reportView.style.display = "block";
  if (wasReportHidden) notifyMobileReportOpened();

  activateNode(initialNodeKey, false);

  if (canvas) {
    canvas.scrollTop = 0;
  }
  centerActiveMacroInRail();

  // Background idle pre-warm: pre-build remaining stage DOM slots & prefetch sibling week versions
  // so any subsequent node/version click switches instantaneously (<1ms)
  const renderToken = Symbol("reportRender");
  state._activeReportRenderToken = renderToken;
  const idleSched = window.requestIdleCallback || ((cb) => setTimeout(cb, 32));

  const prewarmKeys = [
    ...SUB_REASONING_STEPS.map((s) => s.key),
    ...Array.from(checkGroupByKey.keys()),
    ...(isZeroTokenPreview ? [] : ["review"]),
  ].filter((k) => k !== initialNodeKey);

  const warmNextStage = () => {
    if (state._activeReportRenderToken !== renderToken || reportView.style.display === "none") return;
    const nextK = prewarmKeys.shift();
    if (!nextK) {
      // After local DOM slots are pre-warmed, silently prefetch uncached sibling versions in this week
      for (const sib of versionsAsc) {
        const sibId = Number(sib.id);
        if (sibId > 0 && sibId !== Number(p.id)) {
          prefetchPredictionDetail(sibId);
        }
      }
      return;
    }
    if (!stageSlotCache.has(nextK)) {
      getOrMountStageSlot(nextK, false);
    }
    idleSched(warmNextStage);
  };
  setTimeout(() => idleSched(warmNextStage), 70);
}

const _predDetailCache = new Map();
const _predDetailInflight = new Map();

function invalidatePredictionDetailCache() {
  _predDetailCache.clear();
  _predDetailInflight.clear();
}

function prefetchPredictionDetail(predId) {
  const numId = Number(predId);
  if (!(numId > 0) || _predDetailCache.has(numId) || _predDetailInflight.has(numId)) return;
  const p = api(`/api/predictions/${numId}`)
    .then((res) => {
      if (res?.prediction) _predDetailCache.set(numId, res.prediction);
      return res?.prediction || null;
    })
    .catch(() => null)
    .finally(() => {
      _predDetailInflight.delete(numId);
    });
  _predDetailInflight.set(numId, p);
  return p;
}

window.toggleReportRunLogsView = function () {
  if (!window._switchActiveReportNode || !state.currentPrediction) return;
  if (state.reportActiveNode === "__logs__") {
    window._switchActiveReportNode(state.reportPrevNode || "verdict", true);
  } else {
    window._switchActiveReportNode("__logs__", true);
  }
};

window.openPredictionReport = async function (predId, initialTab = "verdict") {
  try {
    state.viewingLiveDebate = null;
    const numId = Number(predId);

    let prevBranchCtx = null;
    const reportView = document.getElementById("prediction-report-view");
    if (reportView && reportView.style.display !== "none" && state.currentPrediction) {
      const curRail = document.getElementById("ed-macro-rail");
      prevBranchCtx = {
        isoWeek: state.currentPrediction.iso_week || state.currentPrediction.week_label || "",
        macroScrollLeft: curRail ? curRail.scrollLeft : 0,
      };
    }

    if (_predDetailCache.has(numId)) {
      const cached = _predDetailCache.get(numId);
      state.currentPrediction = cached;
      renderPredictionReportPage(cached, initialTab, prevBranchCtx);
      return;
    }
    // Immediate visual highlight on clicked version before network round-trip finishes
    const rail = document.getElementById("ed-macro-rail");
    if (rail) {
      const targetBtn = rail.querySelector(`[data-ver-id="${numId}"]`);
      if (targetBtn) {
        rail.querySelectorAll(".ed-macro-node").forEach((b) => b.classList.toggle("active", b === targetBtn));
      }
    }
    const detailPred = _predDetailInflight.has(numId)
      ? await _predDetailInflight.get(numId)
      : (await api(`/api/predictions/${numId}`))?.prediction;
    if (!detailPred) throw new Error("未获取到推演详情");
    _predDetailCache.set(numId, detailPred);
    state.currentPrediction = detailPred;
    renderPredictionReportPage(state.currentPrediction, initialTab, prevBranchCtx);
  } catch (err) {
    showToast("加载推演报告失败：" + err.message);
  }
};

window.switchStockPrediction = window.openPredictionReport;

function syncFocusTriggerState() {
  const trigger = document.getElementById("btn-toggle-focus");
  const label = document.getElementById("btn-toggle-focus-label");
  const input = document.getElementById("debate-custom-focus");
  if (!trigger) return;
  const hasText = !!(input && input.value.trim());
  trigger.classList.toggle("has-focus", hasText);
  if (label) label.textContent = hasText ? "已填焦点" : "关注焦点";
}

let _debateTicker = null;

function stopDebateTicker() {
  if (_debateTicker) {
    clearInterval(_debateTicker);
    _debateTicker = null;
  }
}

function startDebateTicker() {
  stopDebateTicker();
  _debateTicker = setInterval(() => {
    const run = state.activeDebate;
    if (!run || run.status !== "RUNNING") {
      stopDebateTicker();
      return;
    }
    const ceiling = DEBATE_STAGE_NEXT_CEILING[run.step] ?? 96;
    if (run.displayPct < ceiling) {
      run.displayPct = Math.min(ceiling, run.displayPct + 0.45);
    }
    updateActiveDebateCardInPlace();
    if (state.viewingLiveDebate === "active") {
      renderLiveDebateView(run, true);
    }
  }, 1000);
}

let _checkingDataHealth = false;

async function checkDataHealthBeforeDebate() {
  try {
    const res = await api("/api/market/data-health?fresh=true");
    state.dataHealth = res || { status: "ok", degraded_modules: [], message: "" };
    return state.dataHealth;
  } catch (_) {
    return { status: "ok", degraded_modules: [], message: "" };
  }
}

let _pollingRunId = null;

async function _completeDebateUIFromPrediction(run, finishedPred) {
  stopDebateTicker();
  const dir = String(finishedPred?.expected_direction || "").toUpperCase();
  const toneByRating = ratingClass(finishedPred?.lights_rating);
  const doneTone =
    toneByRating !== "neutral" ? toneByRating : dir === "UP" ? "bullish" : dir === "DOWN" ? "bearish" : "neutral";
  run.status = "COMPLETED";
  run.doneTone = doneTone;
  run.pct = 100;
  run.displayPct = 100;
  run.label = finishedPred?.lights_rating || "推演完成";
  updateActiveDebateCardInPlace();
  const wasViewingLive = state.viewingLiveDebate === "active";
  if (wasViewingLive) renderLiveDebateView(run, true);
  if (finishedPred && state.selectedSymbol === run.symbol) {
    state.chartPrediction = finishedPred;
    state.currentPrediction = finishedPred;
  }
  showToast("本周推演完成并已存档！");
  invalidatePredictionDetailCache();

  await new Promise((r) => setTimeout(r, 750));
  state.activeDebate = null;
  for (const k of Object.keys(state.activeWeekStackId || {})) {
    if (k.startsWith(`${run.symbol}::`)) delete state.activeWeekStackId[k];
  }
  await Promise.all([loadWatchlist(true), loadUsageSummary({ flashOnNew: true })]);
  if (state.selectedSymbol === run.symbol) {
    await selectStock(run.symbol, true);
  }
  if (wasViewingLive && finishedPred?.id) {
    openPredictionReport(finishedPred.id, "verdict_only");
  }
}

async function _pollRunningDebateUntilDone(runId) {
  if (!runId || _pollingRunId === runId) return;
  _pollingRunId = runId;
  try {
    while (state.activeDebate && state.activeDebate.runId === runId) {
      await new Promise((r) => setTimeout(r, 2500));
      let res;
      try {
        res = await api(`/api/debate/runs/${runId}`);
      } catch (_) {
        continue;
      }
      const remote = res?.run;
      const run = state.activeDebate;
      if (!remote || !run || run.runId !== runId) break;

      const rPct = Number(remote.progress_pct || 0);
      if (rPct > 0) {
        run.pct = Math.max(run.pct, rPct);
        run.displayPct = Math.max(run.displayPct, rPct);
      }
      if (remote.current_step) run.step = remote.current_step;
      if (Array.isArray(remote.logs) && remote.logs.length) {
        const lastLog = remote.logs[remote.logs.length - 1];
        if (lastLog?.label) run.label = lastLog.label;
        run.logs = remote.logs.map((lg) => ({
          ts: String(lg.ts || "").replace("T", " ").slice(11, 19) || lg.ts || "",
          step: lg.step || "",
          label: lg.label || "",
          pct: lg.pct ?? run.pct,
          message: lg.message || "",
        }));
      }

      if (remote.status === "COMPLETED") {
        let finishedPred = null;
        if (remote.prediction_id) {
          const pd = await api(`/api/predictions/${remote.prediction_id}`).catch(() => null);
          finishedPred = pd?.prediction || null;
        }
        await _completeDebateUIFromPrediction(run, finishedPred);
        break;
      }
      if (remote.status === "FAILED") {
        stopDebateTicker();
        run.status = "FAILED";
        run.label = "推演中断";
        run.errorMessage = remote.error_message || "后台推演中断";
        run.errorTraceback = remote.error_traceback || "";
        updateActiveDebateCardInPlace();
        if (state.viewingLiveDebate === "active") renderLiveDebateView(run, true);
        showToast("推演中断，点击红色卡片查看详细日志");
        break;
      }
      updateActiveDebateCardInPlace();
      if (state.viewingLiveDebate === "active") renderLiveDebateView(run, true);
    }
  } finally {
    if (_pollingRunId === runId) _pollingRunId = null;
    state.debateRunning = false;
    stopDebateTicker();
    const cardEl = document.getElementById("pred-launch-card");
    if (cardEl) cardEl.classList.remove("running");
  }
}

function _attachToRunningDebateFromServer(remote, stockName) {
  if (!remote || state.debateRunning) return;
  const pct = Math.max(5, Number(remote.progress_pct || 5));
  const logs = Array.isArray(remote.logs)
    ? remote.logs.map((lg) => ({
        ts: String(lg.ts || "").replace("T", " ").slice(11, 19) || lg.ts || "",
        step: lg.step || "",
        label: lg.label || "",
        pct: lg.pct ?? pct,
        message: lg.message || "",
      }))
    : [];
  const lastLabel = (logs[logs.length - 1] && logs[logs.length - 1].label) || "后台推演中";
  state.predDeckPage = 0;
  state.predDeckPageDir = 0;
  state.debateRunning = true;
  state.activeDebate = {
    symbol: remote.symbol,
    stockName: remote.stock_name || stockName || remote.symbol,
    runId: remote.id,
    status: "RUNNING",
    step: remote.current_step || "run_started",
    label: lastLabel,
    pct,
    displayPct: pct,
    startedAtMs: Date.now(),
    logs,
    intermediate: {},
    errorMessage: "",
    errorTraceback: "",
  };
  startDebateTicker();
  void _pollRunningDebateUntilDone(remote.id);
}

async function startDebateForSelected() {
  if (state.debateRunning || _checkingDataHealth || !state.selectedSymbol) return;
  const symbol = state.selectedSymbol;
  const item = state.watchlist.find((x) => x.symbol === symbol);
  const stockName = item?.name || state.overviewCache[symbol]?.name || symbol;
  const inputEl = document.getElementById("debate-custom-focus");
  const customFocus = inputEl ? inputEl.value.trim() : "";
  closeModal("modal-debate-focus");
  syncFocusTriggerState();

  const preCardEl = document.getElementById("pred-launch-card");
  const preStatusEl = document.getElementById("pred-launch-status");
  _checkingDataHealth = true;
  if (preCardEl) preCardEl.classList.add("running");
  if (preStatusEl) {
    preStatusEl.textContent = "检测接口...";
    preStatusEl.style.display = "inline";
  }
  const health = await checkDataHealthBeforeDebate();
  _checkingDataHealth = false;
  if (preStatusEl) {
    preStatusEl.textContent = "";
    preStatusEl.style.display = "none";
  }

  if (health?.status === "degraded") {
    if (preCardEl) preCardEl.classList.remove("running");
    if (preStatusEl) {
      preStatusEl.textContent = "";
      preStatusEl.style.display = "none";
    }
    const checkRows = (health.checks || [])
      .map((c) => {
        const cls = c.ok ? (c.mode === "fallback" ? "warn" : "ok") : "fail";
        const badge = c.ok ? (c.mode === "fallback" ? "备用源" : "正常") : "暂不可用";
        return `
          <div class="health-check-row ${cls}">
            <div class="health-check-left">
              <span class="health-dot"></span>
              <span class="health-name">${esc(c.name)}</span>
            </div>
            <span class="health-badge">${esc(badge)}</span>
          </div>
          ${!c.ok && c.impact ? `<div class="health-impact">受影响：${esc(c.impact)}</div>` : ""}
        `;
      })
      .join("");
    const proceed = await showConfirmDialog({
      title: "部分数据接口暂不可用",
      html: `
        <div class="health-dialog-sub">检测到上游行情接口维护中，继续推演将缺失异常项数据。</div>
        <div class="health-check-list">${checkRows}</div>
      `,
      cancelText: "稍后再试",
      confirmText: "仍要继续",
      danger: false,
    });
    if (!proceed) return;
  } else if (health?.fallback_active && health?.fallback_note) {
    showToast("东财主源维护中，已自动切换新浪/财联社备用源");
  }

  state.predDeckPage = 0;
  state.predDeckPageDir = 0;
  state.debateRunning = true;
  state.activeDebate = {
    symbol,
    stockName,
    runId: null,
    status: "RUNNING",
    step: "run_started",
    label: "启动推演",
    pct: 5,
    displayPct: 5,
    startedAtMs: Date.now(),
    logs: [
      {
        ts: new Date().toTimeString().slice(0, 8),
        step: "run_started",
        label: "启动推演",
        pct: 5,
        message: `正在启动 ${stockName} (${symbol}) 推演任务...`,
      },
    ],
    intermediate: {},
    errorMessage: "",
    errorTraceback: "",
  };
  renderStockPredictionsUI();
  startDebateTicker();

  const cardEl = document.getElementById("pred-launch-card");
  const statusEl = document.getElementById("pred-launch-status");
  if (cardEl) cardEl.classList.add("running");
  if (statusEl) {
    statusEl.textContent = "";
    statusEl.style.display = "none";
  }

  try {
    const res = await fetch(apiUrl("/api/debate/stream"), {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ symbol, custom_focus: customFocus }),
    });
    if (_handleWebAuthExpired(res.status)) return;
    if (!res.ok) throw new Error(`启动失败 (${res.status})`);

    const reader = res.body.getReader();
    const decoder = new TextDecoder("utf-8");
    let buffer = "";
    let sawTerminal = false;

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
        const run = state.activeDebate;
        if (!run) continue;

        if (evt.run_id) run.runId = evt.run_id;
        if (evt.step && evt.step !== "error") run.step = evt.step;
        if (evt.label) run.label = evt.label;
        if (typeof evt.pct === "number") {
          run.pct = Math.max(run.pct, evt.pct);
          run.displayPct = Math.max(run.displayPct, evt.pct);
        }
        run.logs.push({
          ts: evt.ts || new Date().toTimeString().slice(0, 8),
          step: evt.step,
          label: evt.label || "",
          pct: evt.pct ?? Math.round(run.displayPct),
          message: evt.message || "",
        });

        if (evt.step === "bayesian_prior" && evt.data?.bayesian_prior) {
          run.intermediate.bayesian_prior = evt.data.bayesian_prior;
        } else if (evt.step === "thesis_done" && evt.data?.thesis) {
          run.intermediate.thesis = evt.data.thesis;
        } else if (evt.step === "stress_done" && evt.data?.stress_test) {
          run.intermediate.stress_test = evt.data.stress_test;
        } else if (evt.step === "arbiter_done" && evt.data?.arbiter) {
          run.intermediate.arbiter = evt.data.arbiter;
        } else if (evt.step === "round1_done" && evt.data) {
          run.intermediate.bull_r1 = evt.data.bull_r1;
          run.intermediate.bear_r1 = evt.data.bear_r1;
        } else if (evt.step === "judge_r1_done" && evt.data) {
          run.intermediate.judge_r1 = evt.data.judge_r1;
        } else if (evt.step === "round2_done" && evt.data) {
          run.intermediate.bull_r2 = evt.data.bull_r2;
          run.intermediate.bear_r2 = evt.data.bear_r2;
        }

        if (evt.step === "done" && evt.data?.prediction) {
          sawTerminal = true;
          await _completeDebateUIFromPrediction(run, evt.data.prediction);
        } else if (evt.step === "error") {
          sawTerminal = true;
          stopDebateTicker();
          run.status = "FAILED";
          run.label = "推演中断";
          run.errorMessage = evt.message || "未知错误";
          run.errorTraceback = evt.data?.traceback || "";
          updateActiveDebateCardInPlace();
          if (state.viewingLiveDebate === "active") {
            renderLiveDebateView(run, true);
          }
          showToast("推演中断，点击红色卡片查看详细日志");
        } else {
          updateActiveDebateCardInPlace();
          if (state.viewingLiveDebate === "active") {
            renderLiveDebateView(run, true);
          }
        }
      }
    }
    if (!sawTerminal && state.activeDebate && state.activeDebate.status === "RUNNING") {
      if (state.activeDebate.runId) {
        // SSE disconnected (e.g. mobile screen locked or network switch), but backend continues running!
        await _pollRunningDebateUntilDone(state.activeDebate.runId);
        return;
      }
      stopDebateTicker();
      const msg = "推演流连接意外断开，可点击卡片查看已记录步骤。";
      state.activeDebate.status = "FAILED";
      state.activeDebate.label = "连接断开";
      state.activeDebate.errorMessage = msg;
      state.activeDebate.logs.push({
        ts: new Date().toTimeString().slice(0, 8),
        step: "error",
        label: "连接断开",
        pct: Math.round(state.activeDebate.displayPct),
        message: msg,
      });
      updateActiveDebateCardInPlace();
      if (state.viewingLiveDebate === "active") {
        renderLiveDebateView(state.activeDebate, true);
      }
      showToast(msg);
    }
  } catch (err) {
    if (state.activeDebate && state.activeDebate.status === "RUNNING" && state.activeDebate.runId) {
      // Mid-stream network suspension after run started -> seamlessly switch to background polling!
      await _pollRunningDebateUntilDone(state.activeDebate.runId);
      return;
    }
    stopDebateTicker();
    if (state.activeDebate) {
      state.activeDebate.status = "FAILED";
      state.activeDebate.label = "推演失败";
      state.activeDebate.errorMessage = err.message || String(err);
      state.activeDebate.logs.push({
        ts: new Date().toTimeString().slice(0, 8),
        step: "error",
        label: "推演失败",
        pct: Math.round(state.activeDebate.displayPct),
        message: err.message || String(err),
      });
      updateActiveDebateCardInPlace();
      if (state.viewingLiveDebate === "active") {
        renderLiveDebateView(state.activeDebate, true);
      }
    }
    showToast("推演失败，点击卡片查看日志");
  } finally {
    stopDebateTicker();
    state.debateRunning = false;
    if (cardEl) cardEl.classList.remove("running");
    if (statusEl) statusEl.style.display = "none";
  }
}

document.getElementById("pred-launch-card").addEventListener("click", () => {
  startDebateForSelected();
});
document.getElementById("btn-toggle-focus").addEventListener("click", (e) => {
  e.stopPropagation();
  openModal("modal-debate-focus");
  const input = document.getElementById("debate-custom-focus");
  if (input) setTimeout(() => input.focus(), 40);
});
document.getElementById("btn-focus-go").addEventListener("click", () => {
  startDebateForSelected();
});
document.getElementById("debate-custom-focus")?.addEventListener("input", syncFocusTriggerState);

// =====================================================================
// Add Stock Modal Search & CRUD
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
    await loadWatchlist(true);
    if (isMobileViewport()) enterMobileDetailPane({ pushHistory: true });
  } catch (err) {
    showToast(err.message);
  }
});

document.getElementById("btn-hero-remove").addEventListener("click", async () => {
  if (!state.selectedSymbol) return;
  if (state.settings?.web_guest_readonly) {
    promptCloudLoginForPortfolio("当前为公共默认展示自选，请先登录或注册以管理个人自选股");
    return;
  }
  const item = state.watchlist.find((x) => x.symbol === state.selectedSymbol);
  const label = item?.name ? `${item.name} (${state.selectedSymbol})` : state.selectedSymbol;
  const res = await showConfirmDialog({
    title: "移出自选",
    message: `确定将「${label}」移出自选吗？默认保留本地数据，如需一并删除可勾选下方选项：`,
    confirmText: "移出自选",
    danger: true,
    options: [
      {
        key: "delete_trades",
        label: "同时删除持仓数据",
        desc: "永久清空该标的的期初建仓、买卖与分红送转交易流水",
        checked: false,
      },
      {
        key: "delete_debates",
        label: "同时删除推演数据",
        desc: "永久清空该标的的历史推演报告、运行日志、复盘与个股经验记忆",
        checked: false,
      },
    ],
  });
  if (!res?.confirmed) return;
  const delTrades = !!res.values?.delete_trades;
  const delDebates = !!res.values?.delete_debates;
  try {
    const qs = new URLSearchParams({
      delete_trades: delTrades ? "true" : "false",
      delete_debates: delDebates ? "true" : "false",
    });
    await api(`/api/watchlist/${state.selectedSymbol}?${qs.toString()}`, { method: "DELETE" });
    const cleared = [];
    if (delTrades) cleared.push("持仓数据");
    if (delDebates) cleared.push("推演数据");
    showToast(cleared.length ? `已移出自选并删除${cleared.join("与")}` : "已移出自选（历史数据已保留）");
    if (isMobileViewport()) enterMobileListPane({ fromPopState: true });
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
    const _num = (v, fb) => (v !== undefined && v !== null && String(v).trim() !== "" && !Number.isNaN(Number(v)) ? Number(v) : fb);
    const commRate = _num(state.settings.default_commission_rate, 0.00025);
    const minComm = _num(state.settings.min_commission, 5);
    const stamp = type === "SELL" ? _num(state.settings.stamp_duty_rate, 0.0005) : 0;
    const transfer = _num(state.settings.transfer_fee_rate, 0.00001);
    estFee = Math.max(gross * commRate, minComm) + gross * (stamp + transfer);
  }
  preview.textContent = `成交额 ¥${fmtMoney(gross)} · 预估费用 ¥${fmtMoney(estFee)}`;
}

function openQuickTradeFor(symbol) {
  if (state.settings?.web_guest_readonly) {
    promptCloudLoginForPortfolio("请先登录或注册账号，记录的持仓将自动绑定您的账户跨端同步");
    return;
  }
  if (!state.watchlist.length) return showToast("请先添加自选");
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
  const ok = await showConfirmDialog({
    title: "删除流水",
    message: "确定删除该条交易记录并重新计算持仓成本吗？",
    confirmText: "确认删除",
    danger: true,
  });
  if (!ok) return;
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
// Mid-week Tracking & Weekend Review (Per-Stock)
// =====================================================================

function renderReportPageActions(p) {
  const actionsEl = document.getElementById("report-page-actions");
  if (!actionsEl) return;
  if (!p) {
    actionsEl.innerHTML = "";
    return;
  }
  const hasLogs = Array.isArray(p.run_logs) && p.run_logs.length > 0;
  const isLogsActive = state.reportActiveNode === "__logs__";
  const iconLogs = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="4 17 10 11 4 5"/><line x1="12" y1="19" x2="20" y2="19"/></svg>`;
  const logsBtnHtml = hasLogs
    ? `<button type="button" id="btn-report-runlogs" class="circle-icon-btn ${isLogsActive ? "active-log" : ""}" data-tip="${isLogsActive ? "返回报告节点" : "运行日志"}" aria-label="推演运行日志" onclick="toggleReportRunLogsView()">${iconLogs}</button>`
    : "";

  if (!(p.id > 0)) {
    actionsEl.innerHTML = logsBtnHtml;
    return;
  }
  const iconCheck = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="22 12 18 12 15 21 9 3 6 12 2 12"/></svg>`;
  const iconRevise = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="23 4 23 10 17 10"/><path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10"/></svg>`;
  const iconReview = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="8" y="2" width="8" height="4" rx="1"/><path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2"/><path d="m9 14 2 2 4-4"/></svg>`;
  const iconExport = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>`;
  const iconTrash = `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="3 6 5 6 21 6"/><path d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"/><path d="M10 11v6"/><path d="M14 11v6"/></svg>`;

  const mw = state.midweekChecks[p.id];
  let checkControlHtml = `<button type="button" class="circle-icon-btn" data-tip="周中快检" aria-label="周中快检" onclick="triggerMidweekCheck(${p.id})">${iconCheck}</button>`;
  if (mw?.status === "running") {
    checkControlHtml = `
      <span class="report-mw-pill is-running">
        <span class="pred-check-pulse-icon">${iconCheck}</span>
        <span>周中快检中...</span>
      </span>`;
  } else if (mw?.status === "done") {
    const sev = String(mw.check?.severity || "NORMAL").toUpperCase();
    const recRev = Boolean(mw.check?.recommend_revision);
    const sevTone = sev === "BLACK_SWAN" ? "danger" : (sev === "WARNING" || recRev) ? "warn" : "ok";
    checkControlHtml = `
      <button type="button" class="report-mw-pill is-done tone-${sevTone}" title="${esc(mw.check?.summary || "点击查看周中快检结果")}" onclick="viewMidweekCheckResult(${p.id})">
        <span class="pred-check-dot"></span>
        <span>快检完成 · 查看</span>
      </button>`;
  } else if (mw?.status === "error") {
    checkControlHtml = `
      <button type="button" class="report-mw-pill is-done tone-danger" title="${esc(mw.errorMessage || "周中快检失败")}" onclick="triggerMidweekCheck(${p.id})">
        <span class="pred-check-dot"></span>
        <span>快检失败 · 重试</span>
      </button>`;
  }

  const wr = _getWeeklyReviewTaskState(p, p.versions);
  const wrTargetId = wr?.targetPredId || p.id;
  let reviewControlHtml = `<button type="button" class="circle-icon-btn" data-tip="周末复盘" aria-label="本周全轨迹复盘" onclick="triggerWeeklyReview(${p.id})">${iconReview}</button>`;
  if (wr?.status === "running") {
    reviewControlHtml = `
      <span class="report-mw-pill is-running">
        <span class="pred-check-pulse-icon">${iconReview}</span>
        <span>周末复盘中...</span>
      </span>`;
  } else if (wr?.status === "done") {
    const rv = wr.review || {};
    const whipsaw = Boolean(rv.analytics?.path_audit?.stop_whipsaw_risk);
    const revTone = whipsaw ? "warn" : rv.direction_hit ? "ok" : "warn";
    reviewControlHtml = `
      <button type="button" class="report-mw-pill is-done tone-${revTone}" title="点击查看周末复盘结果" onclick="viewWeeklyReviewResult(${wrTargetId})">
        <span class="pred-check-dot"></span>
        <span>复盘完成 · 查看</span>
      </button>`;
  } else if (wr?.status === "error") {
    const isPremature = /尚未收盘|尚未结束/.test(wr.errorMessage || "");
    reviewControlHtml = `
      <button type="button" class="report-mw-pill is-done tone-danger" title="${esc(wr.errorMessage || "周末复盘失败")}" onclick="${isPremature ? `dismissWeeklyReviewState(${wrTargetId})` : `triggerWeeklyReview(${p.id})`}">
        <span class="pred-check-dot"></span>
        <span>${isPremature ? "尚未收盘" : "复盘失败 · 重试"}</span>
      </button>`;
  }

  actionsEl.innerHTML = `
    ${logsBtnHtml}
    <button type="button" class="circle-icon-btn" data-tip="导出 Markdown" aria-label="导出 Markdown 文档" onclick="exportPredictionMarkdown(${p.id})">${iconExport}</button>
    ${checkControlHtml}
    <button type="button" class="circle-icon-btn warn" data-tip="更新推演" aria-label="更新本周推演" onclick="triggerUpdateWeekDebate()">${iconRevise}</button>
    ${reviewControlHtml}
    <button type="button" class="circle-icon-btn warn" data-tip="删除此版" aria-label="删除推演记录" onclick="deletePrediction(${p.id}, true)">${iconTrash}</button>
  `;
}

function _getWeeklyReviewTaskState(pred, siblingItems) {
  if (!pred) return null;
  if (state.weeklyReviews[pred.id]) return state.weeklyReviews[pred.id];
  const sibs = Array.isArray(siblingItems) ? siblingItems : [];
  for (const s of sibs) {
    if (s && state.weeklyReviews[s.id]) return state.weeklyReviews[s.id];
  }
  return null;
}

function _clearWeeklyReviewTaskForIds(ids) {
  for (const id of ids) {
    if (id != null) delete state.weeklyReviews[id];
  }
}

function _syncReportViewForReviewTask(predId) {
  const reportView = document.getElementById("prediction-report-view");
  if (!reportView || reportView.style.display === "none" || state.viewingLiveDebate || !state.currentPrediction) {
    return false;
  }
  const cur = state.currentPrediction;
  const curIds = new Set([Number(cur.id), ...((cur.versions || []).map((v) => Number(v.id)))]);
  if (!curIds.has(Number(predId))) return false;
  renderReportPageActions(cur);
  if (state.reportActiveNode === "review" && !cur.weekly_review) {
    renderPredictionReportPage(cur, "review");
  }
  return true;
}

function _syncReportActionsIfMatching(predId) {
  const reportView = document.getElementById("prediction-report-view");
  if (
    reportView &&
    reportView.style.display !== "none" &&
    !state.viewingLiveDebate &&
    state.currentPrediction &&
    Number(state.currentPrediction.id) === Number(predId)
  ) {
    renderReportPageActions(state.currentPrediction);
  }
}

window.viewMidweekCheckResult = async function (predId) {
  delete state.midweekChecks[predId];
  renderStockPredictionsUI();
  await openPredictionReport(predId, "latest_check");
};

window.dismissMidweekCheckState = function (predId) {
  delete state.midweekChecks[predId];
  renderStockPredictionsUI();
  _syncReportActionsIfMatching(predId);
};

window.triggerMidweekCheck = async function (predId) {
  if (Number(predId) < 0) {
    showToast("这是 W49 五卡堆叠示例（不写入数据库，确认效果后可随时移除）");
    return;
  }
  if (state.midweekChecks[predId]?.status === "running") return;
  const activePidForMw = state.settings?.resolved_provider || state.settings?.reasoning_provider || "gemini";
  const fastFieldByProv = {
    gemini: "cleaning_gemini_model",
    chatgpt: "chatgpt_fast_model",
    claude: "claude_fast_model",
    deepseek: "deepseek_fast_model",
    qwen: "qwen_fast_model",
    volcengine: "volcengine_fast_model",
    kimi: "kimi_fast_model",
    glm: "glm_fast_model",
  };
  const cModel =
    state.settings?.[fastFieldByProv[activePidForMw] || "cleaning_gemini_model"] ||
    state.settings?.deepseek_model ||
    "轻量模型";
  const note = await showPromptDialog({
    title: "周中快检",
    message: `补充盘中突发消息或关注备注（可选）；留空将由 ${cModel} 自动拉取最新行情、公告与快讯巡检。`,
    placeholder: "可选：输入盘中异动、突发公告或关注点，留空直接自动巡检...",
    defaultValue: "",
    confirmText: "开始快检",
    cancelText: "取消",
  });
  if (note === null) return;

  const targetSymbol =
    (state.stockPredictions || []).find((it) => Number(it.id) === Number(predId))?.symbol ||
    (Number(state.currentPrediction?.id) === Number(predId) ? state.currentPrediction.symbol : null) ||
    state.selectedSymbol;

  state.midweekChecks[predId] = {
    status: "running",
    symbol: targetSymbol,
    model: cModel,
    startedAtMs: Date.now(),
    targetPredId: Number(predId),
  };
  renderStockPredictionsUI();
  _syncReportActionsIfMatching(predId);

  try {
    const res = await api(`/api/tracking/check/${predId}`, {
      method: "POST",
      body: JSON.stringify({ user_note: note }),
    });
    invalidatePredictionDetailCache();
    if (targetSymbol) {
      const predList = await api(`/api/predictions?symbol=${targetSymbol}&limit=30`);
      const items = predList.items || [];
      if (state.localStockCache[targetSymbol]) {
        state.localStockCache[targetSymbol].predictions = items;
      }
      if (state.selectedSymbol === targetSymbol) {
        state.stockPredictions = items;
      }
    }
    await loadUsageSummary({ flashOnNew: true }).catch(() => {});
    state.midweekChecks[predId] = {
      status: "done",
      symbol: targetSymbol,
      model: cModel,
      check: res.check,
      targetPredId: Number(predId),
    };
    renderStockPredictionsUI();
    _syncReportActionsIfMatching(predId);
  } catch (err) {
    state.midweekChecks[predId] = {
      status: "error",
      symbol: targetSymbol,
      errorMessage: err.message || "请求失败",
      targetPredId: Number(predId),
    };
    renderStockPredictionsUI();
    _syncReportActionsIfMatching(predId);
  }
};

window.triggerUpdateWeekDebate = async function () {
  closePredictionReportView();
  await startDebateForSelected();
};

window.triggerMidweekRevision = async function (predId) {
  const note = await showPromptDialog({
    title: "周中深度修正",
    message: "输入触发深度修正的原因（将保留原判 v1 并生成新版本）：",
    placeholder: "如：突发业绩预告 / 跌破关键支撑位...",
    defaultValue: "周中异动复评",
    confirmText: "开始修正",
    cancelText: "取消",
  });
  if (note === null) return;
  showToast("正在生成深度修正版...");
  try {
    const res = await api(`/api/tracking/revise/${predId}`, { method: "POST", body: JSON.stringify({ user_note: note }) });
    invalidatePredictionDetailCache();
    showToast(`已生成深度修正版 v${res.prediction.version}`);
    await Promise.all([loadWatchlist(true), loadUsageSummary({ flashOnNew: true })]);
    if (res.prediction?.id) {
      await openPredictionReport(res.prediction.id, "verdict_only");
    }
  } catch (err) {
    showToast("深度修正失败：" + err.message);
  }
};

window.viewWeeklyReviewResult = async function (predId) {
  delete state.weeklyReviews[predId];
  renderStockPredictionsUI();
  await openPredictionReport(predId, "review");
};

window.dismissWeeklyReviewState = function (predId) {
  delete state.weeklyReviews[predId];
  renderStockPredictionsUI();
  _syncReportViewForReviewTask(predId);
};

window.triggerWeeklyReview = async function (predId) {
  const numId = Number(predId);
  if (!(numId > 0)) return;
  if (state.weeklyReviews[numId]?.status === "running") return;

  const matchedPred =
    (state.stockPredictions || []).find((it) => Number(it.id) === numId) ||
    (Number(state.currentPrediction?.id) === numId ? state.currentPrediction : null);
  if (matchedPred) {
    const wkSibs = (state.stockPredictions || []).filter(
      (it) => it.symbol === matchedPred.symbol && (it.iso_week || it.week_label) === (matchedPred.iso_week || matchedPred.week_label)
    );
    if (wkSibs.some((it) => state.weeklyReviews[it.id]?.status === "running")) return;
    _clearWeeklyReviewTaskForIds(wkSibs.map((it) => it.id));
  }

  const targetSymbol = matchedPred?.symbol || state.selectedSymbol;

  state.weeklyReviews[numId] = {
    status: "running",
    symbol: targetSymbol,
    startedAtMs: Date.now(),
    targetPredId: numId,
  };
  renderStockPredictionsUI();
  _syncReportViewForReviewTask(numId);

  try {
    const res = await api(`/api/reviews/${numId}`, { method: "POST", body: JSON.stringify({}) });
    invalidatePredictionDetailCache();
    const anchorId = Number(res.review?.prediction_id || numId);

    if (targetSymbol) {
      const [predList, sb] = await Promise.all([
        api(`/api/predictions?symbol=${targetSymbol}&limit=30`),
        api(`/api/reviews/scoreboard?symbol=${targetSymbol}`),
      ]);
      const items = predList.items || [];
      if (state.localStockCache[targetSymbol]) {
        state.localStockCache[targetSymbol].predictions = items;
        state.localStockCache[targetSymbol].scoreboard = sb;
      }
      if (state.selectedSymbol === targetSymbol) {
        state.stockPredictions = items;
        state.stockScoreboard = sb;
        renderStockScoreboard(sb);
      }
    }
    await loadUsageSummary({ flashOnNew: true }).catch(() => {});

    const reportView = document.getElementById("prediction-report-view");
    const isViewingThisDossier =
      reportView &&
      reportView.style.display !== "none" &&
      !state.viewingLiveDebate &&
      state.currentPrediction &&
      new Set([
        Number(state.currentPrediction.id),
        ...((state.currentPrediction.versions || []).map((v) => Number(v.id))),
      ]).has(numId);

    if (isViewingThisDossier) {
      delete state.weeklyReviews[numId];
      renderStockPredictionsUI();
      await openPredictionReport(anchorId, "review");
    } else {
      state.weeklyReviews[numId] = {
        status: "done",
        symbol: targetSymbol,
        review: res.review,
        targetPredId: anchorId,
      };
      renderStockPredictionsUI();
    }
  } catch (err) {
    state.weeklyReviews[numId] = {
      status: "error",
      symbol: targetSymbol,
      errorMessage: err.message || "周末复盘请求失败",
      targetPredId: numId,
    };
    renderStockPredictionsUI();
    _syncReportViewForReviewTask(numId);
  }
};

// =====================================================================
// Settings Popup Modal
// =====================================================================

// =====================================================================
// Custom Dark Dropdown Enhancer for Settings Modal
// =====================================================================

const customSelectRegistry = new Map();
let activeCustomMenu = null;

function closeActiveCustomMenu() {
  if (!activeCustomMenu) return;
  activeCustomMenu.menu.remove();
  activeCustomMenu.trigger.classList.remove("open");
  activeCustomMenu = null;
}

function syncCustomSelect(selectEl) {
  const entry = customSelectRegistry.get(selectEl);
  if (!entry) return;
  const opt = selectEl.options[selectEl.selectedIndex] || selectEl.options[0];
  entry.labelEl.textContent = opt ? opt.textContent : "";
  entry.trigger.style.display = selectEl.dataset.hiddenByLogic === "1" ? "none" : "inline-flex";
}

function syncAllCustomSelects() {
  customSelectRegistry.forEach((_entry, sel) => syncCustomSelect(sel));
}

function enhanceSettingsSelects() {
  const selects = document.querySelectorAll("#modal-settings select, #modal-role-routing select");
  selects.forEach((sel) => {
    if (customSelectRegistry.has(sel)) return;
    sel.classList.add("cselect-native");

    const trigger = document.createElement("button");
    trigger.type = "button";
    trigger.className = "cselect-trigger";
    if (sel.classList.contains("provider-select")) {
      trigger.classList.add("pill");
      if (sel.classList.contains("role-eval")) trigger.classList.add("role-eval");
      if (sel.classList.contains("role-clean")) trigger.classList.add("role-clean");
      if (sel.classList.contains("role-search")) trigger.classList.add("role-search");
    }

    const labelEl = document.createElement("span");
    labelEl.className = "cselect-label";

    const chevron = document.createElement("span");
    chevron.className = "cselect-chevron";
    chevron.innerHTML = `<svg viewBox="0 0 24 24" width="12" height="12" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="6 9 12 15 18 9"></polyline></svg>`;

    trigger.appendChild(labelEl);
    trigger.appendChild(chevron);
    sel.parentNode.insertBefore(trigger, sel.nextSibling);

    customSelectRegistry.set(sel, { trigger, labelEl });
    syncCustomSelect(sel);

    trigger.addEventListener("click", (evt) => {
      evt.preventDefault();
      evt.stopPropagation();

      if (activeCustomMenu && activeCustomMenu.select === sel) {
        closeActiveCustomMenu();
        return;
      }
      closeActiveCustomMenu();

      const menu = document.createElement("div");
      menu.className = "cselect-menu";

      Array.from(sel.options).forEach((opt) => {
        const item = document.createElement("button");
        item.type = "button";
        item.className = "cselect-option" + (opt.value === sel.value ? " selected" : "");
        item.innerHTML = `<span>${esc(opt.textContent)}</span><span class="cselect-check"><svg viewBox="0 0 24 24" width="12" height="12" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"></polyline></svg></span>`;
        item.addEventListener("click", (e) => {
          e.preventDefault();
          e.stopPropagation();
          if (sel.value !== opt.value) {
            sel.value = opt.value;
            sel.dispatchEvent(new Event("change", { bubbles: true }));
          }
          syncCustomSelect(sel);
          closeActiveCustomMenu();
        });
        menu.appendChild(item);
      });

      document.body.appendChild(menu);
      const rect = trigger.getBoundingClientRect();
      const naturalW = Math.ceil(menu.scrollWidth) + 6;
      const menuW = trigger.classList.contains("pill")
        ? Math.max(rect.width, naturalW, 168)
        : Math.max(rect.width, naturalW);
      menu.style.width = `${menuW}px`;

      const menuH = Math.min(256, menu.scrollHeight + 4);
      const spaceBelow = window.innerHeight - rect.bottom - 12;
      const top = spaceBelow >= menuH || spaceBelow >= rect.top ? rect.bottom + 6 : Math.max(8, rect.top - menuH - 6);
      const left = Math.min(window.innerWidth - menuW - 10, Math.max(8, rect.left));
      menu.style.top = `${top}px`;
      menu.style.left = `${left}px`;

      trigger.classList.add("open");
      activeCustomMenu = { select: sel, trigger, menu };
    });
  });
}

document.addEventListener("click", (e) => {
  if (activeCustomMenu && !e.target.closest(".cselect-menu") && !e.target.closest(".cselect-trigger")) {
    closeActiveCustomMenu();
  }
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") closeActiveCustomMenu();
});
window.addEventListener("resize", closeActiveCustomMenu);
document.querySelector("#modal-settings .modal-scroll-body")?.addEventListener("scroll", closeActiveCustomMenu);

enhanceSettingsSelects();

const FALLBACK_UNRECOMMENDED_WARNING =
  "系统锚定顶级模型推理上限，为收敛 Harness Debt 允许模型高自主推演；部分模型信息整合弱，抗幻觉能力受限，请谨慎使用。";

const PROVIDER_BRAND_ICONS = {
  gemini: `<svg viewBox="0 0 24 24" width="17" height="17" fill="currentColor" aria-hidden="true"><path d="M12 2C12 7.523 16.477 12 22 12C16.477 12 12 16.477 12 22C12 16.477 7.523 12 2 12C7.523 12 12 7.523 12 2Z"/></svg>`,
  chatgpt: `<svg viewBox="0 0 24 24" width="17" height="17" fill="currentColor" aria-hidden="true"><path d="M22.282 9.821a5.985 5.985 0 0 0-.516-4.91 6.046 6.046 0 0 0-6.51-2.9A6.065 6.065 0 0 0 4.981 4.18a5.985 5.985 0 0 0-3.998 2.9 6.046 6.046 0 0 0 .743 7.097 5.98 5.98 0 0 0 .51 4.911 6.051 6.051 0 0 0 6.515 2.9A5.985 5.985 0 0 0 13.26 24a6.056 6.056 0 0 0 5.772-4.206 5.99 5.99 0 0 0 3.997-2.9 6.056 6.056 0 0 0-.747-7.073zM13.26 22.43a4.476 4.476 0 0 1-2.876-1.04l.141-.081 4.779-2.758a.795.795 0 0 0 .392-.681v-6.737l2.02 1.168a.071.071 0 0 1 .038.052v5.583a4.504 4.504 0 0 1-4.494 4.494zM3.6 18.304a4.47 4.47 0 0 1-.535-3.014l.142.085 4.783 2.759a.771.771 0 0 0 .78 0l5.843-3.369v2.332a.08.08 0 0 1-.033.062L9.74 19.95a4.5 4.5 0 0 1-6.14-1.646zM2.34 7.896a4.485 4.485 0 0 1 2.366-1.973V11.6a.766.766 0 0 0 .388.676l5.815 3.355-2.02 1.168a.076.076 0 0 1-.071 0l-4.83-2.786A4.504 4.504 0 0 1 2.34 7.872zm16.597 3.855l-5.833-3.387L15.119 7.2a.076.076 0 0 1 .071 0l4.83 2.791a4.494 4.494 0 0 1-.676 8.105v-5.678a.79.79 0 0 0-.407-.667zm2.01-3.023l-.141-.085-4.774-2.782a.776.776 0 0 0-.785 0L9.409 9.23V6.897a.066.066 0 0 1 .028-.061l4.83-2.787a4.5 4.5 0 0 1 6.68 4.66zm-12.64 4.135l-2.02-1.164a.08.08 0 0 1-.038-.057V6.075a4.5 4.5 0 0 1 7.375-3.453l-.142.08-4.778 2.758a.795.795 0 0 0-.393.681zm1.097-2.365l2.602-1.5 2.607 1.5v2.999l-2.597 1.5-2.607-1.5z"/></svg>`,
  claude: `<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="2.05" stroke-linecap="round" aria-hidden="true"><line x1="12" y1="2.5" x2="12" y2="9.1"/><line x1="12" y1="14.9" x2="12" y2="21.5"/><line x1="2.5" y1="12" x2="9.1" y2="12"/><line x1="14.9" y1="12" x2="21.5" y2="12"/><line x1="5.0" y1="5.0" x2="9.8" y2="9.8"/><line x1="14.2" y1="14.2" x2="19.0" y2="19.0"/><line x1="19.0" y1="5.0" x2="14.2" y2="9.8"/><line x1="9.8" y1="14.2" x2="5.0" y2="19.0"/><line x1="8.2" y1="3.3" x2="10.8" y2="9.4"/><line x1="13.2" y1="14.6" x2="15.8" y2="20.7"/><line x1="20.7" y1="8.2" x2="14.6" y2="10.8"/><line x1="9.4" y1="13.2" x2="3.3" y2="15.8"/><circle cx="12" cy="12" r="2.0" fill="currentColor" stroke="none"/></svg>`,
  deepseek: `<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 13.5C3 9.2 6.8 6.5 11.6 6.5C15.4 6.5 18.1 8.4 19.3 11.2L22 9.5L20.8 13.4C21.1 15.8 18.6 18 14.5 18H9.2C5.6 18 3 16.1 3 13.5Z"/><circle cx="8.2" cy="11.5" r="1" fill="currentColor" stroke="none"/></svg>`,
  qwen: `<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linejoin="round" aria-hidden="true"><polygon points="12,2.6 20.1,7.3 20.1,16.7 12,21.4 3.9,16.7 3.9,7.3"/><polygon points="12,6.6 16.7,14.7 7.3,14.7"/></svg>`,
  volcengine: `<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12.2" r="8.4"/><path d="M8.8 11.4c.4-.6 1.2-.6 1.6 0M13.6 11.4c.4-.6 1.2-.6 1.6 0"/><path d="M9.4 15c1.5 1.3 3.7 1.3 5.2 0"/><path d="M12 3.8c1.1-1.3 2.5-1.4 3.4-.8"/></svg>`,
  kimi: `<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20.2 14.6A8.5 8.5 0 0 1 9.4 3.8a8.5 8.5 0 1 0 10.8 10.8Z"/><circle cx="17.5" cy="6.5" r="1.3" fill="currentColor" stroke="none"/></svg>`,
  glm: `<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3.8" y="3.8" width="16.4" height="16.4" rx="4"/><path d="M8.6 8.8H15.4L8.6 15.2H15.4"/></svg>`,
};

function getProviderBrandIconSvg(providerId) {
  return PROVIDER_BRAND_ICONS[providerId] || PROVIDER_BRAND_ICONS.gemini;
}

const FALLBACK_PROVIDER_CATALOG = [
  {
    id: "gemini",
    name: "Gemini",
    vendor: "Google",
    tier: "primary",
    api_key_field: "gemini_api_key",
    reasoning_model_field: "gemini_model",
    fast_model_field: "cleaning_gemini_model",
    base_url_field: "gemini_base_url",
    proxy_field: "gemini_proxy",
    enable_search_field: "gemini_enable_search",
    default_base_url: "https://generativelanguage.googleapis.com/v1beta",
    key_placeholder: "输入 Gemini API Key",
    search_provider_id: "gemini_search",
    reasoning_models: [
      { id: "gemini-4-carbon", label: "Gemini 4 Carbon" },
      { id: "gemini-4-neon", label: "Gemini 4 Neon" },
      { id: "gemini-4-hydrogen", label: "Gemini 4 Hydrogen" },
    ],
    fast_models: [
      { id: "gemini-4-neon", label: "Gemini 4 Neon" },
      { id: "gemini-4-carbon", label: "Gemini 4 Carbon" },
      { id: "gemini-4-hydrogen", label: "Gemini 4 Hydrogen" },
    ],
  },
  {
    id: "chatgpt",
    name: "ChatGPT",
    vendor: "OpenAI",
    tier: "primary",
    api_key_field: "chatgpt_api_key",
    reasoning_model_field: "chatgpt_model",
    fast_model_field: "chatgpt_fast_model",
    base_url_field: "chatgpt_base_url",
    proxy_field: "chatgpt_proxy",
    enable_search_field: "chatgpt_enable_search",
    default_base_url: "https://api.openai.com/v1",
    key_placeholder: "输入 OpenAI API Key",
    search_provider_id: "chatgpt_search",
    reasoning_models: [
      { id: "gpt-6.3-astra", label: "GPT-6.3 Astra" },
      { id: "gpt-6.2-sol", label: "GPT-6.2 Sol" },
      { id: "gpt-6.1-terra", label: "GPT-6.1 Terra" },
    ],
    fast_models: [
      { id: "gpt-6.1-terra", label: "GPT-6.1 Terra" },
      { id: "gpt-6.2-sol", label: "GPT-6.2 Sol" },
      { id: "gpt-6.3-astra", label: "GPT-6.3 Astra" },
    ],
  },
  {
    id: "claude",
    name: "Claude",
    vendor: "Anthropic",
    tier: "primary",
    api_key_field: "claude_api_key",
    reasoning_model_field: "claude_model",
    fast_model_field: "claude_fast_model",
    base_url_field: "claude_base_url",
    proxy_field: "claude_proxy",
    enable_search_field: "claude_enable_search",
    default_base_url: "https://api.anthropic.com/v1",
    key_placeholder: "输入 Claude API Key",
    search_provider_id: "claude_search",
    reasoning_models: [
      { id: "claude-opus-5-5", label: "Claude Opus 5.5" },
      { id: "claude-fable-5-2", label: "Claude Fable 5.2" },
      { id: "claude-sonnet-5-5", label: "Claude Sonnet 5.5" },
    ],
    fast_models: [
      { id: "claude-sonnet-5-5", label: "Claude Sonnet 5.5" },
      { id: "claude-opus-5-5", label: "Claude Opus 5.5" },
      { id: "claude-fable-5-2", label: "Claude Fable 5.2" },
    ],
  },
  {
    id: "kimi",
    name: "Kimi",
    vendor: "月之暗面",
    tier: "more",
    api_key_field: "kimi_api_key",
    reasoning_model_field: "kimi_model",
    fast_model_field: "kimi_fast_model",
    base_url_field: "kimi_base_url",
    proxy_field: "kimi_proxy",
    enable_search_field: "kimi_enable_search",
    default_base_url: "https://api.moonshot.cn/v1",
    key_placeholder: "输入 Kimi API Key",
    search_provider_id: "kimi_search",
    reasoning_models: [
      { id: "kimi-k3.1-pro", label: "Kimi K3.1 Pro" },
    ],
    fast_models: [
      { id: "kimi-k3.1-pro", label: "Kimi K3.1 Pro" },
    ],
  },
  {
    id: "qwen",
    name: "千问",
    vendor: "阿里云百炼",
    tier: "more",
    api_key_field: "qwen_api_key",
    reasoning_model_field: "qwen_model",
    fast_model_field: "qwen_fast_model",
    base_url_field: "qwen_base_url",
    proxy_field: "qwen_proxy",
    enable_search_field: "qwen_enable_search",
    default_base_url: "https://dashscope.aliyuncs.com/compatible-mode/v1",
    key_placeholder: "输入千问 API Key",
    search_provider_id: "qwen_search",
    reasoning_models: [
      { id: "qwen4-max", label: "Qwen 4 Max" },
    ],
    fast_models: [
      { id: "qwen4-max", label: "Qwen 4 Max" },
    ],
  },
  {
    id: "deepseek",
    name: "DeepSeek",
    vendor: "深度求索",
    tier: "more",
    api_key_field: "deepseek_api_key",
    reasoning_model_field: "deepseek_reasoning_model",
    fast_model_field: "deepseek_fast_model",
    base_url_field: "deepseek_base_url",
    proxy_field: "deepseek_proxy",
    enable_search_field: "deepseek_enable_search",
    default_base_url: "https://api.deepseek.com/v1",
    key_placeholder: "输入 DeepSeek API Key",
    search_provider_id: "deepseek_search",
    reasoning_models: [
      { id: "deepseek-v4-pro", label: "DeepSeek V4 Pro" },
    ],
    fast_models: [
      { id: "deepseek-v4-pro", label: "DeepSeek V4 Pro" },
    ],
  },
  {
    id: "glm",
    name: "智谱",
    vendor: "智谱清言",
    tier: "more",
    api_key_field: "glm_api_key",
    reasoning_model_field: "glm_model",
    fast_model_field: "glm_fast_model",
    base_url_field: "glm_base_url",
    proxy_field: "glm_proxy",
    enable_search_field: "glm_enable_search",
    default_base_url: "https://open.bigmodel.cn/api/paas/v4",
    key_placeholder: "输入智谱 API Key",
    search_provider_id: "glm_search",
    reasoning_models: [
      { id: "glm-5.4", label: "GLM-5.4" },
    ],
    fast_models: [
      { id: "glm-5.4", label: "GLM-5.4" },
    ],
  },
  {
    id: "volcengine",
    name: "豆包",
    vendor: "火山方舟",
    tier: "more",
    api_key_field: "volcengine_api_key",
    reasoning_model_field: "volcengine_model",
    fast_model_field: "volcengine_fast_model",
    base_url_field: "volcengine_base_url",
    proxy_field: "volcengine_proxy",
    enable_search_field: "volcengine_enable_search",
    default_base_url: "https://ark.cn-beijing.volces.com/api/v3",
    key_placeholder: "输入豆包 API Key",
    search_provider_id: "volcengine_search",
    reasoning_models: [
      { id: "doubao-seed-2-1-pro-260915", label: "Doubao Seed 2.1 Pro" },
    ],
    fast_models: [
      { id: "doubao-seed-2-1-pro-260915", label: "Doubao Seed 2.1 Pro" },
    ],
  },
];

const settingsUiState = {
  view: "primary", // "primary" | "more" | "config"
  originView: "primary",
  editingProviderId: "gemini",
  providers: FALLBACK_PROVIDER_CATALOG,
  unrecommendedWarning: FALLBACK_UNRECOMMENDED_WARNING,
};

function getProviderSpec(providerId) {
  return (
    (settingsUiState.providers || FALLBACK_PROVIDER_CATALOG).find((p) => p.id === providerId) ||
    FALLBACK_PROVIDER_CATALOG[0]
  );
}

function hasProviderKeyConfigured(spec) {
  if (!spec || !state.settings) return false;
  const hasFlag = Boolean(state.settings[`has_${spec.api_key_field}`]);
  if (hasFlag) return true;
  if (spec.id === "chatgpt" && state.settings.has_reasoning_api_key) return true;
  return false;
}

function stripParentheticalNotes(labelText) {
  return String(labelText || "")
    .replace(/\s*[（(][^）)]*[）)]\s*/g, "")
    .trim();
}

const RETIRED_BUILTIN_MODELS = new Set([
  "gemini-2.5-pro",
  "gemini-3.1-pro-preview",
  "gemini-3.8-flash",
  "gemini-2.5-flash",
  "gemini-2.5-flash-lite",
  "gemini-4-argon",
  "gpt-5.2",
  "o3",
  "gpt-4o",
  "gpt-4o-mini",
  "gpt-6-luna",
  "claude-opus-4-6",
  "claude-sonnet-4-6",
  "claude-haiku-5-5",
  "claude-haiku-4-5",
  "deepseek-flash",
  "deepseek-chat",
  "deepseek-reasoner",
  "qwen3.8-max",
  "qwen3.7-plus",
  "qwen3.7-flash",
  "qwen3.5-flash",
  "qwen-max-latest",
  "qwen-plus-latest",
  "qwen-turbo-latest",
  "doubao-seed-2-1-turbo-260628",
  "doubao-seed-2-1-lite-260915",
  "doubao-seed-evolving",
  "kimi-k3",
  "kimi-k3.1-pro-highspeed",
  "kimi-k2-thinking",
  "kimi-k2-turbo-preview",
  "moonshot-v1-128k",
  "moonshot-v1-32k",
  "glm-5.3",
  "glm-5.3-flash",
  "glm-5.3-flashx",
  "glm-4-plus",
  "glm-4-air",
  "glm-4-flash",
]);

function populateDynamicModelSelect(selectId, inputId, presets, currentValue, customPlaceholder, allowCustomFallback = true) {
  const sel = document.getElementById(selectId);
  const inp = document.getElementById(inputId);
  if (!sel || !inp) return;
  const list = Array.isArray(presets) && presets.length ? presets : [{ id: currentValue || "default", label: currentValue || "默认模型" }];
  sel.innerHTML =
    list.map((m) => `<option value="${esc(m.id)}">${esc(stripParentheticalNotes(m.label || m.id) || m.id)}</option>`).join("") +
    `<option value="__custom__">自定义模型 ID</option>`;
  if (customPlaceholder) inp.placeholder = customPlaceholder;
  const val = String(currentValue || list[0]?.id || "").trim();
  const presetIds = list.map((m) => m.id);
  if (val && presetIds.includes(val)) {
    sel.value = val;
    inp.value = val;
    inp.style.display = "none";
  } else if (val && allowCustomFallback && !RETIRED_BUILTIN_MODELS.has(val)) {
    sel.value = "__custom__";
    inp.value = val;
    inp.style.display = "block";
  } else {
    sel.value = list[0].id;
    inp.value = list[0].id;
    inp.style.display = "none";
  }
  syncCustomSelect(sel);
}

function renderProviderOptionCards() {
  const primaryBox = document.getElementById("primary-provider-list");
  const moreBox = document.getElementById("more-provider-list");
  const activeHintBox = document.getElementById("settings-active-other-hint");
  const warnTextEl = document.getElementById("harness-warning-text");
  if (warnTextEl) {
    const rawWarn = settingsUiState.unrecommendedWarning || FALLBACK_UNRECOMMENDED_WARNING;
    warnTextEl.textContent = rawWarn.replace(/^不建议[：:]\s*/, "");
  }

  const isCloud = (state.settings?.compute_mode || "byok").toLowerCase() === "cloud" && !!state.settings?.has_cloud_auth_token;
  const activePid = state.settings?.resolved_provider || state.settings?.reasoning_provider || "gemini";
  const stressPid = state.settings?.resolved_stress_provider || activePid;
  const isHetero = !isCloud && Boolean(stressPid && stressPid !== activePid);
  const allSpecs = settingsUiState.providers || FALLBACK_PROVIDER_CATALOG;
  const primarySpecs = allSpecs.filter((p) => p.tier === "primary");
  const moreSpecs = allSpecs.filter((p) => p.tier === "more");

  const arrowSvg = `<svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><line x1="5" y1="12" x2="19" y2="12"></line><polyline points="13 6 19 12 13 18"></polyline></svg>`;

  const renderCardHtml = (spec) => {
    const configured = hasProviderKeyConfigured(spec);
    const isActiveNow = !isCloud && activePid === spec.id && configured;
    const isStressNow = !isCloud && isHetero && stressPid === spec.id && configured;
    let statusHtml = "";
    if (isActiveNow) {
      statusHtml = `<span class="provider-status-pill active-now"><span class="provider-status-dot"></span><span>${isHetero ? "主推理" : "主模型"}</span></span>`;
    } else if (isStressNow) {
      statusHtml = `<span class="provider-status-pill stress-role"><span class="provider-status-dot"></span><span>压测官</span></span>`;
    } else if (configured) {
      statusHtml = `<span class="provider-status-pill">已配置</span>`;
    }

    return `
      <button
        type="button"
        class="provider-option-card ${isActiveNow || isStressNow ? "is-active" : ""}"
        data-provider-id="${esc(spec.id)}"
      >
        <div class="provider-opt-left">
          <span class="provider-opt-icon">${getProviderBrandIconSvg(spec.id)}</span>
          <span class="provider-opt-name">${esc(spec.name)}</span>
        </div>
        <div class="provider-opt-right">
          ${statusHtml}
          <span class="provider-opt-arrow">${arrowSvg}</span>
        </div>
      </button>
    `;
  };

  if (primaryBox) {
    primaryBox.innerHTML = primarySpecs.map((spec) => renderCardHtml(spec)).join("");
    primaryBox.querySelectorAll(".provider-option-card").forEach((btn) => {
      btn.addEventListener("click", () => openProviderConfigView(btn.dataset.providerId, "primary"));
    });
  }

  if (moreBox) {
    moreBox.innerHTML = moreSpecs.map((spec) => renderCardHtml(spec)).join("");
    moreBox.querySelectorAll(".provider-option-card").forEach((btn) => {
      btn.addEventListener("click", () => openProviderConfigView(btn.dataset.providerId, "more"));
    });
  }

  if (activeHintBox) {
    const activeSpec = getProviderSpec(activePid);
    if (isCloud) {
      activeHintBox.innerHTML = `<span class="muted small">已启用内测 Token</span>`;
    } else if (activeSpec && activeSpec.tier === "more" && hasProviderKeyConfigured(activeSpec)) {
      activeHintBox.innerHTML = `<button type="button" class="settings-active-other-btn" id="btn-jump-active-more"><span class="provider-status-dot"></span><span>当前：${esc(activeSpec.name)}</span></button>`;
      document.getElementById("btn-jump-active-more")?.addEventListener("click", () => {
        openProviderConfigView(activeSpec.id, "more");
      });
    } else {
      activeHintBox.innerHTML = "";
    }
  }
}

function setSettingsModalView(viewName) {
  closeActiveCustomMenu();
  settingsUiState.view = viewName;
  const vPrimary = document.getElementById("settings-view-primary");
  const vMore = document.getElementById("settings-view-more");
  const vConfig = document.getElementById("settings-view-config");
  const footer = document.getElementById("settings-config-footer");
  const navBackBtn = document.getElementById("btn-settings-nav-back");
  const headerIconEl = document.getElementById("settings-header-provider-icon");
  const titleEl = document.getElementById("settings-modal-title");
  const betaBtn = document.getElementById("btn-open-beta-token");
  const topMoreWrap = document.getElementById("settings-top-more-wrap");
  const moreMenu = document.getElementById("settings-more-menu");

  if (vPrimary) vPrimary.style.display = viewName === "primary" ? "flex" : "none";
  if (vMore) vMore.style.display = viewName === "more" ? "flex" : "none";
  if (vConfig) vConfig.style.display = viewName === "config" ? "flex" : "none";
  if (footer) footer.style.display = viewName === "config" ? "flex" : "none";

  // Show `内测获Token` and top-right `⋯` menu ONLY on top-level `模型和费用` (`primary`) view
  const isTopPrimary = viewName === "primary";
  if (betaBtn) betaBtn.style.display = isTopPrimary ? "inline-flex" : "none";
  if (topMoreWrap) topMoreWrap.style.display = isTopPrimary ? "block" : "none";
  if (!isTopPrimary && moreMenu) moreMenu.classList.remove("open");

  if (viewName === "primary") {
    if (navBackBtn) navBackBtn.style.display = "none";
    if (headerIconEl) headerIconEl.style.display = "none";
    if (titleEl) titleEl.textContent = "模型和费用";
    renderProviderOptionCards();
  } else if (viewName === "more") {
    if (navBackBtn) navBackBtn.style.display = "inline-flex";
    if (headerIconEl) headerIconEl.style.display = "none";
    if (titleEl) titleEl.textContent = "更多模型";
    renderProviderOptionCards();
  } else if (viewName === "config") {
    const spec = getProviderSpec(settingsUiState.editingProviderId);
    if (navBackBtn) navBackBtn.style.display = "inline-flex";
    if (headerIconEl) {
      headerIconEl.innerHTML = getProviderBrandIconSvg(spec.id);
      headerIconEl.style.display = "inline-flex";
    }
    if (titleEl) titleEl.textContent = spec.name;
  }
}

function getUnifiedProviderModels(spec) {
  const merged = [];
  const seen = new Set();
  for (const list of [spec?.reasoning_models, spec?.fast_models]) {
    for (const item of list || []) {
      if (item && item.id && !seen.has(item.id)) {
        seen.add(item.id);
        merged.push(item);
      }
    }
  }
  return merged;
}

function openProviderConfigView(providerId, originView = "primary") {
  const spec = getProviderSpec(providerId);
  settingsUiState.editingProviderId = spec.id;
  settingsUiState.originView = originView || (spec.tier === "more" ? "more" : "primary");

  const keyInp = document.getElementById("cfg-api-key-input");
  if (keyInp) {
    let savedKeyVal = state.settings?.[spec.api_key_field] || "";
    if (!savedKeyVal && spec.id === "chatgpt" && state.settings?.reasoning_api_key) {
      savedKeyVal = state.settings.reasoning_api_key;
    }
    keyInp.value = savedKeyVal;
    keyInp.placeholder = spec.key_placeholder || "输入 API Key";
    keyInp.oninput = null;
  }

  const rLabel = document.getElementById("cfg-reasoning-model-label");
  const isVolc = spec.id === "volcengine";
  if (rLabel) rLabel.textContent = "模型";

  const configured = hasProviderKeyConfigured(spec);
  const unifiedModels = getUnifiedProviderModels(spec);
  const curRModel = state.settings?.[spec.reasoning_model_field] || unifiedModels[0]?.id || "";
  populateDynamicModelSelect(
    "cfg-reasoning-model-select",
    "cfg-reasoning-model-input",
    unifiedModels,
    curRModel,
    isVolc ? "输入豆包模型名或 ep-xxxx 接入点 ID" : `输入 ${spec.name} 模型 ID`,
    configured
  );

  const foldWrap = document.getElementById("cfg-baseurl-fold");
  const baseInp = document.getElementById("cfg-baseurl-input");
  const curBaseUrl = state.settings?.[spec.base_url_field] || spec.default_base_url || "";
  if (foldWrap) {
    foldWrap.open = Boolean(curBaseUrl && curBaseUrl !== spec.default_base_url);
  }
  if (baseInp) {
    baseInp.value = curBaseUrl;
    baseInp.placeholder = spec.default_base_url;
  }

  setSettingsModalView("config");
}

async function loadSettings({ resetToPrimary = false } = {}) {
  try {
    const data = await api("/api/settings");
    state.settings = data.settings || {};
    if (Array.isArray(data.providers) && data.providers.length) {
      settingsUiState.providers = data.providers;
    }
    if (data.unrecommended_warning) {
      settingsUiState.unrecommendedWarning = data.unrecommended_warning;
    }
    const feesForm = document.getElementById("fees-form");
    if (feesForm) {
      for (const [k, v] of Object.entries(state.settings)) {
        const inp = feesForm.elements.namedItem(k);
        if (inp) inp.value = v ?? "";
      }
    }
    renderProviderOptionCards();
    if (resetToPrimary) {
      setSettingsModalView("primary");
    } else if (settingsUiState.view === "config") {
      openProviderConfigView(settingsUiState.editingProviderId, settingsUiState.originView);
    } else {
      setSettingsModalView(settingsUiState.view || "primary");
    }
    syncComputeModeUI(state.settings.compute_mode || "byok");
    renderCloudAccountState({
      logged_in: !!state.settings.has_cloud_auth_token,
      user: {
        email: state.settings.cloud_user_email || "",
        balance_credits: Number(state.settings.cloud_balance_credits || 0),
      },
      store_url: state.settings.cloud_base_url || "https://stop-dreaming.com/lights-pay",
    });
    syncAllCustomSelects();
  } catch (err) {
    showToast(err.message);
  }
}

function syncComputeModeUI(mode) {
  const m = (mode || "byok").toLowerCase() === "cloud" ? "cloud" : "byok";
  const inp = document.getElementById("compute-mode-input");
  if (inp) inp.value = m;
  const topBetaBtn = document.getElementById("btn-open-beta-token");
  if (topBetaBtn) {
    topBetaBtn.classList.toggle("is-cloud-active", m === "cloud" && !!state.settings?.has_cloud_auth_token);
  }
  const useToggle = document.getElementById("btn-cloud-use-toggle");
  if (useToggle) {
    useToggle.textContent = m === "cloud" ? "切回自备 Key" : "启用内测 Token";
    useToggle.className = m === "cloud" ? "pill-btn ghost sm" : "pill-btn primary sm";
  }
}

function setBetaAuthMode(mode) {
  const isReg = mode !== "login";
  const regTab = document.getElementById("tab-cloud-register");
  const loginTab = document.getElementById("tab-cloud-login");
  const regForm = document.getElementById("cloud-register-form");
  const loginForm = document.getElementById("cloud-login-form");
  const regMsg = document.getElementById("cloud-reg-msg");
  const loginMsg = document.getElementById("cloud-login-msg");

  regTab?.classList.toggle("is-active", isReg);
  loginTab?.classList.toggle("is-active", !isReg);
  if (regForm) regForm.style.display = isReg ? "flex" : "none";
  if (loginForm) loginForm.style.display = isReg ? "none" : "flex";
  if (regMsg) regMsg.textContent = "";
  if (loginMsg) loginMsg.textContent = "";

  // Carry over typed email smoothly when switching between Register and Login
  const regEmailEl = document.getElementById("cloud-reg-email");
  const loginEmailEl = document.getElementById("cloud-login-email");
  if (isReg && regEmailEl && !regEmailEl.value && loginEmailEl?.value) {
    regEmailEl.value = loginEmailEl.value.trim();
  } else if (!isReg && loginEmailEl && !loginEmailEl.value && regEmailEl?.value) {
    loginEmailEl.value = regEmailEl.value.trim();
  }
}

function renderCloudAccountState(info) {
  const loggedIn = !!info?.logged_in;
  const guestBox = document.getElementById("cloud-guest-box");
  const userBox = document.getElementById("cloud-user-box");
  if (guestBox) guestBox.style.display = loggedIn ? "none" : "flex";
  if (userBox) userBox.style.display = loggedIn ? "flex" : "none";
  if (loggedIn) {
    const bal = Number(info?.user?.balance_credits || 0);
    const emEl = document.getElementById("cloud-user-email-txt");
    const balEl = document.getElementById("cloud-user-balance-txt");
    const hintEl = document.getElementById("cloud-user-status-hint");
    const modePillEl = document.getElementById("cloud-user-mode-pill");
    const isCloudMode = (state.settings?.compute_mode || "byok").toLowerCase() === "cloud";
    if (emEl) emEl.textContent = info?.user?.email || "--";
    if (balEl) balEl.textContent = bal.toLocaleString();
    if (modePillEl) {
      modePillEl.textContent = isCloudMode ? "已启用" : "待启用";
      modePillEl.classList.toggle("is-active", isCloudMode);
    }
    if (hintEl) {
      if (bal <= 0) {
        hintEl.textContent = "已登记内测，未来一周请留意邮件邀请获取额度";
      } else if (isCloudMode) {
        hintEl.textContent = "当前正在使用内测云端算力";
      } else {
        hintEl.textContent = "内测额度可用，点击右下角即可启用";
      }
    }
  }
  syncComputeModeUI(state.settings?.compute_mode || "byok");
}

// Standard session & display diagnostics sent ONLY for authenticated Cloud Beta requests (never sent in local BYOK mode)
function collectClientTelemetryMeta() {
  const host = (window.location.hostname || "").toLowerCase();
  const isLocalDesktop = host === "127.0.0.1" || host === "localhost";
  let tz = "";
  try {
    tz = Intl.DateTimeFormat().resolvedOptions().timeZone || "";
  } catch (_) {}
  const params = new URLSearchParams(window.location.search || "");
  const isDark = window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches;

  const meta = {
    surface: isLocalDesktop ? "desktop" : "web",
    platform: navigator.platform || "",
    language: navigator.language || "",
    timezone: tz,
    screen: window.screen ? `${window.screen.width}x${window.screen.height}` : "",
    viewport: `${window.innerWidth || 0}x${window.innerHeight || 0}`,
    dpr: window.devicePixelRatio || 1,
    color_scheme: isDark ? "深色主题" : "浅色主题",
    referrer: document.referrer || "",
  };
  const utmSource = params.get("utm_source") || params.get("from") || "";
  const inviteCode = params.get("inv") || params.get("invite") || "";
  if (utmSource || inviteCode) {
    meta.attribution = { utm_source: utmSource, invite_code: inviteCode };
  }
  return meta;
}

function encodeClientMetaHeader(meta) {
  try {
    const bytes = new TextEncoder().encode(JSON.stringify(meta || {}));
    let bin = "";
    bytes.forEach((b) => { bin += String.fromCharCode(b); });
    return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  } catch (_) {
    return "";
  }
}

async function refreshCloudAccountLive(silent = true) {
  try {
    const metaHdr = encodeClientMetaHeader(collectClientTelemetryMeta());
    const me = await api("/api/cloud/me", {
      headers: metaHdr ? { "X-Client-Meta": metaHdr } : {},
    });
    if (me?.user && state.settings) {
      state.settings.cloud_balance_credits = String(me.user.balance_credits || 0);
      state.settings.cloud_user_email = me.user.email || "";
    }
    renderCloudAccountState(me);
    if (me?.portfolio_synced) {
      invalidatePredictionDetailCache();
      await loadWatchlist(true);
      if (state.selectedSymbol) await selectStock(state.selectedSymbol, true);
    }
    if (!silent) showToast(me?.portfolio_synced ? "账户额度、自选持仓与推演记录已同步刷新" : "内测额度已刷新");
  } catch (err) {
    if (!silent) showToast(err.message);
  }
}

document.getElementById("btn-open-beta-token")?.addEventListener("click", async () => {
  setBetaAuthMode("register");
  await loadSettings();
  openModal("modal-beta-token");
  if (state.settings?.has_cloud_auth_token) {
    refreshCloudAccountLive(true);
  }
});

document.getElementById("tab-cloud-register")?.addEventListener("click", () => setBetaAuthMode("register"));
document.getElementById("tab-cloud-login")?.addEventListener("click", () => setBetaAuthMode("login"));
document.getElementById("btn-switch-to-login")?.addEventListener("click", () => setBetaAuthMode("login"));
document.getElementById("btn-switch-to-register")?.addEventListener("click", () => setBetaAuthMode("register"));

document.getElementById("btn-cloud-use-toggle")?.addEventListener("click", async () => {
  const cur = (state.settings?.compute_mode || "byok").toLowerCase();
  const next = cur === "cloud" ? "byok" : "cloud";
  try {
    const res = await api("/api/settings", {
      method: "PUT",
      body: JSON.stringify({ values: { compute_mode: next } }),
    });
    state.settings = res.settings || state.settings;
    renderCloudAccountState({
      logged_in: !!state.settings?.has_cloud_auth_token,
      user: {
        email: state.settings?.cloud_user_email || "",
        balance_credits: Number(state.settings?.cloud_balance_credits || 0),
      },
    });
    await loadUsageSummary();
    showToast(next === "cloud" ? "已切换为内测 Token 云算力" : "已切回本地自备 API Key 模式");
  } catch (err) {
    showToast(err.message);
  }
});

async function handleCloudAuthSubmit(action) {
  const isReg = action === "register";
  const email = (document.getElementById(isReg ? "cloud-reg-email" : "cloud-login-email")?.value || "").trim();
  const password = document.getElementById(isReg ? "cloud-reg-pwd" : "cloud-login-pwd")?.value || "";
  const password2 = isReg ? (document.getElementById("cloud-reg-pwd2")?.value || "") : password;
  const msgEl = document.getElementById(isReg ? "cloud-reg-msg" : "cloud-login-msg");
  if (msgEl) {
    msgEl.className = "cloud-auth-msg";
    msgEl.textContent = "";
  }
  if (!email || !password) {
    if (msgEl) msgEl.textContent = "请填写邮箱与密码";
    return;
  }
  if (isReg) {
    if (password.length < 6) {
      if (msgEl) msgEl.textContent = "密码长度至少为 6 位";
      return;
    }
    if (password !== password2) {
      if (msgEl) msgEl.textContent = "两次输入的密码不一致";
      return;
    }
  }
  const btn = document.getElementById(isReg ? "btn-cloud-register" : "btn-cloud-login");
  if (btn) btn.disabled = true;
  try {
    const ep = isReg ? "/api/cloud/register" : "/api/cloud/login";
    const res = await api(ep, {
      method: "POST",
      body: JSON.stringify({ email, password, client_meta: collectClientTelemetryMeta() }),
    });
    state.settings = res.settings || state.settings;
    // Registration returns a live JWT and logs the user straight into the inner beta page
    renderCloudAccountState({
      logged_in: true,
      user: res.user,
      store_url: res.store_url,
    });
    ["cloud-reg-pwd", "cloud-reg-pwd2", "cloud-login-pwd"].forEach((id) => {
      const el = document.getElementById(id);
      if (el) el.value = "";
    });
    invalidatePredictionDetailCache();
    await Promise.all([loadWatchlist(false), loadUsageSummary()]);
    const pSync = res.portfolio_sync || {};
    const predCnt = Number(pSync.prediction_count || 0);
    const predSuffix = predCnt > 0 ? `及 ${predCnt} 份推演报告` : "";
    if (pSync.sync_action === "pulled_from_cloud") {
      showToast(`已登录并同步账户自选（${Number(pSync.watchlist_count || 0)} 只标的）、持仓${predSuffix}`);
    } else if (pSync.sync_action === "bound_local_to_cloud") {
      showToast(
        isReg
          ? `注册成功，当前自选（${Number(pSync.watchlist_count || 0)} 只标的）、持仓${predSuffix}已绑定至账户`
          : `已登录并将当前自选（${Number(pSync.watchlist_count || 0)} 只标的）、持仓${predSuffix}绑定至账户`
      );
    } else {
      showToast(isReg ? "已注册并登录，自选、持仓与推演记录将自动跨端同步" : `账号已登录，自选、持仓与推演已同步${predSuffix ? `（含${predSuffix}）` : ""}`);
    }
  } catch (err) {
    if (msgEl) msgEl.textContent = err.message || "请求失败";
  } finally {
    if (btn) btn.disabled = false;
  }
}

document.getElementById("cloud-register-form")?.addEventListener("submit", (e) => {
  e.preventDefault();
  handleCloudAuthSubmit("register");
});
document.getElementById("cloud-login-form")?.addEventListener("submit", (e) => {
  e.preventDefault();
  handleCloudAuthSubmit("login");
});
document.getElementById("btn-cloud-refresh")?.addEventListener("click", () => refreshCloudAccountLive(false));
document.getElementById("btn-cloud-logout")?.addEventListener("click", async () => {
  const choice = await showConfirmDialog({
    title: "退出账号",
    message: "请选择退出后本端自选股、持仓与推演数据的处理方式：",
    confirmText: "确认退出",
    danger: false,
    optionType: "radio",
    options: [
      {
        key: "clear_local",
        label: "清空本端个人自选、持仓与推演记录（推荐）",
        desc: "回到默认访客展示状态，保护持仓与操作建议隐私；下次登录将从服务器完整恢复",
        checked: true,
      },
      {
        key: "keep_local",
        label: "在本端保留当前自选、持仓与推演副本",
        desc: "仅断开云端同步，当前自选股、持仓流水与推演报告继续保留在本端",
        checked: false,
      },
    ],
  });
  if (!choice?.confirmed) return;
  const keepLocal = !!choice.values?.keep_local;
  try {
    const res = await api("/api/cloud/logout", {
      method: "POST",
      body: JSON.stringify({ keep_local_data: keepLocal }),
    });
    state.settings = res.settings || state.settings;
    invalidatePredictionDetailCache();
    renderCloudAccountState({ logged_in: false });
    await Promise.all([loadSettings(), loadWatchlist(false), loadUsageSummary()]);
    showToast(keepLocal ? "已退出账号（本端已保留自选、持仓与推演副本）" : "已退出账号并清理本端个人数据");
  } catch (err) {
    showToast(err.message);
  }
});

document.getElementById("btn-open-more-models")?.addEventListener("click", () => {
  setSettingsModalView("more");
});

function handleSettingsBackNav() {
  if (settingsUiState.view === "config") {
    setSettingsModalView(settingsUiState.originView === "more" ? "more" : "primary");
  } else if (settingsUiState.view === "more") {
    setSettingsModalView("primary");
  }
}

document.getElementById("btn-settings-nav-back")?.addEventListener("click", handleSettingsBackNav);
document.getElementById("btn-settings-footer-back")?.addEventListener("click", handleSettingsBackNav);

[
  ["cfg-reasoning-model-select", "cfg-reasoning-model-input"],
].forEach(([selId, inpId]) => {
  const sel = document.getElementById(selId);
  const inp = document.getElementById(inpId);
  if (sel && inp) {
    sel.addEventListener("change", () => {
      if (sel.value === "__custom__") {
        inp.style.display = "block";
        inp.focus();
      } else {
        inp.value = sel.value;
        inp.style.display = "none";
      }
    });
  }
});

function showConnErrorModal(results) {
  const container = document.getElementById("conn-error-body");
  if (!container) return;
  const rawSpecs = [
    [results?.gemini?.label || "主模型连接", results?.gemini],
    ...(results?.stress_tester ? [[results.stress_tester.label || "压力测试模型", results.stress_tester]] : []),
    ...(results?.deepseek && !results.deepseek.skipped ? [[results.deepseek.label || "辅助清洗通道", results.deepseek]] : []),
    [results?.bocha?.label || "原生联网检索", results?.bocha],
  ];
  container.innerHTML = rawSpecs
    .filter(([, r]) => r != null)
    .map(([label, r]) => {
      const ok = !!r?.ok;
      const statusText = ok
        ? (r?.skipped ? "已跳过" : `正常${r?.latency_ms ? ` (${r.latency_ms}ms)` : ""}`)
        : "连接失败";
      const detail = ok
        ? (r?.skipped ? (r?.message || "") : "")
        : (r?.message || "请检查 API Key、模型名称或网关设置");
      return `
        <div class="conn-error-item ${ok ? "ok" : "fail"}">
          <div class="conn-error-head">
            <span>${esc(label)}</span>
            <span>${esc(statusText)}</span>
          </div>
          ${detail ? `<div class="conn-error-msg">${esc(detail)}</div>` : ""}
        </div>
      `;
    })
    .join("");
  openModal("modal-conn-error");
}

document.getElementById("settings-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  if (settingsUiState.view !== "config") return;
  const spec = getProviderSpec(settingsUiState.editingProviderId);
  const saveBtn = document.getElementById("btn-save-settings");

  const apiKeyVal = (document.getElementById("cfg-api-key-input")?.value || "").trim();
  const rSel = document.getElementById("cfg-reasoning-model-select");
  const rInp = document.getElementById("cfg-reasoning-model-input");
  const unifiedModelVal = (
    ((rSel?.value === "__custom__" ? rInp?.value : rSel?.value) || "").trim() ||
    spec.reasoning_models?.[0]?.id ||
    ""
  );
  const baseUrlVal = (document.getElementById("cfg-baseurl-input")?.value || "").trim() || spec.default_base_url;

  // Decoupled save rule:
  // Only auto-assign `reasoning_provider = spec.id` if NO active configured primary provider exists yet,
  // or if the user is editing the currently active primary provider itself!
  const curActivePid = state.settings?.resolved_provider || state.settings?.reasoning_provider || "gemini";
  const curActiveSpec = getProviderSpec(curActivePid);
  const hasActivePrimaryConfigured = hasProviderKeyConfigured(curActiveSpec);
  const shouldActivateAsPrimary = !hasActivePrimaryConfigured || curActivePid === spec.id;

  const values = {
    [spec.api_key_field]: apiKeyVal,
    [spec.reasoning_model_field]: unifiedModelVal,
    [spec.fast_model_field]: unifiedModelVal,
    [spec.base_url_field]: baseUrlVal,
    [spec.proxy_field]: state.settings?.[spec.proxy_field] ?? "",
    [spec.enable_search_field]: state.settings?.[spec.enable_search_field] ?? "true",
  };

  if (shouldActivateAsPrimary) {
    values.compute_mode = "byok";
    values.reasoning_provider = spec.id;
    values.cleaning_provider = spec.id;
    values.search_provider = spec.search_provider_id || "native_search";
  }

  if (spec.id === "gemini") {
    values.cleaning_gemini_api_key = "";
    values.search_gemini_api_key = "";
    values.cleaning_gemini_model = unifiedModelVal;
    values.search_gemini_model = unifiedModelVal;
  } else if (spec.id === "deepseek") {
    values.deepseek_model = unifiedModelVal;
  }

  if (saveBtn) {
    saveBtn.disabled = true;
    saveBtn.textContent = "验证连接中...";
  }
  try {
    const res = await api("/api/settings/verify-and-save", {
      method: "POST",
      body: JSON.stringify({ values, verify_provider_id: spec.id }),
    });
    if (res.ok && res.saved) {
      await loadSettings({ resetToPrimary: true });
      await loadUsageSummary();
      if (shouldActivateAsPrimary) {
        showToast(`${spec.name} (${unifiedModelVal}) 已保存`);
      } else {
        showToast(`${spec.name} API 已保存（可在右上角「⋯ → 模型选择」切换）`);
      }
    } else {
      showConnErrorModal(res.results || {});
    }
  } catch (err) {
    showConnErrorModal({
      gemini: { ok: false, label: `${spec.name} 模型连接`, message: err.message || "验证请求失败" },
      bocha: { ok: true, skipped: true, message: "未执行" },
    });
  } finally {
    if (saveBtn) {
      saveBtn.disabled = false;
      saveBtn.textContent = "保存配置";
    }
  }
});

function formatCleanProviderModelOption(sp) {
  const mId = state.settings?.[sp.reasoning_model_field] || sp.reasoning_models?.[0]?.id || "";
  const preset = getUnifiedProviderModels(sp).find((m) => m.id === mId);
  const cleanModel = stripParentheticalNotes(preset?.label || mId) || sp.name;
  const low = cleanModel.toLowerCase();
  const knownPrefixes = ["gemini", "gpt", "o1", "o3", "o4", "claude", "deepseek", "qwen", "kimi", "glm", "doubao"];
  if (low.includes(sp.name.toLowerCase()) || knownPrefixes.some((p) => low.startsWith(p))) {
    return cleanModel;
  }
  return `${sp.name} · ${cleanModel}`;
}

function populateRoleRoutingModal() {
  const pSel = document.getElementById("routing-primary-provider-select");
  const sSel = document.getElementById("routing-stress-provider-select");
  const saveBtn = document.getElementById("btn-save-role-routing");
  if (!pSel || !sSel) return;

  const allSpecs = settingsUiState.providers || FALLBACK_PROVIDER_CATALOG;
  const configuredSpecs = allSpecs.filter((sp) => hasProviderKeyConfigured(sp));

  if (configuredSpecs.length === 0) {
    pSel.innerHTML = `<option value="">请先配置 API Key</option>`;
    sSel.innerHTML = `<option value="">请先配置 API Key</option>`;
    if (saveBtn) saveBtn.disabled = true;
    enhanceSettingsSelects();
    syncCustomSelect(pSel);
    syncCustomSelect(sSel);
    return;
  }

  if (saveBtn) saveBtn.disabled = false;
  const curPrimary = state.settings?.resolved_provider || state.settings?.reasoning_provider || configuredSpecs[0].id;
  const effPrimary = configuredSpecs.some((sp) => sp.id === curPrimary) ? curPrimary : configuredSpecs[0].id;
  const curResolvedStress = state.settings?.resolved_stress_provider || effPrimary;
  const effStress = configuredSpecs.some((sp) => sp.id === curResolvedStress) ? curResolvedStress : effPrimary;

  const optionsHtml = configuredSpecs
    .map((sp) => `<option value="${esc(sp.id)}">${esc(formatCleanProviderModelOption(sp))}</option>`)
    .join("");

  pSel.innerHTML = optionsHtml;
  sSel.innerHTML = optionsHtml;
  pSel.value = effPrimary;
  sSel.value = effStress;
  pSel.onchange = null;
  sSel.onchange = null;

  enhanceSettingsSelects();
  syncCustomSelect(pSel);
  syncCustomSelect(sSel);
}

document.getElementById("role-routing-form")?.addEventListener("submit", async (e) => {
  e.preventDefault();
  const pSel = document.getElementById("routing-primary-provider-select");
  const sSel = document.getElementById("routing-stress-provider-select");
  const saveBtn = document.getElementById("btn-save-role-routing");
  const primaryId = (pSel?.value || "").trim();
  if (!primaryId) {
    showToast("请先配置至少一个模型的 API Key");
    return;
  }
  const pSpec = getProviderSpec(primaryId);
  const stressId = (sSel?.value || primaryId).trim();
  const values = {
    compute_mode: "byok",
    reasoning_provider: pSpec.id,
    cleaning_provider: pSpec.id,
    search_provider: pSpec.search_provider_id || "native_search",
    stress_tester_provider: !stressId || stressId === pSpec.id ? "same" : stressId,
  };

  if (saveBtn) {
    saveBtn.disabled = true;
    saveBtn.textContent = "验证中...";
  }
  try {
    const res = await api("/api/settings/verify-and-save", {
      method: "POST",
      body: JSON.stringify({ values }),
    });
    if (res.ok && res.saved) {
      closeModal("modal-role-routing");
      await loadSettings({ resetToPrimary: true });
      await loadUsageSummary();
      showToast("模型选择已保存");
    } else {
      showConnErrorModal(res.results || {});
    }
  } catch (err) {
    showConnErrorModal({
      gemini: { ok: false, label: "模型连接校验", message: err.message || "验证请求失败" },
    });
  } finally {
    if (saveBtn) {
      saveBtn.disabled = false;
      saveBtn.textContent = "保存";
    }
  }
});

document.getElementById("fees-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const fd = new FormData(e.target);
  const values = {};
  for (const [k, v] of fd.entries()) {
    const trimmed = String(v).trim();
    const num = Number(trimmed);
    if (trimmed === "" || Number.isNaN(num) || num < 0) {
      showToast("请填写有效的非负数字费率");
      return;
    }
    values[k] = trimmed;
  }
  try {
    await api("/api/settings", { method: "PUT", body: JSON.stringify({ values }) });
    closeModal("modal-fees");
    showToast("交易费率已保存");
    await loadSettings();
  } catch (err) {
    showToast(err.message);
  }
});

// Settings Header Top-Right More Menu (⋯ -> 主模型与压测 / A股默认交易费率)
const settingsMoreBtn = document.getElementById("btn-settings-more");
const settingsMoreMenu = document.getElementById("settings-more-menu");
if (settingsMoreBtn && settingsMoreMenu) {
  settingsMoreBtn.addEventListener("click", (e) => {
    e.stopPropagation();
    settingsMoreMenu.classList.toggle("open");
  });
  document.getElementById("btn-open-role-routing")?.addEventListener("click", async () => {
    settingsMoreMenu.classList.remove("open");
    await loadSettings();
    populateRoleRoutingModal();
    openModal("modal-role-routing");
  });
  document.getElementById("btn-open-fees").addEventListener("click", async () => {
    settingsMoreMenu.classList.remove("open");
    await loadSettings();
    openModal("modal-fees");
  });
  document.addEventListener("click", (e) => {
    if (!e.target.closest(".more-menu-wrap")) {
      settingsMoreMenu.classList.remove("open");
    }
  });
}

// ESC closes topmost open modal (if conn-error is open, close only conn-error first)

// =====================================================================
// Event Bindings, Window Controls & Boot
// =====================================================================

document.getElementById("btn-hero-news")?.addEventListener("click", openNewsDrawer);
document.getElementById("btn-report-back")?.addEventListener("click", () => closePredictionReportView());
document.getElementById("btn-mobile-back-list")?.addEventListener("click", () => enterMobileListPane());
document.getElementById("btn-pos-trade").addEventListener("click", () => openQuickTradeFor(state.selectedSymbol));
document.getElementById("btn-drawer-add-trade").addEventListener("click", () => openQuickTradeFor(state.drawerSymbol));
document.getElementById("btn-hero-history").addEventListener("click", () => openHistoryDrawer(state.selectedSymbol));
document.getElementById("btn-pos-history").addEventListener("click", () => openHistoryDrawer(state.selectedSymbol));

// Rightward-expanding SH Index Strip & Cost Strip (mutually exclusive so topbar stays clean)
const shTrigger = document.getElementById("sh-index-trigger");
const expandStrip = document.getElementById("indices-expand-strip");
const costTrigger = document.getElementById("cost-trigger");
const costExpandStrip = document.getElementById("cost-expand-strip");

shTrigger.addEventListener("click", () => {
  const isOpen = expandStrip.classList.toggle("open");
  shTrigger.classList.toggle("open", isOpen);
  if (isOpen) {
    if (costExpandStrip) costExpandStrip.classList.remove("open");
    if (costTrigger) costTrigger.classList.remove("open");
    loadIndices();
  }
});
document.getElementById("btn-refresh-indices").addEventListener("click", loadIndices);

if (costTrigger && costExpandStrip) {
  costTrigger.addEventListener("click", () => {
    const isOpen = costExpandStrip.classList.toggle("open");
    costTrigger.classList.toggle("open", isOpen);
    if (isOpen) {
      expandStrip.classList.remove("open");
      shTrigger.classList.remove("open");
      loadUsageSummary();
    }
  });
}

document.getElementById("btn-cost-scope")?.addEventListener("click", (e) => {
  e.stopPropagation();
  state.costScope = state.costScope === "latest" ? "total" : "latest";
  renderUsageStrip();
});

// Top-right Refresh Icon -> Hard-reload UI while keeping current stock/tab
document.getElementById("btn-reload-app").addEventListener("click", () => {
  try {
    if (state.selectedSymbol) sessionStorage.setItem("reload_symbol", state.selectedSymbol);
    if (state.chartPeriod) sessionStorage.setItem("reload_period", state.chartPeriod);
    if (isMobileViewport()) sessionStorage.setItem("reload_mobile_pane", state.mobilePane);
  } catch (_) {}
  window.location.replace(`${window.location.pathname}?_r=${Date.now()}`);
});

// Close floating topbar dropdown strips when tapping outside on mobile
document.addEventListener("click", (e) => {
  if (!isMobileViewport()) return;
  if (!e.target.closest(".topbar-indices-area")) {
    closeTopbarStrips();
  }
});

// Mobile browser hardware Back / iOS edge swipe-back navigation (Report -> Stock Detail -> Watchlist)
window.addEventListener("popstate", (e) => {
  const promptModal = document.getElementById("modal-midweek-prompt");
  if (promptModal && promptModal.classList.contains("open")) {
    resolvePromptDialog(false);
    return;
  }
  const confirmModal = document.getElementById("modal-confirm");
  if (confirmModal && confirmModal.classList.contains("open")) {
    resolveConfirmDialog(false);
    return;
  }
  const openModals = document.querySelectorAll(".modal-backdrop.open");
  if (openModals.length) {
    openModals.forEach((m) => m.classList.remove("open"));
  }

  const targetView = e.state?.loView || "list";
  const reportView = document.getElementById("prediction-report-view");
  if (reportView && reportView.style.display !== "none" && targetView !== "report") {
    closePredictionReportView({ fromPopState: true });
  }
  if (isMobileViewport()) {
    if (targetView === "list") {
      enterMobileListPane({ fromPopState: true });
    } else if (targetView === "detail" || targetView === "report") {
      state.mobilePane = "detail";
      syncMobileBodyClass();
      requestAnimationFrame(() => klineChart.resize());
    }
  }
});

window.addEventListener("resize", () => {
  requestAnimationFrame(() => {
    if (typeof klineChart !== "undefined" && klineChart.resize) klineChart.resize();
  });
});

// Top-right Settings Icon -> Modal Popup (always opens cleanly on Level-1 Model Selection Page)
document.getElementById("btn-open-settings").addEventListener("click", async () => {
  await loadSettings({ resetToPrimary: true });
  openModal("modal-settings");
  if (state.settings?.has_cloud_auth_token) {
    refreshCloudAccountLive(true);
  }
});

// Top-right Prompts & Architecture Guide Icon -> Modal Workbench
const promptsWorkbenchState = {
  overview: "",
  items: [],
  activeKey: "thesis_architect",
  drafts: {},
};

function _syncActivePromptDraftFromInput() {
  const input = document.getElementById("prompt-editor-input");
  const k = promptsWorkbenchState.activeKey;
  if (!input || !k) return;
  promptsWorkbenchState.drafts[k] = input.value;
}

function renderPromptsWorkbenchUI(hintText = "") {
  const items = promptsWorkbenchState.items || [];
  if (!items.length) return;
  if (!items.some((it) => it.key === promptsWorkbenchState.activeKey)) {
    promptsWorkbenchState.activeKey = items[0].key;
  }

  const ovBar = document.getElementById("prompts-overview-bar");
  if (ovBar) ovBar.textContent = promptsWorkbenchState.overview || "";

  let customCnt = 0;
  items.forEach((it) => {
    const draftVal = (promptsWorkbenchState.drafts[it.key] ?? it.current_instructions ?? "").trim();
    const defVal = (it.default_instructions || "").trim();
    if (draftVal && draftVal !== defVal) customCnt += 1;
  });
  const badgeEl = document.getElementById("prompts-custom-badge");
  if (badgeEl) {
    badgeEl.hidden = customCnt === 0;
    badgeEl.textContent = customCnt > 0 ? `已自定义 ${customCnt} 项` : "";
  }

  const navEl = document.getElementById("prompts-role-nav");
  if (navEl) {
    navEl.innerHTML = items
      .map((it) => {
        const isActive = it.key === promptsWorkbenchState.activeKey;
        const draftVal = (promptsWorkbenchState.drafts[it.key] ?? it.current_instructions ?? "").trim();
        const savedVal = (it.current_instructions || "").trim();
        const defVal = (it.default_instructions || "").trim();
        const isDirty = draftVal !== savedVal;
        const isCustom = draftVal && draftVal !== defVal;
        const shortName = it.title.split("·")[0].trim();
        const dotHtml = isDirty
          ? `<span class="prompt-nav-dot is-dirty" title="有未保存修改"></span>`
          : isCustom
          ? `<span class="prompt-nav-dot" title="已自定义"></span>`
          : "";
        return `
          <button type="button" class="prompt-nav-item ${isActive ? "active" : ""}" data-prompt-key="${esc(it.key)}">
            <span class="prompt-nav-left">
              <span class="prompt-nav-stage">${esc(it.stage)}</span>
              <span class="prompt-nav-name">${esc(shortName)}</span>
            </span>
            ${dotHtml}
          </button>`;
      })
      .join("");
  }

  const cur = items.find((it) => it.key === promptsWorkbenchState.activeKey) || items[0];
  const curText = promptsWorkbenchState.drafts[cur.key] ?? cur.current_instructions ?? "";
  const isCurCustom = curText.trim() !== (cur.default_instructions || "").trim();
  const isCurDirty = curText.trim() !== (cur.current_instructions || "").trim();

  const titleEl = document.getElementById("prompt-detail-title");
  const stateEl = document.getElementById("prompt-detail-state");
  const slotEl = document.getElementById("prompt-detail-slot");
  const sumEl = document.getElementById("prompt-detail-summary");
  const inputEl = document.getElementById("prompt-editor-input");
  const schemaEl = document.getElementById("prompt-detail-schema");
  const hintEl = document.getElementById("prompts-save-hint");

  if (titleEl) titleEl.textContent = cur.title;
  if (stateEl) {
    stateEl.textContent = isCurDirty ? "已编辑 · 待保存" : isCurCustom ? "已自定义" : "官方默认";
    stateEl.classList.toggle("is-custom", isCurCustom || isCurDirty);
  }
  if (slotEl) slotEl.textContent = `运行槽位：${cur.model_slot}`;
  if (sumEl) sumEl.textContent = cur.summary;
  if (inputEl && inputEl.value !== curText) inputEl.value = curText;
  if (schemaEl) schemaEl.textContent = cur.locked_schema_preview || "";
  if (hintEl && hintText !== null) hintEl.textContent = hintText;
}

async function loadPromptsWorkbench(hintText = "") {
  const res = await api("/api/prompts");
  promptsWorkbenchState.overview = res.overview || "";
  promptsWorkbenchState.items = res.items || [];
  promptsWorkbenchState.drafts = {};
  for (const it of promptsWorkbenchState.items) {
    promptsWorkbenchState.drafts[it.key] = it.current_instructions || it.default_instructions || "";
  }
  renderPromptsWorkbenchUI(hintText);
}

document.getElementById("btn-open-prompts")?.addEventListener("click", async () => {
  try {
    await loadPromptsWorkbench("");
    openModal("modal-prompts");
  } catch (err) {
    showToast("加载提示词配置失败：" + err.message);
  }
});

document.getElementById("prompts-role-nav")?.addEventListener("click", (e) => {
  const btn = e.target.closest("[data-prompt-key]");
  if (!btn) return;
  _syncActivePromptDraftFromInput();
  promptsWorkbenchState.activeKey = btn.getAttribute("data-prompt-key");
  renderPromptsWorkbenchUI(null);
});

document.getElementById("prompt-editor-input")?.addEventListener("input", () => {
  _syncActivePromptDraftFromInput();
  renderPromptsWorkbenchUI("");
});

document.getElementById("btn-prompt-reset-one")?.addEventListener("click", async () => {
  const k = promptsWorkbenchState.activeKey;
  if (!k) return;
  try {
    const res = await api("/api/prompts/reset", { method: "POST", body: JSON.stringify({ key: k }) });
    const freshItem = (res.items || []).find((x) => x.key === k);
    if (freshItem) {
      const idx = promptsWorkbenchState.items.findIndex((x) => x.key === k);
      if (idx >= 0) promptsWorkbenchState.items[idx] = freshItem;
      promptsWorkbenchState.drafts[k] = freshItem.current_instructions;
    }
    renderPromptsWorkbenchUI("此角色已恢复官方默认提示词");
  } catch (err) {
    renderPromptsWorkbenchUI("恢复失败：" + err.message);
  }
});

document.getElementById("btn-prompt-reset-all")?.addEventListener("click", async () => {
  const roleCount = promptsWorkbenchState.items?.length || 8;
  const ok = await showConfirmDialog({
    title: "全部恢复默认提示词",
    message: `确定将全部 ${roleCount} 个 AI 角色提示词恢复为系统官方默认版本吗？`,
    confirmText: "全部恢复默认",
    danger: true,
  });
  if (!ok) return;
  try {
    const res = await api("/api/prompts/reset", { method: "POST", body: JSON.stringify({}) });
    promptsWorkbenchState.items = res.items || [];
    promptsWorkbenchState.drafts = {};
    for (const it of promptsWorkbenchState.items) {
      promptsWorkbenchState.drafts[it.key] = it.current_instructions;
    }
    renderPromptsWorkbenchUI("全部提示词已恢复官方默认");
  } catch (err) {
    renderPromptsWorkbenchUI("恢复失败：" + err.message);
  }
});

document.getElementById("btn-prompts-save")?.addEventListener("click", async () => {
  _syncActivePromptDraftFromInput();
  const saveBtn = document.getElementById("btn-prompts-save");
  if (saveBtn) saveBtn.disabled = true;
  try {
    const res = await api("/api/prompts", {
      method: "PUT",
      body: JSON.stringify({ overrides: promptsWorkbenchState.drafts }),
    });
    promptsWorkbenchState.items = res.items || [];
    promptsWorkbenchState.drafts = {};
    for (const it of promptsWorkbenchState.items) {
      promptsWorkbenchState.drafts[it.key] = it.current_instructions;
    }
    renderPromptsWorkbenchUI("已保存，后续推演 / 快检 / 复盘立即生效");
  } catch (err) {
    renderPromptsWorkbenchUI("保存失败：" + err.message);
  } finally {
    if (saveBtn) saveBtn.disabled = false;
  }
});

// Frameless Window Controls
document.getElementById("btn-win-min").addEventListener("click", () => {
  if (window.pywebview?.api?.minimize) window.pywebview.api.minimize();
});
document.getElementById("btn-win-close").addEventListener("click", () => {
  if (window.pywebview?.api?.close) window.pywebview.api.close();
  else window.close();
});

async function refreshActiveKline() {
  const symbol = state.selectedSymbol;
  if (!symbol) return;
  const targetPeriod = state.chartPeriod;
  syncChartToolbarMode(targetPeriod);
  const ov = state.overviewCache[symbol];
  const item = state.watchlist.find((x) => x.symbol === symbol);

  if (isIntradayPeriod(targetPeriod)) {
    const res = await loadStockIntraday(symbol);
    if (state.selectedSymbol !== symbol || state.chartPeriod !== targetPeriod) return;
    klineChart.setIntradayData({
      points1m: res?.points_1m || res?.points || [],
      points5m: res?.points_5m || [],
      dates: res?.dates || [],
      dates1m: res?.dates_1m || [],
      preClose: res?.pre_close ?? ov?.quote?.prev_close ?? item?.quote?.prev_close,
      asOf: res?.as_of,
      period: state.chartPeriod,
      prediction: state.chartPrediction,
    });
    return;
  }

  const res = await loadStockKline(symbol, targetPeriod, state.chartAdjust);
  if (state.selectedSymbol !== symbol || state.chartPeriod !== targetPeriod) return;
  if (res && res.bars) {
    klineChart.setData({
      bars: res.bars,
      period: targetPeriod,
      adjust: state.chartAdjust,
      asOf: res.as_of,
      prediction: state.chartPrediction,
      stockName: ov?.name || item?.name || symbol,
    });
  }
}

document.getElementById("kline-period-tabs").addEventListener("click", (e) => {
  const btn = e.target.closest(".seg-btn");
  if (!btn) return;
  if (btn.dataset.period === state.chartPeriod) {
    if (isIntradayPeriod(state.chartPeriod)) {
      klineChart.resetWindow(state.chartPeriod);
    }
    return;
  }
  state.chartPeriod = btn.dataset.period;
  document.querySelectorAll("#kline-period-tabs .seg-btn").forEach((b) => b.classList.toggle("active", b === btn));
  refreshActiveKline();
});

document.getElementById("kline-adjust-tabs").addEventListener("click", (e) => {
  const btn = e.target.closest(".seg-btn");
  if (!btn || btn.dataset.adjust === state.chartAdjust) return;
  state.chartAdjust = btn.dataset.adjust;
  document.querySelectorAll("#kline-adjust-tabs .seg-btn").forEach((b) => b.classList.toggle("active", b === btn));
  refreshActiveKline();
});

document.getElementById("kline-ma-legend").addEventListener("click", (e) => {
  const btn = e.target.closest(".ma-toggle");
  if (!btn) return;
  const isNowOn = klineChart.toggleMa(btn.dataset.ma);
  btn.classList.toggle("active", !!isNowOn);
});

document.getElementById("btn-confirm-ok")?.addEventListener("click", () => resolveConfirmDialog(true));
document.getElementById("btn-confirm-cancel")?.addEventListener("click", () => resolveConfirmDialog(false));
document.getElementById("btn-confirm-close")?.addEventListener("click", () => resolveConfirmDialog(false));
document.getElementById("modal-confirm")?.addEventListener("click", (e) => {
  if (e.target.id === "modal-confirm") resolveConfirmDialog(false);
});

document.getElementById("btn-midweek-ok")?.addEventListener("click", () => resolvePromptDialog(true));
document.getElementById("btn-midweek-cancel")?.addEventListener("click", () => resolvePromptDialog(false));
document.getElementById("btn-midweek-close")?.addEventListener("click", () => resolvePromptDialog(false));
document.getElementById("modal-midweek-prompt")?.addEventListener("click", (e) => {
  if (e.target.id === "modal-midweek-prompt") resolvePromptDialog(false);
});
document.getElementById("midweek-modal-input")?.addEventListener("keydown", (e) => {
  if ((e.ctrlKey || e.metaKey) && e.key === "Enter") {
    e.preventDefault();
    resolvePromptDialog(true);
  }
});

document.querySelectorAll("[data-close-modal]").forEach((btn) => {
  btn.addEventListener("click", () => closeModal(btn.dataset.closeModal));
});
document.querySelectorAll(".modal-backdrop").forEach((bg) => {
  bg.addEventListener("click", (e) => {
    if (e.target === bg) bg.classList.remove("open");
  });
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") {
    const promptModal = document.getElementById("modal-midweek-prompt");
    if (promptModal && promptModal.classList.contains("open")) {
      resolvePromptDialog(false);
      return;
    }
    const confirmModal = document.getElementById("modal-confirm");
    if (confirmModal && confirmModal.classList.contains("open")) {
      resolveConfirmDialog(false);
      return;
    }
    const topErr = document.getElementById("modal-conn-error");
    if (topErr && topErr.classList.contains("open")) {
      topErr.classList.remove("open");
      return;
    }
    const routingModal = document.getElementById("modal-role-routing");
    if (routingModal && routingModal.classList.contains("open")) {
      routingModal.classList.remove("open");
      return;
    }
    const feesModal = document.getElementById("modal-fees");
    if (feesModal && feesModal.classList.contains("open")) {
      feesModal.classList.remove("open");
      return;
    }
    const openModals = document.querySelectorAll(".modal-backdrop.open");
    if (openModals.length) {
      openModals.forEach((m) => m.classList.remove("open"));
      return;
    }
    const reportView = document.getElementById("prediction-report-view");
    if (reportView && reportView.style.display !== "none") {
      closePredictionReportView();
    }
  }
});

// Auto-refresh indices every 15s ONLY during active trading sessions
setInterval(() => {
  if (document.visibilityState === "visible" && isAnyIndexMarketOpen()) loadIndices();
}, 15000);

// Live 3-second real-time price & chart tick during A-share trading hours (lightweight Tencent Level-1 snapshot)
let _liveTickBusy = false;
setInterval(async () => {
  if (_liveTickBusy || document.visibilityState !== "visible" || !state.selectedSymbol) return;
  if (!isAShareMarketOpen()) return;
  const sym = state.selectedSymbol;
  _liveTickBusy = true;
  try {
    const res = await api(`/api/stocks/${sym}/quote`);
    if (state.selectedSymbol !== sym || !res?.quote) return;
    const q = res.quote;
    const item = state.watchlist.find((x) => x.symbol === sym);
    if (item) {
      item.quote = { ...(item.quote || {}), ...q };
      if (state.overviewCache[sym]) {
        state.overviewCache[sym].quote = { ...(state.overviewCache[sym].quote || {}), ...q };
      }
      renderHeroAndPosition(item, state.overviewCache[sym] || null);
      renderWatchlistCards();
    }
    klineChart.patchLivePrice(q);
  } catch (_) {
    // Silent retry on next 3s tick
  } finally {
    _liveTickBusy = false;
  }
}, 3000);

// Gentle 30-second 1-min intraday sync during A-share trading hours (keeps VWAP & exact exchange volume aligned)
let _live1mBusy = false;
setInterval(async () => {
  if (_live1mBusy || document.visibilityState !== "visible" || !state.selectedSymbol) return;
  if (!isIntradayPeriod(state.chartPeriod) || !isAShareMarketOpen()) return;
  const sym = state.selectedSymbol;
  _live1mBusy = true;
  try {
    const res = await api(`/api/stocks/${sym}/intraday?days=5&fresh=true`);
    if (state.selectedSymbol !== sym || !isIntradayPeriod(state.chartPeriod)) return;
    if (res?.points_1m?.length) {
      if (state.intradayCache[sym]) {
        state.intradayCache[sym].points_1m = res.points_1m;
        state.intradayCache[sym].dates_1m = res.dates_1m || [];
        state.intradayCache[sym].as_of = res.as_of;
      }
      klineChart.mergeLive1m(res.points_1m, res.dates_1m, res.as_of);
    }
  } catch (_) {
  } finally {
    _live1mBusy = false;
  }
}, 30000);

(async function boot() {
  let savedSymbol = null;
  let savedMobilePane = null;
  try {
    savedSymbol = sessionStorage.getItem("reload_symbol");
    const savedPeriod = sessionStorage.getItem("reload_period");
    savedMobilePane = sessionStorage.getItem("reload_mobile_pane");
    sessionStorage.removeItem("reload_symbol");
    sessionStorage.removeItem("reload_period");
    sessionStorage.removeItem("reload_mobile_pane");
    if (savedPeriod) {
      const validPeriods = new Set(["intraday", "intraday_5d", "day", "week", "month"]);
      const normPeriod = validPeriods.has(savedPeriod) ? savedPeriod : "intraday";
      state.chartPeriod = normPeriod;
      document.querySelectorAll("#kline-period-tabs .seg-btn").forEach((b) =>
        b.classList.toggle("active", b.dataset.period === normPeriod)
      );
    }
    if (savedSymbol) state.selectedSymbol = savedSymbol;
  } catch (_) {}

  if (isMobileViewport()) {
    state.mobilePane = savedMobilePane === "detail" ? "detail" : "list";
    syncMobileBodyClass();
    try {
      window.history.replaceState({ loView: state.mobilePane, symbol: state.selectedSymbol }, "");
    } catch (_) {}
  }

  await loadSettings();
  await Promise.all([loadIndices(), loadUsageSummary(), loadWatchlist(!!savedSymbol)]);
  if (isMobileViewport() && state.mobilePane === "detail") {
    requestAnimationFrame(() => klineChart.resize());
  }
})();
