package br.com.pythoteca.experimental.reader

/** Derived view only. Identical full records count once; conflicts fail closed.
 * No deletion, source registration or trust in external backup authenticity.
 */
internal object ReviewUnifiedHistory {
    const val MAX_SESSIONS = 4000
    const val MAX_SEGMENTS = 8
    data class Result(val entries: List<ReviewHistory.Entry>, val duplicates: Int)
    fun merge(local: List<ReviewHistory.Entry>, segments: List<List<ReviewHistory.Entry>>): Result {
        require(local.size <= 1000 && segments.size <= MAX_SEGMENTS)
        require(segments.all { it.size in 1..1000 })
        val records = HashMap<String,ReviewHistory.Entry>()
        var duplicates = 0
        fun add(entries: List<ReviewHistory.Entry>) {
            val seen = HashSet<String>()
            for (entry in entries) {
                require(java.util.UUID.fromString(entry.sessionId).toString() == entry.sessionId)
                require(seen.add(entry.sessionId)) { "Duplicate in source" }
                require(entry.recordDigest?.matches(Regex("[0-9a-f]{64}")) == true)
                val previous = records.putIfAbsent(entry.sessionId,entry)
                if (previous != null) {
                    require(previous == entry) { "Conflicting historical session" }
                    duplicates++
                }
                require(records.size <= MAX_SESSIONS)
            }
        }
        add(local)
        segments.forEach { add(it) }
        return Result(java.util.List.copyOf(records.values.sortedWith(
            compareByDescending<ReviewHistory.Entry> { it.finishedAt }.thenBy { it.sessionId })),duplicates)
    }
}
