package dev.amtx.platform

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Sparse filesystem holes exercise Long lengths without allocating multi-GiB payload buffers. */
class FastbootLargeFileTest {
    @Test
    fun desktopPreflightAndArgumentVectorPreserveFilesAcrossTwoAndFourGiBBoundaries() = runBlocking {
        val directory = Files.createTempDirectory("amtx-fastboot-large-")
        try {
            for (length in listOf(0x7FFF_FFFFL, 0x8000_0000L, 0x8000_0001L, 0xFFFF_FFFFL, 0x1_0000_0000L, 5L * 1024 * 1024 * 1024)) {
                val image = directory.resolve("boot Ω $length.img")
                try {
                    FileChannel.open(image, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.SPARSE).use { channel ->
                        channel.write(ByteBuffer.wrap(byteArrayOf(0x42)))
                        channel.position(length - 1)
                        channel.write(ByteBuffer.wrap(byteArrayOf(0x24)))
                    }
                    assertEquals(length, Files.size(image))
                    val calls = mutableListOf<List<String>>()
                    val connector = DesktopPlatformTools(commandRunner = HostCommandRunner { _, args, timeout ->
                        assertTrue(timeout >= 600_000)
                        calls += args
                        HostCommandResult(0, "written")
                    }, executableLocator = { "bundled-$it" })
                    connector.validateFastbootImage(image.toString())
                    assertEquals("written", connector.flashFastbootPartition("device-Ω", "boot_a", image.toString()))
                    assertEquals(listOf(listOf("-s", "device-Ω", "flash", "boot_a", image.toString())), calls)
                } finally { Files.deleteIfExists(image) }
            }
        } finally { Files.deleteIfExists(directory) }
    }
}
