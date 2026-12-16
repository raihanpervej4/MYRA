package com.raihanx.myra.ui.chat

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.automation.command.CommandParser
import com.raihanx.myra.automation.command.JarvisCommand
import com.raihanx.myra.background.JarvisConversationService
import com.raihanx.myra.databinding.FragmentChatBinding
import com.raihanx.myra.devstudio.ui.DeveloperStudioActivity
import com.raihanx.myra.ui.home.MainActivity
import com.raihanx.myra.ui.home.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ChatFragment : Fragment() {

    private var _binding: FragmentChatBinding? = null
    private val binding get() = _binding!!
    private val viewModel: MainViewModel get() = (requireActivity() as MainActivity).viewModel
    private var pendingDownloadApkPath: String? = null

    private val zipPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                requireContext().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            JarvisApp.instance.termuxBuildOrchestrator.receiveZipFromUri(uri)
        }
    }

    private val saveApkLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { destUri: Uri? ->
        val srcPath = pendingDownloadApkPath
        pendingDownloadApkPath = null
        if (destUri != null && !srcPath.isNullOrBlank()) {
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                val ok = try {
                    val src = File(srcPath)
                    if (!src.exists()) false
                    else {
                        requireContext().contentResolver.openOutputStream(destUri)?.use { out ->
                            src.inputStream().use { input -> input.copyTo(out, 16_384) }
                        }
                        true
                    }
                } catch (_: Exception) {
                    false
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        requireContext(),
                        if (ok) "APK saved successfully" else "Unable to save APK file",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private val chatAdapter by lazy {
        JarvisChatAdapter(
            onEditUserMessage = { text ->
                binding.etMessageInput.setText(text)
                binding.etMessageInput.setSelection(text.length)
                binding.etMessageInput.requestFocus()
            },
            onApproveBuildPlan = { turn ->
                JarvisApp.instance.termuxBuildOrchestrator.approveAndRunBuild(turn.taskId)
            },
            onCancelBuildPlan = {
                JarvisApp.instance.termuxBuildOrchestrator.cancelActiveBuild()
            },
            onApkDownload = { turn ->
                val path = turn.apkPath ?: return@JarvisChatAdapter
                pendingDownloadApkPath = path
                saveApkLauncher.launch(turn.apkFileName ?: "myra-built.apk")
            },
            onApkInstall = { turn ->
                val path = turn.apkPath ?: return@JarvisChatAdapter
                val (_, msg) = JarvisApp.instance.apkManagerEngine.installApk(File(path))
                Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
            },
            onApkShare = { turn ->
                val path = turn.apkPath ?: return@JarvisChatAdapter
                val (_, msg) = JarvisApp.instance.apkManagerEngine.exportApk(File(path))
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
            },
            onApkOpenLocation = { turn ->
                val path = turn.apkPath
                val intent = Intent(requireContext(), DeveloperStudioActivity::class.java).apply {
                    putExtra(DeveloperStudioActivity.EXTRA_INITIAL_TAB, DeveloperStudioActivity.TAB_APKS)
                }
                startActivity(intent)
                if (!path.isNullOrBlank()) {
                    Toast.makeText(requireContext(), "APK stored in: ${File(path).parent}", Toast.LENGTH_LONG).show()
                }
            },
            onApkBuildAgain = {
                JarvisApp.instance.termuxBuildOrchestrator.retryLatestBuild()
            }
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)

        // Setup Chat List
        binding.rvChatMessages.layoutManager = LinearLayoutManager(requireContext()).apply {
            stackFromEnd = true
        }
        binding.rvChatMessages.adapter = chatAdapter

        // Send Message
        binding.btnSendMessage.setOnClickListener {
            sendMessage()
        }

        // New Chat / Clear
        binding.btnChatNew.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("New Conversation")
                .setMessage("Start a new conversation and clear current history?")
                .setPositiveButton("New Chat") { _, _ ->
                    JarvisApp.instance.chatRepository.clearHistory()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // Back / Menu
        binding.btnChatMenu.setOnClickListener {
            (activity as? MainActivity)?.selectTab(MainActivity.TAB_HOME)
        }

        // Mode Chips
        binding.chipPersona.setOnClickListener {
            Toast.makeText(requireContext(), "MYRA Core • Voice: ${JarvisApp.instance.preferences.voice}", Toast.LENGTH_SHORT).show()
        }

        binding.chipMode.setOnClickListener {
            Toast.makeText(requireContext(), "Mode: Termux Dev & Assistant", Toast.LENGTH_SHORT).show()
        }

        binding.btnAttach.setOnClickListener {
            launchZipPicker()
        }

        observeChatTurns()
    }

    fun launchZipPicker() {
        zipPickerLauncher.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream"
            )
        )
    }

    private fun sendMessage() {
        val text = binding.etMessageInput.text?.toString()?.trim() ?: ""
        if (text.isBlank()) return
        binding.etMessageInput.text?.clear()

        // Direct Termux, DevStudio, Website Forge & Personal Contacts command routing from Chat
        val app = JarvisApp.instance
        val isAwaitingConfirm = app.whatsAppAssistant.hasPendingDraft() ||
            app.phoneControlManager.hasPendingCallConfirmation() ||
            com.raihanx.myra.intelligence.creator.CreatorRecognitionManager.isAwaitingTutorialOpenConfirmation
        val isAwaitingDisambig = app.whatsAppAssistant.isAwaitingDisambiguation() || app.phoneControlManager.isAwaitingCallDisambiguation()
        val parsed = CommandParser.parse(text, isAwaitingConfirm, isAwaitingDisambig)
        val cmd = parsed.command
        if (cmd != null && parsed.confidence >= 0.90f && (
                cmd is JarvisCommand.TermuxConnect ||
                cmd is JarvisCommand.TermuxCheckEnvironment ||
                cmd is JarvisCommand.TermuxBuildFromZip ||
                cmd is JarvisCommand.TermuxApproveBuild ||
                cmd is JarvisCommand.TermuxShowBuildErrors ||
                cmd is JarvisCommand.TermuxRetryBuild ||
                cmd is JarvisCommand.TermuxCancelBuild ||
                cmd is JarvisCommand.DevCreateAndroidApp ||
                cmd is JarvisCommand.DevCreateWebsite ||
                cmd is JarvisCommand.DevBuildApk ||
                cmd is JarvisCommand.DevFixBuildError ||
                cmd is JarvisCommand.DevShowApk ||
                cmd is JarvisCommand.DevOpenProject ||
                cmd is JarvisCommand.DevOpenStudio ||
                cmd is JarvisCommand.DevEditProject ||
                cmd is JarvisCommand.OpenWebsiteForge ||
                cmd is JarvisCommand.PreviewWebsite ||
                cmd is JarvisCommand.PublishWebsite ||
                cmd is JarvisCommand.ExportWebsite ||
                cmd is JarvisCommand.ShowPersonalContacts ||
                cmd is JarvisCommand.FindContactNumber ||
                cmd is JarvisCommand.PhoneCall ||
                cmd is JarvisCommand.WhatsAppOpenChat ||
                cmd is JarvisCommand.WhatsAppMessage ||
                cmd is JarvisCommand.WhatsAppCall ||
                cmd is JarvisCommand.ConfirmAction ||
                cmd is JarvisCommand.DisambiguationChoice ||
                cmd is JarvisCommand.ShoppingResearch ||
                cmd is JarvisCommand.CreatorTutorialPrompt ||
                cmd is JarvisCommand.ConnectivityBluetoothToggle ||
                cmd is JarvisCommand.ConnectivityBluetoothConnect ||
                cmd is JarvisCommand.ConnectivityBluetoothDisconnect ||
                cmd is JarvisCommand.ConnectivityBluetoothStatus ||
                cmd is JarvisCommand.ConnectivityBluetoothScan ||
                cmd is JarvisCommand.ConnectivityWifiToggle ||
                cmd is JarvisCommand.ConnectivityWifiConnect ||
                cmd is JarvisCommand.ConnectivityWifiScan ||
                cmd is JarvisCommand.ConnectivityWifiStatus ||
                cmd is JarvisCommand.ConnectivityWifiSettings ||
                cmd is JarvisCommand.OpenConnectorsHub ||
                cmd is JarvisCommand.UseConnectorAction ||
                cmd is JarvisCommand.DiscoverInstagramMusic
            )
        ) {
            viewLifecycleOwner.lifecycleScope.launch {
                val reply = app.commandExecutor.execute(cmd)
                if (cmd !is JarvisCommand.ShoppingResearch || app.chatRepository.turns.value.lastOrNull()?.userTranscript != text) {
                    app.chatRepository.addTurn(text, reply)
                }
            }
            return
        }

        if (!JarvisConversationService.isServiceRunning()) {
            (activity as? MainActivity)?.handleMicOrOrbClick()
        }

        JarvisConversationService.sendTextMessage(text)
    }

    private fun observeChatTurns() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.chatTurns.collect { turns ->
                    chatAdapter.submitList(turns) {
                        if (turns.isNotEmpty()) {
                            binding.rvChatMessages.smoothScrollToPosition(turns.size - 1)
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
