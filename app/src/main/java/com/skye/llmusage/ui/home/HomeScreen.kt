package com.skye.llmusage.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.skye.llmusage.R
import com.skye.llmusage.data.AccountType
import com.skye.llmusage.data.AccountUi
import com.skye.llmusage.data.Balance
import com.skye.llmusage.ui.FiveHourRing
import com.skye.llmusage.ui.RefreshIcon
import com.skye.llmusage.ui.WeeklyBar
import com.skye.llmusage.ui.pressScale
import com.skye.llmusage.util.Fmt
import kotlinx.coroutines.delay

/** 主页:账户卡片列表 + 下拉刷新,Expressive 单一路径实现 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onRefresh: () -> Unit,
    onOpenAccount: (Long) -> Unit,
    onAddAccount: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val compact = configuration.screenHeightDp < 480 || configuration.screenWidthDp < 360 ||
        LocalDensity.current.fontScale >= 1.5f
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title)) },
                actions = {
                    if (compact && state.accounts.isNotEmpty()) {
                        IconButton(onClick = onAddAccount) {
                            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add_account))
                        }
                    }
                    IconButton(onClick = onRefresh, enabled = !state.loading && !state.refreshing) {
                        RefreshIcon(spinning = state.refreshing)
                    }
                },
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !compact && state.accounts.isNotEmpty(),
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                ExtendedFloatingActionButton(
                    onClick = onAddAccount,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.add_account)) },
                )
            }
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // 滚动状态提到 Crossfade 外:空态 ↔ 列表切换后仍保留滚动位置
            val listState = rememberLazyListState()
            Crossfade(
                targetState = state.accounts.isEmpty(),
                animationSpec = tween(300),
                label = "homeContent",
            ) { empty ->
                if (empty) {
                    EmptyState(onAddAccount)
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 4.dp, bottom = if (compact) 16.dp else 96.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (state.failedCount > 0) {
                            item {
                                RefreshFailedNotice(
                                    count = state.failedCount,
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                        items(state.accounts, key = { it.id }) { account ->
                            AccountCard(
                                account = account,
                                onClick = { onOpenAccount(account.id) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 空状态:Expressive Cookie 多边形托底 + 主色按钮 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyState(onAdd: () -> Unit) {
    // MaterialShapes 多边形经 toShape() 直接作为 Compose Shape 使用
    val cookieShape = MaterialShapes.Cookie9Sided.toShape()
    val containerColor = MaterialTheme.colorScheme.primaryContainer
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(112.dp)
                .background(containerColor, cookieShape),
        ) {
            Icon(
                Icons.Rounded.Bolt,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.empty_subtitle),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
        Button(onClick = onAdd) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_account))
        }
    }
}

@Composable
private fun RefreshFailedNotice(count: Int, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Icon(
                Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.refresh_failed_fmt, count),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

/** 每张可见卡片共用一个时钟，恢复前台立即校时，到达重置点时无需等下一次轮询。 */
@Composable
private fun rememberAccountTime(account: AccountUi): Long {
    val owner = LocalLifecycleOwner.current
    val fiveHour = account.fiveHour?.resetMs
    val weekly = account.weekly?.resetMs
    val sampled = account.lastRefreshMs
    var nowMs by remember(account.id, sampled) { mutableLongStateOf(System.currentTimeMillis()) }
    if (sampled != null || fiveHour != null || weekly != null) {
        LaunchedEffect(owner, sampled, fiveHour, weekly) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val now = System.currentTimeMillis()
                    nowMs = now
                    var waitMs = 60_000L
                    if (sampled != null && now >= sampled) {
                        val elapsed = now - sampled
                        waitMs = if (elapsed < 45_000) 45_000 - elapsed else 60_000 - elapsed % 60_000
                    }
                    if (fiveHour != null && fiveHour > now) waitMs = minOf(waitMs, fiveHour - now, 30_000L)
                    if (weekly != null && weekly > now) waitMs = minOf(waitMs, weekly - now, 30_000L)
                    delay(waitMs)
                }
            }
        }
    }
    return nowMs
}

@Composable
fun AccountCard(account: AccountUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val nowMs = rememberAccountTime(account)
    // 同一 interactionSource 驱动涟漪与 Expressive 弹簧缩放
    val interactionSource = remember { MutableInteractionSource() }
    // 刷新后错误提示/数据块的增删会引起高度变化,用尺寸动画避免生硬跳变
    val body: @Composable () -> Unit = {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(20.dp)
                .animateContentSize(spring(dampingRatio = 0.9f, stiffness = 300f)),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 头部:名称和类型徽章放不下时，徽章另起一行。
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (account.type == AccountType.CODING_PLAN) Icons.Rounded.Bolt else Icons.Rounded.Savings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        account.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        account.type.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = account.lastError != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Text(
                    account.lastError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            when (account.type) {
                AccountType.CODING_PLAN -> {
                    // 始终显示提供商(Kimi/MiniMax 无套餐等级),有等级时追加
                    val providerCaption = account.level
                        ?.let { "${account.provider.displayName} $it" }
                        ?: account.provider.displayName
                    Text(
                        providerCaption,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val fiveHour = account.fiveHour
                    val weekly = account.weekly
                    if (fiveHour != null) FiveHourRing(fiveHour, nowMs)
                    if (weekly != null) WeeklyBar(weekly, nowMs)
                    if (fiveHour == null && weekly == null && account.lastError == null) {
                        Text(
                            "暂无用量数据",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AccountType.PAYG -> {
                    val balance = account.balance
                    if (balance != null) {
                        BalanceTotal(balance)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "${stringResource(R.string.granted_label)} ${Fmt.money(balance.currency, balance.granted)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "${stringResource(R.string.topped_up_label)} ${Fmt.money(balance.currency, balance.toppedUp)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (account.lastError == null) {
                        Text(
                            "暂无余额数据",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            account.lastRefreshMs?.let {
                Text(
                    stringResource(R.string.updated_fmt, Fmt.relativeTime(nowMs, it)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } ?: Text(
                stringResource(if (account.lastError == null) R.string.never_refreshed else R.string.no_successful_refresh),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Card(
        onClick = onClick,
        modifier = modifier.pressScale(interactionSource),
        interactionSource = interactionSource,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) { body() }
}

@Composable
private fun BalanceTotal(balance: Balance) {
    val amount = remember(balance.currency, balance.total) { Fmt.money(balance.currency, balance.total) }
    val measurer = rememberTextMeasurer()
    val typography = MaterialTheme.typography
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        // 优先让金额保持完整，最小保留正文大小，极长金额仍可换行。
        val style = remember(amount, width, measurer, typography) {
            val headline = typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
            val title = typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            when {
                measurer.measure(amount, headline, softWrap = false).size.width <= width -> headline
                measurer.measure(amount, title, softWrap = false).size.width <= width -> title
                else -> typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(amount, style = style, color = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(if (balance.available) R.string.available else R.string.unavailable),
                style = MaterialTheme.typography.labelLarge,
                color = if (balance.available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
    }
}
