package io.github.aimindseye.sablehealthbridge

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.aimindseye.sablehealthbridge.core.M8ParityProtocol
import io.github.aimindseye.sablehealthbridge.core.RingBigData
import io.github.aimindseye.sablehealthbridge.core.RingHistoryProtocol
import io.github.aimindseye.sablehealthbridge.core.ringBigRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

private val dataUart = UUID.fromString("de5bf728-d711-4e47-af26-65e3012a5dc7")
private val dataWrite = UUID.fromString("de5bf72a-d711-4e47-af26-65e3012a5dc7")
private val dataNotify = UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")
private val ccc = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
private val info = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")
private val firmware = UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb")
private const val GATT_TIMEOUT = 20_000L
private const val MAX_EVENTS = 128
private const val UNSIGNED_BYTE_MASK = 0xff
private const val BATTERY_COMMAND = 0x03
private const val STEPS_COMMAND = 0x43
private const val PULSE_COMMAND = 0x15
private const val HR_SETTINGS_COMMAND = 0x16
private const val HRV_HISTORY_COMMAND = 0x39
private const val EPOCH_BYTE_COUNT = 4
private const val BITS_PER_BYTE = 8

internal fun allowedRingCommand(request: ByteArray): Boolean =
    runCatching {
        val command = request.first().toInt() and UNSIGNED_BYTE_MASK
        val b = RingHistoryProtocol.checked(request, command)
        val expected =
            when (command) {
                BATTERY_COMMAND -> RingHistoryProtocol.batteryRequest()
                STEPS_COMMAND -> RingHistoryProtocol.stepsRequest(b[1])
                PULSE_COMMAND -> {
                    val epoch = (0 until EPOCH_BYTE_COUNT).sumOf { b[it + 1].toLong() shl (BITS_PER_BYTE * it) }
                    RingHistoryProtocol.pulseRequest(epoch)
                }
                HR_SETTINGS_COMMAND -> M8ParityProtocol.settingsRequest()
                HRV_HISTORY_COMMAND -> M8ParityProtocol.hrvRequest()
                else -> byteArrayOf()
            }
        request.contentEquals(expected)
    }.getOrDefault(false)

internal data class Uart(
    val service: UUID,
    val write: UUID,
    val notify: UUID,
)

