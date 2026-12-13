package com.skye.llmusage

import com.skye.llmusage.data.db.SnapshotEntity
import com.skye.llmusage.ui.buildHeatWeeks
import com.skye.llmusage.ui.heatLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class HeatmapTest {
    private val utc = ZoneId.of("UTC")
    private val monday = LocalDate.of(2026, 9, 21)

    private fun sample(date: LocalDate, hour: Int = 0) = SnapshotEntity(
        accountId = 1,
        timestamp = date.atTime(hour, 0).atZone(utc).toInstant().toEpochMilli(),
    )

    @Test
    fun `only sampled five hour percentages have a level`() {
        assertNull(heatLevel(null))
        assertEquals(0, heatLevel(0f))
        assertEquals(1, heatLevel(0.5f))
        assertEquals(1, heatLevel(24.9f))
        assertEquals(2, heatLevel(25f))
        assertEquals(2, heatLevel(49.9f))
        assertEquals(3, heatLevel(50f))
        assertEquals(3, heatLevel(74.9f))
        assertEquals(4, heatLevel(75f))
        assertEquals(4, heatLevel(100f))
    }

    @Test
    fun `Monday Wednesday and Sunday grids end on today even with a future sample`() {
        for (day in listOf(1, 3, 7)) {
            val today = monday.plusDays(day - 1L)
            val future = sample(today.plusDays(1)).copy(fiveHourPct = 95f)
            val weeks = buildHeatWeeks(listOf(future), weeks = 4, today = today, zone = utc)
            assertEquals(4, weeks.size)
            assertEquals(day, weeks.last().size)
            val days = weeks.flatten()
            assertEquals(DayOfWeek.MONDAY, days.first().date.dayOfWeek)
            assertEquals(today, days.last().date)
            days.zipWithNext().forEach { (a, b) -> assertEquals(a.date.plusDays(1), b.date) }
            days.forEach { assertNull(it.sample) }
        }
    }

    @Test
    fun `Sunday midnight rolls one full week out and keeps Sunday adjacent to Monday`() {
        val sunday = monday.minusDays(1)
        val before = sample(sunday, 23).copy(fiveHourPct = 10f)
        val midnight = sample(monday).copy(fiveHourPct = 20f)
        val snapshots = listOf(before, midnight)
        val old = buildHeatWeeks(snapshots, 2, sunday, utc)
        val new = buildHeatWeeks(snapshots, 2, monday, utc)
        assertEquals(old.last(), new.first())
        assertEquals(before, new.first().last().sample)
        assertEquals(midnight, new.last().single().sample)
    }

    @Test
    fun `changing zone moves samples even when today does not change`() {
        val night = sample(monday, 20).copy(fiveHourPct = 12f)
        val today = monday.plusDays(1)
        val inUtc = buildHeatWeeks(listOf(night), 1, today, utc).single()
        val inChina = buildHeatWeeks(listOf(night), 1, today, ZoneId.of("Asia/Shanghai")).single()
        assertEquals(night, inUtc[0].sample)
        assertNull(inUtc[1].sample)
        assertNull(inChina[0].sample)
        assertEquals(night, inChina[1].sample)
    }

    @Test
    fun `peak keeps sample time and uses the same rounding as other charts`() {
        val peak = sample(monday, 9).copy(fiveHourPct = 42.5f)
        val samples = listOf(
            sample(monday, 15).copy(fiveHourPct = 30.5f),
            peak,
            sample(monday, 20).copy(weeklyPct = 80f),
        )
        val day = buildHeatWeeks(samples, 1, monday, utc).single().single()
        assertEquals(3, day.snapshotCount)
        assertEquals(peak, day.sample)
        assertEquals("43%", day.peak)
    }

    @Test
    fun `explicit zero weekly only and missing days stay distinct`() {
        val zero = sample(monday).copy(fiveHourPct = 0f)
        val weekly = sample(monday.plusDays(1), 12).copy(weeklyPct = 60f)
        val samples = listOf(
            zero,
            sample(monday, 9).copy(weeklyPct = 50f),
            weekly,
            sample(monday.plusDays(1), 8).copy(weeklyPct = 70f),
        )
        val days = buildHeatWeeks(samples, 1, monday.plusDays(2), utc).single()
        assertEquals("0%", days[0].peak)
        assertEquals(weekly, days[1].sample)
        assertNull(days[1].peak)
        assertNull(days[2].sample)
        assertEquals(0, days[2].snapshotCount)
    }

    @Test
    fun `balance records show the latest balance and count without a usage level`() {
        val latest = sample(monday, 13).copy(balanceTotal = 0.0, balanceCurrency = "USD")
        val earlier = sample(monday, 10).copy(balanceTotal = 10.0, balanceCurrency = "USD")
        val day = buildHeatWeeks(listOf(latest, earlier), 1, monday, utc).single().single()
        assertEquals(2, day.snapshotCount)
        assertEquals(latest, day.sample)
        assertNull(day.peak)
        assertNull(heatLevel(day.sample?.fiveHourPct))
    }
}
