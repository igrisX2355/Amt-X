package dev.amtx

import dev.amtx.domain.DeviceInfo
import dev.amtx.domain.PlatformToolsConnector
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Session ownership must cover cleanup, including suspended or cancelled transfers. No USB. */
class MtkSessionInvalidationTest {
    @Test
    fun inventoryAndOwnershipSurviveUntilDisconnectCompletes(): Unit = runBlocking {
        val cleanup = CompletableDeferred<Unit>()
        val connector = Connector(cleanup)
        var ownsSession = true
        val events = mutableListOf<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            val diagnostic = invalidateMtkSession(connector, "Read failed: output already exists") {
                assertTrue(connector.closed)
                ownsSession = false
                events += "invalidated"
            }
            events += diagnostic
        }
        assertTrue(ownsSession)
        assertFalse(connector.closed)
        assertEquals(emptyList(), events)
        cleanup.complete(Unit)
        job.join()
        assertFalse(ownsSession)
        assertEquals(1, connector.disconnects)
        assertEquals(listOf("invalidated", "Read failed: output already exists"), events)
    }

    @Test
    fun cleanupFailureRetainsOwnershipAndOriginalFailureWithoutRetry(): Unit = runBlocking {
        val connector = Connector(CompletableDeferred(Unit), fail = true)
        var invalidations = 0
        var blocked = false
        val diagnostic = invalidateMtkSession(connector, "Write failed: packet rejected", onCleanupFailed = { blocked = true }) { invalidations++ }
        assertTrue(blocked)
        assertEquals(0, invalidations)
        assertEquals(1, connector.disconnects)
        assertFalse(connector.closed)
        assertTrue(diagnostic.startsWith("Write failed: packet rejected"))
        assertTrue(diagnostic.contains("USB cleanup failed: close rejected"))
        assertTrue(diagnostic.contains("Session ownership retained"))
    }

    @Test
    fun cancellationCannotReleaseOwnershipBeforeSuspendingCleanup(): Unit = runBlocking {
        val cleanup = CompletableDeferred<Unit>()
        val connector = Connector(cleanup)
        var ownsSession = true
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            try { CompletableDeferred<Unit>().await() }
            finally { invalidateMtkSession(connector, "Read cancelled") { ownsSession = false } }
        }
        job.cancel()
        // Start the cancelled coroutine's finally block deterministically.
        kotlinx.coroutines.yield()
        assertEquals(1, connector.disconnects)
        assertTrue(ownsSession)
        cleanup.complete(Unit)
        job.join()
        assertTrue(connector.closed)
        assertFalse(ownsSession)
        assertEquals(1, connector.disconnects)
    }

    @Test
    fun changedPartitionTableClosesSessionBeforeInventoryInvalidation(): Unit = runBlocking {
        val connector = Connector(CompletableDeferred(Unit))
        val message = "Write completed. Partition table changed; reconnect to fetch fresh geometry."
        var reported = ""
        assertEquals(message, invalidateMtkSession(connector, message) {
            assertTrue(connector.closed)
            reported = it
        })
        assertEquals(message, reported)
        assertEquals(1, connector.disconnects)
    }

    private class Connector(val cleanup: CompletableDeferred<Unit>, val fail: Boolean = false) : PlatformToolsConnector {
        var disconnects = 0
        var closed = false
        override suspend fun listAdbDevices() = emptyList<DeviceInfo>()
        override suspend fun listFastbootDevices() = emptyList<DeviceInfo>()
        override suspend fun disconnectMediaTek() {
            disconnects++
            cleanup.await()
            check(!fail) { "close rejected" }
            closed = true
        }
    }
}
