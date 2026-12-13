package com.skye.llmusage.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY createdAt")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    fun observe(id: Long): Flow<AccountEntity?>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun get(id: Long): AccountEntity?

    @Insert
    suspend fun insert(account: AccountEntity): Long

    // 只改可编辑字段。更换提供商要另建账户，避免旧快照改变归属。
    @Query("UPDATE accounts SET name = :name, apiKey = :apiKey WHERE id = :id AND provider = :provider")
    suspend fun edit(id: Long, provider: String, name: String, apiKey: String): Int

    @Query("UPDATE accounts SET lastRefreshMs = NULL, lastError = NULL")
    suspend fun resetRefreshState()

    @Query("UPDATE accounts SET lastRefreshMs = :ts, lastError = NULL WHERE id = :id")
    suspend fun markRefreshed(id: Long, ts: Long)

    @Query("UPDATE accounts SET lastError = :error WHERE id = :id")
    suspend fun markError(id: Long, error: String)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: Long)

    /** 同提供商 + 同 Key 的既有账户(排除自身),用于保存前查重 */
    @Query("SELECT * FROM accounts WHERE provider = :provider AND apiKey = :apiKey AND id != :excludeId LIMIT 1")
    suspend fun findByKey(provider: String, apiKey: String, excludeId: Long): AccountEntity?
}

@Dao
interface SnapshotDao {
    /** 每个账户最新一条快照 */
    @Query("SELECT * FROM snapshots WHERE id IN (SELECT MAX(id) FROM snapshots GROUP BY accountId)")
    fun observeLatest(): Flow<List<SnapshotEntity>>

    @Query("SELECT * FROM snapshots WHERE accountId = :accountId ORDER BY timestamp")
    fun observeFor(accountId: Long): Flow<List<SnapshotEntity>>

    @Query("SELECT * FROM snapshots WHERE accountId = :accountId ORDER BY id DESC LIMIT 1")
    fun observeLatestFor(accountId: Long): Flow<SnapshotEntity?>

    @Query("DELETE FROM snapshots")
    suspend fun clearAll()

    /** 每账户只保留最近 [limit] 条快照(按 id 降序保留) */
    @Query(
        "DELETE FROM snapshots WHERE id IN (" +
            "SELECT id FROM snapshots WHERE accountId = :accountId " +
            "ORDER BY id DESC LIMIT -1 OFFSET :limit" +
            ")",
    )
    suspend fun trim(accountId: Long, limit: Int)

    @Insert
    suspend fun insert(snapshot: SnapshotEntity)
}
