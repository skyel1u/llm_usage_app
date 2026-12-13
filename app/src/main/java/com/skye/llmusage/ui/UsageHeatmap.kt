package com.skye.llmusage.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.skye.llmusage.R
import com.skye.llmusage.data.db.SnapshotEntity
import com.skye.llmusage.util.Fmt
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val HeatWeeks = 26
private val CellGap = 3.dp
private val CellShape = RoundedCornerShape(3.dp)
private val DateFmt = DateTimeFormatter.ofPattern("yyyy年M月d日")
private val TimeFmt = DateTimeFormatter.ofPattern("HH:mm")

/** 优先取 5 小时峰值，同值或仅有周指标、余额时取最后一次有效采样。 */
private val SampleOrder = compareBy<SnapshotEntity> { it.fiveHourPct }
    .thenBy { it.fiveHourPct == null && (it.weeklyPct != null || it.balanceTotal != null) }
    .thenBy { it.timestamp }
    .thenBy { it.id }

internal data class HeatDay(
    val date: LocalDate,
    val sample: SnapshotEntity?,
    val snapshotCount: Int,
) {
    val peak: String? get() = sample?.fiveHourPct?.let(Fmt::pct)
}

/** 每列从本地周一开始，最后一列只生成截至今天的日期。 */
internal fun buildHeatWeeks(
    snapshots: List<SnapshotEntity>,
    weeks: Int,
    today: LocalDate,
    zone: ZoneId,
): List<List<HeatDay>> {
    val byDay = snapshots.groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
    val firstMonday = today.minusWeeks((weeks - 1).toLong()).with(DayOfWeek.MONDAY)
    return List(weeks) { w ->
        val monday = firstMonday.plusWeeks(w.toLong())
        List(if (w == weeks - 1) today.dayOfWeek.value else 7) { d ->
            val date = monday.plusDays(d.toLong())
            val records = byDay[date].orEmpty()
            HeatDay(date, records.maxWithOrNull(SampleOrder), records.size)
        }
    }
}

/** 只有实际采到的 5 小时指标参与分档。 */
internal fun heatLevel(maxPct: Float?): Int? = when {
    maxPct == null -> null
    maxPct <= 0f -> 0
    maxPct < 25f -> 1
    maxPct < 50f -> 2
    maxPct < 75f -> 3
    else -> 4
}

private fun currentDay(): Pair<LocalDate, ZoneId> {
    val zone = ZoneId.systemDefault()
    return LocalDate.now(zone) to zone
}

@Composable
private fun rememberCalendarDay(): Pair<LocalDate, ZoneId> {
    val context = LocalContext.current
    var day by remember { mutableStateOf(currentDay()) }
    LifecycleResumeEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                day = currentDay()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        day = currentDay()
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
    return day
}

