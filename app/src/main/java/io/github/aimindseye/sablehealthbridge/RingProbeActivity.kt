package io.github.aimindseye.sablehealthbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val SCAN_MILLIS = 12_000L
private const val CONNECT_MILLIS = 15_000L

/** Owner-triggered foreground capability probe. No characteristic writes, pairing or history imports. */
class RingProbeActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var status by mutableStateOf("READY")
    private var candidate by mutableStateOf<BluetoothDevice?>(null)
    private var scanning by mutableStateOf(false)
    private var connecting by mutableStateOf(false)
    private var callback: ScanCallback? = null
    private var gatt: BluetoothGatt? = null
    private val manager get() = getSystemService(BluetoothManager::class.java)
    private val permission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            status = if (granted()) "PERMISSIONS_GRANTED" else "PERMISSIONS_DENIED"
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = BridgeUiPreferences(getSharedPreferences("sbr_ui", MODE_PRIVATE))
        setContent {
            BridgeTheme(ui.appearance) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("COLMI R02 · Device probe", style = MaterialTheme.typography.titleLarge)
                        Text("Pause Gadgetbridge ring synchronization first. No firmware, pairing or history changes.")
                        Text("Ring probe: $status")
                        Button(
                            onClick = ::scan,
                            enabled = !scanning && !connecting,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Find R02_F103")
                        }
                        Button(
                            onClick = ::connect,
                            enabled = candidate != null && !scanning && !connecting,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Inspect selected ring") }
                        Button(onClick = { finish() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
                        if (candidate != null && !scanning && !connecting) {
                            TextButton(onClick = ::registerCandidate, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Register selected ring")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun granted(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // checked before each entry; revocation handled as a failed probe
    private fun scan() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            status = "ANDROID_12_REQUIRED"
            return
        }
        if (!granted()) {
            permission.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
            return
        }
        startScan()
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        stopProbe()
        val found = linkedSetOf<BluetoothDevice>()
        val receiver =
            object : ScanCallback() {
                override fun onScanResult(
                    callbackType: Int,
                    result: ScanResult,
                ) {
                    runOnUiThread {
                        if (callback === this && result.scanRecord?.deviceName == RingContract.ADVERTISED_NAME) {
                            found.add(result.device)
                            if (found.size > 1) {
                                stopScan()
                                status = "AMBIGUOUS_RING"
                            }
                        }
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    runOnUiThread {
                        if (callback === this) {
                            stopScan()
                            status = "SCAN_FAILED"
                        }
                    }
                }
            }
        try {
            val scanner = manager?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
            if (scanner == null) {
                status = "BLUETOOTH_UNAVAILABLE"
                return
            }
            callback = receiver
            scanning = true
            status = "SCANNING"
            scanner.startScan(
                listOf(ScanFilter.Builder().setDeviceName(RingContract.ADVERTISED_NAME).build()),
                ScanSettings.Builder().build(),
                receiver,
            )
            handler.postDelayed({
                if (callback === receiver) {
                    stopScan()
                    candidate = found.singleOrNull()
                    status = if (candidate == null) "NOT_FOUND" else "ONE_CANDIDATE_REVIEW"
                }
            }, SCAN_MILLIS)
        } catch (_: RuntimeException) {
            stopProbe()
            status = "SCAN_FAILED"
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        val old = callback
        callback = null
        scanning = false
        if (old != null) runCatching { manager?.adapter?.bluetoothLeScanner?.stopScan(old) }
    }

    @SuppressLint("MissingPermission")
    private fun connect() {
        val device = candidate ?: return
        if (!granted()) {
            stopProbe()
            status = "PERMISSIONS_DENIED"
            return
        }
        candidate = null
        connecting = true
        status = "CONNECTING"
        val receiver =
            object : BluetoothGattCallback() {
                override fun onConnectionStateChange(
                    connection: BluetoothGatt,
                    result: Int,
                    state: Int,
                ) {
                    runOnUiThread {
                        if (gatt === connection) {
                            if (result == BluetoothGatt.GATT_SUCCESS && state == BluetoothProfile.STATE_CONNECTED) {
                                if (!runCatching { connection.discoverServices() }.getOrDefault(false)) {
                                    complete("DISCOVERY_FAILED")
                                }
                            } else {
                                complete("CONNECTION_FAILED")
                            }
                        }
                    }
                }

                override fun onServicesDiscovered(
                    connection: BluetoothGatt,
                    result: Int,
                ) {
                    runOnUiThread {
                        if (gatt === connection) {
                            val service = connection.getService(RingContract.service)
                            val write = service?.getCharacteristic(RingContract.command)?.properties ?: 0
                            val notify = service?.getCharacteristic(RingContract.notify)?.properties ?: 0
                            val compatible =
                                RingContract.compatible(
                                    service != null,
                                    write and
                                        (
                                            BluetoothGattCharacteristic.PROPERTY_WRITE or
                                                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
                                        ) != 0,
                                    notify and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0,
                                )
                            if (result == BluetoothGatt.GATT_SUCCESS && compatible) {
                                complete("GATT_CONTRACT_MATCH")
                                candidate = device
                            } else {
                                complete("GATT_CONTRACT_UNVERIFIED")
                            }
                        }
                    }
                }
            }
        try {
            gatt = device.connectGatt(this, false, receiver, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) complete("CONNECTION_FAILED")
            val active = gatt
            handler.postDelayed({
                if (active != null && gatt === active) complete("CONNECTION_TIMEOUT")
            }, CONNECT_MILLIS)
        } catch (_: RuntimeException) {
            complete("CONNECTION_FAILED")
        }
    }

    @SuppressLint("MissingPermission") // Recheck permission; do not persist an ambiguous or stale scan.
    private fun registerCandidate() {
        val selected = candidate ?: return
        if (!granted()) {
            stopProbe()
            status = "PERMISSIONS_DENIED"
            return
        }
        runCatching { RingRegistry(this).register(selected.address) }
            .onSuccess {
                stopProbe()
                startActivity(Intent(this, RingHistoryActivity::class.java))
            }.onFailure { status = "REGISTRATION_NOT_CONFIRMED" }
    }

    private fun complete(label: String) {
        stopProbe()
        status = label
    }

    @SuppressLint("MissingPermission")
    private fun stopProbe() {
        handler.removeCallbacksAndMessages(null)
        stopScan()
        candidate = null
        val old = gatt
        gatt = null
        connecting = false
        if (old != null) {
            runCatching { old.disconnect() }
            runCatching { old.close() }
        }
    }

    override fun onStop() {
        stopProbe()
        status = "READY"
        super.onStop()
    }
}
