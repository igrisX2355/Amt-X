package dev.amtx

import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.amtx.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class PlatformConnectionState {
    var snapshot by mutableStateOf<ToolkitSnapshot?>(null)
    var opened by mutableStateOf(false)
    var waiting by mutableStateOf(false)
    var forceFastbootRunning by mutableStateOf(false)
    var preferred by mutableStateOf("")
    var panel by mutableStateOf(0)
    var status by mutableStateOf("Connect a device to inspect information and partitions.")
    var terminalCommand by mutableStateOf("")
    var terminalOutput by mutableStateOf("")
    var terminalDevice by mutableStateOf("")
    var savedFastbootCommands by mutableStateOf(emptyList<SavedFastbootCommand>())
    val partitionBrowser = PartitionBrowserState()
}
internal class MtkConnectionState {
    var waiting by mutableStateOf(false)
    var da by mutableStateOf("")
    var auth by mutableStateOf("")
    var preloader by mutableStateOf("")
    val scatter = MtkScatterState()
    val partitionBrowser = PartitionBrowserState()
    private var inventory by mutableStateOf(emptyList<MtkPartition>())
    var partitions: List<MtkPartition>
        get() = inventory
        set(value) {
            if (inventory !== value) scatter.invalidateInventory()
            inventory = value
        }
    var opened by mutableStateOf(false)
}

