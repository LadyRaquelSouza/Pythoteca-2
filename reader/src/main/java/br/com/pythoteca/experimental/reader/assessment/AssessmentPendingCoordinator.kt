package br.com.pythoteca.experimental.reader.assessment

import br.com.pythoteca.experimental.reader.ReviewCheckpointStore
import br.com.pythoteca.experimental.reader.ReviewCheckpointCodec
import br.com.pythoteca.experimental.reader.ReviewController
import br.com.pythoteca.experimental.reader.ReviewSession
import br.com.pythoteca.experimental.reader.ReviewIntegratedBackup
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.util.UUID

/** H2c.2b: experimental worker-confined coordinator. All checkpoint mutations,
 * reads and pending transitions must share the same exclusive serialized owner.
 * No provider invocation, academic verdict or permission to send.
 */
internal class AssessmentPendingCoordinator(
    private val checkpoints: ReviewCheckpointStore,
    private val pending: AssessmentPendingStore
) {
    enum class Status { EMPTY, CURRENT, INTERRUPTED, CANCELLED, COMPLETED, INVALIDATED, CONFLICT, REJECTED, RELOAD_REQUIRED }
    data class Outcome(val status: Status, val record: AssessmentPendingStore.Record? = null)
    private var ready = false
    private var uncertain = false

    private inline fun guarded(action: () -> Outcome): Outcome {
        if (uncertain) return Outcome(Status.RELOAD_REQUIRED)
        return try { action() } catch (_: Exception) {
            uncertain = true
            Outcome(Status.RELOAD_REQUIRED)
        }
    }

    private enum class EvidenceMatch { ABSENT, EXACT, CONFLICT }

    /** Match the durable evidence against the original binding, not against a
     * fresh draft or a model callback. No inference from the verdict itself.
     */
    private fun evidenceMatch(record: AssessmentPendingStore.Record,
                              saved: ReviewCheckpointCodec.Saved?, revision: String,
                              items: List<ReviewBank.Activity>): EvidenceMatch {
        if (saved == null) return EvidenceMatch.ABSENT
        val key = record.key
        if (saved.sessionId != key.sessionId.toString()) return EvidenceMatch.ABSENT
        val index = saved.activityIds.indexOf(key.activityId)
        val related = saved.checkpoint.responses.withIndex().filter { (_, response) ->
            response.assessmentEvidence?.let { e ->
                e.attemptId == key.attemptId || e.requestId == record.requestId
            } == true
        }
        if (related.isEmpty()) {
            return if (index >= 0 && saved.checkpoint.responses[index].assessmentEvidence != null)
                EvidenceMatch.CONFLICT else EvidenceMatch.ABSENT
        }
        if (related.size != 1 || related.single().index != index ||
            saved.publicationRevision != key.publicationRevision || revision != key.publicationRevision ||
            saved.activityIds != items.map { it.id() } ||
            saved.checkpoint.activityDigests.getOrNull(index) != key.activityDigest)
            return EvidenceMatch.CONFLICT
        ReviewController.restore(items, saved.checkpoint)
        val purpose = when (saved.checkpoint.purpose) {
            ReviewSession.Purpose.RECOVERY -> AssessmentUsage.Purpose.RECOVERY
            ReviewSession.Purpose.DIAGNOSTIC -> AssessmentUsage.Purpose.DIAGNOSTIC
        }
        val evidence = requireNotNull(related.single().value.assessmentEvidence)
        return if (purpose == key.purpose && evidence.attemptId == key.attemptId &&
            evidence.requestId == record.requestId && evidence.generation == record.generation &&
            evidence.rubricRevision == key.rubricRevision && evidence.responseDigest == key.responseDigest)
            EvidenceMatch.EXACT else EvidenceMatch.CONFLICT
    }

    private fun classify(record: AssessmentPendingStore.Record, revision: String,
                         items: List<ReviewBank.Activity>, rubricRevision: Int): Outcome {
        if (record.phase == AssessmentPendingStore.Phase.CANCELLED)
            return Outcome(Status.CANCELLED, record)
        val saved = checkpoints.load()
        when (evidenceMatch(record, saved, revision, items)) {
            EvidenceMatch.EXACT -> {
                if (record.phase !in setOf(AssessmentPendingStore.Phase.IN_FLIGHT,
                        AssessmentPendingStore.Phase.INTERRUPTED, AssessmentPendingStore.Phase.COMPLETED))
                    return Outcome(Status.CONFLICT, record)
                return Outcome(Status.COMPLETED, checkNotNull(pending.complete(record)))
            }
            EvidenceMatch.CONFLICT -> return Outcome(Status.CONFLICT, record)
            EvidenceMatch.ABSENT -> if (record.phase == AssessmentPendingStore.Phase.COMPLETED)
                return Outcome(Status.CONFLICT, record)
        }
        if (saved == null || !AssessmentBinding.matches(record.key, saved, revision, items, rubricRevision)) {
            val cancelled = checkNotNull(pending.cancel(record))
            return Outcome(Status.INVALIDATED, cancelled)
        }
        return Outcome(if (record.phase == AssessmentPendingStore.Phase.INTERRUPTED)
            Status.INTERRUPTED else Status.CURRENT, record)
    }

    /** Startup under exclusive ownership; never reissues a request. Verified
     * content/rubric must already be available; do not call on transient absence.
     */
    fun recover(revision: String, items: List<ReviewBank.Activity>, rubricRevision: Int): Outcome =
        guarded {
            if (ready) return@guarded Outcome(Status.REJECTED)
            val record = pending.recover()
            val result = if (record == null) Outcome(Status.EMPTY)
                else classify(record, revision, items, rubricRevision)
            ready = true
            result
        }

    fun create(revision: String, items: List<ReviewBank.Activity>, activityId: String,
               rubricRevision: Int, attemptId: UUID): Outcome = guarded {
        if (!ready || pending.load() != null) return@guarded Outcome(Status.REJECTED)
        val saved = checkpoints.load() ?: return@guarded Outcome(Status.REJECTED)
        val key = try {
            AssessmentBinding.bind(saved, revision, items, activityId, rubricRevision, attemptId)
        } catch (_: IllegalArgumentException) {
            return@guarded Outcome(Status.REJECTED)
        } catch (_: java.nio.charset.CharacterCodingException) {
            return@guarded Outcome(Status.REJECTED)
        }
        Outcome(Status.CURRENT, checkNotNull(pending.create(key)))
    }

    /** Explicit replacement limited to the same active, verified checkpoint.
     * Archived/missing original evidence is not permission to release a slot.
     * All checkpoint mutations must remain serialized with this operation.
     */
    fun replaceTerminal(expected: AssessmentPendingStore.Record, revision: String,
                        items: List<ReviewBank.Activity>, activityId: String,
                        rubricRevision: Int, attemptId: UUID,
                        explicitIntent: Boolean): Outcome = guarded {
        if (!ready || !explicitIntent || pending.load() != expected ||
            expected.phase !in setOf(AssessmentPendingStore.Phase.CANCELLED,
                AssessmentPendingStore.Phase.COMPLETED) ||
            expected.key.attemptId == attemptId) return@guarded Outcome(Status.REJECTED)
        val saved = checkpoints.load() ?: return@guarded Outcome(Status.CONFLICT, expected)
        val old = expected.key
        val index = saved.activityIds.indexOf(old.activityId)
        if (saved.sessionId != old.sessionId.toString() ||
            saved.publicationRevision != old.publicationRevision || revision != old.publicationRevision ||
            saved.activityIds != items.map { it.id() } ||
            index < 0 || saved.checkpoint.activityDigests.getOrNull(index) != old.activityDigest)
            return@guarded Outcome(Status.CONFLICT, expected)
        ReviewController.restore(items, saved.checkpoint)
        val purpose = when (saved.checkpoint.purpose) {
            ReviewSession.Purpose.RECOVERY -> AssessmentUsage.Purpose.RECOVERY
            ReviewSession.Purpose.DIAGNOSTIC -> AssessmentUsage.Purpose.DIAGNOSTIC
        }
        if (purpose != old.purpose) return@guarded Outcome(Status.CONFLICT, expected)
        val required = if (expected.phase == AssessmentPendingStore.Phase.COMPLETED)
            EvidenceMatch.EXACT else EvidenceMatch.ABSENT
        if (evidenceMatch(expected, saved, revision, items) != required)
            return@guarded Outcome(Status.CONFLICT, expected)
        // Prevent reuse of attempt identities still present in this checkpoint.
        // Global uniqueness across archived sessions remains the owner's duty.
        if (saved.checkpoint.responses.any { it.assessmentEvidence?.attemptId == attemptId })
            return@guarded Outcome(Status.REJECTED)
        val key = try {
            AssessmentBinding.bind(saved, revision, items, activityId, rubricRevision, attemptId)
        } catch (_: IllegalArgumentException) {
            return@guarded Outcome(Status.REJECTED)
        } catch (_: java.nio.charset.CharacterCodingException) {
            return@guarded Outcome(Status.REJECTED)
        }
        val next = pending.replaceTerminal(expected, key)
            ?: return@guarded Outcome(Status.REJECTED)
        Outcome(Status.CURRENT, next)
    }

    /** H2d.2b: only a full local or registered archived checkpoint can release a terminal
     * record for another session. A history summary, receipt or absent file is
     * not proof. This verifies local identity, not publication authenticity or
     * provenance of restored records. Never call ordinary recover against a
     * different session first. The shared storage lock excludes cooperating
     * history/backup changes across the proof and pending CAS.
     */
    fun replaceArchivedTerminal(expected: AssessmentPendingStore.Record, revision: String,
                                items: List<ReviewBank.Activity>, activityId: String,
                                rubricRevision: Int, attemptId: UUID,
                                explicitIntent: Boolean): Outcome = guarded {
        synchronized(ReviewIntegratedBackup.storageLock) {
            if (ready || !explicitIntent || pending.load() != expected ||
                expected.phase !in setOf(AssessmentPendingStore.Phase.CANCELLED,
                    AssessmentPendingStore.Phase.COMPLETED) ||
                expected.key.attemptId == attemptId) return@synchronized Outcome(Status.REJECTED)
            val old = expected.key
            val saved = checkpoints.load() ?: return@synchronized Outcome(Status.CONFLICT, expected)
            if (saved.sessionId == old.sessionId.toString())
                return@synchronized Outcome(Status.REJECTED)
            val archived = checkpoints.loadArchivedForAssessment(old.sessionId.toString())
                ?: return@synchronized Outcome(Status.CONFLICT, expected)
            // Codec validates the entire envelope and any frozen response digest.
            val index = archived.activityIds.indexOf(old.activityId)
            val purpose = when (archived.checkpoint.purpose) {
                ReviewSession.Purpose.RECOVERY -> AssessmentUsage.Purpose.RECOVERY
                ReviewSession.Purpose.DIAGNOSTIC -> AssessmentUsage.Purpose.DIAGNOSTIC
            }
            if (!archived.checkpoint.finished || archived.sessionId != old.sessionId.toString() ||
                archived.publicationRevision != old.publicationRevision || purpose != old.purpose ||
                index < 0 || archived.checkpoint.activityDigests.getOrNull(index) != old.activityDigest)
                return@synchronized Outcome(Status.CONFLICT, expected)
            val evidence = archived.checkpoint.responses[index].assessmentEvidence
            val related = archived.checkpoint.responses.count { response ->
                response.assessmentEvidence?.let {
                    it.attemptId == old.attemptId || it.requestId == expected.requestId
                } == true
            }
            val proven = when (expected.phase) {
                AssessmentPendingStore.Phase.COMPLETED -> related == 1 && evidence != null &&
                    evidence.attemptId == old.attemptId && evidence.requestId == expected.requestId &&
                    evidence.generation == expected.generation && evidence.rubricRevision == old.rubricRevision &&
                    evidence.responseDigest == old.responseDigest
                AssessmentPendingStore.Phase.CANCELLED -> related == 0 && evidence == null
                else -> false
            }
            if (!proven) return@synchronized Outcome(Status.CONFLICT, expected)
            if ((archived.checkpoint.responses + saved.checkpoint.responses).any {
                    it.assessmentEvidence?.attemptId == attemptId })
                return@synchronized Outcome(Status.REJECTED)
            val key = try {
                AssessmentBinding.bind(saved, revision, items, activityId, rubricRevision, attemptId)
            } catch (_: IllegalArgumentException) {
                return@synchronized Outcome(Status.REJECTED)
            } catch (_: java.nio.charset.CharacterCodingException) {
                return@synchronized Outcome(Status.REJECTED)
            }
            val next = pending.replaceArchivedTerminal(expected, key)
                ?: return@synchronized Outcome(Status.REJECTED)
            ready = true
            Outcome(Status.CURRENT, next)
        }
    }

    /** Revalidate using a fresh committed checkpoint, not the UI draft. */
    fun inspect(revision: String, items: List<ReviewBank.Activity>, rubricRevision: Int): Outcome =
        guarded {
            if (!ready) return@guarded Outcome(Status.REJECTED)
            val record = pending.load() ?: return@guarded Outcome(Status.EMPTY)
            classify(record, revision, items, rubricRevision)
        }

    /** Records explicit local intent only. A true flag is not provider consent;
     * actual authorization, quota policy and route restoration are future gates.
     */
    fun issue(expected: AssessmentPendingStore.Record, identity: AssessmentUsage.EvaluationIdentity,
              revision: String, items: List<ReviewBank.Activity>, rubricRevision: Int,
              explicitIntent: Boolean): Outcome = guarded {
        if (!ready || !explicitIntent || pending.load() != expected)
            return@guarded Outcome(Status.REJECTED)
        val state = classify(expected, revision, items, rubricRevision)
        if (state.status !in setOf(Status.CURRENT, Status.INTERRUPTED)) return@guarded state
        val next = pending.issue(expected, identity) ?: return@guarded Outcome(Status.REJECTED)
        Outcome(Status.CURRENT, next)
    }

    /** A matching identity is necessary but not sufficient for academic commit.
     * No verdict is accepted, projected or stored here.
     */
    fun inspectCallback(identity: AssessmentUsage.EvaluationIdentity, revision: String,
                        items: List<ReviewBank.Activity>, rubricRevision: Int): Outcome = guarded {
        if (!ready) return@guarded Outcome(Status.REJECTED)
        val record = pending.load() ?: return@guarded Outcome(Status.REJECTED)
        if (!record.accepts(identity)) return@guarded Outcome(Status.REJECTED)
        classify(record, revision, items, rubricRevision)
    }
}
