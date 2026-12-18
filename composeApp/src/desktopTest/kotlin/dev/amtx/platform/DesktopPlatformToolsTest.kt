package dev.amtx.platform

import dev.amtx.domain.MtkOperationResponse
import dev.amtx.domain.DeviceInfo
import dev.amtx.domain.DeviceMode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import java.nio.file.Files

class DesktopPlatformToolsTest {
    @Test
    fun mediaTekDetectionDrainsRunningCommandBeforeStoppingAdb(): Unit = kotlinx.coroutines.runBlocking {
        val commandEntered = java.util.concurrent.CountDownLatch(1)
        val releaseCommand = java.util.concurrent.CountDownLatch(1)
        val detectionAttempted = java.util.concurrent.CountDownLatch(1)
        val events = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { _, args, _ ->
            if (args.last() == "kill-server") {
                events.add("stop-adb")
            } else {
                events.add("command-start")
                commandEntered.countDown()
                check(releaseCommand.await(5, java.util.concurrent.TimeUnit.SECONDS)) { "Command was not released" }
                events.add("command-end")
            }
            HostCommandResult(0, "")
        }, executableLocator = { it })
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val command = executor.submit<Unit> { tools.adbDevices().getOrThrow(); Unit }
            assertTrue(commandEntered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            val detection = executor.submit<Unit> {
                kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    detectionAttempted.countDown()
                    tools.beginMediaTekDetection()
                }
                events.add("detection-ready")
            }
            assertTrue(detectionAttempted.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertFailsWith<java.util.concurrent.TimeoutException> {
                detection.get(150, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
            assertEquals(listOf("command-start"), events.toList())
            releaseCommand.countDown()
            command.get(5, java.util.concurrent.TimeUnit.SECONDS)
            detection.get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(listOf("command-start", "command-end", "stop-adb", "detection-ready"), events.toList())
            assertTrue(tools.fastbootDevices().isFailure)
        } finally {
            releaseCommand.countDown()
            executor.shutdownNow()
            executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)
            tools.endMediaTekDetection()
        }
    }

