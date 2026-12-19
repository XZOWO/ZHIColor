package com.naivety.zhicolor.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.itos.coui.theme.CouiColorScheme
import com.itos.coui.theme.CouiPresets
import org.junit.Assert.assertEquals
import org.junit.Test

class CouiThemeInterpolationTest {

    private fun assertColorClose(expected: Color, actual: Color, epsilon: Float = 0.01f) {
        assertEquals(expected.red, actual.red, epsilon)
        assertEquals(expected.green, actual.green, epsilon)
        assertEquals(expected.blue, actual.blue, epsilon)
        assertEquals(expected.alpha, actual.alpha, epsilon)
    }

    @Test
    fun lerpCouiColorScheme_endpointsAndClampingMatch() {
        val light = CouiPresets.Light
        val dark = CouiPresets.Dark

        val atZero = lerpCouiColorScheme(light, dark, 0f)
        val atNegative = lerpCouiColorScheme(light, dark, -0.5f)
        assertColorClose(light.accent, atZero.accent)
        assertColorClose(light.background, atZero.background)
        assertColorClose(light.card, atZero.card)
        assertColorClose(light.background, atNegative.background)

        val atOne = lerpCouiColorScheme(light, dark, 1f)
        val atOverOne = lerpCouiColorScheme(light, dark, 1.5f)
        assertColorClose(dark.accent, atOne.accent)
        assertColorClose(dark.background, atOne.background)
        assertColorClose(dark.card, atOne.card)
        assertColorClose(dark.onSurface, atOverOne.onSurface)
    }

    @Test
    fun lerpCouiColorScheme_midpointInterpolatesAllChannels() {
        val start = CouiColorScheme(
            accent = Color.Black,
            onAccent = Color.Black,
            surface = Color.Black,
            container = Color.Black,
            onSurface = Color.Black,
            onSurfaceVariant = Color.Black,
            outlineVariant = Color.Black,
            accentOnSurface = Color.Black,
            menuSurface = Color.Black,
            checkboxAccent = Color.Black,
            menuCheckboxAccent = Color.Black,
            background = Color.Black,
            card = Color.Black,
        )
        val stop = CouiColorScheme(
            accent = Color.White,
            onAccent = Color.White,
            surface = Color.White,
            container = Color.White,
            onSurface = Color.White,
            onSurfaceVariant = Color.White,
            outlineVariant = Color.White,
            accentOnSurface = Color.White,
            menuSurface = Color.White,
            checkboxAccent = Color.White,
            menuCheckboxAccent = Color.White,
            background = Color.White,
            card = Color.White,
        )

        val mid = lerpCouiColorScheme(start, stop, 0.5f)
        val expectedMid = lerp(Color.Black, Color.White, 0.5f)
        assertColorClose(expectedMid, mid.accent)
        assertColorClose(expectedMid, mid.onAccent)
        assertColorClose(expectedMid, mid.surface)
        assertColorClose(expectedMid, mid.container)
        assertColorClose(expectedMid, mid.onSurface)
        assertColorClose(expectedMid, mid.onSurfaceVariant)
        assertColorClose(expectedMid, mid.outlineVariant)
        assertColorClose(expectedMid, mid.accentOnSurface)
        assertColorClose(expectedMid, mid.menuSurface)
        assertColorClose(expectedMid, mid.checkboxAccent)
        assertColorClose(expectedMid, mid.menuCheckboxAccent)
        assertColorClose(expectedMid, mid.background)
        assertColorClose(expectedMid, mid.card)
    }
}
