package com.offlinevoicecommander.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.offlinevoicecommander.R
import com.offlinevoicecommander.databinding.ItemInstalledAppBinding
import com.offlinevoicecommander.device.InstalledAppInfo

class InstalledAppAdapter(
    private val onLaunch: (InstalledAppInfo) -> Unit
) : ListAdapter<InstalledAppInfo, InstalledAppAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemInstalledAppBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemInstalledAppBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: InstalledAppInfo) {
            binding.tvAppName.text = item.appName
            binding.tvAppPackage.text = item.packageName
            if (item.icon != null) {
                binding.ivAppIcon.setImageDrawable(item.icon)
            } else {
                binding.ivAppIcon.setImageResource(R.drawable.ic_apps)
            }
            binding.btnLaunchApp.setOnClickListener { onLaunch(item) }
            binding.root.setOnClickListener { onLaunch(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<InstalledAppInfo>() {
            override fun areItemsTheSame(a: InstalledAppInfo, b: InstalledAppInfo) =
                a.packageName == b.packageName

            override fun areContentsTheSame(a: InstalledAppInfo, b: InstalledAppInfo) =
                a.appName == b.appName && a.packageName == b.packageName
        }
    }
}
