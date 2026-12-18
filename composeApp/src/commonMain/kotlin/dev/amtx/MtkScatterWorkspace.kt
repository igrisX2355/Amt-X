package dev.amtx

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.amtx.domain.*
import kotlinx.coroutines.launch

/** Session-owned firmware draft; transfer lifetime is still protected by the app busy gate. */
internal class MtkScatterState {
    var catalog by mutableStateOf<FirmwareCatalog?>(null)
    var manifest by mutableStateOf<FirmwareManifest?>(null)
    var selected by mutableStateOf(emptySet<ScatterMatcher.Entry>())
    var slot by mutableStateOf(SlotChoice.EXACT)
    var result by mutableStateOf("")
    var completedBytes by mutableStateOf(0L)
    var totalBytes by mutableStateOf(0L)
    var inventoryGeneration by mutableStateOf(0L)
        private set
    fun invalidateInventory() {
        inventoryGeneration++
        selected = emptySet()
        completedBytes = 0
        totalBytes = 0
    }
}

/** Exact scatter mapping; all source files and targets are reviewed before sequential writes. */
@Composable
internal fun MtkScatterWorkspace(
    tools: PlatformToolsConnector?, da: String, auth: String, partitions: List<MtkPartition>,
    picker: (((Result<FirmwareCatalog>) -> Unit) -> Unit)?, parentBusy: Boolean,
    onBusy: (Boolean) -> Unit, onInvalidated: (String) -> Unit,
    state: MtkScatterState = remember { MtkScatterState() },
    onEvent: (String) -> Unit = {},
    onCleanupFailed: () -> Unit = {},
) {
    var catalog by state::catalog
    var manifest by state::manifest
    var selected by state::selected
    var slot by state::slot
    var pending by remember { mutableStateOf<List<FastbootFlashImage>?>(null) }
    var result by state::result
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val inventory = partitions.map { ToolkitPartition(it.name, it.sizeBytes) }
    val matches = ScatterMatcher.matchCatalog(manifest?.entries.orEmpty(), catalog?.images.orEmpty())
    Text("Firmware mapping", style = MaterialTheme.typography.titleMedium)
    Text("Match a scatter file to the fetched partition table, then review the selected writes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(enabled = picker != null && !parentBusy && !busy, onClick = {
        val sourceGeneration = state.inventoryGeneration
        picker?.invoke { loaded ->
            if (state.inventoryGeneration == sourceGeneration) loaded.onSuccess { catalog = it; manifest = it.manifests.firstOrNull(); selected = emptySet() }.onFailure { result = "Failed: ${it.message}" }
        }
    }) { Text("Open firmware folder") }
    catalog?.let { folder ->
        Text(folder.folderName, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { folder.manifests.forEach { entry -> FilterChip(selected = entry == manifest, enabled = !busy && !parentBusy, onClick = { manifest = entry; selected = emptySet() }, label = { Text(entry.displayName) }) } }
        if (folder.manifests.isEmpty()) Text("No valid scatter file in the selected folder.")
        val names = inventory.map { it.name }.toSet()
        if (names.any { it.endsWith("_a") && it.removeSuffix("_a") + "_b" in names }) {
            SlotSelector(slot, !busy && !parentBusy) { slot = it }
        }
        FlowRow { TextButton(enabled = !busy && !parentBusy, onClick = { selected = matches.filter { it.path != null && runCatching { ToolkitSlots.targets(it.entry.partition, slot, inventory).all { target -> partitions.any { p -> p.name == target } } }.getOrDefault(false) }.map { it.entry }.toSet() }) { Text("Select available") }; TextButton(enabled = !busy && !parentBusy, onClick = { selected = emptySet() }) { Text("Clear") } }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp)) {
            Text("Flash", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
            Text("Partition / Image", style = MaterialTheme.typography.labelSmall)
        }
        key(catalog, manifest) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(matches) { match ->
            val available = match.path != null && runCatching { ToolkitSlots.targets(match.entry.partition, slot, inventory).all { target -> partitions.any { it.name == target } } }.getOrDefault(false)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(match.entry in selected, { checked -> selected = if (checked) selected + match.entry else selected - match.entry }, enabled = available && !busy && !parentBusy)
                Column(Modifier.weight(1f).padding(top = 10.dp)) { Text(match.entry.partition); Text(match.entry.fileName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); if (!available) Text("Missing/ambiguous image or target not in fetched GPT", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }
        }
        }
        }
        Text("${selected.size} images selected", style = MaterialTheme.typography.labelMedium)
        Button(enabled = selected.isNotEmpty() && !busy && !parentBusy, onClick = {
            runCatching {
                val plan = matches.filter { it.entry in selected }.flatMap { match -> ToolkitSlots.targets(match.entry.partition, slot, inventory).map { FastbootFlashImage(it, requireNotNull(match.path), match.entry.fileName) } }
                require(plan.size == 1 || plan.none { it.partition.lowercase() in setOf("pgpt", "sgpt") }) { "Partition-table images require a separate write followed by reconnect" }
                require(plan.isNotEmpty() && plan.size <= 4096) { "Select a bounded image plan" }
                require(plan.map { it.partition }.distinct().size == plan.size) { "Duplicate partition targets; select each slot pair only once" }
                require(plan.all { image -> partitions.any { it.name == image.partition } }) { "Target not in fetched GPT" }
                plan
            }.onSuccess { pending = it }.onFailure { result = "Failed: ${it.message}" }
        }) { Text("Review scatter writes") }
    }
    if (busy) {
        if (state.totalBytes > 0) {
            LinearProgressIndicator(progress = { (state.completedBytes.toDouble() / state.totalBytes).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("${formatCapacity(state.completedBytes)} / ${formatCapacity(state.totalBytes)} · current target", style = MaterialTheme.typography.bodySmall)
        } else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodySmall)
    pending?.let { plan -> AlertDialog(onDismissRequest = { pending = null }, title = { Text("Write ${plan.size} partitions?") }, text = { Text("These writes replace device data. File readability and encoded size are checked for all targets first. Sparse geometry is checked before each image write. Execution stops on failure; earlier writes remain on the device.\n" + plan.joinToString("\n") { "${it.partition} ← ${it.displayName}\n${it.imagePath}" }, Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) }, confirmButton = { TextButton(onClick = {
        // Consume this review synchronously: two input events can arrive before recomposition.
        if (busy || parentBusy || pending !== plan) return@TextButton
        pending = null; busy = true; state.completedBytes = 0; state.totalBytes = 0; onBusy(true)
        scope.launch {
            var completed = 0
            try {
                val connector = tools ?: error("Connector unavailable")
                for (image in plan) {
                    val target = partitions.singleOrNull { it.name == image.partition }
                        ?: error("Target is no longer in the fetched partition table: ${image.partition}")
                    connector.validateMediaTekImage(image.imagePath, target.sizeBytes)
                }
                for (image in plan) {
                    result = "Writing ${image.partition} (${completed + 1}/${plan.size})"
                    state.completedBytes = 0; state.totalBytes = 0
                    connector.flashMediaTekPartition(da, auth.ifBlank { null }, image.partition, image.imagePath) { done, total ->
                        state.completedBytes = done.coerceAtLeast(0)
                        state.totalBytes = total.coerceAtLeast(0)
                    }
                    completed++
                }
                result = "$completed partition writes completed."
                onEvent(result)
                if (plan.any { it.partition.lowercase() in setOf("pgpt", "sgpt") }) {
                    result = invalidateMtkSession(tools, "Write completed. Partition table changed; reconnect to fetch fresh geometry.", onCleanupFailed = onCleanupFailed, onInvalidated = onInvalidated)
                }
            } catch (failure: Exception) {
                result = invalidateMtkSession(tools, "Failed after $completed writes: ${failure.message}. Reconnect before continuing.", onCleanupFailed = onCleanupFailed, onInvalidated = onInvalidated)
                onEvent(result)
            }
            finally { busy = false; onBusy(false) }
        }
    }) { Text("Write selected images") } }, dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }) }
}
