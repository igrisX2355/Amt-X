package dev.amtx.platform

import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Stable JNI symbol owner; keep this class and native method names when shrinking. */
internal class NativeBindings {
    external fun forceFastboot(cancelled: java.util.concurrent.atomic.AtomicBoolean): ByteArray
    external fun connectMtkSession(da: ByteArray, auth: ByteArray?): Long
    external fun connectMtkSessionWithPreloader(da: ByteArray, auth: ByteArray?, preloader: ByteArray?): Long
    external fun connectMtkUsbSession(transport: Any, mode: Int, da: ByteArray, auth: ByteArray?): Long
    external fun connectMtkUsbSessionWithPreloader(transport: Any, mode: Int, da: ByteArray, auth: ByteArray?, preloader: ByteArray?): Long
    external fun listMtkSessionPartitions(handle: Long): ByteArray
    external fun flashMtkSessionPartition(handle: Long, partition: String, imagePath: String, listener: MtkProgressListener): ByteArray
    external fun readMtkSessionPartition(handle: Long, partition: String, outputPath: String, maximumBytes: Long, listener: MtkProgressListener): ByteArray
    external fun eraseMtkSessionPartition(handle: Long, partition: String, listener: MtkProgressListener): ByteArray
    external fun closeMtkSession(handle: Long)
    external fun isMtkSessionOpen(handle: Long): Boolean
    external fun apiVersion(): Int
    external fun parseScatter(input: ByteArray): ByteArray
    external fun probeMtk(): ByteArray
    external fun probeMtkUsb(transport: Any, mode: Int): ByteArray
    external fun listMtkPartitionsUsb(transport: Any, mode: Int, da: ByteArray, auth: ByteArray?): ByteArray
    external fun flashMtkPartitionUsb(transport: Any, mode: Int, da: ByteArray, auth: ByteArray?, partition: String, imagePath: String, listener: MtkProgressListener): ByteArray
    external fun readMtkPartitionUsb(transport: Any, mode: Int, da: ByteArray, auth: ByteArray?, partition: String, outputPath: String, maximumBytes: Long, listener: MtkProgressListener): ByteArray
    external fun eraseMtkPartitionUsb(transport: Any, mode: Int, da: ByteArray, auth: ByteArray?, partition: String, listener: MtkProgressListener): ByteArray
    external fun listMtkPartitions(da: ByteArray, auth: ByteArray?): ByteArray
    external fun flashMtkPartition(da: ByteArray, auth: ByteArray?, partition: String, imagePath: String, listener: MtkProgressListener): ByteArray
    external fun readMtkPartition(da: ByteArray, auth: ByteArray?, partition: String, outputPath: String, listener: MtkProgressListener): ByteArray
    external fun eraseMtkPartition(da: ByteArray, auth: ByteArray?, partition: String, listener: MtkProgressListener): ByteArray
}

internal fun interface MtkProgressListener {
    fun onProgress(completed: Long, total: Long)
}

internal object NativeEngine {
    val bindings: NativeBindings by lazy {
        val explicit = System.getProperty("amtx.native.path")
        if (!explicit.isNullOrBlank()) {
            System.load(java.io.File(explicit).canonicalPath)
        } else if (System.getProperty("java.vm.name").orEmpty().contains("Dalvik", ignoreCase = true)) {
            System.loadLibrary("amtx_native")
        } else {
            val name = System.mapLibraryName("amtx_native")
            val stream = NativeBindings::class.java.getResourceAsStream("/native/$name")
                ?: error("The Rust engine is missing from this desktop package ($name)")
            val library = Files.createTempFile("amtx-engine-", name.substringAfterLast('.', ".bin").let { ".$it" }).toFile()
            library.deleteOnExit()
            stream.use { Files.copy(it, library.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            System.load(library.absolutePath)
        }
        NativeBindings().also { check(it.apiVersion() == 1) { "The bundled Rust engine API is incompatible" } }
    }
}

