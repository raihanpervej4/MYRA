package com.raihanx.myra.ui.settings

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.R
import com.raihanx.myra.automation.whatsapp.MyraNotificationListenerService
import com.raihanx.myra.data.model.GeminiConstants
import com.raihanx.myra.databinding.FragmentSettingsBinding
import com.raihanx.myra.devstudio.termux.TermuxConnectorActivity
import com.raihanx.myra.devstudio.ui.DeveloperStudioActivity
import com.raihanx.myra.devstudio.webforge.WebsiteForgeActivity
import com.raihanx.myra.ui.contacts.PersonalContactsActivity
import com.raihanx.myra.ui.home.MainActivity
import com.raihanx.myra.ui.memory.MemoryActivity
import com.raihanx.myra.ui.permission.PermissionActivity
import com.raihanx.myra.ui.voice.VoiceEnrollmentActivity

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val preferences by lazy { JarvisApp.instance.preferences }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)

        loadUserData()
        setupClickListeners()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    private fun loadUserData() {
        val userName = preferences.userName.ifBlank { "RaihanOfficial7" }
        binding.tvProfileName.text = userName
        binding.tvProfileSubtitle.text = "MYRA OPERATOR • PRIMARY USER"

        // Owner Voice Profile Status
        val hasVoiceProfile = preferences.hasOwnerVoiceProfile()
        if (hasVoiceProfile) {
            binding.tvOwnerVoiceBadge.text = "ACTIVE"
            binding.tvOwnerVoiceBadge.setTextColor(Color.parseColor("#065F46"))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_myra_badge_green)
            binding.tvOwnerVoiceSubtitle.text = "Voice Profile Active • Only you can speak"

            binding.tvProfileVoiceStatus.text = "Voice Enrolled"
            binding.tvProfileVoiceStatus.setTextColor(Color.parseColor("#065F46"))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_myra_badge_green)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_verified_badge)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#059669"))
        } else {
            binding.tvOwnerVoiceBadge.text = "Setup"
            binding.tvOwnerVoiceBadge.setTextColor(Color.parseColor("#E91E78"))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_myra_badge_pink)
            binding.tvOwnerVoiceSubtitle.text = "Not enrolled • Tap to record voice profile"

            binding.tvProfileVoiceStatus.text = "Enroll Voice"
            binding.tvProfileVoiceStatus.setTextColor(Color.parseColor("#1E152A"))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_myra_badge_pink)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_settings_owner_voice)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#E91E78"))
        }

        // Language
        binding.tvCurrentLanguage.text = preferences.language

        // Voice Settings (Built-in permanent personality, voice tone selection only)
        val currentVoice = preferences.voice
        binding.tvCurrentPersona.text = "MYRA Core • Voice: $currentVoice"
        binding.tvProfilePersonaChip.text = "MYRA Pro"

        // Silent Execution Mode
        binding.switchSilentMode.isChecked = preferences.isSilentExecutionMode

        // Automation Badges
        updateAutomationBadges()

        // Model
        val modelDisplay = preferences.aiModel.removePrefix("models/")
        binding.tvCurrentModel.text = "$modelDisplay • Live WebSocket"

        // Theme
        binding.tvCurrentTheme.text = when (preferences.appTheme) {
            "myra_pink" -> "MYRA Pink Glass"
            "dark" -> "Dark Theme"
            "red" -> "Red Theme"
            "sunset" -> "Sunset Theme"
            "custom" -> "Custom (${preferences.customThemeColor})"
            else -> "Light Theme"
        }

        val termuxStatus = JarvisApp.instance.termuxBridgeManager.status.value
        val termuxEnv = JarvisApp.instance.termuxBridgeManager.environment.value
        binding.tvTermuxStatusSubtitle.text = "${termuxStatus.label} • Java: ${termuxEnv.javaInfo}"

        // Real Connectivity Manager status (Bluetooth & Wi-Fi)
        val conn = JarvisApp.instance.smartConnectivityManager.refreshState()
        binding.tvBtStatusLine.text = "Bluetooth: " + when {
            !conn.bluetoothAvailable -> "Unavailable on device"
            !conn.bluetoothPermissionGranted -> "Permission required"
            conn.bluetoothEnabled -> "ON (${conn.pairedDevices.size} paired)"
            else -> "OFF"
        }
        binding.tvBtConnectedDeviceLine.text = "Connected Device: ${conn.connectedBluetoothDevice}"
        binding.tvWifiStatusLine.text = "Wi-Fi: ${if (conn.wifiEnabled) "ON" else "OFF"}"
        binding.tvWifiNetworkLine.text = "Connected Network: ${conn.connectedWifiSsid}"

        // Real Universal Connectors Hub count
        val connStates = JarvisApp.instance.universalConnectorsManager.refreshAllStates()
        val activeConnectors = connStates.count { it.isConnected }
        binding.tvConnectorsHubSubtitle.text = "$activeConnectors / ${connStates.size} Connected • OAuth 2.0 & API Integrations"
    }

    private fun updateAutomationBadges() {
        val waEnabled = preferences.isWhatsAppAutoReplyEnabled
        val waAccess = MyraNotificationListenerService.isNotificationAccessEnabled(requireContext())
        if (waEnabled && waAccess) {
            binding.tvWhatsappAutoBadge.text = "ON"
            binding.tvWhatsappAutoBadge.setTextColor(Color.parseColor("#065F46"))
            binding.tvWhatsappAutoBadge.setBackgroundResource(R.drawable.bg_myra_badge_green)
            binding.tvWhatsappAutoSubtitle.text = "Active • AI Auto-Reply & Listener Running"
        } else if (waEnabled) {
            binding.tvWhatsappAutoBadge.text = "SETUP"
            binding.tvWhatsappAutoBadge.setTextColor(Color.parseColor("#E91E78"))
            binding.tvWhatsappAutoBadge.setBackgroundResource(R.drawable.bg_myra_badge_pink)
            binding.tvWhatsappAutoSubtitle.text = "Tap to grant Notification Access for Auto-Reply"
        } else {
            binding.tvWhatsappAutoBadge.text = "OFF"
            binding.tvWhatsappAutoBadge.setTextColor(Color.parseColor("#64748B"))
            binding.tvWhatsappAutoBadge.setBackgroundResource(R.drawable.bg_myra_badge_pink)
            binding.tvWhatsappAutoSubtitle.text = "Paused • Tap to enable WhatsApp Auto-Reply"
        }

        val scEnabled = preferences.isSmartCompanionEnabled
        if (scEnabled) {
            binding.tvSmartCompanionBadge.text = "ON"
            binding.tvSmartCompanionBadge.setTextColor(Color.parseColor("#065F46"))
            binding.tvSmartCompanionBadge.setBackgroundResource(R.drawable.bg_myra_badge_green)
            binding.tvSmartCompanionSubtitle.text = "Active (Auto (HI + BN + EN)) • Greetings, Battery & Reminders"
        } else {
            binding.tvSmartCompanionBadge.text = "OFF"
            binding.tvSmartCompanionBadge.setTextColor(Color.parseColor("#64748B"))
            binding.tvSmartCompanionBadge.setBackgroundResource(R.drawable.bg_myra_badge_pink)
            binding.tvSmartCompanionSubtitle.text = "Off • Tap to enable Smart Companion Auto Speak"
        }
    }

    private fun setupClickListeners() {
        binding.btnSettingsBack.setOnClickListener {
            val main = activity as? MainActivity
            if (main != null) {
                main.selectTab(MainActivity.TAB_HOME)
            } else {
                activity?.finish()
            }
        }

        binding.btnSettingsSparkle.setOnClickListener {
            startActivity(Intent(requireContext(), DeveloperStudioActivity::class.java))
        }

        binding.cardProfile.setOnClickListener {
            showEditNameDialog()
        }

        binding.chipProfileVoiceStatus.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        binding.chipProfileVoiceSelect.setOnClickListener {
            startActivity(Intent(requireContext(), PersonaActivity::class.java))
        }

        // Section 1: Voice & Neural Intelligence
        binding.rowOwnerVoice.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        binding.rowLanguage.setOnClickListener {
            showLanguageDialog()
        }

        binding.rowPersonaVoice.setOnClickListener {
            startActivity(Intent(requireContext(), PersonaActivity::class.java))
        }

        binding.switchSilentMode.setOnCheckedChangeListener { _, isChecked ->
            preferences.isSilentExecutionMode = isChecked
            val msg = if (isChecked) "Silent Execution Mode Enabled" else "Silent Execution Mode Disabled"
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        // Section 2: Automation
        binding.rowWhatsappAutomation.setOnClickListener {
            showWhatsAppAutomationDialog()
        }

        binding.rowSmartCompanion.setOnClickListener {
            val next = !preferences.isSmartCompanionEnabled
            preferences.isSmartCompanionEnabled = next
            updateAutomationBadges()
            Toast.makeText(
                requireContext(),
                if (next) "Smart Companion Auto Speak enabled" else "Smart Companion Auto Speak paused",
                Toast.LENGTH_SHORT
            ).show()
        }

        // Section 3: Developer Studio & System Engine
        binding.rowDeveloperStudio.setOnClickListener {
            startActivity(Intent(requireContext(), DeveloperStudioActivity::class.java))
        }

        binding.rowWebsiteForge.setOnClickListener {
            startActivity(Intent(requireContext(), WebsiteForgeActivity::class.java))
        }

        binding.rowPersonalContacts.setOnClickListener {
            startActivity(Intent(requireContext(), PersonalContactsActivity::class.java))
        }

        binding.rowConnectorsHub.setOnClickListener {
            startActivity(Intent(requireContext(), com.raihanx.myra.connectors.ConnectorsHubActivity::class.java))
        }

        binding.btnManageBluetooth.setOnClickListener {
            val msg = JarvisApp.instance.smartConnectivityManager.openBluetoothSettings()
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        binding.btnManageWifi.setOnClickListener {
            val msg = JarvisApp.instance.smartConnectivityManager.openWifiPanelOrSettings()
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        binding.rowInstagramTrendingMusic.setOnClickListener {
            startActivity(Intent(requireContext(), com.raihanx.myra.music.InstagramTrendingMusicActivity::class.java))
        }

        binding.rowConnectedTermux.setOnClickListener {
            startActivity(Intent(requireContext(), TermuxConnectorActivity::class.java))
        }

        binding.rowApiConnection.setOnClickListener {
            startActivity(Intent(requireContext(), ApiConnectionActivity::class.java))
        }

        binding.rowMemory.setOnClickListener {
            startActivity(Intent(requireContext(), MemoryActivity::class.java))
        }

        binding.rowPermissions.setOnClickListener {
            startActivity(Intent(requireContext(), PermissionActivity::class.java))
        }

        binding.rowOverlayAvatars.setOnClickListener {
            startActivity(Intent(requireContext(), OverlayAvatarActivity::class.java))
        }

        binding.rowApplications.setOnClickListener {
            startActivity(Intent(requireContext(), HandsFreeActivity::class.java))
        }

        // Section 4: Appearance & Security
        binding.rowAppTheme.setOnClickListener {
            ThemeSelectionBottomSheet.newInstance().show(childFragmentManager, ThemeSelectionBottomSheet.TAG)
        }

        binding.rowPrivacyPolicy.setOnClickListener {
            startActivity(Intent(requireContext(), PrivacyShieldActivity::class.java))
        }

        binding.rowAppIdentity.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("MYRA App Identity")
                .setMessage(com.raihanx.myra.security.AppIdentityVerifier.report(requireContext()))
                .setPositiveButton("Close", null)
                .show()
        }

        // Community & Footer
        binding.btnSocialTelegram.setOnClickListener {
            Toast.makeText(requireContext(), "RaihanX Official7 Community", Toast.LENGTH_SHORT).show()
        }
        binding.btnSocialInstagram.setOnClickListener {
            Toast.makeText(requireContext(), "RaihanX Official7", Toast.LENGTH_SHORT).show()
        }
        binding.btnSocialYoutube.setOnClickListener {
            Toast.makeText(requireContext(), "RaihanX Official7", Toast.LENGTH_SHORT).show()
        }
        binding.tvFooterCredit.setOnClickListener {
            Toast.makeText(requireContext(), "MYRA AI • Engineered by RaihanX Official7", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showWhatsAppAutomationDialog() {
        val hasAccess = MyraNotificationListenerService.isNotificationAccessEnabled(requireContext())
        val enabled = preferences.isWhatsAppAutoReplyEnabled
        val statusMsg = buildString {
            appendLine("AI Auto-Reply: ${if (enabled) "Enabled" else "Disabled"}")
            append("Notification Listener Permission: ${if (hasAccess) "Granted" else "Not granted"}")
        }
        val builder = MaterialAlertDialogBuilder(requireContext())
            .setTitle("WhatsApp Automation")
            .setMessage(statusMsg)
            .setPositiveButton(if (enabled) "Turn Off" else "Turn On") { _, _ ->
                preferences.isWhatsAppAutoReplyEnabled = !enabled
                updateAutomationBadges()
            }
            .setNegativeButton("Close", null)
        if (!hasAccess) {
            builder.setNeutralButton("Grant Notification Access") { _, _ ->
                MyraNotificationListenerService.openNotificationAccessSettings(requireContext())
            }
        }
        builder.show()
    }

    private fun showLanguageDialog() {
        val languages = GeminiConstants.SUPPORTED_LANGUAGES.toTypedArray()
        val currentIndex = languages.indexOfFirst { it.equals(preferences.language, ignoreCase = true) }.let { if (it >= 0) it else 0 }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select Conversation Language")
            .setSingleChoiceItems(languages, currentIndex) { dialog, which ->
                val chosen = languages[which]
                preferences.language = chosen
                binding.tvCurrentLanguage.text = chosen
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showEditNameDialog() {
        val input = EditText(requireContext()).apply {
            setText(preferences.userName.ifBlank { "RaihanOfficial7" })
            setSelection(text.length)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Operator Name")
            .setMessage("Enter the name MYRA should use to address you:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotBlank()) {
                    preferences.userName = newName
                    loadUserData()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
