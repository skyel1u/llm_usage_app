package com.skye.llmusage.ui.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.skye.llmusage.LlmUsageApp
import com.skye.llmusage.data.AccountUi
import com.skye.llmusage.data.db.SnapshotEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

internal data class TrendSelection(val accounts: List<AccountUi>, val requestedId: Long?) {
    val account = accounts.firstOrNull { it.id == requestedId } ?: accounts.firstOrNull()
}

internal data class TrendUiState(
    val selection: TrendSelection,
    val history: List<SnapshotEntity>?, // null 表示当前账户的首次查询还未返回
    val refreshing: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
internal fun observeTrend(
    selection: SharedFlow<TrendSelection>,
    refreshingIds: Flow<Set<Long>>,
    observeHistory: (Long) -> Flow<List<SnapshotEntity>>,
): Flow<TrendUiState> {
    val history: Flow<Pair<Long, List<SnapshotEntity>>?> = selection
        .map { it.account?.id }
        .distinctUntilChanged()
        .transformLatest { id ->
            emit(null)
            if (id != null) observeHistory(id).collect { emit(id to it) }
        }
    // 选择和查询结果可能交错到达。即使结果为空也要带上查询时的账户编号。
    return combine(selection, history, refreshingIds) { current, result, refreshing ->
        val id = current.account?.id
        TrendUiState(current, result?.takeIf { it.first == id }?.second, id != null && id in refreshing)
    }
}

internal class TrendViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as LlmUsageApp).repository
    private val manualSelection = MutableStateFlow<Long?>(null)
    private val selection = combine(repo.observeAccounts(), manualSelection, ::TrendSelection)
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)

    val state = observeTrend(selection, repo.refreshingIds, repo::observeHistory)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), null)

    fun select(id: Long) {
        manualSelection.value = id
    }

    fun refresh(id: Long) {
        viewModelScope.launch { repo.refresh(id) }
    }
}
