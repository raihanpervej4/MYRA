package com.raihanx.myra.devstudio.analyzer

import com.raihanx.myra.devstudio.termux.TermuxBridgeManager

object BuildPlanner {

    data class BuildPlan(
        val project: ProjectInspector.InspectedProject,
        val buildVariant: String,
        val steps: List<String>,
        val commands: List<String>,
        val canProceed: Boolean,
        val blockerReason: String = "",
        val requiresExplicitApproval: Boolean = true
    ) {
        fun formatForChat(env: TermuxBridgeManager.EnvironmentReport): String = buildString {
            appendLine("Project detected: ${project.projectType.displayName} (${project.projectName})")
            if (project.applicationId.isNotBlank()) appendLine("Application ID: ${project.applicationId}")
            appendLine("Build system: ${project.buildSystem} ${if (project.gradleVersion.isNotBlank()) "(Gradle ${project.gradleVersion})" else ""}")
            appendLine("Build variant: $buildVariant")
            appendLine("Java environment: ${env.javaInfo}")
            appendLine("Android SDK: ${env.androidSdkPath}")
            appendLine("Storage: ${env.availableStorageMb} MB free")
            if (project.suspiciousBuildScriptWarnings.isNotEmpty()) {
                appendLine("Security warnings:")
                project.suspiciousBuildScriptWarnings.forEach { appendLine("  ! $it") }
            }
            if (!canProceed) {
                appendLine("Blocker: $blockerReason")
            } else {
                appendLine("\nBuild plan:")
                steps.forEachIndexed { idx, s -> appendLine("${idx + 1}. $s") }
                appendLine("\nReply 'Approved' (or tap Approve & Build) to execute.")
            }
        }.trim()
    }

    fun createPlan(
        project: ProjectInspector.InspectedProject,
        env: TermuxBridgeManager.EnvironmentReport,
        releaseBuild: Boolean,
        trustedProject: Boolean = false
    ): BuildPlan {
        if (project.projectType == ProjectInspector.ProjectType.UNSUPPORTED) {
            return BuildPlan(
                project = project,
                buildVariant = "None",
                steps = emptyList(),
                commands = emptyList(),
                canProceed = false,
                blockerReason = project.unsupportedReason
            )
        }

        val variant = if (releaseBuild) "Release" else "Debug"
        if (releaseBuild && !project.hasSigningConfig) {
            return BuildPlan(
                project = project,
                buildVariant = variant,
                steps = emptyList(),
                commands = emptyList(),
                canProceed = false,
                blockerReason = "Release build requested, but no release signingConfigs/storeFile is configured in app/build.gradle(.kts). Configure release signing or run a Debug build instead."
            )
        }

        if (!env.authVerified) {
            return BuildPlan(
                project = project,
                buildVariant = variant,
                steps = emptyList(),
                commands = emptyList(),
                canProceed = false,
                blockerReason = "Termux is not connected yet. Open Settings → Connected Apps → Termux to connect first."
            )
        }

        if (!env.isBuildEnvironmentReady) {
            return BuildPlan(
                project = project,
                buildVariant = variant,
                steps = emptyList(),
                commands = emptyList(),
                canProceed = false,
                blockerReason = "Termux build environment is incomplete (Java=${env.javaInfo}, SDK=${env.androidSdkPath}, Free=${env.availableStorageMb}MB)."
            )
        }

        val commands = mutableListOf<String>()
        if (project.projectType == ProjectInspector.ProjectType.FLUTTER_ANDROID) {
            commands.add("flutter pub get")
            commands.add(if (releaseBuild) "flutter build apk --release" else "flutter build apk --debug")
        } else {
            val gradleBin = if (project.hasGradleWrapper) "./gradlew" else "gradle"
            if (project.hasGradleWrapper) {
                commands.add("chmod +x gradlew")
            }
            commands.add("$gradleBin --version")
            commands.add(if (releaseBuild) "$gradleBin assembleRelease --no-daemon" else "$gradleBin assembleDebug --no-daemon")
        }

        val steps = listOf(
            "Prepare isolated workspace (${project.projectDir.name})",
            "Validate project configuration (${project.projectType.displayName})",
            "Verify Java & Android SDK components",
            "Resolve project dependencies",
            "Run $variant build via Termux Connector",
            "Locate & validate generated APK output",
            "Return APK attachment to MYRA Chat"
        )

        return BuildPlan(
            project = project,
            buildVariant = variant,
            steps = steps,
            commands = commands,
            canProceed = true,
            requiresExplicitApproval = !trustedProject || project.suspiciousBuildScriptWarnings.isNotEmpty()
        )
    }
}
