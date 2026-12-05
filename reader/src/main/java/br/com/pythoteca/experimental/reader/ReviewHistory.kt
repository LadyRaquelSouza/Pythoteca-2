package br.com.pythoteca.experimental.reader

/** Historical observations, not mastery or evidence of current content equivalence. */
internal object ReviewHistory {
    data class Observation(
        val activityId: String, val result: ReviewController.Result,
        val hintsShown: Int, val solutionSeen: Boolean,
        val priorErrorCount: Int = 0,
        val activityDigest: String? = null
    ) {
        val assisted: Boolean get() = hintsShown > 0 || solutionSeen
    }
    data class Entry(
        val sessionId: String, val publicationRevision: String,
        val contentDigest: String, val purpose: ReviewSession.Purpose,
        val createdAt: Long, val finishedAt: Long,
        val observations: List<Observation>,
        val recordDigest: String? = null
    ) {
        val summary: ReviewController.Summary get() = ReviewController.Summary(
            observations.size,
            observations.count { it.result == ReviewController.Result.UNANSWERED },
            observations.count { it.result == ReviewController.Result.CORRECT },
            observations.count { it.result == ReviewController.Result.INCORRECT },
            observations.count { it.result == ReviewController.Result.SELF_REVIEWED },
            observations.count { it.assisted }
        )
    }
    fun entry(saved: ReviewCheckpointCodec.Saved): Entry {
        require(saved.checkpoint.finished)
        require(saved.activityIds.size == saved.checkpoint.responses.size)
        return Entry(saved.sessionId,saved.publicationRevision,saved.checkpoint.contentDigest,
            saved.checkpoint.purpose,saved.createdAt,saved.finishedAt,
            java.util.List.copyOf(saved.activityIds.zip(saved.checkpoint.responses).mapIndexed { index, (id,response) ->
                Observation(id,response.result,response.hintsShown,response.solutionSeen,response.priorErrors.size,
                    saved.checkpoint.activityDigests.getOrNull(index))
            }), java.security.MessageDigest.getInstance("SHA-256")
                .digest(ReviewCheckpointCodec.encode(saved)).joinToString("") { "%02x".format(it.toInt() and 255) })
    }
}
