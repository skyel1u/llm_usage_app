package com.skye.llmusage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.skye.llmusage.data.AccountUi
import com.skye.llmusage.data.Provider
import com.skye.llmusage.data.ThemeMode
import com.skye.llmusage.data.db.SnapshotEntity
import com.skye.llmusage.ui.HistoryChart
import com.skye.llmusage.ui.UsageHeatmap
import com.skye.llmusage.ui.detail.DetailScreen
import com.skye.llmusage.ui.detail.DetailUiState
import com.skye.llmusage.ui.home.HomeScreen
import com.skye.llmusage.ui.home.HomeUiState
import com.skye.llmusage.ui.settings.SettingsScreen
import com.skye.llmusage.ui.theme.LlmUsageTheme
import com.skye.llmusage.util.Fmt
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class UsageUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Composable
    private fun CompactScreen(height: Int, content: @Composable () -> Unit) {
        val density = Density(LocalDensity.current.density, fontScale = 2f)
        CompositionLocalProvider(LocalDensity provides density) {
            LlmUsageTheme(themeMode = ThemeMode.LIGHT, dynamicColor = false) {
                Box(Modifier.size(320.dp, height.dp)) { content() }
            }
        }
    }

    @Test
    fun loadingDoesNotInviteAddingAnAccountAndTheEmptyActionCanScrollIntoView() {
        val state = mutableStateOf(HomeUiState(loading = true))
        var adds = 0
        compose.setContent {
            CompactScreen(260) {
                HomeScreen(state.value, onRefresh = {}, onOpenAccount = {}, onAddAccount = { adds++ })
            }
        }
        compose.onNodeWithText(context.getString(R.string.empty_title)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.add_account)).assertDoesNotExist()
        compose.runOnIdle { state.value = HomeUiState() }
        compose.onNodeWithText(context.getString(R.string.add_account))
            .performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, adds) }
    }

    @Test
    fun themeLabelSelectsTheEntireRow() {
        val mode = mutableStateOf(ThemeMode.LIGHT)
        compose.setContent {
            LlmUsageTheme(mode.value, dynamicColor = false) {
                SettingsScreen(mode.value, false, { mode.value = it }, {}, {})
            }
        }
        compose.onNodeWithText(ThemeMode.DARK.label).performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(ThemeMode.DARK, mode.value) }
    }

    @Test
    fun failedRefreshKeepsItsTargetAndDeletionRequiresConfirmation() {
        val provider = Provider.GLM_CN
        val account = AccountUi(
            id = 17L, name = "共享名称", type = provider.type, provider = provider,
            lastRefreshMs = 1_780_000_000_000L, lastError = "连接超时",
            level = null, fiveHour = null, weekly = null, balance = null,
        )
        val history = listOf(SnapshotEntity(accountId = account.id, timestamp = account.lastRefreshMs!!, fiveHourPct = 30f))
        val state = mutableStateOf<DetailUiState?>(null)
        val deletions = mutableListOf<Long>()
        val retries = mutableListOf<Long>()
        compose.setContent {
            LlmUsageTheme {
                DetailScreen(state.value, onBack = {}, onEdit = {}, onDelete = { deletions.add(it) }, onRefresh = { retries.add(it) })
            }
        }
        val delete = compose.onNodeWithContentDescription(context.getString(R.string.delete_account))
        delete.assertDoesNotExist()
        compose.runOnIdle { state.value = DetailUiState(account, history, refreshing = false) }
        compose.onNodeWithText("连接超时", substring = true).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.history_retry)).performClick()
        compose.runOnIdle { assertEquals(listOf(account.id), retries) }
        delete.performClick()
        compose.onNodeWithText(context.getString(R.string.detail_delete_fmt, account.name, history.size)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.cancel)).performClick()
        compose.runOnIdle { assertTrue(deletions.isEmpty()) }
        delete.performClick()
        compose.onNodeWithText(context.getString(R.string.delete)).performClick()
        compose.runOnIdle { assertEquals(listOf(account.id), deletions) }
    }

    @Test
    fun aSingleReadingReplacesTheEmptyMessageWithItsValueAndTime() {
        val timestamp = 1_780_000_000_000L
        val points = mutableStateOf(emptyList<Pair<Long, Float>>())
        compose.setContent { CompactScreen(350) { HistoryChart(points.value) } }
        val empty = context.getString(R.string.history_empty)
        compose.onNodeWithText(empty).assertIsDisplayed()
        compose.runOnIdle { points.value = listOf(timestamp to 42.5f) }
        compose.onNodeWithText(empty).assertDoesNotExist()
        compose.onNodeWithText("43% · ${Fmt.formatAbsolute(timestamp)}").assertIsDisplayed()
    }

    @Test
    fun selectingAndDraggingShortIntervalsAlsoUpdatesAccessibilityReadings() {
        val start = 1_780_000_000_000L
        val end = start + 30_000L
        val points = listOf(start to 20f, end to 80f)
        compose.setContent { CompactScreen(420) { HistoryChart(points) } }
        val chart = compose.onNodeWithContentDescription(context.getString(R.string.history_chart_summary, 2))
        fun assertReading(index: Int) {
            val (time, pct) = points[index]
            val text = context.getString(R.string.history_chart_reading, index + 1, "${Fmt.pct(pct)} · ${Fmt.formatAbsolute(time)}")
            chart.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text))
        }
        fun invokeAction(label: String) {
            val actions = chart.fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnIdle { assertTrue(actions.single { it.label == label }.action()) }
        }
        chart.performTouchInput { click(centerLeft) }
        assertReading(0)
        chart.performTouchInput { click(centerRight) }
        assertReading(1)
        invokeAction(context.getString(R.string.history_chart_previous))
        assertReading(0)
        invokeAction(context.getString(R.string.history_chart_next))
        assertReading(1)
        chart.performTouchInput { swipe(centerRight, centerLeft) }
        assertReading(0)
    }

    @Test
    fun calendarReportsSelectedDatePeakAndDoesNotExposeFutureDates() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val yesterday = today.minusDays(1)
        val stamp = yesterday.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val days = listOf(SnapshotEntity(accountId = 1, timestamp = stamp, fiveHourPct = 42.5f))
        val format = DateTimeFormatter.ofPattern("yyyy年M月d日")
        compose.setContent { CompactScreen(500) { UsageHeatmap(days) } }
        compose.onNodeWithContentDescription(today.format(format), substring = true).assertIsSelected()
        val yesterdayLabel = "${yesterday.format(format)} 09:00 · 5 小时峰值 43%"
        compose.onNodeWithContentDescription(yesterdayLabel).performClick().assertIsSelected()
        compose.onNodeWithText(yesterdayLabel).assertIsDisplayed()
        compose.onNodeWithContentDescription(today.plusDays(1).format(format), substring = true).assertDoesNotExist()
    }
}
