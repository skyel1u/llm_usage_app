package com.skye.llmusage.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.skye.llmusage.R
import com.skye.llmusage.data.Tier
import com.skye.llmusage.ui.theme.tierColor
import com.skye.llmusage.ui.theme.tierTextColor
import com.skye.llmusage.util.Fmt
import kotlin.math.hypot

@Composable
private fun percentageColor(pct: Float): Color {
    val primary = MaterialTheme.colorScheme.primary
    val background = MaterialTheme.colorScheme.surfaceContainerLowest
    return remember(pct, primary, background) { tierTextColor(pct, primary, background) }
}

/** 5 小时窗口环形进度,中心百分比 + 下方重置倒计时 */
@Composable
fun FiveHourRing(tier: Tier, nowMs: Long, modifier: Modifier = Modifier, ringSize: Dp = 108.dp) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val targetColor = tierColor(tier.pct)
    val resetMs = tier.resetMs
    // 按最宽读数预留环内空间，避免大字体碰到圆弧，也避免动画中圆环忽大忽小。
    val style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val diameter = remember(measurer, style, density, ringSize) {
        val size = measurer.measure("100%", style).size
        val diagonal = hypot(size.width.toFloat(), size.height.toFloat())
        maxOf(ringSize, with(density) { diagonal.toDp() } + 28.dp)
    }
    // 只动画百分比一个值:扫过角度与中心文字由同一动画派生,避免文字先跳、环后到
    val animatedPct by animateFloatAsState(
        targetValue = tier.pct.coerceIn(0f, 100f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 90f),
        label = "fiveHourPct",
    )
    val sweep = animatedPct / 100f * 360f
    val color = animateColorAsStateM3(targetColor)

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(diameter)) {
            Canvas(Modifier.matchParentSize()) {
                val stroke = 10.dp.toPx()
                val inset = stroke / 2
                drawArc(
                    color = trackColor,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            Text(
                text = Fmt.pct(animatedPct),
                style = style,
                color = percentageColor(tier.pct),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.five_hour_label), style = MaterialTheme.typography.titleSmall)
            resetMs?.let {
                Text(
                    Fmt.remaining(nowMs, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 周限制线性进度:Expressive 波浪进度条,波幅随进度推进 */
@Composable
fun WeeklyBar(tier: Tier, nowMs: Long, modifier: Modifier = Modifier) {
    val animatedPct by animateFloatAsState(
        targetValue = tier.pct.coerceIn(0f, 100f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 90f),
        label = "weeklyPct",
    )
    val color = animateColorAsStateM3(tierColor(tier.pct))
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.weekly_label), style = MaterialTheme.typography.titleSmall)
            Text(
                Fmt.pct(animatedPct),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = percentageColor(tier.pct),
            )
            tier.resetMs?.let {
                Text(
                    Fmt.remaining(nowMs, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LinearWavyProgressIndicator(
            progress = { animatedPct / 100f },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** animateColorAsState 的薄封装,避免每个调用点重复 import 样板 */
@Composable
private fun animateColorAsStateM3(target: Color): Color =
    androidx.compose.animation.animateColorAsState(
        targetValue = target,
        animationSpec = spring(stiffness = 400f),
        label = "tierColor",
    ).value
