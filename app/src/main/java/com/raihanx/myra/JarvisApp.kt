package com.raihanx.myra

import android.app.Application
import com.raihanx.myra.security.SecurityManager
import com.raihanx.myra.audio.VoskModelManager
import com.raihanx.myra.automation.command.CommandExecutor
import com.raihanx.myra.automation.companion.SmartCompanionManager
import com.raihanx.myra.automation.connectivity.SmartConnectivityManager
import com.raihanx.myra.automation.contacts.ContactResolver
import com.raihanx.myra.connectors.UniversalConnectorsManager
import com.raihanx.myra.intelligence.shopping.ShoppingIntelligenceEngine
import com.raihanx.myra.music.InstagramTrendingMusicManager
import com.raihanx.myra.automation.phone.PhoneControlManager
import com.raihanx.myra.automation.whatsapp.WhatsAppAssistant
import com.raihanx.myra.automation.youtube.YouTubeAutomationManager
import com.raihanx.myra.data.contacts.PersonalContactRepository
import com.raihanx.myra.data.memory.MemoryDatabase
import com.raihanx.myra.data.memory.MemoryManager
import com.raihanx.myra.data.memory.MemoryRepository
import com.raihanx.myra.data.memory.timetravel.TimeTravelMemoryEngine
import com.raihanx.myra.data.memory.timetravel.TimeTravelRecallEngine
import com.raihanx.myra.data.preferences.AppPreferences
import com.raihanx.myra.data.preferences.YouTubePreferences
import com.raihanx.myra.data.repository.ChatRepository
import com.raihanx.myra.devstudio.build.TermuxBuildOrchestrator
import com.raihanx.myra.devstudio.data.DevProjectRepository
import com.raihanx.myra.devstudio.engine.AndroidProjectGenerator
import com.raihanx.myra.devstudio.engine.ApkManagerEngine
import com.raihanx.myra.devstudio.engine.AutonomousCodingEngine
import com.raihanx.myra.devstudio.engine.GradleApkBuilder
import com.raihanx.myra.devstudio.engine.WebsiteBuilderEngine
import com.raihanx.myra.devstudio.security.BackupManager
import com.raihanx.myra.devstudio.terminal.TerminalEngine
import com.raihanx.myra.devstudio.termux.TermuxBridgeManager
import com.raihanx.myra.devstudio.webforge.WebsiteForgeEngine
import com.raihanx.myra.devstudio.webforge.WebsitePublisher
import com.raihanx.myra.devstudio.zip.ZipProjectReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class JarvisApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var preferences: AppPreferences
        private set

    lateinit var chatRepository: ChatRepository
        private set

    lateinit var memoryDatabase: MemoryDatabase
        private set

    lateinit var memoryRepository: MemoryRepository
        private set

    lateinit var memoryManager: MemoryManager
        private set

    lateinit var personalContactRepository: PersonalContactRepository
        private set

    lateinit var youTubePreferences: YouTubePreferences
        private set

    lateinit var youTubeAutomationManager: YouTubeAutomationManager
        private set

    lateinit var contactResolver: ContactResolver
        private set

    lateinit var phoneControlManager: PhoneControlManager
        private set

    lateinit var whatsAppAssistant: WhatsAppAssistant
        private set

    lateinit var commandExecutor: CommandExecutor
        private set

    lateinit var smartCompanionManager: SmartCompanionManager
        private set

    lateinit var devProjectRepository: DevProjectRepository
        private set

    lateinit var backupManager: BackupManager
        private set

    lateinit var terminalEngine: TerminalEngine
        private set

    lateinit var autonomousCodingEngine: AutonomousCodingEngine
        private set

    lateinit var androidProjectGenerator: AndroidProjectGenerator
        private set

    lateinit var gradleApkBuilder: GradleApkBuilder
        private set

    lateinit var websiteBuilderEngine: WebsiteBuilderEngine
        private set

    lateinit var websiteForgeEngine: WebsiteForgeEngine
        private set

    lateinit var shoppingIntelligenceEngine: ShoppingIntelligenceEngine
        private set

    lateinit var smartConnectivityManager: SmartConnectivityManager
        private set

    lateinit var universalConnectorsManager: UniversalConnectorsManager
        private set

    lateinit var instagramTrendingMusicManager: InstagramTrendingMusicManager
        private set

    lateinit var apkManagerEngine: ApkManagerEngine
        private set

    lateinit var timeTravelMemoryEngine: TimeTravelMemoryEngine
        private set

    lateinit var timeTravelRecallEngine: TimeTravelRecallEngine
        private set

    lateinit var termuxBridgeManager: TermuxBridgeManager
        private set

    lateinit var zipProjectReceiver: ZipProjectReceiver
        private set

    lateinit var termuxBuildOrchestrator: TermuxBuildOrchestrator
        private set

    override fun onCreate() {
        super.onCreate()
        SecurityManager.verify(this)
        instance = this
        preferences = AppPreferences(this)
        chatRepository = ChatRepository(preferences)

        // Memory System & Personal Contacts
        memoryDatabase = MemoryDatabase.getInstance(this)
        memoryRepository = MemoryRepository(memoryDatabase.memoryDao())
        memoryManager = MemoryManager(memoryRepository, preferences, chatRepository, appScope)
        personalContactRepository = PersonalContactRepository(memoryDatabase.personalContactDao())

        // Automation Systems
        youTubePreferences = YouTubePreferences(this)
        youTubeAutomationManager = YouTubeAutomationManager(this, youTubePreferences)
        contactResolver = ContactResolver(this, personalContactRepository)
        phoneControlManager = PhoneControlManager(this, contactResolver)
        whatsAppAssistant = WhatsAppAssistant(this, contactResolver)

        // Command Engine
        commandExecutor = CommandExecutor(
            phoneManager = phoneControlManager,
            youtubeManager = youTubeAutomationManager,
            whatsappAssistant = whatsAppAssistant,
            memoryManager = memoryManager
        )

        // Smart Companion (Auto Speak) & Smart Connectivity & AI Brain Extensions
        smartCompanionManager = SmartCompanionManager(this).apply { start() }
        smartConnectivityManager = SmartConnectivityManager(this)
        universalConnectorsManager = UniversalConnectorsManager(this, preferences)
        shoppingIntelligenceEngine = ShoppingIntelligenceEngine(preferences)
        instagramTrendingMusicManager = InstagramTrendingMusicManager(this, preferences)

        // MYRA Autonomous AI Developer Studio
        devProjectRepository = DevProjectRepository(this, memoryDatabase.devProjectDao(), preferences)
        val workspaceRoot = devProjectRepository.getWorkspaceRoot()
        backupManager = BackupManager(workspaceRoot)
        terminalEngine = TerminalEngine(this, workspaceRoot)
        autonomousCodingEngine = AutonomousCodingEngine(preferences, backupManager)
        androidProjectGenerator = AndroidProjectGenerator(devProjectRepository, autonomousCodingEngine)
        gradleApkBuilder = GradleApkBuilder(devProjectRepository, terminalEngine, autonomousCodingEngine)
        websiteBuilderEngine = WebsiteBuilderEngine(devProjectRepository, autonomousCodingEngine)
        websiteForgeEngine = WebsiteForgeEngine(
            repository = devProjectRepository,
            codingEngine = autonomousCodingEngine,
            baseWebsiteEngine = websiteBuilderEngine,
            publisher = WebsitePublisher(this)
        )
        apkManagerEngine = ApkManagerEngine(this, devProjectRepository)

        // MAYA Autonomous Termux Developer Engine
        termuxBridgeManager = TermuxBridgeManager(this)
        zipProjectReceiver = ZipProjectReceiver(this, devProjectRepository.getWorkspaceRoot())
        termuxBuildOrchestrator = TermuxBuildOrchestrator(
            context = this,
            termuxBridge = termuxBridgeManager,
            zipReceiver = zipProjectReceiver,
            devProjectRepository = devProjectRepository,
            buildTaskDao = memoryDatabase.buildTaskDao(),
            chatRepository = chatRepository
        )

        // Permanent Time Travel Memory & Continuous Context Intelligence
        timeTravelMemoryEngine = TimeTravelMemoryEngine(memoryDatabase.timeTravelMemoryDao(), devProjectRepository)
        timeTravelRecallEngine = TimeTravelRecallEngine(memoryDatabase.timeTravelMemoryDao(), devProjectRepository)
        memoryManager.attachTimeTravelEngines(timeTravelMemoryEngine, timeTravelRecallEngine)

        VoskModelManager.init(this, CoroutineScope(Dispatchers.Default))

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var startedActivities = 0
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) {
                com.raihanx.myra.util.ThemeManager.applyTheme(activity)
            }
            override fun onActivityStarted(activity: android.app.Activity) {
                startedActivities++
                if (startedActivities == 1) _isAppForeground.value = true
            }
            override fun onActivityResumed(activity: android.app.Activity) {
                currentResumedActivity = activity
                com.raihanx.myra.util.ThemeManager.applyTheme(activity)
            }
            override fun onActivityPaused(activity: android.app.Activity) {
                if (currentResumedActivity === activity) {
                    currentResumedActivity = null
                }
            }
            override fun onActivityStopped(activity: android.app.Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                if (startedActivities == 0) _isAppForeground.value = false
            }
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: android.app.Activity) {
                if (currentResumedActivity === activity) {
                    currentResumedActivity = null
                }
            }
        })
    }

    var currentResumedActivity: android.app.Activity? = null
        private set

    fun moveAppToBack(): Boolean {
        val act = currentResumedActivity ?: return false
        return try {
            act.moveTaskToBack(true)
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        private val _isAppForeground = MutableStateFlow(false)
        val isAppForeground: StateFlow<Boolean> = _isAppForeground.asStateFlow()

        lateinit var instance: JarvisApp
            private set
    }
}

