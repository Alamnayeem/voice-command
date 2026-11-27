package com.offlinevoicecommander.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AutomationExecutionDao {

    @Query("SELECT * FROM automation_executions ORDER BY executedAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<AutomationExecutionEntity>>

    @Insert
    suspend fun insert(entry: AutomationExecutionEntity)

    @Query("DELETE FROM automation_executions")
    suspend fun clearAll()
}
