package dev.amtx.domain

/** Matches scatter-declared image filenames to a directory listing without guessing partition names. */
object ScatterMatcher {
    data class Entry(val partition: String, val fileName: String)
    enum class Status { MATCHED, MISSING, AMBIGUOUS }
    data class Match(val entry: Entry, val path: String?, val status: Status)

    fun matchCatalog(entries: List<ScatterParser.Entry>, images: List<FirmwareImage>): List<Match> {
        val byName = images.groupBy { it.fileName }
        return entries.map { source ->
            val entry = Entry(source.partition, source.fileName)
            val candidates = byName[entry.fileName].orEmpty()
            Match(entry, candidates.singleOrNull()?.path, when (candidates.size) {
                0 -> Status.MISSING
                1 -> Status.MATCHED
                else -> Status.AMBIGUOUS
            })
        }
    }

    fun match(entries: List<Entry>, directoryFiles: List<String>): List<Match> {
        val byName = directoryFiles.groupBy { it.substringAfterLast('/').substringAfterLast('\\') }
        return entries.map { entry ->
            val candidates = byName[entry.fileName].orEmpty()
            Match(entry, candidates.singleOrNull(), when (candidates.size) {
                0 -> Status.MISSING
                1 -> Status.MATCHED
                else -> Status.AMBIGUOUS
            })
        }
    }
}
