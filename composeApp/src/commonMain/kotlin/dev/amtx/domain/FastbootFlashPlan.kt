package dev.amtx.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class FastbootFlashImage(val partition: String, val imagePath: String, val displayName: String)

/** Snapshot of the reviewed target and ordered writes. No names are inferred from filenames. */
class FastbootFlashPlan(deviceId: String, images: List<FastbootFlashImage>) {
    val deviceId: String = deviceId
    val images: List<FastbootFlashImage> = images.toList()

    init {
        require(deviceId.isNotBlank() && '\u0000' !in deviceId) { "Select a valid Fastboot device" }
        require(this.images.isNotEmpty()) { "Select at least one partition image" }
        require(this.images.size <= 4096) { "Too many partition images" }
        this.images.forEach { image ->
            validatePartition(image.partition)
            require(image.imagePath.isNotBlank() && '\u0000' !in image.imagePath) { "Select an image for ${image.partition}" }
        }
        require(this.images.map { it.partition }.distinct().size == this.images.size) { "A partition appears more than once in this plan" }
    }

    companion object {
        fun validatePartition(partition: String) {
            require(partition.matches(Regex("[A-Za-z0-9._-]{1,58}")) && partition != "." && partition != "..") { "Invalid Fastboot partition name" }
        }
    }
}

sealed interface FlashPlanEvent {
    data class Validating(val image: FastbootFlashImage, val index: Int, val total: Int) : FlashPlanEvent
    data class Writing(val image: FastbootFlashImage, val index: Int, val total: Int) : FlashPlanEvent
}

sealed interface FlashPlanResult {
    data class Completed(val count: Int) : FlashPlanResult
    data class Failed(val completed: Int, val partition: String, val message: String) : FlashPlanResult
}

/** Preflight every selected file before starting. A failed write terminates the sequence. */
class FastbootPlanExecutor(private val connector: PlatformToolsConnector) {
    suspend fun execute(plan: FastbootFlashPlan, onEvent: (FlashPlanEvent) -> Unit = {}): FlashPlanResult {
        check(connector.supportsFastbootFlash) { "Fastboot writing is unavailable" }
        for ((index, image) in plan.images.withIndex()) {
            currentCoroutineContext().ensureActive()
            onEvent(FlashPlanEvent.Validating(image, index, plan.images.size))
            try {
                connector.validateFastbootImage(image.imagePath)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return FlashPlanResult.Failed(0, image.partition, error.message ?: "Image validation failed")
            }
        }
        for ((index, image) in plan.images.withIndex()) {
            currentCoroutineContext().ensureActive()
            onEvent(FlashPlanEvent.Writing(image, index, plan.images.size))
            try {
                connector.flashFastbootPartition(plan.deviceId, image.partition, image.imagePath)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return FlashPlanResult.Failed(index, image.partition, error.message ?: "Fastboot write failed")
            }
        }
        return FlashPlanResult.Completed(plan.images.size)
    }
}
