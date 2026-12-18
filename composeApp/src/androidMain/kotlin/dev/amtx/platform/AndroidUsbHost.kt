package dev.amtx.platform

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException
import dev.amtx.domain.AdbOperationDeadline
import android.os.Build
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.amtx.domain.UsbDeviceDescriptor
import dev.amtx.domain.DeviceMode
import dev.amtx.domain.FastbootResponse
import dev.amtx.domain.FastbootResponseParser
import dev.amtx.domain.DeviceInfo
import dev.amtx.domain.PlatformToolsConnector
import dev.amtx.domain.SavedFastbootCommand
import dev.amtx.domain.MAX_SAVED_FASTBOOT_COMMANDS
import dev.amtx.domain.validateSavedCommands
import dev.amtx.domain.UsbDeviceMapper
import dev.amtx.domain.AdbByteTransport
import dev.amtx.domain.AdbFramedTransport
import dev.amtx.domain.AdbSession
import dev.amtx.domain.AdbReadException
import dev.amtx.domain.AdbAuthorizationRequired
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.io.FileInputStream
import java.io.File
import java.io.ByteArrayOutputStream
import dev.amtx.domain.MtkPartition
import dev.amtx.domain.MtkPartitionResponse
import dev.amtx.domain.MtkOperationResponse
import dev.amtx.domain.ToolkitProtocol
import dev.amtx.domain.ToolkitSnapshot
import dev.amtx.domain.UsbPermissionDeviceDetached
import dev.amtx.domain.resolveUsbPermissionResult
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android USB Host discovery and OS permission adapter for externally attached devices. */
class AndroidUsbHost(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val adbKey = AndroidAdbKeyStore()
    private val adbMutex = Mutex()
    private val mtkMutex = Mutex()
    private val forceFastbootMutex = Mutex()
    private val permissionMutex = Mutex()

    internal suspend fun <T> withMediaTek(block: (AndroidMtkUsbTransport, Int) -> T): T = withContext(Dispatchers.IO + NonCancellable) {
        mtkMutex.withLock {
            val devices = manager.deviceList.values.filter { AndroidMtkUsbTransport.mode(it) != null }
            check(devices.isNotEmpty()) { "No supported MediaTek BROM or preloader USB device is connected" }
            check(devices.size == 1) { "Connect only one MediaTek BROM or preloader USB device before continuing" }
            val device = devices.single()
            check(manager.hasPermission(device)) { "Grant USB permission on the Platform tools page first" }
            AndroidMtkUsbTransport.open(manager, device).use { transport ->
                block(transport, AndroidMtkUsbTransport.mode(device)!!)
            }
        }
    }

    /** Explicitly opens only one recognized MediaTek preloader serial interface. */
    internal suspend fun forceFastboot(): String = withContext(Dispatchers.IO) {
        forceFastbootMutex.withLock {
            val candidates = manager.deviceList.values.filter { AndroidForceFastbootTransport.isPreloader(it) }
            check(candidates.size == 1) {
                if (candidates.isEmpty()) "Connect one powered-off MediaTek device in preloader mode, then retry"
                else "More than one MediaTek preloader device is connected; leave only the target connected"
            }
            val device = candidates.single()
            if (!manager.hasPermission(device)) {
                check(requestPermission(device.deviceName)) { "Android USB permission was not granted" }
            }
            AndroidForceFastbootTransport.open(manager, device).use { it.enterFastboot() }
        }
    }

    internal fun openMediaTekSessionTransport(): Triple<AndroidMtkUsbTransport, Int, String> {
        val candidates = manager.deviceList.values.filter { AndroidMtkUsbTransport.mode(it) != null }
        check(candidates.isNotEmpty()) { "No supported MediaTek BROM or preloader USB device is connected" }
        check(candidates.size == 1) { "Connect only one MediaTek BROM or preloader USB device before continuing" }
        val device = candidates.single()
        return Triple(AndroidMtkUsbTransport.open(manager, device), AndroidMtkUsbTransport.mode(device)!!, device.deviceName)
    }

    internal fun requireMediaTekPermission(deviceId: String) {
        val device = manager.deviceList[deviceId] ?: error("MediaTek USB device disconnected; reconnect the session")
        check(manager.hasPermission(device)) { "MediaTek USB permission was revoked" }
    }

    suspend fun probeMediaTek(): String {
        val bindings = NativeEngine.bindings
        return withMediaTek { transport, mode ->
            dev.amtx.domain.MtkIdentificationResponse.parse(
                bindings.probeMtkUsb(transport, mode).decodeToString(throwOnInvalidSequence = true))
        }
    }

    fun devices(): List<UsbDeviceDescriptor> = manager.deviceList.values
        .sortedWith(compareBy(UsbDevice::getVendorId, UsbDevice::getProductId, UsbDevice::getDeviceId))
        .map { device ->
            UsbDeviceDescriptor(
                id = device.deviceName,
                vendorId = device.vendorId,
                productId = device.productId,
                manufacturer = device.manufacturerName,
                product = device.productName,
                permissionGranted = manager.hasPermission(device),
                detectedMode = when {
                    fastbootInterface(device) != null -> DeviceMode.FASTBOOT
                    adbInterface(device) != null -> DeviceMode.ADB
                    else -> null
                },
            )
        }

    suspend fun requestPermission(deviceId: String): Boolean = permissionMutex.withLock {
        val device = manager.deviceList[deviceId] ?: throw UsbPermissionDeviceDetached()
        fun targetStillAttached(): Boolean = manager.deviceList[deviceId]?.let {
            it.deviceId == device.deviceId && it.vendorId == device.vendorId && it.productId == device.productId
        } == true
        withTimeoutOrNull(PERMISSION_TIMEOUT_MS) {
            if (manager.hasPermission(device)) return@withTimeoutOrNull resolveUsbPermissionResult(targetStillAttached(), true)
            suspendCancellableCoroutine { continuation ->
                // Every request has its own result channel: delayed replies cannot finish a
                // later request for the same USB path or recycled Android device number.
                val action = appContext.packageName + ACTION_PERMISSION_SUFFIX + permissionRequests.incrementAndGet()
                val pendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    device.deviceId,
                    Intent(action).setPackage(appContext.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
                )
                val receiver = object : BroadcastReceiver() {
                    private fun cleanup() {
                        runCatching { appContext.unregisterReceiver(this) }
                        pendingIntent.cancel()
                    }
                    override fun onReceive(context: Context, intent: Intent) {
                        if (!continuation.isActive) return
                        val reported = if (Build.VERSION.SDK_INT >= 33) {
                            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                        }
                        if (reported?.deviceName != device.deviceName || reported.deviceId != device.deviceId) return
                        when (intent.action) {
                            UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                                cleanup()
                                continuation.resumeWithException(UsbPermissionDeviceDetached())
                            }
                            action -> {
                                cleanup()
                                try {
                                    continuation.resume(resolveUsbPermissionResult(targetStillAttached(), manager.hasPermission(device)))
                                } catch (detached: UsbPermissionDeviceDetached) {
                                    continuation.resumeWithException(detached)
                                }
                            }
                        }
                    }
                }
                val filter = IntentFilter(action).apply { addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }
                continuation.invokeOnCancellation {
                    runCatching { appContext.unregisterReceiver(receiver) }
                    pendingIntent.cancel()
                }
                try {
                    if (Build.VERSION.SDK_INT >= 33) {
                        appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                    } else {
                        @Suppress("DEPRECATION")
                        appContext.registerReceiver(receiver, filter)
                    }
                    if (!continuation.isActive) {
                        runCatching { appContext.unregisterReceiver(receiver) }
                        pendingIntent.cancel()
                        return@suspendCancellableCoroutine
                    }
                    if (!targetStillAttached()) throw UsbPermissionDeviceDetached()
                    manager.requestPermission(device, pendingIntent)
                } catch (failure: Exception) {
                    runCatching { appContext.unregisterReceiver(receiver) }
                    pendingIntent.cancel()
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
            }
        } ?: run {
            if (!targetStillAttached()) throw UsbPermissionDeviceDetached()
            error("USB permission request timed out. Reconnect and approve Android's USB dialog, or choose Amt-X as the device's default USB app.")
        }
    }

    fun open(deviceId: String): Result<UsbDeviceConnection> = runCatching {
        val device = manager.deviceList[deviceId] ?: error("USB device is no longer connected")
        check(manager.hasPermission(device)) { "USB permission has not been granted" }
        manager.openDevice(device) ?: error("Android could not open the USB device")
    }

    fun openFastboot(deviceId: String): Result<FastbootUsbLink> = runCatching {
        val device = manager.deviceList[deviceId] ?: error("Fastboot device is no longer connected")
        check(manager.hasPermission(device)) { "USB permission has not been granted" }
        val iface = fastbootInterface(device) ?: error("Selected USB device does not expose the Fastboot interface")
        val input = (0 until iface.endpointCount).map(iface::getEndpoint).firstOrNull {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN
        } ?: error("Fastboot interface has no bulk input endpoint")
        val output = (0 until iface.endpointCount).map(iface::getEndpoint).firstOrNull {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_OUT
        } ?: error("Fastboot interface has no bulk output endpoint")
        val connection = manager.openDevice(device) ?: error("Android could not open the Fastboot device")
        if (!connection.claimInterface(iface, true)) {
            connection.close()
            error("Could not claim the Fastboot USB interface")
        }
        FastbootUsbLink(connection, iface, input, output)
    }

    fun openAdb(deviceId: String): Result<AdbUsbLink> = runCatching {
        val device = manager.deviceList[deviceId] ?: error("ADB device is no longer connected")
        check(manager.hasPermission(device)) { "USB permission has not been granted" }
        val iface = adbInterface(device) ?: error("Selected USB device does not expose an ADB interface")
        val input = (0 until iface.endpointCount).map(iface::getEndpoint).firstOrNull {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN
        } ?: error("ADB interface has no bulk input endpoint")
        val output = (0 until iface.endpointCount).map(iface::getEndpoint).firstOrNull {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_OUT
        } ?: error("ADB interface has no bulk output endpoint")
        val connection = manager.openDevice(device) ?: error("Android could not open the ADB device")
        if (!connection.claimInterface(iface, true)) {
            connection.close()
            error("Could not claim the ADB USB interface")
        }
        AdbUsbLink(connection, iface, input, output)
    }

    fun fastbootDevices(): List<DeviceInfo> = devices()
        .filter { it.detectedMode == DeviceMode.FASTBOOT }
        .map(UsbDeviceMapper::toDeviceInfo)

    suspend fun adbDevices(): List<DeviceInfo> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        adbMutex.withLock {
            devices().filter { it.detectedMode == DeviceMode.ADB }.map { descriptor ->
                currentCoroutineContext().ensureActive()
                val base = UsbDeviceMapper.toDeviceInfo(descriptor)
                if (!descriptor.permissionGranted) base else try {
                    withAdbSession(descriptor.id) { session ->
                        val peer = session.connect()
                        base.copy(product = peer.product, transport = "ADB USB", connected = true, state = peer.state)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (authorization: AdbAuthorizationRequired) {
                    base.copy(transport = "ADB USB", state = "unauthorized", connected = false)
                } catch (error: Exception) {
                    base.copy(transport = "ADB USB", state = "offline: " + (error.message ?: "ADB connection failed"), connected = false)
                }
            }
        }
    }

    suspend fun rebootAdb(deviceId: String, toBootloader: Boolean): String = withContext(Dispatchers.IO) {
        adbMutex.withLock {
            withAdbSession(deviceId) { it.reboot(toBootloader) }
        }
    }

    suspend fun shellAdb(deviceId: String, command: String): String = withContext(Dispatchers.IO) {
        adbMutex.withLock {
            val operationContext = currentCoroutineContext()
            withAdbSession(deviceId) { session ->
                session.shell(command) { operationContext.ensureActive() }
            }
        }
    }

    /** Called under adbMutex: each operation owns and closes its USB connection. */
    private suspend fun <T> withAdbSession(deviceId: String, block: (AdbSession) -> T): T {
        val operationContext = currentCoroutineContext()
        operationContext.ensureActive()
        val expected = manager.deviceList[deviceId] ?: error("ADB USB device disconnected")
        val deadline = AdbOperationDeadline(
            checkActive = { operationContext.ensureActive() },
            isAttached = {
                manager.deviceList[deviceId]?.let {
                    it.deviceId == expected.deviceId && it.vendorId == expected.vendorId && it.productId == expected.productId
                } == true
            },
        )
        deadline.transferTimeoutMillis()
        return openAdb(deviceId).getOrThrow().use { link ->
            block(AdbSession(AdbFramedTransport(AndroidAdbByteTransport(link, deadline)), adbKey))
        }
    }

    private fun fastbootInterface(device: UsbDevice): UsbInterface? =
        (0 until device.interfaceCount).map(device::getInterface).firstOrNull { iface ->
            iface.interfaceClass == 0xFF && iface.interfaceSubclass == 0x42 && iface.interfaceProtocol == 0x03 &&
                (0 until iface.endpointCount).any { iface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK && iface.getEndpoint(it).direction == UsbConstants.USB_DIR_IN } &&
                (0 until iface.endpointCount).any { iface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK && iface.getEndpoint(it).direction == UsbConstants.USB_DIR_OUT }
        }

    private fun adbInterface(device: UsbDevice): UsbInterface? =
        (0 until device.interfaceCount).map(device::getInterface).firstOrNull { iface ->
            iface.interfaceClass == 0xFF && iface.interfaceSubclass == 0x42 && iface.interfaceProtocol == 0x01 &&
                (0 until iface.endpointCount).any { iface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK && iface.getEndpoint(it).direction == UsbConstants.USB_DIR_IN } &&
                (0 until iface.endpointCount).any { iface.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK && iface.getEndpoint(it).direction == UsbConstants.USB_DIR_OUT }
        }

    companion object {
        private val permissionRequests = AtomicLong()
        private const val ACTION_PERMISSION_SUFFIX = ".USB_PERMISSION."
        private const val PERMISSION_TIMEOUT_MS = 30_000L
    }
}

/** Claimed bulk endpoints for one Fastboot USB session. */
data class FastbootUsbLink(
    val connection: UsbDeviceConnection,
    val usbInterface: UsbInterface,
    val input: UsbEndpoint,
    val output: UsbEndpoint,
) : AutoCloseable {
    override fun close() {
        runCatching { connection.releaseInterface(usbInterface) }
        connection.close()
    }
}

/** Claimed bulk endpoints for one ADB USB session. */
data class AdbUsbLink(
    val connection: UsbDeviceConnection,
    val usbInterface: UsbInterface,
    val input: UsbEndpoint,
    val output: UsbEndpoint,
) : AutoCloseable {
    override fun close() {
        runCatching { connection.releaseInterface(usbInterface) }
        connection.close()
    }
}

private class AndroidAdbByteTransport(
    private val link: AdbUsbLink,
    private val deadline: AdbOperationDeadline,
) : AdbByteTransport {
    override fun writeTransfer(bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            val requested = minOf(bytes.size - offset, MAX_USB_CHUNK)
            val count = link.connection.bulkTransfer(link.output, bytes, offset, requested, deadline.transferTimeoutMillis(10_000))
            deadline.transferTimeoutMillis()
            // A failed synchronous write may already have sent bytes: never retry it.
            check(count in 1..requested) { "ADB USB write failed" }
            offset += count
        }
        if (bytes.isNotEmpty() && bytes.size % link.output.maxPacketSize == 0) {
            check(link.connection.bulkTransfer(link.output, ByteArray(0), 0, deadline.transferTimeoutMillis(10_000)) == 0) { "ADB USB transfer terminator failed" }
        }
    }

    override fun readExactly(size: Int): ByteArray {
        require(size in 1..4096) { "ADB USB read exceeds the advertised limit" }
        val output = ByteArray(size)
        var offset = 0
        var emptyTransfers = 0
        val request = UsbRequest()
        if (!request.initialize(link.connection, link.input)) {
            request.close()
            error("Could not initialize the ADB USB read request")
        }
        var pending = false
        try {
            while (offset < size) {
                deadline.transferTimeoutMillis()
                val buffer = ByteBuffer.allocateDirect(size - offset)
                check(request.queue(buffer)) { "Could not queue the ADB USB read request" }
                pending = true
                // Poll the SAME request. Reissuing bulkTransfer after a timeout can lose
                // bytes consumed by a partial transfer and corrupt the ADB frame.
                while (pending) {
                    val completed = try {
                        link.connection.requestWait(deadline.transferTimeoutMillis().toLong())
                    } catch (_: TimeoutException) {
                        continue
                    }
                    if (completed == null) throw AdbReadException("ADB USB read failed or the device disconnected")
                    check(completed === request) { "Unexpected ADB USB read completion" }
                    pending = false
                }
                deadline.transferTimeoutMillis()
                val count = buffer.position()
                if (count == 0) {
                    if (++emptyTransfers > 4) throw AdbReadException("ADB USB returned too many empty transfers")
                    continue
                }
                buffer.flip()
                buffer.get(output, offset, count)
                offset += count
            }
        } finally {
            if (pending) runCatching { request.cancel() }
            request.close()
        }
        return output
    }

    private companion object {
        const val MAX_USB_CHUNK = 16 * 1024
    }
}

