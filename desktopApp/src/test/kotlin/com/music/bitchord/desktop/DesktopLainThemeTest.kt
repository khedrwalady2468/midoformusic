package com.music.bitchord.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DesktopLainThemeTest {

    @Test
    fun `lain is stored and resolves as a dark theme with its own palette`() {
        assertEquals(DesktopThemeMode.LAIN, DesktopThemeMode.fromStored("LAIN"))
        assertTrue(DesktopTheme.resolveDark(DesktopThemeMode.LAIN, osDark = false))
        assertTrue(DesktopTheme.resolveDark(DesktopThemeMode.LAIN, osDark = true))
        val palette = DesktopTheme.resolvePalette(
            choice = DesktopThemeMode.LAIN,
            osDark = false,
            pitchBlack = true,
        )
        assertEquals(LAIN_PALETTE, palette)
        assertNotEquals(DARK_PALETTE.background, palette.background)
        assertNotEquals(PITCH_BLACK_PALETTE.background, palette.background)
        // Pitch black is a Dark-mode option, never a Lain override.
        assertEquals(false, DesktopTheme.supportsPitchBlack(DesktopThemeMode.LAIN))
    }

    @Test
    fun `lain palette has readable foregrounds and secondary text`() {
        fun linear(channel: Float): Double {
            val value = channel.toDouble()
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        fun luminance(color: Color): Double =
            0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
        fun contrast(foreground: Color, background: Color): Double {
            val a = luminance(foreground)
            val b = luminance(background)
            return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
        }
        assertTrue(contrast(LAIN_PALETTE.foreground, LAIN_PALETTE.background) >= 7.0)
        assertTrue(contrast(LAIN_PALETTE.foreground, LAIN_PALETTE.sidebarSurface) >= 7.0)
        assertTrue(contrast(LAIN_PALETTE.secondary, LAIN_PALETTE.background) >= 4.5)
        assertTrue(contrast(LAIN_PALETTE.secondary, LAIN_PALETTE.cardFill) >= 4.5)
        assertTrue(contrast(LAIN_PALETTE.onAccent, LAIN_PALETTE.accent) >= 7.0)
    }

    @Test
    fun `lain font mode keeps requested weights instead of SF Pro remapping`() {
        assertEquals(DesktopFontMode.LAIN, DesktopFontMode.fromStored("LAIN"))
        val requested = listOf(FontWeight.W400, FontWeight.W500, FontWeight.W600, FontWeight.W700, FontWeight.W800)
        assertEquals(requested, requested.map(DesktopFontMode.LAIN::physicalCut))
        assertTrue(DesktopFontMode.LAIN != DesktopFontMode.LEGACY)
    }

    @Test
    fun `soundcloud and YouTube stay allowed at every quality rung`() {
        for (quality in DesktopAudioQuality.entries) {
            assertTrue(quality.permits(DesktopSourceKind.SOUNDCLOUD), "$quality")
            assertTrue(quality.permits(DesktopSourceKind.YOUTUBE), "$quality")
        }
        assertTrue(DesktopAudioQuality.HIGH.permits(DesktopSourceKind.JIOSAAVN))
        assertTrue(!DesktopAudioQuality.HIGH.permits(DesktopSourceKind.ADDON))
        assertTrue(!DesktopAudioQuality.MEDIUM.permits(DesktopSourceKind.JIOSAAVN))
    }
}
