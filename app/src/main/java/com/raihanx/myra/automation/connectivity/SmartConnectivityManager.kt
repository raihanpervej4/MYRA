package com.raihanx.myra.automation.connectivity

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.raihanx.myra.util.ActivityLauncherHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Real hardware-backed Smart Connectivity Manager for Bluetooth and Wi-Fi.
 * Respects Android 10+ (API 29+) and Android 12+ (API 31+) permission & OS restrictions,
 * opens official Settings panels when direct toggling is restricted, verifies real state,
 * and cleans up receivers cleanly to avoid battery drain.
 *
 * Created by Raihan Sir.
 */
class SmartConnectivityManager(private val context: Context) {

    data class ConnectivitySnapshot(
        val bluetoothAvailable: Boolean = false,
        val bluetoothEnabled: Boolean = false,
        val bluetoothPermissionGranted: Boolean = false,
        val connectedBluetoothDevice: String = "None",
        val pairedDevices: List<String> = emptyList(),
        val wifiEnabled: Boolean = false,
        val connectedWifiSsid: String = "Not connected",
        val availableWifiNetworks: List<String> = emptyList(),
        val locationOrNearbyPermissionGranted: Boolean = false
    )

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _snapshot = MutableStateFlow(ConnectivitySnapshot())
    val snapshot: StateFlow<ConnectivitySnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var a2dpProxy: BluetoothProfile? = null
    @Volatile
    private var headsetProxy: BluetoothProfile? = null
    private var btScanReceiver: BroadcastReceiver? = null
    private val discoveredDeviceNames = linkedSetOf<String>()

    init {
        bindBluetoothProfiles()
        refreshState()
    }

    fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasBluetoothScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasWifiScanPermission(): Boolean {
        val fineLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            fineLoc || ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            fineLoc
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshState(): ConnectivitySnapshot {
        val adapter = bluetoothAdapter
        val btAvail = adapter != null
        val btPerm = hasBluetoothConnectPermission()
        val btEnabled = try {
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }

        val pairedList = mutableListOf<String>()
        var connectedAudio = "None"
        if (btEnabled && btPerm && adapter != null) {
            val connectedFromProfiles = mutableListOf<BluetoothDevice>()
            runCatching { a2dpProxy?.connectedDevices?.let { connectedFromProfiles.addAll(it) } }
            runCatching { headsetProxy?.connectedDevices?.let { connectedFromProfiles.addAll(it) } }
            runCatching {
                bluetoothManager?.getConnectedDevices(BluetoothProfile.GATT)?.let { connectedFromProfiles.addAll(it) }
            }
            val audioNames = connectedFromProfiles.mapNotNull { dev ->
                runCatching { dev.name?.takeIf { it.isNotBlank() } }.getOrNull()
            }.distinct()
            if (audioNames.isNotEmpty()) {
                connectedAudio = audioNames.joinToString(", ")
            } else {
                // Fallback: inspect bonded device reflection isConnected() ONLY for already-bonded devices
                runCatching {
                    adapter.bondedDevices?.forEach { dev ->
                        val name = dev.name
                        if (!name.isNullOrBlank()) pairedList.add(name)
                        val connected = runCatching {
                            dev.javaClass.getMethod("isConnected").invoke(dev) as? Boolean ?: false
                        }.getOrDefault(false)
                        if (connected && connectedAudio == "None") {
                            connectedAudio = name ?: "Connected Bluetooth Device"
                        }
                    }
                }
            }
            if (pairedList.isEmpty()) {
                runCatching {
                    adapter.bondedDevices?.forEach { dev ->
                        dev.name?.takeIf { it.isNotBlank() }?.let { pairedList.add(it) }
                    }
                }
            }
        }

        val wifiEnabled = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)
        val wifiPerm = hasWifiScanPermission()
        val ssid = resolveConnectedWifiSsid(wifiEnabled, wifiPerm)
        val availableWifi = if (wifiEnabled && wifiPerm) {
            runCatching {
                wifiManager?.scanResults
                    ?.mapNotNull { it.SSID?.takeIf { s -> s.isNotBlank() } }
                    ?.distinct()
                    ?.take(12)
                    ?: emptyList()
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val next = ConnectivitySnapshot(
            bluetoothAvailable = btAvail,
            bluetoothEnabled = btEnabled,
            bluetoothPermissionGranted = btPerm,
            connectedBluetoothDevice = connectedAudio,
            pairedDevices = pairedList.distinct(),
            wifiEnabled = wifiEnabled,
            connectedWifiSsid = ssid,
            availableWifiNetworks = availableWifi,
            locationOrNearbyPermissionGranted = wifiPerm
        )
        _snapshot.value = next
        return next
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun resolveConnectedWifiSsid(wifiEnabled: Boolean, hasLocPerm: Boolean): String {
        if (!wifiEnabled) return "Wi-Fi is OFF"
        val isWifiTransport = runCatching {
            val active = connectivityManager?.activeNetwork
            val caps = connectivityManager?.getNetworkCapabilities(active)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.getOrDefault(false)

        if (!isWifiTransport) return "Not connected"
        if (!hasLocPerm) return "Connected (grant Location permission for SSID)"

        val raw = runCatching { wifiManager?.connectionInfo?.ssid }.getOrNull().orEmpty()
        val cleaned = raw.trim('"')
        return when {
            cleaned.isBlank() || cleaned == "<unknown ssid>" -> "Connected (SSID hidden by OS)"
            else -> cleaned
        }
    }

    @SuppressLint("MissingPermission")
    fun setBluetoothEnabled(enable: Boolean): String {
        val adapter = bluetoothAdapter ?: return "Raihan Sir, is device par Bluetooth hardware available nahi hai."
        if (!hasBluetoothConnectPermission()) {
            openBluetoothSettings()
            return "Bluetooth permission granted nahi hai, isliye main Bluetooth settings khol rahi hoon."
        }
        val current = adapter.isEnabled
        if (current == enable) {
            return if (enable) "Raihan Sir, Bluetooth pehle se ON hai." else "Raihan Sir, Bluetooth pehle se OFF hai."
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+ prohibits apps from directly calling adapter.enable()/disable()
            if (enable) {
                ActivityLauncherHelper.startActivitySafely(
                    context,
                    Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "Android 13+ restriction ki wajah se direct Bluetooth toggle allowed nahi hai — confirmation dialog khol diya hai, Raihan Sir."
            } else {
                openBluetoothSettings()
                "Android security policy ki wajah se Bluetooth settings khol rahi hoon taaki aap Bluetooth OFF confirm kar sakein."
            }
        } else {
            @Suppress("DEPRECATION")
            val ok = if (enable) adapter.enable() else adapter.disable()
            refreshState()
            if (ok) {
                if (enable) "Ji Raihan Sir, Bluetooth on kar diya hai." else "Ji Raihan Sir, Bluetooth off kar diya hai."
            } else {
                openBluetoothSettings()
                "System ne direct toggle allow nahi kiya, isliye Bluetooth settings open kar rahi hoon."
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectBluetoothDevice(deviceHint: String): String {
        val adapter = bluetoothAdapter ?: return "Is device par Bluetooth available nahi hai."
        if (!hasBluetoothConnectPermission()) {
            openBluetoothSettings()
            return "Bluetooth connect permission missing hai. Main Bluetooth settings khol rahi hoon."
        }
        if (!adapter.isEnabled) {
            openBluetoothSettings()
            return "Bluetooth abhi OFF hai, Raihan Sir. Pehle Bluetooth settings se ON karein."
        }

        val cleanHint = deviceHint.trim().lowercase(Locale.ROOT)
        val bonded = runCatching { adapter.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
        if (bonded.isEmpty()) {
            openBluetoothSettings()
            return "Koi paired Bluetooth device nahi mila, Raihan Sir. Pairing ke liye Bluetooth settings khol rahi hoon."
        }

        val audioKeywords = listOf("headphone", "earbud", "buds", "airpod", "boat", "jbl", "sony", "oneplus", "realme", "neckband", "pod", "audio", "speaker")
        val target = when {
            cleanHint.isBlank() || cleanHint.contains("headphone") || cleanHint.contains("earbud") ->
                bonded.firstOrNull { d -> audioKeywords.any { k -> d.name.orEmpty().lowercase().contains(k) } } ?: bonded.first()
            else ->
                bonded.firstOrNull { d -> d.name.orEmpty().lowercase().contains(cleanHint) }
        }

        if (target == null) {
            val availableNames = bonded.mapNotNull { it.name }.joinToString(", ")
            return "Paired devices ($availableNames) mein \"$deviceHint\" nahi mila, Raihan Sir."
        }

        val deviceName = target.name ?: "Bluetooth Device"
        // Attempt authorized profile connect via bound A2DP/Headset proxy if available
        val alreadyConnected = runCatching {
            a2dpProxy?.connectedDevices?.any { it.address == target.address } == true ||
                headsetProxy?.connectedDevices?.any { it.address == target.address } == true
        }.getOrDefault(false)

        if (alreadyConnected) {
            refreshState()
            return "Raihan Sir, aapke $deviceName pehle se connected hain."
        }

        val a2dpAttempt = runCatching {
            val proxy = a2dpProxy ?: return@runCatching false
            val m = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java)
            m.invoke(proxy, target) as? Boolean ?: false
        }.getOrDefault(false)

        refreshState()
        return if (a2dpAttempt) {
            "Ji Raihan Sir, aapke $deviceName connect karne ki koshish kar rahi hoon. Audio connection verify ho raha hai."
        } else {
            openBluetoothSettings()
            "Ji Raihan Sir, aapke $deviceName connect karne ke liye Bluetooth settings open kar rahi hoon taaki aap connection confirm kar sakein."
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnectBluetoothDevice(deviceHint: String): String {
        val state = refreshState()
        if (!state.bluetoothEnabled) return "Bluetooth pehle se OFF hai, Raihan Sir."
        openBluetoothSettings()
        return "Connected device (${state.connectedBluetoothDevice}) disconnect karne ke liye Bluetooth settings khol rahi hoon, Raihan Sir."
    }

    @SuppressLint("MissingPermission")
    fun getConnectedBluetoothSummary(): String {
        val s = refreshState()
        return when {
            !s.bluetoothAvailable -> "Bluetooth hardware is device par available nahi hai."
            !s.bluetoothPermissionGranted -> "Connected device check karne ke liye Bluetooth permission zaroori hai."
            !s.bluetoothEnabled -> "Bluetooth abhi OFF hai, koi device connected nahi hai."
            s.connectedBluetoothDevice == "None" -> "Bluetooth ON hai, par abhi koi device connected nahi hai. Paired devices: ${s.pairedDevices.ifEmpty { listOf("None") }.joinToString(", ")}."
            else -> "Raihan Sir, abhi '${s.connectedBluetoothDevice}' connected hai."
        }
    }

    @SuppressLint("MissingPermission")
    fun scanBluetoothDevices(): String {
        val adapter = bluetoothAdapter ?: return "Bluetooth hardware available nahi hai."
        if (!hasBluetoothScanPermission() || !hasBluetoothConnectPermission()) {
            openBluetoothSettings()
            return "Bluetooth scan permission missing hai. Bluetooth settings khol rahi hoon."
        }
        if (!adapter.isEnabled) {
            return setBluetoothEnabled(true)
        }

        discoveredDeviceNames.clear()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == BluetoothDevice.ACTION_FOUND) {
                    @Suppress("DEPRECATION")
                    val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    runCatching {
                        device?.name?.takeIf { it.isNotBlank() }?.let { discoveredDeviceNames.add(it) }
                    }
                }
            }
        }
        unregisterScanReceiverSafely()
        btScanReceiver = receiver
        context.registerReceiver(receiver, IntentFilter(BluetoothDevice.ACTION_FOUND))
        runCatching {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
            adapter.startDiscovery()
        }

        val state = refreshState()
        val pairedMsg = if (state.pairedDevices.isNotEmpty()) {
            "Paired devices: ${state.pairedDevices.joinToString(", ")}."
        } else {
            "Koi paired device nahi mila."
        }
        return "Bluetooth scan start kar diya hai, Raihan Sir. $pairedMsg"
    }

    @Suppress("DEPRECATION")
    fun setWifiEnabled(enable: Boolean): String {
        val wm = wifiManager ?: return "Wi-Fi hardware available nahi hai."
        val isOn = runCatching { wm.isWifiEnabled }.getOrDefault(false)
        if (isOn == enable) {
            return if (enable) "Raihan Sir, Wi-Fi pehle se ON hai." else "Raihan Sir, Wi-Fi pehle se OFF hai."
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10 (API 29) and higher forbid apps from toggling Wi-Fi directly
            openWifiPanelOrSettings()
            if (enable) {
                "Android 10+ restriction ki wajah se Wi-Fi direct ON nahi kar sakte — Wi-Fi panel khol diya hai, please toggle confirm karein, Raihan Sir."
            } else {
                "Android 10+ restriction ki wajah se Wi-Fi panel khol rahi hoon taaki aap Wi-Fi OFF confirm kar sakein, Raihan Sir."
            }
        } else {
            val ok = wm.setWifiEnabled(enable)
            refreshState()
            if (ok) {
                if (enable) "Ji Raihan Sir, Wi-Fi on kar diya hai." else "Ji Raihan Sir, Wi-Fi off kar diya hai."
            } else {
                openWifiPanelOrSettings()
                "Direct Wi-Fi toggle fail hua, Wi-Fi settings open kar rahi hoon."
            }
        }
    }

    fun getConnectedWifiSummary(): String {
        val s = refreshState()
        return if (!s.wifiEnabled) {
            "Raihan Sir, Wi-Fi abhi OFF hai."
        } else {
            "Connected Wi-Fi status: ${s.connectedWifiSsid}."
        }
    }

    fun showAvailableWifiNetworks(): String {
        val s = refreshState()
        if (!s.wifiEnabled) {
            openWifiPanelOrSettings()
            return "Wi-Fi abhi OFF hai. Wi-Fi settings panel open kar rahi hoon, Raihan Sir."
        }
        if (!s.locationOrNearbyPermissionGranted) {
            openWifiPanelOrSettings()
            return "Nearby Wi-Fi list dekhne ke liye Location/Nearby Wi-Fi permission zaroori hai; Android Wi-Fi picker khol diya hai."
        }
        val list = s.availableWifiNetworks
        return if (list.isEmpty()) {
            openWifiPanelOrSettings()
            "Abhi background scan cache khali hai; Android Wi-Fi list open kar rahi hoon taaki aap network select kar sakein."
        } else {
            "Available Wi-Fi networks: ${list.joinToString(", ")}. Network select karne ke liye Wi-Fi settings open kar rahi hoon."
                .also { openWifiPanelOrSettings() }
        }
    }

    fun connectToWifiHint(networkHint: String): String {
        val s = refreshState()
        openWifiPanelOrSettings()
        val match = if (networkHint.isNotBlank()) {
            s.availableWifiNetworks.firstOrNull { it.contains(networkHint, ignoreCase = true) }
        } else null
        return if (match != null) {
            "Network '$match' available hai! Android 10+ security rules ki wajah se Wi-Fi panel khol diya hai — wahan se '$match' par tap karke connect confirm karein, Raihan Sir."
        } else {
            "Android security rules ke hisaab se Wi-Fi network switch karne ke liye system Wi-Fi panel khol diya hai, Raihan Sir."
        }
    }

    fun openBluetoothSettings(): String {
        ActivityLauncherHelper.startActivitySafely(
            context,
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return "Bluetooth settings open kar rahi hoon, Raihan Sir."
    }

    fun openWifiPanelOrSettings(): String {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityLauncherHelper.startActivitySafely(context, intent)
        return "Wi-Fi settings open kar rahi hoon, Raihan Sir."
    }

    private fun bindBluetoothProfiles() {
        val adapter = bluetoothAdapter ?: return
        runCatching {
            adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                    if (profile == BluetoothProfile.A2DP) a2dpProxy = proxy
                    if (profile == BluetoothProfile.HEADSET) headsetProxy = proxy
                    refreshState()
                }
                override fun onServiceDisconnected(profile: Int) {
                    if (profile == BluetoothProfile.A2DP) a2dpProxy = null
                    if (profile == BluetoothProfile.HEADSET) headsetProxy = null
                    refreshState()
                }
            }, BluetoothProfile.A2DP)
            adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                    headsetProxy = proxy
                    refreshState()
                }
                override fun onServiceDisconnected(profile: Int) {
                    headsetProxy = null
                    refreshState()
                }
            }, BluetoothProfile.HEADSET)
        }
    }

    private fun unregisterScanReceiverSafely() {
        btScanReceiver?.let {
            runCatching { context.unregisterReceiver(it) }
            btScanReceiver = null
        }
    }

    fun cleanup() {
        unregisterScanReceiverSafely()
        runCatching {
            if (hasBluetoothScanPermission() && bluetoothAdapter?.isDiscovering == true) {
                bluetoothAdapter?.cancelDiscovery()
            }
        }
        a2dpProxy?.let { runCatching { bluetoothAdapter?.closeProfileProxy(BluetoothProfile.A2DP, it) } }
        headsetProxy?.let { runCatching { bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        a2dpProxy = null
        headsetProxy = null
    }
}
