package com.skye.llmusage.data

import androidx.room.withTransaction
import com.skye.llmusage.data.api.DeepSeekApi
import com.skye.llmusage.data.api.GlmApi
import com.skye.llmusage.data.api.KimiCodingApi
import com.skye.llmusage.data.api.MiniMaxApi
import com.skye.llmusage.data.api.UsageException
import com.skye.llmusage.data.api.networkMessage
import com.skye.llmusage.data.db.AccountEntity
import com.skye.llmusage.data.db.AppDatabase
import com.skye.llmusage.data.db.SnapshotEntity
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

private const val SNAPSHOT_LIMIT = 2_000
private const val FRESH_MS = 3 * 60_000L

class UsageRepository(
    private val db: AppDatabase,
    private val scope: CoroutineScope,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
) {
    private val accountDao = db.accountDao()
    private val snapshotDao = db.snapshotDao()

    // 所有入口共用同一份请求表。锁只保护请求登记和本地写入，网络请求在锁外执行。
    private val mutations = Mutex()
    private val networkSlots = Semaphore(4)
    private val requests = mutableMapOf<Long, Job>()
    private val _refreshingIds = MutableStateFlow<Set<Long>>(emptySet())
    val refreshingIds = _refreshingIds.asStateFlow()

    fun observeAccounts(): Flow<List<AccountUi>> =
        combine(accountDao.observeAll(), snapshotDao.observeLatest()) { accounts, latest ->
            val byAccount = latest.associateBy { it.accountId }
            accounts.map { it.toUi(byAccount[it.id]) }
        }

    fun observeAccount(id: Long): Flow<AccountUi?> =
        combine(accountDao.observe(id), snapshotDao.observeLatestFor(id)) { account, latest ->
            account?.toUi(latest)
        }

    fun observeHistory(accountId: Long): Flow<List<SnapshotEntity>> = snapshotDao.observeFor(accountId)

    suspend fun upsertAccount(entity: AccountEntity): Long = mutations.withLock {
        if (entity.id == 0L) return@withLock accountDao.insert(entity)
        check(accountDao.edit(entity.id, entity.provider, entity.name, entity.apiKey) == 1) {
            "账户已变更，请重新打开后再编辑"
        }
        invalidate(entity.id)
        entity.id
    }

    suspend fun getAccount(id: Long): AccountEntity? = accountDao.get(id)

    suspend fun deleteAccount(id: Long) = mutations.withLock {
        accountDao.delete(id)
        invalidate(id)
    }

    suspend fun findDuplicateAccount(provider: String, apiKey: String, excludeId: Long): AccountEntity? =
        accountDao.findByKey(provider, apiKey, excludeId)

    suspend fun clearHistory() = mutations.withLock {
        db.withTransaction {
            snapshotDao.clearAll()
            accountDao.resetRefreshState()
        }
        requests.values.forEach { it.cancel() }
        requests.clear()
        _refreshingIds.value = emptySet()
    }

    private fun invalidate(id: Long) {
        requests.remove(id)?.cancel() ?: return
        _refreshingIds.value = requests.keys.toSet()
    }

    suspend fun refresh(accountId: Long, force: Boolean = true) {
        val request = mutations.withLock {
            requests[accountId]?.let { return@withLock it }
            val account = accountDao.get(accountId) ?: return@withLock null
            if (!force && account.isFresh(snapshotDao.observeLatestFor(accountId).first())) return@withLock null
            startRefresh(account)
        }
        request?.join()
    }

    fun refreshAll(force: Boolean): Job = scope.launch {
        val batch = mutations.withLock {
            val accounts = accountDao.observeAll().first()
            val latest = if (force) emptyMap() else snapshotDao.observeLatest().first().associateBy { it.accountId }
            accounts.mapNotNull { account ->
                requests[account.id] ?: if (!force && account.isFresh(latest[account.id])) null else startRefresh(account)
            }
        }
        batch.joinAll()
    }

    // 在 mutations 内登记。清空、删除或编辑后，旧请求即使已经拿到响应也不能回写。
    private fun startRefresh(account: AccountEntity): Job {
        val id = account.id
        val request = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            try {
                val snapshot = try {
                    networkSlots.withPermit { fetch(account) }
                } catch (e: UsageException) {
                    recordError(id, owner, e.message ?: "查询失败")
                    return@launch
                } catch (e: IOException) {
                    recordError(id, owner, networkMessage(e))
                    return@launch
                } catch (_: IllegalArgumentException) {
                    recordError(id, owner, "请求格式无效，请检查 API Key")
                    return@launch
                }
                mutations.withLock {
                    if (requests[id] !== owner) return@withLock
                    db.withTransaction {
                        snapshotDao.insert(snapshot)
                        snapshotDao.trim(id, SNAPSHOT_LIMIT)
                        accountDao.markRefreshed(id, snapshot.timestamp)
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    mutations.withLock {
                        if (requests[id] === owner) {
                            requests.remove(id)
                            _refreshingIds.value = requests.keys.toSet()
                        }
                    }
                }
            }
        }
        requests[id] = request
        _refreshingIds.value = requests.keys.toSet()
        request.start()
        return request
    }

    private suspend fun recordError(id: Long, owner: Job, message: String) = mutations.withLock {
        if (requests[id] === owner) accountDao.markError(id, message)
    }

    private suspend fun fetch(account: AccountEntity): SnapshotEntity {
        val provider = Provider.of(account.provider)
        val usage = when (provider) {
            Provider.DEEPSEEK -> {
                val balance = DeepSeekApi.fetch(client, account.apiKey)
                return SnapshotEntity(
                    accountId = account.id,
                    timestamp = System.currentTimeMillis(),
                    balanceTotal = balance.total,
                    balanceGranted = balance.granted,
                    balanceToppedUp = balance.toppedUp,
                    balanceCurrency = balance.currency,
                    available = balance.available,
                )
            }
            Provider.GLM_CN, Provider.GLM_INTL -> GlmApi.fetch(client, provider, account.apiKey)
            Provider.KIMI_CODING -> KimiCodingApi.fetch(client, account.apiKey)
            Provider.MINIMAX_CN, Provider.MINIMAX_INTL -> MiniMaxApi.fetch(client, provider, account.apiKey)
        }
        if (usage.fiveHour == null && usage.weekly == null) {
            throw UsageException("当前账户没有适用的套餐额度，请确认账户和站点")
        }
        return SnapshotEntity(
            accountId = account.id,
            timestamp = System.currentTimeMillis(),
            level = usage.level,
            fiveHourPct = usage.fiveHour?.pct,
            fiveHourResetMs = usage.fiveHour?.resetMs,
            weeklyPct = usage.weekly?.pct,
            weeklyResetMs = usage.weekly?.resetMs,
        )
    }
}

