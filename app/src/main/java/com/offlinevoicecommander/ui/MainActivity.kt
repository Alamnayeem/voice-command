package com.offlinevoicecommander.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.offlinevoicecommander.OfflineVoiceCommanderApp
import com.offlinevoicecommander.R
import com.offlinevoicecommander.databinding.ActivityMainBinding
import com.offlinevoicecommander.permissions.PermissionHelper
import com.offlinevoicecommander.services.FloatingCommandService
import com.offlinevoicecommander.voice.ServiceStateBus
import com.offlinevoicecommander.voice.VoskModelManager

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: OfflineVoiceCommanderApp

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // Fragments re-check PermissionHelper in onResume
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as OfflineVoiceCommanderApp
        refreshInitialState()

        if (savedInstanceState == null) {
            openFragment(HomeFragment())
        }

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            val fragment: Fragment = when (item.itemId) {
                R.id.nav_home -> HomeFragment()
                R.id.nav_commands -> CommandsFragment()
                R.id.nav_automation -> AutomationFragment()
                R.id.nav_history -> HistoryFragment()
                R.id.nav_settings -> SettingsFragment()
                else -> HomeFragment()
            }
            openFragment(fragment)
            true
        }

        if (app.preferences.isFloatingButtonEnabled && PermissionHelper.hasOverlayPermission(this)) {
            startService(Intent(this, FloatingCommandService::class.java))
        }
    }

    private fun refreshInitialState() {
        val modelManager = VoskModelManager(this, app.preferences)
        ServiceStateBus.update {
            it.copy(
                listeningMode = app.preferences.listeningMode,
                language = app.preferences.selectedLanguage,
                wakePhrase = app.preferences.wakePhrase,
                englishModelReady = modelManager.isEnglishModelReady(),
                banglaModelStatus = modelManager.getBanglaModelStatus()
            )
        }
    }

    fun requestMicAndOptionalPermissions() {
        val toRequest = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            toRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(toRequest.toTypedArray())
    }

    fun toggleFloatingService(enable: Boolean) {
        if (enable) {
            if (!PermissionHelper.hasOverlayPermission(this)) {
                startActivity(PermissionHelper.createOverlaySettingsIntent(this))
                return
            }
            app.preferences.isFloatingButtonEnabled = true
            startService(Intent(this, FloatingCommandService::class.java))
        } else {
            app.preferences.isFloatingButtonEnabled = false
            stopService(Intent(this, FloatingCommandService::class.java))
        }
    }

    private fun openFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.navHostContainer, fragment)
            .commit()
    }
}
