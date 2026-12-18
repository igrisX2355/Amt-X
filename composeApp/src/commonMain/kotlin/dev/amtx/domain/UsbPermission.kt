package dev.amtx.domain

/** A transient attachment ended before its OS permission request completed. */
class UsbPermissionDeviceDetached : IllegalStateException("USB device disconnected while waiting for permission; reconnect the device")

/** An old grant must never authorize a replacement USB attachment. Denial remains terminal. */
fun resolveUsbPermissionResult(targetStillAttached: Boolean, permissionGranted: Boolean): Boolean {
    if (!targetStillAttached) throw UsbPermissionDeviceDetached()
    return permissionGranted
}
