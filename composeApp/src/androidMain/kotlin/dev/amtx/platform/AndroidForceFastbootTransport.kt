package dev.amtx.platform

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import dev.amtx.domain.MediaTekUsbIds
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.os.SystemClock

/** Dedicated CDC serial transport for the explicit preloader-to-Fastboot handshake. */
internal class AndroidForceFastbootTransport private constructor(
    private val connection: UsbDeviceConnection,
    private val control: UsbInterface,
    private val data: UsbInterface,
    private val input: android.hardware.usb.UsbEndpoint,
    private val output: android.hardware.usb.UsbEndpoint,
) : AutoCloseable {
    private var closed = false

    suspend fun enterFastboot(): String {
        val started = SystemClock.elapsedRealtime()
        val reply = ByteArray(8)
        while (SystemClock.elapsedRealtime() - started < HANDSHAKE_TIMEOUT_MS) {
            currentCoroutineContext().ensureActive()
            writeAll(REQUEST)
            var received = 0
            while (received < reply.size && SystemClock.elapsedRealtime() - started < HANDSHAKE_TIMEOUT_MS) {
                currentCoroutineContext().ensureActive()
                val remaining = (HANDSHAKE_TIMEOUT_MS - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(1)
                val read = connection.bulkTransfer(input, reply, received, reply.size - received, minOf(remaining, TRANSFER_TIMEOUT_MS.toLong()).toInt())
                if (read > 0) received += read
            }
            if (received == reply.size && reply.contentEquals(CONFIRM)) return "Preloader accepted FASTBOOT (READYTOO). Waiting for Fastboot USB enumeration."
            if (received == reply.size) reply.fill(0)
        }
        error("Preloader did not answer READYTOO before the 90-second deadline")
    }

    private fun writeAll(bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            check(!closed) { "Preloader USB connection is closed" }
            val sent = connection.bulkTransfer(output, bytes, offset, bytes.size - offset, TRANSFER_TIMEOUT_MS)
            check(sent > 0) { "Preloader serial write failed or the device disconnected" }
            offset += sent
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { connection.releaseInterface(data) }
        runCatching { connection.releaseInterface(control) }
        connection.close()
    }

    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 90_000L
        private const val TRANSFER_TIMEOUT_MS = 200
        private val REQUEST = "FASTBOOT".encodeToByteArray()
        private val CONFIRM = "READYTOO".encodeToByteArray()

        fun isPreloader(device: UsbDevice): Boolean = MediaTekUsbIds.protocolMode(device.vendorId, device.productId) == 1

        fun open(manager: UsbManager, device: UsbDevice): AndroidForceFastbootTransport {
            check(isPreloader(device)) { "Select a supported MediaTek preloader device" }
            check(manager.hasPermission(device)) { "Grant Android USB permission before opening the preloader serial interface" }
            val interfaces = (0 until device.interfaceCount).map(device::getInterface)
            val controls = interfaces.filter { it.interfaceClass == 0x02 && it.alternateSetting == 0 }
            check(controls.size == 1) { "Preloader device must expose one CDC serial control interface" }
            val control = controls.single()
            val dataCandidates = interfaces.filter { iface ->
                iface.interfaceClass == 0x0A && iface.alternateSetting == 0 &&
                    (0 until iface.endpointCount).any { iface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK && iface.getEndpoint(it).direction == UsbConstants.USB_DIR_IN } &&
                    (0 until iface.endpointCount).any { iface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK && iface.getEndpoint(it).direction == UsbConstants.USB_DIR_OUT }
            }
            check(dataCandidates.size == 1) { "Preloader device must expose one CDC serial data interface" }
            val data = dataCandidates.single()
            val endpoints = (0 until data.endpointCount).map(data::getEndpoint)
            val input = endpoints.single { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN }
            val output = endpoints.single { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_OUT }
            val connection = manager.openDevice(device) ?: error("Android could not open the preloader serial interface")
            var controlClaimed = false
            var dataClaimed = false
            try {
                controlClaimed = connection.claimInterface(control, true)
                check(controlClaimed) { "Could not claim preloader serial control interface" }
                dataClaimed = connection.claimInterface(data, true)
                check(dataClaimed) { "Could not claim preloader serial data interface" }
                val coding = byteArrayOf(0x00, 0xC2.toByte(), 0x01, 0, 0, 0, 8) // 115200, 8-N-1
                check(connection.controlTransfer(0x21, 0x20, 0, control.id, coding, coding.size, 1000) == coding.size) {
                    "Could not configure preloader serial at 115200 baud"
                }
                check(connection.controlTransfer(0x21, 0x22, 3, control.id, ByteArray(0), 0, 1000) == 0) {
                    "Could not configure preloader serial control lines"
                }
                return AndroidForceFastbootTransport(connection, control, data, input, output)
            } catch (failure: Throwable) {
                if (dataClaimed) runCatching { connection.releaseInterface(data) }
                if (controlClaimed) runCatching { connection.releaseInterface(control) }
                connection.close()
                throw failure
            }
        }
    }
}
