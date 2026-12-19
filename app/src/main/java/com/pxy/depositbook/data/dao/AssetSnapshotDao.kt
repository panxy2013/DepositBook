package com.pxy.depositbook.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.pxy.depositbook.data.entity.AssetSnapshot
import kotlinx.coroutines.flow.Flow

@Dao
interface AssetSnapshotDao {

    /** day 有唯一索引，REPLACE 会覆盖当天旧记录（当天取最新值） */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: AssetSnapshot)

    @Query("SELECT * FROM asset_snapshot ORDER BY day ASC")
    fun observeAll(): Flow<List<AssetSnapshot>>

    @Query("SELECT * FROM asset_snapshot ORDER BY day DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AssetSnapshot>>

    @Query("SELECT MAX(day) FROM asset_snapshot")
    suspend fun latestDay(): String?

    @Query("SELECT * FROM asset_snapshot ORDER BY day ASC")
    suspend fun getAllOnce(): List<AssetSnapshot>

    /** 指定账户某天已有快照 */
    @Query("SELECT * FROM asset_snapshot WHERE profileId = :profileId AND day = :day LIMIT 1")
    suspend fun getByDay(profileId: Long, day: String): AssetSnapshot?

    /** 指定账户某月（yyyy-MM）最后一天的快照 */
    @Query("SELECT * FROM asset_snapshot WHERE profileId = :profileId AND day LIKE :ym || '%' ORDER BY day DESC LIMIT 1")
    suspend fun getLatestInMonth(profileId: Long, ym: String): AssetSnapshot?

    @Query("DELETE FROM asset_snapshot")
    suspend fun clearAll()

    @Query("DELETE FROM asset_snapshot WHERE profileId = :profileId")
    suspend fun deleteByProfile(profileId: Long)
}