/** Shared connector facade for Android USB Host discovery. */
class AndroidUsbPlatformTools(context: Context) : PlatformToolsConnector {
    private val appContext = context.applicationContext
    private val usbHost = AndroidUsbHost(appContext)
    private val fastbootCommandPreferences by lazy { appContext.getSharedPreferences("fastboot_commands", Context.MODE_PRIVATE) }
    private val mtkOperationMutex = Mutex()
    private val fastbootMutex = Mutex()
    private var mtkSessionHandle = 0L
    private var mtkSessionTransport: AndroidMtkUsbTransport? = null
    private var mtkSessionDeviceId: String? = null
    private var mtkTable: List<MtkPartition> = emptyList()
    private var mtkTableSource: Pair<String, String?>? = null
    private val readbackDestinations = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Only destinations returned by this activity's CreateDocument picker may be exported. */
    fun registerReadbackDestination(uri: String) { readbackDestinations.add(uri) }

    override suspend fun listAdbDevices(): List<DeviceInfo> = usbHost.adbDevices()

    override suspend fun listFastbootDevices(): List<DeviceInfo> = usbHost.fastbootDevices()

    override suspend fun listUsbDevices(): List<DeviceInfo> =
        usbHost.devices().filter { it.detectedMode != DeviceMode.FASTBOOT && it.detectedMode != DeviceMode.ADB }.map(UsbDeviceMapper::toDeviceInfo)

