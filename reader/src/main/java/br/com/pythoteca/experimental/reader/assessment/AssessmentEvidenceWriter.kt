package br.com.pythoteca.experimental.reader.assessment

import br.com.pythoteca.experimental.reader.ReviewCheckpointStore
import br.com.pythoteca.experimental.reader.ReviewController
import br.com.pythoteca.experimental.reader.catalog.ReviewBank

/** Experimental only. All calls and other checkpoint/pending mutations must
 * share one serialized owner. The checkpoint is the durable source of evidence;
 * the pending slot is deliberately not consumed here. No academic authority.
 */
internal class AssessmentEvidenceWriter(
    private val checkpoints: ReviewCheckpointStore,
    private val pending: AssessmentPendingStore
) {
    enum class Outcome { SAVED, ALREADY_SAVED, REJECTED, CONFLICT, RELOAD_REQUIRED }
    private var uncertain = false

    fun commit(candidate: AssessmentAcademicCommit.Candidate, revision: String,
               items: List<ReviewBank.Activity>, rubricRevision: Int): Outcome {
        if (uncertain) return Outcome.RELOAD_REQUIRED
        if (candidate.failure != null || candidate.decision == AssessmentAcademicCommit.Decision.TECHNICAL_PENDING)
            return Outcome.REJECTED
        return try {
            val saved = checkpoints.load() ?: return Outcome.REJECTED
            val key = candidate.key
            if (saved.sessionId != key.sessionId.toString() || saved.publicationRevision != revision ||
                revision != key.publicationRevision || rubricRevision != key.rubricRevision ||
                saved.activityIds != items.map { it.id() }) return Outcome.REJECTED
            val index = saved.activityIds.indexOf(key.activityId)
            if (index < 0 || saved.checkpoint.activityDigests.getOrNull(index) != key.activityDigest)
                return Outcome.REJECTED
            ReviewController.restore(items, saved.checkpoint)
            val purpose = when (saved.checkpoint.purpose) {
                br.com.pythoteca.experimental.reader.ReviewSession.Purpose.RECOVERY -> AssessmentUsage.Purpose.RECOVERY
                br.com.pythoteca.experimental.reader.ReviewSession.Purpose.DIAGNOSTIC -> AssessmentUsage.Purpose.DIAGNOSTIC
            }
            if (purpose != key.purpose) return Outcome.REJECTED
            val evidence = AssessmentEvidence(key.attemptId, candidate.identity.requestId,
                candidate.identity.generation, key.rubricRevision, key.responseDigest,
                AssessmentContract.Verdict.valueOf(candidate.decision.name))
            val response = saved.checkpoint.responses[index]
            val existing = response.assessmentEvidence
            // An already durable identical record is a read-only acknowledgement,
            // even after interruption/cancellation of its pending slot.
            if (existing != null) return if (existing == evidence) Outcome.ALREADY_SAVED else Outcome.CONFLICT
            if (saved.checkpoint.responses.any { it.assessmentEvidence?.let { e ->
                    e.attemptId == evidence.attemptId || e.requestId == evidence.requestId
                } == true }) return Outcome.CONFLICT
            val record = pending.load() ?: return Outcome.REJECTED
            if (!AssessmentAcademicCommit.matches(candidate, record, saved, revision, items, rubricRevision))
                return Outcome.REJECTED
            val responses = saved.checkpoint.responses.toMutableList()
            responses[index] = response.copy(assessmentEvidence = evidence)
            val next = saved.copy(checkpoint = saved.checkpoint.copy(responses = responses.toList()))
            ReviewController.restore(items, next.checkpoint)
            if (!checkpoints.save(saved, next)) {
                uncertain = true
                Outcome.RELOAD_REQUIRED
            } else Outcome.SAVED
        } catch (_: Exception) {
            uncertain = true
            Outcome.RELOAD_REQUIRED
        }
    }
}
