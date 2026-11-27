package com.offlinevoicecommander.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.offlinevoicecommander.commands.CommandActionType
import com.offlinevoicecommander.database.CustomCommandEntity
import com.offlinevoicecommander.databinding.ItemCustomCommandBinding

class CustomCommandAdapter(
    private val onToggle: (CustomCommandEntity, Boolean) -> Unit,
    private val onEdit: (CustomCommandEntity) -> Unit,
    private val onDelete: (CustomCommandEntity) -> Unit
) : ListAdapter<CustomCommandEntity, CustomCommandAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemCustomCommandBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemCustomCommandBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: CustomCommandEntity) {
            binding.tvCmdTitle.text = item.title
            val phrases = buildString {
                if (item.englishPhrase.isNotBlank()) append("EN: \"${item.englishPhrase}\"")
                if (item.banglaPhrase.isNotBlank()) {
                    if (isNotEmpty()) append("  |  ")
                    append("BN: \"${item.banglaPhrase}\"")
                }
            }
            binding.tvCmdPhrases.text = phrases.ifEmpty { "No trigger phrases set" }

            val actionLabel = CommandActionType.fromName(item.actionType).label
            val payloadSuffix = if (item.actionPayload.isNotBlank()) " (${item.actionPayload})" else ""
            binding.tvCmdAction.text = "Action: $actionLabel$payloadSuffix"

            binding.switchCmdEnabled.setOnCheckedChangeListener(null)
            binding.switchCmdEnabled.isChecked = item.isEnabled
            binding.switchCmdEnabled.setOnCheckedChangeListener { _, isChecked ->
                onToggle(item, isChecked)
            }

            binding.btnEditCmd.setOnClickListener { onEdit(item) }
            binding.btnDeleteCmd.setOnClickListener { onDelete(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<CustomCommandEntity>() {
            override fun areItemsTheSame(a: CustomCommandEntity, b: CustomCommandEntity) = a.id == b.id
            override fun areContentsTheSame(a: CustomCommandEntity, b: CustomCommandEntity) = a == b
        }
    }
}
