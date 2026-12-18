package dev.amtx

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.amtx.domain.*
import kotlinx.coroutines.delay
import dev.amtx.domain.FirmwareCatalog
import dev.amtx.domain.FirmwareManifest
import dev.amtx.domain.ScatterMatcher
import dev.amtx.domain.DeviceInfo
import dev.amtx.domain.DeviceMode
import dev.amtx.domain.PlatformToolsConnector
import dev.amtx.domain.FastbootFlashPlan
import dev.amtx.domain.FastbootFlashImage
import dev.amtx.domain.FlashJobController
import dev.amtx.domain.FlashJobSnapshot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

private enum class Section(val title: String) {
    PLATFORM("ADB / Fastboot"), MTK("MediaTek"), JOBS("Activity"), SETTINGS("Settings")
}

private val Accent = Color(0xFFEDB892)

@Composable
fun App(platformTools: PlatformToolsConnector? = null, onPickImage: (((String) -> Unit) -> Unit)? = null, onPickFirmwareFolder: (((Result<FirmwareCatalog>) -> Unit) -> Unit)? = null, onPickMtkFile: ((String, (String) -> Unit) -> Unit)? = null, onSaveMtkImage: ((String, (String) -> Unit) -> Unit)? = null, onMtkBusyChanged: (Boolean) -> Unit = {}) {
    var selected by remember { mutableStateOf(Section.PLATFORM) }
    val platformDraft = remember { PlatformDraft() }
    val mtkDraft = remember { MtkDraft() }
    val activity = remember { mutableStateListOf<String>() }
    val recordEvent: (String) -> Unit = { event -> activity.add(0, event); while (activity.size > 80) activity.removeAt(activity.lastIndex) }
    var mtkBusy by remember { mutableStateOf(false) }
    val platformConnection = remember { PlatformConnectionState() }
    val mtkConnection = remember { MtkConnectionState() }
    platformDraft.activeSnapshot = platformConnection.snapshot
    var devices by remember { mutableStateOf(emptyList<DeviceInfo>()) }
    var scanDone by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var connectorError by remember { mutableStateOf<String?>(null) }
    var permissionRequesting by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val flashJobs = remember(platformTools, scope) { platformTools?.let { FlashJobController(it, scope) } }
    val flashJobState = flashJobs?.state?.collectAsState()?.value ?: FlashJobSnapshot()
    val ownership = ConnectionOwnership(platformConnection.waiting, platformConnection.snapshot != null, mtkConnection.waiting, mtkConnection.partitions.isNotEmpty() || mtkDraft.requiresDisconnect, platformConnection.forceFastbootRunning)
    val mtkOwnsTransport = ownership.mediaTekOwnsTransport
    val uiBusy = mtkBusy || mtkConnection.waiting || platformConnection.forceFastbootRunning || scanning || flashJobState.running
    LaunchedEffect(selected, mtkOwnsTransport) {
        if (selected != Section.PLATFORM || mtkOwnsTransport) platformConnection.waiting = false
    }
    LaunchedEffect(uiBusy) { onMtkBusyChanged(uiBusy) }
    AmtWorkbenchTheme {
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val compact = maxWidth < 1000.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val connectionLabel = when {
                mtkDraft.requiresDisconnect -> "●  MediaTek cleanup required"
                mtkConnection.partitions.isNotEmpty() -> "●  MediaTek DA connected"
                mtkConnection.waiting -> "◌  Waiting for MediaTek USB"
                platformConnection.snapshot != null -> "●  ${platformConnection.snapshot!!.device.mode} connected"
                platformConnection.waiting -> "◌  Waiting for device"
                scanning -> "◌  Scanning devices"
                devices.isNotEmpty() -> "●  ${devices.size} device${if (devices.size == 1) "" else "s"}"
                scanDone -> "○  No devices found"
                platformTools == null -> "○  Connector unavailable"
                else -> "○  Ready to scan"
            }
            val onRefresh = {
                if (platformTools != null && !uiBusy && !mtkOwnsTransport) scope.launch {
                    scanning = true
                    val adb = runCatching { platformTools.listAdbDevices() }
                    val fastboot = runCatching { platformTools.listFastbootDevices() }
                    val usb = runCatching { platformTools.listUsbDevices() }
                    devices = adb.getOrDefault(emptyList()) + fastboot.getOrDefault(emptyList()) + usb.getOrDefault(emptyList())
                    connectorError = listOfNotNull(adb.exceptionOrNull()?.message, fastboot.exceptionOrNull()?.message, usb.exceptionOrNull()?.message).distinct().joinToString(" · ").ifBlank { null }
                    scanDone = true
                    scanning = false
                }
            }
            val page: @Composable (Boolean) -> Unit = { narrow ->
                when (selected) {
                    Section.PLATFORM -> PlatformConnectionWorkspace(platformTools, platformConnection, uiBusy || mtkOwnsTransport, ownership.platformEnabled, { mtkBusy = it; onMtkBusyChanged(it) }) { snapshot -> PlatformPage(
                        listOf(snapshot.device), snapshot, platformTools, flashJobs, flashJobState, scanning, connectorError, onRefresh, narrow,
                        permissionRequesting, onPickImage, onPickFirmwareFolder, platformDraft, platformConnection, uiBusy || mtkOwnsTransport, { mtkBusy = it }, { device ->
                            if (permissionRequesting == null) scope.launch {
                                permissionRequesting = device.id
                                val granted = runCatching { platformTools?.requestUsbPermission(device.id) == true }
                                connectorError = granted.exceptionOrNull()?.message
                                permissionRequesting = null
                                onRefresh()
                            }
                        },
                    )
                    }
                    Section.MTK -> MtkPage(narrow, platformTools, mtkConnection, ownership.mediaTekEnabled, onPickMtkFile, onPickImage, onSaveMtkImage, onPickFirmwareFolder, mtkDraft, recordEvent) { mtkBusy = it; onMtkBusyChanged(it) }
                    Section.JOBS -> JobsPage(flashJobState, activity)
                    Section.SETTINGS -> SettingsPage()
                }
            }
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                if (!compact) {
                    Surface(color = WorkbenchPalette.Surface, modifier = Modifier.width(176.dp).fillMaxHeight()) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 26.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("AMT / X", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge, color = Accent, fontWeight = FontWeight.SemiBold)
                            Text("DEVICE WORKBENCH", Modifier.padding(horizontal = 14.dp, vertical = 12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Section.entries.filter { it != Section.SETTINGS }.forEach { section ->
                                WorkbenchNavigation(section, selected == section, !uiBusy) { selected = section }
                            }
                            Spacer(Modifier.weight(1f))
                            WorkbenchNavigation(Section.SETTINGS, selected == Section.SETTINGS, !uiBusy) { selected = Section.SETTINGS }
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    AppHeader(selected, connectionLabel, compact, Modifier.padding(horizontal = if (compact) 20.dp else 32.dp, vertical = if (compact) 18.dp else 24.dp))
                    HorizontalDivider(color = WorkbenchPalette.Border)
                    Column(Modifier.weight(1f).fillMaxWidth().workbenchEntrance(selected).verticalScroll(rememberScrollState()).padding(horizontal = if (compact) 16.dp else 28.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        page(compact)
                    }
                    if (flashJobState.running || mtkBusy || mtkConnection.waiting) {
                        Surface(color = WorkbenchPalette.Inset) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (flashJobState.running) flashJobState.message else if (mtkConnection.waiting) "Waiting for MediaTek USB" else "Device operation in progress", style = MaterialTheme.typography.labelMedium, color = Accent)
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }
                    }
                    if (compact) {
                        Surface(color = WorkbenchPalette.Surface, tonalElevation = 3.dp) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                                Section.entries.forEach { section ->
                                    val navigationTint by animateColorAsState(if (section == selected) Accent else MaterialTheme.colorScheme.onSurfaceVariant, tween(160))
                                    Column(Modifier.weight(1f).heightIn(min = 54.dp).selectable(selected = section == selected, enabled = !uiBusy, role = Role.Tab) { selected = section }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        SectionMark(section, navigationTint)
                                        Text(section.shortTitle(), style = MaterialTheme.typography.labelSmall, color = navigationTint)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Section.shortTitle() = when (this) {
    Section.PLATFORM -> "ADB / Fastboot"
    Section.MTK -> "MediaTek"
    Section.JOBS -> "Activity"
    Section.SETTINGS -> "Settings"
}

@Composable
private fun SectionMark(section: Section, tint: Color) {
    WorkbenchIcon(when(section) { Section.PLATFORM -> WorkbenchSymbol.Device; Section.MTK -> WorkbenchSymbol.Partition; Section.JOBS -> WorkbenchSymbol.Activity; Section.SETTINGS -> WorkbenchSymbol.Settings }, Modifier.size(20.dp), tint)
}

@Composable
private fun WorkbenchNavigation(section: Section, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val container by animateColorAsState(if (selected) WorkbenchPalette.Selected else Color.Transparent, tween(160))
    Surface(color = container, shape = RoundedCornerShape(9.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick).padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionMark(section, if (selected) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(section.title, style = MaterialTheme.typography.labelLarge, color = if (selected) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AppHeader(section: Section, connectionLabel: String, compact: Boolean = false, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(section.title, style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
            if (!compact) Text("AMT-X  /  DEVICE SERVICE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(connectionLabel.replace("●  ", "").replace("◌  ", "").replace("○  ", ""), style = MaterialTheme.typography.labelMedium, color = Accent)
    }
}

private class PlatformDraft {
    var activeSnapshot: ToolkitSnapshot? = null
    val partitionBrowser = PartitionBrowserState()
    var flashPanel by mutableStateOf(0)
    var slotChoice by mutableStateOf(SlotChoice.EXACT)
    var imagePath by mutableStateOf("")
    var firmwareCatalog by mutableStateOf<FirmwareCatalog?>(null)
    var selectedManifest by mutableStateOf<FirmwareManifest?>(null)
    var catalogError by mutableStateOf<String?>(null)
    var selectedScatterEntries by mutableStateOf(emptySet<ScatterMatcher.Entry>())
    var partitionName by mutableStateOf("")
}
private class MtkDraft {
    var requiresDisconnect by mutableStateOf(false)
    var panel by mutableStateOf(0)
    var slotChoice by mutableStateOf(SlotChoice.EXACT)
    var imagePath by mutableStateOf("")
    var selectedPartition by mutableStateOf("")
    var writeResult by mutableStateOf<String?>(null)
    var transferResult by mutableStateOf<String?>(null)
    var reportedWrite by mutableStateOf<String?>(null)
    var reportedTransfer by mutableStateOf<String?>(null)
}

@Composable
private fun PlatformPage(
    devices: List<DeviceInfo>,
    snapshot: ToolkitSnapshot,
    platformTools: PlatformToolsConnector?,
    flashJobs: FlashJobController?,
    flashJobState: FlashJobSnapshot,
    scanning: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    compact: Boolean,
    permissionRequesting: String?,
    onPickImage: (((String) -> Unit) -> Unit)?,
    onPickFirmwareFolder: (((Result<FirmwareCatalog>) -> Unit) -> Unit)?,
    draft: PlatformDraft,
    connection: PlatformConnectionState,
    interactionBusy: Boolean,
    onOperationBusy: (Boolean) -> Unit,
    onRequestUsbPermission: (DeviceInfo) -> Unit,
) {
    var flashPanel by draft::flashPanel
    var selectedFastboot by remember(snapshot.device.id, devices) { mutableStateOf(snapshot.device.takeIf { it.mode == DeviceMode.FASTBOOT }?.id.orEmpty()) }
    var selectedAdb by remember(devices) { mutableStateOf(devices.firstOrNull { it.mode == DeviceMode.ADB && it.connected }?.id.orEmpty()) }
    var adbBusy by remember { mutableStateOf(false) }
    var adbResult by remember { mutableStateOf<String?>(null) }
    var partitionName by draft::partitionName
    LaunchedEffect(snapshot) { if (snapshot.partitions.none { it.name == partitionName }) partitionName = snapshot.partitions.firstOrNull()?.name.orEmpty() }
    var slotChoice by draft::slotChoice
    var imagePath by draft::imagePath
    var firmwareCatalog by draft::firmwareCatalog
    var selectedManifest by draft::selectedManifest
    var catalogError by draft::catalogError
    var manifestMenu by remember { mutableStateOf(false) }
    var confirmationPlan by remember { mutableStateOf<FastbootFlashPlan?>(null) }
    val flashing = flashJobState.running || interactionBusy
    var flashResult by remember { mutableStateOf<String?>(null) }
    var selectedScatterEntries by draft::selectedScatterEntries
    LaunchedEffect(firmwareCatalog, selectedManifest) {
        val entries = selectedManifest?.entries.orEmpty()
        selectedScatterEntries = selectedScatterEntries.filter { selected ->
            entries.any { it.partition == selected.partition && it.fileName == selected.fileName }
        }.toSet()
    }
    val scope = rememberCoroutineScope()
    val fastbootDevices = devices.filter { it.mode == DeviceMode.FASTBOOT && it.connected }
    val adbDevices = devices.filter { it.mode == DeviceMode.ADB && it.connected && it.state in setOf("device", "recovery", "rescue") }
    val selectedAdbAccessible = adbDevices.any { it.id == selectedAdb }
    val scatterMatches = remember(firmwareCatalog, selectedManifest) {
        selectedManifest?.let { manifest -> ScatterMatcher.matchCatalog(manifest.entries, firmwareCatalog?.images.orEmpty()) }.orEmpty()
    }
    val validPartition = partitionName.matches(Regex("[A-Za-z0-9._-]{1,58}")) && snapshot.partitions.any { it.name == partitionName }
    val selectedFastbootAccessible = snapshot.device.mode == DeviceMode.FASTBOOT && snapshot.device.id == selectedFastboot && fastbootDevices.any { it.id == selectedFastboot && it.state != "permission required" }
    val flashReady = platformTools?.supportsFastbootFlash == true && selectedFastboot.isNotBlank() && selectedFastbootAccessible && validPartition && imagePath.isNotBlank()
    WorkbenchTaskSurface(compact, snapshot.device.product.ifBlank { snapshot.device.id }, listOf("Transport" to snapshot.device.mode.name, "Device" to snapshot.device.id, "Partition" to partitionName.ifBlank { "Not selected" }, "Image" to imagePath.substringAfterLast('/').substringAfterLast('\\').ifBlank { "Not selected" })) {
        Column(Modifier.workbenchEntrance(flashPanel).padding(if (compact) 16.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (snapshot.device.mode == DeviceMode.ADB) "Device controls" else "Flash images", style = MaterialTheme.typography.titleMedium)
            if (snapshot.device.mode == DeviceMode.ADB) {
            Text("ADB device actions", style = MaterialTheme.typography.titleMedium)
            Text("Reboot the selected authorized device or enter its bootloader.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (devices.any { it.mode == DeviceMode.ADB && it.state == "unauthorized" }) Text("Unlock the target and approve its USB debugging prompt, then refresh devices.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            var adbMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { adbMenu = true }, enabled = adbDevices.isNotEmpty() && !adbBusy) {
                    Text(adbDevices.firstOrNull { it.id == selectedAdb }?.let { it.product + " · " + it.id } ?: "Select ADB device")
                }
                DropdownMenu(expanded = adbMenu, onDismissRequest = { adbMenu = false }) {
                    adbDevices.forEach { device ->
                        DropdownMenuItem(text = { Text(device.product + " · " + device.id) }, onClick = { selectedAdb = device.id; adbMenu = false })
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        adbBusy = true; onOperationBusy(true)
                        adbResult = runCatching { platformTools?.rebootAdbDevice(selectedAdb) ?: error("ADB actions unavailable") }
                            .fold({
                                connection.snapshot = null
                                connection.opened = false
                                connection.preferred = ""
                                connection.waiting = true
                                it.ifBlank { "Reboot request sent. Waiting for the device to reconnect…" }
                            }, { "Failed: " + (it.message ?: "ADB reboot failed") })
                        adbBusy = false; onOperationBusy(false)
                    }
                }, enabled = platformTools?.supportsAdbActions == true && selectedAdbAccessible && !adbBusy && !flashing) { Text("Reboot") }
                OutlinedButton(onClick = {
                    scope.launch {
                        adbBusy = true; onOperationBusy(true)
                        adbResult = runCatching { platformTools?.rebootAdbDevice(selectedAdb, toBootloader = true) ?: error("ADB actions unavailable") }
                            .fold({
                                connection.snapshot = null
                                connection.opened = false
                                connection.preferred = ""
                                connection.waiting = true
                                it.ifBlank { "Bootloader reboot request sent. Waiting for Fastboot…" }
                            }, { "Failed: " + (it.message ?: "ADB reboot failed") })
                        adbBusy = false; onOperationBusy(false)
                    }
                }, enabled = platformTools?.supportsAdbActions == true && selectedAdbAccessible && !adbBusy && !flashing) { Text("Reboot to bootloader") }
            }
            if (adbResult != null) Text(adbResult!!, color = if (adbResult!!.startsWith("Failed:")) MaterialTheme.colorScheme.error else Accent, style = MaterialTheme.typography.bodySmall)
            }
            if (snapshot.device.mode == DeviceMode.FASTBOOT) {
            ToolkitTabs(listOf("Individual image", "Firmware"), flashPanel, !flashing) { flashPanel = it }
            if (flashPanel == 1) {
            Text("Firmware plan", style = MaterialTheme.typography.titleMedium)
            Text("Select a firmware folder containing a scatter file and images.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (onPickFirmwareFolder != null) {
                OutlinedButton(enabled = !flashing, onClick = {
                    onPickFirmwareFolder { result ->
                        if (draft.activeSnapshot === snapshot) result.fold(
                            onSuccess = { catalog ->
                                firmwareCatalog = catalog
                                selectedManifest = catalog.manifests.firstOrNull()
                                catalogError = if (catalog.manifests.isEmpty()) "No valid scatter manifest found in ${catalog.folderName}" else null
                            },
                            onFailure = { catalogError = it.message ?: "Could not read firmware folder" },
                        )
                    }
                }) { Text(if (firmwareCatalog == null) "Choose firmware folder" else "Change firmware folder") }
            }
            firmwareCatalog?.let { catalog ->
                Text("${catalog.folderName} · ${catalog.images.size} files · ${catalog.manifests.size} scatter file(s)", style = MaterialTheme.typography.bodySmall)
                if (catalog.manifests.size > 1) {
                    Box {
                        OutlinedButton(onClick = { manifestMenu = true }, enabled = !flashing) { Text(selectedManifest?.displayName ?: "Select scatter file") }
                        DropdownMenu(expanded = manifestMenu, onDismissRequest = { manifestMenu = false }) {
                            catalog.manifests.forEach { manifest ->
                                DropdownMenuItem(text = { Text(manifest.displayName) }, onClick = { selectedManifest = manifest; manifestMenu = false })
                            }
                        }
                    }
                } else if (selectedManifest != null) Text("Scatter: ${selectedManifest!!.displayName}", style = MaterialTheme.typography.bodySmall)
                if (selectedManifest != null) {
                    SlotSelector(slotChoice, !flashing) { slotChoice = it }
                    Text("${scatterMatches.count { it.path != null }} of ${scatterMatches.size} images matched", color = Accent, style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !flashing, onClick = { selectedScatterEntries = scatterMatches.filter { it.path != null }.mapTo(mutableSetOf()) { it.entry }; flashResult = null }) { Text("Select all matched") }
                        TextButton(enabled = !flashing, onClick = { selectedScatterEntries = emptySet(); flashResult = null }) { Text("Clear selection") }
                        Text("${selectedScatterEntries.size} selected", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    key(firmwareCatalog, selectedManifest) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(scatterMatches) { match ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text("${match.entry.partition} · ${match.entry.fileName}", style = MaterialTheme.typography.bodyMedium)
                                    Text(if (match.path == null) (if (match.status == ScatterMatcher.Status.AMBIGUOUS) "Ambiguous filename · choose a unique image name" else "Image file not found") else match.path.substringAfterLast('/').substringAfterLast('\\'), color = if (match.path == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                                if (match.path != null) {
                                    Checkbox(
                                        checked = match.entry in selectedScatterEntries,
                                        onCheckedChange = { checked ->
                                            selectedScatterEntries = if (checked) selectedScatterEntries + match.entry else selectedScatterEntries - match.entry
                                            flashResult = null
                                        },
                                        enabled = !flashing,
                                    )
                                }
                                if (match.path != null) TextButton(onClick = { partitionName = match.entry.partition; imagePath = match.path; flashResult = null }) { Text("Select") }
                            }
                        }
                    }
                    }
                    val selectedBatch = scatterMatches.filter { it.entry in selectedScatterEntries && it.path != null }
                    val batchPlan = runCatching {
                        FastbootFlashPlan(selectedFastboot, selectedBatch.flatMap { match -> ToolkitSlots.targets(match.entry.partition, slotChoice, snapshot.partitions).map { FastbootFlashImage(it, requireNotNull(match.path), match.entry.fileName) } })
                    }
                    val batchReady = selectedFastbootAccessible && platformTools?.supportsFastbootFlash == true && batchPlan.isSuccess
                    Button(onClick = { confirmationPlan = batchPlan.getOrNull() }, enabled = batchReady && !flashing) {
                        Text("Review ${selectedBatch.size}-image scatter flash")
                    }
                    if (selectedBatch.isNotEmpty() && batchPlan.isFailure) Text(batchPlan.exceptionOrNull()?.message.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (!selectedFastbootAccessible && selectedScatterEntries.isNotEmpty()) Text("Connect and select an accessible Fastboot device below.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (catalogError != null) Text(catalogError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (flashPanel == 0) {
            Text("Fastboot partition flash", style = MaterialTheme.typography.titleMedium)
            Text("Select a connected Fastboot target, partition, and image. The write requires confirmation.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            var deviceMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { deviceMenu = true }, enabled = fastbootDevices.isNotEmpty() && !flashing) {
                    Text(fastbootDevices.firstOrNull { it.id == selectedFastboot }?.let { "${it.product} · ${it.id}" } ?: "Select Fastboot device")
                }
                DropdownMenu(expanded = deviceMenu, onDismissRequest = { deviceMenu = false }) {
                    fastbootDevices.forEach { device ->
                        DropdownMenuItem(text = { Text("${device.product} · ${device.id}") }, onClick = { selectedFastboot = device.id; deviceMenu = false })
                    }
                }
            }
            if (selectedFastboot.isNotBlank() && selectedFastboot != snapshot.device.id) Text("Reconnect to this device to fetch its partitions before flashing.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            PartitionFlashSelector(
                snapshot.partitions.takeIf { snapshot.device.mode == DeviceMode.FASTBOOT && snapshot.device.id == selectedFastboot }.orEmpty(),
                partitionName, slotChoice, !flashing,
                onPartition = { partitionName = it; flashResult = null }, onSlot = { slotChoice = it; flashResult = null }, browser = draft.partitionBrowser,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(imagePath, { imagePath = it; flashResult = null }, Modifier.weight(1f), enabled = !flashing, label = { Text("Image file") }, placeholder = { Text("Choose a firmware image") }, readOnly = onPickImage != null, singleLine = true)
                if (onPickImage != null) OutlinedButton(enabled = !flashing, onClick = { onPickImage { if (draft.activeSnapshot === snapshot) { imagePath = it; flashResult = null } } }) { Text("Browse") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        runCatching { FastbootFlashPlan(selectedFastboot, ToolkitSlots.targets(partitionName, slotChoice, snapshot.partitions).map { FastbootFlashImage(it, imagePath, imagePath.substringAfterLast('/').substringAfterLast('\\')) }) }
                            .onSuccess { confirmationPlan = it }.onFailure { flashResult = it.message }
                    },
                    enabled = flashReady && !flashing,
                ) { Text(if (flashing) "Flashing…" else "Review flash") }
                if (platformTools?.supportsFastbootFlash != true) Text("Fastboot writes are not available on this platform yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            }
            if (flashResult != null) Text(flashResult!!, color = if (flashResult!!.startsWith("Failed:")) MaterialTheme.colorScheme.error else Accent, style = MaterialTheme.typography.bodySmall)
            if (flashJobState.deviceId != null) {
                Text(flashJobState.message, color = if (flashJobState.failed) MaterialTheme.colorScheme.error else Accent, style = MaterialTheme.typography.bodySmall)
                if (flashing) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            confirmationPlan?.let { plan ->
                AlertDialog(
                    onDismissRequest = { confirmationPlan = null },
                    title = { Text("Confirm ${plan.images.size} partition write(s)") },
                    text = {
                        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Target: ${plan.deviceId}. These writes replace the selected partitions. Every image is checked before the sequence starts. Execution stops on a failed write.")
                            plan.images.forEach { Text("${it.partition}  ←  ${it.displayName}", style = MaterialTheme.typography.bodySmall) }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmationPlan = null
                            runCatching { flashJobs?.start(plan) ?: error("Platform tools unavailable") }
                                .onSuccess { flashResult = null }.onFailure { flashResult = "Failed: ${it.message}" }
                        }, enabled = !flashing) { Text("Write ${plan.images.size} partition(s)") }
                    },
                    dismissButton = { TextButton(onClick = { confirmationPlan = null }) { Text("Cancel") } },
                )
            }
            }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        }
    }
}

@Composable
private fun MtkPage(compact: Boolean, platformTools: PlatformToolsConnector?, connection: MtkConnectionState, detectionEnabled: Boolean, onPickMtkFile: ((String, (String) -> Unit) -> Unit)?, onPickImage: (((String) -> Unit) -> Unit)?, onSaveMtkImage: ((String, (String) -> Unit) -> Unit)?, onPickFirmwareFolder: (((Result<FirmwareCatalog>) -> Unit) -> Unit)?, draft: MtkDraft, onEvent: (String) -> Unit, onBusyChanged: (Boolean) -> Unit) {
    var mtkPanel by draft::panel
    var probing by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<String?>(null) }
    var daPath by connection::da
    var authPath by connection::auth
    var preloaderPath by connection::preloader
    var partitionBusy by remember { mutableStateOf(false) }
    var partitions by connection::partitions
    var waiting by connection::waiting
    var discoveryDiagnostic by remember { mutableStateOf<String?>(null) }
    var showDiscoveryDetails by remember { mutableStateOf(false) }
    var connectionStatus by remember { mutableStateOf(if (partitions.isNotEmpty()) "DA session connected · toolkit ready" else "Choose your device-compatible DA, then connect. Detection waits for plug-in or restart.") }
    var slotChoice by draft::slotChoice
    var partitionError by remember { mutableStateOf<String?>(null) }
    var selectedPartition by draft::selectedPartition
    LaunchedEffect(partitions) { if (partitions.none { it.name == selectedPartition }) selectedPartition = partitions.firstOrNull()?.name.orEmpty() }
    var imagePath by draft::imagePath
    var confirmingWrite by remember { mutableStateOf(false) }
    var writeBusy by remember { mutableStateOf(false) }
    var writeProgress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var writeResult by draft::writeResult
    var transferBusy by remember { mutableStateOf(false) }
    var transferProgress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var transferResult by draft::transferResult
    var confirmingErase by remember { mutableStateOf(false) }
    var eraseConfirmation by remember { mutableStateOf("") }
    var scatterBusy by remember { mutableStateOf(false) }
    LaunchedEffect(writeResult) { if (writeResult == null) draft.reportedWrite = null else writeResult?.takeIf { it != draft.reportedWrite }?.let { draft.reportedWrite = it; onEvent("MediaTek · $it") } }
    LaunchedEffect(transferResult) { if (transferResult == null) draft.reportedTransfer = null else transferResult?.takeIf { it != draft.reportedTransfer }?.let { draft.reportedTransfer = it; onEvent("MediaTek · $it") } }
    var advancedConnection by remember { mutableStateOf(false) }
    val transportBusy = probing || partitionBusy || writeBusy || transferBusy || scatterBusy || !detectionEnabled
    val operationBusy = transportBusy || draft.requiresDisconnect
    val scope = rememberCoroutineScope()
    WorkbenchTaskSurface(compact, if (partitions.isNotEmpty()) "MediaTek session" else "Connection setup", listOf("Transport" to "MediaTek USB", "Inventory" to if (partitions.isEmpty()) "Not connected" else "${partitions.size} partitions", "Partition" to selectedPartition.ifBlank { "Not selected" }, "Image" to imagePath.substringAfterLast('/').substringAfterLast('\\').ifBlank { "Not selected" })) {
        Column(Modifier.workbenchEntrance(connection.opened to mtkPanel).padding(if (compact) 16.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!detectionEnabled) Text("Disconnect ADB / Fastboot before connecting MediaTek.", color = MaterialTheme.colorScheme.primary)
            if (draft.requiresDisconnect) Text("MediaTek cleanup failed. Disconnect before starting another operation.", color = MaterialTheme.colorScheme.error)
            if (connection.opened && partitions.isNotEmpty()) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("MediaTek toolkit", style = MaterialTheme.typography.titleMedium)
                    TextButton(enabled = !operationBusy, onClick = { connection.opened = false }) { Text("Back to connection") }
                }
                ToolkitTabs(listOf("Partitions", "Flash", "Firmware", "Backup"), mtkPanel, !operationBusy) { mtkPanel = it }
            }
            if (!connection.opened) {
            WorkbenchDeviceIllustration(Modifier.fillMaxWidth().height(if (compact) 138.dp else 190.dp), compact = compact)
            Text(if (partitions.isNotEmpty()) "Device ready" else "Connect your device", style = MaterialTheme.typography.headlineSmall)
            if (transportBusy && detectionEnabled && !waiting) Text("MediaTek operation in progress. Keep the USB connection and app open until completion.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled = platformTools?.supportsMtkProbe == true && !operationBusy && partitions.isEmpty() && !waiting, onClick = {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    if (draft.requiresDisconnect || probing || partitionBusy || writeBusy || transferBusy || scatterBusy) return@launch
                    probing = true
                    onBusyChanged(true)
                    try {
                        probeResult = runCatching { platformTools?.probeMediaTekDevice() ?: error("MediaTek connection is unavailable") }
                            .fold({ it }, { "Identification failed: " + (it.message ?: "MediaTek device could not be read") })
                    } finally {
                        probing = false
                        onBusyChanged(false)
                    }
                }
            }, modifier = if (compact) Modifier.fillMaxWidth() else Modifier) {
                Text(if (probing) "Identifying…" else "Identify connected MediaTek device")
            }
            if (platformTools?.supportsMtkProbe != true) Text("MediaTek USB identification is unavailable with this platform connector.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            probeResult?.let { Text(it, color = if (it.startsWith("Identification failed:")) MaterialTheme.colorScheme.error else Accent, style = MaterialTheme.typography.bodyMedium) }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Text("Connection files", style = MaterialTheme.typography.titleMedium)
            Text("Select a compatible Download Agent. Authentication and preloader files are optional. Connect prepares the device and reads its partition table.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = onPickMtkFile != null && !operationBusy && partitions.isEmpty() && !waiting, onClick = { onPickMtkFile?.invoke("Select MediaTek Download Agent") { if (!waiting && partitions.isEmpty() && !connection.opened) { daPath = it; partitionError = null } } }) { Text(if (daPath.isBlank()) "Choose DA file" else "Change DA") }
                Text(daPath.substringAfterLast('/').substringAfterLast('\\').ifBlank { "No DA selected" }, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { advancedConnection = !advancedConnection }) { Text(if (advancedConnection) "Hide advanced connection files" else "Advanced connection files") }
            if (advancedConnection) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = onPickMtkFile != null && !operationBusy && partitions.isEmpty() && !waiting, onClick = { onPickMtkFile?.invoke("Select optional MediaTek authentication file") { if (!waiting && partitions.isEmpty() && !connection.opened) authPath = it } }) { Text(if (authPath.isBlank()) "Optional auth file" else "Change auth") }
                if (authPath.isNotBlank()) TextButton(enabled = !operationBusy && partitions.isEmpty() && !waiting, onClick = { authPath = ""; partitions = emptyList() }) { Text("Clear") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = onPickMtkFile != null && !operationBusy && partitions.isEmpty() && !waiting, onClick = { onPickMtkFile?.invoke("Select optional device-compatible preloader") { if (!waiting && partitions.isEmpty() && !connection.opened) preloaderPath = it } }) { Text(if (preloaderPath.isBlank()) "Optional preloader / EMI" else "Change preloader") }
                if (preloaderPath.isNotBlank()) TextButton(enabled = !operationBusy && partitions.isEmpty() && !waiting, onClick = { preloaderPath = ""; partitions = emptyList() }) { Text("Clear") }
            }
            if (preloaderPath.isNotBlank()) Text(preloaderPath.substringAfterLast('/').substringAfterLast('\\'), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

            }

            Text(connectionStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (waiting) LinearProgressIndicator(Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(enabled = platformTools?.supportsMtkPartitions == true && daPath.isNotBlank() && !operationBusy && partitions.isEmpty(), onClick = { waiting = !waiting }) { Text(if (waiting) "Stop detection" else "Connect MediaTek") }
                Button(enabled = partitions.isNotEmpty() && !operationBusy, onClick = { connection.opened = !connection.opened }) { Text(if (connection.opened) "Connection overview" else "Open toolkit") }
                if (partitions.isNotEmpty() || draft.requiresDisconnect) OutlinedButton(enabled = !transportBusy, onClick = {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        partitionBusy = true; onBusyChanged(true)
                        try {
                            partitionError = null
                            connectionStatus = invalidateMtkSession(platformTools, "Disconnected. Reconnect the device in BROM/preloader mode.", endDetection = true, onCleanupFailed = { draft.requiresDisconnect = true; connection.opened = false }) {
                                draft.requiresDisconnect = false
                                partitions = emptyList(); connection.opened = false
                            }
                        } finally { partitionBusy = false; onBusyChanged(false) }
                    }
                }) { Text("Disconnect") }
            }
            }
            LaunchedEffect(waiting) {
                if (!waiting || !detectionEnabled || platformTools == null) return@LaunchedEffect
                var sessionAdopted = false
                onBusyChanged(true)
                partitionError = null
                discoveryDiagnostic = null
                probeResult = null
                showDiscoveryDetails = false
                connectionStatus = "Waiting for MediaTek USB. Plug in or restart the powered-off device…"
                try {
                    platformTools.beginMediaTekDetection()
                    while (waiting) {
                        delay(200)
                        val usb = platformTools.listUsbDevices().filter { it.mode == DeviceMode.PRELOADER }
                        if (usb.size > 1) error("Connect only one MediaTek device")
                        val device = usb.singleOrNull()
                        if (device?.state == "permission required") {
                            connectionStatus = "Allow Android USB access. If the device disconnects, detection will keep waiting…"
                            try {
                                if (!platformTools.requestUsbPermission(device.id)) error("USB permission was not granted. Connect again when ready.")
                            } catch (_: UsbPermissionDeviceDetached) {
                                connectionStatus = "Device disconnected during USB permission. Waiting for it to reconnect…"
                                continue
                            }
                            connectionStatus = "USB access granted. Preparing Download Agent…"
                        }
                        // Desktop discovery lives inside the native backend; Android exposes USB Host inventory.
                        partitionBusy = true
                        try {
                            val fetched = platformTools.connectMediaTekWithPreloader(daPath, authPath.ifBlank { null }, preloaderPath.ifBlank { null })
                            check(fetched.isNotEmpty()) { "Download Agent reported no partitions" }
                            partitions = fetched
                            draft.requiresDisconnect = false
                            sessionAdopted = true
                            connectionStatus = "DA session connected · ${partitions.size} partitions fetched · toolkit ready"
                            partitionError = null; discoveryDiagnostic = null; waiting = false
                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                        } catch (failure: Exception) {
                            if (failure.message?.contains("No supported MediaTek BROM or preloader USB port was found") == true || failure.message?.contains("No supported MediaTek BROM or preloader USB device") == true || failure.message?.startsWith("MediaTek USB discovery pending:") == true) {
                                discoveryDiagnostic = failure.message
                            } else throw failure
                        } finally { partitionBusy = false }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (failure: Exception) { partitionError = failure.message ?: "MediaTek connection failed" }
                finally {
                    try {
                        partitionError = finishMtkDetection(platformTools, sessionAdopted, partitionError,
                            onCleanupFailed = { draft.requiresDisconnect = true; connection.opened = false },
                            onCleaned = {
                                draft.requiresDisconnect = false
                                if (!sessionAdopted) { partitions = emptyList(); connection.opened = false }
                            },
                        )
                    } finally {
                        waiting = false; partitionBusy = false; onBusyChanged(false)
                        if (!sessionAdopted && partitionError == null) connectionStatus = "Detection stopped. Connect when ready."
                    }
                }
            }
            if (discoveryDiagnostic != null) {
                TextButton(onClick = { showDiscoveryDetails = !showDiscoveryDetails }) { Text(if (showDiscoveryDetails) "Hide connection details" else "Connection details") }
                if (showDiscoveryDetails) Text(discoveryDiagnostic.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            partitionError?.let { Text("MediaTek session: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (partitions.isNotEmpty() && connection.opened) {
                if (mtkPanel == 0) {
                PartitionFlashSelector(
                    partitions.map { ToolkitPartition(it.name, it.sizeBytes) }, selectedPartition, SlotChoice.EXACT, !operationBusy,
                    onPartition = { selectedPartition = it }, onSlot = {}, showSlots = false, browser = connection.partitionBrowser,
                )
                val selectedGeometry = partitions.firstOrNull { it.name == selectedPartition }
                selectedGeometry?.let { Text("Offset 0x${it.address.toString(16)} · ${formatCapacity(it.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !operationBusy && selectedGeometry != null, onClick = { mtkPanel = 1 }) { Text("Flash image") }
                    OutlinedButton(enabled = !operationBusy && selectedGeometry != null, onClick = { mtkPanel = 3 }) { Text("Backup / erase") }
                }
                }
                if (mtkPanel == 2) {
                MtkScatterWorkspace(platformTools, daPath, authPath, partitions, onPickFirmwareFolder, operationBusy, { scatterBusy = it; onBusyChanged(it) }, onInvalidated = { message -> draft.requiresDisconnect = false; partitions = emptyList(); connection.opened = false; connectionStatus = message }, onCleanupFailed = { draft.requiresDisconnect = true; connection.opened = false }, state = connection.scatter, onEvent = onEvent)
                }
                if (mtkPanel == 1) {
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                Text("Individual image", style = MaterialTheme.typography.titleMedium)
                Text("Choose a fetched partition and image; review exact A/B targets before writing.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                PartitionFlashSelector(
                    partitions.map { ToolkitPartition(it.name, it.sizeBytes) }, selectedPartition, slotChoice, !operationBusy,
                    onPartition = { selectedPartition = it; writeResult = null }, onSlot = { slotChoice = it; writeResult = null }, browser = connection.partitionBrowser,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(enabled = onPickImage != null && !operationBusy, onClick = { val inventoryAtPick = partitions; onPickImage?.invoke { if (connection.partitions === inventoryAtPick && connection.opened) { imagePath = it; writeResult = null } } }) { Text(if (imagePath.isBlank()) "Choose image" else "Change image") }
                    Text(imagePath.substringAfterLast('/').substringAfterLast('\\').ifBlank { "No image selected" }, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    enabled = platformTools?.supportsMtkPartitionWrite == true && selectedPartition.isNotBlank() && imagePath.isNotBlank() && !operationBusy,
                    onClick = { confirmingWrite = true },
                    modifier = if (compact) Modifier.fillMaxWidth() else Modifier,
                ) { Text(if (writeBusy) "Writing partition…" else "Review write") }
                writeProgress?.let { (completed, total) ->
                    LinearProgressIndicator({ (completed.toDouble() / total.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                    Text("${completed} / ${total} bytes written", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                writeResult?.let { Text(it, color = if (it.startsWith("Write failed:")) MaterialTheme.colorScheme.error else Accent, style = MaterialTheme.typography.bodySmall) }
                if (platformTools?.supportsMtkPartitionWrite != true) Text("MediaTek partition writes are not available on this platform connector.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                if (mtkPanel == 3) {
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                Text("Partition backup", style = MaterialTheme.typography.titleMedium)
                PartitionFlashSelector(partitions.map { ToolkitPartition(it.name, it.sizeBytes) }, selectedPartition, SlotChoice.EXACT, !operationBusy, onPartition = { selectedPartition = it; transferResult = null }, onSlot = {}, showSlots = false, browser = connection.partitionBrowser)
                Text("Save the selected partition as an image. Raw erase permanently clears its contents.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(enabled = platformTools?.supportsMtkPartitionRead == true && onSaveMtkImage != null && !operationBusy, onClick = {
                    val partition = selectedPartition
                    val da = daPath
                    val auth = authPath
                    val inventoryAtPick = partitions
                    onSaveMtkImage?.invoke("$partition.img") { output ->
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            if (draft.requiresDisconnect || connection.partitions !== inventoryAtPick || !connection.opened || probing || partitionBusy || writeBusy || transferBusy || scatterBusy) return@launch
                            transferBusy = true
                            onBusyChanged(true)
                            transferResult = null
                            transferProgress = null
                            try {
                                transferResult = runCatching {
                                    platformTools?.readMediaTekPartition(da, auth, partition, output) { done, total ->
                                        scope.launch { transferProgress = done to total }
                                    } ?: error("Partition readback is unavailable")
                                }.fold({ it }, { failure ->
                                    invalidateMtkSession(platformTools, "Read failed: ${failure.message ?: "unknown error"}", onCleanupFailed = { draft.requiresDisconnect = true; connection.opened = false }) {
                                        draft.requiresDisconnect = false
                                        partitions = emptyList(); connection.opened = false
                                    }.also { partitionError = it }
                                })
                            } finally {
                                transferBusy = false
                                onBusyChanged(false)
                            }
                        }
                    }
                }) { Text("Save image") }
                OutlinedButton(enabled = platformTools?.supportsMtkPartitionErase == true && !operationBusy, onClick = {
                    eraseConfirmation = ""; confirmingErase = true
                }) { Text("Erase partition…", color = MaterialTheme.colorScheme.error) }
                if (transferBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                transferProgress?.let { (done, total) -> Text("$done / $total bytes processed", style = MaterialTheme.typography.bodySmall) }
                transferResult?.let { Text(it, color = if (it.contains("failed:")) MaterialTheme.colorScheme.error else Accent, style = MaterialTheme.typography.bodySmall) }
                }
                if (confirmingErase) {
                    AlertDialog(
                        onDismissRequest = { confirmingErase = false },
                        title = { Text("Erase $selectedPartition?") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("This destroys all data in $selectedPartition (${partitions.first { it.name == selectedPartition }.sizeBytes} bytes) on the connected MediaTek device. A raw erase can make it unbootable. Type the partition name to confirm.")
                                OutlinedTextField(value = eraseConfirmation, onValueChange = { eraseConfirmation = it }, label = { Text("Partition name") }, singleLine = true)
                            }
                        },
                        confirmButton = {
                            Button(enabled = eraseConfirmation == selectedPartition, onClick = {
                                if (draft.requiresDisconnect || probing || partitionBusy || writeBusy || transferBusy || scatterBusy) return@Button
                                confirmingErase = false
                                transferBusy = true
                                onBusyChanged(true)
                                transferProgress = null
                                transferResult = null
                                val partition = selectedPartition
                                val da = daPath
                                val auth = authPath
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    try {
                                        transferResult = runCatching {
                                            platformTools?.eraseMediaTekPartition(da, auth, partition) { done, total ->
                                                scope.launch { transferProgress = done to total }
                                            } ?: error("Raw erase is unavailable")
                                        }.fold({ result ->
                                            if (selectedPartition.lowercase() in setOf("pgpt", "sgpt")) {
                                                connectionStatus = invalidateMtkSession(platformTools, "Erase completed. Partition table changed; reconnect to fetch fresh geometry.", onCleanupFailed = { draft.requiresDisconnect = true; connection.opened = false }) {
                                                    draft.requiresDisconnect = false
                                                    partitions = emptyList(); connection.opened = false
                                                }
                                            }
                                            result
                                        }, { failure ->
                                            invalidateMtkSession(platformTools, "Erase failed: ${failure.message ?: "unknown error"}", onCleanupFailed = { draft.requiresDisconnect = true; connection.opened = false }) {
                                                draft.requiresDisconnect = false
                                                partitions = emptyList(); connection.opened = false
                                            }.also { partitionError = it }
                                        })
                                    } finally {
                                        transferBusy = false
                                        onBusyChanged(false)
                                    }
                                }
                            }) { Text("Erase partition") }
                        },
                        dismissButton = { TextButton(onClick = { confirmingErase = false }) { Text("Cancel") } },
                    )
                }
                if (confirmingWrite) {
                    val part = partitions.firstOrNull { it.name == selectedPartition }
                    AlertDialog(
                        onDismissRequest = { confirmingWrite = false },
                        title = { Text("Confirm MediaTek partition write") },
                        text = { Text("Write $imagePath to ${ToolkitSlots.targets(selectedPartition, slotChoice, partitions.map { ToolkitPartition(it.name, it.sizeBytes) }).joinToString()} (${part?.sizeBytes ?: 0} byte partition)? This overwrites data on the connected device.") },
                        confirmButton = {
                            Button(onClick = {
                                if (draft.requiresDisconnect || probing || partitionBusy || writeBusy || transferBusy || scatterBusy) return@Button
                                confirmingWrite = false
                                writeBusy = true
                                onBusyChanged(true)
                                writeProgress = null
                                writeResult = null
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    try {
                                        writeResult = runCatching {
                                            val targets = ToolkitSlots.targets(selectedPartition, slotChoice, partitions.map { ToolkitPartition(it.name, it.sizeBytes) })
                                            flashMtkImageToTargets(
                                                platformTools ?: error("Partition writing is unavailable"),
                                                daPath, authPath, targets, partitions, imagePath,
                                            ) { done, total -> scope.launch { writeProgress = done to total } }
                                        }.fold({ result ->
                                            if (selectedPartition.lowercase() in setOf("pgpt", "sgpt")) {
                                                connectionStatus = invalidateMtkSession(platformTools, "Write completed. Partition table changed; reconnect to fetch fresh geometry.", onCleanupFailed = { draft.requiresDisconnect = true; connection.opened = false }) {
                                                    draft.requiresDisconnect = false
                                                    partitions = emptyList(); connection.opened = false
                                                }
                                            }
                                            result
                                        }, { failure ->
                                            invalidateMtkSession(platformTools, "Write failed: ${failure.message ?: "unknown error"}", onCleanupFailed = { draft.requiresDisconnect = true; connection.opened = false }) {
                                                draft.requiresDisconnect = false
                                                partitions = emptyList(); connection.opened = false
                                            }.also { partitionError = it }
                                        })
                                    } finally {
                                        writeBusy = false
                                        onBusyChanged(false)
                                    }
                                }
                            }) { Text("Write $selectedPartition") }
                        },
                        dismissButton = { TextButton(onClick = { confirmingWrite = false }) { Text("Cancel") } },
                    )
                }
            }

        }
    }
}

@Composable
private fun JobsPage(job: FlashJobSnapshot, activity: List<String>) {
    Text("Current session", style = MaterialTheme.typography.titleMedium)
    Text("Activity is kept while the app is open.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    activity.forEach { event ->
        Surface(color = WorkbenchPalette.Surface, shape = RoundedCornerShape(8.dp)) { Text(event, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
    }
    if (job.deviceId == null && activity.isEmpty()) {
        EmptyState("No operations yet", "Completed operations and transfer errors appear here.")
    } else if (job.deviceId != null) {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Fastboot activity", style = MaterialTheme.typography.titleLarge)
                Text("${job.deviceId} · ${job.total} image(s)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(job.message, color = if (job.failed) MaterialTheme.colorScheme.error else Accent)
                if (job.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SelectionContainer {
                        Text(job.log.joinToString("\n"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage() {
    val engineStatus = remember { runCatching { dev.amtx.domain.LocalEngine.version() } }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("About Amt-X", style = MaterialTheme.typography.titleLarge)
            Text("Local engine", style = MaterialTheme.typography.titleMedium)
            Text(engineStatus.fold({ it }, { "Rust engine unavailable: " + (it.message ?: "native library could not load") }), color = if (engineStatus.isSuccess) Accent else MaterialTheme.colorScheme.error)
            Text("Components", style = MaterialTheme.typography.titleMedium)
            listOf("Compose Multiplatform", "Rust", "Penumbra", "ADB", "Fastboot", "Android USB Host", "WinUSB", "COM").forEach { component ->
                Text(component, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EmptyState(title: String, description: String) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun formatCapacity(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "${bytes / (1024L * 1024 * 1024)} GiB"
    bytes >= 1024L * 1024 -> "${bytes / (1024L * 1024)} MiB"
    bytes >= 1024 -> "${bytes / 1024} KiB"
    else -> "$bytes B"
}

/** Preflight every concrete slot target before the first nontransactional image write. */
internal suspend fun flashMtkImageToTargets(
    connector: PlatformToolsConnector,
    daPath: String,
    authPath: String?,
    targets: List<String>,
    partitions: List<MtkPartition>,
    imagePath: String,
    onProgress: (Long, Long) -> Unit,
): String {
    require(targets.isNotEmpty() && targets.size <= 2 && targets.distinct().size == targets.size) {
        "Select one exact partition or one observed slot pair"
    }
    val selected = targets.map { target ->
        partitions.singleOrNull { it.name == target } ?: error("Target is not in the fetched partition table: $target")
    }
    selected.forEach { connector.validateMediaTekImage(imagePath, it.sizeBytes) }
    return selected.map { connector.flashMediaTekPartition(daPath, authPath, it.name, imagePath, onProgress) }.joinToString("\n")
}


@Composable
private fun WorkbenchTaskSurface(compact: Boolean, title: String, facts: List<Pair<String, String>>, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Top) {
        Surface(Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface) { content() }
        if (!compact) {
            Surface(Modifier.width(236.dp), color = WorkbenchPalette.Raised, shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text("SESSION INSPECTOR", style = MaterialTheme.typography.labelSmall, color = Accent)
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    HorizontalDivider(color = WorkbenchPalette.Border)
                    facts.forEach { (label, value) ->
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}

/** Release UI ownership only after transport cleanup has completed, even after cancellation. */
internal suspend fun invalidateMtkSession(
    connector: PlatformToolsConnector?,
    message: String,
    endDetection: Boolean = false,
    onCleanupFailed: () -> Unit = {},
    onInvalidated: (String) -> Unit,
): String = withContext(NonCancellable) {
    val failures = cleanupMtkResources(connector, closeSession = true, endDetection = endDetection)
    if (failures.isNotEmpty()) {
        onCleanupFailed()
        return@withContext cleanupFailureMessage(message, failures)
    }
    onInvalidated(message)
    message
}

/** Detection ownership is released only after every requested cleanup step succeeds. */
internal suspend fun finishMtkDetection(
    connector: PlatformToolsConnector,
    sessionAdopted: Boolean,
    originalFailure: String?,
    onCleanupFailed: () -> Unit,
    onCleaned: () -> Unit,
): String? = withContext(NonCancellable) {
    val failures = cleanupMtkResources(connector, closeSession = !sessionAdopted, endDetection = true)
    if (failures.isNotEmpty()) {
        onCleanupFailed()
        cleanupFailureMessage(originalFailure.orEmpty(), failures)
    } else {
        onCleaned()
        originalFailure
    }
}

private suspend fun cleanupMtkResources(
    connector: PlatformToolsConnector?, closeSession: Boolean, endDetection: Boolean,
): List<String> {
    if (connector == null) return listOf("Connector unavailable")
    val failures = mutableListOf<String>()
    if (closeSession) try { connector.disconnectMediaTek() }
    catch (failure: Exception) { failures += failure.message ?: "Session close failed" }
    // Detection cleanup must still run when closing the session fails.
    if (endDetection) try { connector.endMediaTekDetection() }
    catch (failure: Exception) { failures += failure.message ?: "Detection cleanup failed" }
    return failures
}

private fun cleanupFailureMessage(message: String, failures: List<String>): String =
    "${message.takeIf { it.isNotBlank() }?.plus(" ").orEmpty()}USB cleanup failed: ${failures.joinToString("; ")}. Session ownership retained; disconnect before continuing."
