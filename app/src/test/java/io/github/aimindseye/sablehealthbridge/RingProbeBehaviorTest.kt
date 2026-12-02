package io.github.aimindseye.sablehealthbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothDevice
import org.robolectric.shadows.ShadowBluetoothGatt
import org.robolectric.shadows.ShadowBluetoothLeScanner
import java.time.Duration

/** Exercises the production Activity with simulated advertisements and GATT callbacks, never real BLE. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SuppressLint("MissingPermission") // The synthetic app is granted both nearby-device permissions in setUp.
class RingProbeBehaviorTest {
    @get:Rule
    val compose = createAndroidComposeRule<RingProbeActivity>()

    private lateinit var fixture: ProbeFixture

    @Before
    fun setUp() {
        fixture = ProbeFixture(compose.activity, compose)
    }

    @Test
    fun scanRejectsOtherNamesAndDeduplicatesTheSameRing() {
        val callback = fixture.startScan()
        val ring = fixture.device(1)
        compose.runOnIdle {
            callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, fixture.advertisement(ring, "Other"))
            repeat(2) {
                callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, fixture.advertisement(ring))
            }
        }
        fixture.advance(12)
        fixture.status("ONE_CANDIDATE_REVIEW")
        check(fixture.scanner.scanCallbacks.isEmpty())
        check(fixture.connections(ring).isEmpty())
        compose.onNodeWithText("Inspect selected ring").assertIsEnabled()
        compose.runOnIdle {
            callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, fixture.advertisement(fixture.device(2)))
            callback.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
        }
        fixture.status("ONE_CANDIDATE_REVIEW")
    }

    @Test
    fun emptyAndAmbiguousScansNeverConnect() {
        val first = fixture.startScan()
        compose.runOnIdle {
            val unrelated = fixture.advertisement(fixture.device(1), "Other")
            first.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, unrelated)
        }
        fixture.advance(12)
        fixture.status("NOT_FOUND")
        check(fixture.scanner.scanCallbacks.isEmpty())
        compose.onNodeWithText("Inspect selected ring").assertIsNotEnabled()
        val second = fixture.startScan()
        compose.runOnIdle {
            for (id in 1..2) {
                second.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, fixture.advertisement(fixture.device(id)))
            }
        }
        fixture.status("AMBIGUOUS_RING")
        fixture.advance(12)
        fixture.status("AMBIGUOUS_RING")
        check(fixture.scanner.scanCallbacks.isEmpty())
        compose.onNodeWithText("Inspect selected ring").assertIsNotEnabled()
    }

    @Test
    fun disabledBluetoothDoesNotStartScan() {
        val manager = requireNotNull(compose.activity.getSystemService(BluetoothManager::class.java))
        val scanner = fixture.scanner
        compose.runOnIdle {
            shadowOf(requireNotNull(manager.adapter)).setState(BluetoothAdapter.STATE_OFF)
        }
        compose.onNodeWithText("Find R02_F103").performClick()
        fixture.status("BLUETOOTH_UNAVAILABLE")
        check(scanner.scanCallbacks.isEmpty())
        compose.onNodeWithText("Inspect selected ring").assertIsNotEnabled()
    }

    @Test
    fun scanFailureStopsCallbacksAndAllowsRetry() {
        val callback = fixture.startScan()
        compose.runOnIdle { callback.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR) }
        fixture.status("SCAN_FAILED")
        fixture.advance(12)
        fixture.status("SCAN_FAILED")
        check(fixture.scanner.scanCallbacks.isEmpty())
        fixture.startScan()
        fixture.advance(12)
        fixture.status("NOT_FOUND")
    }

    @Test
    fun compatibleAndIncompatibleServicesCloseTheConnection() {
        for (compatible in listOf(true, false)) {
            val ring = fixture.device(if (compatible) 1 else 2)
            val gatt = fixture.connect(ring)
            val shadow = Shadow.extract<ShadowBluetoothGatt>(gatt)
            val callback = shadow.gattCallback
            compose.runOnIdle {
                shadow.addDiscoverableService(fixture.service(compatible))
                callback.onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
            }
            val expected = if (compatible) "GATT_CONTRACT_MATCH" else "GATT_CONTRACT_UNVERIFIED"
            fixture.status(expected)
            check(shadow.isClosed)
            if (compatible) {
                compose.onNodeWithText("Register selected ring").assertIsEnabled()
            } else {
                compose.onNodeWithText("Register selected ring").assertDoesNotExist()
            }
            compose.runOnIdle {
                callback.onServicesDiscovered(gatt, BluetoothGatt.GATT_SUCCESS)
                callback.onConnectionStateChange(gatt, BluetoothGatt.GATT_FAILURE, BluetoothProfile.STATE_DISCONNECTED)
            }
            fixture.advance(15)
            fixture.status(expected)
        }
    }

    @Test
    fun disconnectedUndiscoverableAndTimedOutConnectionsAreClosed() {
        val first = fixture.connect(fixture.device(1))
        val firstShadow = Shadow.extract<ShadowBluetoothGatt>(first)
        compose.runOnIdle {
            firstShadow.gattCallback.onConnectionStateChange(
                first,
                BluetoothGatt.GATT_FAILURE,
                BluetoothProfile.STATE_DISCONNECTED,
            )
        }
        fixture.status("CONNECTION_FAILED")
        check(firstShadow.isClosed)
        val second = fixture.connect(fixture.device(2))
        val secondShadow = Shadow.extract<ShadowBluetoothGatt>(second)
        compose.runOnIdle {
            secondShadow.gattCallback.onConnectionStateChange(
                second,
                BluetoothGatt.GATT_SUCCESS,
                BluetoothProfile.STATE_CONNECTED,
            )
        }
        fixture.status("DISCOVERY_FAILED")
        check(secondShadow.isClosed)
        val third = fixture.connect(fixture.device(3))
        fixture.advance(15)
        fixture.status("CONNECTION_TIMEOUT")
        check(Shadow.extract<ShadowBluetoothGatt>(third).isClosed)
    }

    @Test
    fun revokedConnectPermissionInvalidatesTheCandidate() {
        fixture.select(fixture.device(1))
        compose.runOnIdle {
            shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        }
        compose.onNodeWithText("Inspect selected ring").performClick()
        fixture.status("PERMISSIONS_DENIED")
        compose.onNodeWithText("Inspect selected ring").assertIsNotEnabled()
        check(fixture.connections(fixture.device(1)).isEmpty())
    }

    @Test
    fun registrationRejectsChangedRingAndRevokedPermission() {
        val registry = RingRegistry(compose.activity)
        compose.runOnIdle {
            registry.forget()
            registry.register("02:00:00:00:00:02")
        }
        fixture.select(fixture.device(1))
        compose.onNodeWithText("Register selected ring").performClick()
        fixture.status("REGISTRATION_NOT_CONFIRMED")
        check(registry.get()?.address == "02:00:00:00:00:02")
        compose.runOnIdle {
            shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        }
        compose.onNodeWithText("Register selected ring").performClick()
        fixture.status("PERMISSIONS_DENIED")
        compose.onNodeWithText("Register selected ring").assertDoesNotExist()
        check(registry.get()?.address == "02:00:00:00:00:02")
        registry.forget()
    }

    @Test
    fun explicitRegistrationPersistsAndStartsHistoryWithoutGattConnection() {
        val activity = compose.activity
        val registry = RingRegistry(activity)
        compose.runOnIdle { registry.forget() }
        val ring = fixture.device(1)
        fixture.select(ring)
        compose.onNodeWithText("Register selected ring").performClick()
        check(registry.get()?.address == "02:00:00:00:00:01")
        val intent = shadowOf(activity).nextStartedActivity
        check(intent?.component?.className == RingHistoryActivity::class.java.name)
        check(fixture.connections(ring).isEmpty())
        registry.forget()
    }

    @Test
    fun inspectedRingCanBeRegisteredAndOpensHistory() {
        val activity = compose.activity
        val registry = RingRegistry(activity)
        compose.runOnIdle { registry.forget() }
        val ring = fixture.device(1)
        val gatt = fixture.connect(ring)
        val shadow = Shadow.extract<ShadowBluetoothGatt>(gatt)
        compose.runOnIdle {
            shadow.addDiscoverableService(fixture.service(true))
            shadow.gattCallback.onConnectionStateChange(
                gatt,
                BluetoothGatt.GATT_SUCCESS,
                BluetoothProfile.STATE_CONNECTED,
            )
        }
        fixture.status("GATT_CONTRACT_MATCH")
        compose.onNodeWithText("Register selected ring").performClick()
        check(registry.get()?.address == "02:00:00:00:00:01")
        check(shadowOf(activity).nextStartedActivity?.component?.className == RingHistoryActivity::class.java.name)
        check(shadow.isClosed)
        registry.forget()
    }

    @Test
    fun stoppingActivityClosesThePendingConnection() {
        val gatt = fixture.connect(fixture.device(1))
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        check(Shadow.extract<ShadowBluetoothGatt>(gatt).isClosed)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        fixture.status("READY")
        compose.onNodeWithText("Inspect selected ring").assertIsNotEnabled()
    }
}

@SuppressLint("MissingPermission") // All calls are to Robolectric's synthetic Bluetooth stack.
private class ProbeFixture(
    activity: RingProbeActivity,
    private val compose: ComposeTestRule,
) {
    private val adapter: BluetoothAdapter =
        requireNotNull(requireNotNull(activity.getSystemService(BluetoothManager::class.java)).adapter)

    init {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
    }

    val scanner: ShadowBluetoothLeScanner
        get() = Shadow.extract(requireNotNull(adapter.bluetoothLeScanner))

    fun device(id: Int): BluetoothDevice = adapter.getRemoteDevice("02:00:00:00:00:0$id")

    fun connections(device: BluetoothDevice): List<BluetoothGatt> {
        val shadow = Shadow.extract<ShadowBluetoothDevice>(device)
        return shadow.bluetoothGatts
    }

    fun advance(seconds: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
    }

    @Suppress("DEPRECATION") // Legacy public constructor is supported by the API 34 test sandbox.
    fun advertisement(
        device: BluetoothDevice,
        name: String = RingContract.ADVERTISED_NAME,
    ): ScanResult {
        val payload = name.toByteArray(Charsets.UTF_8)
        val bytes = byteArrayOf((payload.size + 1).toByte(), 0x09) + payload + byteArrayOf(0)
        // The framework parser is hidden in the public SDK; reflection is confined to the synthetic JVM test.
        val parse = ScanRecord::class.java.getDeclaredMethod("parseFromBytes", ByteArray::class.java)
        val record = parse.invoke(null, bytes) as ScanRecord
        return ScanResult(device, record, -45, 1L)
    }

    fun service(compatible: Boolean): BluetoothGattService {
        val result = BluetoothGattService(RingContract.service, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        result.addCharacteristic(
            BluetoothGattCharacteristic(RingContract.command, BluetoothGattCharacteristic.PROPERTY_WRITE, 0),
        )
        if (compatible) {
            result.addCharacteristic(
                BluetoothGattCharacteristic(RingContract.notify, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0),
            )
        }
        return result
    }

    fun status(value: String) {
        compose.onNodeWithText("Ring probe: $value").assertIsDisplayed()
    }

    fun startScan(): ScanCallback {
        compose.onNodeWithText("Find R02_F103").assertIsEnabled().performClick()
        status("SCANNING")
        return scanner.scanCallbacks.single()
    }

    fun select(ring: BluetoothDevice) {
        val callback = startScan()
        compose.runOnIdle {
            callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, advertisement(ring))
        }
        advance(12)
        status("ONE_CANDIDATE_REVIEW")
    }

    fun connect(ring: BluetoothDevice): BluetoothGatt {
        select(ring)
        compose.onNodeWithText("Inspect selected ring").assertIsEnabled().performClick()
        status("CONNECTING")
        return connections(ring).single()
    }
}
