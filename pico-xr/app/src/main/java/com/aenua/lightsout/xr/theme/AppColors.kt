package com.aenua.lightsout.xr.theme

import androidx.compose.ui.graphics.Color

/**
 * Exact design tokens ported 1:1 from `src/app/static/styles.css`:
 * - Pure Apple Stocks Charcoal Dark Palette (`#1C1C1E` canvas, `#242426` rail, `#353538` borderless stock cards)
 * - Mainland China A-share refined matte polarity (`RED = UP #E25352 / #9B2C2C`, `GREEN = DOWN #2EB86B / #1F7A4C`)
 * - Editorial Magazine Research Dossier accents (`#F6D38B`, `#FF9E9C`, `#82E3AF`, `#60A5FA`)
 */
object AppColors {
    // Core Apple Stocks Charcoal Surfaces
    val bgCanvas = Color(0xFF1C1C1E)
    val bgRail = Color(0xFF242426)
    val bgSurface = Color(0xFF28282B)
    val bgCard = Color(0xFF323235)
    val bgCardHover = Color(0xFF3A3A3E)
    val bgCardActive = Color(0xFF424247)
    val bgStockCard = Color(0xFF353538)
    val bgStockCardActive = Color(0xFF46464B)
    val bgNewsCard = Color(0xFF2C2C2F)
    val bgInput = Color(0xFF1D1D1F)
    val bgPillDark = Color(0xFF2F2F33)
    val bgModal = Color(0xFF28282B)
    val bgModalBackdrop = Color(0xB3000000)

    // Borders & Hairlines
    val borderSubtle = Color(0x14FFFFFF) // rgba(255, 255, 255, 0.08)
    val borderMedium = Color(0x1FFFFFFF) // rgba(255, 255, 255, 0.12)
    val borderStrong = Color(0x29FFFFFF) // rgba(255, 255, 255, 0.16)
    val subtleFill = Color(0x0AFFFFFF)   // rgba(255, 255, 255, 0.04)

    // Typography Hierarchy
    val textPrimary = Color(0xFFF5F5F7)
    val textSecondary = Color(0xFFA1A1A6)
    val textMuted = Color(0xFF6E6E73)
    val textEditorialBody = Color(0xFFD9D9E1)

    // A-Share Polarity (Red = Up/Bullish, Green = Down/Bearish)
    val bullRed = Color(0xFFE25352)
    val bullPillBg = Color(0xFF9B2C2C)
    val bullPillText = Color(0xFFFDE2E2)
    val bullRedSoft = Color(0x29E25352)
    val bullRedBorder = Color(0x66E25352)
    val bullEditorialTitle = Color(0xFFFF9E9C)

    val bearGreen = Color(0xFF2EB86B)
    val bearPillBg = Color(0xFF1F7A4C)
    val bearPillText = Color(0xFFD9F5E6)
    val bearGreenSoft = Color(0x292EB86B)
    val bearGreenBorder = Color(0x662EB86B)
    val bearEditorialTitle = Color(0xFF82E3AF)

    val flatPillBg = Color(0xFF4A4A4F)
    val flatPillText = Color(0xFFDCDCE0)

    val warnAmber = Color(0xFFF5A623)
    val warnAmberSoft = Color(0x26F5A623)
    val warnAmberBorder = Color(0x66F5A623)
    val amberEditorialTitle = Color(0xFFF6D38B)

    // Role & Editorial Blue/Teal Accents
    val accentBlue = Color(0xFF60A5FA)
    val accentBlueText = Color(0xFFBFDBFE)
    val accentBlueSoft = Color(0x2460A5FA)
    val accentBlueBorder = Color(0x5993C5FD)
    val roleCleanTeal = Color(0xFF2DD4BF)
    val brandGold = Color(0xFFE5B96E)

    // Stage Playing-Card & Editorial Surfaces (Translucent Charcoal for Mixed VST)
    val stageCardTop = Color(0xF0303036)
    val stageCardBottom = Color(0xF0222226)
    val stageDetailBg = Color(0xF51C1C1E)
    val subtleSurface = Color(0x14FFFFFF)
    val darkCardSurface = Color(0xFF252528)
    val darkOverlaySurface = Color(0xF51C1C1E)
    val mutedBorder = borderSubtle

    // Exact K-Line & Intraday Chart Swatches (`index.html` lines 128-144, 303-331)
    val ma5Silver = Color(0xFFA1A1AA)
    val ma10Gold = Color(0xFFE5A93C)
    val ma20Purple = Color(0xFFB07DF0)
    val ma60Blue = Color(0xFF4C8BF5)
    val intradayBlue = Color(0xFF60A5FA)
    val vwapAmber = Color(0xFFE5A93C)
    val corridorFill = Color(0x1860A5FA)
    val gridLine = Color(0x0FFFFFFF) // rgba(255, 255, 255, 0.06)

    // Backward-compatible aliases
    val ma5Gold = ma5Silver
    val ma10Purple = ma10Gold
    val ma20Cyan = ma20Purple
    val ma60Orange = ma60Blue

    fun signedColor(value: Double?, neutral: Color = textPrimary): Color {
        if (value == null) return neutral
        return when {
            value > 0.0001 -> bullRed
            value < -0.0001 -> bearGreen
            else -> neutral
        }
    }

    fun pctPillBg(value: Double?): Color {
        if (value == null) return flatPillBg
        return when {
            value > 0.0001 -> bullPillBg
            value < -0.0001 -> bearPillBg
            else -> flatPillBg
        }
    }

    fun pctPillFg(value: Double?): Color {
        if (value == null) return flatPillText
        return when {
            value > 0.0001 -> bullPillText
            value < -0.0001 -> bearPillText
            else -> flatPillText
        }
    }

    fun toneColor(tone: String): Color = when (tone.lowercase()) {
        "bull", "bullish", "up" -> bullRed
        "bear", "bearish", "down" -> bearGreen
        "warn", "danger", "neutral" -> warnAmber
        else -> accentBlue
    }

    fun toneEditorialHeadline(tone: String): Color = when (tone.lowercase()) {
        "bull", "bullish", "up" -> bullEditorialTitle
        "bear", "bearish", "down" -> bearEditorialTitle
        "warn", "neutral" -> amberEditorialTitle
        else -> textPrimary
    }

    fun toneSoftBg(tone: String): Color = when (tone.lowercase()) {
        "bull", "bullish", "up" -> bullRedSoft
        "bear", "bearish", "down" -> bearGreenSoft
        "warn", "danger" -> warnAmberSoft
        else -> accentBlueSoft
    }

    fun toneBorder(tone: String): Color = when (tone.lowercase()) {
        "bull", "bullish", "up" -> bullRedBorder
        "bear", "bearish", "down" -> bearGreenBorder
        "warn", "danger" -> warnAmberBorder
        else -> borderMedium
    }

    fun ratingTone(rating: String): String = when (rating.trim()) {
        "吃大肉", "亮灯冲锋", "小吃一口" -> "bull"
        "关灯吃面", "关灯预警" -> "bear"
        else -> "warn"
    }

    fun isLightsOutWarning(rating: String): Boolean {
        val r = rating.trim()
        return r == "关灯预警" || r == "关灯吃面" || r.contains("关灯")
    }
}
