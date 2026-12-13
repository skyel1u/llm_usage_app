package com.skye.llmusage

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.skye.llmusage.data.Provider
import com.skye.llmusage.data.UsageRepository
import com.skye.llmusage.data.db.AccountEntity
import com.skye.llmusage.data.db.AppDatabase
import com.skye.llmusage.data.db.SnapshotEntity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UsageRepositoryTest {
    private lateinit var db: AppDatabase
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val calls = AtomicInteger()
    private val valid = """{"data":{"limits":[{"type":"CREDIT_LIMIT","unit":3,"percentage":42.5}]}}"""

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java,
        ).build()
    }

    @After
    fun close() {
        runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin() }
        db.close()
    }

    // 截断在 OkHttp 应用拦截器，仍经过实际请求构造、解析、Room 和 Flow。
    private fun repository(reply: (Int) -> String = { valid }): UsageRepository {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(reply(calls.incrementAndGet()).toResponseBody()).build()
        }.build()
        return UsageRepository(db, scope, client)
    }

    private fun account(name: String, created: Long = 1L) = AccountEntity(
        name = name, type = Provider.GLM_CN.type.name, provider = Provider.GLM_CN.name,
        apiKey = "fixture-$name", createdAt = created,
    )

    @Test
    fun editsKeepTheRowAndItsOwnLatestReading() = runBlocking {
        val repo = repository { if (it == 2) valid.replace("42.5", "88") else valid }
        val first = repo.upsertAccount(account("first"))
        val second = repo.upsertAccount(account("second", 2))
        repo.refresh(second) // 快照 1 对应账户 2
        repo.refresh(first)
        db.accountDao().markError(first, "上次失败")
        val original = repo.getAccount(first)!!
        val saved = repo.upsertAccount(account("renamed", 99).copy(id = first))
        assertEquals(first, saved)
        val edited = repo.getAccount(saved)!!
        assertEquals(original.createdAt, edited.createdAt)
        assertEquals(original.lastRefreshMs, edited.lastRefreshMs)
        assertEquals("上次失败", edited.lastError)
        assertEquals(88f, repo.observeAccount(first).first()!!.fiveHour!!.pct, 0f)
        assertEquals(42.5f, repo.observeAccount(second).first()!!.fiveHour!!.pct, 0f)
        repo.refresh(saved)
        val accounts = repo.observeAccounts().first()
        assertEquals(listOf("renamed", "second"), accounts.map { it.name })
        assertEquals(accounts.first(), repo.observeAccount(first).first())
        assertNull(accounts.first().lastError)
        assertEquals(2, repo.observeHistory(first).first().size)
        assertEquals(1, repo.observeHistory(second).first().size)
        assertEquals(3, calls.get())
    }

    @Test
    fun changingProvidersCannotRelabelOldHistoryOrReviveDeletedRows() = runBlocking {
        val repo = repository { if (it == 1) valid else "{}" }
        val id = repo.upsertAccount(account("original"))
        repo.refresh(id)
        val changed = account("other").copy(provider = Provider.KIMI_CODING.name)
        val wrongEdit = runCatching { repo.upsertAccount(changed.copy(id = id)) }.exceptionOrNull()
        assertTrue(wrongEdit is IllegalStateException)
        val other = repo.upsertAccount(changed)
        repo.refresh(other)
        assertTrue(repo.observeHistory(other).first().isEmpty())
        val failed = repo.observeAccount(other).first()!!
        assertNotNull(failed.lastError)
        assertNull(failed.lastRefreshMs)
        assertNull(failed.fiveHour)
        assertEquals(42.5f, repo.observeAccount(id).first()!!.fiveHour!!.pct, 0f)
        repo.deleteAccount(id)
        assertTrue(repo.observeHistory(id).first().isEmpty())
        val staleEdit = runCatching { repo.upsertAccount(account("original").copy(id = id)) }.exceptionOrNull()
        assertTrue(staleEdit is IllegalStateException)
        assertNull(repo.getAccount(id))
        assertEquals(other, repo.observeAccounts().first().single().id)
    }

    @Test
    fun refreshSkipsFreshDataButHonorsResetAndHistoryClearing() = runBlocking {
        val repo = repository()
        val id = repo.upsertAccount(account("reset"))
        val now = System.currentTimeMillis()
        db.snapshotDao().insert(SnapshotEntity(
            accountId = id, timestamp = now - 20_000, weeklyPct = 90f, weeklyResetMs = now - 1_000,
        ))
        db.accountDao().markRefreshed(id, now - 20_000)
        repo.refreshAll(force = false).join()
        assertEquals(1, calls.get())
        repo.refreshAll(force = false).join()
        repo.refresh(id, force = false)
        assertEquals(1, calls.get())
        db.accountDao().markError(id, "旧错误")
        repo.clearHistory()
        val original = repo.getAccount(id)!!
        assertEquals("fixture-reset", original.apiKey)
        assertNull(original.lastRefreshMs)
        assertNull(original.lastError)
        assertNull(repo.observeAccount(id).first()!!.lastRefreshMs)
        assertTrue(repo.observeHistory(id).first().isEmpty())
        repo.refreshAll(force = false).join()
        assertEquals(2, calls.get())
        assertEquals(42.5f, repo.observeHistory(id).first().single().fiveHourPct!!, 0f)
    }

    @Test
    fun unusableResponsesLeaveTheLastSuccessfulSnapshotIntact() = runBlocking {
        val repo = repository { when (it) {
            1 -> valid
            2 -> """{"data":{}}"""
            3 -> """{"data":{"limits":[]}}"""
            else -> valid.replace("\"unit\":3", "\"unit\":6")
        } }
        val id = repo.upsertAccount(account("partial"))
        repo.refresh(id)
        val before = repo.observeHistory(id).first().single()
        repeat(2) {
            repo.refresh(id)
            val ui = repo.observeAccount(id).first()!!
            assertNotNull(ui.lastError)
            assertEquals(before.timestamp, ui.lastRefreshMs)
            assertEquals(42.5f, ui.fiveHour!!.pct, 0f)
            assertEquals(listOf(before), repo.observeHistory(id).first())
        }
        repo.refresh(id)
        val recovered = repo.observeAccount(id).first()!!
        assertNull(recovered.lastError)
        assertNull(recovered.fiveHour)
        assertEquals(42.5f, recovered.weekly!!.pct, 0f)
    }

    @Test
    fun overlappingRefreshesJoinAndClearingInvalidatesThePendingResponse() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val repo = repository {
            entered.complete(Unit)
            release.await(5, TimeUnit.SECONDS)
            valid
        }
        val id = repo.upsertAccount(account("joined"))
        val automatic = repo.refreshAll(force = false)
        try {
            withTimeout(5_000) { entered.await() }
            val manual = launch(start = CoroutineStart.UNDISPATCHED) { repo.refresh(id) }
            assertFalse(manual.isCompleted)
            assertEquals(setOf(id), repo.refreshingIds.value)
            repo.clearHistory()
            release.countDown()
            manual.join()
            automatic.join()
            assertEquals(1, calls.get())
            assertTrue(repo.refreshingIds.value.isEmpty())
            assertNull(repo.getAccount(id)!!.lastRefreshMs)
            assertTrue(repo.observeHistory(id).first().isEmpty())
        } finally {
            release.countDown()
        }
    }

    @Test
    fun oldFailureCannotOverwriteTheNewConfiguration() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val repo = repository { number ->
            if (number == 1) {
                entered.complete(Unit)
                release.await(5, TimeUnit.SECONDS)
                "{}"
            } else valid
        }
        val id = repo.upsertAccount(account("old"))
        val first = launch(start = CoroutineStart.UNDISPATCHED) { repo.refresh(id) }
        try {
            withTimeout(5_000) { entered.await() }
            repo.upsertAccount(account("new").copy(id = id))
            repo.refresh(id)
            release.countDown()
            first.join()
            assertEquals(2, calls.get())
            val current = repo.observeAccount(id).first()!!
            assertEquals("new", current.name)
            assertNull(current.lastError)
            assertEquals(42.5f, current.fiveHour!!.pct, 0f)
            assertEquals(1, repo.observeHistory(id).first().size)
        } finally {
            release.countDown()
        }
    }
}
