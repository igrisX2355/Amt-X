package dev.amtx.domain

import kotlin.time.TimeSource

/** One budget for an entire USB operation, including authentication and partial transfers. */
class AdbOperationDeadline(
    private val checkActive: () -> Unit,
    private val isAttached: () -> Boolean,
    private val timeoutMillis: Long = 60_000,
    timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val started = timeSource.markNow()

    init { require(timeoutMillis > 0) }

    fun transferTimeoutMillis(maximumMillis: Int = 250): Int {
        require(maximumMillis > 0)
        checkActive()
        if (!isAttached()) throw AdbReadException("ADB USB device disconnected")
        val remaining = timeoutMillis - started.elapsedNow().inWholeMilliseconds
        if (remaining <= 0) throw AdbReadException("ADB USB operation timed out; unlock the target and approve USB debugging, then reconnect")
        return minOf(remaining, maximumMillis.toLong()).toInt()
    }
}
