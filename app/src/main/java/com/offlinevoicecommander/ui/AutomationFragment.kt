package com.offlinevoicecommander.ui

import android.app.AlertDialog
import android.os.Bundle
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
import com.offlinevoicecommander.automation.AutomationEngine
import com.offlinevoicecommander.commands.ActionExecutor
import com.offlinevoicecommander.commands.CommandActionType
import com.offlinevoicecommander.database.AutomationRuleEntity
import com.offlinevoicecommander.databinding.DialogAutomationRuleBinding
import com.offlinevoicecommander.databinding.FragmentAutomationBinding
import com.offlinevoicecommander.device.DeviceInfoProvider
import com.offlinevoicecommander.device.DeviceMediaController
import com.offlinevoicecommander.device.FlashlightController
import com.offlinevoicecommander.device.InstalledAppManager
import com.offlinevoicecommander.device.SettingsShortcutNavigator
import com.offlinevoicecommander.ui.adapters.AutomationExecutionAdapter
import com.offlinevoicecommander.ui.adapters.AutomationRuleAdapter
import com.offlinevoicecommander.voice.SpeechLanguage
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AutomationFragment : Fragment() {

    private var _binding: FragmentAutomationBinding? = null
    private val binding get() = _binding!!

    private lateinit var app: OfflineVoiceCommanderApp
    private lateinit var flashlightController: FlashlightController
    private lateinit var automationEngine: AutomationEngine
    private lateinit var ruleAdapter: AutomationRuleAdapter
    private val executionAdapter = AutomationExecutionAdapter()
    private var showingRulesTab = true

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAutomationBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        app = requireActivity().application as OfflineVoiceCommanderApp
        flashlightController = FlashlightController(ctx)

        val actionExecutor = ActionExecutor(
            appManager = InstalledAppManager(ctx),
            flashlightController = flashlightController,
            deviceInfoProvider = DeviceInfoProvider(ctx),
            settingsNavigator = SettingsShortcutNavigator(ctx),
            mediaController = DeviceMediaController(ctx)
        )
        automationEngine = AutomationEngine(
            ruleDao = app.database.automationRuleDao(),
            executionDao = app.database.automationExecutionDao(),
            actionExecutor = actionExecutor
        )

        ruleAdapter = AutomationRuleAdapter(
            onToggle = { rule, enabled ->
                viewLifecycleOwner.lifecycleScope.launch {
                    app.database.automationRuleDao().setEnabled(rule.id, enabled)
                }
            },
            onRunNow = { rule ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val isBn = app.preferences.selectedLanguage == SpeechLanguage.BANGLA
                    val res = automationEngine.executeRule(rule, isBn)
                    Toast.makeText(ctx, res.responseText, Toast.LENGTH_SHORT).show()
                }
            },
            onEdit = { rule -> showRuleDialog(rule) },
            onDelete = { rule ->
                viewLifecycleOwner.lifecycleScope.launch {
                    app.database.automationRuleDao().delete(rule)
                }
            }
        )

        binding.recyclerAutomation.layoutManager = LinearLayoutManager(ctx)
        binding.recyclerAutomation.adapter = ruleAdapter

        binding.btnTabRules.setOnClickListener {
            showingRulesTab = true
            binding.btnAddAutomationRule.visibility = View.VISIBLE
            binding.btnClearExecutions.visibility = View.GONE
            binding.recyclerAutomation.adapter = ruleAdapter
        }

        binding.btnTabExecutions.setOnClickListener {
            showingRulesTab = false
            binding.btnAddAutomationRule.visibility = View.GONE
            binding.btnClearExecutions.visibility = View.VISIBLE
            binding.recyclerAutomation.adapter = executionAdapter
        }

        binding.btnAddAutomationRule.setOnClickListener {
            showRuleDialog(null)
        }

        binding.btnClearExecutions.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                app.database.automationExecutionDao().clearAll()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.database.automationRuleDao().observeAll().collectLatest { rules ->
                        ruleAdapter.submitList(rules)
                    }
                }
                launch {
                    app.database.automationExecutionDao().observeRecent().collectLatest { logs ->
                        executionAdapter.submitList(logs)
                    }
                }
            }
        }
    }

    private fun showRuleDialog(existing: AutomationRuleEntity?) {
        val dialogBinding = DialogAutomationRuleBinding.inflate(layoutInflater)
        val actions = CommandActionType.entries
        dialogBinding.spinnerRuleAction.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            actions.map { it.label }
        )

        if (existing != null) {
            dialogBinding.etRuleName.setText(existing.name)
            dialogBinding.etRuleTrigger.setText(existing.triggerPhrase)
            dialogBinding.etRulePayload.setText(existing.actionPayload)
            val idx = actions.indexOfFirst { it.name == existing.actionType }.coerceAtLeast(0)
            dialogBinding.spinnerRuleAction.setSelection(idx)
        }

        AlertDialog.Builder(requireContext())
            .setTitle(if (existing == null) "New Automation Rule" else "Edit Automation Rule")
            .setView(dialogBinding.root)
            .setPositiveButton("Save") { _, _ ->
                val name = dialogBinding.etRuleName.text.toString().trim()
                val trigger = dialogBinding.etRuleTrigger.text.toString().trim()
                val payload = dialogBinding.etRulePayload.text.toString().trim()
                val selectedAction = actions[dialogBinding.spinnerRuleAction.selectedItemPosition]

                if (name.isEmpty() || trigger.isEmpty()) {
                    Toast.makeText(
                        requireContext(),
                        "Please enter both a rule name and trigger phrase.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setPositiveButton
                }

                viewLifecycleOwner.lifecycleScope.launch {
                    val entity = AutomationRuleEntity(
                        id = existing?.id ?: 0,
                        name = name,
                        triggerPhrase = trigger,
                        actionType = selectedAction.name,
                        actionPayload = payload,
                        isEnabled = existing?.isEnabled ?: true,
                        executionCount = existing?.executionCount ?: 0,
                        lastRunAt = existing?.lastRunAt,
                        createdAt = existing?.createdAt ?: System.currentTimeMillis()
                    )
                    if (existing == null) {
                        app.database.automationRuleDao().insert(entity)
                    } else {
                        app.database.automationRuleDao().update(entity)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroyView() {
        flashlightController.release()
        _binding = null
        super.onDestroyView()
    }
}
