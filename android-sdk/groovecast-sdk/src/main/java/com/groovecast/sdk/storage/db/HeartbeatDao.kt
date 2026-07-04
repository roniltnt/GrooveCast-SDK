package com.groovecast.sdk.storage.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.groovecast.sdk.storage.db.entities.HeartbeatEntity

// All methods are suspend functions — Room dispatches them on its own
// background executor, never blocking the SDK's coroutine scope.
@Dao
internal interface HeartbeatDao {

    // OnConflictStrategy.REPLACE: if the same id is inserted twice
    // (shouldn't happen with autoGenerate = true), the newer row wins.
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHeartbeat(entity: HeartbeatEntity): Long

    // limit is always passed explicitly at call sites to avoid ambiguity
    // in Room's annotation processing when a default value is present.
    @Query("SELECT * FROM heartbeat_queue ORDER BY created_at_ms ASC LIMIT :limit")
    suspend fun getPendingHeartbeats(limit: Int): List<HeartbeatEntity>

    @Query("DELETE FROM heartbeat_queue WHERE id = :id")
    suspend fun deleteById(id: Long)

    // Once MAX_RETRY_COUNT is reached, deleteExpired() removes the row
    // on the next sync run rather than here, so the counter is visible in logs.
    @Query("UPDATE heartbeat_queue SET retry_count = retry_count + 1 WHERE id = :id")
    suspend fun incrementRetryCount(id: Long)

    // Called at the start of each OfflineSyncWorker run as a queue hygiene step.
    @Query("DELETE FROM heartbeat_queue WHERE retry_count >= :maxRetries")
    suspend fun deleteExpired(maxRetries: Int)

    @Query("SELECT COUNT(*) FROM heartbeat_queue")
    suspend fun getPendingCount(): Int

    // Called when a session is cancelled so stale events from that session
    // are not retried by OfflineSyncWorker.
    @Query("DELETE FROM heartbeat_queue WHERE session_id = :sessionId")
    suspend fun deleteBySessionId(sessionId: String)
}
