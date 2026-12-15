"""Tests for A-share symbol normalization."""

import pytest

from src.data.symbols import normalize_a_share_symbol


@pytest.mark.parametrize(
    "raw,code,market,tx",
    [
        ("600519", "600519", "sh", "sh600519"),
        ("SH600519", "600519", "sh", "sh600519"),
        ("600519.SH", "600519", "sh", "sh600519"),
        ("000001", "000001", "sz", "sz000001"),
        ("300750.sz", "300750", "sz", "sz300750"),
        ("920982", "920982", "bj", "bj920982"),
        ("874660", "874660", "bj", "bj874660"),
        ("00752", "00752", "hk", "hk00752"),
        ("HK00752", "00752", "hk", "hk00752"),
        ("00752.HK", "00752", "hk", "hk00752"),
        ("752.HK", "00752", "hk", "hk00752"),
        ("510300", "510300", "sh", "sh510300"),
    ],
)
def test_normalize_valid_symbols(raw: str, code: str, market: str, tx: str) -> None:
    norm = normalize_a_share_symbol(raw)
    assert norm.code == code
    assert norm.market == market
    assert norm.tx_code == tx


@pytest.mark.parametrize("bad", ["", "AAPL", "12345", "700000", "SH123"])
def test_normalize_invalid_symbols(bad: str) -> None:
    with pytest.raises(ValueError):
        normalize_a_share_symbol(bad)
