package br.com.pythoteca.experimental.reader

/** Descriptive counts only. Cross-publication reuse requires exact activity digest equality.
 * Assistance can occur after submission; an assisted observation does not imply
 * that assistance preceded the answer. Unknown dates do not establish recency.
 */
internal object ReviewEvidence {
    data class Key(val activityId: String, val purpose: ReviewSession.Purpose)
    data class Profile(
        val presented: Int = 0,
        val unanswered: Int = 0,
        val independentCorrect: Int = 0,
        val assistedCorrect: Int = 0,
        val independentIncorrect: Int = 0,
        val assistedIncorrect: Int = 0,
        val selfReviewed: Int = 0,
        val assisted: Int = 0,
        val lastPresentedAt: Long = 0,
        val lastAnsweredAt: Long = 0,
        val unknownDateCount: Int = 0,
        val priorErrors: Int = 0
    ) {
        val correct: Int get() = independentCorrect + assistedCorrect
        val incorrect: Int get() = independentIncorrect + assistedIncorrect
        val answered: Int get() = correct + incorrect + selfReviewed
        val confirmedAttempts: Int get() = answered + priorErrors
        val historicalErrors: Int get() = incorrect + priorErrors
    }
    data class Snapshot(val publicationRevision: String, val profiles: Map<Key, Profile>) {
        fun profile(activityId: String, purpose: ReviewSession.Purpose): Profile =
            profiles[Key(activityId,purpose)] ?: Profile()
    }

    fun consolidate(history: List<ReviewHistory.Entry>, revision: String,
                    currentDigests: Map<String,String>? = null): Snapshot {
        require(revision.matches(Regex("[0-9a-f]{40}")))
        require(history.size <= ReviewUnifiedHistory.MAX_SESSIONS)
        require(currentDigests == null || (currentDigests.size <= 20000 && currentDigests.values.all { it.matches(Regex("[0-9a-f]{64}")) }))
        val seen = HashSet<String>()
        val profiles = HashMap<Key, Profile>()
        for (entry in history) {
            require(seen.add(entry.sessionId)) { "Duplicate historical session" }
            require(entry.observations.size in 1..50)
            require(entry.observations.map { it.activityId }.toSet().size == entry.observations.size)
            require(entry.finishedAt >= 0)
            for (observation in entry.observations) {
                if (currentDigests == null) {
                    if (entry.publicationRevision != revision) continue
                } else {
                    val digest = currentDigests[observation.activityId] ?: continue
                    if (observation.activityDigest == null) {
                        if (entry.publicationRevision != revision) continue
                    } else if (observation.activityDigest != digest) continue
                }
                require(observation.priorErrorCount in 0..ReviewController.MAX_PRIOR_ERRORS)
                val key = Key(observation.activityId,entry.purpose)
                val old = profiles[key] ?: Profile()
                val result = observation.result
                val assisted = observation.assisted
                profiles[key] = old.copy(
                    presented = old.presented + 1,
                    unanswered = old.unanswered + if (result == ReviewController.Result.UNANSWERED) 1 else 0,
                    independentCorrect = old.independentCorrect + if (result == ReviewController.Result.CORRECT && !assisted) 1 else 0,
                    assistedCorrect = old.assistedCorrect + if (result == ReviewController.Result.CORRECT && assisted) 1 else 0,
                    independentIncorrect = old.independentIncorrect + if (result == ReviewController.Result.INCORRECT && !assisted) 1 else 0,
                    assistedIncorrect = old.assistedIncorrect + if (result == ReviewController.Result.INCORRECT && assisted) 1 else 0,
                    selfReviewed = old.selfReviewed + if (result == ReviewController.Result.SELF_REVIEWED) 1 else 0,
                    assisted = old.assisted + if (assisted) 1 else 0,
                    lastPresentedAt = maxOf(old.lastPresentedAt,entry.finishedAt),
                    lastAnsweredAt = if (result == ReviewController.Result.UNANSWERED && observation.priorErrorCount == 0) old.lastAnsweredAt
                        else maxOf(old.lastAnsweredAt,entry.finishedAt),
                    priorErrors = old.priorErrors + observation.priorErrorCount,
                    unknownDateCount = old.unknownDateCount + if (entry.finishedAt == 0L) 1 else 0
                )
            }
        }
        return Snapshot(revision,java.util.Map.copyOf(profiles))
    }
}
