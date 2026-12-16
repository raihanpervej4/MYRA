package com.raihanx.myra.updater

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class ApkSecurityVerifier(private val context: Context) {

    data class VerificationResult(
        val valid: Boolean,
        val reason: String
    )

    fun verifyDownloadedApk(
        apkFile: File,
        expectedMetadata: UpdateMetadata,
        installedVersionCode: Long
    ): VerificationResult {
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() < 1024L) {
            return VerificationResult(false, "Downloaded APK file is missing or corrupted.")
        }

        // 1. Validate official repository source
        if (!UpdateMetadata.isTrustedGitHubUrl(expectedMetadata.apkUrl)) {
            return VerificationResult(false, "APK URL is not from official repository ${UpdateMetadata.GITHUB_OWNER}/${UpdateMetadata.GITHUB_REPO}.")
        }

        // 2. Verify SHA-256 checksum
        val actualSha = computeSha256(apkFile)
            ?: return VerificationResult(false, "Unable to compute APK SHA-256 checksum.")
        if (!actualSha.equals(expectedMetadata.sha256, ignoreCase = true)) {
            return VerificationResult(false, "APK SHA-256 checksum mismatch. File may be corrupted or tampered.")
        }

        // 3. Parse APK archive & validate packageName + versionCode
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo: PackageInfo = try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            }
        } catch (_: Exception) {
            null
        } ?: return VerificationResult(false, "Invalid or corrupted APK archive.")

        if (archiveInfo.packageName != context.packageName) {
            return VerificationResult(false, "Package ID mismatch (${archiveInfo.packageName} != ${context.packageName}).")
        }

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }
        if (archiveVersionCode <= installedVersionCode) {
            return VerificationResult(false, "Version downgrade blocked (archive=$archiveVersionCode <= installed=$installedVersionCode).")
        }
        if (archiveVersionCode != expectedMetadata.versionCode) {
            return VerificationResult(false, "APK versionCode ($archiveVersionCode) does not match release manifest (${expectedMetadata.versionCode}).")
        }

        // 4. Verify signing certificate matches installed MYRA app
        val installedSigners = getInstalledSignersSha256()
        val archiveSigners = extractArchiveSignersSha256(archiveInfo)
        if (installedSigners.isEmpty() || archiveSigners.isEmpty()) {
            return VerificationResult(false, "Unable to read signing certificates for verification.")
        }
        if (installedSigners.none { it in archiveSigners }) {
            return VerificationResult(false, "Signing certificate mismatch. Update rejected for security.")
        }

        return VerificationResult(true, "APK verified (SHA-256 & signing certificate matched).")
    }

    fun computeSha256(file: File): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            FileInputStream(file).use { input ->
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02X".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun getInstalledSignersSha256(): Set<String> {
        return try {
            val pm = context.packageManager
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                info.signingInfo?.apkContentsSigners.orEmpty()
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures.orEmpty()
            }
            sigs.map { sha256Hex(it.toByteArray()) }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun extractArchiveSignersSha256(info: PackageInfo): Set<String> {
        return try {
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners.orEmpty()
            } else {
                @Suppress("DEPRECATION")
                info.signatures.orEmpty()
            }
            sigs.map { sha256Hex(it.toByteArray()) }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02X".format(it) }
    }
}
