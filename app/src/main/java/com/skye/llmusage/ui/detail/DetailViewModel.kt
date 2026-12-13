package com.skye.llmusage.ui.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.skye.llmusage.LlmUsageApp
import com.skye.llmusage.data.AccountUi
import com.skye.llmusage.data.db.SnapshotEntity
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** 等账户和全部历史都读完再发布，确保删除确认里的数量包含旧类型的快照。 */
internal data class DetailUiState(
    val account: AccountUi?,
    val history: List<SnapshotEntity>,
    val refreshing: Boolean,
)

internal class DetailViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as LlmUsageApp).repository

    fun state(id: Long) = combine(
        repo.observeAccount(id), repo.observeHistory(id), repo.refreshingIds,
    ) { account, history, refreshing ->
        DetailUiState(account, history, id in refreshing)
    }

    fun refresh(id: Long) {
        viewModelScope.launch { repo.refresh(id) }
    }

    fun delete(id: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            repo.deleteAccount(id)
            onDone()
        }
    }
}
