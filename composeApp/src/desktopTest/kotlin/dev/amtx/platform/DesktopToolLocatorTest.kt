package dev.amtx.platform

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopToolLocatorTest {
    @Test
    fun windowsToolsRequireCompleteBundleBesideAbsoluteLauncher() {
        val root = Files.createTempDirectory("amtx tools Ω ").toFile()
        try {
            val launcher = root.resolve("Amt-X.exe").absolutePath
            val tools = root.resolve("platform-tools").apply { mkdir() }
            assertNull(DesktopToolLocator.locateWindows("adb", launcher))
            for (name in listOf("adb.exe", "fastboot.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll")) tools.resolve(name).writeText("fixture")
            assertEquals(tools.resolve("adb.exe").absolutePath, DesktopToolLocator.locateWindows("adb", launcher))
            assertEquals(tools.resolve("fastboot.exe").absolutePath, DesktopToolLocator.locateWindows("fastboot", launcher))
            assertNull(DesktopToolLocator.locateWindows("adb", null))
            assertNull(DesktopToolLocator.locateWindows("adb", "relative/Amt-X.exe"))
            assertNull(DesktopToolLocator.locateWindows("../adb", launcher))
            tools.resolve("AdbWinUsbApi.dll").writeBytes(byteArrayOf())
            assertNull(DesktopToolLocator.locateWindows("fastboot", launcher))
        } finally { root.deleteRecursively() }
    }
}
