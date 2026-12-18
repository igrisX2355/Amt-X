package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectionOwnershipTest {
    @Test fun retainedSessionsAndPendingDetectionExcludeTheOtherConnector() {
        for (waiting in listOf(false, true)) for (connected in listOf(false, true)) {
            if (!waiting && !connected) continue
            val platform = ConnectionOwnership(waiting, connected, false, false)
            assertFalse(platform.mediaTekEnabled)
            assertTrue(platform.platformEnabled)
            val mtk = ConnectionOwnership(false, false, waiting, connected)
            assertFalse(mtk.platformEnabled)
            assertTrue(mtk.mediaTekEnabled)
        }
    }
    @Test fun releaseUnlocksBothButAnInvalidOverlapFailsClosed() {
        val idle = ConnectionOwnership(false, false, false, false)
        assertTrue(idle.platformEnabled)
        assertTrue(idle.mediaTekEnabled)
        val overlap = ConnectionOwnership(false, true, false, true)
        assertFalse(overlap.platformEnabled)
        assertFalse(overlap.mediaTekEnabled)
    }
}
