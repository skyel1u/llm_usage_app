package com.skye.llmusage

import com.skye.llmusage.ui.nearestHistoryPoint
import com.skye.llmusage.ui.niceCeil
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartAxisTest {

    @Test
    fun `selects both ends of a thirty second interval at epoch millisecond precision`() {
        val points = listOf(1_780_000_000_000L to 20f, 1_780_000_030_000L to 80f)
        assertEquals(0, nearestHistoryPoint(points, 0.0))
        assertEquals(0, nearestHistoryPoint(points, 0.5))
        assertEquals(1, nearestHistoryPoint(points, 0.501))
        assertEquals(1, nearestHistoryPoint(points, 1.0))
    }

    @Test
    fun `drag follows time rather than index and clamps outside the plot`() {
        val start = 1_780_000_000_000L
        val points = listOf(start to 5f, start + 1_000L to 10f, start + 100_000L to 15f)
        assertEquals(0, nearestHistoryPoint(points, -0.1))
        assertEquals(1, nearestHistoryPoint(points, 0.01))
        assertEquals(1, nearestHistoryPoint(points, 0.5))
        assertEquals(2, nearestHistoryPoint(points, 0.51))
        assertEquals(2, nearestHistoryPoint(points, 1.1))
    }

    @Test
    fun `samples at the same instant can each be selected`() {
        val points = listOf(42L to 1f, 42L to 2f, 42L to 3f)
        assertEquals(0, nearestHistoryPoint(points, 0.1))
        assertEquals(1, nearestHistoryPoint(points, 0.5))
        assertEquals(2, nearestHistoryPoint(points, 0.9))
    }

    @Test
    fun `rounds up to 1-2-5-10 steps`() {
        assertEquals(1f, niceCeil(0f), 1e-6f)
        assertEquals(1f, niceCeil(-5f), 1e-6f)
        assertEquals(0.5f, niceCeil(0.4f), 1e-6f)
        assertEquals(2f, niceCeil(1.5f), 1e-6f)
        assertEquals(5f, niceCeil(3.3f), 1e-6f)
        assertEquals(10f, niceCeil(7f), 1e-6f)
        assertEquals(20f, niceCeil(12f), 1e-6f)
        assertEquals(100f, niceCeil(99.9f), 1e-6f)
        assertEquals(200f, niceCeil(123.4f), 1e-6f)
    }
}
