package dev.amtx.domain

import java.util.ArrayDeque
import java.util.Collections
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

/** Real controller and executor, deterministic scheduling, no USB or filesystem operations. */
class FlashJobControllerTest {
    @Test
    fun cancelledParentScopeDoesNotLeaveControllerBusyWithoutExecutingConnector() {
        val dispatcher = QueuedDispatcher()
        val parent = SupervisorJob().also { it.cancel() }
        val connector = RecordingConnector()
        val controller = FlashJobController(connector, CoroutineScope(parent + dispatcher))
        val job = controller.start(plan())
        dispatcher.drain()
        assertTrue(job.isCompleted)
        assertTrue(job.isCancelled)
        assertFalse(controller.state.value.running, "A launch whose body never ran must release admission")
        assertTrue(controller.state.value.failed)
        assertEquals(emptyList(), connector.calls)
    }

    @Test
    fun cancellingReturnedJobBeforeDispatchReleasesAdmissionWithoutWriting() {
        val fixture = Fixture()
        try {
            val job = fixture.controller.start(plan())
            assertTrue(fixture.controller.state.value.running)
            job.cancel()
            fixture.dispatcher.drain()
            assertTrue(job.isCompleted)
            assertFalse(fixture.controller.state.value.running)
            assertTrue(fixture.controller.state.value.failed)
            assertEquals(emptyList(), fixture.connector.calls)
        } finally { fixture.close() }
    }

    @Test
    fun anActiveParentCanStartAnotherJobAfterPreDispatchCancellation() {
        val fixture = Fixture()
        try {
            fixture.controller.start(plan()).cancel()
            fixture.dispatcher.drain()
            val next = fixture.controller.start(plan("next"))
            fixture.dispatcher.drain()
            assertTrue(next.isCompleted)
            assertFalse(fixture.controller.state.value.running)
            assertFalse(fixture.controller.state.value.failed)
            assertEquals("next", fixture.controller.state.value.deviceId)
            assertEquals(listOf("validate:boot.img", "flash:next:boot:boot.img"), fixture.connector.calls)
        } finally { fixture.close() }
    }

    @Test
    fun successfulJobValidatesAllImagesBeforeWritingAndPublishesCompletion() {
        val fixture = Fixture()
        try {
            val job = fixture.controller.start(plan(images = listOf("boot", "vendor")))
            fixture.dispatcher.drain()
            assertTrue(job.isCompleted)
            assertFalse(fixture.controller.state.value.running)
            assertFalse(fixture.controller.state.value.failed)
            assertEquals(2, fixture.controller.state.value.total)
            assertEquals(listOf("validate:boot.img", "validate:vendor.img", "flash:serial:boot:boot.img", "flash:serial:vendor:vendor.img"), fixture.connector.calls)
            assertTrue(fixture.controller.state.value.log.last().contains("completed", ignoreCase = true))
        } finally { fixture.close() }
    }

    @Test
    fun failedWritePublishesFailureAndDoesNotAttemptRemainingImages() {
        val fixture = Fixture(RecordingConnector(failPartition = "vendor"))
        try {
            fixture.controller.start(plan(images = listOf("boot", "vendor", "vbmeta")))
            fixture.dispatcher.drain()
            assertFalse(fixture.controller.state.value.running)
            assertTrue(fixture.controller.state.value.failed)
            assertTrue(fixture.controller.state.value.message.contains("vendor"))
            assertEquals(listOf("validate:boot.img", "validate:vendor.img", "validate:vbmeta.img", "flash:serial:boot:boot.img", "flash:serial:vendor:vendor.img"), fixture.connector.calls)
        } finally { fixture.close() }
    }

    @Test
    fun cancellationDuringValidationPreventsWritesAndAllowsRestart() {
        val gate = CompletableDeferred<Unit>()
        val connector = RecordingConnector(beforeValidation = { gate.await() })
        val fixture = Fixture(connector)
        try {
            val job = fixture.controller.start(plan())
            fixture.dispatcher.drain()
            assertEquals(listOf("validate:boot.img"), connector.calls)
            job.cancel()
            fixture.dispatcher.drain()
            assertTrue(job.isCancelled)
            assertFalse(fixture.controller.state.value.running)
            assertTrue(fixture.controller.state.value.failed)
            gate.complete(Unit)
            fixture.controller.start(plan("next"))
            fixture.dispatcher.drain()
            assertEquals(listOf("validate:boot.img", "validate:boot.img", "flash:next:boot:boot.img"), connector.calls)
        } finally { fixture.close() }
    }

    @Test
    fun concurrentStartAdmitsExactlyOnePlanBeforeAnyConnectorOperation() {
        val fixture = Fixture()
        val executor = Executors.newFixedThreadPool(2)
        try {
            val barrier = CyclicBarrier(2)
            val results = (1..2).map { index -> executor.submit<Result<Job>> {
                barrier.await(5, TimeUnit.SECONDS)
                runCatching { fixture.controller.start(plan("serial$index")) }
            } }.map { it.get(10, TimeUnit.SECONDS) }
            assertEquals(1, results.count { it.isSuccess })
            assertTrue(results.single { it.isFailure }.exceptionOrNull() is IllegalStateException)
            assertEquals(emptyList(), fixture.connector.calls)
            fixture.dispatcher.drain()
            assertEquals(1, fixture.connector.calls.count { it.startsWith("flash:") })
            assertFalse(fixture.controller.state.value.running)
        } finally { executor.shutdownNow(); fixture.close() }
    }

