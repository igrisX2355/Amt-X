package dev.amtx

import dev.amtx.domain.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class MtkDetectionCleanupTest {
    @Test
    fun failedInitialConnectKeepsOriginalFailureAndBothCleanupErrors(): Unit = runBlocking {
        val connector = Connector(true, true)
        var retained = false
        var cleared = false
        val result = finishMtkDetection(connector, false, "DA connect rejected", { retained = true }) { cleared = true }
        assertEquals(listOf("disconnect", "end"), connector.calls)
        assertTrue(retained)
        assertFalse(cleared)
        assertTrue(result!!.startsWith("DA connect rejected"))
        assertTrue(result.contains("close rejected"))
        assertTrue(result.contains("detection rejected"))
        assertFalse(ConnectionOwnership(false, false, false, retained).platformEnabled)
    }

    @Test
    fun adoptedSessionWithDetectionCleanupFailureRetainsSessionAndBlocksTransport(): Unit = runBlocking {
        val connector = Connector(false, true)
        var retained = false
        var cleared = false
        val result = finishMtkDetection(connector, true, null, { retained = true }) { cleared = true }
        assertEquals(listOf("end"), connector.calls)
        assertTrue(retained)
        assertFalse(cleared)
        assertTrue(result!!.contains("detection rejected"))
    }

    @Test
    fun explicitDisconnectRetriesBothStepsAndReleasesOwnershipOnlyOnSuccess(): Unit = runBlocking {
        val connector = Connector(true, true)
        var retained = true
        invalidateMtkSession(connector, "Disconnect", endDetection = true, onCleanupFailed = { retained = true }) { retained = false }
        assertTrue(retained)
        connector.failClose = false; connector.failEnd = false
        invalidateMtkSession(connector, "Disconnect", endDetection = true, onCleanupFailed = { retained = true }) { retained = false }
        assertEquals(listOf("disconnect", "end", "disconnect", "end"), connector.calls)
        assertFalse(retained)
    }

    @Test
    fun successfulInitialCleanupPreservesConnectErrorAndClearsInventory(): Unit = runBlocking {
        val connector = Connector(false, false)
        var cleared = false
        assertEquals("DA connect rejected", finishMtkDetection(connector, false, "DA connect rejected", { fail("Cleanup succeeded") }) { cleared = true })
        assertTrue(cleared)
        assertEquals(listOf("disconnect", "end"), connector.calls)
    }

    private class Connector(var failClose: Boolean, var failEnd: Boolean) : PlatformToolsConnector {
        val calls = mutableListOf<String>()
        override suspend fun listAdbDevices() = emptyList<DeviceInfo>()
        override suspend fun listFastbootDevices() = emptyList<DeviceInfo>()
        override suspend fun disconnectMediaTek() { calls += "disconnect"; check(!failClose) { "close rejected" } }
        override suspend fun endMediaTekDetection() { calls += "end"; check(!failEnd) { "detection rejected" } }
    }
}
