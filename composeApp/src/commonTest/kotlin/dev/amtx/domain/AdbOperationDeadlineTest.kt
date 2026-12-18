package dev.amtx.domain

import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.ExperimentalTime
import kotlin.time.TestTimeSource

@OptIn(ExperimentalTime::class)
class AdbOperationDeadlineTest {
    @Test
    fun pollingAndPartialProgressCannotExtendTheOperationBudget() {
        val clock = TestTimeSource()
        val deadline = AdbOperationDeadline({}, { true }, 60_000, clock)
        assertEquals(250, deadline.transferTimeoutMillis())
        // Multiple reads, headers, and short payloads all retain this same budget.
        repeat(59) {
            clock += 1_000.milliseconds
            assertEquals(250, deadline.transferTimeoutMillis())
        }
        clock += 999.milliseconds
        assertEquals(1, deadline.transferTimeoutMillis())
        clock += 1.milliseconds
        assertFailsWith<AdbReadException> { deadline.transferTimeoutMillis() }
    }

    @Test
    fun detachStopsTheNextPollAndCancellationIsNeverReportedAsAuthorization() {
        var attached = true
        var cancelled = false
        val deadline = AdbOperationDeadline(
            { if (cancelled) throw CancellationException("Stopped") },
            { attached },
        )
        attached = false
        assertTrue(assertFailsWith<AdbReadException> { deadline.transferTimeoutMillis() }.message!!.contains("disconnected"))
        cancelled = true
        assertFailsWith<CancellationException> { deadline.transferTimeoutMillis() }
    }
}
