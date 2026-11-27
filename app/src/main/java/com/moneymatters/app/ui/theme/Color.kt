package com.moneymatters.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Paper & Ink color roles (design/DESIGN.md → Colors): warm paper or near-black canvas, white or graphite modules on a hairline.
 * Hierarchy comes from tone; semantic colors are for meaning only and always appear small.
 */
@Immutable
data class MoneyColors(
    val isDark: Boolean,
    /** Page behind all modules. */
    val canvas: Color,
    /** Raised controls: icon buttons, pills, chips. */
    val surfaceLowest: Color,
    /** Module (card) surface. */
    val surfaceLow: Color,
    /** Inner panel inside a module. */
    val surface: Color,
    val surfaceHigh: Color,
    val ink: Color,
    val muted: Color,
    val outline: Color,
    /** List dividers inside modules. */
    val divider: Color,
    /** The single strong tone: selected nav, primary button, active bar. Inverts to light in dark theme. */
    val anchor: Color,
    val anchorPressed: Color,
    val onAnchor: Color,
    /** Inactive chart bars and progress tracks. */
    val barIdle: Color,
    /** Bars over a threshold (e.g. days above the daily allowance). */
    val barMid: Color,
    /** Empty dot in dot-matrix visuals. */
    val dotEmpty: Color,
    val positive: Color,
    val positiveContainer: Color,
    val negative: Color,
    val negativeContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val info: Color,
    val infoContainer: Color,
    /** Champagne accent: premium moments only, one per screen. */
    val champagne: Color,
    val champagneContainer: Color,
)

val LightMoneyColors = MoneyColors(
    isDark = false,
    canvas = Color(0xFFF4F4F1),
    surfaceLowest = Color(0xFFFFFFFF),
    surfaceLow = Color(0xFFFFFFFF),
    surface = Color(0xFFF2F1EE),
    surfaceHigh = Color(0xFFECEBE7),
    ink = Color(0xFF151515),
    muted = Color(0xFF5C5C58),
    outline = Color(0xFFE5E4E0),
    divider = Color(0xFFECEBE7),
    anchor = Color(0xFF151515),
    anchorPressed = Color(0xFF2E2E2C),
    onAnchor = Color(0xFFFFFFFF),
    barIdle = Color(0xFFD5D4CF),
    barMid = Color(0xFF8D8C87),
    dotEmpty = Color(0xFFD5D4CF),
    positive = Color(0xFF23784A),
    positiveContainer = Color(0xFFDDF0E4),
    negative = Color(0xFFB33A35),
    negativeContainer = Color(0xFFF9DEDC),
    warning = Color(0xFF8A5A0F),
    warningContainer = Color(0xFFF6E7CC),
    info = Color(0xFF3F5F80),
    infoContainer = Color(0xFFDFE8F1),
    champagne = Color(0xFF7A6A47),
    champagneContainer = Color(0xFFEDE6D6),
)

val DarkMoneyColors = MoneyColors(
    isDark = true,
    canvas = Color(0xFF09090A),
    surfaceLowest = Color(0xFF202023),
    surfaceLow = Color(0xFF141416),
    surface = Color(0xFF1C1C1F),
    surfaceHigh = Color(0xFF26262A),
    ink = Color(0xFFF2F2EF),
    muted = Color(0xFFA6A6A2),
    outline = Color(0xFF26262A),
    divider = Color(0xFF222226),
    anchor = Color(0xFFF2F2EF),
    anchorPressed = Color(0xFFC9C9C5),
    onAnchor = Color(0xFF141416),
    barIdle = Color(0xFF36363B),
    barMid = Color(0xFF6A6A66),
    dotEmpty = Color(0xFF34343A),
    positive = Color(0xFF5BBF86),
    positiveContainer = Color(0xFF16291E),
    negative = Color(0xFFE5726B),
    negativeContainer = Color(0xFF331A18),
    warning = Color(0xFFD9A54A),
    warningContainer = Color(0xFF2E2414),
    info = Color(0xFF8FB0D3),
    infoContainer = Color(0xFF1A2430),
    champagne = Color(0xFFCDBB92),
    champagneContainer = Color(0xFF2B2619),
)
