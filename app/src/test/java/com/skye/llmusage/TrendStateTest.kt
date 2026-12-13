package com.skye.llmusage

import com.skye.llmusage.data.AccountType
import com.skye.llmusage.data.AccountUi
import com.skye.llmusage.data.Provider
import com.skye.llmusage.data.db.SnapshotEntity
import com.skye.llmusage.ui.detail.TrendSelection
import com.skye.llmusage.ui.detail.observeTrend
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendStateTest {
    private val first = AccountUi(
        id = 3, name = "个人", type = AccountType.CODING_PLAN, provider = Provider.GLM_CN,
        lastRefreshMs = null, lastError = null, level = null, fiveHour = null, weekly = null, balance = null,
    )
    private val second = first.copy(id = 8)

    @Test
    fun `switch hides prior history and refresh while waiting for an empty query`() = runBlocking {
        val accounts = listOf(first, second)
        val selection = MutableStateFlow(TrendSelection(accounts, first.id))
        val samples = listOf(SnapshotEntity(accountId = first.id, timestamp = 10, fiveHourPct = 80f))
        val query = CompletableDeferred<List<SnapshotEntity>>()
        val states = observeTrend(selection, flowOf(setOf(first.id))) { id ->
            if (id == first.id) flowOf(samples) else flow { emit(query.await()) }
        }

        val result = withTimeout(2_000) {
            states.first { state ->
                if (state.selection.account?.id == first.id) {
                    if (state.history != null) {
                        assertTrue(state.refreshing)
                        assertEquals(samples, state.history)
                        selection.value = TrendSelection(accounts, second.id)
                    }
                    false
                } else {
                    assertEquals(second, state.selection.account)
                    assertFalse(state.refreshing)
                    if (state.history == null) query.complete(emptyList())
                    state.history != null
                }
            }
        }
        assertTrue(query.isCompleted)
        assertEquals(emptyList<SnapshotEntity>(), result.history)
    }

    @Test
    fun `removing selected account falls back to a remaining account or no selection`() {
        assertEquals(first, TrendSelection(listOf(first), second.id).account)
        assertEquals(null, TrendSelection(emptyList(), second.id).account)
    }
}
