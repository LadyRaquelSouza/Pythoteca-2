package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentAcademicCommit as C
import br.com.pythoteca.experimental.reader.assessment.AssessmentBinding as B
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore as S
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.util.UUID

internal object AssessmentAcademicCommitCheck {
    fun run() {
        val items = listOf(ReviewBank.Activity("rev-0001", "Synthetic", listOf("aula01"),
            listOf("java"), "java", listOf("objective"), "family", 1, "text",
            "Prompt", listOf("Hint"), "Solution", "Explanation", 5, emptyList(), null))
        val revision = "a".repeat(40)
        val review = ReviewController(items, ReviewSession.Purpose.RECOVERY)
        check(review.draft("Resposta"))
        val saved = ReviewCheckpointCodec.Saved(UUID(0, 1).toString(), revision,
            items.map { it.id() }, review.checkpoint())
        val key = B.bind(saved, revision, items, "rev-0001", 1, UUID(0, 2))
        val identity = key.identity(UUID(0, 3), 1)
        val flight = S.Record(key, 1, S.Phase.IN_FLIGHT, 1, identity.requestId)
        fun prepare(result: A.Result, record: S.Record = flight,
                    id: br.com.pythoteca.experimental.reader.assessment.AssessmentUsage.EvaluationIdentity = identity,
                    snapshot: ReviewCheckpointCodec.Saved = saved, rubric: Int = 1) =
            C.prepare(record, id, result, snapshot, revision, items, rubric)
        for ((verdict, decision) in listOf(
            A.Verdict.CORRECT to C.Decision.CORRECT, A.Verdict.PARTIAL to C.Decision.PARTIAL,
            A.Verdict.INCORRECT to C.Decision.INCORRECT, A.Verdict.INCONCLUSIVE to C.Decision.INCONCLUSIVE)) {
            val candidate = prepare(A.Result.Academic(verdict))!!
            check(candidate.decision == decision && candidate.failure == null)
            check(C.matches(candidate, flight, saved, revision, items, 1))
            check(!C.matches(candidate, flight.copy(version = 2), saved, revision, items, 1))
            check(!C.matches(candidate, flight.copy(phase = S.Phase.INTERRUPTED), saved, revision, items, 1))
            check(!C.matches(candidate, flight.copy(phase = S.Phase.CANCELLED), saved, revision, items, 1))
            check(candidate.toString() == "AssessmentAcademicCommit.Candidate(redacted)")
        }
        for (failure in A.Failure.entries) {
            val candidate = prepare(A.Result.Technical(failure))!!
            check(candidate.decision == C.Decision.TECHNICAL_PENDING && candidate.failure == failure)
        }
        val correct = A.Result.Academic(A.Verdict.CORRECT)
        check(prepare(correct, S.Record(key)) == null)
        check(prepare(correct, id = identity.copy(requestId = UUID(0, 4))) == null)
        check(prepare(correct, id = identity.copy(generation = 2)) == null)
        check(prepare(correct, rubric = 2) == null)
        check(review.draft("Changed"))
        check(prepare(correct, snapshot = saved.copy(checkpoint = review.checkpoint())) == null)
        val restored = ReviewController.restore(items, saved.checkpoint)
        check(restored.response().result == ReviewController.Result.UNANSWERED)
        check(!restored.canConsult() && restored.revealSolution() == null && restored.feedback() == null)
        check(ReviewCheckpointCodec.decode(ReviewCheckpointCodec.encode(saved)) == saved)
        AssessmentEvidenceCheck.run()
        println("ASSESSMENT_ACADEMIC_COMMIT_OK")
    }
}
