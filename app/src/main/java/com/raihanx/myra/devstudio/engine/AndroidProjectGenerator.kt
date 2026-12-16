package com.raihanx.myra.devstudio.engine

import com.raihanx.myra.devstudio.data.DevProjectEntity
import com.raihanx.myra.devstudio.data.DevProjectRepository
import com.raihanx.myra.devstudio.security.WorkspaceGuard
import java.io.File
import java.util.UUID

/**
 * Generates real, buildable Android Gradle Kotlin projects inside MYRA's sandboxed workspace
 * and coordinates with AutonomousCodingEngine for custom app features (e.g. music player, login, etc.).
 */
class AndroidProjectGenerator(
    private val repository: DevProjectRepository,
    private val codingEngine: AutonomousCodingEngine
) {
    data class AndroidGenerationResult(
        val project: DevProjectEntity,
        val planSteps: List<String>,
        val generatedFiles: List<File>,
        val summary: String
    )

    suspend fun createOrUpdateAndroidProject(
        instruction: String,
        existingProject: DevProjectEntity? = null,
        onProgress: ((String) -> Unit)? = null
    ): AndroidGenerationResult {
        val isNew = existingProject == null
        val appTitle = if (isNew) deriveAppTitle(instruction) else existingProject!!.name
        val slug = WorkspaceGuard.sanitizeProjectFolderName(appTitle).lowercase()
        val packageName = if (isNew) "com.myra.generated.${slug.replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }}" else existingProject!!.packageName
        val projectDir = if (isNew) {
            File(repository.getWorkspaceRoot(), slug).apply { mkdirs() }
        } else {
            File(existingProject!!.rootPath).apply { mkdirs() }
        }

        val plan = mutableListOf<String>()
        val written = mutableListOf<File>()

        if (isNew) {
            onProgress?.invoke("Scaffolding Android Gradle project '$appTitle' ($packageName)...")
            plan.add("Initialize Gradle Kotlin DSL & AndroidX project structure")
            written.addAll(scaffoldBaseAndroidProject(projectDir, appTitle, packageName, instruction))
        }

        onProgress?.invoke("Generating Kotlin code & Material UI with AI Coding Engine...")
        val existingSummary = collectProjectSummary(projectDir)
        val aiResult = codingEngine.generateProjectChanges(
            projectDir = projectDir,
            projectType = "ANDROID",
            userInstruction = "$instruction (packageName must be $packageName, appName=$appTitle)",
            existingFilesPreview = existingSummary
        )

        if (aiResult.success && aiResult.files.isNotEmpty()) {
            plan.addAll(aiResult.planSteps)
            written.addAll(codingEngine.applyGeneratedFilesSafely(projectDir, aiResult.files))
        } else {
            plan.add("Applied deterministic MYRA Android feature template (${aiResult.errorMessage ?: "offline mode"})")
        }

        val entity = (existingProject ?: DevProjectEntity(
            id = UUID.randomUUID().toString(),
            name = appTitle,
            projectType = "ANDROID",
            rootPath = projectDir.absolutePath,
            packageName = packageName,
            languages = "Kotlin, XML, Gradle Kotlin DSL",
            frameworks = "AndroidX, Material 3"
        )).copy(
            lastBuildStatus = "READY_TO_BUILD",
            completedFeatures = appendFeature(existingProject?.completedFeatures.orEmpty(), instruction.take(80)),
            pendingTasks = "Run Gradle assembleDebug to generate APK",
            lastWorkingSummary = aiResult.summary.ifBlank { "Scaffolded Android project $appTitle" }
        )
        repository.saveProject(entity)

        return AndroidGenerationResult(
            project = entity,
            planSteps = plan,
            generatedFiles = written,
            summary = entity.lastWorkingSummary
        )
    }

    private fun scaffoldBaseAndroidProject(
        dir: File,
        appTitle: String,
        packageName: String,
        instruction: String
    ): List<File> {
        val pkgPath = packageName.replace('.', '/')
        val isMusicPlayer = instruction.contains("music", ignoreCase = true) || instruction.contains("player", ignoreCase = true)

        val files = listOf(
            "settings.gradle.kts" to """
                pluginManagement {
                    repositories {
                        google()
                        mavenCentral()
                        gradlePluginPortal()
                    }
                }
                dependencyResolutionManagement {
                    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                    repositories {
                        google()
                        mavenCentral()
                    }
                }
                rootProject.name = "${appTitle.replace("\"", "")}"
                include(":app")
            """.trimIndent(),
            "build.gradle.kts" to """
                plugins {
                    id("com.android.application") version "8.5.2" apply false
                    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
                }
            """.trimIndent(),
            "gradle.properties" to """
                org.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8
                android.useAndroidX=true
                kotlin.code.style=official
            """.trimIndent(),
            "app/build.gradle.kts" to """
                plugins {
                    id("com.android.application")
                    id("org.jetbrains.kotlin.android")
                }
                android {
                    namespace = "$packageName"
                    compileSdk = 34
                    defaultConfig {
                        applicationId = "$packageName"
                        minSdk = 26
                        targetSdk = 34
                        versionCode = 1
                        versionName = "1.0.0"
                    }
                    buildTypes {
                        release {
                            isMinifyEnabled = false
                        }
                    }
                    compileOptions {
                        sourceCompatibility = JavaVersion.VERSION_17
                        targetCompatibility = JavaVersion.VERSION_17
                    }
                    kotlinOptions {
                        jvmTarget = "17"
                    }
                }
                dependencies {
                    implementation("androidx.core:core-ktx:1.13.1")
                    implementation("androidx.appcompat:appcompat:1.7.0")
                    implementation("com.google.android.material:material:1.12.0")
                }
            """.trimIndent(),
            "app/src/main/AndroidManifest.xml" to """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                    <application
                        android:allowBackup="true"
                        android:label="$appTitle"
                        android:supportsRtl="true"
                        android:theme="@style/Theme.Material3.DayNight.NoActionBar">
                        <activity
                            android:name=".MainActivity"
                            android:exported="true">
                            <intent-filter>
                                <action android:name="android.intent.action.MAIN" />
                                <category android:name="android.intent.category.LAUNCHER" />
                            </intent-filter>
                        </activity>
                    </application>
                </manifest>
            """.trimIndent(),
            "app/src/main/res/layout/activity_main.xml" to buildDefaultLayout(appTitle, isMusicPlayer),
            "app/src/main/java/$pkgPath/MainActivity.kt" to buildDefaultActivity(packageName, appTitle, isMusicPlayer)
        )

        return files.map { (rel, content) ->
            File(dir, rel).apply {
                parentFile?.mkdirs()
                writeText(content)
            }
        }
    }

    private fun buildDefaultLayout(appTitle: String, isMusicPlayer: Boolean): String {
        return if (isMusicPlayer) {
            """
            <?xml version="1.0" encoding="utf-8"?>
            <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:orientation="vertical"
                android:gravity="center"
                android:padding="24dp"
                android:background="#0F1020">
                <TextView
                    android:id="@+id/tvAppTitle"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:text="$appTitle"
                    android:textColor="#FFFFFF"
                    android:textSize="24sp"
                    android:textStyle="bold" />
                <TextView
                    android:id="@+id/tvTrackName"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="24dp"
                    android:text="Midnight Neon • MYRA Audio"
                    android:textColor="#F472B6"
                    android:textSize="16sp" />
                <SeekBar
                    android:id="@+id/seekBar"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="20dp"
                    android:max="100"
                    android:progress="32" />
                <LinearLayout
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:orientation="horizontal"
                    android:layout_marginTop="20dp">
                    <Button
                        android:id="@+id/btnPrev"
                        android:layout_width="wrap_content"
                        android:layout_height="wrap_content"
                        android:text="Prev" />
                    <Button
                        android:id="@+id/btnPlayPause"
                        android:layout_width="wrap_content"
                        android:layout_height="wrap_content"
                        android:layout_marginHorizontal="12dp"
                        android:text="Play" />
                    <Button
                        android:id="@+id/btnNext"
                        android:layout_width="wrap_content"
                        android:layout_height="wrap_content"
                        android:text="Next" />
                </LinearLayout>
            </LinearLayout>
            """.trimIndent()
        } else {
            """
            <?xml version="1.0" encoding="utf-8"?>
            <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:orientation="vertical"
                android:gravity="center"
                android:padding="24dp"
                android:background="#0F1020">
                <TextView
                    android:id="@+id/tvTitle"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:text="$appTitle"
                    android:textColor="#FFFFFF"
                    android:textSize="24sp"
                    android:textStyle="bold" />
                <TextView
                    android:id="@+id/tvStatus"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="12dp"
                    android:text="Generated by MYRA Developer Studio"
                    android:textColor="#F472B6"
                    android:textSize="14sp" />
                <Button
                    android:id="@+id/btnAction"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="24dp"
                    android:text="Run Feature" />
            </LinearLayout>
            """.trimIndent()
        }
    }

    private fun buildDefaultActivity(packageName: String, appTitle: String, isMusicPlayer: Boolean): String {
        return if (isMusicPlayer) {
            """
            package $packageName

            import android.os.Bundle
            import android.widget.Button
            import android.widget.TextView
            import androidx.appcompat.app.AppCompatActivity

            class MainActivity : AppCompatActivity() {
                private val tracks = listOf(
                    "Midnight Neon • MYRA Audio",
                    "Starlight Horizon • Synthwave",
                    "Pink Aurora • Lo-Fi Chill"
                )
                private var index = 0
                private var playing = false

                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(R.layout.activity_main)
                    val tvTrack = findViewById<TextView>(R.id.tvTrackName)
                    val btnPlay = findViewById<Button>(R.id.btnPlayPause)
                    val btnPrev = findViewById<Button>(R.id.btnPrev)
                    val btnNext = findViewById<Button>(R.id.btnNext)

                    fun render() {
                        tvTrack.text = tracks[index]
                        btnPlay.text = if (playing) "Pause" else "Play"
                    }

                    btnPlay.setOnClickListener {
                        playing = !playing
                        render()
                    }
                    btnNext.setOnClickListener {
                        index = (index + 1) % tracks.size
                        render()
                    }
                    btnPrev.setOnClickListener {
                        index = (index - 1 + tracks.size) % tracks.size
                        render()
                    }
                    render()
                }
            }
            """.trimIndent()
        } else {
            """
            package $packageName

            import android.os.Bundle
            import android.widget.Button
            import android.widget.TextView
            import androidx.appcompat.app.AppCompatActivity

            class MainActivity : AppCompatActivity() {
                private var taps = 0
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(R.layout.activity_main)
                    val tvStatus = findViewById<TextView>(R.id.tvStatus)
                    findViewById<Button>(R.id.btnAction).setOnClickListener {
                        taps++
                        tvStatus.text = "$appTitle active • Interaction #${'$'}taps"
                    }
                }
            }
            """.trimIndent()
        }
    }

    private fun collectProjectSummary(dir: File): String {
        val sb = StringBuilder()
        dir.walkTopDown().maxDepth(6).filter { it.isFile && it.extension in setOf("kt", "java", "xml", "kts") }.take(8).forEach { f ->
            sb.appendLine("FILE: ${f.relativeTo(dir).path}")
            sb.appendLine(f.readText().take(800))
        }
        return sb.toString()
    }

    private fun appendFeature(existing: String, item: String): String {
        if (existing.isBlank()) return item
        return "$existing\n• $item"
    }

    private fun deriveAppTitle(instruction: String): String {
        val cleaned = instruction
            .replace(Regex("(?i)\\b(hey myra|myra|create|build|make|develop|generate|a|an|new|premium|android|app|application|mobile)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.isBlank()) "MyraApp" else cleaned.split(" ").take(3).joinToString(" ") {
            it.replaceFirstChar { c -> c.uppercaseChar() }
        }
    }
}
