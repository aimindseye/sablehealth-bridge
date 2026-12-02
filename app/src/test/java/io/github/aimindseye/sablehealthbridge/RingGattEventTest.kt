package io.github.aimindseye.sablehealthbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import io.github.aimindseye.sablehealthbridge.core.RingHistoryProtocol
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothGatt
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SuppressLint("MissingPermission") // Synthetic Bluetooth stack; grant permission in setup.
class RingGattEventTest {
    private val app = RuntimeEnvironment.getApplication()
    private lateinit var device: BluetoothDevice

    @Before
    fun setup() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val adapter = requireNotNull(app.getSystemService(BluetoothManager::class.java).adapter)
        device = adapter.getRemoteDevice("02:00:00:00:00:08")
    }

    @Test
    fun callbackEventsRetainIdentityStatusAndCopiedPayload() =
        runBlocking {
            val callback = RingGattEvents()
            val gatt = device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
            val tx = BluetoothGattCharacteristic(RingContract.command, BluetoothGattCharacteristic.PROPERTY_WRITE, 0)
            val rx = BluetoothGattCharacteristic(RingContract.notify, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)
            val descriptor = BluetoothGattDescriptor(UUID.randomUUID(), BluetoothGattDescriptor.PERMISSION_WRITE)
            rx.addDescriptor(descriptor)
            callback.onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
            callback.onServicesDiscovered(gatt, BluetoothGatt.GATT_SUCCESS)
            callback.onDescriptorWrite(gatt, descriptor, BluetoothGatt.GATT_SUCCESS)
            callback.onCharacteristicWrite(gatt, tx, BluetoothGatt.GATT_SUCCESS)
            val payload = byteArrayOf(3, 90)
            callback.onCharacteristicChanged(gatt, rx, payload)
            callback.onCharacteristicRead(gatt, rx, payload, BluetoothGatt.GATT_SUCCESS)
            payload[1] = 1
            callback.onCharacteristicWrite(gatt, tx, BluetoothGatt.GATT_FAILURE)
            callback.onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)
            val events = withTimeout(5_000) { List(8) { callback.events.receive() } }
            check(events.all { it.connection === gatt })
            check(
                events.map { it.signal } ==
                    listOf(
                        Signal.CONNECTED,
                        Signal.SERVICES,
                        Signal.DESCRIPTOR,
                        Signal.WRITE,
                        Signal.NOTIFY,
                        Signal.READ,
                        Signal.FAILED,
                        Signal.FAILED,
                    ),
            )
            check(events[2].id == rx.uuid && events[3].id == tx.uuid)
            check(events[4].value.contentEquals(byteArrayOf(3, 90)))
            check(events[5].value.contentEquals(byteArrayOf(3, 90)))
            callback.events.cancel()
            gatt.close()
        }

    @Test
    fun closedAndUnexpectedConnectionsFailWithoutWriting() =
        runBlocking {
            val connection = RingGattConnection()
            connection.close()
            val link = RingGattConnection()
            val gatt = device.connectGatt(app, false, link.callback, BluetoothDevice.TRANSPORT_LE)
            link.attach(gatt)
            link.callback.onConnectionStateChange(gatt, BluetoothGatt.GATT_FAILURE, BluetoothProfile.STATE_DISCONNECTED)
            check(runCatching { link.ready() }.isFailure)
            link.close()
            check(Shadow.extract<ShadowBluetoothGatt>(gatt).isClosed)
        }

    @Test
    fun exchangeRequiresNotificationSubscriptionAndReturnsValidatedResponse() =
        runBlocking {
            val uart = Uart(RingContract.service, RingContract.command, RingContract.notify)
            val writeProperties =
                listOf(
                    BluetoothGattCharacteristic.PROPERTY_WRITE,
                    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                )
            for (property in writeProperties) {
                val fixture = connectedUart(uart, property)
                val (link, gatt, rx) = fixture
                val shadow = Shadow.extract<ShadowBluetoothGatt>(gatt)
                val request = RingHistoryProtocol.batteryRequest()
                try {
                    check(runCatching { link.exchange(uart, request, RingHistoryProtocol::battery) }.isFailure)
                    shadow.allowCharacteristicNotification(rx)
                    val pending =
                        async(start = CoroutineStart.UNDISPATCHED) {
                            withTimeout(5_000) { link.exchange(uart, request, RingHistoryProtocol::battery) }
                        }
                    val frame = ByteArray(16)
                    frame[0] = 3
                    frame[1] = 90
                    frame[15] = 93
                    link.callback.onCharacteristicChanged(gatt, rx, frame)
                    check(pending.await().percent == 90)
                    check(shadow.latestWrittenBytes.contentEquals(request))
                    check(link.revision() == "Unavailable")
                } finally {
                    link.close()
                }
                check(shadow.isClosed)
            }
        }

    private suspend fun connectedUart(
        uart: Uart,
        property: Int,
    ): Triple<RingGattConnection, BluetoothGatt, BluetoothGattCharacteristic> {
        val link = RingGattConnection()
        val gatt = device.connectGatt(app, false, link.callback, BluetoothDevice.TRANSPORT_LE)
        link.attach(gatt)
        val service = BluetoothGattService(uart.service, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val tx = BluetoothGattCharacteristic(uart.write, property, 0)
        val rx = BluetoothGattCharacteristic(uart.notify, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)
        val ccc = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        rx.addDescriptor(BluetoothGattDescriptor(ccc, BluetoothGattDescriptor.PERMISSION_WRITE))
        service.addCharacteristic(tx)
        service.addCharacteristic(rx)
        val shadow = Shadow.extract<ShadowBluetoothGatt>(gatt)
        shadow.addDiscoverableService(service)
        link.callback.onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        withTimeout(5_000) { link.ready() }
        return Triple(link, gatt, rx)
    }

    @Test
    fun forbiddenCommandsNeverEnterGattTransaction() =
        runBlocking {
            val port = AndroidRingPort(app, device)
            check(runCatching { port.command(byteArrayOf(0), RingHistoryProtocol::battery) }.isFailure)
            check(runCatching { port.big(byteArrayOf(0)) { it } }.isFailure)
        }
}
