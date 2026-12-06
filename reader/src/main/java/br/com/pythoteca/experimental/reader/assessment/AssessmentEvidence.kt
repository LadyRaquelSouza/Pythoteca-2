package br.com.pythoteca.experimental.reader.assessment

import java.util.UUID

/** Experimental evidence only; never a confirmed academic result or authority.
 * No raw model output, credentials, provider identifiers or timestamps.
 */
internal data class AssessmentEvidence(
    val attemptId: UUID, val requestId: UUID, val generation: Long,
    val rubricRevision: Int, val responseDigest: String,
    val verdict: AssessmentContract.Verdict
) {
    init {
        require(generation in 1..8 && rubricRevision > 0)
        require(responseDigest.matches(Regex("[0-9a-f]{64}")))
    }
    override fun toString() = "AssessmentEvidence(redacted)"
}