/** Every query owns one connection. No persistent connection, retries, pairing or setting writes. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@SuppressLint("MissingPermission") // Caller checks permissions; platform revocation fails the transaction.
internal class AndroidRingPort(
    private val context: Context,
    private val device: BluetoothDevice,
) : RingReadPort {
    override suspend fun <T : Any> command(
        request: ByteArray,
        decode: (ByteArray) -> T?,
    ): T {
        require(allowedRingCommand(request))
        val uart = Uart(RingContract.service, RingContract.command, RingContract.notify)
        return transaction { it.exchange(uart, request, decode) }
    }

    override suspend fun <T : Any> big(
        request: ByteArray,
        decode: (ByteArray) -> T?,
    ): T {
        require(RingBigData.entries.any { request.contentEquals(ringBigRequest(it)) })
        return transaction { it.exchange(Uart(dataUart, dataWrite, dataNotify), request, decode) }
    }

    override suspend fun revision(): String = transaction { it.revision() }

    private suspend fun <T : Any> transaction(block: suspend (RingGattConnection) -> T): T =
        withContext(Dispatchers.Main.immediate) {
            val link = RingGattConnection()
            try {
                checkNotNull(
                    withTimeoutOrNull(GATT_TIMEOUT) {
                        val connection = device.connectGatt(context, false, link.callback, BluetoothDevice.TRANSPORT_LE)
                        link.attach(checkNotNull(connection))
                        link.ready()
                        block(link)
                    },
                ) { "Ring request timed out" }
            } finally {
                link.close()
            }
        }
}

internal enum class Signal {
    CONNECTED,
    SERVICES,
    DESCRIPTOR,
    WRITE,
    NOTIFY,
    READ,
    FAILED,
}

internal data class RingEvent(
    val connection: BluetoothGatt,
    val signal: Signal,
    val id: UUID? = null,
    val value: ByteArray = byteArrayOf(),
)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@SuppressLint("MissingPermission")
internal class RingGattEvents : BluetoothGattCallback() {
    val events = Channel<RingEvent>(MAX_EVENTS)

    private fun send(event: RingEvent) {
        if (events.trySend(event).isFailure) events.close(IllegalStateException("Ring callback queue unavailable"))
    }

    private fun result(
        gatt: BluetoothGatt,
        status: Int,
        signal: Signal,
        id: UUID? = null,
        value: ByteArray = byteArrayOf(),
    ) {
        send(RingEvent(gatt, if (status == BluetoothGatt.GATT_SUCCESS) signal else Signal.FAILED, id, value.copyOf()))
    }

    override fun onConnectionStateChange(
        gatt: BluetoothGatt,
        status: Int,
        newState: Int,
    ) {
        val signal = if (newState == BluetoothProfile.STATE_CONNECTED) Signal.CONNECTED else Signal.FAILED
        result(gatt, status, signal)
    }

    override fun onServicesDiscovered(
        gatt: BluetoothGatt,
        status: Int,
    ) = result(gatt, status, Signal.SERVICES)

    override fun onDescriptorWrite(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        status: Int,
    ) = result(gatt, status, Signal.DESCRIPTOR, descriptor.characteristic.uuid)

    override fun onCharacteristicWrite(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
    ) = result(gatt, status, Signal.WRITE, characteristic.uuid)

    override fun onCharacteristicChanged(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) = result(gatt, BluetoothGatt.GATT_SUCCESS, Signal.NOTIFY, characteristic.uuid, value)

    override fun onCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        status: Int,
    ) = result(gatt, status, Signal.READ, characteristic.uuid, value)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@SuppressLint("MissingPermission")
internal class RingGattConnection {
    val callback = RingGattEvents()
    private lateinit var gatt: BluetoothGatt

    fun attach(connection: BluetoothGatt) {
        gatt = connection
    }

    private suspend fun next(): RingEvent {
        val event = callback.events.receive()
        check(event.connection === gatt && event.signal != Signal.FAILED)
        return event
    }

    private suspend fun expect(
        signal: Signal,
        id: UUID? = null,
    ): RingEvent {
        val event = next()
        check(event.signal == signal && event.id == id)
        return event
    }

    suspend fun ready() {
        expect(Signal.CONNECTED)
        check(gatt.discoverServices())
        expect(Signal.SERVICES)
    }

    suspend fun revision(): String {
        val characteristic = gatt.getService(info)?.getCharacteristic(firmware) ?: return "Unavailable"
        check(gatt.readCharacteristic(characteristic))
        val value = expect(Signal.READ, firmware).value.toString(Charsets.UTF_8).trimEnd('\u0000')
        return value.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,40}")) } ?: "Unverified"
    }

    suspend fun <T : Any> exchange(
        uart: Uart,
        request: ByteArray,
        decode: (ByteArray) -> T?,
    ): T {
        val service = checkNotNull(gatt.getService(uart.service))
        val tx = checkNotNull(service.getCharacteristic(uart.write))
        val rx = checkNotNull(service.getCharacteristic(uart.notify))
        subscribe(rx)
        val kind =
            if (tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                check(tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }
        check(gatt.writeCharacteristic(tx, request, kind) == BluetoothStatusCodes.SUCCESS)
        return responses(uart, decode)
    }

    private suspend fun subscribe(rx: BluetoothGattCharacteristic) {
        check(rx.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
        check(gatt.setCharacteristicNotification(rx, true))
        val descriptor = checkNotNull(rx.getDescriptor(ccc))
        val status = gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        check(status == BluetoothStatusCodes.SUCCESS)
        expect(Signal.DESCRIPTOR, rx.uuid)
    }

    private suspend fun <T : Any> responses(
        uart: Uart,
        decode: (ByteArray) -> T?,
    ): T {
        var complete: T? = null
        var written = false
        repeat(MAX_EVENTS) {
            val event = next()
            when {
                event.signal == Signal.WRITE && event.id == uart.write && !written -> written = true
                event.signal == Signal.NOTIFY && event.id == uart.notify && complete == null -> {
                    complete = decode(event.value)
                }
                else -> error("Unexpected ring callback")
            }
            if (written && complete != null) return checkNotNull(complete)
        }
        error("Ring response limit reached")
    }

    fun close() {
        callback.events.cancel()
        if (::gatt.isInitialized) {
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
    }
}
