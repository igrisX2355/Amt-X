package dev.amtx.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MtkSessionNativeTest {
    @Test
    fun missingOrClosedHandlesCannotRunOperationsAndCloseIsIdempotent() {
        val native = NativeEngine.bindings
        val listener = MtkProgressListener { _, _ -> error("Invalid handle must not emit progress") }
        for (handle in listOf(0L, -1L, Long.MAX_VALUE)) {
            assertFalse(native.isMtkSessionOpen(handle))
            assertFailsWith<IllegalStateException> { native.listMtkSessionPartitions(handle) }
            assertFailsWith<IllegalStateException> { native.flashMtkSessionPartition(handle, "boot", "missing.img", listener) }
            assertFailsWith<IllegalStateException> { native.readMtkSessionPartition(handle, "boot", "unused.img", 1, listener) }
            assertFailsWith<IllegalStateException> { native.eraseMtkSessionPartition(handle, "boot", listener) }
            native.closeMtkSession(handle)
            native.closeMtkSession(handle)
            assertFalse(native.isMtkSessionOpen(handle))
        }
    }

    @Test
    fun invalidDaDoesNotOpenDesktopUsbAndNativeBoundaryRecovers() {
        val native = NativeEngine.bindings
        assertFailsWith<IllegalStateException> { native.connectMtkSession(byteArrayOf(), null) }
        assertFailsWith<IllegalStateException> { native.connectMtkSession(byteArrayOf(1), byteArrayOf()) }
        assertEquals(1, native.apiVersion())
        assertFalse(native.isMtkSessionOpen(0))
    }

    @Test
    fun preloaderDesktopEntryPointRejectsFilesBeforeOpeningUsb() {
        val native = NativeEngine.bindings
        assertFailsWith<IllegalStateException> { native.connectMtkSessionWithPreloader(byteArrayOf(), null, null) }
        assertFailsWith<IllegalStateException> { native.connectMtkSessionWithPreloader(byteArrayOf(1), byteArrayOf(), null) }
        assertFailsWith<IllegalStateException> { native.connectMtkSessionWithPreloader(byteArrayOf(1), null, byteArrayOf()) }
        val malformed = assertFailsWith<IllegalStateException> {
            native.connectMtkSessionWithPreloader(byteArrayOf(1), null, byteArrayOf(1))
        }
        // The same suite runs against the Android-only APK library, whose desktop
        // entry point deliberately rejects before validating host-side files.
        if (malformed.message.orEmpty().startsWith("Desktop DA transport")) {
            assertEquals("Desktop DA transport is unavailable", malformed.message)
        } else {
            assertTrue(malformed.message.orEmpty().contains("preloader", ignoreCase = true))
        }
        assertEquals(1, native.apiVersion())
        assertFalse(native.isMtkSessionOpen(0))
    }

    @Test
    fun preloaderUsbEntryPointRejectsFilesWithoutSendingCommands() {
        val native = NativeEngine.bindings
        val transport = ScriptedMtkTransport()
        assertFailsWith<IllegalStateException> { native.connectMtkUsbSessionWithPreloader(transport, 0, byteArrayOf(), null, null) }
        assertFailsWith<IllegalStateException> { native.connectMtkUsbSessionWithPreloader(transport, 0, byteArrayOf(1), byteArrayOf(), null) }
        assertFailsWith<IllegalStateException> { native.connectMtkUsbSessionWithPreloader(transport, 0, byteArrayOf(1), null, byteArrayOf()) }
        val malformed = assertFailsWith<IllegalStateException> {
            native.connectMtkUsbSessionWithPreloader(transport, 0, byteArrayOf(1), null, byteArrayOf(1))
        }
        assertTrue(malformed.message.orEmpty().contains("preloader", ignoreCase = true))
        assertEquals(emptyList(), transport.commands)
        assertEquals(1, native.apiVersion())
        assertFalse(native.isMtkSessionOpen(0))
    }
}
