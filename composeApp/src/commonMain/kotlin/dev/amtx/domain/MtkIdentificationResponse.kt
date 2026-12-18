package dev.amtx.domain

/** Strict shared decoder for the bounded native identification protocol. */
object MtkIdentificationResponse {
    fun parse(response: String): String {
        require(response.length <= 16 * 1024 && response.startsWith("AMTXMTK\t1\n") && response.endsWith('\n')) {
            "Invalid Penumbra identification response"
        }
        val fields = mutableMapOf<String, String>()
        response.removePrefix("AMTXMTK\t1\n").removeSuffix("\n").split('\n').forEach { line ->
            val parts = line.split('\t')
            require(parts.size == 2 && parts[0].matches(Regex("[a-z_]{1,32}")) && parts[1].matches(Regex("[A-Za-z0-9 _-]{1,64}"))) {
                "Invalid Penumbra identification field"
            }
            require(fields.put(parts[0], parts[1]) == null) { "Duplicate Penumbra identification field" }
        }
        require(fields.keys == setOf("mode", "hw_code", "hw_subcode", "hw_version", "sw_version", "soc")) {
            "Incomplete Penumbra identification response"
        }
        val mode = fields.getValue("mode")
        require(mode in setOf("BROM", "Preloader", "Download Agent")) { "Invalid MediaTek connection mode" }
        listOf("hw_code", "hw_subcode", "hw_version", "sw_version").forEach {
            require(fields.getValue(it).matches(Regex("[0-9A-F]{4}"))) { "Invalid MediaTek hardware identifier" }
        }
        return listOf(
            "Connection mode: $mode", "SoC: ${fields.getValue("soc")}",
            "Hardware code: 0x${fields.getValue("hw_code")}", "Hardware subcode: 0x${fields.getValue("hw_subcode")}",
            "Hardware version: 0x${fields.getValue("hw_version")}", "Software version: 0x${fields.getValue("sw_version")}",
        ).joinToString("\n")
    }
}
