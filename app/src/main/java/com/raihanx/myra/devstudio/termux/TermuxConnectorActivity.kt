package com.raihanx.myra.devstudio.termux

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.databinding.ActivityTermuxConnectorBinding
import com.raihanx.myra.devstudio.ui.DeveloperStudioActivity
import com.raihanx.myra.util.ThemeManager
import kotlinx.coroutines.launch

class TermuxConnectorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTermuxConnectorBinding
    private val bridge by lazy { JarvisApp.instance.termuxBridgeManager }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityTermuxConnectorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.applyDynamicBackground(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.etWorkspacePath.setText(bridge.getConfiguredWorkspace())

        binding.btnConnectTermux.setOnClickListener { runConnectionTest() }
        binding.btnTestConnection.setOnClickListener { runConnectionTest() }
        binding.btnCheckEnvironment.setOnClickListener { runConnectionTest() }

        binding.btnCopySetupScript.setOnClickListener {
            bridge.copySetupScriptToClipboard()
            Toast.makeText(this, "Setup script copied. Paste it into Termux.", Toast.LENGTH_LONG).show()
            bridge.openTermuxApp()
        }

        binding.btnOpenBuildHistory.setOnClickListener {
            startActivity(Intent(this, DeveloperStudioActivity::class.java).apply {
                putExtra(DeveloperStudioActivity.EXTRA_INITIAL_TAB, DeveloperStudioActivity.TAB_HISTORY)
            })
        }

        binding.btnDisconnectTermux.setOnClickListener {
            bridge.disconnect()
            Toast.makeText(this, "Termux disconnected.", Toast.LENGTH_SHORT).show()
        }

        observeBridge()
    }

    private fun runConnectionTest() {
        val ws = binding.etWorkspacePath.text?.toString()?.trim().orEmpty()
        if (ws.isNotBlank()) bridge.setConfiguredWorkspace(ws)

        lifecycleScope.launch {
            val report = bridge.connectAndTestEnvironment()
            val msg = if (report.authVerified) {
                "Termux connected! Java: ${report.javaInfo}"
            } else {
                report.lastError
            }
            Toast.makeText(this@TermuxConnectorActivity, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun observeBridge() {
        lifecycleScope.launch {
            bridge.status.collect { st ->
                binding.tvTermuxConnectionStatus.text = st.label
            }
        }
        lifecycleScope.launch {
            bridge.environment.collect { env ->
                binding.tvEnvJava.text = "Java: ${env.javaInfo}"
                binding.tvEnvGradle.text = "Gradle: ${env.gradleInfo}"
                binding.tvEnvSdk.text = "Android SDK: ${env.androidSdkPath}"
                binding.tvEnvPackages.text = "Packages: ${env.installedPackagesSummary}"
                binding.tvEnvStorage.text = "Storage: ${env.availableStorageMb} MB free"
                if (env.lastError.isNotBlank()) {
                    binding.tvTermuxError.visibility = View.VISIBLE
                    binding.tvTermuxError.text = env.lastError
                } else {
                    binding.tvTermuxError.visibility = View.GONE
                }
            }
        }
    }
}
