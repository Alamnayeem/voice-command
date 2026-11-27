package com.offlinevoicecommander.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.offlinevoicecommander.R
import com.offlinevoicecommander.database.AutomationExecutionEntity
import com.offlinevoicecommander.databinding.ItemAutomationExecutionBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AutomationExecutionAdapter :
    ListAdapter<AutomationExecutionEntity, AutomationExecutionAdapter.ViewHolder>(DIFF) {

    private val timeFormat = SimpleDateFormat("MMM dd, HH:mm:ss", Locale.US)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAutomationExecutionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemAutomationExecutionBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AutomationExecutionEntity) {
            val ctx = binding.root.context
            binding.tvExecRuleName.text = "${item.ruleName} (\"${item.triggerPhrase}\")"
            binding.tvExecStatus.text = item.resultStatus
            binding.tvExecStatus.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (item.resultStatus == "SUCCESS") R.color.accent_emerald else R.color.accent_red
                )
            )
            binding.tvExecMessage.text = item.resultMessage
            binding.tvExecTime.text = timeFormat.format(Date(item.executedAt))
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<AutomationExecutionEntity>() {
            override fun areItemsTheSame(a: AutomationExecutionEntity, b: AutomationExecutionEntity) =
                a.id == b.id

            override fun areContentsTheSame(a: AutomationExecutionEntity, b: AutomationExecutionEntity) =
                a == b
        }
    }
}
