package com.offlinevoicecommander.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "command_history")
data class CommandHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val spokenText: String,
    val language: String,
    val listeningMode: String,
    val matchedAction: String,
    val success: Boolean,
    val responseText: String,
    val timestamp: Long = System.currentTimeMillis()
)
