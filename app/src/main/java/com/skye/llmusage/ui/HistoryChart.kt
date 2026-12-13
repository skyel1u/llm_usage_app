package com.skye.llmusage.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skye.llmusage.R
import com.skye.llmusage.util.Fmt
import kotlin.math.roundToInt

/** 轴上限:向上取整到 1/2/5/10 × 10^k,保证中位刻度落在可读数值上 */
internal fun niceCeil(v: Float): Float {
    if (v <= 0f) return 1f
    val exp = kotlin.math.floor(kotlin.math.log10(v.toDouble())).toInt()
    val base = Math.pow(10.0, exp.toDouble()).toFloat()
    val f = v / base
    val step = when {
        f <= 1f -> 1f
        f <= 2f -> 2f
        f <= 5f -> 5f
        else -> 10f
    }
    return (step * base).coerceAtLeast(base)
}

/** 按时间升序二分查找。先减去首点时间，避免毫秒时间戳转为 Float 时丢失精度。 */
internal fun nearestHistoryPoint(points: List<Pair<Long, Float>>, fraction: Double): Int {
    val start = points.first().first
    val span = points.last().first - start
    if (fraction <= 0.0) return 0
    if (fraction >= 1.0) return points.lastIndex
    if (span == 0L) return (fraction * points.lastIndex).roundToInt()

    val target = fraction * span
    var left = 0
    var right = points.lastIndex
    while (right - left > 1) {
        val mid = (left + right) / 2
        if (points[mid].first - start < target) left = mid else right = mid
    }
    val leftDistance = target - (points[left].first - start)
    val rightDistance = (points[right].first - start) - target
    return if (leftDistance <= rightDistance) left else right
}

/** points 按时间升序排列。百分比与余额共用同一个采样点读数和时间轴。 */
@Composable
fun HistoryChart(
    points: List<Pair<Long, Float>>,
    modifier: Modifier = Modifier,
    height: Dp = 160.dp,
    yMax: Float = 100f,
    formatY: (Float) -> String = { "${it.roundToInt()}%" },
    tooltip: (Long, Float) -> String = { t, v -> "${Fmt.pct(v)} · ${Fmt.formatAbsolute(t)}" },
) {
    val primary = MaterialTheme.colorScheme.primary
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    if (points.size < 2) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            points.singleOrNull()?.let { (time, value) ->
                Text(tooltip(time, value), style = MaterialTheme.typography.titleMedium, color = primary)
            }
            Text(
                stringResource(if (points.isEmpty()) R.string.history_empty else R.string.history_chart_single),
                style = MaterialTheme.typography.bodyMedium,
                color = labelColor,
            )
        }
        return
    }

    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.sp, color = labelColor)
    val start = points.first().first
    val end = points.last().first
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val density = LocalDensity.current
        with(density) {
            val gap = 4.dp.toPx()
            val right = width - 6.dp.toPx()
            // 大额刻度最多占一半宽度，换行时同步增加网格间距。
            val yTicks = List(3) { i ->
                textMeasurer.measure(
                    formatY(yMax * (1f - i / 2f)), labelStyle,
                    constraints = Constraints(maxWidth = width / 2),
                )
            }
            val left = yTicks.maxOf { it.size.width } + 8.dp.toPx()
            val tickHeight = yTicks.maxOf { it.size.height }
            val top = maxOf(10.dp.toPx(), tickHeight / 2f)
            val timeLimits = Constraints(maxWidth = ((right - gap) / 2).toInt().coerceAtLeast(0))
            val firstTime = textMeasurer.measure(Fmt.axisTime(start), labelStyle, constraints = timeLimits)
            val lastTime = textMeasurer.measure(Fmt.axisTime(end), labelStyle, constraints = timeLimits)
            val lastTimeX = right - lastTime.size.width
            val firstTimeX = minOf(left, lastTimeX - gap - firstTime.size.width)
            val timeHeight = maxOf(firstTime.size.height, lastTime.size.height)
            val bottomPad = tickHeight / 2f + gap + timeHeight
            val bottom = maxOf(height.toPx() - bottomPad, top + 2 * (tickHeight + gap))
            val plot = Rect(left, top, right, bottom)
            if (plot.width <= 0f) return@with

            // 同一毫秒内的全部采样按序等距排列，保证每条都能选中。
            val positions = remember(points, plot, yMax) {
                List(points.size) { i ->
                    val (t, v) = points[i]
                    val fraction = if (start == end) {
                        i.toDouble() / points.lastIndex
                    } else {
                        (t - start).toDouble() / (end - start)
                    }
                    Offset(
                        plot.left + plot.width * fraction.toFloat(),
                        plot.bottom - plot.height * (v / yMax).coerceIn(0f, 1f),
                    )
                }
            }
            val chartHeight = (bottom + bottomPad).toDp()
            val dash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 8f)) }

            // 拖动只更新选中层，不重绘整条曲线和刻度。
            Canvas(Modifier.fillMaxWidth().height(chartHeight).graphicsLayer()) {
                yTicks.forEachIndexed { i, label ->
                    val y = top + plot.height * i / 2f
                    val x = left - 8.dp.toPx() - label.size.width
                    drawLine(gridColor, Offset(left, y), Offset(right, y), pathEffect = dash)
                    drawText(label, topLeft = Offset(x, y - label.size.height / 2f))
                }
                val timeY = size.height - timeHeight
                drawText(firstTime, topLeft = Offset(firstTimeX, timeY))
                drawText(lastTime, topLeft = Offset(lastTimeX, timeY))

                val line = Path().apply {
                    moveTo(positions.first().x, positions.first().y)
                    for (i in 1..positions.lastIndex) lineTo(positions[i].x, positions[i].y)
                }
                drawPath(line, primary, style = Stroke(width = 2.5.dp.toPx()))
                drawPoints(positions, PointMode.Points, primary, 6.dp.toPx(), cap = StrokeCap.Round)
            }
            HistorySelection(points, positions, plot, chartHeight, dash, tooltip)
        }
    }
}

