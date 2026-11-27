package com.offlinevoicecommander.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.offlinevoicecommander.R
import com.offlinevoicecommander.database.CommandHistoryEntity
import com.offlinevoicecommander.databinding.ItemHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter :
    ListAdapter<CommandHistoryEntity, HistoryAdapter.ViewHolder>(DIFF) {

    private val timeFormat = SimpleDateFormat("MMM dd, HH:mm:ss", Locale.US)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemHistoryBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: CommandHistoryEntity) {
            val ctx = binding.root.context
            binding.tvHistorySpoken.text = "\"${item.spokenText}\""
            binding.tvHistoryStatus.text = if (item.success) "OK" else "MISS"
            binding.tvHistoryStatus.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (item.success) R.color.accent_emerald else R.color.accent_amber
                )
            )
            binding.tvHistoryAction.text = item.matchedAction
            binding.tvHistoryResponse.text = item.responseText
            binding.tvHistoryMeta.text =
                "${item.listeningMode} • ${item.language} • ${timeFormat.format(Date(item.timestamp))}"
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<CommandHistoryEntity>() {
            override fun areItemsTheSame(a: CommandHistoryEntity, b: CommandHistoryEntity) = a.id == b.id
            override fun areContentsTheSame(a: CommandHistoryEntity, b: CommandHistoryEntity) = a == b
        }
    }
}
