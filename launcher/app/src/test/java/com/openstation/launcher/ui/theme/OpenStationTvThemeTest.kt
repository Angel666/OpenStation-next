package com.openstation.launcher.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class OpenStationTvThemeTest {

    private fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    @Test
    fun eachThemeHasDistinctSurfacesAndReadableContrast() {
        val palettes = LiquidGlassKit.THEMES.map { paletteForTheme(it.id) }
        assertEquals(6, palettes.size)
        assertEquals(6, palettes.map { it.background }.toSet().size)
        assertEquals(6, palettes.map { it.surface1 }.toSet().size)
        assertEquals(6, palettes.map { it.surface2 }.toSet().size)
        assertEquals(6, palettes.map { it.surface3 }.toSet().size)
        assertEquals(6, palettes.map { it.border }.toSet().size)
        assertEquals(6, palettes.map { it.accent }.toSet().size)

        val onPrimaryDark = Color(0xFF07111F)
        for (p in palettes) {
            assertTrue("textPrimary on background (${p.themeId})", contrastRatio(p.textPrimary, p.background) >= 12f)
            assertTrue("textPrimary on surface3 (${p.themeId})", contrastRatio(p.textPrimary, p.surface3) >= 8f)
            assertTrue("textSecondary on surface1 (${p.themeId})", contrastRatio(p.textSecondary, p.surface1) >= 6f)
            assertTrue("accent on background (${p.themeId})", contrastRatio(p.accent, p.background) >= 4.5f)
            assertTrue("dark onPrimary on accent (${p.themeId})", contrastRatio(onPrimaryDark, p.accent) >= 6f)
        }
    }

    @Test
    fun unknownThemeFallsBackToDefault() {
        val fallback = paletteForTheme("non_existent_theme")
        assertEquals("obsidian_gold", fallback.themeId)
        assertEquals(paletteForTheme("obsidian_gold"), fallback)
    }
}
