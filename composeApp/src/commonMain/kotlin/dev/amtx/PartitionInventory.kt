package dev.amtx

import dev.amtx.domain.ToolkitPartition

/** A display row retaining the exact fetched partition records used by operations. */
internal data class PartitionInventoryGroup(
    val label: String,
    val partitions: List<ToolkitPartition>,
) {
    val paired: Boolean get() = partitions.size == 2

    fun contains(name: String): Boolean = partitions.any { it.name == name }

    fun matches(query: String): Boolean = label.contains(query, ignoreCase = true) ||
        partitions.any { it.name.contains(query, ignoreCase = true) }

    fun selectionName(selected: String): String = selected.takeIf(::contains) ?: partitions.first().name
}

/**
 * Collapse only real, unambiguous A/B pairs. A literal base partition keeps all
 * three names distinct; a lone suffix or a slot declaration never creates a row.
 * Rows and their default selections retain fetched order.
 */
internal fun groupPartitionInventory(partitions: List<ToolkitPartition>): List<PartitionInventoryGroup> {
    val byName = partitions.groupBy { it.name }
    val emittedPairs = mutableSetOf<String>()
    return buildList {
        partitions.forEach { partition ->
            val name = partition.name
            val base = if (name.endsWith("_a") || name.endsWith("_b")) name.dropLast(2) else ""
            val slotA = byName["${base}_a"]
            val slotB = byName["${base}_b"]
            val paired = base.isNotEmpty() && base !in byName && slotA?.size == 1 && slotB?.size == 1
            if (paired) {
                if (emittedPairs.add(base)) {
                    val other = if (name.endsWith("_a")) slotB!!.single() else slotA!!.single()
                    add(PartitionInventoryGroup(base, listOf(partition, other)))
                }
            } else {
                add(PartitionInventoryGroup(name, listOf(partition)))
            }
        }
    }
}
