package dev.amtx

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import dev.amtx.domain.*
import java.util.ArrayDeque
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/** Invokes the production confirmation callback, without starting a renderer or touching USB. */
class MtkScatterConfirmationTest {
    @Test
    fun duplicateConfirmationBeforeRecompositionQueuesOneWrite() {
        val fixture = Fixture()
        fixture.confirm()
        fixture.confirm()
        assertTrue(fixture.busy.value)
        assertEquals(1, fixture.dispatcher.size)
        fixture.dispatcher.drain()
        assertEquals(listOf("validate", "write:boot_a"), fixture.calls)
        assertEquals(listOf(true, false), fixture.busyEvents)
    }

    @Test
    fun consumedReviewCannotBeSubmittedAgainAfterTransferCompletes() {
        val fixture = Fixture()
        fixture.confirm()
        fixture.dispatcher.drain()
        fixture.confirm()
        fixture.dispatcher.drain()
        assertEquals(listOf("validate", "write:boot_a"), fixture.calls)
    }

    @Test
    fun parentBusyRejectsConfirmationWithoutAdmissionOrIo() {
        val fixture = Fixture(parentBusy = true)
        fixture.confirm()
        fixture.dispatcher.drain()
        assertEquals(emptyList(), fixture.calls)
        assertEquals(emptyList(), fixture.busyEvents)
    }

    private class Fixture(parentBusy: Boolean = false) {
        val state = MtkScatterState()
        val dispatcher = QueueDispatcher()
        private val scope = CoroutineScope(dispatcher)
        private val plan = listOf(FastbootFlashImage("boot_a", "image", "image"))
        private val pending = mutableStateOf<List<FastbootFlashImage>?>(plan)
        val busy = mutableStateOf(false)
        val calls = mutableListOf<String>()
        val busyEvents = mutableListOf<Boolean>()
        private val connector = object : PlatformToolsConnector {
            override suspend fun listAdbDevices() = emptyList<DeviceInfo>()
            override suspend fun listFastbootDevices() = emptyList<DeviceInfo>()
            override suspend fun validateMediaTekImage(imagePath: String, maximumBytes: Long) { calls += "validate" }
            override suspend fun flashMediaTekPartition(daPath: String, authPath: String?, partition: String, imagePath: String, onProgress: (Long, Long) -> Unit): String {
                calls += "write:$partition"
                return "written"
            }
        }
        private val callback = Class.forName("dev.amtx.MtkScatterWorkspaceKt").declaredMethods.single { method ->
            val types = method.parameterTypes
            // The compiler assigns lambda numbers; identify the actual confirmation's captures.
            types.size == 15 && types.count { it == MtkScatterState::class.java } == 2 &&
                types.count { it == MutableState::class.java } == 2 && CoroutineScope::class.java in types &&
                Boolean::class.javaPrimitiveType in types
        }.apply { isAccessible = true }
        private val onBusy: (Boolean) -> Unit = { busyEvents += it }
        private val onEvent: (String) -> Unit = {}
        private val onCleanupFailed: () -> Unit = {}
        private val arguments: Array<Any?> = run {
            var states = 0; var lists = 0; var strings = 0; var functions = 0
            callback.parameterTypes.map { type -> when (type) {
                MtkScatterState::class.java -> state
                Boolean::class.javaPrimitiveType -> parentBusy
                CoroutineScope::class.java -> scope
                // The production callback first reads busy, then compares/consumes pending.
                // Both erase to MutableState; javap confirms this capture order.
                MutableState::class.java -> if (states++ == 0) busy else pending
                PlatformToolsConnector::class.java -> connector
                List::class.java -> if (lists++ == 0) plan else listOf(MtkPartition("boot_a", 4096, 1024))
                String::class.java -> if (strings++ == 0) "da" else ""
                kotlin.jvm.functions.Function0::class.java -> onCleanupFailed
                kotlin.jvm.functions.Function1::class.java -> if (functions++ == 0) onBusy else onEvent
                else -> error("Unexpected confirmation capture: $type")
            } }.toTypedArray()
        }
        fun confirm() { callback.invoke(null, *arguments) }
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        val size get() = queue.size
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        fun drain() {
            repeat(1000) { (queue.pollFirst() ?: return).run() }
            error("Dispatcher did not settle")
        }
    }
}
