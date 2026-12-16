package com.raihanx.myra.connectors

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.R
import com.raihanx.myra.databinding.ActivityConnectorsHubBinding
import com.raihanx.myra.databinding.ItemConnectorCardBinding
import com.raihanx.myra.util.ThemeManager
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Universal Connectors Hub UI supporting Communication, Productivity, AI Services,
 * Cloud Services, Developer Tools, and Entertainment integrations.
 *
 * Created by Raihan Sir.
 */
class ConnectorsHubActivity : AppCompatActivity() {

    private lateinit var binding: ActivityConnectorsHubBinding
    private val manager by lazy { JarvisApp.instance.universalConnectorsManager }

    private var selectedCategory = ConnectorCategory.ALL
    private var latestStates: List<ConnectorRuntimeState> = emptyList()

    private val adapter = ConnectorsAdapter(
        onConnect = { handleConnectClick(it) },
        onDisconnect = { handleDisconnectClick(it) },
        onConfigure = { showConfigureDialog(it) },
        onPermissions = { manager.openConnectorPermissions(it.definition.id) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityConnectorsHubBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.applyDynamicBackground(binding.root)

        binding.btnBackConnectors.setOnClickListener { finish() }
        binding.rvConnectors.layoutManager = LinearLayoutManager(this)
        binding.rvConnectors.adapter = adapter

        buildCategoryTabs()
        lifecycleScope.launch {
            manager.states.collectLatest { list ->
                latestStates = list
                val activeCount = list.count { it.isConnected }
                binding.tvConnectorsSummary.text =
                    "$activeCount / ${list.size} Active • OAuth 2.0 & AES-256 KeyStore Vault"
                renderFilteredList()
            }
        }
        handleOAuthIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        manager.refreshAllStates()
    }

    private fun handleOAuthIntent(incoming: Intent?) {
        val data = incoming?.data ?: return
        if (data.scheme == "com.raihanx.myra" && data.host == "oauth2redirect") {
            lifecycleScope.launch {
                val (_, msg) = manager.handleOAuthRedirectUri(data)
                Toast.makeText(this@ConnectorsHubActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun buildCategoryTabs() {
        binding.layoutConnectorCategories.removeAllViews()
        ConnectorCategory.values().forEach { cat ->
            val btn = MaterialButton(this).apply {
                text = cat.label
                isAllCaps = false
                textSize = 11.5f
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (36 * resources.displayMetrics.density).toInt()
                ).apply { marginEnd = (6 * resources.displayMetrics.density).toInt() }
                layoutParams = lp
                setOnClickListener {
                    selectedCategory = cat
                    renderFilteredList()
                }
            }
            binding.layoutConnectorCategories.addView(btn)
        }
    }

    private fun renderFilteredList() {
        val list = if (selectedCategory == ConnectorCategory.ALL) {
            latestStates
        } else {
            latestStates.filter { it.definition.category == selectedCategory }
        }
        adapter.submitList(list)
    }

    private fun handleConnectClick(state: ConnectorRuntimeState) {
        val def = state.definition
        when (def.authType) {
            ConnectorAuthType.APP_INTENT -> {
                val (ok, msg) = manager.connectAppIntentConnector(def.id)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                if (!ok && def.targetPackage != null) {
                    manager.openConnectorPermissions(def.id)
                }
            }
            ConnectorAuthType.OAUTH2_PKCE -> {
                val clientId = manager.getSavedClientId(def.id)
                if (clientId.isBlank()) {
                    showConfigureDialog(state)
                } else {
                    val (_, msg) = manager.launchOAuthFlow(def.id, clientId)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
            ConnectorAuthType.API_TOKEN -> showConfigureDialog(state)
        }
    }

    private fun handleDisconnectClick(state: ConnectorRuntimeState) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Disconnect ${state.definition.name}?")
            .setMessage("Remove stored encrypted tokens/authorization for ${state.definition.name}?")
            .setPositiveButton("Disconnect") { _, _ ->
                manager.disconnectConnector(state.definition.id)
                Toast.makeText(this, "${state.definition.name} disconnected.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showConfigureDialog(state: ConnectorRuntimeState) {
        val def = state.definition
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (18 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val etClientId = EditText(this).apply {
            hint = "${def.name} OAuth Client ID"
            setText(manager.getSavedClientId(def.id))
        }
        val etToken = EditText(this).apply {
            hint = if (def.authType == ConnectorAuthType.OAUTH2_PKCE) {
                "Optional Personal Access Token fallback (${manager.getSavedTokenMask(def.id)})"
            } else {
                "Enter ${def.name} API Key / Token (${manager.getSavedTokenMask(def.id)})"
            }
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

        if (def.authType == ConnectorAuthType.OAUTH2_PKCE) {
            container.addView(etClientId)
        }
        if (def.authType == ConnectorAuthType.API_TOKEN || def.id == "github") {
            container.addView(etToken)
        }

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle("Configure ${def.name}")
            .setMessage("${def.description}\nRedirect URI: ${UniversalConnectorsManager.OAUTH_REDIRECT_URI}")

        if (def.authType == ConnectorAuthType.APP_INTENT) {
            builder.setMessage("${def.description}\nPackage: ${def.targetPackage}\nManage Android permissions below.")
                .setPositiveButton("Enable") { _, _ ->
                    val (_, msg) = manager.connectAppIntentConnector(def.id)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                .setNeutralButton("Permissions") { _, _ ->
                    manager.openConnectorPermissions(def.id)
                }
        } else {
            builder.setView(container)
                .setPositiveButton(if (def.authType == ConnectorAuthType.API_TOKEN) "Verify & Save" else "Start OAuth 2.0") { _, _ ->
                    val tokenVal = etToken.text?.toString()?.trim().orEmpty()
                    val cidVal = etClientId.text?.toString()?.trim().orEmpty()
                    if (tokenVal.isNotBlank()) {
                        lifecycleScope.launch {
                            val (ok, msg) = manager.verifyAndSaveApiToken(def.id, tokenVal)
                            Toast.makeText(this@ConnectorsHubActivity, if (ok) msg else "Failed: $msg", Toast.LENGTH_LONG).show()
                        }
                    } else if (def.authType == ConnectorAuthType.OAUTH2_PKCE) {
                        val (_, msg) = manager.launchOAuthFlow(def.id, cidVal)
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, "Enter valid credentials first.", Toast.LENGTH_SHORT).show()
                    }
                }
        }

        builder.setNegativeButton("Cancel", null).show()
    }

    private class ConnectorsAdapter(
        private val onConnect: (ConnectorRuntimeState) -> Unit,
        private val onDisconnect: (ConnectorRuntimeState) -> Unit,
        private val onConfigure: (ConnectorRuntimeState) -> Unit,
        private val onPermissions: (ConnectorRuntimeState) -> Unit
    ) : ListAdapter<ConnectorRuntimeState, ConnectorsAdapter.VH>(Diff) {

        object Diff : DiffUtil.ItemCallback<ConnectorRuntimeState>() {
            override fun areItemsTheSame(a: ConnectorRuntimeState, b: ConnectorRuntimeState) =
                a.definition.id == b.definition.id
            override fun areContentsTheSame(a: ConnectorRuntimeState, b: ConnectorRuntimeState) = a == b
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemConnectorCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

        inner class VH(private val b: ItemConnectorCardBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: ConnectorRuntimeState) {
                b.ivConnectorLogo.setImageResource(item.definition.logoRes)
                b.tvConnectorName.text = item.definition.name
                b.tvConnectorCategory.text = item.definition.category.label
                b.tvConnectorDetail.text = item.detailText

                b.tvConnectorStatusBadge.text = item.statusText
                if (item.isConnected) {
                    b.tvConnectorStatusBadge.setBackgroundResource(R.drawable.bg_myra_badge_green)
                    b.tvConnectorStatusBadge.setTextColor(Color.parseColor("#065F46"))
                } else {
                    b.tvConnectorStatusBadge.setBackgroundResource(R.drawable.bg_myra_badge_pink)
                    b.tvConnectorStatusBadge.setTextColor(Color.parseColor("#9D174D"))
                }

                if (item.lastError.isNotBlank()) {
                    b.tvConnectorError.visibility = View.VISIBLE
                    b.tvConnectorError.text = "Last error: ${item.lastError}"
                } else {
                    b.tvConnectorError.visibility = View.GONE
                }

                b.btnConnectorDisconnect.isEnabled = item.isConnected
                b.btnConnectorPrimary.setOnClickListener { onConnect(item) }
                b.btnConnectorDisconnect.setOnClickListener { onDisconnect(item) }
                b.btnConnectorConfigure.setOnClickListener { onConfigure(item) }
                b.btnConnectorPermissions.setOnClickListener { onPermissions(item) }
            }
        }
    }
}
