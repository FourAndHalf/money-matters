package com.moneymatters.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the Paper & Ink rules in design/DESIGN.md → Colors and Typography. */
class ThemeTokensTest {

    private val type = MoneyTypography()

    @Test
    fun `words are set in Geist and figures in JetBrains Mono`() {
        val words = listOf(
            type.headlineXl, type.headlineXlMobile, type.headlineLg, type.headlineMd,
            type.bodyLg, type.bodyMd, type.bodySm, type.labelUppercase, type.labelRegular, type.labelBadge,
        )
        val figures = listOf(type.metricHero, type.metricHeroMobile, type.metricCard, type.metricTable, type.metricDelta, type.ledgerMono)
        words.forEach { assertEquals(Geist, it.fontFamily) }
        figures.forEach { assertEquals(JetBrainsMono, it.fontFamily) }
    }

    @Test
    fun `ink and muted text meet 4_5 to 1 on every surface in both themes`() {
        for (c in listOf(LightMoneyColors, DarkMoneyColors)) {
            for (bg in listOf(c.canvas, c.surfaceLow, c.surfaceLowest, c.surface, c.surfaceHigh)) {
                assertTrue("ink on $bg (dark=${c.isDark})", contrast(c.ink, bg) >= 4.5)
                assertTrue("muted on $bg (dark=${c.isDark})", contrast(c.muted, bg) >= 4.5)
            }
            assertTrue("onAnchor on anchor (dark=${c.isDark})", contrast(c.onAnchor, c.anchor) >= 4.5)
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }
}
