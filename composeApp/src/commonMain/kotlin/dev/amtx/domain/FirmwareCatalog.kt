package dev.amtx.domain

data class FirmwareImage(val fileName: String, val path: String)

data class FirmwareManifest(
    val displayName: String,
    val entries: List<ScatterParser.Entry>,
)

data class FirmwareCatalog(
    val folderName: String,
    val manifests: List<FirmwareManifest>,
    val images: List<FirmwareImage>,
)
