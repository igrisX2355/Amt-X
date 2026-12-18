package dev.amtx.domain

/** Enabled scatter image records, parsed by the bundled local Rust engine. */
object ScatterParser {
    data class Entry(val partition: String, val fileName: String)
    fun parse(input: String): List<Entry> = LocalEngine.parseScatter(input)
}