private fun SnapshotEntity.matches(type: AccountType): Boolean = when (type) {
    AccountType.CODING_PLAN -> fiveHourPct != null || weeklyPct != null
    AccountType.PAYG -> balanceTotal != null
}

private fun AccountEntity.isFresh(latest: SnapshotEntity?): Boolean {
    val last = lastRefreshMs ?: return false
    if (latest == null || !latest.matches(AccountType.of(type))) return false
    val now = System.currentTimeMillis()
    if (now - last !in 0L until FRESH_MS) return false
    fun crossed(reset: Long?) = reset != null && last < reset && reset <= now
    return !crossed(latest.fiveHourResetMs) && !crossed(latest.weeklyResetMs)
}

private fun AccountEntity.toUi(snapshot: SnapshotEntity?): AccountUi {
    val accountType = AccountType.of(type)
    val latest = snapshot?.takeIf { it.matches(accountType) }
    return AccountUi(
        id = id,
        name = name,
        type = accountType,
        provider = Provider.of(provider),
        lastRefreshMs = latest?.timestamp,
        lastError = lastError,
        level = latest?.level,
        fiveHour = latest?.fiveHourPct?.let { Tier(it, latest.fiveHourResetMs) },
        weekly = latest?.weeklyPct?.let { Tier(it, latest.weeklyResetMs) },
        balance = latest?.balanceTotal?.let {
            Balance(
                currency = latest.balanceCurrency,
                total = it,
                granted = latest.balanceGranted ?: 0.0,
                toppedUp = latest.balanceToppedUp ?: 0.0,
                available = latest.available ?: true,
            )
        },
    )
}
