package com.raihanx.myra.updater

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.raihanx.myra.databinding.DialogMyraUpdateBinding
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MyraUpdateDialogFragment : DialogFragment() {

    companion object {
        const val TAG = "MyraUpdateDialog"
        private const val ARG_VERSION_NAME = "v_name"
        private const val ARG_VERSION_CODE = "v_code"
        private const val ARG_TITLE = "title"
        private const val ARG_DESC = "desc"
        private const val ARG_NOTES = "notes"
        private const val ARG_APK_URL = "apk_url"
        private const val ARG_SHA256 = "sha256"
        private const val ARG_MANDATORY = "mandatory"
        private const val ARG_SIZE = "size"
        private const val ARG_CUR_NAME = "cur_name"
        private const val ARG_CUR_CODE = "cur_code"

        fun newInstance(
            metadata: UpdateMetadata,
            currentVersionName: String,
            currentVersionCode: Long
        ): MyraUpdateDialogFragment {
            return MyraUpdateDialogFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_VERSION_NAME, metadata.versionName)
                    putLong(ARG_VERSION_CODE, metadata.versionCode)
                    putString(ARG_TITLE, metadata.releaseTitle)
                    putString(ARG_DESC, metadata.releaseDescription)
                    putStringArrayList(ARG_NOTES, ArrayList(metadata.releaseNotes))
                    putString(ARG_APK_URL, metadata.apkUrl)
                    putString(ARG_SHA256, metadata.sha256)
                    putBoolean(ARG_MANDATORY, metadata.mandatory)
                    putLong(ARG_SIZE, metadata.apkSizeBytes)
                    putString(ARG_CUR_NAME, currentVersionName)
                    putLong(ARG_CUR_CODE, currentVersionCode)
                }
            }
        }
    }

    private var _binding: DialogMyraUpdateBinding? = null
    private val binding get() = _binding!!

    private var downloader: ApkDownloader? = null
    private var isDownloading = false
    private var downloadedApkFile: File? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        return super.onCreateDialog(savedInstanceState).apply {
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogMyraUpdateBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val args = requireArguments()
        val metadata = UpdateMetadata(
            versionName = args.getString(ARG_VERSION_NAME).orEmpty(),
            versionCode = args.getLong(ARG_VERSION_CODE, 1L),
            releaseTitle = args.getString(ARG_TITLE).orEmpty(),
            releaseDescription = args.getString(ARG_DESC).orEmpty(),
            releaseNotes = args.getStringArrayList(ARG_NOTES) ?: emptyList(),
            apkUrl = args.getString(ARG_APK_URL).orEmpty(),
            sha256 = args.getString(ARG_SHA256).orEmpty(),
            mandatory = args.getBoolean(ARG_MANDATORY, false),
            apkSizeBytes = args.getLong(ARG_SIZE, 0L)
        )
        val curName = args.getString(ARG_CUR_NAME).orEmpty()
        val curCode = args.getLong(ARG_CUR_CODE, 1L)

        isCancelable = !metadata.mandatory

        binding.tvUpdateTitle.text = metadata.releaseTitle.ifBlank { "A new version of MYRA is ready!" }
        binding.tvCurrentVersion.text = "v$curName ($curCode)"
        binding.tvNewVersion.text = "v${metadata.versionName} (${metadata.versionCode})"
        binding.tvUpdateSize.text = if (metadata.apkSizeBytes > 0) {
            formatSize(metadata.apkSizeBytes)
        } else {
            "Verified APK"
        }

        val notesText = buildString {
            if (metadata.releaseNotes.isNotEmpty()) {
                metadata.releaseNotes.forEach { appendLine("• $it") }
            } else if (metadata.releaseDescription.isNotBlank()) {
                append(metadata.releaseDescription)
            } else {
                append("Performance improvements, bug fixes, and latest features.")
            }
        }.trim()
        binding.tvReleaseNotes.text = notesText

        if (metadata.mandatory) {
            binding.btnUpdateLater.visibility = View.GONE
        }

        // Smooth entrance animation
        binding.updateDialogRoot.alpha = 0f
        binding.updateDialogRoot.scaleX = 0.88f
        binding.updateDialogRoot.scaleY = 0.88f
        binding.updateDialogRoot.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260)
            .setInterpolator(OvershootInterpolator(1.1f))
            .start()

        binding.btnUpdateLater.setOnClickListener {
            if (isDownloading) {
                downloader?.cancel()
                isDownloading = false
                UpdateNotificationHelper(requireContext()).cancelDownloadNotification()
                Toast.makeText(requireContext(), "Download cancelled", Toast.LENGTH_SHORT).show()
                dismissAllowingStateLoss()
            } else {
                GitHubUpdateChecker(requireContext()).markDismissedVersion(metadata.versionCode)
                dismissAllowingStateLoss()
            }
        }

        binding.btnUpdateNow.setOnClickListener {
            val readyApk = downloadedApkFile
            if (readyApk != null && readyApk.exists()) {
                launchApkInstall(readyApk)
                return@setOnClickListener
            }
            if (!isDownloading) {
                startDownloadAndVerify(metadata, curCode)
            }
        }
    }

    private fun startDownloadAndVerify(metadata: UpdateMetadata, curCode: Long) {
        val ctx = requireContext().applicationContext
        val verifier = ApkSecurityVerifier(ctx)
        val dl = ApkDownloader(ctx, verifier)
        downloader = dl
        val notif = UpdateNotificationHelper(ctx)

        isDownloading = true
        binding.layoutDownloadProgress.visibility = View.VISIBLE
        binding.btnUpdateNow.isEnabled = false
        binding.btnUpdateNow.text = "Downloading..."
        if (!metadata.mandatory) {
            binding.btnUpdateLater.visibility = View.VISIBLE
            binding.btnUpdateLater.text = "Cancel"
        }

        lifecycleScope.launch {
            val result = dl.downloadAndVerify(metadata, curCode) { down, total, pct ->
                val text = if (total > 0) {
                    "${formatSize(down)} / ${formatSize(total)} ($pct%)"
                } else {
                    "${formatSize(down)} downloaded..."
                }
                notif.showDownloadProgress(metadata.versionName, pct, text)
                if (_binding != null) {
                    requireActivity().runOnUiThread {
                        binding.progressDownload.progress = pct
                        binding.tvDownloadStatus.text = text
                    }
                }
            }

            isDownloading = false
            if (_binding == null) return@launch

            when (result) {
                is ApkDownloader.DownloadResult.Success -> {
                    downloadedApkFile = result.apkFile
                    notif.showDownloadCompleted(metadata.versionName, result.apkFile)
                    binding.progressDownload.progress = 100
                    binding.tvDownloadStatus.text = "Verified SHA-256 & signature. Ready to install!"
                    binding.btnUpdateNow.isEnabled = true
                    binding.btnUpdateNow.text = "Install Update"
                    launchApkInstall(result.apkFile)
                }
                is ApkDownloader.DownloadResult.Failed -> {
                    if (!result.cancelled) {
                        notif.showUpdateFailed(result.reason)
                    }
                    binding.tvDownloadStatus.text = result.reason
                    binding.btnUpdateNow.isEnabled = true
                    binding.btnUpdateNow.text = "Retry Update"
                    if (!metadata.mandatory) {
                        binding.btnUpdateLater.text = "Later"
                    }
                }
            }
        }
    }

    private fun launchApkInstall(apkFile: File) {
        val installer = ApkInstaller(requireContext())
        when (val outcome = installer.launchInstaller(apkFile)) {
            ApkInstaller.InstallOutcome.LaunchedInstaller -> {
                // Official Android installation screen opened cleanly.
            }
            ApkInstaller.InstallOutcome.NeedsInstallPermission -> {
                Toast.makeText(
                    requireContext(),
                    "Allow MYRA to install updates, then tap Install Update again.",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(installer.buildInstallPermissionIntent())
            }
            is ApkInstaller.InstallOutcome.Failed -> {
                Toast.makeText(requireContext(), outcome.reason, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun formatSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    override fun onDestroyView() {
        if (isDownloading) {
            downloader?.cancel()
        }
        super.onDestroyView()
        _binding = null
    }
}
