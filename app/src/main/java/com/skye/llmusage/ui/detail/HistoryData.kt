package com.skye.llmusage.ui.detail

import com.skye.llmusage.data.AccountType
import com.skye.llmusage.data.db.SnapshotEntity

internal data class HistoryData(
    val snapshots: List<SnapshotEntity>,
    val fiveHour: List<Pair<Long, Float>>,
    val weekly: List<Pair<Long, Float>>,
    val balances: Map<String?, List<SnapshotEntity>>,
)

/** 旧版允许同一编号跨类型复用。仅保留当前类型可判读的样本，原始历史仍用于删除计数。 */
internal fun historyData(accountId: Long, type: AccountType, history: List<SnapshotEntity>): HistoryData {
    val snapshots = mutableListOf<SnapshotEntity>()
    val fiveHour = mutableListOf<Pair<Long, Float>>()
    val weekly = mutableListOf<Pair<Long, Float>>()
    val balances = linkedMapOf<String?, MutableList<SnapshotEntity>>()
    for (row in history) {
        if (row.accountId != accountId) continue
        when (type) {
            AccountType.CODING_PLAN -> {
                if (row.balanceTotal != null) continue
                val hour = row.fiveHourPct?.takeIf { it in 0f..100f }
                val week = row.weeklyPct?.takeIf { it in 0f..100f }
                if (hour == null && week == null) continue
                if (hour != null) fiveHour.add(row.timestamp to hour)
                if (week != null) weekly.add(row.timestamp to week)
                // 日历也不能拿越界值计算峰值。有效的另一档仍要保留。
                snapshots.add(
                    if (hour == row.fiveHourPct && week == row.weeklyPct) row
                    else row.copy(fiveHourPct = hour, weeklyPct = week),
                )
            }
            AccountType.PAYG -> {
                if (row.fiveHourPct != null || row.weeklyPct != null) continue
                if (row.balanceTotal?.toFloat()?.isFinite() != true) continue
                val currency = row.balanceCurrency?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()
                balances.getOrPut(currency) { mutableListOf() }.add(row)
                snapshots.add(row)
            }
        }
    }
    return HistoryData(snapshots, fiveHour, weekly, balances)
}
