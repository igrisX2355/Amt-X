package dev.amtx.platform

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Real bounded JVM children: output pressure and direct-child cleanup, never USB. */
class ProcessHostCommandStressTest {
    @Test
    fun drainsLargeMergedOutputBeyondTheCaptureLimitWithoutBlockingChild() {
        val result = child("large-output")
        assertEquals(0, result.exitCode)
        assertTrue(result.output.startsWith("begin\n"))
        assertTrue(result.output.endsWith("\n[Output truncated at 1 MiB]"))
        assertEquals(ProcessHostCommandRunner.MAX_OUTPUT_BYTES, result.output.substringBeforeLast("\n[Output truncated").toByteArray().size)
        assertFalse(result.output.contains("after-all-8MiB"), "The sentinel is beyond the retained prefix")
    }

    @Test
    fun collectsSlowSmallOutputThroughNormalEof() {
        val result = child("slow-output")
        assertEquals(0, result.exitCode)
        assertEquals((0 until 16).joinToString("") { "$it${System.lineSeparator()}" }, result.output)
    }

    @Test
    fun preservesBothLfAndCrLfFromSlowChildOutput() {
        for (separator in listOf("\n", "\r\n")) {
            val result = child("slow-output", lineSeparator = separator)
            assertEquals(0, result.exitCode)
            assertEquals((0 until 16).joinToString("") { "$it$separator" }, result.output)
        }
    }

    @Test
    fun timedOutDirectChildIsTerminated() {
        val directory = Files.createTempDirectory("amtx-process-lifecycle-")
        val pidFile = directory.resolve("pid.txt")
        try {
            val failure = assertFailsWith<IllegalStateException> { child("record-pid-and-sleep", pidFile.toString(), timeout = 2_000) }
            assertEquals("Process timed out after 2000 ms", failure.message)
            assertTrue(Files.exists(pidFile), "Child must have started before timeout to exercise cleanup")
            val pid = Files.readString(pidFile).trim().toLong()
            val process = ProcessHandle.of(pid)
            assertTrue(process.isEmpty || !process.get().isAlive, "Direct child survived runner timeout")
        } finally {
            Files.deleteIfExists(pidFile)
            Files.deleteIfExists(directory)
        }
    }

    private fun child(vararg args: String, timeout: Long = 15_000, lineSeparator: String? = null): HostCommandResult {
        val executable = File(System.getProperty("java.home"), "bin/" + if (System.getProperty("os.name").startsWith("Windows", true)) "java.exe" else "java").absolutePath
        val classpath = listOf(ProcessStressChild::class.java, kotlin.Unit::class.java)
            .map { File(it.protectionDomain.codeSource.location.toURI()).absolutePath }.distinct().joinToString(File.pathSeparator)
        val vmOptions = lineSeparator?.let { listOf("-Dline.separator=$it") }.orEmpty()
        return ProcessHostCommandRunner().run(executable, vmOptions + listOf("-cp", classpath, ProcessStressChild::class.java.name) + args, timeout)
    }
}

internal object ProcessStressChild {
    @JvmStatic
    fun main(args: Array<String>) {
        when (args[0]) {
            "large-output" -> {
                System.out.write("begin\n".toByteArray())
                val stdout = ByteArray(8192) { 'a'.code.toByte() }
                val stderr = ByteArray(8192) { 'b'.code.toByte() }
                repeat(512) { System.out.write(stdout); System.err.write(stderr) }
                System.out.println("after-all-8MiB")
            }
            "slow-output" -> repeat(16) { println(it); System.out.flush(); Thread.sleep(25) }
            "record-pid-and-sleep" -> {
                Files.writeString(java.nio.file.Path.of(args[1]), ProcessHandle.current().pid().toString())
                Thread.sleep(TimeUnit.SECONDS.toMillis(8))
            }
            else -> error("Unknown process stress fixture mode")
        }
    }
}