    @Test
    fun admissionRemainsHeldUntilJobIncludingItsChildrenActuallyCompletes() {
        val childGate = CompletableDeferred<Unit>()
        var childStarted = false
        val connector = RecordingConnector(afterWrite = {
            CoroutineScope(currentCoroutineContext()).launch {
                childStarted = true
                childGate.await()
            }
        })
        val fixture = Fixture(connector)
        try {
            val first = fixture.controller.start(plan("first"))
            fixture.dispatcher.drain()
            assertTrue(childStarted)
            assertFalse(first.isCompleted)
            assertTrue(fixture.controller.state.value.running, "Returning from the body is not completion while a child remains")
            assertFailsWith<IllegalStateException> { fixture.controller.start(plan("premature")) }
            childGate.complete(Unit)
            fixture.dispatcher.drain()
            assertTrue(first.isCompleted)
            assertFalse(fixture.controller.state.value.running)
            val next = fixture.controller.start(plan("next"))
            first.cancel() // An already completed older job must not clear the new admission.
            assertTrue(fixture.controller.state.value.running)
            assertEquals("next", fixture.controller.state.value.deviceId)
            fixture.dispatcher.drain()
            assertTrue(next.isCompleted)
            assertEquals("next", fixture.controller.state.value.deviceId)
            assertEquals(listOf("validate:boot.img", "flash:first:boot:boot.img", "validate:boot.img", "flash:next:boot:boot.img"), connector.calls)
        } finally { childGate.complete(Unit); fixture.close() }
    }

    @Test
    fun childFailureAfterBodySuccessPublishesFailureInsteadOfSuccessfulCompletion() {
        val childGate = CompletableDeferred<Unit>()
        val reported = mutableListOf<Throwable>()
        val failure = IllegalStateException("child transport cleanup failed")
        val connector = RecordingConnector(afterWrite = {
            CoroutineScope(currentCoroutineContext()).launch {
                childGate.await()
                throw failure
            }
        })
        val fixture = Fixture(connector, CoroutineExceptionHandler { _, error -> reported += error })
        try {
            val job = fixture.controller.start(plan())
            fixture.dispatcher.drain()
            assertFalse(job.isCompleted)
            assertTrue(fixture.controller.state.value.running)
            childGate.complete(Unit)
            fixture.dispatcher.drain()
            assertTrue(job.isCompleted)
            assertTrue(job.isCancelled)
            assertFalse(fixture.controller.state.value.running)
            assertTrue(fixture.controller.state.value.failed, "Child failure must override the body's successful result")
            assertFalse(fixture.controller.state.value.log.last().contains("Flash completed"))
            assertEquals<List<Throwable>>(listOf(failure), reported)
            assertEquals(listOf("validate:boot.img", "flash:serial:boot:boot.img"), connector.calls)
        } finally { childGate.complete(Unit); fixture.close() }
    }

    private fun plan(serial: String = "serial", images: List<String> = listOf("boot")) =
        FastbootFlashPlan(serial, images.map { FastbootFlashImage(it, "$it.img", "$it.img") })

    private class Fixture(val connector: RecordingConnector = RecordingConnector(), exceptionHandler: CoroutineExceptionHandler? = null) {
        val dispatcher = QueuedDispatcher()
        private val parent = SupervisorJob()
        val controller = FlashJobController(connector, CoroutineScope(parent + dispatcher + (exceptionHandler ?: EmptyCoroutineContext)))
        fun close() { parent.cancel(); dispatcher.drain() }
    }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { synchronized(queue) { queue.addLast(block) } }
        fun drain() {
            repeat(1000) {
                val next = synchronized(queue) { queue.pollFirst() } ?: return
                next.run()
            }
            error("Dispatcher did not settle within 1000 actions")
        }
    }

    private class RecordingConnector(
        private val failPartition: String? = null,
        private val beforeValidation: suspend () -> Unit = {},
        private val afterWrite: suspend () -> Unit = {},
    ) : PlatformToolsConnector {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override val supportsFastbootFlash = true
        override suspend fun listAdbDevices() = emptyList<DeviceInfo>()
        override suspend fun listFastbootDevices() = emptyList<DeviceInfo>()
        override suspend fun validateFastbootImage(imagePath: String) { calls += "validate:$imagePath"; beforeValidation() }
        override suspend fun flashFastbootPartition(deviceId: String, partition: String, imagePath: String): String {
            calls += "flash:$deviceId:$partition:$imagePath"
            check(partition != failPartition) { "USB write failed" }
            afterWrite()
            return "OKAY"
        }
    }
}
