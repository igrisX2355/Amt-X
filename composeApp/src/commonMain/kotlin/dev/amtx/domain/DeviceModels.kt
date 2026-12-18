package dev.amtx.domain

enum class DeviceMode { ADB, FASTBOOT, PRELOADER, UNKNOWN }

data class DeviceInfo(
    val id: String,
    val product: String = "Unknown device",
    val mode: DeviceMode,
    val transport: String,
    val connected: Boolean = true,
    val state: String = "ready",
)

data class UsbDeviceDescriptor(
    val id: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturer: String?,
    val product: String?,
    val permissionGranted: Boolean,
    val detectedMode: DeviceMode? = null,
)

/** Supported fresh connections; an already-running DA is not a BROM/preloader. */
object MediaTekUsbIds {
    fun protocolMode(vendorId: Int, productId: Int): Int? = when (vendorId to productId) {
        0x0E8D to 0x0003, 0x0FCE to 0xF200, 0x0FCE to 0xD1E9,
        0x0FCE to 0xD1E2, 0x0FCE to 0xD1EC, 0x0FCE to 0xD1DD -> 0
        0x0E8D to 0x6000, 0x0E8D to 0x2000, 0x0E8D to 0x20FF,
        0x0E8D to 0x3000, 0x1004 to 0x6000, 0x22D9 to 0x0006 -> 1
        else -> null
    }
}

object UsbDeviceMapper {
    fun toDeviceInfo(device: UsbDeviceDescriptor): DeviceInfo {
        val isMediaTek = MediaTekUsbIds.protocolMode(device.vendorId, device.productId) != null
        return DeviceInfo(
            id = device.id,
            product = device.product ?: device.manufacturer ?: if (isMediaTek) "MediaTek USB device" else "USB device",
            mode = device.detectedMode ?: if (isMediaTek) DeviceMode.PRELOADER else DeviceMode.UNKNOWN,
            transport = "USB Host",
            connected = true,
            state = if (device.permissionGranted) "permission granted" else "permission required",
        )
    }
}

object PlatformDeviceParser {
    fun adb(output: String): List<DeviceInfo> = output.lineSequence().mapNotNull { line ->
        val fields = line.trim().split(Regex("\\s+"))
        if (fields.size < 2 || fields[0].isBlank()) return@mapNotNull null
        val state = if (fields.size >= 3 && fields[1] == "no" && fields[2] == "permissions") "no permissions" else fields[1]
        if (state !in setOf("device", "unauthorized", "offline", "recovery", "rescue", "sideload", "no permissions")) return@mapNotNull null
        val metadata = fields.drop(if (state == "no permissions") 3 else 2)
        DeviceInfo(
            id = fields[0],
            product = metadata.firstOrNull { it.startsWith("product:") }?.substringAfter(':') ?: "Android device",
            mode = DeviceMode.ADB,
            transport = "ADB",
            connected = state in setOf("device", "recovery", "rescue", "sideload"),
            state = state,
        )
    }.toList()

    fun fastboot(output: String): List<DeviceInfo> = output.lineSequence().mapNotNull { line ->
        val fields = line.trim().split(Regex("\\s+"))
        if (fields.size < 2 || fields[1] != "fastboot") return@mapNotNull null
        DeviceInfo(fields[0], fields.drop(2).firstOrNull { it.startsWith("product:") }?.substringAfter(':') ?: "Fastboot device", DeviceMode.FASTBOOT, "Fastboot")
    }.toList()
}

data class PartitionImage(
    val partition: String,
    val imagePath: String,
    val sizeBytes: Long,
    val selected: Boolean = true,
)

data class MtkPartition(val name: String, val address: Long, val sizeBytes: Long)

object MtkPartitionResponse {
    fun parse(response: String): List<MtkPartition> {
        require(response.length <= 512 * 1024 && response.endsWith('\n')) { "Partition response is malformed or too large" }
        val lines = response.split('\n')
        require(lines.firstOrNull() == "AMTXPART\t1" && lines.last().isEmpty()) { "Unsupported partition response format" }
        require(lines.size in 3..4098) { "Partition response has an invalid number of entries" }
        val seen = mutableSetOf<String>()
        return lines.subList(1, lines.lastIndex).map { line ->
            val fields = line.split('\t')
            require(fields.size == 3) { "Malformed partition record" }
            val name = fields[0]
            require(name.matches(Regex("[A-Za-z0-9_.-]{1,128}")) && seen.add(name)) { "Invalid or duplicate partition name" }
            require(fields[1].matches(Regex("[0-9]{1,20}")) && fields[2].matches(Regex("[0-9]{1,20}"))) { "Invalid partition geometry" }
            val address = fields[1].toLongOrNull()
            val size = fields[2].toLongOrNull()
            require(address != null && size != null) { "Partition geometry exceeds supported range" }
            require(size > 0 && address <= Long.MAX_VALUE - size) { "Partition geometry is out of range" }
            MtkPartition(name, address, size)
        }
    }
}

data class FlashRequest(
    val deviceId: String,
    val images: List<PartitionImage>,
    val verifyAfterWrite: Boolean = true,
) {
    init { require(deviceId.isNotBlank()); require(images.isNotEmpty()) }
}

sealed interface OperationState {
    data object Idle : OperationState
    data class Running(val label: String, val completed: Long, val total: Long) : OperationState
    data class Succeeded(val message: String) : OperationState
    data class Failed(val message: String) : OperationState
}
