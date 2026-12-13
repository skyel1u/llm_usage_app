package com.skye.llmusage.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.skye.llmusage.R
import com.skye.llmusage.ui.RefreshIcon

@Composable
fun DetailRoute(accountId: Long, onBack: () -> Unit, onEdit: (Long) -> Unit) {
    val vm: DetailViewModel = viewModel()
    key(accountId) {
        val state by remember(vm, accountId) { vm.state(accountId) }.collectAsStateWithLifecycle(initialValue = null)
        DetailScreen(
            state = state,
            onBack = onBack,
            onEdit = onEdit,
            onDelete = { vm.delete(it, onBack) },
            onRefresh = vm::refresh,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailScreen(
    state: DetailUiState?,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onRefresh: (Long) -> Unit,
) {
    val account = state?.account
    var showDelete by remember(account?.id) { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = {
                    Text(
                        account?.name ?: stringResource(R.string.detail_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (state != null && account != null) {
                        IconButton(onClick = { onRefresh(account.id) }, enabled = !state.refreshing) {
                            RefreshIcon(spinning = state.refreshing)
                        }
                        IconButton(onClick = { onEdit(account.id) }) {
                            Icon(Icons.Rounded.Edit, stringResource(R.string.edit_account))
                        }
                        IconButton(onClick = { showDelete = true }) {
                            Icon(Icons.Rounded.Delete, stringResource(R.string.delete_account))
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        val content = Modifier.padding(padding).fillMaxSize()
        when {
            state == null -> HistoryLoading(content)
            account == null -> Box(content.padding(16.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.detail_account_missing))
            }
            else -> HistoryContent(
                account = account,
                history = state.history,
                refreshing = state.refreshing,
                onRefresh = { onRefresh(account.id) },
                showCalendar = false,
                modifier = content,
            ) {
                Text(accountSite(account), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.snapshot_count_fmt, state.history.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showDelete && state != null && account != null) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.delete_confirm_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(accountSite(account), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.detail_delete_fmt, account.name, state.history.size))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    onDelete(account.id)
                }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
