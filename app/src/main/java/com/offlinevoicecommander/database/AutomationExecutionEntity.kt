package com.offlinevoicecommander.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "automation_executions")
data class AutomationExecutionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val ruleId: Long,
    val ruleName: String,
    val triggerPhrase: String,
    val resultStatus: String,
    val resultMessage: String,
    val executedAt: Long = System.currentTimeMillis()
)
