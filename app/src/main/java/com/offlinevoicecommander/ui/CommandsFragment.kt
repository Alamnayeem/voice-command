package com.offlinevoicecommander.ui

import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.offlinevoicecommander.OfflineVoiceCommanderApp
import com.offlinevoicecommander.commands.CommandActionType
import com.offlinevoicecommander.database.CustomCommandEntity
import com.offlinevoicecommander.databinding.DialogCustomCommandBinding
import com.offlinevoicecommander.databinding.FragmentCommandsBinding
import com.offlinevoicecommander.device.InstalledAppInfo
import com.offlinevoicecommander.device.InstalledAppManager
import com.offlinevoicecommander.ui.adapters.CustomCommandAdapter
import com.offlinevoicecommander.ui.adapters.InstalledAppAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CommandsFragment : Fragment() {

    private var _binding: FragmentCommandsBinding? = null
    private val binding get() = _binding!!

    private lateinit var app: OfflineVoiceCommanderApp
    private lateinit var appManager: InstalledAppManager
    private lateinit var customAdapter: CustomCommandAdapter
    private lateinit var installedAppAdapter: InstalledAppAdapter
    private var allInstalledApps: List<InstalledAppInfo> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCommandsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        app = requireActivity().application as OfflineVoiceCommanderApp
        appManager = InstalledAppManager(ctx)

        customAdapter = CustomCommandAdapter(
            onToggle = { cmd, enabled ->
                viewLifecycleOwner.lifecycleScope.launch {
                    app.database.customCommandDao().setEnabled(cmd.id, enabled)
                }
            },
            onEdit = { cmd -> showCommandDialog(cmd) },
            onDelete = { cmd ->
                viewLifecycleOwner.lifecycleScope.launch {
                    app.database.customCommandDao().delete(cmd)
                }
            }
        )

        installedAppAdapter = InstalledAppAdapter { appInfo ->
            val ok = appManager.launchApp(appInfo.packageName)
            if (!ok) {
                Toast.makeText(ctx, "Unable to launch ${appInfo.appName}", Toast.LENGTH_SHORT).show()
            }
        }

        binding.recyclerCustomCommands.apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = customAdapter
        }

        binding.recyclerInstalledApps.apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = installedAppAdapter
        }

        binding.btnTabCustomCommands.setOnClickListener {
            binding.sectionCustomCommands.visibility = View.VISIBLE
            binding.sectionInstalledApps.visibility = View.GONE
        }

        binding.btnTabInstalledApps.setOnClickListener {
            binding.sectionCustomCommands.visibility = View.GONE
            binding.sectionInstalledApps.visibility = View.VISIBLE
            if (allInstalledApps.isEmpty()) {
                loadInstalledApps()
            }
        }

        binding.btnAddCustomCommand.setOnClickListener {
            showCommandDialog(null)
        }

        binding.etAppSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                filterApps(s?.toString().orEmpty())
            }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.database.customCommandDao().observeAll().collectLatest { list ->
                    customAdapter.submitList(list)
                }
            }
        }
    }

    private fun loadInstalledApps() {
        viewLifecycleOwner.lifecycleScope.launch {
            val apps = withContext(Dispatchers.IO) {
                appManager.getLaunchableApps(includeIcons = true)
            }
            allInstalledApps = apps
            filterApps(binding.etAppSearch.text?.toString().orEmpty())
        }
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allInstalledApps
        } else {
            allInstalledApps.filter {
                it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
        installedAppAdapter.submitList(filtered)
    }

    private fun showCommandDialog(existing: CustomCommandEntity?) {
        val dialogBinding = DialogCustomCommandBinding.inflate(layoutInflater)
        val actions = CommandActionType.entries
        val spinnerAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            actions.map { it.label }
        )
        dialogBinding.spinnerCmdAction.adapter = spinnerAdapter

        if (existing != null) {
            dialogBinding.etCmdTitle.setText(existing.title)
            dialogBinding.etCmdEnglish.setText(existing.englishPhrase)
            dialogBinding.etCmdBangla.setText(existing.banglaPhrase)
            dialogBinding.etCmdPayload.setText(existing.actionPayload)
            val idx = actions.indexOfFirst { it.name == existing.actionType }.coerceAtLeast(0)
            dialogBinding.spinnerCmdAction.setSelection(idx)
        }

        AlertDialog.Builder(requireContext())
            .setTitle(if (existing == null) "Add Custom Command" else "Edit Custom Command")
            .setView(dialogBinding.root)
            .setPositiveButton("Save") { _, _ ->
                val title = dialogBinding.etCmdTitle.text.toString().trim()
                val en = dialogBinding.etCmdEnglish.text.toString().trim()
                val bn = dialogBinding.etCmdBangla.text.toString().trim()
                val payload = dialogBinding.etCmdPayload.text.toString().trim()
                val selectedAction = actions[dialogBinding.spinnerCmdAction.selectedItemPosition]

                if (title.isEmpty() || (en.isEmpty() && bn.isEmpty())) {
                    Toast.makeText(
                        requireContext(),
                        "Please enter a title and at least one English or Bangla phrase.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setPositiveButton
                }

                viewLifecycleOwner.lifecycleScope.launch {
                    val entity = CustomCommandEntity(
                        id = existing?.id ?: 0,
                        title = title,
                        englishPhrase = en,
                        banglaPhrase = bn,
                        actionType = selectedAction.name,
                        actionPayload = payload,
                        isEnabled = existing?.isEnabled ?: true,
                        createdAt = existing?.createdAt ?: System.currentTimeMillis()
                    )
                    if (existing == null) {
                        app.database.customCommandDao().insert(entity)
                    } else {
                        app.database.customCommandDao().update(entity)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
