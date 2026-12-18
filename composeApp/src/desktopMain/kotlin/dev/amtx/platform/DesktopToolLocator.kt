package dev.amtx.platform

import java.io.File

/** Windows releases resolve tools only from the running app image. */
internal object DesktopToolLocator {
    private val required = listOf("adb.exe", "fastboot.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll")

    fun locate(tool: String): String? = if (System.getProperty("os.name").startsWith("Windows", true)) {
        locateWindows(tool, System.getProperty("jpackage.app-path"))
    } else DesktopPlatformTools.locateOnPath(tool)

    internal fun locateWindows(tool: String, launcherPath: String?): String? {
        if (tool !in setOf("adb", "fastboot") || launcherPath.isNullOrBlank()) return null
        val launcher = File(launcherPath)
        if (!launcher.isAbsolute) return null
        val directory = File(launcher.parentFile ?: return null, "platform-tools")
        if (required.any { !File(directory, it).isFile || File(directory, it).length() == 0L }) return null
        return File(directory, tool + ".exe").absolutePath
    }
}
