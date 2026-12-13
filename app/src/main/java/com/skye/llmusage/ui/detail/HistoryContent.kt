package com.skye.llmusage.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.skye.llmusage.R
import com.skye.llmusage.data.AccountType
import com.skye.llmusage.data.AccountUi
import com.skye.llmusage.data.db.SnapshotEntity
import com.skye.llmusage.ui.ChartLegend
import com.skye.llmusage.ui.HistoryChart
import com.skye.llmusage.ui.UsageHeatmap
import com.skye.llmusage.ui.niceCeil
import com.skye.llmusage.util.Fmt

@Composable
internal fun accountSite(account: AccountUi) =
    stringResource(R.string.detail_account_site_fmt, account.provider.displayName, account.id)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HistoryLoading(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) { LoadingIndicator() }
}

@Composable
internal fun HistoryContent(
    account: AccountUi,
    history: List<SnapshotEntity>?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    showCalendar: Boolean,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
) {
    val data = remember(account.id, account.type, history) {
        history?.let { historyData(account.id, account.type, it) }
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                header()
                RefreshStatus(account, refreshing, onRefresh)
            }
        }
        if (data == null) {
            item { HistoryLoading(Modifier.fillMaxWidth()) }
            return@LazyColumn
        }
        if (data.snapshots.isEmpty()) {
            if (!refreshing && account.lastError == null) {
                item {
                    Text(
                        stringResource(R.string.history_get_sample),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@LazyColumn
        }
        if (showCalendar) {
            item {
                val title = when (account.type) {
                    AccountType.PAYG -> R.string.history_heatmap_balance
                    AccountType.CODING_PLAN -> R.string.history_heatmap_plan
                }
                HistoryCard(stringResource(title)) { UsageHeatmap(snapshots = data.snapshots) }
            }
        }
        if (data.fiveHour.isNotEmpty()) {
            item {
                HistoryCard(stringResource(R.string.five_hour_label)) {
                    HistoryChart(points = data.fiveHour)
                    ChartLegend(MaterialTheme.colorScheme.primary, stringResource(R.string.legend_five_hour))
                }
            }
        }
        if (data.weekly.isNotEmpty()) {
            item {
                HistoryCard(stringResource(R.string.weekly_label)) {
                    HistoryChart(points = data.weekly)
                    ChartLegend(MaterialTheme.colorScheme.primary, stringResource(R.string.legend_weekly))
                }
            }
        }
        data.balances.forEach { (currency, rows) ->
            item(key = "balance:$currency") { BalanceHistory(currency, rows) }
        }
    }
}

@Composable
private fun RefreshStatus(account: AccountUi, refreshing: Boolean, onRefresh: () -> Unit) {
    val lastSuccess = account.lastRefreshMs
    val error = account.lastError
    val status = when {
        lastSuccess != null -> stringResource(R.string.history_success_fmt, Fmt.formatAbsolute(lastSuccess))
        !refreshing && error == null -> stringResource(R.string.never_refreshed)
        else -> null
    }
    if (status != null) {
        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (refreshing) {
        Text(stringResource(R.string.history_refreshing), style = MaterialTheme.typography.bodyMedium)
    } else if (error != null) {
        Text(
            stringResource(if (lastSuccess == null) R.string.history_first_failure_fmt else R.string.history_failure_fmt, error),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = onRefresh) { Text(stringResource(R.string.history_retry)) }
    }
}

@Composable
private fun BalanceHistory(currency: String?, rows: List<SnapshotEntity>) {
    val points = remember(rows) { rows.map { it.timestamp to checkNotNull(it.balanceTotal).toFloat() } }
    val maximum = remember(points) { niceCeil(points.maxOf { it.second }).coerceAtMost(Float.MAX_VALUE) }
    val title = stringResource(
        R.string.history_currency_title_fmt,
        stringResource(R.string.balance_history_title),
        currency ?: stringResource(R.string.history_currency_unknown),
    )
    HistoryCard(title) {
        if (points.size > 1) {
            Text(
                Fmt.money(currency, checkNotNull(rows.last().balanceTotal)),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            stringResource(R.string.snapshot_count_fmt, points.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HistoryChart(
            points = points,
            yMax = maximum,
            formatY = { Fmt.moneyAxis(currency, it.toDouble()) },
            tooltip = { time, value ->
                // Float 仅用于画线，显示大额余额时保留原始金额的小数位。
                val index = rows.binarySearchBy(time) { it.timestamp }
                val amount = rows.getOrNull(index)?.balanceTotal?.takeIf { it.toFloat() == value } ?: value.toDouble()
                "${Fmt.money(currency, amount)} · ${Fmt.formatAbsolute(time)}"
            },
        )
    }
}

@Composable
private fun HistoryCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}
