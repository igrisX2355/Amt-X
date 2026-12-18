package dev.amtx.platform

import dev.amtx.domain.MtkOperationResponse

import dev.amtx.domain.DeviceInfo
import dev.amtx.domain.PlatformDeviceParser
import dev.amtx.domain.PlatformToolsConnector
import dev.amtx.domain.FastbootFlashPlan
import dev.amtx.domain.MtkPartition
import dev.amtx.domain.MtkPartitionResponse
import dev.amtx.domain.DeviceMode
import dev.amtx.domain.ToolkitSnapshot
import dev.amtx.domain.ToolkitProtocol
import dev.amtx.domain.SavedFastbootCommand
import dev.amtx.domain.MAX_SAVED_FASTBOOT_COMMANDS
import dev.amtx.domain.validateSavedCommands
import java.nio.file.Files
import java.nio.file.Path
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.isActive
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.sync.Mutex as CoroutineMutex
import kotlinx.coroutines.sync.withLock as withCoroutineLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class HostCommandResult(val exitCode: Int, val output: String)

fun interface HostCommandRunner {
    fun run(executable: String, args: List<String>, timeoutMillis: Long): HostCommandResult
}

/** Executes the selected binary with an argument vector, never through a shell. */
class ProcessHostCommandRunner : HostCommandRunner {
    override fun run(executable: String, args: List<String>, timeoutMillis: Long): HostCommandResult {
        require(timeoutMillis > 0) { "timeoutMillis must be positive" }
        val process = ProcessBuilder(listOf(executable) + args).redirectErrorStream(true).start()
        val outputFuture = CompletableFuture.supplyAsync {
            process.inputStream.use(::readCommandOutput)
        }
        try {
            check(process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) { "Process timed out after $timeoutMillis ms" }
            val exitCode = process.exitValue()
            // EOF may be held by an inherited descendant pipe after the direct child exits.
            // This is a separate output-drain bound; incomplete output is never a successful result.
            val output = try {
                outputFuture.get(OUTPUT_DRAIN_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            } catch (timeout: TimeoutException) {
                throw IllegalStateException(
                    "Process exited with exit code $exitCode, but output did not close within $OUTPUT_DRAIN_TIMEOUT_MILLIS ms; a descendant may still hold the output pipe",
                    timeout,
                )
            }
            return HostCommandResult(exitCode, output)
        } finally {
            if (process.isAlive) {
                process.destroyForcibly()
                process.waitFor(2, TimeUnit.SECONDS)
            }
            process.inputStream.close()
            outputFuture.cancel(true)
        }
    }

    companion object {
        internal const val MAX_OUTPUT_BYTES = 1024 * 1024
        private const val OUTPUT_DRAIN_TIMEOUT_MILLIS = 2_000L
    }
}

/** Drains even oversized output, so a child cannot block after the capture limit. */
internal fun readCommandOutput(input: java.io.InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var truncated = false
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        val kept = minOf(count, ProcessHostCommandRunner.MAX_OUTPUT_BYTES - output.size())
        if (kept > 0) output.write(buffer, 0, kept)
        if (kept < count) truncated = true
    }
    return output.toString(Charsets.UTF_8) + if (truncated) "\n[Output truncated at 1 MiB]" else ""
}

