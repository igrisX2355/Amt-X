package dev.amtx.platform

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeoutException
import kotlin.system.exitProcess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Exercises actual JVM children on both Windows and the development host. */
class ProcessHostCommandRunnerTest {
    @Test
    fun reportsExitedChildWhoseDescendantKeepsOutputOpen() {
        val failure = assertFailsWith<IllegalStateException> {
            runChild("fork-output-holder", timeoutMillis = 10_000)
        }
        assertIs<TimeoutException>(failure.cause)
        assertTrue(failure.message.orEmpty().contains("exit code 0"), failure.message)
        assertTrue(failure.message.orEmpty().contains("2000 ms"), failure.message)
        assertTrue(failure.message.orEmpty().contains("output", ignoreCase = true), failure.message)
    }

    @Test
    fun ordinaryChildTimeoutKeepsItsMeaningfulDiagnostic() {
        val failure = assertFailsWith<IllegalStateException> {
            runChild("sleep", timeoutMillis = 150)
        }
        assertEquals("Process timed out after 150 ms", failure.message)
    }

    @Test
    fun capturesRealChildOutputAndNonzeroExitWithoutShellInterpretation() {
        val literal = "two words & $ literal"
        val result = runChild("output", literal, timeoutMillis = 10_000)
        assertEquals(7, result.exitCode)
        assertTrue(result.output.contains("stdout:$literal"), result.output)
        assertTrue(result.output.contains("stderr:fixture"), result.output)
    }

    private fun runChild(vararg args: String, timeoutMillis: Long): HostCommandResult =
        ProcessHostCommandRunner().run(ProcessRunnerChild.javaExecutable(), ProcessRunnerChild.arguments(*args), timeoutMillis)
}

/** Short-lived subprocess fixture. A loopback handshake proves the holder is alive before parent exit. */
internal object ProcessRunnerChild {
    fun javaExecutable(): String = File(
        System.getProperty("java.home"),
        "bin/" + if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "java.exe" else "java",
    ).absolutePath

    fun arguments(vararg args: String): List<String> {
        // Gradle's worker java.class.path can omit the isolated test-classloader entries.
        val classpath = listOf(ProcessRunnerChild::class.java, kotlin.Unit::class.java)
            .map { File(it.protectionDomain.codeSource.location.toURI()).absolutePath }
            .distinct().joinToString(File.pathSeparator)
        return listOf("-cp", classpath, ProcessRunnerChild::class.java.name) + args
    }

    @JvmStatic
    fun main(args: Array<String>) {
        when (args.firstOrNull()) {
            "fork-output-holder" -> ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                server.soTimeout = 8_000
                val holder = ProcessBuilder(listOf(javaExecutable()) + arguments("hold-output", server.localPort.toString()))
                    .inheritIO().start()
                try {
                    server.accept().use { check(it.getInputStream().read() == 42) { "Holder handshake failed" } }
                    println("direct parent exited normally")
                    // Intentionally leave the bounded holder alive with its inherited output pipe.
                } catch (failure: Throwable) {
                    holder.destroyForcibly()
                    holder.waitFor()
                    throw failure
                }
            }
            "hold-output" -> {
                Socket(InetAddress.getLoopbackAddress(), args[1].toInt()).use { socket ->
                    socket.getOutputStream().write(42)
                    socket.getOutputStream().flush()
                }
                Thread.sleep(3_500)
            }
            "sleep" -> Thread.sleep(5_000)
            "output" -> {
                println("stdout:${args[1]}")
                System.err.println("stderr:fixture")
                exitProcess(7)
            }
            else -> error("Unknown process-runner fixture mode")
        }
    }
}
