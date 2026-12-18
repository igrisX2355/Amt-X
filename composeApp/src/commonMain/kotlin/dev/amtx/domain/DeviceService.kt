package dev.amtx.domain

interface DeviceService {
    suspend fun listDevices(): List<DeviceInfo>
    suspend fun execute(request: FlashRequest, onState: (OperationState) -> Unit)
}

interface ToolLocator {
    suspend fun locateAdb(): String?
    suspend fun locateFastboot(): String?
}

data class SavedFastbootCommand(val name: String, val command: String)

const val MAX_SAVED_FASTBOOT_COMMANDS = 50

fun validateSavedCommands(commands: List<SavedFastbootCommand>): List<SavedFastbootCommand> {
    require(commands.size <= MAX_SAVED_FASTBOOT_COMMANDS) { "Save at most $MAX_SAVED_FASTBOOT_COMMANDS Fastboot commands" }
    val names = mutableSetOf<String>()
    return commands.map { command ->
        require(command.name.length in 1..48 && command.name.matches(Regex("[A-Za-z0-9 _.-]+"))) { "Command names may use letters, numbers, spaces, dots, underscores and dashes" }
        require(names.add(command.name.lowercase())) { "Fastboot command names must be unique" }
        ToolkitProtocol.validateCommand(command.command)
        command
    }
}

/** Host-specific discovery bridge used by the shared device UI. */
interface PlatformToolsConnector {
    val supportsForceFastboot: Boolean get() = false
    /** Sends the preloader serial FASTBOOT handshake and returns after READYTOO. */
    suspend fun forceFastboot(): String = error("Force Fastboot is unavailable on this platform connector")
    suspend fun loadSavedFastbootCommands(): List<SavedFastbootCommand> = emptyList()
    suspend fun saveFastbootCommands(commands: List<SavedFastbootCommand>) {
        error("Saving Fastboot commands is unavailable on this platform connector")
    }
    /** A live authorized ADB session or responsive Fastboot peer, with observed metadata. */
    suspend fun inspectDevice(device: DeviceInfo): ToolkitSnapshot = error("Device inspection is unavailable")
    /** ADB shell text or a Fastboot wire command; never a host shell command. */
    suspend fun executeDeviceCommand(deviceId: String, mode: DeviceMode, command: String): String =
        error("Device commands are unavailable")
    val supportsMtkProbe: Boolean get() = false
    suspend fun probeMediaTekDevice(): String = error("MediaTek identification is not available on this platform connector")
    val supportsMtkPartitions: Boolean get() = false
    /** Suspends competing discovery until detection ends or the retained session closes. */
    suspend fun beginMediaTekDetection() {}
    suspend fun endMediaTekDetection() {}
    /** Opens and retains an authenticated DA session until disconnect or protocol failure. */
    suspend fun connectMediaTek(daPath: String, authPath: String? = null): List<MtkPartition> =
        error("Persistent MediaTek sessions are unavailable")
    /** Optional device-compatible preloader supplies EMI data for BROM DA initialization. */
    suspend fun connectMediaTekWithPreloader(daPath: String, authPath: String?, preloaderPath: String?): List<MtkPartition> {
        check(preloaderPath.isNullOrBlank()) { "Preloader input is unavailable on this platform connector" }
        return connectMediaTek(daPath, authPath)
    }
    suspend fun disconnectMediaTek() {}
    suspend fun listMediaTekPartitions(daPath: String, authPath: String? = null): List<MtkPartition> =
        error("MediaTek partition discovery is not available on this platform connector")
    val supportsMtkPartitionWrite: Boolean get() = false
    suspend fun flashMediaTekPartition(
        daPath: String, authPath: String?, partition: String, imagePath: String,
        onProgress: (Long, Long) -> Unit,
    ): String = error("MediaTek partition writing is not available on this platform connector")
    val supportsMtkPartitionRead: Boolean get() = false
    /** Reads a full partition into a new file; existing output files must never be overwritten. */
    suspend fun readMediaTekPartition(
        daPath: String, authPath: String?, partition: String, outputPath: String,
        onProgress: (Long, Long) -> Unit,
    ): String = error("MediaTek partition reading is not available on this platform connector")
    val supportsMtkPartitionErase: Boolean get() = false
    /** Raw full-partition erase, distinct from filesystem formatting. */
    suspend fun eraseMediaTekPartition(
        daPath: String, authPath: String?, partition: String,
        onProgress: (Long, Long) -> Unit,
    ): String = error("MediaTek partition erase is not available on this platform connector")
    suspend fun listAdbDevices(): List<DeviceInfo>
    suspend fun listFastbootDevices(): List<DeviceInfo>
    /** USB-host devices visible to the platform adapter, when that platform exposes them. */
    suspend fun listUsbDevices(): List<DeviceInfo> = emptyList()
    /** Requests OS USB permission after an explicit user action. */
    suspend fun requestUsbPermission(deviceId: String): Boolean = false
    val supportsFastbootFlash: Boolean get() = false
    val supportsAdbActions: Boolean get() = false
    /** Validates that the selected image can be read by this host before batch writes begin. */
    suspend fun validateFastbootImage(imagePath: String): Unit =
        error("Image validation is not available on this platform connector")
    /** Checks host readability and encoded file size against one fetched MTK target.
     * Native per-image validation still checks expanded sparse geometry before that write. */
    suspend fun validateMediaTekImage(imagePath: String, maximumBytes: Long): Unit =
        error("MediaTek image validation is not available on this platform connector")
    suspend fun rebootAdbDevice(deviceId: String, toBootloader: Boolean = false): String =
        error("ADB actions are not available on this platform connector")
    suspend fun flashFastbootPartition(deviceId: String, partition: String, imagePath: String): String =
        error("Fastboot flashing is not available on this platform connector")
}
