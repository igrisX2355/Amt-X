package dev.amtx

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import java.awt.FileDialog
import java.awt.Frame
import javax.swing.JFileChooser
import dev.amtx.domain.FirmwareCatalog
import dev.amtx.domain.FirmwareImage
import dev.amtx.domain.FirmwareManifest
import dev.amtx.domain.ScatterParser
import dev.amtx.platform.DesktopPlatformTools
import dev.amtx.domain.LocalEngine
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun main() = application {
    val platformTools = remember { DesktopPlatformTools() }
    val scope = rememberCoroutineScope()
    var mtkBusy by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    Window(state = rememberWindowState(width = 1280.dp, height = 800.dp), onCloseRequest = { if (!mtkBusy && !closing) { closing = true; scope.launch { try { platformTools.disconnectMediaTek() } finally { exitApplication() } } } }, icon = androidx.compose.ui.res.painterResource("amtx-icon.png"), title = "Amt-X") {
        DisposableEffect(window) {
            window.minimumSize = java.awt.Dimension(760, 600)
            onDispose { }
        }
        App(
            platformTools = platformTools,
            onMtkBusyChanged = { mtkBusy = it },
            onPickImage = { onSelected ->
                val dialog = FileDialog(null as Frame?, "Select firmware image", FileDialog.LOAD)
                try {
                    dialog.isVisible = true
                    val selected = dialog.file?.let { name -> dialog.directory?.let { directory -> java.io.File(directory, name).absolutePath } }
                    if (selected != null) onSelected(selected)
                } finally { dialog.dispose() }
            },
            onPickMtkFile = { title, onSelected ->
                val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
                try {
                    dialog.isVisible = true
                    val selected = dialog.file?.let { name -> dialog.directory?.let { directory -> java.io.File(directory, name).absolutePath } }
                    if (selected != null) onSelected(selected)
                } finally { dialog.dispose() }
            },
            onSaveMtkImage = { suggestedName, onSelected ->
                val dialog = FileDialog(null as Frame?, "Save partition backup (new file)", FileDialog.SAVE)
                try {
                    dialog.file = suggestedName
                    dialog.isVisible = true
                    val selected = dialog.file?.let { name -> dialog.directory?.let { directory -> java.io.File(directory, name).absolutePath } }
                    if (selected != null) onSelected(selected)
                } finally {
                    dialog.dispose()
                }
            },
            onPickFirmwareFolder = { onSelected ->
                val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }
                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                    val folder = chooser.selectedFile
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { desktopCatalog(folder) } }
                        onSelected(result)
                    }
                }
            },
        )
    }
}


private fun desktopCatalog(root: java.io.File): FirmwareCatalog {
    LocalEngine.version()
    require(root.isDirectory) { "Select a firmware folder" }
    val files = root.listFiles()?.filter { it.isFile } ?: error("Could not list firmware folder")
    require(files.size <= 20_000) { "Firmware folder has too many files" }
    val manifestFiles = files.filter { it.name.endsWith(".txt", ignoreCase = true) || it.name.endsWith(".scatter", ignoreCase = true) }
    require(manifestFiles.size <= 64) { "Firmware folder has too many scatter or text manifests" }
    val manifests = manifestFiles.asSequence()
        .filter { it.length() <= 4L * 1024 * 1024 }
        .mapNotNull { file -> runCatching { FirmwareManifest(file.name, ScatterParser.parse(file.readText())) }.getOrNull()?.takeIf { it.entries.isNotEmpty() } }
        .toList()
    val manifestNames = manifestFiles.mapTo(mutableSetOf()) { it.name }
    val images = files.filter { it.name !in manifestNames }.map { FirmwareImage(it.name, it.absolutePath) }
    return FirmwareCatalog(root.name.ifBlank { root.absolutePath }, manifests, images)
}
