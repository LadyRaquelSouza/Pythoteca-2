package br.com.pythoteca.experimental.reader.assessment

import br.com.pythoteca.experimental.reader.ReviewCheckpointStore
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
    enum class Status { EMPTY, CURRENT, INTERRUPTED, CANCELLED, INVALIDATED, REJECTED, RELOAD_REQUIRED }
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

    private fun matches(record: AssessmentPendingStore.Record, revision: String,
                        items: List<ReviewBank.Activity>, rubricRevision: Int): Boolean {
        val saved = checkpoints.load() ?: return false
        return AssessmentBinding.matches(record.key, saved, revision, items, rubricRevision)
    }

    private fun classify(record: AssessmentPendingStore.Record, revision: String,
                         items: List<ReviewBank.Activity>, rubricRevision: Int): Outcome {
        if (record.phase == AssessmentPendingStore.Phase.CANCELLED)
            return Outcome(Status.CANCELLED, record)
        if (!matches(record, revision, items, rubricRevision)) {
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
