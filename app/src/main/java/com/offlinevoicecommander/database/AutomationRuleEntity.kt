package com.offlinevoicecommander.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "automation_rules")
data class AutomationRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val triggerPhrase: String,
    val actionType: String,
    val actionPayload: String = "",
    val isEnabled: Boolean = true,
    val executionCount: Int = 0,
    val lastRunAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)