    override val supportsFastbootFlash: Boolean get() = true
    override val supportsAdbActions: Boolean get() = true
    override val supportsForceFastboot: Boolean get() = true
    override suspend fun forceFastboot(): String = usbHost.forceFastboot()
    override suspend fun loadSavedFastbootCommands(): List<SavedFastbootCommand> = withContext(Dispatchers.IO) {
        fastbootCommandPreferences.getString("commands", "").orEmpty().split(';').mapNotNull { entry ->
            val fields = entry.split(':', limit = 2)
            if (fields.size != 2) return@mapNotNull null
            runCatching {
                SavedFastbootCommand(
                    android.util.Base64.decode(fields[0], android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING).decodeToString(),
                    android.util.Base64.decode(fields[1], android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING).decodeToString(),
                )
            }.getOrNull()
        }.take(MAX_SAVED_FASTBOOT_COMMANDS)
    }
    override suspend fun saveFastbootCommands(commands: List<SavedFastbootCommand>) = withContext(Dispatchers.IO) {
        val checked = validateSavedCommands(commands)
        val value = checked.joinToString(";") { command ->
            val name = android.util.Base64.encodeToString(command.name.encodeToByteArray(), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
            val body = android.util.Base64.encodeToString(command.command.encodeToByteArray(), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
            "$name:$body"
        }
        check(fastbootCommandPreferences.edit().putString("commands", value).commit()) { "Could not save Fastboot commands" }
    }
    override val supportsMtkProbe: Boolean get() = true

    override suspend fun probeMediaTekDevice(): String = mtkOperationMutex.withLock {
        check(mtkSessionHandle == 0L) { "Disconnect the Download Agent session before identifying BROM/preloader" }
        usbHost.probeMediaTek()
    }
    override val supportsMtkPartitions: Boolean get() = true
    override val supportsMtkPartitionWrite: Boolean get() = true
    override val supportsMtkPartitionRead: Boolean get() = true
    override val supportsMtkPartitionErase: Boolean get() = true

    override suspend fun listMediaTekPartitions(daPath: String, authPath: String?): List<MtkPartition> = connectMediaTek(daPath, authPath)

    override suspend fun connectMediaTek(daPath: String, authPath: String?): List<MtkPartition> =
        connectMediaTekWithPreloader(daPath, authPath, null)

    override suspend fun connectMediaTekWithPreloader(daPath: String, authPath: String?, preloaderPath: String?): List<MtkPartition> =
        mediaTekOperation { checkActive ->
            closeMtkSession()
            val da = readMtkDocument(daPath, 64L * 1024 * 1024, "Download Agent")
            val auth = authPath?.takeIf(String::isNotBlank)?.let { readMtkDocument(it, 16L * 1024 * 1024, "Authentication") }
            val preloader = preloaderPath?.takeIf(String::isNotBlank)?.let { readMtkDocument(it, 64L * 1024 * 1024, "Preloader") }
            val binding = NativeEngine.bindings
            val (transport, mode, deviceId) = usbHost.openMediaTekSessionTransport()
            mtkSessionTransport = transport
            mtkSessionDeviceId = deviceId
            try {
                checkActive()
                mtkSessionHandle = binding.connectMtkUsbSessionWithPreloader(transport, mode, da, auth, preloader)
                check(mtkSessionHandle > 0) { "Native MediaTek session returned an invalid handle" }
                val table = MtkPartitionResponse.parse(binding.listMtkSessionPartitions(mtkSessionHandle).decodeToString(throwOnInvalidSequence = true))
                mtkTableSource = daPath to authPath?.takeIf(String::isNotBlank)
                mtkTable = table
                table
            } catch (failure: Throwable) { runCatching { closeMtkSession() }; throw failure }
        }

    override suspend fun disconnectMediaTek() = withContext(Dispatchers.IO + NonCancellable) {
        mtkOperationMutex.withLock { closeMtkSession() }
    }

    private suspend fun <T> mediaTekOperation(block: suspend (() -> Unit) -> T): T {
        val caller = currentCoroutineContext()
        caller.ensureActive()
        return withContext(Dispatchers.IO + NonCancellable) {
            mtkOperationMutex.withLock {
                caller.ensureActive() // Do not start a queued operation after its screen was cancelled.
                try { block { caller.ensureActive() } } finally {
                    // A native transfer finishes before resources are closed; it has no safe abort boundary.
                    if (!caller.isActive) runCatching { closeMtkSession() }
                }
            }
        }
    }

    private fun closeMtkSession() {
        val handle = mtkSessionHandle
        mtkSessionHandle = 0
        mtkTable = emptyList(); mtkTableSource = null; mtkSessionDeviceId = null
        try {
            if (handle > 0) NativeEngine.bindings.closeMtkSession(handle)
        } finally {
            val transport = mtkSessionTransport
            mtkSessionTransport = null
            transport?.close()
        }
    }

    private fun <T> withActiveMtk(block: (Long) -> T): T {
        try {
            val handle = mtkSessionHandle
            check(handle > 0 && NativeEngine.bindings.isMtkSessionOpen(handle)) { "Connect a MediaTek Download Agent session first" }
            usbHost.requireMediaTekPermission(mtkSessionDeviceId ?: error("MediaTek session has no USB target"))
            return block(handle)
        } catch (failure: Throwable) {
            runCatching { closeMtkSession() }
            throw failure
        }
    }

    override suspend fun flashMediaTekPartition(daPath: String, authPath: String?, partition: String, imagePath: String, onProgress: (Long, Long) -> Unit): String =
        mediaTekOperation { checkActive ->
            val target = requireMtkPartition(daPath, authPath, partition)
            val directory = newMtkCacheDirectory()
            try {
                val image = stageMtkImage(imagePath, File(directory, "image.bin"), target.sizeBytes)
                val binding = NativeEngine.bindings
                checkActive()
                val written = withActiveMtk { handle ->
                    val response = binding.flashMtkSessionPartition(handle, partition, image.absolutePath, progressListener(onProgress))
                    MtkOperationResponse.parse(response.decodeToString(throwOnInvalidSequence = true), "AMTXWRITE", partition)
                }
                "Wrote $written bytes to $partition"
            } finally { directory.deleteRecursively() }
        }

    override suspend fun readMediaTekPartition(daPath: String, authPath: String?, partition: String, outputPath: String, onProgress: (Long, Long) -> Unit): String =
        mediaTekOperation { checkActive ->
            require(readbackDestinations.remove(outputPath)) { "Create a new partition backup document first" }
            val uri = documentUri(outputPath)
            var confirmedEmpty = false
            var exportStarted = false
            val directory = newMtkCacheDirectory()
            try {
                val target = requireMtkPartition(daPath, authPath, partition)
                appContext.contentResolver.openFileDescriptor(uri, "rw")?.use {
                    require(it.statSize == 0L) { "Backup destination is not empty; choose a new document" }
                    confirmedEmpty = true
                } ?: error("Could not inspect backup destination")
                requireCacheSpace(target.sizeBytes)
                val output = File(directory, "readback.bin") // Rust exclusively creates this previously absent file.
                val binding = NativeEngine.bindings
                checkActive()
                val read = withActiveMtk { handle ->
                    val response = binding.readMtkSessionPartition(handle, partition, output.absolutePath, target.sizeBytes, progressListener(onProgress))
                    MtkOperationResponse.parse(response.decodeToString(throwOnInvalidSequence = true), "AMTXREAD", partition)
                }
                check(output.length() == read) { "Readback cache length does not match the native result" }
                val destinationDescriptor = appContext.contentResolver.openFileDescriptor(uri, "rw")
                    ?: error("Could not open backup destination")
                destinationDescriptor.use { descriptor ->
                    if (descriptor.statSize != 0L) {
                        confirmedEmpty = false
                        error("Backup destination changed; export stopped and preserved the document")
                    }
                    exportStarted = true
                    ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { destination ->
                        output.inputStream().use { input -> check(input.copyTo(destination, 64 * 1024) == read) { "Incomplete backup export" } }
                        destination.flush()
                    }
                }
                "Read and exported $read bytes from $partition"
            } catch (failure: Throwable) {
                val stillEmpty = if (confirmedEmpty && !exportStarted) runCatching {
                    appContext.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize == 0L } == true
                }.getOrDefault(false) else false
                if (confirmedEmpty && (exportStarted || stillEmpty)) {
                    val deleted = runCatching { android.provider.DocumentsContract.deleteDocument(appContext.contentResolver, uri) }.getOrDefault(false)
                    if (!deleted) throw IllegalStateException("${failure.message}; incomplete backup document could not be removed: $uri", failure)
                }
                throw failure
            } finally { directory.deleteRecursively() }
        }

    override suspend fun eraseMediaTekPartition(daPath: String, authPath: String?, partition: String, onProgress: (Long, Long) -> Unit): String =
        mediaTekOperation { checkActive ->
            requireMtkPartition(daPath, authPath, partition)
            val binding = NativeEngine.bindings
            checkActive()
            val erased = withActiveMtk { handle ->
                val response = binding.eraseMtkSessionPartition(handle, partition, progressListener(onProgress))
                MtkOperationResponse.parse(response.decodeToString(throwOnInvalidSequence = true), "AMTXERASE", partition)
            }
            "Raw-erased $erased bytes from $partition"
        }


    private fun progressListener(callback: (Long, Long) -> Unit) = MtkProgressListener { done, total ->
        if (total > 0) callback(done.coerceIn(0, total), total)
    }

    private fun requireMtkPartition(daPath: String, authPath: String?, partition: String): MtkPartition {
        require(partition.matches(Regex("[A-Za-z0-9_.-]{1,128}"))) { "Select a valid partition" }
        require(mtkTableSource == (daPath to authPath?.takeIf(String::isNotBlank))) { "Read the partition table with the selected DA and authentication file first" }
        return mtkTable.singleOrNull { it.name == partition } ?: error("Read and select an exact partition first")
    }

    private fun documentUri(path: String): Uri {
        require(path.isNotBlank() && '\u0000' !in path) { "Select a valid Android document" }
        return Uri.parse(path).also { require(it.scheme == "content") { "Choose a document from Android storage" } }
    }

    private fun readMtkDocument(path: String, maximum: Long, label: String): ByteArray {
        val output = ByteArrayOutputStream()
        appContext.contentResolver.openInputStream(documentUri(path))?.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                check(count > 0) { "$label provider returned no data" }
                require(output.size().toLong() + count <= maximum) { "$label exceeds $maximum bytes" }
                output.write(buffer, 0, count)
            }
        } ?: error("Could not open $label document")
        require(output.size() > 0) { "$label is empty" }
        return output.toByteArray()
    }

    private fun newMtkCacheDirectory(): File = java.nio.file.Files.createTempDirectory(appContext.cacheDir.toPath(), "mtk-").toFile()

    private fun requireCacheSpace(size: Long) {
        val available = appContext.cacheDir.usableSpace
        require(size > 0 && available > 16L * 1024 * 1024 && size <= available - 16L * 1024 * 1024) {
            "Insufficient app cache space for this partition image"
        }
    }

    private fun stageMtkImage(path: String, output: File, maximum: Long): File {
        val uri = documentUri(path)
        appContext.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            val expected = descriptor.statSize
            require(expected in 1..maximum) { "Image must have a known positive size that fits the selected partition" }
            requireCacheSpace(expected)
            FileInputStream(descriptor.fileDescriptor).use { input ->
                java.io.FileOutputStream(output).use { destination ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (copied < expected) {
                        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), expected - copied).toInt())
                        check(count > 0) { "Image ended before its reported size" }
                        destination.write(buffer, 0, count)
                        copied += count
                    }
                    check(input.read() == -1) { "Image changed while being staged" }
                    destination.fd.sync()
                }
            }
        } ?: error("Could not open image document")
        return output
    }

    override suspend fun rebootAdbDevice(deviceId: String, toBootloader: Boolean): String {
        require(deviceId.isNotBlank() && '\u0000' !in deviceId) { "Select a valid ADB device first" }
        return usbHost.rebootAdb(deviceId, toBootloader)
    }

    override suspend fun validateMediaTekImage(imagePath: String, maximumBytes: Long) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            require(maximumBytes > 0) { "Selected partition must have a positive capacity" }
            val uri = documentUri(imagePath)
            val descriptor = appContext.contentResolver.openFileDescriptor(uri, "r") ?: error("Could not open selected image")
            descriptor.use { pfd ->
                val size = pfd.statSize
                require(size in 1..maximumBytes) { "Image must have a known positive size that fits the selected partition" }
                requireCacheSpace(size)
                FileInputStream(pfd.fileDescriptor).use { require(it.read() >= 0) { "Image file is empty" } }
            }
        }

    override suspend fun validateFastbootImage(imagePath: String) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            require(imagePath.isNotBlank() && '\u0000' !in imagePath) { "Select a valid image file" }
            val uri = Uri.parse(imagePath)
            require(uri.scheme == "content" || uri.scheme == "file") { "Choose an image from Android storage" }
            val descriptor = appContext.contentResolver.openFileDescriptor(uri, "r") ?: error("Could not open selected image")
            descriptor.use { pfd ->
                require(pfd.statSize in 1..0xFFFF_FFFFL) { "Fastboot image must have a known size between 1 byte and 4 GiB" }
                FileInputStream(pfd.fileDescriptor).use { require(it.read() >= 0) { "Image file is empty" } }
            }
        }

    override suspend fun flashFastbootPartition(deviceId: String, partition: String, imagePath: String): String =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            fastbootMutex.withLock {
            require(deviceId.isNotBlank()) { "Select a Fastboot device first" }
            dev.amtx.domain.FastbootFlashPlan.validatePartition(partition)
            require(imagePath.isNotBlank()) { "Select an image file first" }
            val uri = Uri.parse(imagePath)
            require(uri.scheme == "content" || uri.scheme == "file") { "Choose an image from Android storage" }
            val descriptor: ParcelFileDescriptor = appContext.contentResolver.openFileDescriptor(uri, "r") ?: error("Could not open selected image")
            val imageSize = descriptor.use { pfd ->
                val imageSize = pfd.statSize
                require(imageSize in 1..0xFFFF_FFFFL) { "Fastboot image must have a known size between 1 byte and 4 GiB" }
                usbHost.openFastboot(deviceId).getOrThrow().use { link ->
                    FileInputStream(pfd.fileDescriptor).use { input ->
                        sendFastbootCommand(link, "download:" + imageSize.toString(16).padStart(8, '0'))
                        val accepted = awaitFastbootData(link)
                        check(accepted == imageSize) { "Bootloader accepted $accepted bytes; image is $imageSize bytes" }
                        val buffer = ByteArray(MAX_DOWNLOAD_CHUNK)
                        var remaining = imageSize
                        while (remaining > 0) {
                            val target = minOf(buffer.size.toLong(), remaining).toInt()
                            var offset = 0
                            while (offset < target) {
                                val count = input.read(buffer, offset, target - offset)
                                if (count < 0) error("Image ended before its reported size")
                                if (count == 0) error("Image provider returned no data")
                                offset += count
                            }
                            writeFastboot(link, buffer, target)
                            remaining -= target
                        }
                        check(input.read() == -1) { "Image changed while it was being read" }
                        awaitFastbootOkay(link)
                        sendFastbootCommand(link, "flash:$partition")
                        awaitFastbootOkay(link)
                    }
                }
                imageSize
            }
            "Fastboot flash completed for $partition ($imageSize bytes)."
        }
        }

    override suspend fun inspectDevice(device: DeviceInfo): ToolkitSnapshot = withContext(Dispatchers.IO) {
        when (device.mode) {
            DeviceMode.ADB -> {
                val properties = usbHost.shellAdb(device.id, "getprop")
                val notes = mutableListOf<String>()
                val names = try {
                    withTimeoutOrNull(15_000) {
                        usbHost.shellAdb(device.id, "ls -1 /dev/block/by-name 2>/dev/null || ls -1 /dev/block/bootdevice/by-name 2>/dev/null")
                    } ?: run {
                        notes += "Partition inventory timed out; device information is available."
                        ""
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    notes += "Partition inventory is unavailable: ${failure.message ?: "ADB query failed"}"
                    ""
                }
                // Authenticated properties establish the connection; inventory is optional.
                val snapshot = ToolkitProtocol.adbInspectionSnapshot(device, properties, names)
                snapshot.copy(notes = snapshot.notes + notes)
            }
            DeviceMode.FASTBOOT -> fastbootMutex.withLock {
                withTimeout(60_000) {
                    usbHost.openFastboot(device.id).getOrThrow().use { link ->
                        val variables = linkedMapOf<String, String>()
                        val notes = mutableListOf("Fastboot USB responded; this protocol does not authenticate the host.")
                        val all = exchangeFastboot(link, "getvar:all")
                        var successfulQuery = all.success
                        variables.putAll(ToolkitProtocol.parseFastbootVariables(all.lines.filter { it.startsWith("INFO") || it.startsWith("TEXT") || it.startsWith("OKAY") }.joinToString("\n") { it.drop(4) }))
                        if (!all.success) notes += "getvar:all: ${all.lines.lastOrNull().orEmpty()}"
                        if (all.lines.any { it.startsWith("INFO[Output truncated") }) notes += "getvar:all output was truncated at 128 KiB; the reported inventory may be partial."
                        ToolkitProtocol.fastbootVariables.filter { it !in variables }.forEach { key ->
                            val reply = exchangeFastboot(link, "getvar:$key")
                            if (reply.success) { successfulQuery = true; variables[key] = reply.value }
                        }
                        val observed = variables.keys.filter { it.startsWith("partition-size:") }.map { it.removePrefix("partition-size:") }
                        val candidates = (observed.map { if (it.endsWith("_a") || it.endsWith("_b")) it.dropLast(2) else it } + ToolkitProtocol.commonPartitions).distinct().take(128)
                        candidates.forEach { name ->
                            var slot = variables["has-slot:$name"]
                            if (slot == null && "getvar:has-slot:$name".length <= MAX_COMMAND_BYTES) {
                                val reply = exchangeFastboot(link, "getvar:has-slot:$name")
                                if (reply.success) { successfulQuery = true; slot = reply.value; variables["has-slot:$name"] = reply.value }
                            }
                            val names = when {
                                slot.equals("yes", true) -> listOf("${name}_a", "${name}_b")
                                slot.equals("no", true) && "${name}_a" !in observed && "${name}_b" !in observed -> listOf(name)
                                else -> listOf(name, "${name}_a", "${name}_b")
                            }
                            names.forEach { target ->
                                if ("partition-size:$target" !in variables && "getvar:partition-size:$target".length <= MAX_COMMAND_BYTES) {
                                    val reply = exchangeFastboot(link, "getvar:partition-size:$target")
                                    if (reply.success) { successfulQuery = true; variables["partition-size:$target"] = reply.value }
                                }
                            }
                        }
                        notes += "Only positively reported partition sizes are listed; unavailable variables and partitions are omitted."
                        ToolkitProtocol.fastbootInspectionSnapshot(device, variables, successfulQuery, notes)
                    }
                }
            }
            else -> error("Select an ADB or Fastboot device for this toolkit")
        }
    }

    override suspend fun executeDeviceCommand(deviceId: String, mode: DeviceMode, command: String): String {
        ToolkitProtocol.validateCommand(command)
        require(deviceId.isNotBlank() && '\u0000' !in deviceId) { "Select a valid device" }
        return when (mode) {
            DeviceMode.ADB -> usbHost.shellAdb(deviceId, command).let {
                it + "\n[Legacy ADB shell closed; command exit status is unavailable.]"
            }
            DeviceMode.FASTBOOT -> withContext(Dispatchers.IO) {
                fastbootMutex.withLock {
                    usbHost.openFastboot(deviceId).getOrThrow().use { link ->
                        val response = exchangeFastboot(link, ToolkitProtocol.normalizeFastbootWireCommand(command))
                        val output = response.lines.joinToString("\n")
                        check(response.success) { output }
                        output
                    }
                }
            }
            else -> error("Command terminal requires ADB or Fastboot mode")
        }
    }

    private data class FastbootExchange(val success: Boolean, val value: String, val lines: List<String>)

    private suspend fun exchangeFastboot(link: FastbootUsbLink, command: String): FastbootExchange {
        currentCoroutineContext().ensureActive()
        sendFastbootCommand(link, command)
        val lines = mutableListOf<String>()
        var outputBytes = 0
        var truncated = false
        val truncation = "INFO[Output truncated at 128 KiB; waiting for final status]"
        // Each malformed UTF-8 byte can decode to a three-byte replacement character.
        // Reserve space for the marker, decoded final packet and their newline separators.
        // Continue draining valid
        // INFO/TEXT instead of rejecting progressing operations after an arbitrary frame count.
        val intermediateLimit = MAX_CAPTURED_OUTPUT_BYTES - 3 * FastbootResponseParser.MAX_PACKET_BYTES - truncation.encodeToByteArray().size - 2
        fun retainIntermediate(line: String) {
            val bytes = line.encodeToByteArray().size + if (lines.isEmpty()) 0 else 1
            if (!truncated && outputBytes + bytes <= intermediateLimit) {
                lines += line
                outputBytes += bytes
            } else if (!truncated) {
                lines += truncation
                truncated = true
            }
        }
        while (true) {
            currentCoroutineContext().ensureActive()
            // Each USB read retains its inactivity timeout. INFO/TEXT are legitimate
            // progress, as in AOSP; there is no invented overall flash-abort deadline.
            when (val reply = readFastboot(link)) {
                is FastbootResponse.Info -> retainIntermediate("INFO${reply.message}")
                is FastbootResponse.Text -> retainIntermediate("TEXT${reply.message}")
                is FastbootResponse.Okay -> {
                    currentCoroutineContext().ensureActive()
                    lines += "OKAY${reply.message}"
                    return FastbootExchange(true, reply.message, lines)
                }
                is FastbootResponse.Fail -> {
                    currentCoroutineContext().ensureActive()
                    lines += "FAIL${reply.message}"
                    return FastbootExchange(false, reply.message, lines)
                }
                is FastbootResponse.Data -> error("DATA${reply.size.toString(16)}: use the image transfer workflow for download/upload commands")
            }
        }
    }

    override suspend fun requestUsbPermission(deviceId: String): Boolean =
        usbHost.requestPermission(deviceId)

    private fun sendFastbootCommand(link: FastbootUsbLink, command: String) {
        val bytes = command.encodeToByteArray()
        require(bytes.isNotEmpty() && bytes.size <= MAX_COMMAND_BYTES) { "Fastboot command length is invalid" }
        writeFastboot(link, bytes, bytes.size)
    }

    private fun writeFastboot(link: FastbootUsbLink, bytes: ByteArray, length: Int) {
        var offset = 0
        while (offset < length) {
            val chunk = minOf(MAX_DOWNLOAD_CHUNK, length - offset)
            val sent = link.connection.bulkTransfer(link.output, bytes, offset, chunk, TRANSFER_TIMEOUT_MS)
            check(sent in 1..chunk) { "Fastboot USB write failed" }
            offset += sent
        }
    }

    private fun readFastboot(link: FastbootUsbLink): FastbootResponse {
        val packet = ByteArray(FastbootResponseParser.MAX_PACKET_BYTES)
        val length = link.connection.bulkTransfer(link.input, packet, packet.size, TRANSFER_TIMEOUT_MS)
        check(length > 0) { "Timed out waiting for the bootloader" }
        return FastbootResponseParser.parse(packet, length)
    }

    private fun awaitFastbootOkay(link: FastbootUsbLink) {
        // A progressing flash can legitimately emit many INFO/TEXT packets. These
        // helpers retain none of that output and still require an actual terminal reply.
        while (true) {
            when (val reply = readFastboot(link)) {
                is FastbootResponse.Info, is FastbootResponse.Text -> Unit
                is FastbootResponse.Okay -> return
                is FastbootResponse.Fail -> error(reply.message)
                is FastbootResponse.Data -> error("Unexpected Fastboot DATA response")
            }
        }
    }

    private fun awaitFastbootData(link: FastbootUsbLink): Long {
        // A progressing flash can legitimately emit many INFO/TEXT packets. These
        // helpers retain none of that output and still require an actual terminal reply.
        while (true) {
            when (val reply = readFastboot(link)) {
                is FastbootResponse.Info, is FastbootResponse.Text -> Unit
                is FastbootResponse.Data -> return reply.size
                is FastbootResponse.Fail -> error(reply.message)
                is FastbootResponse.Okay -> error("Bootloader completed without accepting image data")
            }
        }
    }

    companion object {
        private const val MAX_COMMAND_BYTES = 64
        private const val MAX_DOWNLOAD_CHUNK = 16 * 1024
        private const val MAX_CAPTURED_OUTPUT_BYTES = 128 * 1024
        private const val TRANSFER_TIMEOUT_MS = 30_000
    }
}
