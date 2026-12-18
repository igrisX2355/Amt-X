package dev.amtx.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** Discovery states are not proof that an ADB shell is authorized or available. */
internal fun DeviceInfo.connectionWaitReason(): String? = when {
    state == "permission required" -> null // Explicit permission request precedes inspection.
    mode == DeviceMode.FASTBOOT -> null
    mode != DeviceMode.ADB -> "Select an ADB or Fastboot device."
    state == "unauthorized" -> "Unlock the device and allow USB debugging. Waiting for authorization…"
    state == "sideload" -> "ADB sideload mode has no shell. Leave sideload mode to open the toolkit."
    state == "no permissions" -> "ADB cannot access this USB interface. Check its driver and permissions."
    state !in setOf("device", "recovery", "rescue") -> "ADB is not ready (${state}). Waiting for the device…"
    else -> null
}

/** Retains discovery while authorization is pending; an inspection failure is reported to the caller. */
internal suspend fun awaitPlatformConnection(
    tools: PlatformToolsConnector,
    preferred: () -> String,
    onDevices: (List<DeviceInfo>) -> Unit,
    onStatus: (String) -> Unit,
    onInspecting: (Boolean) -> Unit,
    pause: suspend () -> Unit = { delay(1500) },
): ToolkitSnapshot {
    onStatus("Looking for ADB / Fastboot devices…")
    while (true) {
        currentCoroutineContext().ensureActive()
        val adb = connectionResult { tools.listAdbDevices() }
        val fastboot = connectionResult { tools.listFastbootDevices() }
        val devices = (adb.getOrDefault(emptyList()) + fastboot.getOrDefault(emptyList()))
            .distinctBy { it.mode to it.id }
        onDevices(devices)
        val selection = preferred()
        val candidates = devices.filter { selection.isBlank() || it.id == selection }
        val device = candidates.singleOrNull()
        if (device == null) {
            val failures = listOfNotNull(adb.exceptionOrNull()?.message, fastboot.exceptionOrNull()?.message)
            onStatus(when {
                candidates.size > 1 -> "Multiple devices detected. Select a device to continue."
                selection.isNotBlank() -> "Waiting for selected device: $selection"
                failures.isNotEmpty() -> failures.joinToString(" · ")
                else -> "Waiting for ADB or Fastboot. Plug in or restart your device…"
            })
        } else {
            val reason = device.connectionWaitReason()
            if (reason != null) onStatus(reason) else {
                onInspecting(true)
                try {
                    if (device.state == "permission required") {
                        onStatus("Allow USB access on this device…")
                        check(tools.requestUsbPermission(device.id)) { "USB permission was not granted" }
                    }
                    onStatus(if (device.mode == DeviceMode.ADB)
                        "Connecting ADB. Unlock the device and allow USB debugging if asked…"
                    else "Fetching Fastboot information and partitions…")
                    return if (device.mode == DeviceMode.ADB) {
                        withTimeoutOrNull(90_000) { tools.inspectDevice(device) }
                            ?: error("ADB inspection timed out. Check USB debugging authorization and reconnect.")
                    } else tools.inspectDevice(device)
                } catch (authorization: AdbAuthorizationRequired) {
                    onStatus("Unlock the device and allow USB debugging. Waiting for authorization…")
                } finally {
                    onInspecting(false)
                }
            }
        }
        pause()
    }
}

private suspend fun <T> connectionResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}
