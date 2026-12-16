package com.raihanx.myra.devstudio.zip

import android.content.Context
import android.net.Uri
import android.os.StatFs
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class ZipProjectReceiver(
    private val context: Context,
    private val projectsRoot: File
) {
    sealed class ExtractionResult {
        data class Success(
            val projectDir: File,
            val zipSha256: String,
            val extractedFileCount: Int,
            val isDuplicateOfExisting: File?
        ) : ExtractionResult()

        data class Failed(val reason: String, val isZipSlipBlocked: Boolean = false) : ExtractionResult()
    }

    companion object {
        private const val MAX_ENTRY_BYTES = 80L * 1024L * 1024L
        private const val MAX_TOTAL_BYTES = 500L * 1024L * 1024L
        private const val MIN_FREE_MB = 150L

        fun extractStreamSafely(
            inputStream: InputStream,
            destRoot: File,
            zipSha256: String = "",
            duplicateOf: File? = null
        ): ExtractionResult {
            destRoot.mkdirs()
            val canonicalRoot = destRoot.canonicalPath
            var totalBytes = 0L
            var fileCount = 0
            val buffer = ByteArray(16 * 1024)

            return try {
                ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (isSuspiciousEntryName(name)) {
                            destRoot.deleteRecursively()
                            return ExtractionResult.Failed(
                                "Blocked unsafe ZIP path traversal entry: '$name'",
                                isZipSlipBlocked = true
                            )
                        }

                        val outFile = File(destRoot, name)
                        val canonicalDest = outFile.canonicalPath
                        if (canonicalDest != canonicalRoot && !canonicalDest.startsWith("$canonicalRoot${File.separator}")) {
                            destRoot.deleteRecursively()
                            return ExtractionResult.Failed(
                                "Blocked ZIP Slip attempt targeting '$name'",
                                isZipSlipBlocked = true
                            )
                        }

                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            var entryBytes = 0L
                            FileOutputStream(outFile).use { fos ->
                                var read: Int
                                while (zis.read(buffer).also { read = it } != -1) {
                                    entryBytes += read
                                    totalBytes += read
                                    if (entryBytes > MAX_ENTRY_BYTES || totalBytes > MAX_TOTAL_BYTES) {
                                        destRoot.deleteRecursively()
                                        return ExtractionResult.Failed("ZIP exceeds safe extraction size limit.")
                                    }
                                    fos.write(buffer, 0, read)
                                }
                            }
                            fileCount++
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }

                if (fileCount == 0) {
                    destRoot.deleteRecursively()
                    return ExtractionResult.Failed("Corrupted or empty ZIP archive (0 files extracted).")
                }

                // Unwrap single nested wrapper folder if all project files live inside one top directory
                val effectiveRoot = unwrapSingleTopFolderIfProject(destRoot)
                if (zipSha256.isNotBlank()) {
                    File(effectiveRoot, ".myra_zip_sha256").writeText(zipSha256)
                }
                ExtractionResult.Success(effectiveRoot, zipSha256, fileCount, duplicateOf)
            } catch (e: Exception) {
                destRoot.deleteRecursively()
                ExtractionResult.Failed("Corrupted or invalid ZIP archive: ${e.message}")
            }
        }

        private fun isSuspiciousEntryName(name: String): Boolean {
            if (name.isBlank()) return true
            val norm = name.replace('\\', '/')
            if (norm.startsWith("/") || norm.contains("../") || norm == ".." || norm.contains("\u0000")) return true
            return false
        }

        private fun unwrapSingleTopFolderIfProject(root: File): File {
            val children = root.listFiles()?.filter { !it.name.startsWith("__MACOSX") }.orEmpty()
            if (children.size == 1 && children[0].isDirectory) {
                return children[0]
            }
            return root
        }

        fun findExistingByZipSha(base: File, sha: String): File? {
            return base.listFiles()?.firstOrNull { dir ->
                val marker = File(dir, ".myra_zip_sha256")
                if (marker.exists() && marker.readText().trim() == sha) return@firstOrNull true
                dir.listFiles()?.any { sub ->
                    sub.isDirectory && File(sub, ".myra_zip_sha256").let { it.exists() && it.readText().trim() == sha }
                } == true
            }
        }
    }

    fun extractFromUri(uri: Uri): ExtractionResult {
        val projectsBase = projectsRoot.apply { mkdirs() }
        if (availableMb(projectsBase) < MIN_FREE_MB) {
            return ExtractionResult.Failed("Insufficient storage space (need at least ${MIN_FREE_MB} MB free).")
        }

        val sha = computeUriSha256(uri)
            ?: return ExtractionResult.Failed("Unable to read ZIP file stream.")

        // Detect duplicate project ZIP without overwriting existing projects
        val duplicateDir = findExistingByZipSha(projectsBase, sha)
        val projectDir = allocateNextProjectDir(projectsBase)

        return try {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                extractStreamSafely(raw, projectDir, sha, duplicateDir)
            } ?: ExtractionResult.Failed("Could not open selected ZIP file.")
        } catch (e: Exception) {
            projectDir.deleteRecursively()
            ExtractionResult.Failed("ZIP extraction failed: ${e.message}")
        }
    }

    fun extractStreamSafely(
        inputStream: InputStream,
        destRoot: File,
        zipSha256: String = "",
        duplicateOf: File? = null
    ): ExtractionResult = Companion.extractStreamSafely(inputStream, destRoot, zipSha256, duplicateOf)

    private fun allocateNextProjectDir(base: File): File {
        var idx = 1
        while (true) {
            val candidate = File(base, String.format("project_%03d", idx))
            if (!candidate.exists()) return candidate
            idx++
        }
    }

    private fun findExistingByZipSha(base: File, sha: String): File? =
        Companion.findExistingByZipSha(base, sha)

    private fun computeUriSha256(uri: Uri): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            context.contentResolver.openInputStream(uri)?.use { input ->
                var read: Int
                while (input.read(buf).also { read = it } != -1) {
                    md.update(buf, 0, read)
                }
            } ?: return null
            md.digest().joinToString("") { "%02X".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun availableMb(dir: File): Long {
        return try {
            val stat = StatFs(dir.absolutePath)
            (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
        } catch (_: Exception) {
            0L
        }
    }
}