/** Bundled Windows tools and native Penumbra share exclusive device access. */
class DesktopPlatformTools(
    private val timeoutMillis: Long = 15_000,
    private val commandRunner: HostCommandRunner = ProcessHostCommandRunner(),
    private val executableLocator: (String) -> String? = DesktopToolLocator::locate,
) : PlatformToolsConnector {
    private val savedCommandPreferences by lazy { java.util.prefs.Preferences.userNodeForPackage(DesktopPlatformTools::class.java).node("fastbootCommands") }
    private val forceFastbootMutex = CoroutineMutex()
    private val mtkLock = ReentrantLock()
    private var mtkDetecting = false
    private var adbServerUsed = false
    // Each connector owns its daemon; never stop another application's default ADB server.
    private val adbServerPort by lazy { java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { it.localPort.toString() } }
    private var mtkSession = 0L
    private var mtkSessionFiles: Pair<String, String?>? = null

    override val supportsMtkProbe: Boolean get() = true
    override val supportsForceFastboot: Boolean get() = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    override suspend fun forceFastboot(): String = forceFastbootMutex.withCoroutineLock {
        check(supportsForceFastboot) { "Force Fastboot is available on Windows only" }
        val binding = NativeEngine.bindings
        val cancelled = AtomicBoolean(false)
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancelled.set(true) }
            FORCE_FASTBOOT_EXECUTOR.execute {
                try {
                    val result = binding.forceFastboot(cancelled).decodeToString(throwOnInvalidSequence = true)
                    check(result == "READYTOO") { "Windows preloader returned an unexpected Force Fastboot result" }
                    if (continuation.isActive) continuation.resume("Preloader accepted FASTBOOT (READYTOO). Waiting for Fastboot device discovery.")
                } catch (failure: Throwable) {
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
            }
        }
    }
    override suspend fun loadSavedFastbootCommands(): List<SavedFastbootCommand> = withContext(Dispatchers.IO) {
        val preferences = savedCommandPreferences
        val generation = preferences.getLong("activeGeneration", 0L)
        val count = preferences.getInt("count.$generation", 0).coerceIn(0, MAX_SAVED_FASTBOOT_COMMANDS)
        (0 until count).mapNotNull { index ->
            val prefix = "item.$generation.$index"
            val name = preferences.get("$prefix.name", null)
            val command = preferences.get("$prefix.command", null)
            if (name == null || command == null) null else SavedFastbootCommand(name, command)
        }.let(::validateSavedCommands)
    }
    override suspend fun saveFastbootCommands(commands: List<SavedFastbootCommand>) = withContext(Dispatchers.IO) {
        val checked = validateSavedCommands(commands)
        val preferences = savedCommandPreferences
        val generation = preferences.getLong("activeGeneration", 0L) + 1L
        require(generation > 0) { "Fastboot command storage generation is exhausted" }
        checked.forEachIndexed { index, command ->
            val prefix = "item.$generation.$index"
            preferences.put("$prefix.name", command.name)
            preferences.put("$prefix.command", command.command)
        }
        preferences.putInt("count.$generation", checked.size)
        preferences.flush()
        preferences.putLong("activeGeneration", generation)
        preferences.flush()
    }
    override val supportsMtkPartitions: Boolean get() = true
    override val supportsMtkPartitionWrite: Boolean get() = true
    override val supportsMtkPartitionRead: Boolean get() = true
    override val supportsMtkPartitionErase: Boolean get() = true
    override val supportsFastbootFlash: Boolean get() = true
    override val supportsAdbActions: Boolean get() = true

    fun locate(tool: String): String? = executableLocator(tool)

    fun adbDevices(): Result<List<DeviceInfo>> = run("adb", "devices", "-l").map(PlatformDeviceParser::adb)
    fun fastbootDevices(): Result<List<DeviceInfo>> = run("fastboot", "devices", "-l").map(PlatformDeviceParser::fastboot)

    override suspend fun listAdbDevices(): List<DeviceInfo> = withContext(Dispatchers.IO) { adbDevices().getOrThrow() }
    override suspend fun listFastbootDevices(): List<DeviceInfo> = withContext(Dispatchers.IO) { fastbootDevices().getOrThrow() }

    override suspend fun beginMediaTekDetection() = withContext(Dispatchers.IO) { mtkLock.withLock {
        stopOwnedAdbServer()
        mtkDetecting = true
    } }

    override suspend fun endMediaTekDetection() = withContext(Dispatchers.IO) { mtkLock.withLock {
        mtkDetecting = false
    } }

    /** The same lock drains in-flight commands before USB ownership changes. */
    private fun stopOwnedAdbServer() {
        if (!adbServerUsed) return
        val binary = locate("adb") ?: error("Bundled ADB is unavailable; cannot release the owned USB scanner")
        val result = commandRunner.run(binary, adbServerArguments() + "kill-server", timeoutMillis)
        check(result.exitCode == 0) { "Cannot stop Amt-X ADB discovery: ${result.output}" }
        adbServerUsed = false
    }

    private fun adbServerArguments() = listOf("-H", "localhost", "-P", adbServerPort)

    override suspend fun connectMediaTek(daPath: String, authPath: String?): List<MtkPartition> =
        connectMediaTekWithPreloader(daPath, authPath, null)

    override suspend fun connectMediaTekWithPreloader(daPath: String, authPath: String?, preloaderPath: String?): List<MtkPartition> = withContext(Dispatchers.IO) { mtkLock.withLock {
        closeMtkSession()
        val da = readMtkFile(daPath, 64L * 1024 * 1024, "Download Agent")
        val auth = authPath?.takeIf(String::isNotBlank)?.let { readMtkFile(it, 16L * 1024 * 1024, "Authentication") }
        val preloader = preloaderPath?.takeIf(String::isNotBlank)?.let { readMtkFile(it, 64L * 1024 * 1024, "Preloader") }
        stopOwnedAdbServer()
        val handle = NativeEngine.bindings.connectMtkSessionWithPreloader(da, auth, preloader)
        check(handle > 0) { "Download Agent returned an invalid session" }
        try {
            val partitions = MtkPartitionResponse.parse(NativeEngine.bindings.listMtkSessionPartitions(handle).decodeToString(throwOnInvalidSequence = true))
            mtkSession = handle
            mtkSessionFiles = daPath to authPath?.takeIf(String::isNotBlank)
            partitions
        } catch (error: Throwable) {
            NativeEngine.bindings.closeMtkSession(handle)
            throw error
        }
    } }

    override suspend fun disconnectMediaTek() = withContext(Dispatchers.IO) { mtkLock.withLock { closeMtkSession(); stopOwnedAdbServer() } }

    private fun closeMtkSession() {
        val handle = mtkSession
        mtkSession = 0
        mtkSessionFiles = null
        if (handle != 0L) NativeEngine.bindings.closeMtkSession(handle)
    }

    /** Called while holding mtkLock, so a close cannot race with an operation. */
    private fun activeMtkCall(daPath: String, authPath: String?, operation: (Long) -> ByteArray): ByteArray? {
        if (mtkSession == 0L) return null
        check(mtkSessionFiles == (daPath to authPath?.takeIf(String::isNotBlank))) { "Download Agent selection changed; disconnect and reconnect" }
        return try {
            check(NativeEngine.bindings.isMtkSessionOpen(mtkSession)) { "Download Agent session ended; reconnect the device" }
            operation(mtkSession)
        } catch (error: Throwable) {
            closeMtkSession()
            throw error
        }
    }

    override suspend fun inspectDevice(device: DeviceInfo): ToolkitSnapshot = withContext(Dispatchers.IO) {
        validateDeviceId(device.id)
        when (device.mode) {
            DeviceMode.FASTBOOT -> inspectFastboot(device)
            DeviceMode.ADB -> {
                val properties = adb("-s", device.id, "shell", "getprop").getOrThrow()
                // Print names only; stderr must never become a fabricated partition name.
                val names = adb("-s", device.id, "shell", "ls -1 /dev/block/by-name 2>/dev/null || ls -1 /dev/block/bootdevice/by-name 2>/dev/null")
                val snapshot = ToolkitProtocol.adbInspectionSnapshot(device, properties, names.getOrDefault(""))
                if (names.isFailure) snapshot.copy(notes = snapshot.notes + "Partition names unavailable: ${names.exceptionOrNull()?.message}") else snapshot
            }
            else -> error("Select an ADB or Fastboot device")
        }
    }

    private fun inspectFastboot(device: DeviceInfo): ToolkitSnapshot {
        val notes = mutableListOf("Fastboot has no host-key authentication; successful queries verify a responsive peer.")
        val variables = linkedMapOf<String, String>()
        val all = fastboot("-s", device.id, "getvar", "all")
        if (all.getOrNull()?.length?.let { it > 512 * 1024 } == true) notes += "Variable output exceeded 512 KiB; inventory is partial."
        if (all.isSuccess) variables.putAll(ToolkitProtocol.parseFastbootVariables(all.getOrThrow().take(512 * 1024)))
        else notes += "getvar all unavailable: ${all.exceptionOrNull()?.message}"
        var responsive = variables.isNotEmpty() || all.isSuccess
        fun query(name: String): String? {
            val response = fastboot("-s", device.id, "getvar", name)
            if (response.isFailure) return null
            responsive = true
            return ToolkitProtocol.parseFastbootVariables(response.getOrThrow().take(512 * 1024))[name]
        }
        for (name in ToolkitProtocol.fastbootVariables) {
            if (name !in variables) query(name)?.let { variables[name] = it }
        }
        check(responsive) { "Fastboot peer did not answer inspection queries: ${all.exceptionOrNull()?.message}" }
        if (variables.keys.none { it.startsWith("partition-size:") }) {
            notes += "Partition inventory is partial: this bootloader did not enumerate sizes; only successful candidate probes are listed."
            for (base in ToolkitProtocol.commonPartitions) {
                val slot = variables["has-slot:$base"] ?: query("has-slot:$base")?.also { variables["has-slot:$base"] = it }
                val candidates = when {
                    slot.equals("yes", true) -> listOf("${base}_a", "${base}_b")
                    slot.equals("no", true) -> listOf(base)
                    else -> listOf(base, "${base}_a", "${base}_b")
                }
                for (name in candidates) query("partition-size:$name")?.let { variables["partition-size:$name"] = it }
            }
        } else {
            notes += "Partition inventory contains only sizes reported by this bootloader."
            val names = variables.keys.filter { it.startsWith("partition-size:") }.map { it.removePrefix("partition-size:") }
            for (name in names) {
                val base = if (name.endsWith("_a") || name.endsWith("_b")) name.dropLast(2) else name
                val slot = variables["has-slot:$base"] ?: query("has-slot:$base")?.also { variables["has-slot:$base"] = it }
                // Some bootloaders enumerate only the current slot in getvar all.
                // Publish the counterpart only after its own successful size query.
                if (name != base || slot.equals("yes", true)) {
                    for (candidate in listOf("${base}_a", "${base}_b")) {
                        if ("partition-size:$candidate" !in variables) {
                            query("partition-size:$candidate")?.let { variables["partition-size:$candidate"] = it }
                        }
                    }
                }
            }
        }
        check(responsive) { "Fastboot peer did not answer inspection queries: ${all.exceptionOrNull()?.message}" }
        return ToolkitProtocol.fastbootSnapshot(device, variables, notes)
    }

    override suspend fun executeDeviceCommand(deviceId: String, mode: DeviceMode, command: String): String = withContext(Dispatchers.IO) {
        validateDeviceId(deviceId)
        ToolkitProtocol.validateCommand(command)
        when (mode) {
            DeviceMode.ADB -> runTimed("adb", maxOf(timeoutMillis, 600_000), listOf("-s", deviceId, "shell", command)).getOrThrow()
            DeviceMode.FASTBOOT -> runTimed("fastboot", maxOf(timeoutMillis, 600_000), listOf("-s", deviceId) + fastbootCommandArguments(command)).getOrThrow()
            else -> error("Select an ADB or Fastboot device")
        }
    }
    override suspend fun probeMediaTekDevice(): String = withContext(Dispatchers.IO) { mtkLock.withLock {
        check(mtkSession == 0L) { "Disconnect the active Download Agent session before identification" }
        stopOwnedAdbServer()
        dev.amtx.domain.MtkIdentificationResponse.parse(
            NativeEngine.bindings.probeMtk().decodeToString(throwOnInvalidSequence = true),
        )
    } }

    override suspend fun listMediaTekPartitions(daPath: String, authPath: String?): List<MtkPartition> = withContext(Dispatchers.IO) { mtkLock.withLock {
        val bytes = activeMtkCall(daPath, authPath) { NativeEngine.bindings.listMtkSessionPartitions(it) } ?: run {
            val da = readMtkFile(daPath, 64L * 1024 * 1024, "Download Agent")
            val auth = authPath?.takeIf(String::isNotBlank)?.let { readMtkFile(it, 16L * 1024 * 1024, "Authentication") }
            stopOwnedAdbServer()
            NativeEngine.bindings.listMtkPartitions(da, auth)
        }
        val response = bytes.decodeToString(throwOnInvalidSequence = true)
        MtkPartitionResponse.parse(response)
    } }

    override suspend fun flashMediaTekPartition(
        daPath: String, authPath: String?, partition: String, imagePath: String, onProgress: (Long, Long) -> Unit,
    ): String = withContext(Dispatchers.IO) { mtkLock.withLock {
        require(partition.matches(Regex("[A-Za-z0-9_.-]{1,128}"))) { "Select a valid partition" }
        require(imagePath.isNotBlank() && '\u0000' !in imagePath) { "Select a valid image file" }
        val image = Path.of(imagePath)
        require(Files.isRegularFile(image) && Files.isReadable(image) && Files.size(image) > 0) { "Image file cannot be read or is empty" }
        val listener = MtkProgressListener { completed, total -> if (total > 0) onProgress(completed.coerceIn(0, total), total) }
        val response = (activeMtkCall(daPath, authPath) { handle -> NativeEngine.bindings.flashMtkSessionPartition(handle, partition, imagePath, listener) } ?: run {
            val da = readMtkFile(daPath, 64L * 1024 * 1024, "Download Agent")
            val auth = authPath?.takeIf(String::isNotBlank)?.let { readMtkFile(it, 16L * 1024 * 1024, "Authentication") }
            stopOwnedAdbServer()
            NativeEngine.bindings.flashMtkPartition(da, auth, partition, imagePath, listener)
        }).decodeToString(throwOnInvalidSequence = true)
        val written = MtkOperationResponse.parse(response, "AMTXWRITE", partition)
        "Wrote $written bytes to $partition"
    } }

    override suspend fun readMediaTekPartition(
        daPath: String, authPath: String?, partition: String, outputPath: String, onProgress: (Long, Long) -> Unit,
    ): String = withContext(Dispatchers.IO) { mtkLock.withLock {
        require(partition.matches(Regex("[A-Za-z0-9_.-]{1,128}"))) { "Select a valid partition" }
        require(outputPath.isNotBlank() && '\u0000' !in outputPath) { "Select a valid output file" }
        val output = Path.of(outputPath).toAbsolutePath()
        require(!Files.exists(output, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { "Output file already exists; select a new file" }
        val parent = output.parent
        require(parent != null && Files.isDirectory(parent) && Files.isWritable(parent)) { "Output directory is not writable" }
        val listener = MtkProgressListener { completed, total -> if (total > 0) onProgress(completed.coerceIn(0, total), total) }
        val response = (activeMtkCall(daPath, authPath) { handle -> NativeEngine.bindings.readMtkSessionPartition(handle, partition, output.toString(), Long.MAX_VALUE, listener) } ?: run {
            val da = readMtkFile(daPath, 64L * 1024 * 1024, "Download Agent")
            val auth = authPath?.takeIf(String::isNotBlank)?.let { readMtkFile(it, 16L * 1024 * 1024, "Authentication") }
            stopOwnedAdbServer()
            NativeEngine.bindings.readMtkPartition(da, auth, partition, output.toString(), listener)
        }).decodeToString(throwOnInvalidSequence = true)
        val read = MtkOperationResponse.parse(response, "AMTXREAD", partition)
        "Read $read bytes from $partition to $output"
    } }

    override suspend fun eraseMediaTekPartition(
        daPath: String, authPath: String?, partition: String, onProgress: (Long, Long) -> Unit,
    ): String = withContext(Dispatchers.IO) { mtkLock.withLock {
        require(partition.matches(Regex("[A-Za-z0-9_.-]{1,128}"))) { "Select a valid partition" }
        val listener = MtkProgressListener { completed, total -> if (total > 0) onProgress(completed.coerceIn(0, total), total) }
        val response = (activeMtkCall(daPath, authPath) { handle -> NativeEngine.bindings.eraseMtkSessionPartition(handle, partition, listener) } ?: run {
            val da = readMtkFile(daPath, 64L * 1024 * 1024, "Download Agent")
            val auth = authPath?.takeIf(String::isNotBlank)?.let { readMtkFile(it, 16L * 1024 * 1024, "Authentication") }
            stopOwnedAdbServer()
            NativeEngine.bindings.eraseMtkPartition(da, auth, partition, listener)
        }).decodeToString(throwOnInvalidSequence = true)
        val erased = MtkOperationResponse.parse(response, "AMTXERASE", partition)
        "Raw-erased $erased bytes from $partition"
    } }

    fun adb(vararg args: String): Result<String> = run("adb", *args)
    fun fastboot(vararg args: String): Result<String> = run("fastboot", *args)

    override suspend fun rebootAdbDevice(deviceId: String, toBootloader: Boolean): String = withContext(Dispatchers.IO) {
        require(deviceId.isNotBlank() && '\u0000' !in deviceId) { "Select a valid ADB device first" }
        if (toBootloader) adb("-s", deviceId, "reboot", "bootloader").getOrThrow()
        else adb("-s", deviceId, "reboot").getOrThrow()
    }

    override suspend fun flashFastbootPartition(deviceId: String, partition: String, imagePath: String): String = withContext(Dispatchers.IO) {
        require(deviceId.isNotBlank()) { "Select a Fastboot device first" }
        FastbootFlashPlan.validatePartition(partition)
        validateFastbootImage(imagePath)
        runTimed("fastboot", maxOf(timeoutMillis, 600_000), listOf("-s", deviceId, "flash", partition, imagePath)).getOrThrow()
    }

    override suspend fun validateMediaTekImage(imagePath: String, maximumBytes: Long) = withContext(Dispatchers.IO) {
        require(maximumBytes > 0) { "Selected partition must have a positive capacity" }
        require(imagePath.isNotBlank() && '\u0000' !in imagePath) { "Select a valid image file" }
        val image = File(imagePath)
        require(image.isFile && image.canRead()) { "Image file cannot be read: $imagePath" }
        require(image.length() in 1..maximumBytes) { "Image file must be nonempty and fit the selected partition" }
        image.inputStream().use { require(it.read() >= 0) { "Image file is empty: $imagePath" } }
    }

    override suspend fun validateFastbootImage(imagePath: String) = withContext(Dispatchers.IO) {
        require(imagePath.isNotBlank() && '\u0000' !in imagePath) { "Select a valid image file" }
        val image = File(imagePath)
        require(image.isFile && image.canRead()) { "Image file cannot be read: $imagePath" }
        require(image.length() > 0) { "Image file is empty: $imagePath" }
        image.inputStream().use { require(it.read() >= 0) { "Image file is empty: $imagePath" } }
    }

    private fun run(tool: String, vararg args: String): Result<String> = runTimed(tool, timeoutMillis, args.toList())

    private fun runTimed(tool: String, timeout: Long, args: List<String>): Result<String> = runCatching { mtkLock.withLock {
        check(!mtkDetecting && mtkSession == 0L) { "Stop MediaTek detection and disconnect its session before using ADB or Fastboot" }
        require(args.none { '\u0000' in it }) { "Arguments cannot contain NUL characters" }
        val binary = locate(tool) ?: error("$tool is unavailable; check the bundled platform-tools payload")
        val commandArgs = if (tool == "adb") {
            adbServerUsed = true
            adbServerArguments() + args
        } else args
        val result = commandRunner.run(binary, commandArgs, timeout)
        check(result.exitCode == 0) { result.output.ifBlank { "$tool exited with ${result.exitCode}" } }
        result.output
    } }

    companion object {
        private val FORCE_FASTBOOT_EXECUTOR = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "amtx-force-fastboot").apply { isDaemon = true }
        }

        fun locateOnPath(
            tool: String,
            path: String = System.getenv("PATH").orEmpty(),
            osName: String = System.getProperty("os.name"),
            pathSeparator: String = File.pathSeparator,
        ): String? {
            val executable = if (osName.startsWith("Windows", ignoreCase = true)) "$tool.exe" else tool
            return path.split(pathSeparator).asSequence()
                .filter(String::isNotBlank)
                .map { File(it, executable) }
                .firstOrNull { it.isFile && (osName.startsWith("Windows", true) || it.canExecute()) }
                ?.absolutePath
        }
    }
}

