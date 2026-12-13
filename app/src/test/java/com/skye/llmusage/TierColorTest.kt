package com.skye.llmusage

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.skye.llmusage.ui.theme.tierTextColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TierColorTest {
    @Test
    fun `warnings start at 70 and alerts at 90 on light and dark cards`() {
        for ((primary, background) in listOf(
            Color(0xFF4355B9) to Color.White,
            Color(0xFFBAC3FF) to Color(0xFF0E0E13),
        )) {
            fun color(pct: Float) = tierTextColor(pct, primary, background)
            assertEquals(primary, color(69.99f))
            assertNotEquals(primary, color(70f))
            assertEquals(color(70f), color(89.99f))
            assertNotEquals(color(70f), color(90f))
            assertEquals(color(90f), color(100f))
        }
    }

    @Test
    fun `small text keeps contrast even when the dynamic primary matches the card`() {
        for (background in listOf(Color.White, Color(0xFF0E0E13), Color(0xFF767676), Color(0xFF706660))) {
            for (pct in listOf(0f, 70f, 90f)) {
                val text = tierTextColor(pct, primary = background, background = background)
                val a = text.luminance() + 0.05f
                val b = background.luminance() + 0.05f
                assertTrue("$pct% on $background", maxOf(a, b) / minOf(a, b) >= 4.5f)
            }
        }
    }
}
