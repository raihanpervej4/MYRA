package com.raihanx.myra.devstudio.build

object BuildErrorAnalyzer {

    enum class ErrorCategory(val title: String) {
        GRADLE_VERSION("Gradle Version Incompatibility"),
        JAVA_MISMATCH("Java Version Mismatch"),
        SDK_MISSING("Missing Android SDK / Platform / Build Tools"),
        DEPENDENCY_FAILURE("Dependency Resolution Failure"),
        KOTLIN_COMPILE("Kotlin / Java Compilation Error"),
        MANIFEST_ERROR("AndroidManifest Merge Error"),
        RESOURCE_LINKING("AAPT2 Resource Linking Failure"),
        INSUFFICIENT_STORAGE("Insufficient Disk Space"),
        NETWORK_FAILURE("Network / Maven Repository Failure"),
        SIGNING_ERROR("Release Signing Configuration Error"),
        UNKNOWN("Build Failure")
    }

    data class AnalysisResult(
        val category: ErrorCategory,
        val headline: String,
        val likelyCause: String,
        val suggestedFix: String,
        val requiresUserApprovalForFileEdit: Boolean
    )

    fun analyze(rawOutput: String): AnalysisResult {
        val lower = rawOutput.lowercase()
        return when {
            lower.contains("no space left on device") || lower.contains("insufficient space") ->
                AnalysisResult(
                    ErrorCategory.INSUFFICIENT_STORAGE,
                    "Out of storage space during build",
                    "The device ran out of free internal storage.",
                    "Free up storage space and retry the build.",
                    false
                )
            lower.contains("sdk location not found") || lower.contains("android_home") ||
                lower.contains("failed to find target with hash string") || lower.contains("failed to find build tools") ->
                AnalysisResult(
                    ErrorCategory.SDK_MISSING,
                    "Android SDK or target platform missing",
                    "Termux ANDROID_HOME or the required compileSdk/build-tools package is missing.",
                    "Install the required Android SDK platform/build-tools in Termux or generate local.properties pointing to your SDK.",
                    true
                )
            lower.contains("unsupported class file major version") || lower.contains("requires java") ||
                lower.contains("jvm target") ->
                AnalysisResult(
                    ErrorCategory.JAVA_MISMATCH,
                    "Java / JDK version incompatibility",
                    "The project Gradle/AGP version does not match the active JDK in Termux.",
                    "Align compileOptions/kotlinOptions jvmTarget or install OpenJDK 17 in Termux.",
                    true
                )
            lower.contains("minimum supported gradle version") || lower.contains("gradle plugin") && lower.contains("compatible") ->
                AnalysisResult(
                    ErrorCategory.GRADLE_VERSION,
                    "Gradle wrapper / AGP mismatch",
                    "The Gradle wrapper version in gradle-wrapper.properties is incompatible with the Android Gradle Plugin.",
                    "Update distributionUrl in gradle-wrapper.properties to a compatible Gradle version.",
                    true
                )
            lower.contains("could not resolve") || lower.contains("could not get resource") ||
                lower.contains("unknownhostexception") || lower.contains("timed out") ->
                AnalysisResult(
                    ErrorCategory.NETWORK_FAILURE,
                    "Dependency download / network error",
                    "Gradle could not reach Google/Maven Central repositories.",
                    "Check internet connectivity in Termux and retry.",
                    false
                )
            lower.contains("signingconfig") || lower.contains("keystore") ->
                AnalysisResult(
                    ErrorCategory.SIGNING_ERROR,
                    "Release signing configuration error",
                    "Keystore file, alias, or signing configuration is missing or invalid.",
                    "Configure valid release signing credentials or build a Debug APK.",
                    false
                )
            lower.contains("manifest merger failed") ->
                AnalysisResult(
                    ErrorCategory.MANIFEST_ERROR,
                    "AndroidManifest merge error",
                    "Conflicting or missing attributes in AndroidManifest.xml.",
                    "Inspect AndroidManifest.xml and fix conflicting attributes.",
                    true
                )
            lower.contains("aapt") || lower.contains("resource") && lower.contains("not found") ->
                AnalysisResult(
                    ErrorCategory.RESOURCE_LINKING,
                    "Resource linking error",
                    "Missing or malformed XML resource in app/src/main/res.",
                    "Fix the referenced XML resource file.",
                    true
                )
            lower.contains("e: file://") || lower.contains("unresolved reference") || lower.contains("compilation error") ->
                AnalysisResult(
                    ErrorCategory.KOTLIN_COMPILE,
                    "Source compilation error",
                    "Kotlin/Java compiler reported syntax or type errors.",
                    "Inspect the failing source file and fix the compiler error (backup created before edits).",
                    true
                )
            else ->
                AnalysisResult(
                    ErrorCategory.UNKNOWN,
                    "Gradle build failed",
                    rawOutput.lines().lastOrNull { it.isNotBlank() }?.take(160) ?: "Unknown build error",
                    "Review build log in Termux Connector / Developer Studio.",
                    false
                )
        }
    }
}
