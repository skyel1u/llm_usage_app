package com.skye.llmusage

import com.skye.llmusage.data.AccountType
import com.skye.llmusage.data.db.SnapshotEntity
import com.skye.llmusage.ui.detail.historyData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryDataTest {
    @Test
    fun `balances stay with their currency and account even when snapshot keys collide`() {
        val usd = SnapshotEntity(id = 7, accountId = 2, timestamp = 10, balanceCurrency = "USD", balanceTotal = 5.0)
        val cny = usd.copy(id = 8, timestamp = 20, balanceCurrency = "CNY", balanceTotal = 36.0)
        val unknown = usd.copy(id = 9, timestamp = 30, balanceCurrency = null, balanceTotal = 0.0)
        val nextUsd = usd.copy(id = 10, timestamp = 40, balanceCurrency = " usd ", balanceTotal = 3.5)
        val rows = listOf(
            usd,
            cny,
            usd.copy(id = 2, accountId = 7, timestamp = 25),
            unknown,
            SnapshotEntity(id = 11, accountId = 2, timestamp = 33, fiveHourPct = 82f),
            nextUsd,
            usd.copy(id = 12, timestamp = 50, balanceTotal = Double.POSITIVE_INFINITY),
        )

        val data = historyData(2, AccountType.PAYG, rows)
        assertEquals(listOf(usd, cny, unknown, nextUsd), data.snapshots)
        assertEquals(listOf(usd, nextUsd), data.balances.getValue("USD"))
        assertEquals(listOf(cny), data.balances.getValue("CNY"))
        assertEquals(listOf(unknown), data.balances.getValue(null))
        assertTrue(data.fiveHour.isEmpty())
        assertTrue(data.weekly.isEmpty())
    }

    @Test
    fun `plan charts and calendar keep real zeros and ignore invalid tiers independently`() {
        val first = SnapshotEntity(accountId = 7, timestamp = 10, fiveHourPct = 0f, weeklyPct = Float.NaN)
        val second = SnapshotEntity(accountId = 7, timestamp = 20, fiveHourPct = 110f, weeklyPct = 42.5f)
        val rows = listOf(
            first,
            second,
            SnapshotEntity(accountId = 7, timestamp = 30, weeklyPct = -1f),
            SnapshotEntity(accountId = 7, timestamp = 40, balanceTotal = 5.0, balanceCurrency = "USD"),
            SnapshotEntity(accountId = 8, timestamp = 50, fiveHourPct = 18f),
        )

        val data = historyData(7, AccountType.CODING_PLAN, rows)
        assertEquals(listOf(10L to 0f), data.fiveHour)
        assertEquals(listOf(20L to 42.5f), data.weekly)
        assertEquals(listOf(first.copy(weeklyPct = null), second.copy(fiveHourPct = null)), data.snapshots)
        assertTrue(data.balances.isEmpty())
    }
}