    @Test
    fun mediaTekDetectionStopsOnlyOwnedAdbAndBlocksCompetingCommands(): Unit = kotlinx.coroutines.runBlocking {
        val calls = mutableListOf<Pair<String, List<String>>>()
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { binary, args, _ ->
            calls += binary to args
            HostCommandResult(0, "")
        }, executableLocator = { it })
        tools.adbDevices().getOrThrow()
        val port = calls.single().second.take(4)
        assertEquals(listOf("-H", "localhost", "-P"), port.take(3))
        assertTrue(port.last().toInt() > 0)
        tools.beginMediaTekDetection()
        assertEquals("adb" to (port + "kill-server"), calls.last())
        assertEquals(2, calls.size)
        assertTrue(tools.adbDevices().isFailure)
        assertTrue(tools.fastbootDevices().isFailure)
        assertEquals(2, calls.size)
        tools.endMediaTekDetection()
        tools.fastbootDevices().getOrThrow()
        assertEquals("fastboot", calls.last().first)
    }

    @Test
    fun mediaTekDetectionDoesNotStartAdbAndStopFailurePreventsDiscovery(): Unit = kotlinx.coroutines.runBlocking {
        var calls = 0
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { _, args, _ ->
            calls++
            HostCommandResult(if (args.last() == "kill-server") 1 else 0, "stop failed")
        }, executableLocator = { it })
        tools.beginMediaTekDetection()
        tools.endMediaTekDetection()
        assertEquals(0, calls)
        tools.adbDevices().getOrThrow()
        assertFailsWith<IllegalStateException> { tools.beginMediaTekDetection() }
        assertEquals(2, calls)
    }

    @Test
    fun subprocessOutputIsBoundedButFullyDrained() {
        val input = java.io.ByteArrayInputStream(ByteArray(ProcessHostCommandRunner.MAX_OUTPUT_BYTES + 100_000) { 'x'.code.toByte() })
        val captured = readCommandOutput(input)
        assertEquals(0, input.available())
        assertEquals(ProcessHostCommandRunner.MAX_OUTPUT_BYTES, captured.substringBefore('\n').length)
        assertTrue(captured.endsWith("[Output truncated at 1 MiB]"))
        assertEquals("short output", readCommandOutput("short output".byteInputStream()))
    }

    @Test
    fun disconnectIsIdempotentBeforeConnectingAndInvalidDaDoesNotCreateSession(): Unit = kotlinx.coroutines.runBlocking {
        val tools = DesktopPlatformTools()
        tools.disconnectMediaTek()
        assertFailsWith<IllegalArgumentException> { tools.connectMediaTek("missing-da-file.bin", null) }
        tools.disconnectMediaTek()
    }

    @Test
    fun inspectionUsesSelectedFastbootPeerAndReportedPartitionGeometry(): Unit = kotlinx.coroutines.runBlocking {
        val calls = mutableListOf<List<String>>()
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, args, _ ->
                calls += args
                when (args.takeLast(2)) {
                    listOf("getvar", "all") -> HostCommandResult(0, "(bootloader) product: pixel\n(bootloader) current-slot: a\n(bootloader) partition-size:boot_a: 0x200000\n(bootloader) partition-size:boot_b: 0x200000\nFinished. Total time: 0.001s\n")
                    else -> HostCommandResult(1, "unknown variable")
                }
            }, executableLocator = { it },
        )
        val device = DeviceInfo("serial with spaces", mode = DeviceMode.FASTBOOT, transport = "Fastboot")
        val snapshot = tools.inspectDevice(device)
        assertEquals("pixel", snapshot.information["product"])
        assertEquals(listOf("boot_a", "boot_b"), snapshot.partitions.map { it.name })
        assertTrue(snapshot.partitions.all { it.sizeBytes == 0x200000L })
        assertTrue(calls.all { it.take(2) == listOf("-s", device.id) })
        assertTrue(snapshot.notes.any { it.contains("no host-key authentication") })
        assertFalse(snapshot.information.containsKey("Finished. Total time"))
    }

    @Test
    fun unsupportedAllFallsBackToObservedCandidatePartitionsAndMarksPartialInventory(): Unit = kotlinx.coroutines.runBlocking {
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, args, _ ->
                when (args.last()) {
                    "all" -> HostCommandResult(1, "unknown variable")
                    "product" -> HostCommandResult(0, "product: test-device")
                    "has-slot:boot" -> HostCommandResult(0, "(bootloader) has-slot:boot: yes")
                    "partition-size:boot_a" -> HostCommandResult(0, "(bootloader) partition-size:boot_a: 00001000")
                    "partition-size:boot_b" -> HostCommandResult(0, "(bootloader) partition-size:boot_b: 00001000")
                    else -> HostCommandResult(1, "not supported")
                }
            }, executableLocator = { it },
        )
        val snapshot = tools.inspectDevice(DeviceInfo("one", mode = DeviceMode.FASTBOOT, transport = "Fastboot"))
        assertEquals(listOf("boot_a", "boot_b"), snapshot.partitions.map { it.name })
        assertTrue(snapshot.notes.any { it.contains("partial") })
        assertFalse(snapshot.partitions.any { it.name == "system" })
    }

    @Test
    fun missingHasSlotSupportStillDiscoversPositivelyObservedSlotPairs(): Unit = kotlinx.coroutines.runBlocking {
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { _, args, _ ->
            when (args.last()) {
                "product" -> HostCommandResult(0, "product: model")
                "partition-size:boot_a" -> HostCommandResult(0, "partition-size:boot_a: 0x1000")
                "partition-size:boot_b" -> HostCommandResult(0, "partition-size:boot_b: 0x1000")
                else -> HostCommandResult(1, "Variable unsupported")
            }
        }, executableLocator = { it })
        val snapshot = tools.inspectDevice(DeviceInfo("serial", mode = DeviceMode.FASTBOOT, transport = "Fastboot"))
        assertEquals(listOf("boot_a", "boot_b"), snapshot.partitions.map { it.name })
        assertEquals(listOf("boot_a", "boot_b"), dev.amtx.domain.ToolkitSlots.targets("boot_a", dev.amtx.domain.SlotChoice.BOTH, snapshot.partitions))
    }

    @Test
    fun partialAllInventoryProbesTheMissingSlotWithoutInventingPartitions(): Unit = kotlinx.coroutines.runBlocking {
        val calls = mutableListOf<List<String>>()
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { _, args, _ ->
            calls += args
            when (args.last()) {
                "all" -> HostCommandResult(0, "partition-size:boot_a: 0x1000\npartition-size:vendor_a: 0x2000\n")
                "partition-size:boot_b" -> HostCommandResult(0, "partition-size:boot_b: 0x1000")
                else -> HostCommandResult(1, "Variable unsupported")
            }
        }, executableLocator = { it })
        val snapshot = tools.inspectDevice(DeviceInfo("serial", mode = DeviceMode.FASTBOOT, transport = "Fastboot"))
        assertEquals(listOf("boot_a", "vendor_a", "boot_b"), snapshot.partitions.map { it.name })
        assertEquals(listOf("boot_a", "boot_b"), dev.amtx.domain.ToolkitSlots.targets("boot_a", dev.amtx.domain.SlotChoice.BOTH, snapshot.partitions))
        assertFalse(snapshot.partitions.any { it.name == "vendor_b" })
        assertTrue(calls.any { it.takeLast(2) == listOf("getvar", "has-slot:boot") })
    }

    @Test
    fun terminalPreservesWindowsUncPaths() {
        val path = """\\server\firmware files\boot.img"""
        assertEquals(listOf("flash", "boot", path), fastbootCommandArguments("flash boot \"$path\""))
    }

    @Test
    fun fastbootCommandAcceptsExecutablePrefixAndSpacedReboot() {
        assertEquals(listOf("reboot", "bootloader"), fastbootCommandArguments("fastboot reboot bootloader"))
        assertEquals(listOf("reboot", "bootloader"), fastbootCommandArguments("reboot bootloader"))
    }

    @Test
    fun unresponsiveFastbootPeerDoesNotReturnAnEmptySuccessfulSnapshot(): Unit = kotlinx.coroutines.runBlocking {
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { _, _, _ -> HostCommandResult(1, "no devices") }, executableLocator = { it })
        assertFailsWith<IllegalStateException> { tools.inspectDevice(DeviceInfo("missing", mode = DeviceMode.FASTBOOT, transport = "Fastboot")) }
    }

    @Test
    fun adbInspectionUsesDeviceShellAndRetainsListingPermissionFailure(): Unit = kotlinx.coroutines.runBlocking {
        val calls = mutableListOf<List<String>>()
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { _, args, _ ->
            calls += args
            if (args.last() == "getprop") HostCommandResult(0, "[ro.product.model]: [Example]\n[ro.boot.slot_suffix]: [_a]")
            else HostCommandResult(1, "permission denied")
        }, executableLocator = { it })
        val snapshot = tools.inspectDevice(DeviceInfo("serial", mode = DeviceMode.ADB, transport = "ADB"))
        assertEquals("Example", snapshot.information["ro.product.model"])
        assertTrue(snapshot.partitions.isEmpty())
        assertTrue(snapshot.notes.any { it.contains("permission denied") })
        assertTrue(calls.all { it.drop(4).take(3) == listOf("-s", "serial", "shell") })
    }

    @Test
    fun terminalPreservesAdbShellTextAndMapsFastbootWireCommandsWithoutHostShell(): Unit = kotlinx.coroutines.runBlocking {
        val calls = mutableListOf<List<String>>()
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { _, args, timeout -> calls += args; assertTrue(timeout >= 120_000); HostCommandResult(0, "ok") }, executableLocator = { it })
        val shell = "printf '%s' '\$(id)' ; echo device-shell"
        tools.executeDeviceCommand("serial", DeviceMode.ADB, shell)
        tools.executeDeviceCommand("serial", DeviceMode.FASTBOOT, "getvar:all")
        tools.executeDeviceCommand("serial", DeviceMode.FASTBOOT, "erase:cache")
        tools.executeDeviceCommand("serial", DeviceMode.FASTBOOT, "set_active:b")
        tools.executeDeviceCommand("serial", DeviceMode.FASTBOOT, "reboot-bootloader")
        tools.executeDeviceCommand("serial", DeviceMode.FASTBOOT, "oem 'test with spaces' '\$(host)' ")
        assertEquals(listOf("-s", "serial", "shell", shell), calls[0].drop(4))
        assertEquals(listOf("-s", "serial", "getvar", "all"), calls[1])
        assertEquals(listOf("-s", "serial", "erase", "cache"), calls[2])
        assertEquals(listOf("-s", "serial", "set_active", "b"), calls[3])
        assertEquals(listOf("-s", "serial", "reboot", "bootloader"), calls[4])
        assertEquals(listOf("-s", "serial", "oem", "test with spaces", "\$(host)"), calls[5])
        assertEquals(listOf("flash", "boot", "C:\\firmware files\\boot.img"), fastbootCommandArguments("flash boot \"C:\\firmware files\\boot.img\""))
    }

    @Test
    fun malformedFastbootCommandsAndDeviceOverridesNeverExecute(): Unit = kotlinx.coroutines.runBlocking {
        var calls = 0
        val tools = DesktopPlatformTools(commandRunner = HostCommandRunner { _, _, _ -> calls++; HostCommandResult(0, "") }, executableLocator = { it })
        for (command in listOf("oem 'unclosed", "erase:", "getvar:--serial=other", "-s other erase cache", "erase cache --serial=other", "erase cache -sother", "download:00001000", "reboot\nbootloader")) {
            assertFailsWith<IllegalArgumentException>(command) { tools.executeDeviceCommand("serial", DeviceMode.FASTBOOT, command) }
        }
        assertFailsWith<IllegalArgumentException> { tools.executeDeviceCommand("bad\u0000id", DeviceMode.ADB, "id") }
        assertEquals(0, calls)
    }
    @Test
    fun mtkReadRejectsExistingDestinationWithoutTouchingItsContents(): Unit = kotlinx.coroutines.runBlocking {
        val destination = Files.createTempFile("amtx-existing-backup", ".img")
        val contents = byteArrayOf(1, 3, 5, 7)
        Files.write(destination, contents)
        try {
            assertFailsWith<IllegalArgumentException> {
                DesktopPlatformTools().readMediaTekPartition("missing-da.bin", null, "boot", destination.toString()) { _, _ -> }
            }
            kotlin.test.assertContentEquals(contents, Files.readAllBytes(destination))
        } finally { Files.deleteIfExists(destination) }
    }

    @Test
    fun mtkReadAndEraseRejectUnsafeTargetsBeforeNativeDiscovery(): Unit = kotlinx.coroutines.runBlocking {
        val tools = DesktopPlatformTools()
        for (partition in listOf("", "../boot", "boot\nuserdata", "a".repeat(129))) {
            assertFailsWith<IllegalArgumentException> {
                tools.readMediaTekPartition("missing-da.bin", null, partition, "unused.img") { _, _ -> }
            }
            assertFailsWith<IllegalArgumentException> {
                tools.eraseMediaTekPartition("missing-da.bin", null, partition) { _, _ -> }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            tools.readMediaTekPartition("missing-da.bin", null, "boot", "bad\u0000path") { _, _ -> }
        }
    }

    @Test
    fun mtkSuccessEnvelopeBindsOperationPartitionVersionAndByteCount() {
        for (tag in listOf("AMTXWRITE", "AMTXREAD", "AMTXERASE")) {
            val valid = "$tag\t1\npartition\tboot_a\nbytes\t4096\n"
            assertEquals(4096L, MtkOperationResponse.parse(valid, tag, "boot_a"))
            val malformed = listOf(
                valid.replace("\t1\n", "\t2\n"), valid.replace("boot_a", "boot_b"),
                valid.replace(tag, "OTHER"), valid.dropLast(1), valid + "extra\n",
                valid.replace("4096", "0"), valid.replace("4096", "-1"),
                valid.replace("4096", "+1"), valid.replace("4096", "1\t2"),
                valid.replace("4096", "9223372036854775808"), valid.replace("4096", "9".repeat(513)),
            )
            for (response in malformed) {
                assertFailsWith<IllegalArgumentException> { MtkOperationResponse.parse(response, tag, "boot_a") }
            }
        }
    }

    @Test
    fun adbRebootActionsUseSelectedDeviceAndSeparateArguments(): Unit = kotlinx.coroutines.runBlocking {
        val captured = mutableListOf<List<String>>()
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, args, _ -> captured += args; HostCommandResult(0, "") },
            executableLocator = { "adb" },
        )
        tools.rebootAdbDevice("serial with spaces")
        tools.rebootAdbDevice("serial with spaces", toBootloader = true)
        assertEquals(
            listOf(
                listOf("-s", "serial with spaces", "reboot"),
                listOf("-s", "serial with spaces", "reboot", "bootloader"),
            ),
            captured.map { it.drop(4) },
        )
    }

    @Test
    fun adbRebootRejectsBlankAndNulDeviceIdsBeforeExecution(): Unit = kotlinx.coroutines.runBlocking {
        var invoked = false
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, _, _ -> invoked = true; HostCommandResult(0, "") },
            executableLocator = { "adb" },
        )
        assertFailsWith<IllegalArgumentException> { tools.rebootAdbDevice(" ") }
        assertFailsWith<IllegalArgumentException> { tools.rebootAdbDevice("bad\u0000id") }
        assertFalse(invoked)
    }

    @Test
    fun mediaTekImagePreflightChecksCapacityAndReadabilityWithoutFastbootSizeLimit(): Unit = kotlinx.coroutines.runBlocking {
        val image = Files.createTempFile("amtx-mtk-preflight", ".img")
        val directory = Files.createTempDirectory("amtx-mtk-nonfile")
        val largeImage = directory.resolve("large.img")
        var invoked = false
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, _, _ -> invoked = true; HostCommandResult(0, "") },
            executableLocator = { "fastboot" },
        )
        try {
            assertFailsWith<IllegalArgumentException> { tools.validateMediaTekImage(image.toString(), 1024) }
            Files.write(image, byteArrayOf(1, 2, 3, 4))
            tools.validateMediaTekImage(image.toString(), 4)
            assertFailsWith<IllegalArgumentException> { tools.validateMediaTekImage(image.toString(), 3) }
            assertFailsWith<IllegalArgumentException> { tools.validateMediaTekImage(image.toString(), 0) }
            assertFailsWith<IllegalArgumentException> { tools.validateMediaTekImage(directory.toString(), 1024) }
            assertFailsWith<IllegalArgumentException> { tools.validateMediaTekImage(directory.resolve("missing.img").toString(), 1024) }
            // A filesystem hole verifies 64-bit MTK sizing without allocating a >4GiB buffer/file payload.
            val largeSize = 0x1_0000_0000L + 1
            java.nio.channels.FileChannel.open(largeImage, java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.SPARSE).use { channel ->
                channel.position(largeSize - 1)
                channel.write(java.nio.ByteBuffer.wrap(byteArrayOf(1)))
            }
            tools.validateMediaTekImage(largeImage.toString(), largeSize)
            assertFailsWith<IllegalArgumentException> { tools.validateMediaTekImage(largeImage.toString(), largeSize - 1) }
            assertFalse(invoked)
        } finally {
            Files.deleteIfExists(image)
            Files.deleteIfExists(largeImage)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun fastbootPartitionFlashUsesValidatedTargetAndArgumentVector(): Unit = kotlinx.coroutines.runBlocking {
        val image = Files.createTempFile("amtx-boot", ".img")
        Files.write(image, byteArrayOf(1, 2, 3, 4))
        var captured = emptyList<String>()
        try {
            val tools = DesktopPlatformTools(
                commandRunner = HostCommandRunner { _, args, _ -> captured = args; HostCommandResult(0, "OKAY") },
                executableLocator = { "fastboot" },
            )
            assertEquals("OKAY", tools.flashFastbootPartition("serial 1", "boot_a", image.toString()))
            assertEquals(listOf("-s", "serial 1", "flash", "boot_a", image.toString()), captured)
        } finally {
            Files.deleteIfExists(image)
        }
    }

    @Test
    fun fastbootPartitionFlashRejectsInvalidPartitionAndMissingImageBeforeExecution(): Unit = kotlinx.coroutines.runBlocking {
        var invoked = false
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, _, _ -> invoked = true; HostCommandResult(0, "") },
            executableLocator = { "fastboot" },
        )
        assertFailsWith<IllegalArgumentException> { tools.flashFastbootPartition("serial", "../boot", "missing.img") }
        assertFailsWith<IllegalArgumentException> { tools.flashFastbootPartition("serial", "boot", "missing.img") }
        assertFalse(invoked)
    }

    @Test
    fun passesArgumentsAsSeparateTokensAndReturnsOutput() {
        var capturedExecutable = ""
        var capturedArgs = emptyList<String>()
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { executable, args, timeout ->
                capturedExecutable = executable
                capturedArgs = args
                assertEquals(15_000L, timeout)
                HostCommandResult(0, "ok\n")
            },
            executableLocator = { "/tools/$it" },
        )
        assertEquals("ok\n", tools.adb("-s", "serial with spaces", "reboot").getOrThrow())
        assertEquals("/tools/adb", capturedExecutable)
        assertEquals(listOf("-s", "serial with spaces", "reboot"), capturedArgs.drop(4))
    }

    @Test
    fun reportsMissingBinaryAndNonzeroExitCode() {
        val missing = DesktopPlatformTools(executableLocator = { null })
        assertEquals("fastboot is unavailable; check the bundled platform-tools payload", missing.fastboot("devices").exceptionOrNull()?.message)
        val failing = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, _, _ -> HostCommandResult(7, "device rejected") },
            executableLocator = { "fastboot.exe" },
        )
        assertEquals("device rejected", failing.fastboot("devices").exceptionOrNull()?.message)
    }

    @Test
    fun rejectsNulArgumentsBeforeStartingAProcess() {
        var called = false
        val tools = DesktopPlatformTools(
            commandRunner = HostCommandRunner { _, _, _ -> called = true; HostCommandResult(0, "") },
            executableLocator = { "adb" },
        )
        assertTrue(tools.adb("bad\u0000argument").isFailure)
        assertFalse(called)
    }

    @Test
    fun resolvesWindowsExecutableSuffixAndPathSeparators() {
        val first = Files.createTempDirectory("amtx-tools-first")
        val second = Files.createTempDirectory("amtx-tools-second")
        try {
            val executable = Files.createFile(second.resolve("adb.exe"))
            val result = DesktopPlatformTools.locateOnPath(
                "adb", "${first};${second}", "Windows 11", pathSeparator = ";",
            )
            assertEquals(executable.toFile().absolutePath, result)
        } finally {
            Files.deleteIfExists(second.resolve("adb.exe"))
            Files.deleteIfExists(first)
            Files.deleteIfExists(second)
        }
    }
}
