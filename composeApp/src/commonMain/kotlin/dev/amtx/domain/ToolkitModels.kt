package dev.amtx.domain

data class ToolkitPartition(val name: String, val sizeBytes: Long? = null, val hasSlot: Boolean = false)
data class ToolkitSnapshot(
    val device: DeviceInfo,
    val information: Map<String, String>,
    val partitions: List<ToolkitPartition>,
    val notes: List<String> = emptyList(),
)

enum class SlotChoice(val label: String) { EXACT("Exact partition"), A("Slot A"), B("Slot B"), BOTH("Both A + B") }

/** Expands only positively observed slot pairs; shared partitions are written once. */
object ToolkitSlots {
    fun targets(name: String, choice: SlotChoice, partitions: List<ToolkitPartition>): List<String> {
        require(name.matches(Regex("[A-Za-z0-9_.-]{1,128}")) && name !in setOf(".", "..")) { "Invalid partition" }
        if (choice == SlotChoice.EXACT) return listOf(name)
        val base = if (name.endsWith("_a") || name.endsWith("_b")) name.dropLast(2) else name
        val observed = partitions.map { it.name }.toSet()
        val slotted = partitions.any { (it.name == base && it.hasSlot) } || ("${base}_a" in observed && "${base}_b" in observed)
        if (!slotted) {
            require(name in observed) { "Partition was not reported by this device" }
            return listOf(name)
        }
        return when (choice) {
            SlotChoice.A -> listOf("${base}_a")
            SlotChoice.B -> listOf("${base}_b")
            SlotChoice.BOTH -> listOf("${base}_a", "${base}_b")
            SlotChoice.EXACT -> listOf(name)
        }
    }
}

object ToolkitProtocol {
    val commonPartitions = listOf("boot", "init_boot", "vendor_boot", "recovery", "dtbo", "vbmeta", "vbmeta_system", "vbmeta_vendor", "super", "system", "vendor", "product", "odm", "userdata", "metadata", "cache", "persist", "misc", "logo", "preloader", "lk")
    val fastbootVariables = listOf("product", "serialno", "version", "version-bootloader", "version-baseband", "secure", "unlocked", "current-slot", "slot-count", "is-userspace", "max-download-size")

    fun validateCommand(command: String) {
        require(command.isNotBlank() && command.length <= 4096 && command.none { it == '\u0000' || it == '\n' || it == '\r' }) { "Enter one bounded device command" }
    }

    /** Accepts the common host-style Fastboot prefix and spaced reboot aliases. */
    fun normalizeFastbootWireCommand(command: String): String {
        validateCommand(command)
        var normalized = command.trim()
        if (normalized.startsWith("fastboot ", ignoreCase = true)) normalized = normalized.substringAfter(' ').trim()
        return when (normalized.lowercase()) {
            "reboot bootloader" -> "reboot-bootloader"
            "reboot fastboot" -> "reboot-fastboot"
            else -> normalized
        }
    }

    fun parseFastbootVariables(output: String): Map<String, String> {
        require(output.length <= 512 * 1024) { "Fastboot variable output exceeds its limit" }
        val result = linkedMapOf<String, String>()
        output.lineSequence().forEach { raw ->
            val line = raw.trim().removePrefix("(bootloader)").removePrefix("(fastboot)").removePrefix("INFO").trim()
            val spaced = line.indexOf(": ")
            val separator = if (spaced > 0) spaced else line.lastIndexOf(':')
            if (separator > 0) {
                val key = line.substring(0, separator).trim()
                val value = line.substring(separator + 1).trim()
                if (key.length <= 180 && key.matches(Regex("[A-Za-z0-9_.:-]+")) && value.length <= 4096) result[key] = value
            }
        }
        require(result.size <= 16384) { "Too many Fastboot variables" }
        return result
    }

    /** Call only after protocol inspection on an opened, permission-gated transport. */
    fun fastbootInspectionSnapshot(device: DeviceInfo, variables: Map<String, String>, successfulQuery: Boolean, notes: List<String> = emptyList()): ToolkitSnapshot {
        check(successfulQuery || variables.isNotEmpty()) { "Fastboot responded but did not expose device information or partition variables" }
        return fastbootSnapshot(device.copy(connected = true, state = "ready"), variables, notes)
    }

    fun fastbootSnapshot(device: DeviceInfo, variables: Map<String, String>, notes: List<String> = emptyList()): ToolkitSnapshot {
        val sizes = variables.mapNotNull { (key, value) ->
            if (!key.startsWith("partition-size:")) return@mapNotNull null
            val name = key.removePrefix("partition-size:")
            if (!name.matches(Regex("[A-Za-z0-9_.-]{1,58}"))) return@mapNotNull null
            val text = value.trim()
            val size = if (text.startsWith("0x", true)) text.drop(2).toLongOrNull(16) else text.toLongOrNull(16)
            if (size == null || size <= 0) return@mapNotNull null
            ToolkitPartition(name, size, variables["has-slot:$name"].equals("yes", true))
        }.distinctBy { it.name }.take(4096)
        return ToolkitSnapshot(device, variables.filterKeys { !it.startsWith("partition-size:") && !it.startsWith("partition-type:") && !it.startsWith("has-slot:") }, sizes, notes)
    }

    /** Call only after authenticated shell inspection succeeds, never from USB discovery. */
    fun adbInspectionSnapshot(device: DeviceInfo, properties: String, names: String): ToolkitSnapshot {
        val state = device.state.takeIf { it in setOf("device", "recovery", "sideload", "rescue") } ?: "device"
        return adbSnapshot(device.copy(connected = true, state = state), properties, names)
    }

    fun adbSnapshot(device: DeviceInfo, properties: String, names: String): ToolkitSnapshot {
        val info = linkedMapOf<String, String>()
        Regex("\\[([^]\\r\\n]+)]\\s*:\\s*\\[([^]\\r\\n]*)]").findAll(properties.take(128 * 1024)).forEach { info[it.groupValues[1]] = it.groupValues[2] }
        val partitions = names.lineSequence().map(String::trim).filter { it.matches(Regex("[A-Za-z0-9_.-]{1,128}")) && it !in setOf(".", "..") }.distinct().take(4096).map { ToolkitPartition(it) }.toList()
        return ToolkitSnapshot(device, info, partitions, listOf("ADB partition listing depends on device permissions; sizes and flashing access are not implied."))
    }
}
