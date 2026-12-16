package com.raihanx.myra.automation.command

sealed class JarvisCommand {
    data class PlayYouTube(val query: String) : JarvisCommand()
    data class SearchYouTube(val query: String) : JarvisCommand()
    data class OpenApp(val packageName: String) : JarvisCommand()
    data class WhatsAppMessage(val contact: String, val message: String) : JarvisCommand()
    data class WhatsAppOpenChat(val contact: String) : JarvisCommand()
    data class WhatsAppCall(val contact: String, val video: Boolean) : JarvisCommand()
    data class FindContactNumber(val contact: String) : JarvisCommand()
    object ShowPersonalContacts : JarvisCommand()
    data class WhatsAppDeleteMessage(val contact: String?, val forEveryone: Boolean) : JarvisCommand()
    object SubscribeChannel : JarvisCommand()
    object ToggleFullscreen : JarvisCommand()
    object SkipYouTubeAd : JarvisCommand()
    data class SeekYouTube(val secondsDelta: Int) : JarvisCommand()
    data class Brightness(val level: Int, val isRelative: Boolean = false, val delta: Int = 0) : JarvisCommand()
    data class Volume(val level: Int, val isRelative: Boolean = false, val delta: Int = 0) : JarvisCommand()
    data class Flash(val enabled: Boolean) : JarvisCommand()
    data class Remember(val text: String) : JarvisCommand()
    data class Forget(val query: String) : JarvisCommand()
    object WhatDoYouRemember : JarvisCommand()
    data class SearchWeb(val query: String) : JarvisCommand()
    data class OpenWebUrls(val urls: List<String>) : JarvisCommand()
    data class PhoneCall(val contactOrNumber: String) : JarvisCommand()
    object PauseMedia : JarvisCommand()
    object ResumeMedia : JarvisCommand()
    object NextMedia : JarvisCommand()
    object PreviousMedia : JarvisCommand()
    data class ConfirmAction(val confirmed: Boolean) : JarvisCommand()
    data class DisambiguationChoice(val choice: String) : JarvisCommand()
    object RecallBirthday : JarvisCommand()
    object RecallFavoriteSong : JarvisCommand()
    object RecallRoutine : JarvisCommand()
    object GoToBackground : JarvisCommand()

    // MYRA Developer Studio Voice Commands
    data class DevCreateAndroidApp(val prompt: String) : JarvisCommand()
    data class DevCreateWebsite(val prompt: String) : JarvisCommand()
    data class DevEditProject(val instruction: String) : JarvisCommand()
    object DevBuildApk : JarvisCommand()
    object DevFixBuildError : JarvisCommand()
    object DevShowApk : JarvisCommand()
    data class DevOpenProject(val hint: String = "") : JarvisCommand()
    object DevOpenStudio : JarvisCommand()

    // MAYA Autonomous Termux Developer Engine Voice Commands
    object TermuxConnect : JarvisCommand()
    object TermuxCheckEnvironment : JarvisCommand()
    data class TermuxBuildFromZip(val releaseBuild: Boolean = false) : JarvisCommand()
    object TermuxApproveBuild : JarvisCommand()
    object TermuxShowBuildErrors : JarvisCommand()
    object TermuxRetryBuild : JarvisCommand()
    object TermuxCancelBuild : JarvisCommand()

    // MYRA Website Forge Voice Commands
    object OpenWebsiteForge : JarvisCommand()
    object PreviewWebsite : JarvisCommand()
    object PublishWebsite : JarvisCommand()
    object ExportWebsite : JarvisCommand()

    // Built-in Smart Shopping Intelligence & Creator Tutorial
    data class ShoppingResearch(val query: String) : JarvisCommand()
    data class CreatorTutorialPrompt(val originalQuery: String) : JarvisCommand()

    // Smart Connectivity Manager
    data class ConnectivityBluetoothToggle(val enable: Boolean) : JarvisCommand()
    data class ConnectivityBluetoothConnect(val deviceHint: String) : JarvisCommand()
    data class ConnectivityBluetoothDisconnect(val deviceHint: String) : JarvisCommand()
    object ConnectivityBluetoothStatus : JarvisCommand()
    object ConnectivityBluetoothScan : JarvisCommand()
    data class ConnectivityWifiToggle(val enable: Boolean) : JarvisCommand()
    data class ConnectivityWifiConnect(val networkHint: String) : JarvisCommand()
    object ConnectivityWifiScan : JarvisCommand()
    object ConnectivityWifiStatus : JarvisCommand()
    object ConnectivityWifiSettings : JarvisCommand()

    // Universal Connectors Hub & Instagram Trending Music
    object OpenConnectorsHub : JarvisCommand()
    data class UseConnectorAction(val query: String) : JarvisCommand()
    data class DiscoverInstagramMusic(val category: String, val searchQuery: String = "") : JarvisCommand()
}
