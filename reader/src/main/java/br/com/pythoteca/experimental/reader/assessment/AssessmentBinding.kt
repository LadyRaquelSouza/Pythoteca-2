package br.com.pythoteca.experimental.reader.assessment

import br.com.pythoteca.experimental.reader.ReviewCheckpointCodec
import br.com.pythoteca.experimental.reader.ReviewController
import br.com.pythoteca.experimental.reader.ReviewSession
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID

/** H2c.1: immutable local binding to an already committed review draft.
 * A digest detects mismatch, not authenticity. No persistence or verdict authority.
 */
internal object AssessmentBinding {
    data class Key(
        val attemptId: UUID, val sessionId: UUID, val publicationRevision: String,
        val activityId: String, val activityDigest: String, val rubricRevision: Int,
        val responseDigest: String, val purpose: AssessmentUsage.Purpose
    ) {
        init {
            require(publicationRevision.matches(Regex("[0-9a-f]{40}")))
            require(activityId.matches(Regex("rev-[0-9]{4,12}")))
            require(activityDigest.matches(Regex("[0-9a-f]{64}")))
            require(responseDigest.matches(Regex("[0-9a-f]{64}")))
            require(rubricRevision > 0)
            require(purpose in setOf(AssessmentUsage.Purpose.RECOVERY, AssessmentUsage.Purpose.DIAGNOSTIC))
        }
        override fun toString() = "AssessmentBinding.Key(redacted)"
        fun identity(requestId: UUID, generation: Long) = AssessmentUsage.EvaluationIdentity(
            attemptId, requestId, generation, activityDigest, rubricRevision, purpose)
        fun accepts(identity: AssessmentUsage.EvaluationIdentity): Boolean =
            identity.attemptId == attemptId && identity.activityDigest == activityDigest &&
                identity.rubricRevision == rubricRevision && identity.purpose == purpose
    }

    internal fun responseDigest(value: String): String {
        require(value.isNotBlank() && value.length <= 16384 && '\u0000' !in value)
        val bytes = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(value))
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(bytes)
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    /** Requires verified original publication content and a read-back checkpoint.
     * Legacy checkpoints without individual activity digests must be upgraded by
     * the existing verified controller path first, never guessed here.
     */
    fun bind(saved: ReviewCheckpointCodec.Saved, verifiedRevision: String,
             selected: List<ReviewBank.Activity>, activityId: String,
             rubricRevision: Int, attemptId: UUID): Key {
        require(saved.publicationRevision == verifiedRevision)
        require(saved.activityIds == selected.map { it.id() })
        val c = saved.checkpoint
        require(!c.finished && c.activityDigests.size == selected.size)
        ReviewController.restore(selected, c)
        val index = saved.activityIds.indexOf(activityId)
        require(index >= 0 && selected[index].format() == "text")
        val response = c.responses[index]
        require(response.result == ReviewController.Result.UNANSWERED && response.assessmentEvidence == null &&
            response.hintsShown == 0 && !response.solutionSeen && response.priorErrors.isEmpty())
        val purpose = when (c.purpose) {
            ReviewSession.Purpose.RECOVERY -> AssessmentUsage.Purpose.RECOVERY
            ReviewSession.Purpose.DIAGNOSTIC -> AssessmentUsage.Purpose.DIAGNOSTIC
        }
        return Key(attemptId, UUID.fromString(saved.sessionId), verifiedRevision, activityId,
            c.activityDigests[index], rubricRevision, responseDigest(response.draft), purpose)
    }

    /** Revalidates exact content and draft without binding to UI position.
     * Does not authorize a callback: active request ID and generation must also
     * be checked by the durable state machine in the next increment.
     */
    fun matches(key: Key, saved: ReviewCheckpointCodec.Saved, verifiedRevision: String,
                selected: List<ReviewBank.Activity>, currentRubricRevision: Int): Boolean =
        try {
            key == bind(saved, verifiedRevision, selected, key.activityId,
                currentRubricRevision, key.attemptId)
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: java.nio.charset.CharacterCodingException) {
            false
        }
}
