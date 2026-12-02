package cz.dcervenka.choretracker.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import cz.dcervenka.choretracker.core.database.entity.PendingSyncOperationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingSyncOperationDao {
    @Query("SELECT * FROM pending_sync_operations ORDER BY createdAt")
    suspend fun getAll(): List<PendingSyncOperationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingSyncOperationEntity)

    @Query("DELETE FROM pending_sync_operations WHERE id = :operationId")
    suspend fun delete(operationId: String)

    @Query("DELETE FROM pending_sync_operations WHERE entityId = :entityId")
    suspend fun deleteByEntityId(entityId: String)

    @Query("SELECT COUNT(*) FROM pending_sync_operations")
    suspend fun pendingCount(): Int

    @Query("SELECT COUNT(*) FROM pending_sync_operations")
    fun observePendingCount(): Flow<Int>

    // Only creating a household queues a household upsert, and it stays queued until the whole upload has landed.
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM pending_sync_operations
            WHERE entityType = 'household' AND operationType = 'upsert' AND entityId = :householdId
        )
        """,
    )
    fun observeIsFirstUploadPending(householdId: String): Flow<Boolean>
}
