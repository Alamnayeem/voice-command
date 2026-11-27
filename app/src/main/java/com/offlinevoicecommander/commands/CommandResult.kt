package com.offlinevoicecommander.commands

data class CommandResult(
    val success: Boolean,
    val matchedAction: String,
    val responseText: String
)