/** Exact versioned operation envelope: do not accept partial or ambiguous success responses. */

private fun validateDeviceId(deviceId: String) {
    require(deviceId.isNotBlank() && '\u0000' !in deviceId) { "Select a valid device" }
}

/** Tokenization only: quotes group argv, with no host shell expansion or evaluation. */
internal fun fastbootCommandArguments(command: String): List<String> {
    ToolkitProtocol.validateCommand(command)
    val tokens = mutableListOf<String>()
    val token = StringBuilder()
    var quote: Char? = null
    var escaped = false
    var started = false
    val text = command.trim()
    for ((index, char) in text.withIndex()) {
        if (escaped) { token.append(char); escaped = false; started = true; continue }
        val next = text.getOrNull(index + 1)
        // Preserve Windows paths. Backslash escapes only grouping syntax.
        if (char == '\\' && quote != '\'' && (next == quote || quote == null && (next?.isWhitespace() == true || next == '\'' || next == '"'))) { escaped = true; started = true; continue }
        if (quote != null) { if (char == quote) quote = null else token.append(char); started = true; continue }
        when {
            char == '\'' || char == '"' -> { quote = char; started = true }
            char.isWhitespace() -> if (started) { tokens += token.toString(); token.clear(); started = false }
            else -> { token.append(char); started = true }
        }
    }
    require(!escaped && quote == null) { "Unterminated Fastboot command quote or escape" }
    if (started) tokens += token.toString()
    require(tokens.isNotEmpty() && tokens.none(String::isEmpty)) { "Enter a Fastboot command" }
    if (tokens.firstOrNull()?.equals("fastboot", ignoreCase = true) == true) {
        tokens.removeAt(0)
        require(tokens.isNotEmpty()) { "Enter a Fastboot command" }
    }
    require(tokens.none { it == "-s" || it.startsWith("-s") || it == "--serial" || it.startsWith("--serial=") || it == "--transport-id" || it.startsWith("--transport-id=") }) { "The device selector cannot be overridden" }
    require(!tokens.first().startsWith('-')) { "Enter the device command before its options" }
    if (tokens.size == 1) {
        val wire = tokens.single()
        for (prefix in listOf("getvar:", "erase:", "set_active:")) {
            if (wire.startsWith(prefix)) {
                val argument = wire.removePrefix(prefix)
                require(argument.isNotBlank() && !argument.startsWith('-')) { "Missing or invalid Fastboot argument" }
                return listOf(prefix.dropLast(1), argument)
            }
        }
        if (wire == "reboot-bootloader") return listOf("reboot", "bootloader")
        if (wire == "reboot-fastboot") return listOf("reboot", "fastboot")
        require(':' !in wire) { "This wire command requires CLI arguments or a binary transfer; use the partition tools" }
    }
    return tokens
}

private fun readMtkFile(path: String, maximum: Long, label: String): ByteArray {
    require(path.isNotBlank() && '\u0000' !in path) { "Select a valid $label file" }
    val file = Path.of(path)
    require(Files.isRegularFile(file) && Files.isReadable(file)) { "$label file cannot be read" }
    val size = Files.size(file)
    require(size in 1..maximum) { "$label must be between 1 byte and $maximum bytes" }
    val output = ByteArrayOutputStream(size.toInt())
    Files.newInputStream(file).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size().toLong() + count <= maximum) { "$label file grew beyond its size limit while reading" }
            output.write(buffer, 0, count)
        }
    }
    require(output.size() > 0) { "$label file is empty" }
    return output.toByteArray()
}
