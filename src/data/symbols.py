"""A-share symbol normalization and exchange detection."""

from __future__ import annotations

import re
from dataclasses import dataclass

_SYMBOL_RE = re.compile(r"^(?:(SH|SZ|BJ)\.?)?(\d{6})(?:\.(SH|SZ|BJ))?$", re.IGNORECASE)


@dataclass(frozen=True)
class NormalizedSymbol:
    code: str      # 6-digit code, e.g. '600519'
    market: str    # 'sh' | 'sz' | 'bj'

    @property
    def tx_code(self) -> str:
        """Tencent quote prefix code, e.g. 'sh600519'."""
        return f"{self.market}{self.code}"

    @property
    def dot_code(self) -> str:
        """Standard dotted code, e.g. '600519.SH'."""
        return f"{self.code}.{self.market.upper()}"


def infer_market(code: str) -> str:
    """Infer A-share exchange from 6-digit stock/ETF code."""
    if code.startswith(("6", "5", "900")):
        return "sh"
    if code.startswith(("0", "3", "1", "200")):
        return "sz"
    if code.startswith(("4", "8", "920")):
        return "bj"
    raise ValueError(f"无法识别的 A 股代码前缀: {code}")


def normalize_a_share_symbol(raw: str) -> NormalizedSymbol:
    """Normalize inputs like '600519', 'SH600519', '600519.SH', 'sz000001'."""
    cleaned = (raw or "").strip().replace(" ", "")
    match = _SYMBOL_RE.match(cleaned)
    if not match:
        raise ValueError(f"请输入有效的 6 位 A 股代码（如 600519、000001、300750），当前输入: {raw!r}")
    prefix, code, suffix = match.groups()
    explicit = (prefix or suffix or "").lower()
    market = explicit if explicit else infer_market(code)
    return NormalizedSymbol(code=code, market=market)
