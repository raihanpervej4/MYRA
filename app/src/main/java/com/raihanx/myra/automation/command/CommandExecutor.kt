package com.raihanx.myra.automation.command

import android.content.Intent
import android.util.Log
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.automation.phone.PhoneControlManager
import com.raihanx.myra.automation.whatsapp.WhatsAppAssistant
import com.raihanx.myra.automation.youtube.YouTubeAutomationManager
import com.raihanx.myra.data.memory.MemoryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CommandExecutor(
    private val phoneManager: PhoneControlManager,
    private val youtubeManager: YouTubeAutomationManager,
    private val whatsappAssistant: WhatsAppAssistant,
    private val memoryManager: MemoryManager
) {
    companion object {
        private const val TAG = "CommandExecutor"
    }

    suspend fun execute(command: JarvisCommand): String = withContext(Dispatchers.Main) {
        Log.i(TAG, "Executing command: $command")
        when (command) {
            // YouTube
            is JarvisCommand.PlayYouTube -> {
                val resolvedSong = memoryManager.resolveSongQuery(command.query)
                memoryManager.trackSongPlay(resolvedSong)
                youtubeManager.playVideo(resolvedSong)
            }
            is JarvisCommand.SearchYouTube -> youtubeManager.searchYouTube(command.query)
            is JarvisCommand.PauseMedia -> youtubeManager.pausePlayback()
            is JarvisCommand.ResumeMedia -> youtubeManager.resumePlayback()
            is JarvisCommand.NextMedia -> youtubeManager.nextMedia()
            is JarvisCommand.PreviousMedia -> youtubeManager.previousMedia()
            is JarvisCommand.SubscribeChannel -> youtubeManager.subscribeToChannel()
            is JarvisCommand.ToggleFullscreen -> youtubeManager.toggleFullscreen()
            is JarvisCommand.SkipYouTubeAd -> youtubeManager.skipAd()
            is JarvisCommand.SeekYouTube -> youtubeManager.seekVideo(command.secondsDelta)

            // Phone Controls
            is JarvisCommand.Flash -> phoneManager.setFlashlight(command.enabled)
            is JarvisCommand.Brightness -> {
                if (command.isRelative) {
                    phoneManager.adjustBrightness(command.delta > 0)
                } else {
                    phoneManager.setBrightnessPercent(command.level)
                }
            }
            is JarvisCommand.Volume -> {
                if (command.isRelative) {
                    phoneManager.adjustVolume(command.delta > 0)
                } else {
                    phoneManager.setVolumePercent(command.level)
                }
            }
            is JarvisCommand.OpenApp -> phoneManager.openApp(command.packageName)
            is JarvisCommand.OpenWebUrls -> phoneManager.openMultipleUrls(command.urls)
            is JarvisCommand.PhoneCall -> phoneManager.makePhoneCall(command.contactOrNumber, confirmed = false)
            is JarvisCommand.FindContactNumber -> phoneManager.findContactNumber(command.contact)
            is JarvisCommand.ShowPersonalContacts -> {
                val app = JarvisApp.instance
                app.startActivity(Intent(app, com.raihanx.myra.ui.contacts.PersonalContactsActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                val count = app.personalContactRepository.getAll().size
                "Opening MYRA Personal Contacts ($count saved locally)."
            }
            is JarvisCommand.SearchWeb -> phoneManager.searchWeb(command.query)

            // WhatsApp
            is JarvisCommand.WhatsAppMessage -> whatsappAssistant.sendMessageDirectly(command.contact, command.message)
            is JarvisCommand.WhatsAppOpenChat -> whatsappAssistant.openComposeChat(command.contact)
            is JarvisCommand.WhatsAppCall -> whatsappAssistant.makeCall(command.contact, command.video)
            is JarvisCommand.WhatsAppDeleteMessage -> whatsappAssistant.deleteLastMessage(command.contact, command.forEveryone)
            is JarvisCommand.ConfirmAction -> {
                when {
                    com.raihanx.myra.intelligence.creator.CreatorRecognitionManager.isAwaitingTutorialOpenConfirmation -> {
                        com.raihanx.myra.intelligence.creator.CreatorRecognitionManager
                            .consumeConfirmationAndOpen(JarvisApp.instance, command.confirmed)
                    }
                    phoneManager.hasPendingCallConfirmation() -> {
                        if (command.confirmed) phoneManager.confirmPendingCall() else phoneManager.cancelPendingCall()
                    }
                    command.confirmed -> whatsappAssistant.confirmAndSend()
                    else -> whatsappAssistant.cancelDraft()
                }
            }
            is JarvisCommand.DisambiguationChoice -> {
                if (phoneManager.isAwaitingCallDisambiguation()) {
                    phoneManager.handleCallDisambiguation(command.choice)
                } else {
                    whatsappAssistant.handleDisambiguationChoice(command.choice)
                }
            }

            // Memory
            is JarvisCommand.Remember -> memoryManager.rememberFact(command.text)
            is JarvisCommand.Forget -> memoryManager.forgetFact(command.query)
            is JarvisCommand.WhatDoYouRemember -> memoryManager.getWhatDoYouRemember()
            is JarvisCommand.RecallBirthday -> memoryManager.getBirthdayResponse()
            is JarvisCommand.RecallFavoriteSong -> memoryManager.getFavoriteSongResponse()
            is JarvisCommand.RecallRoutine -> memoryManager.getRoutineResponse()
            is JarvisCommand.GoToBackground -> "Going to background."

            // Developer Studio Voice Commands (routed via DevStudioVoiceRouter)
            is JarvisCommand.DevCreateAndroidApp ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleCreateAndroidApp(command.prompt)
            is JarvisCommand.DevCreateWebsite ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleCreateWebsite(command.prompt)
            is JarvisCommand.DevEditProject ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleEditProject(command.instruction)
            is JarvisCommand.DevBuildApk ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleBuildApk()
            is JarvisCommand.DevFixBuildError ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleFixBuildError()
            is JarvisCommand.DevShowApk ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleShowApk()
            is JarvisCommand.DevOpenProject ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleOpenProject(command.hint)
            is JarvisCommand.DevOpenStudio ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleOpenStudio()

            // Termux Developer Engine Voice Commands
            is JarvisCommand.TermuxConnect ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleConnectTermux()
            is JarvisCommand.TermuxCheckEnvironment ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleCheckTermuxEnvironment()
            is JarvisCommand.TermuxBuildFromZip ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleBuildApkFromZip(command.releaseBuild)
            is JarvisCommand.TermuxApproveBuild ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleApproveTermuxBuild()
            is JarvisCommand.TermuxShowBuildErrors ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleShowTermuxBuildErrors()
            is JarvisCommand.TermuxRetryBuild ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleRetryTermuxBuild()
            is JarvisCommand.TermuxCancelBuild ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleCancelTermuxBuild()

            // MYRA Website Forge Voice Commands
            is JarvisCommand.OpenWebsiteForge ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleOpenWebsiteForge()
            is JarvisCommand.PreviewWebsite ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handlePreviewWebsite()
            is JarvisCommand.PublishWebsite ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handlePublishWebsite()
            is JarvisCommand.ExportWebsite ->
                com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter.handleExportWebsite()

            // Built-in Smart Shopping Intelligence (inline chat product cards)
            is JarvisCommand.ShoppingResearch -> {
                val app = JarvisApp.instance
                val res = app.shoppingIntelligenceEngine.researchProducts(command.query)
                if (res.products.isNotEmpty()) {
                    val json = com.google.gson.Gson().toJson(res.products)
                    val summary = listOf(res.spokenSummary, res.comparisonSummary)
                        .filter { it.isNotBlank() }
                        .joinToString("\n\n")
                    app.chatRepository.addCustomTurn(
                        userText = command.query,
                        jarvisText = summary,
                        shoppingProductsJson = json
                    )
                    res.spokenSummary
                } else {
                    res.spokenSummary
                }
            }

            // Built-in Creator Recognition & Tutorial Recommendation
            is JarvisCommand.CreatorTutorialPrompt -> {
                val app = JarvisApp.instance
                com.raihanx.myra.intelligence.creator.CreatorRecognitionManager
                    .handleCreatorOrTutorialQuestion(command.originalQuery, app.preferences.language)
            }

            // Smart Connectivity Manager
            is JarvisCommand.ConnectivityBluetoothToggle ->
                JarvisApp.instance.smartConnectivityManager.setBluetoothEnabled(command.enable)
            is JarvisCommand.ConnectivityBluetoothConnect ->
                JarvisApp.instance.smartConnectivityManager.connectBluetoothDevice(command.deviceHint)
            is JarvisCommand.ConnectivityBluetoothDisconnect ->
                JarvisApp.instance.smartConnectivityManager.disconnectBluetoothDevice(command.deviceHint)
            is JarvisCommand.ConnectivityBluetoothStatus ->
                JarvisApp.instance.smartConnectivityManager.getConnectedBluetoothSummary()
            is JarvisCommand.ConnectivityBluetoothScan ->
                JarvisApp.instance.smartConnectivityManager.scanBluetoothDevices()
            is JarvisCommand.ConnectivityWifiToggle ->
                JarvisApp.instance.smartConnectivityManager.setWifiEnabled(command.enable)
            is JarvisCommand.ConnectivityWifiConnect ->
                JarvisApp.instance.smartConnectivityManager.connectToWifiHint(command.networkHint)
            is JarvisCommand.ConnectivityWifiScan ->
                JarvisApp.instance.smartConnectivityManager.showAvailableWifiNetworks()
            is JarvisCommand.ConnectivityWifiStatus ->
                JarvisApp.instance.smartConnectivityManager.getConnectedWifiSummary()
            is JarvisCommand.ConnectivityWifiSettings ->
                JarvisApp.instance.smartConnectivityManager.openWifiPanelOrSettings()

            // Universal Connectors Hub
            is JarvisCommand.OpenConnectorsHub -> {
                val app = JarvisApp.instance
                app.startActivity(Intent(app, com.raihanx.myra.connectors.ConnectorsHubActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                "Opening MYRA Universal Connectors Hub."
            }
            is JarvisCommand.UseConnectorAction ->
                JarvisApp.instance.universalConnectorsManager.executeVoiceIntegrationAction(command.query)

            // Instagram Trending Music Discovery
            is JarvisCommand.DiscoverInstagramMusic -> {
                val app = JarvisApp.instance
                val mgr = app.instagramTrendingMusicManager
                val intent = Intent(app, com.raihanx.myra.music.InstagramTrendingMusicActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (command.searchQuery.isNotBlank()) {
                        putExtra(com.raihanx.myra.music.InstagramTrendingMusicActivity.EXTRA_INITIAL_QUERY, command.searchQuery)
                    } else {
                        putExtra(com.raihanx.myra.music.InstagramTrendingMusicActivity.EXTRA_INITIAL_CATEGORY, command.category)
                    }
                }
                app.startActivity(intent)
                if (command.searchQuery.isNotBlank()) {
                    val items = mgr.searchSongs(command.searchQuery)
                    if (items.isEmpty()) "Opened Trending Music to search '${command.searchQuery}'."
                    else "Top matches for '${command.searchQuery}': " + items.take(3).joinToString("; ") { "${it.title} by ${it.artist}" }
                } else {
                    val cat = runCatching {
                        com.raihanx.myra.music.InstagramTrendingMusicManager.MusicCategory.valueOf(command.category)
                    }.getOrDefault(com.raihanx.myra.music.InstagramTrendingMusicManager.MusicCategory.REELS_VIRAL)
                    val items = mgr.discoverByCategory(cat)
                    if (items.isEmpty()) "Opening Instagram Trending Music (${cat.label})."
                    else "${cat.label} (${items.first().sourceLabel}): " + items.take(4).joinToString("; ") { "${it.title} by ${it.artist}" }
                }
            }
        }
    }
}
