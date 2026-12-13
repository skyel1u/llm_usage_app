package com.skye.llmusage.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.skye.llmusage.R
import com.skye.llmusage.ui.RefreshIcon

@Composable
fun TrendRoute(onEdit: (Long) -> Unit) {
    val vm: TrendViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    TrendScreen(state, onSelectAccount = vm::select, onRefresh = vm::refresh, onEdit = onEdit)
}

@Composable
internal fun TrendScreen(
    state: TrendUiState?,
    onSelectAccount: (Long) -> Unit,
    onRefresh: (Long) -> Unit,
    onEdit: (Long) -> Unit,
) {
    val content = Modifier.fillMaxSize().statusBarsPadding()
    if (state == null) {
        HistoryLoading(content)
        return
    }
    val account = state.selection.account
    if (account == null) {
        EmptyTrendState(content)
        return
    }

    Column(content) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 8.dp),
        ) {
            items(state.selection.accounts, key = { it.id }) { item ->
                FilterChip(
                    selected = item.id == account.id,
                    onClick = { onSelectAccount(item.id) },
                    label = { Text(stringResource(R.string.trend_account_chip_fmt, item.id, item.name)) },
                )
            }
        }
        key(account.id) {
            HistoryContent(
                account = account,
                history = state.history,
                refreshing = state.refreshing,
                onRefresh = { onRefresh(account.id) },
                showCalendar = true,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(account.name, style = MaterialTheme.typography.titleLarge)
                        Text(
                            accountSite(account),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onRefresh(account.id) }, enabled = !state.refreshing) {
                        if (state.refreshing) HistoryLoading(Modifier.size(24.dp))
                        else RefreshIcon(spinning = false)
                    }
                    IconButton(onClick = { onEdit(account.id) }) {
                        Icon(Icons.Rounded.Edit, stringResource(R.string.edit_account))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyTrendState(modifier: Modifier) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.trend_empty_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.trend_empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
