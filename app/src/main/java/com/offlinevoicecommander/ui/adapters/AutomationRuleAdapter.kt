package com.offlinevoicecommander.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.offlinevoicecommander.commands.CommandActionType
import com.offlinevoicecommander.database.AutomationRuleEntity
import com.offlinevoicecommander.databinding.ItemAutomationRuleBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AutomationRuleAdapter(
    private val onToggle: (AutomationRuleEntity, Boolean) -> Unit,
    private val onRunNow: (AutomationRuleEntity) -> Unit,
    private val onEdit: (AutomationRuleEntity) -> Unit,
    private val onDelete: (AutomationRuleEntity) -> Unit
) : ListAdapter<AutomationRuleEntity, AutomationRuleAdapter.ViewHolder>(DIFF) {

    private val timeFormat = SimpleDateFormat("MMM dd, HH:mm", Locale.US)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAutomationRuleBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemAutomationRuleBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AutomationRuleEntity) {
            binding.tvRuleName.text = item.name
            binding.tvRuleTrigger.text = "Trigger: \"${item.triggerPhrase}\""
            val actionLabel = CommandActionType.fromName(item.actionType).label
            val lastRun = item.lastRunAt?.let { timeFormat.format(Date(it)) } ?: "Never"
            binding.tvRuleMeta.text = "Action: $actionLabel • Runs: ${item.executionCount} • Last: $lastRun"

            binding.switchRuleEnabled.setOnCheckedChangeListener(null)
            binding.switchRuleEnabled.isChecked = item.isEnabled
            binding.switchRuleEnabled.setOnCheckedChangeListener { _, isChecked ->
                onToggle(item, isChecked)
            }

            binding.btnRunRule.setOnClickListener { onRunNow(item) }
            binding.btnEditRule.setOnClickListener { onEdit(item) }
            binding.btnDeleteRule.setOnClickListener { onDelete(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<AutomationRuleEntity>() {
            override fun areItemsTheSame(a: AutomationRuleEntity, b: AutomationRuleEntity) = a.id == b.id
            override fun areContentsTheSame(a: AutomationRuleEntity, b: AutomationRuleEntity) = a == b
        }
    }
}
