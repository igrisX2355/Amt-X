package dev.amtx.domain

object MtkOperationResponse {
    fun parse(response: String, tag: String, partition: String): Long {
        require(tag in setOf("AMTXWRITE", "AMTXREAD", "AMTXERASE")) { "Unknown Penumbra operation" }
        require(response.length <= 512) { "Penumbra operation response exceeds its size limit" }
        val fields = response.split('\n')
        require(fields.size == 4 && fields[0] == "$tag\t1" && fields[1] == "partition\t$partition" && fields[3].isEmpty()) { "Invalid Penumbra operation response" }
        require(fields[2].matches(Regex("bytes\\t[1-9][0-9]{0,18}"))) { "Invalid Penumbra byte count" }
        return requireNotNull(fields[2].substringAfter('\t').toLongOrNull()?.takeIf { it > 0 }) {
            "Penumbra byte count exceeds the supported range"
        }
    }
}
