package dev.amtx.domain

import dev.amtx.platform.NativeEngine

actual object LocalEngine {
    actual fun version(): String {
        NativeEngine.bindings
        return "Rust 0.1.0 · JNI API 1"
    }

    actual fun parseScatter(input: String): List<ScatterParser.Entry> {
        require(input.length <= 4 * 1024 * 1024) { "Scatter file is too large" }
        val encoded = input.encodeToByteArray(throwOnInvalidSequence = true)
        require(encoded.size <= 4 * 1024 * 1024) { "Scatter file is too large" }
        val output = NativeEngine.bindings.parseScatter(encoded)
        check(output.size <= 2 * 1024 * 1024) { "Native scatter result exceeds its limit" }
        val text = output.decodeToString(throwOnInvalidSequence = true)
        check(text.startsWith("AMTXSCATTER\t1\n") && text.endsWith('\n')) { "Invalid native scatter response" }
        val names = Regex("[A-Za-z0-9._-]+")
        val entries = text.removePrefix("AMTXSCATTER\t1\n").lineSequence().filter { it.isNotEmpty() }.map { row ->
            val fields = row.split('\t')
            check(fields.size == 2 && fields[0].length in 1..128 && fields[1].length in 1..255
                && fields.all { names.matches(it) && it != "." && it != ".." }
                && !fields[1].equals("NONE", ignoreCase = true)) { "Invalid native scatter entry" }
            ScatterParser.Entry(fields[0], fields[1])
        }.toList()
        check(entries.size <= 4096) { "Native scatter result has too many entries" }
        return entries
    }
}

