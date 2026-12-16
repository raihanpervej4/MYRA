package com.raihanx.myra.devstudio.analyzer

import java.io.File

object ProjectInspector {

    enum class ProjectType(val displayName: String) {
        NATIVE_ANDROID_KOTLIN("Native Android Kotlin"),
        NATIVE_ANDROID_JAVA("Native Android Java"),
        GRADLE_ANDROID("Gradle Android Project"),
        FLUTTER_ANDROID("Flutter Android Project"),
        REACT_NATIVE_ANDROID("React Native Android Project"),
        UNSUPPORTED("Unsupported Project")
    }

    data class InspectedProject(
        val projectDir: File,
        val projectType: ProjectType,
        val projectName: String,
        val applicationId: String,
        val buildSystem: String,
        val gradleVersion: String,
        val agpVersion: String,
        val kotlinVersion: String,
        val compileSdk: String,
        val minSdk: String,
        val targetSdk: String,
        val hasGradleWrapper: Boolean,
        val hasSigningConfig: Boolean,
        val availableVariants: List<String>,
        val dependenciesSummary: String,
        val suspiciousBuildScriptWarnings: List<String>,
        val unsupportedReason: String = ""
    )

    fun inspect(projectDir: File): InspectedProject {
        val pubspec = File(projectDir, "pubspec.yaml")
        val packageJson = File(projectDir, "package.json")
        val androidSubDir = File(projectDir, "android")

        val effectiveAndroidDir = when {
            pubspec.exists() && androidSubDir.exists() -> androidSubDir
            packageJson.exists() && androidSubDir.exists() -> androidSubDir
            else -> projectDir
        }

        val settingsKts = File(effectiveAndroidDir, "settings.gradle.kts")
        val settingsGroovy = File(effectiveAndroidDir, "settings.gradle")
        val rootBuildKts = File(effectiveAndroidDir, "build.gradle.kts")
        val rootBuildGroovy = File(effectiveAndroidDir, "build.gradle")
        val appBuildKts = File(effectiveAndroidDir, "app/build.gradle.kts")
        val appBuildGroovy = File(effectiveAndroidDir, "app/build.gradle")
        val wrapperProps = File(effectiveAndroidDir, "gradle/wrapper/gradle-wrapper.properties")
        val gradlew = File(effectiveAndroidDir, "gradlew")
        val manifest = File(effectiveAndroidDir, "app/src/main/AndroidManifest.xml")

        val hasGradleFiles = settingsKts.exists() || settingsGroovy.exists() ||
            appBuildKts.exists() || appBuildGroovy.exists() || rootBuildKts.exists() || rootBuildGroovy.exists()

        if (!hasGradleFiles && !pubspec.exists()) {
            return InspectedProject(
                projectDir = projectDir,
                projectType = ProjectType.UNSUPPORTED,
                projectName = projectDir.name,
                applicationId = "",
                buildSystem = "Unknown",
                gradleVersion = "",
                agpVersion = "",
                kotlinVersion = "",
                compileSdk = "",
                minSdk = "",
                targetSdk = "",
                hasGradleWrapper = false,
                hasSigningConfig = false,
                availableVariants = emptyList(),
                dependenciesSummary = "",
                suspiciousBuildScriptWarnings = emptyList(),
                unsupportedReason = "No Gradle Android files (settings.gradle / build.gradle / AndroidManifest.xml) or Flutter pubspec.yaml found."
            )
        }

        val appBuildText = when {
            appBuildKts.exists() -> appBuildKts.readText()
            appBuildGroovy.exists() -> appBuildGroovy.readText()
            else -> ""
        }
        val rootBuildText = when {
            rootBuildKts.exists() -> rootBuildKts.readText()
            rootBuildGroovy.exists() -> rootBuildGroovy.readText()
            else -> ""
        }
        val settingsText = when {
            settingsKts.exists() -> settingsKts.readText()
            settingsGroovy.exists() -> settingsGroovy.readText()
            else -> ""
        }
        val wrapperText = if (wrapperProps.exists()) wrapperProps.readText() else ""
        val manifestText = if (manifest.exists()) manifest.readText() else ""

        val hasKtFiles = File(effectiveAndroidDir, "app/src").walkTopDown().any { it.isFile && it.extension == "kt" }
        val hasJavaFiles = File(effectiveAndroidDir, "app/src").walkTopDown().any { it.isFile && it.extension == "java" }

        val type = when {
            pubspec.exists() && androidSubDir.exists() -> ProjectType.FLUTTER_ANDROID
            packageJson.exists() && androidSubDir.exists() -> ProjectType.REACT_NATIVE_ANDROID
            hasKtFiles -> ProjectType.NATIVE_ANDROID_KOTLIN
            hasJavaFiles -> ProjectType.NATIVE_ANDROID_JAVA
            hasGradleFiles -> ProjectType.GRADLE_ANDROID
            else -> ProjectType.UNSUPPORTED
        }

        val projName = Regex("""rootProject\.name\s*=\s*["']([^"']+)["']""").find(settingsText)?.groupValues?.get(1)
            ?: projectDir.name
        val appId = Regex("""applicationId\s*=?\s*["']([^"']+)["']""").find(appBuildText)?.groupValues?.get(1)
            ?: Regex("""namespace\s*=?\s*["']([^"']+)["']""").find(appBuildText)?.groupValues?.get(1)
            ?: Regex("""package\s*=\s*["']([^"']+)["']""").find(manifestText)?.groupValues?.get(1)
            ?: ""
        val gradleVer = Regex("""gradle-([0-9.]+)-(?:bin|all)\.zip""").find(wrapperText)?.groupValues?.get(1).orEmpty()
        val agpVer = Regex("""com\.android\.application["']?\s*(?:version\s*["']|[:=]\s*["']?)([0-9.]+)""")
            .find("$rootBuildText\n$appBuildText")?.groupValues?.get(1).orEmpty()
        val ktVer = Regex("""kotlin\.android["']?\s*(?:version\s*["']|[:=]\s*["']?)([0-9.]+)""")
            .find("$rootBuildText\n$appBuildText")?.groupValues?.get(1).orEmpty()
        val compileSdk = Regex("""compileSdk(?:Version)?\s*=?\s*(\d+)""").find(appBuildText)?.groupValues?.get(1).orEmpty()
        val minSdk = Regex("""minSdk(?:Version)?\s*=?\s*(\d+)""").find(appBuildText)?.groupValues?.get(1).orEmpty()
        val targetSdk = Regex("""targetSdk(?:Version)?\s*=?\s*(\d+)""").find(appBuildText)?.groupValues?.get(1).orEmpty()

        val hasSigning = appBuildText.contains("signingConfigs") && appBuildText.contains("storeFile")
        val deps = Regex("""implementation\s*\(?["']([^"']+)["']\)?""").findAll(appBuildText)
            .map { it.groupValues[1] }.take(8).toList()

        val warnings = mutableListOf<String>()
        val combinedBuildScripts = "$rootBuildText\n$appBuildText\n$settingsText"
        if (combinedBuildScripts.contains("Runtime.getRuntime") || combinedBuildScripts.contains("ProcessBuilder") ||
            combinedBuildScripts.contains("exec {") || combinedBuildScripts.contains("curl ")
        ) {
            warnings.add("Build script contains custom process execution (`exec` / `Runtime` / `curl`). Review before approving.")
        }

        return InspectedProject(
            projectDir = effectiveAndroidDir,
            projectType = type,
            projectName = projName,
            applicationId = appId,
            buildSystem = if (pubspec.exists()) "Flutter + Gradle" else "Gradle",
            gradleVersion = gradleVer,
            agpVersion = agpVer,
            kotlinVersion = ktVer,
            compileSdk = compileSdk,
            minSdk = minSdk,
            targetSdk = targetSdk,
            hasGradleWrapper = gradlew.exists(),
            hasSigningConfig = hasSigning,
            availableVariants = listOf("debug", "release"),
            dependenciesSummary = deps.joinToString(", "),
            suspiciousBuildScriptWarnings = warnings
        )
    }
}
