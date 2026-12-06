package br.com.pythoteca.experimental.reader.assessment

import br.com.pythoteca.experimental.reader.ReviewCheckpointCodec
import br.com.pythoteca.experimental.reader.catalog.ReviewBank

/** H2c.3a: candidate academic commit envelope, not a persisted judgment.
 * A matching pending request is necessary but cannot establish model approval,
 * semantic correctness or authority to unlock reference material.
 */
internal object AssessmentAcademicCommit {
    enum class Decision { CORRECT, PARTIAL, INCORRECT, INCONCLUSIVE, TECHNICAL_PENDING }

    data class Candidate internal constructor(
        val key: AssessmentBinding.Key,
        val identity: AssessmentUsage.EvaluationIdentity,
        val pendingVersion: Long,
        val decision: Decision,
        val failure: AssessmentContract.Failure?
    ) {
        init {
            require(key.accepts(identity) && identity.generation in 1..8 &&
                pendingVersion >= identity.generation)
            require((decision == Decision.TECHNICAL_PENDING) == (failure != null))
        }
        override fun toString() = "AssessmentAcademicCommit.Candidate(redacted)"
    }

    /** Pure preparation. Caller must supply the committed checkpoint, active
     * record and a result already accepted by the exchange. No raw model text.
     * No result is written here and even CORRECT cannot unlock a solution.
     */
    fun prepare(record: AssessmentPendingStore.Record,
                identity: AssessmentUsage.EvaluationIdentity,
                outcome: AssessmentContract.Result,
                saved: ReviewCheckpointCodec.Saved, revision: String,
                items: List<ReviewBank.Activity>, rubricRevision: Int): Candidate? {
        if (!record.accepts(identity) ||
            !AssessmentBinding.matches(record.key, saved, revision, items, rubricRevision)) return null
        val decision = when (outcome) {
            is AssessmentContract.Result.Academic -> when (outcome.verdict) {
                AssessmentContract.Verdict.CORRECT -> Decision.CORRECT
                AssessmentContract.Verdict.PARTIAL -> Decision.PARTIAL
                AssessmentContract.Verdict.INCORRECT -> Decision.INCORRECT
                AssessmentContract.Verdict.INCONCLUSIVE -> Decision.INCONCLUSIVE
            }
            is AssessmentContract.Result.Technical -> Decision.TECHNICAL_PENDING
        }
        return Candidate(record.key, identity, record.version, decision,
            (outcome as? AssessmentContract.Result.Technical)?.failure)
    }

    /** Recheck immediately before a future durable commit under the shared owner.
     * This is only a consistency predicate, never a permission or proof of origin.
     */
    fun matches(candidate: Candidate, record: AssessmentPendingStore.Record,
                saved: ReviewCheckpointCodec.Saved, revision: String,
                items: List<ReviewBank.Activity>, rubricRevision: Int): Boolean =
        candidate.key == record.key && candidate.pendingVersion == record.version &&
            record.accepts(candidate.identity) &&
            AssessmentBinding.matches(candidate.key, saved, revision, items, rubricRevision)
}
