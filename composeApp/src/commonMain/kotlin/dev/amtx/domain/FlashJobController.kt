package dev.amtx.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FlashJobSnapshot(
    val running: Boolean = false,
    val deviceId: String? = null,
    val total: Int = 0,
    val message: String = "No flash jobs yet",
    val failed: Boolean = false,
    val log: List<String> = emptyList(),
)

/** One app-level flash job at a time; changing pages does not cancel or lose its state. */
class FlashJobController(private val connector: PlatformToolsConnector, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(FlashJobSnapshot())
    val state: StateFlow<FlashJobSnapshot> = mutableState.asStateFlow()

    fun start(plan: FastbootFlashPlan): Job {
        val previous = mutableState.value
        check(!previous.running) { "A flash job is already running" }
        val started = FlashJobSnapshot(true, plan.deviceId, plan.images.size, "Validating " + plan.images.size + " images", log = listOf("Target: " + plan.deviceId))
        check(mutableState.compareAndSet(previous, started)) { "A flash job is already running" }
        val outcome = MutableStateFlow<TerminalOutcome?>(null)
        val job = scope.launch {
            try {
                val result = FastbootPlanExecutor(connector).execute(plan) { event ->
                    val label = when (event) {
                        is FlashPlanEvent.Validating -> "Checking " + (event.index + 1) + "/" + event.total + ": " + event.image.partition + " · " + event.image.displayName
                        is FlashPlanEvent.Writing -> "Writing " + (event.index + 1) + "/" + event.total + ": " + event.image.partition + " · " + event.image.displayName
                    }
                    record(label)
                }
                when (result) {
                    is FlashPlanResult.Completed -> outcome.value = TerminalOutcome("Flash completed: " + result.count + " partition image(s) written.", false)
                    is FlashPlanResult.Failed -> outcome.value = TerminalOutcome("Failed: " + result.partition + " after " + result.completed + "/" + plan.images.size + " completed writes: " + result.message, true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                outcome.value = TerminalOutcome("Failed: " + (error.message ?: "Flash job failed"), true)
            }
        }
        // This also runs when cancellation prevents the launch body from starting.
        // Keep admission held through child completion; no old job can finalize a new one.
        job.invokeOnCompletion { cause ->
            val terminal = when {
                cause is CancellationException -> TerminalOutcome("Job interrupted. Check device state before retrying.", true)
                cause != null -> TerminalOutcome("Failed: " + (cause.message ?: "Flash job failed"), true)
                else -> outcome.value ?: TerminalOutcome("Flash job ended without a result.", true)
            }
            finish(terminal.message, terminal.failed)
        }
        return job
    }

    private data class TerminalOutcome(val message: String, val failed: Boolean)

    private fun record(message: String) {
        mutableState.update { it.copy(message = message, log = (it.log + message).takeLast(256)) }
    }

    private fun finish(message: String, failed: Boolean) {
        mutableState.update { it.copy(running = false, failed = failed, message = message, log = (it.log + message).takeLast(256)) }
    }
}