@Composable
internal fun PlatformConnectionWorkspace(
    tools: PlatformToolsConnector?, state: PlatformConnectionState, externalBusy: Boolean, detectionEnabled: Boolean,
    onBusyChanged: (Boolean) -> Unit, toolkit: @Composable (ToolkitSnapshot) -> Unit,
) {
    var panel by state::panel
    var detected by remember { mutableStateOf(emptyList<DeviceInfo>()) }
    var status by state::status
    var connecting by remember { mutableStateOf(false) }
    var forcingFastboot by state::forceFastbootRunning
    var forceJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(state.waiting, tools, detectionEnabled) {
        if (!detectionEnabled) { state.waiting = false; return@LaunchedEffect }
        if (!state.waiting || tools == null) return@LaunchedEffect
        try {
            val snapshot = awaitPlatformConnection(tools, { state.preferred }, { detected = it }, { status = it }, {
                connecting = it; onBusyChanged(it)
            })
            state.snapshot = snapshot
            state.opened = false; state.waiting = false
            status = "${snapshot.device.mode.name} connected · information fetched · toolkit ready"
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { status = "Connection failed: ${failure.message}"; state.snapshot = null; state.waiting = false }
        finally { connecting = false; onBusyChanged(false) }
    }
    if (!state.opened) WorkspaceCard {
        WorkbenchDeviceIllustration(Modifier.fillMaxWidth().height(if (state.snapshot == null) 154.dp else 88.dp), compact = state.snapshot != null)
        if (!detectionEnabled) Text("Disconnect MediaTek before connecting ADB / Fastboot.", color = MaterialTheme.colorScheme.primary)
        Text(if (state.snapshot != null) "DEVICE READY" else "DEVICE CONNECTION", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        Text(state.snapshot?.device?.let { "${it.product} · ${it.mode.name}" } ?: "ADB / Fastboot", style = MaterialTheme.typography.headlineSmall)
        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.waiting) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (detected.isNotEmpty() && state.snapshot == null &&
            (detected.size > 1 || state.preferred.isNotBlank() && detected.none { it.id == state.preferred })) Box {
            OutlinedButton(onClick = { menu = true }, enabled = !connecting) { Text(state.preferred.ifBlank { "Choose detected device" }) }
            DropdownMenu(menu, { menu = false }) { detected.forEach { device -> DropdownMenuItem(text = { Text("${device.mode} · ${device.id} · ${device.state}") }, onClick = { state.preferred = device.id; menu = false }) } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = tools != null && detectionEnabled && (state.waiting || !connecting && !externalBusy), onClick = {
                if (state.waiting) { state.waiting = false; status = "Connection stopped." }
                else { state.snapshot = null; state.opened = false; state.waiting = true }
            }) { Text(if (state.waiting) "Stop detection" else if (state.snapshot != null) "Reconnect" else "Connect device") }
            Button(enabled = detectionEnabled && state.snapshot != null && !state.waiting && !externalBusy, onClick = { state.opened = !state.opened }) { Text(if (state.opened) "Connection overview" else "Open toolkit") }
            if (state.snapshot != null) TextButton(enabled = !connecting && !externalBusy, onClick = { state.snapshot = null; state.opened = false; state.preferred = ""; status = "Disconnected. Connect when ready." }) { Text("Disconnect") }
        }
        if (tools?.supportsForceFastboot == true && state.snapshot == null) {
            OutlinedButton(enabled = if (forcingFastboot) true else detectionEnabled && !state.waiting && !connecting && !externalBusy, onClick = {
                if (forcingFastboot) { forceJob?.cancel(); return@OutlinedButton }
                forcingFastboot = true
                onBusyChanged(true)
                status = "Waiting for the MediaTek preloader handshake."
                forceJob = scope.launch {
                    var handedOffToDiscovery = false
                    try {
                        status = tools.forceFastboot()
                        state.preferred = ""
                        state.waiting = true
                        handedOffToDiscovery = true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        status = "Force Fastboot failed: ${failure.message}"
                    } finally {
                        forcingFastboot = false
                        if (!handedOffToDiscovery) onBusyChanged(false)
                        forceJob = null
                    }
                }
            }) { Text(if (forcingFastboot) "Stop Force Fastboot" else "Force Fastboot") }
            Text("Connect the powered-off device and tap its power button repeatedly until the preloader accepts the command.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.snapshot?.let { snapshot ->
            Text("${snapshot.partitions.size} observed partitions · ${snapshot.information.size} information fields", style = MaterialTheme.typography.labelMedium)
            snapshot.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    val snapshot = state.snapshot
    if (state.opened && snapshot != null) {
        WorkspaceCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${snapshot.device.mode.name} toolkit", style = MaterialTheme.typography.titleMedium)
                    Text(snapshot.device.id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(enabled = !externalBusy, onClick = { state.opened = false }) { Text("Overview") }
            }
            ToolkitTabs(listOf("Information", "Commands", if (snapshot.device.mode == DeviceMode.FASTBOOT) "Flash" else "Controls"), panel, !externalBusy) { panel = it }
        }
        Column(Modifier.fillMaxWidth().workbenchEntrance(panel), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (panel) {
            0 -> DeviceInformation(snapshot)
            1 -> DeviceTerminal(tools, snapshot.device, state, externalBusy, onBusyChanged) {
                state.snapshot = null
                state.opened = false
                state.preferred = ""
                state.waiting = true
                status = "Device changed mode or disconnected. Waiting for ADB / Fastboot to reconnect…"
            }
            2 -> toolkit(snapshot)
        }
        }
    }
}

@Composable
internal fun WorkspaceCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun SlotSelector(selected: SlotChoice, enabled: Boolean, showHelp: Boolean = true, onSelect: (SlotChoice) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SlotChoice.entries.forEach { choice ->
            FilterChip(selected = selected == choice, onClick = { onSelect(choice) }, enabled = enabled,
                label = { Text(when (choice) { SlotChoice.EXACT -> "Exact"; SlotChoice.A -> "Slot A"; SlotChoice.B -> "Slot B"; SlotChoice.BOTH -> "Both slots" }) })
        }
    }
    if (showHelp) Text("Only confirmed slot pairs expand; shared partitions are written once.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal class PartitionBrowserState {
    var query by mutableStateOf("")
}

@Composable
internal fun PartitionFlashSelector(
    partitions: List<ToolkitPartition>, selected: String, slot: SlotChoice, enabled: Boolean,
    onPartition: (String) -> Unit, onSlot: (SlotChoice) -> Unit, showSlots: Boolean = true,
    browser: PartitionBrowserState = remember { PartitionBrowserState() },
) {
    var query by browser::query
    val groups = remember(partitions) { groupPartitionInventory(partitions) }
    val filtered = remember(groups, query) { groups.filter { it.matches(query.trim()) } }
    val selectedGroup = groups.firstOrNull { it.contains(selected) }
    Text("Partition inventory", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(query, { query = it.take(128) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Search ${groups.size} partitions") }, enabled = enabled)
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text("PARTITION", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("CAPACITY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    key(query.trim(), partitions) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered) { group ->
                val checked = group.contains(selected)
                val rowColor by animateColorAsState(if (checked) WorkbenchPalette.Selected else MaterialTheme.colorScheme.surface, tween(160))
                Surface(Modifier.fillMaxWidth().selectable(checked, enabled = enabled, role = Role.RadioButton, onClick = {
                    onPartition(group.selectionName(selected)); onSlot(SlotChoice.EXACT)
                }), color = rowColor, shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(group.label, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                            if (group.paired || group.partitions.any { it.hasSlot }) Text("A/B", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(group.partitions.map { it.sizeBytes?.let(::formatCapacity) ?: "Unknown" }.distinct().joinToString(" / "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (filtered.isEmpty()) Text(if (partitions.isEmpty()) "No partition inventory was reported. Reconnect to fetch available targets." else "No matching partitions.", style = MaterialTheme.typography.bodySmall)
    if (selectedGroup != null) {
        Text("Selected · ${selectedGroup.label}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        val base = if (selected.endsWith("_a") || selected.endsWith("_b")) selected.dropLast(2) else selected
        val slotMembers = listOf("${base}_a", "${base}_b").mapNotNull { name -> partitions.singleOrNull { it.name == name } }
        if (slotMembers.size == 2 && selected != base) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(SlotChoice.A to "_a", SlotChoice.B to "_b").forEach { (choice, suffix) ->
                    val actual = slotMembers.first { it.name.endsWith(suffix) }.name
                    val checked = if (showSlots && slot != SlotChoice.EXACT) slot == choice else selected == actual
                    FilterChip(selected = checked, enabled = enabled, onClick = {
                        onPartition(actual)
                        onSlot(if (showSlots) choice else SlotChoice.EXACT)
                    }, label = { Text(choice.label) })
                }
                if (showSlots) FilterChip(selected = slot == SlotChoice.BOTH, enabled = enabled,
                    onClick = { onSlot(SlotChoice.BOTH) }, label = { Text("Both slots") })
            }
        } else if (showSlots && (slotMembers.size == 2 || selectedGroup.partitions.any { it.hasSlot })) {
            SlotSelector(slot, enabled, showHelp = false, onSelect = onSlot)
        }
        if (showSlots) {
            val targets = runCatching { ToolkitSlots.targets(selected, slot, partitions) }.getOrDefault(emptyList())
            Text("Write target${if (targets.size == 1) "" else "s"}: ${targets.joinToString()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("Target: $selected", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DeviceInformation(snapshot: ToolkitSnapshot) {
    var expanded by remember(snapshot) { mutableStateOf(false) }
    WorkspaceCard {
        Text("Device information", style = MaterialTheme.typography.titleMedium)
        val important = snapshot.information.filterKeys { it in setOf("product", "unlocked", "secure", "current-slot", "is-userspace", "version-bootloader", "ro.product.model", "ro.product.manufacturer", "ro.build.version.release", "ro.boot.flash.locked", "ro.boot.verifiedbootstate") }
        (if (expanded) snapshot.information else important).forEach { (key, value) -> Text("$key  ·  $value", style = MaterialTheme.typography.bodySmall) }
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show essentials" else "All ${snapshot.information.size} fields") }
        if (snapshot.partitions.isEmpty()) Text("This device did not expose a partition inventory. Getvar and manual partition commands remain available.", style = MaterialTheme.typography.bodySmall)
        else Text("${snapshot.partitions.size} partitions fetched. Open the toolkit task to select a target.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun DeviceTerminal(tools: PlatformToolsConnector?, device: DeviceInfo, state: PlatformConnectionState, externalBusy: Boolean, onBusyChanged: (Boolean) -> Unit, onInvalidated: () -> Unit) {
    val scope = rememberCoroutineScope()
    val identity = "${device.mode}:${device.id}"
    LaunchedEffect(identity) {
        if (state.terminalDevice != identity) {
            state.terminalDevice = identity
            state.terminalCommand = if (device.mode == DeviceMode.FASTBOOT) "getvar:all" else "getprop"
            state.terminalOutput = ""
        }
    }
    var command by state::terminalCommand
    var output by state::terminalOutput
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    var saveDialog by remember { mutableStateOf(false) }
    var saveName by remember { mutableStateOf("") }
    var saveCommand by remember { mutableStateOf("") }
    var saveError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(identity, tools) {
        if (device.mode == DeviceMode.FASTBOOT && tools != null) {
            state.savedFastbootCommands = runCatching { tools.loadSavedFastbootCommands() }.getOrDefault(emptyList())
        }
    }
    WorkspaceCard {
        Text("Command console", style = MaterialTheme.typography.titleMedium)
        Text(if (device.mode == DeviceMode.ADB) "ADB shell · commands run on the device" else "Fastboot protocol · bootloader support varies. Use reboot bootloader or reboot-bootloader; an optional fastboot prefix is accepted.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val presets = if (device.mode == DeviceMode.ADB) listOf("Common info" to "getprop", "Locked state" to "getprop ro.boot.flash.locked", "Partition links" to "ls -1 /dev/block/by-name", "Storage" to "df -h", "Battery" to "dumpsys battery", "Kernel" to "uname -a") else listOf("All getvar" to "getvar:all", "Locked state" to "getvar:unlocked", "Active slot" to "getvar:current-slot", "Fastbootd?" to "getvar:is-userspace", "Bootloader" to "reboot-bootloader", "Reboot" to "reboot", "Set slot A" to "set_active:a", "Set slot B" to "set_active:b")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            presets.forEach { (label, value) -> TextButton(enabled = !busy && !externalBusy, onClick = { command = value }) { Text(label) } }
            if (device.mode == DeviceMode.FASTBOOT) {
                state.savedFastbootCommands.forEach { saved ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AssistChip(enabled = !busy && !externalBusy, onClick = { command = saved.command }, label = { Text(saved.name) })
                        TextButton(enabled = !busy && !externalBusy, onClick = {
                            scope.launch {
                                runCatching {
                                    val updated = state.savedFastbootCommands.filterNot { it.name == saved.name }
                                    tools?.saveFastbootCommands(updated) ?: error("Connector unavailable")
                                    state.savedFastbootCommands = updated
                                }.onFailure { output = "Could not remove command: ${it.message}" }
                            }
                        }) { Text("×") }
                    }
                }
                TextButton(enabled = !busy && !externalBusy, onClick = { saveName = ""; saveCommand = command; saveError = null; saveDialog = true }) { Text("+") }
            }
        }
        OutlinedTextField(command, { command = it.take(4096) }, Modifier.fillMaxWidth(), label = { Text("Custom ${device.mode.name} command") }, singleLine = true, enabled = !busy && !externalBusy)
        Button(enabled = !busy && !externalBusy && command.isNotBlank(), onClick = { pending = command }) { Text(if (busy) "Running…" else "Review & run") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        SelectionContainer { Text(output.ifBlank { "Command output will appear here." }, Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
    }
    pending?.let { request -> AlertDialog(onDismissRequest = { pending = null }, title = { Text("Run device command?") }, text = { Text("${device.id}\n$request\n\nDevice commands can change or erase data. Commands requiring an image must use the image workflow.") }, confirmButton = { TextButton(onClick = {
        pending = null; busy = true; onBusyChanged(true)
        scope.launch {
            try {
                ToolkitProtocol.validateCommand(request)
                output = "$ $request\n" + (tools?.executeDeviceCommand(device.id, device.mode, request) ?: error("Connector unavailable")).take(128 * 1024)
                val reconnectCommand = when (device.mode) {
                    DeviceMode.ADB -> request.trimStart().split(Regex("\\s+"), limit = 2).firstOrNull()?.equals("reboot", ignoreCase = true) == true
                    DeviceMode.FASTBOOT -> runCatching {
                        ToolkitProtocol.normalizeFastbootWireCommand(request)
                            .lowercase()
                            .let { it == "reboot" || it.startsWith("reboot ") || it.startsWith("reboot-") }
                    }.getOrDefault(false)
                    else -> false
                }
                if (reconnectCommand) onInvalidated()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { output = "Failed: ${e.message}" }
            finally { busy = false; onBusyChanged(false) }
        }
    }) { Text("Run command") } }, dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }) }
    if (saveDialog) AlertDialog(
        onDismissRequest = { saveDialog = false },
        title = { Text("Save Fastboot command") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(saveName, { saveName = it.take(48) }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(saveCommand, { saveCommand = it.take(4096) }, label = { Text("Fastboot command") }, singleLine = true)
                saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(enabled = saveName.isNotBlank() && saveCommand.isNotBlank(), onClick = {
            scope.launch {
                runCatching {
                    val updated = validateSavedCommands(state.savedFastbootCommands + SavedFastbootCommand(saveName.trim(), saveCommand.trim()))
                    tools?.saveFastbootCommands(updated) ?: error("Connector unavailable")
                    state.savedFastbootCommands = updated
                    output = "Saved Fastboot command: ${saveName.trim()}"
                    saveDialog = false
                }.onFailure { saveError = it.message ?: "Could not save Fastboot command" }
            }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { saveDialog = false }) { Text("Cancel") } },
    )
}

/** Compact task navigation shared by both connected toolkits. */
@Composable
internal fun ToolkitTabs(labels: List<String>, selected: Int, enabled: Boolean, onSelected: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            labels.forEachIndexed { index, label ->
                val active = index == selected
                val container by animateColorAsState(if (active) WorkbenchPalette.Selected else androidx.compose.ui.graphics.Color.Transparent, tween(160))
                val foreground by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, tween(160))
                TextButton(enabled = enabled, onClick = { if (!active) onSelected(index) },
                    colors = ButtonDefaults.textButtonColors(containerColor = container, contentColor = foreground),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) { Text(label) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