@Composable
fun UsageHeatmap(snapshots: List<SnapshotEntity>, modifier: Modifier = Modifier) {
    val (today, zone) = rememberCalendarDay()
    val weeks = remember(snapshots, today, zone) { buildHeatWeeks(snapshots, HeatWeeks, today, zone) }
    val isBalance = remember(snapshots) { snapshots.any { it.balanceTotal != null } }
    var selectedDate by remember(today, zone, snapshots.firstOrNull()?.accountId) { mutableStateOf(today) }
    val scroll = rememberScrollState()
    LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }

    val labelStyle = MaterialTheme.typography.labelSmall
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current
    val cell = with(density) { labelStyle.lineHeight.toDp().coerceAtLeast(21.dp) }
    val stride = with(density) { (cell.roundToPx() + CellGap.roundToPx()).toDp() }
    val spacing = Arrangement.spacedBy(CellGap)
    // 将触摸范围限制在这一格及其间隙内，避免未来日期的空白命中相邻格。
    val config = LocalViewConfiguration.current
    val gridConfig = remember(config, stride) {
        object : ViewConfiguration by config {
            override val minimumTouchTargetSize = DpSize(stride, stride)
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = spacing) {
            Column(Modifier.clearAndSetSemantics {}, verticalArrangement = spacing) {
                listOf("一", "", "三", "", "五", "", "").forEach { label ->
                    Box(Modifier.size(cell), contentAlignment = Alignment.Center) {
                        if (label.isNotEmpty()) Text(label, style = labelStyle, color = labelColor)
                    }
                }
            }
            Column(Modifier.weight(1f).horizontalScroll(scroll), verticalArrangement = spacing) {
                // 月份按实际文字宽度排版，月初落在最后一列时也能滚到完整标题。
                Box(Modifier.clearAndSetSemantics {}) {
                    weeks.forEachIndexed { index, week ->
                        val first = week.firstOrNull { it.date.dayOfMonth == 1 }
                        if (first != null) {
                            Text(
                                "${first.date.monthValue}月",
                                modifier = Modifier.padding(start = stride * index),
                                style = labelStyle,
                                color = labelColor,
                                softWrap = false,
                            )
                        }
                    }
                }
                CompositionLocalProvider(LocalViewConfiguration provides gridConfig) {
                    Row(Modifier.selectableGroup(), horizontalArrangement = spacing) {
                        weeks.forEach { week ->
                            Column(verticalArrangement = spacing) {
                                week.forEach { day ->
                                    HeatCell(
                                        day = day,
                                        zone = zone,
                                        cell = cell,
                                        isToday = day.date == today,
                                        isSelected = day.date == selectedDate,
                                        onClick = { selectedDate = day.date },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val selected = weeks.firstNotNullOf { week -> week.firstOrNull { it.date == selectedDate } }
        Text(dayLabel(selected, zone), style = MaterialTheme.typography.bodySmall, color = labelColor)
        Text(
            stringResource(if (isBalance) R.string.calendar_balance_key else R.string.calendar_plan_key),
            style = labelStyle,
            color = labelColor,
        )
        if (!isBalance) {
            Row(horizontalArrangement = spacing, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.heatmap_legend_less), style = labelStyle, color = labelColor)
                for (level in 1..4) {
                    Box(Modifier.size(10.dp).background(heatColor(level), CellShape))
                }
                Text(stringResource(R.string.heatmap_legend_more), style = labelStyle, color = labelColor)
            }
        }
    }
}

@Composable
private fun dayLabel(day: HeatDay, zone: ZoneId): String {
    val date = day.date.format(DateFmt)
    val sample = day.sample ?: return stringResource(R.string.heatmap_day_empty, date)
    val time = TimeFmt.format(Instant.ofEpochMilli(sample.timestamp).atZone(zone))
    val peak = day.peak
    return when {
        peak != null -> stringResource(R.string.calendar_peak, date, time, peak)
        sample.weeklyPct != null -> stringResource(R.string.calendar_weekly, date, time, Fmt.pct(sample.weeklyPct))
        sample.balanceTotal != null -> stringResource(
            R.string.calendar_balance, date, day.snapshotCount, time, Fmt.money(sample.balanceCurrency, sample.balanceTotal),
        )
        else -> stringResource(R.string.heatmap_day_snapshots_fmt, date, day.snapshotCount)
    }
}

@Composable
private fun heatColor(level: Int?): Color = if (level == null || level == 0) {
    MaterialTheme.colorScheme.surfaceContainerHigh
} else {
    MaterialTheme.colorScheme.primary.copy(alpha = level / 4f)
}

@Composable
private fun HeatCell(
    day: HeatDay,
    zone: ZoneId,
    cell: Dp,
    isToday: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val description = dayLabel(day, zone)
    val level = heatLevel(day.sample?.fiveHourPct)
    val colors = MaterialTheme.colorScheme
    val border = when {
        isSelected -> Modifier.border(2.dp, colors.onSurface, CellShape)
        isToday -> Modifier.border(1.dp, colors.primary, CellShape)
        else -> Modifier
    }
    Box(
        Modifier
            .size(cell)
            .clip(CellShape)
            .background(heatColor(level))
            .then(border)
            .semantics { contentDescription = description }
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (level == 0) {
            Box(Modifier.size(cell / 2).border(1.5.dp, colors.primary, CircleShape))
        } else if (level == null && (day.sample?.weeklyPct != null || day.sample?.balanceTotal != null)) {
            Box(Modifier.size(cell / 2).background(colors.tertiary, CircleShape))
        }
    }
}
