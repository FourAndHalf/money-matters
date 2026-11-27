package com.moneymatters.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.moneymatters.app.R

/**
 * Geist for every word, JetBrains Mono for figures only (amounts, ledgers), both bundled (OFL) so the app never
 * depends on downloadable fonts. Weights 400/500/600 only; nothing heavier (design/DESIGN.md → Typography).
 * JetBrains Mono has no ₹ glyph, so Android falls back to the system font for that one character.
 */
val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)

val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_semibold, FontWeight.SemiBold),
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0, family: FontFamily = Geist) = TextStyle(
    fontFamily = family,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    letterSpacing = tracking.em,
    fontFeatureSettings = "tnum",
)

/**
 * Type scale; names match the `typography` tokens in design/DESIGN.md. Words are Geist; `metric*` and `ledgerMono`
 * are JetBrains Mono so figures read as data and line up in columns.
 */
@Immutable
data class MoneyTypography(
    val headlineXl: TextStyle = style(34, 40, FontWeight.SemiBold, -0.035),
    val headlineXlMobile: TextStyle = style(30, 36, FontWeight.SemiBold, -0.03),
    val headlineLg: TextStyle = style(19, 24, FontWeight.SemiBold, -0.02),
    val headlineMd: TextStyle = style(16, 22, FontWeight.SemiBold, -0.0125),
    val bodyLg: TextStyle = style(16, 24, FontWeight.Normal),
    val bodyMd: TextStyle = style(14, 20, FontWeight.Normal),
    val bodySm: TextStyle = style(12, 16, FontWeight.Normal),
    val metricHero: TextStyle = style(34, 40, FontWeight.Medium, -0.045, JetBrainsMono),
    val metricHeroMobile: TextStyle = style(32, 38, FontWeight.Medium, -0.045, JetBrainsMono),
    val metricCard: TextStyle = style(18, 24, FontWeight.Medium, -0.03, JetBrainsMono),
    val metricTable: TextStyle = style(13, 18, FontWeight.Medium, -0.01, JetBrainsMono),
    val metricDelta: TextStyle = style(10, 12, FontWeight.SemiBold, family = JetBrainsMono),
    val ledgerMono: TextStyle = style(12, 18, FontWeight.Normal, family = JetBrainsMono),
    val labelUppercase: TextStyle = style(10, 12, FontWeight.SemiBold, 0.09),
    val labelRegular: TextStyle = style(12, 16, FontWeight.Medium),
    /** Status badges and pills: words, with tabular figures. */
    val labelBadge: TextStyle = style(11, 14, FontWeight.SemiBold),
)
