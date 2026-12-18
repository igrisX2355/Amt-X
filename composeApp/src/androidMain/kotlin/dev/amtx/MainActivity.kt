package dev.amtx

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.amtx.domain.FirmwareCatalog
import dev.amtx.domain.FirmwareImage
import dev.amtx.domain.FirmwareManifest
import dev.amtx.domain.ScatterParser
import dev.amtx.domain.LocalEngine
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.amtx.platform.AndroidUsbPlatformTools
import java.io.ByteArrayOutputStream

private val usbCleanupScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // USB attach may grant permission to the existing activity. Keep its
        // selected DA and detection coroutine instead of creating a second UI.
        setIntent(intent)
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val platformTools = remember { AndroidUsbPlatformTools(this) }
            AndroidApp(platformTools, this)
        }
    }
}


@Composable
private fun AndroidApp(platformTools: AndroidUsbPlatformTools, activity: ComponentActivity) {
    val mtkBusy = remember { mutableStateOf(false) }
    val previousOrientation = remember { activity.requestedOrientation }
    BackHandler(enabled = mtkBusy.value) { /* The native transfer has no safe cancellation boundary. */ }
    DisposableEffect(activity, platformTools) {
        onDispose {
            usbCleanupScope.launch { runCatching { platformTools.disconnectMediaTek() } }
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity.requestedOrientation = previousOrientation
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selectedImageCallback = remember { mutableStateOf<((String) -> Unit)?>(null) }
    val selectedBackupCallback = remember { mutableStateOf<((String) -> Unit)?>(null) }
    val selectedFolderCallback = remember { mutableStateOf<((Result<FirmwareCatalog>) -> Unit)?>(null) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedImageCallback.value?.invoke(uri.toString())
        }
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val callback = selectedBackupCallback.value
        selectedBackupCallback.value = null
        if (uri != null) {
            if (callback == null) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            } else {
                platformTools.registerReadbackDestination(uri.toString())
                callback(uri.toString())
            }
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val callback = selectedFolderCallback.value
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { androidCatalog(context, uri) } }
                callback?.invoke(result)
            }
        }
    }
    App(
        platformTools = platformTools,
        onMtkBusyChanged = { busy ->
            mtkBusy.value = busy
            activity.requestedOrientation = if (busy) ActivityInfo.SCREEN_ORIENTATION_LOCKED else previousOrientation
            if (busy) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        },
        onPickMtkFile = { _, onSelected ->
            selectedImageCallback.value = onSelected
            imagePicker.launch(arrayOf("*/*"))
        },
        onSaveMtkImage = { suggestedName, onSelected ->
            selectedBackupCallback.value = onSelected
            backupPicker.launch(suggestedName)
        },
        onPickImage = { onSelected ->
            selectedImageCallback.value = onSelected
            imagePicker.launch(arrayOf("*/*"))
        },
        onPickFirmwareFolder = { onSelected ->
            selectedFolderCallback.value = onSelected
            folderPicker.launch(null)
        },
    )
}

private fun androidCatalog(context: Context, treeUri: Uri): FirmwareCatalog {
    LocalEngine.version()
    val resolver = context.contentResolver
    val rootId = DocumentsContract.getTreeDocumentId(treeUri)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootId)
    val columns = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )
    val images = mutableListOf<FirmwareImage>()
    val manifests = mutableListOf<FirmwareManifest>()
    var fileCount = 0
    var manifestCount = 0
    val cursor = resolver.query(childrenUri, columns, null, null, null) ?: error("Storage provider could not list this folder")
    cursor.use {
        val idColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
        while (it.moveToNext()) {
            fileCount += 1
            require(fileCount <= 20_000) { "Firmware folder has too many files" }
            val id = it.getString(idColumn)
            val name = it.getString(nameColumn).orEmpty()
            val mime = it.getString(mimeColumn)
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR || name.isBlank()) continue
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
            val isManifest = name.endsWith(".txt", ignoreCase = true) || name.endsWith(".scatter", ignoreCase = true)
            if (isManifest) {
                manifestCount += 1
                require(manifestCount <= 64) { "Firmware folder has too many scatter or text manifests" }
                val parsed = runCatching {
                    val content = resolver.openInputStream(documentUri)?.use(::readBoundedText) ?: error("Could not read scatter file")
                    ScatterParser.parse(content)
                }.getOrDefault(emptyList())
                if (parsed.isNotEmpty()) manifests += FirmwareManifest(name, parsed)
            } else {
                images += FirmwareImage(name, documentUri.toString())
            }
        }
    }
    val folderName = rootId.substringAfter(':').substringAfterLast('/').ifBlank { "Selected firmware folder" }
    return FirmwareCatalog(folderName, manifests, images)
}

private fun readBoundedText(input: java.io.InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        require(output.size() + count <= 4 * 1024 * 1024) { "Scatter file is too large" }
        output.write(buffer, 0, count)
    }
    return output.toString(Charsets.UTF_8.name())
}
