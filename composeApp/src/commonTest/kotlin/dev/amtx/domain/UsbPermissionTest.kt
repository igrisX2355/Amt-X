package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class UsbPermissionTest {
    @Test fun attachedGrantAndDenialRemainDistinct() {
        assertTrue(resolveUsbPermissionResult(true, true))
        assertFalse(resolveUsbPermissionResult(true, false))
    }

    @Test fun detachIsTransientAndNeverAcceptsAnOldGrant() {
        assertFailsWith<UsbPermissionDeviceDetached> { resolveUsbPermissionResult(false, false) }
        assertFailsWith<UsbPermissionDeviceDetached> { resolveUsbPermissionResult(false, true) }
    }
}
