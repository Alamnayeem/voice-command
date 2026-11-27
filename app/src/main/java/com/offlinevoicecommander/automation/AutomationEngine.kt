package com.offlinevoicecommander.automation

import com.offlinevoicecommander.commands.ActionExecutor
import com.offlinevoicecommander.commands.CommandActionType
import com.offlinevoicecommander.commands.CommandResult
import com.offlinevoicecommander.database.AutomationExecutionDao
import com.offlinevoicecommander.database.AutomationExecutionEntity
import com.offlinevoicecommander.database.AutomationRuleDao
import com.offlinevoicecommander.database.AutomationRuleEntity
import com.offlinevoicecommander.utils.TextNormalizer

class AutomationEngine(
    private val ruleDao: AutomationRuleDao,
    private val executionDao: AutomationExecutionDao,
    private val actionExecutor: ActionExecutor
) {
    suspend fun tryMatchAndExecute(spokenText: String, bangla: Boolean): CommandResult? {
        val normInput = TextNormalizer.normalize(spokenText)
        if (normInput.isEmpty()) return null

        val rules = ruleDao.getEnabledRules()
        for (rule in rules) {
            val trigger = TextNormalizer.normalize(rule.triggerPhrase)
            if (trigger.isNotEmpty() && (normInput == trigger || normInput.contains(trigger))) {
                return executeRule(rule, bangla)
            }
        }
        return null
    }

    suspend fun executeRule(rule: AutomationRuleEntity, bangla: Boolean): CommandResult {
        val actionType = CommandActionType.fromName(rule.actionType)
        val result = actionExecutor.execute(actionType, rule.actionPayload, bangla)
        val now = System.currentTimeMillis()

        ruleDao.recordExecution(rule.id, now)
        executionDao.insert(
            AutomationExecutionEntity(
                ruleId = rule.id,
                ruleName = rule.name,
                triggerPhrase = rule.triggerPhrase,
                resultStatus = if (result.success) "SUCCESS" else "FAILED",
                resultMessage = result.responseText,
                executedAt = now
            )
        )
        return result.copy(matchedAction = "Automation: ${rule.name}")
    }
}
