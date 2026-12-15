"""A-share, NEEQ, and HKEX symbol normalization and exchange detection."""

from __future__ import annotations

import re
from dataclasses import dataclass

_SYMBOL_RE = re.compile(r"^(?:(SH|SZ|BJ)\.?)?(\d{6})(?:\.(SH|SZ|BJ))?$", re.IGNORECASE)
_HK_EXPLICIT_RE = re.compile(r"^(?:HK\.?)(\d{1,5})$|^(\d{1,5})(?:\.HK)$", re.IGNORECASE)
_HK_BARE_RE = re.compile(r"^(0\d{4})$")


@dataclass(frozen=True)
class NormalizedSymbol:
    code: str      # 6-digit A-share/NEEQ code (e.g. '002241', '874660') or 5-digit HK code (e.g. '00752')
    market: str    # 'sh' | 'sz' | 'bj' | 'hk'

    @property
    def tx_code(self) -> str:
        """Tencent quote prefix code, e.g. 'sz002241' or 'hk00752'."""
        return f"{self.market}{self.code}"

    @property
    def dot_code(self) -> str:
        """Standard dotted code, e.g. '002241.SZ' or '00752.HK'."""
        return f"{self.code}.{self.market.upper()}"


def infer_market(code: str) -> str:
    """Infer exchange from 6-digit A-share/NEEQ code or 5-digit HKEX code."""
    if len(code) == 5 and code.startswith("0") and code.isdigit():
        return "hk"
    if len(code) == 6 and code.isdigit():
        if code.startswith(("6", "5", "900")):
            return "sh"
        if code.startswith(("0", "3", "1", "200")):
            return "sz"
        if code.startswith(("4", "8", "920")):
            return "bj"
    raise ValueError(f"无法识别的股票代码前缀: {code}")


def normalize_a_share_symbol(raw: str) -> NormalizedSymbol:
    """Normalize inputs like '002241', '688781', '874660', '00752', 'HK00752', '00752.HK'."""
    cleaned = (raw or "").strip().replace(" ", "")
    hk_explicit = _HK_EXPLICIT_RE.match(cleaned)
    if hk_explicit:
        hk_digits = (hk_explicit.group(1) or hk_explicit.group(2) or "").zfill(5)
        return NormalizedSymbol(code=hk_digits, market="hk")
    if _HK_BARE_RE.match(cleaned):
        return NormalizedSymbol(code=cleaned, market="hk")
    match = _SYMBOL_RE.match(cleaned)
    if not match:
        raise ValueError(f"请输入有效的 6 位 A 股/新三板代码或 5 位港股代码（如 002241、688781、00752），当前输入: {raw!r}")
    prefix, code, suffix = match.groups()
    explicit = (prefix or suffix or "").lower()
    market = explicit if explicit else infer_market(code)
    return NormalizedSymbol(code=code, market=market)
