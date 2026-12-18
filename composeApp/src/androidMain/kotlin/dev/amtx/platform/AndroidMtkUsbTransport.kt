package dev.amtx.platform

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager

/** Permission-gated bulk/control callbacks used synchronously by the local Rust engine. */
internal class AndroidMtkUsbTransport private constructor(
    private val connection: UsbDeviceConnection,
    private val bulkInterface: UsbInterface,
    private val controlInterface: UsbInterface?,
    private val input: UsbEndpoint,
    private val output: UsbEndpoint,
) : AutoCloseable {
    private var closed = false

    /** Native receive requests must end at USB packet boundaries. */
    fun getReadPacketSize(): Int = input.maxPacketSize

    @Synchronized
    fun readBulk(buffer: ByteArray, timeoutMs: Int): Int {
        validateTransfer(buffer, timeoutMs)
        return connection.bulkTransfer(input, buffer, buffer.size, timeoutMs)
    }

    @Synchronized
    fun writeBulk(buffer: ByteArray, timeoutMs: Int): Int {
        validateTransfer(buffer, timeoutMs)
        return connection.bulkTransfer(output, buffer, buffer.size, timeoutMs)
    }

    @Synchronized
    fun control(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray, timeoutMs: Int): Int {
        check(!closed) { "MediaTek USB connection is closed" }
        require(data.size <= 65535 && timeoutMs in 1..MAX_TIMEOUT_MS) { "MediaTek USB control transfer exceeds its limit" }
        require(requestType in 0..255 && request in 0..255 && value in 0..65535 && index in 0..65535) {
            "Invalid MediaTek USB control request"
        }
        return connection.controlTransfer(requestType, request, value, index, data, data.size, timeoutMs)
    }

    private fun validateTransfer(buffer: ByteArray, timeoutMs: Int) {
        check(!closed) { "MediaTek USB connection is closed" }
        require(buffer.size in 1..MAX_TRANSFER_BYTES) { "MediaTek USB transfer exceeds its limit" }
        require(timeoutMs in 1..MAX_TIMEOUT_MS) { "MediaTek USB timeout must be bounded" }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try {
            runCatching { connection.releaseInterface(bulkInterface) }
            controlInterface?.let { runCatching { connection.releaseInterface(it) } }
        } finally {
            connection.close()
        }
    }

    companion object {
        private const val MAX_TRANSFER_BYTES = 16 * 1024
        private const val MAX_TIMEOUT_MS = 10_000

        /** Modes match the Rust adapter: 0=BROM, 1=preloader. DA-only ports need a separate workflow. */
        fun mode(device: UsbDevice): Int? =
            dev.amtx.domain.MediaTekUsbIds.protocolMode(device.vendorId, device.productId)

        fun open(manager: UsbManager, device: UsbDevice): AndroidMtkUsbTransport {
            val mode = mode(device) ?: error("Unsupported MediaTek USB device; reconnect in BROM or preloader mode")
            check(manager.hasPermission(device)) { "Grant USB permission on the Platform tools page first" }
            val interfaces = (0 until device.interfaceCount).map(device::getInterface)
            val candidates = interfaces.filter { iface ->
                iface.alternateSetting == 0 &&
                    (0 until iface.endpointCount).any { iface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK && iface.getEndpoint(it).direction == UsbConstants.USB_DIR_IN } &&
                    (0 until iface.endpointCount).any { iface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK && iface.getEndpoint(it).direction == UsbConstants.USB_DIR_OUT }
            }
            val preferred = candidates.filter { it.interfaceClass == 0x0A }.ifEmpty { candidates }
            check(preferred.size == 1) { "MediaTek USB device must expose one unambiguous bulk interface" }
            val bulk = preferred.single()
            val controls = interfaces.filter { it.interfaceClass == 0x02 && it.alternateSetting == 0 && it.id != bulk.id }
            check(controls.size <= 1) { "MediaTek USB device exposes ambiguous CDC control interfaces" }
            val control = controls.singleOrNull()
            val endpoints = (0 until bulk.endpointCount).map(bulk::getEndpoint)
            val inputs = endpoints.filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN }
            val outputs = endpoints.filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_OUT }
            check(inputs.size == 1 && outputs.size == 1) { "MediaTek USB bulk endpoints are ambiguous" }
            val input = inputs.single()
            val output = outputs.single()
            val connection = manager.openDevice(device) ?: error("Android could not open the MediaTek USB device")
            var bulkClaimed = false
            var controlClaimed = false
            try {
                if (control != null) controlClaimed = connection.claimInterface(control, true)
                bulkClaimed = connection.claimInterface(bulk, true)
                check(bulkClaimed) { "Could not claim the MediaTek USB bulk interface" }
                if (mode == 1) {
                    val controlId = control?.id ?: bulk.id
                    val coding = byteArrayOf(0x00, 0x10, 0x0E, 0x00, 0x00, 0x00, 0x08)
                    check(connection.controlTransfer(0x21, 0x20, 0, controlId, coding, coding.size, 1000) == coding.size) {
                        "MediaTek USB CDC line coding failed"
                    }
                    check(connection.controlTransfer(0x21, 0x22, 3, controlId, ByteArray(0), 0, 1000) == 0) {
                        "MediaTek USB CDC control-line setup failed"
                    }
                }
                return AndroidMtkUsbTransport(connection, bulk, control?.takeIf { controlClaimed }, input, output)
            } catch (failure: Throwable) {
                if (bulkClaimed) runCatching { connection.releaseInterface(bulk) }
                if (controlClaimed) runCatching { connection.releaseInterface(control!!) }
                connection.close()
                throw failure
            }
        }
    }
}
