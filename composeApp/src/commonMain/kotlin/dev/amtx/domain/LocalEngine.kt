package dev.amtx.domain

/** Required in-process Rust engine; failures are surfaced rather than silently changing parsers. */
expect object LocalEngine {
    fun version(): String
    fun parseScatter(input: String): List<ScatterParser.Entry>
}