@Composable
private fun HistorySelection(
    points: List<Pair<Long, Float>>,
    positions: List<Offset>,
    plot: Rect,
    height: Dp,
    dash: PathEffect,
    tooltip: (Long, Float) -> String,
) {
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val current = selected ?: points.lastIndex
    val readout = tooltip(points[current].first, points[current].second)
    val summary = stringResource(R.string.history_chart_summary, points.size)
    val reading = stringResource(R.string.history_chart_reading, current + 1, readout)
    val previous = stringResource(R.string.history_chart_previous)
    val next = stringResource(R.string.history_chart_next)
    val chartModifier = Modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = summary
        stateDescription = reading
        customActions = buildList {
            if (current > 0) add(CustomAccessibilityAction(previous) {
                selected = current - 1
                true
            })
            if (current < points.lastIndex) add(CustomAccessibilityAction(next) {
                selected = current + 1
                true
            })
        }
    }
    fun select(x: Float) {
        selected = nearestHistoryPoint(points, (x - plot.left).toDouble() / plot.width)
    }

    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val tipStyle = TextStyle(fontSize = 11.sp, color = onPrimary)
    val tip = selected?.let { rememberTextMeasurer().measure(readout, tipStyle) }
    val tipFits = with(LocalDensity.current) {
        tip != null && tip.size.width + 12.dp.toPx() <= plot.width &&
            tip.size.height + 16.dp.toPx() <= plot.height / 2f
    }
    Column(chartModifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(points, plot) {
                    detectTapGestures { select(it.x) }
                }
                .pointerInput(points, plot) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        select(change.position.x)
                    }
                },
        ) {
            if (tip == null) return@Canvas
            val point = positions[current]
            drawLine(
                primary.copy(alpha = 0.4f),
                Offset(point.x, plot.top),
                Offset(point.x, plot.bottom),
                pathEffect = dash,
            )
            drawCircle(primary, 5.dp.toPx(), point)
            drawCircle(onPrimary, 2.dp.toPx(), point)
            if (tipFits) {
                val w = tip.size.width + 12.dp.toPx()
                val h = tip.size.height + 8.dp.toPx()
                val x = plot.left + (point.x - plot.left - w / 2f).coerceIn(0f, plot.width - w)
                val y = if (point.y < plot.center.y) point.y + 8.dp.toPx() else point.y - 8.dp.toPx() - h
                drawRoundRect(primary, Offset(x, y), Size(w, h), CornerRadius(6.dp.toPx()))
                drawText(tip, topLeft = Offset(x + 6.dp.toPx(), y + 4.dp.toPx()))
            }
        }
        // 气泡放不下时在图下完整换行，避免裁切或遮挡轴标签。
        if (tip != null && !tipFits) {
            Text(
                readout,
                modifier = Modifier.padding(top = 6.dp)
                    .background(primary, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                style = tipStyle,
            )
        }
    }
}

@Composable
fun ChartLegend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(
            Modifier
                .size(10.dp)
                .background(color, CircleShape),
        )
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
