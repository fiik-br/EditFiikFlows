package com.fiik.EditFlows.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ColorHexTest {
    @Test
    fun parseAcceptsAllSupportedFormats() {
        assertEquals(0xFF336699.toInt(), ColorHex.parse("#336699"))
        assertEquals(0x80336699.toInt(), ColorHex.parse("80336699"))
        assertEquals(0xFFFFFFFF.toInt(), ColorHex.parse("#fff"))
        assertEquals(0xFF12AB34.toInt(), ColorHex.parse(" #12ab34 "))
    }

    @Test
    fun parseRejectsInvalidInput() {
        assertNull(ColorHex.parse(null))
        assertNull(ColorHex.parse(""))
        assertNull(ColorHex.parse("#12"))
        assertNull(ColorHex.parse("#GGHHII"))
        assertNull(ColorHex.parse("#123456789"))
    }

    @Test
    fun formatUsesEightDigitArgb() {
        assertEquals("#80336699", ColorHex.format(0x80336699.toInt()))
        assertEquals("#336699", ColorHex.formatRgb(0x80336699.toInt()))
    }

    @Test
    fun withAlphaChangesOnlyAlphaChannel() {
        val result = ColorHex.withAlpha(0x80336699.toInt(), 200)
        assertEquals(200, ColorHex.alpha(result))
        assertEquals("#C8336699", ColorHex.format(result))
    }
}
