package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentBinding as B
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentEvidence
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.nio.ByteBuffer
import java.util.UUID

internal object AssessmentEvidenceCheck {
    fun run() {
        val item = ReviewBank.Activity("rev-0001", "Synthetic", listOf("aula01"),
            listOf("java"), "java", listOf("objective"), "family", 1, "text",
            "Prompt", listOf("Hint"), "Solution", "Explanation", 5, emptyList(), null)
        val items = listOf(item)
        val controller = ReviewController(items, ReviewSession.Purpose.RECOVERY)
        check(controller.draft("Resposta"))
        val saved = ReviewCheckpointCodec.Saved(UUID(0, 1).toString(), "a".repeat(40),
            listOf(item.id()), controller.checkpoint())
        val legacy = ReviewCheckpointCodec.encode(saved)
        check(ByteBuffer.wrap(legacy, 8, 4).int == 4)
        check(ReviewCheckpointCodec.encode(ReviewCheckpointCodec.decode(legacy)).contentEquals(legacy))
        val withoutDigests = saved.copy(checkpoint = saved.checkpoint.copy(activityDigests = emptyList()))
        val v2 = ReviewCheckpointCodec.encode(withoutDigests)
        check(ByteBuffer.wrap(v2, 8, 4).int == 2)
        check(ReviewCheckpointCodec.encode(ReviewCheckpointCodec.decode(v2)).contentEquals(v2))
        for (verdict in A.Verdict.entries) {
            val evidence = AssessmentEvidence(UUID(0, 2), UUID(0, 3), 1, 1,
                B.responseDigest("Resposta"), verdict)
            val response = saved.checkpoint.responses.single().copy(assessmentEvidence = evidence)
            val next = saved.copy(checkpoint = saved.checkpoint.copy(responses = listOf(response)))
            val encoded = ReviewCheckpointCodec.encode(next)
            check(ByteBuffer.wrap(encoded, 8, 4).int == 5)
            val decoded = ReviewCheckpointCodec.decode(encoded)
            check(decoded == next && ReviewCheckpointCodec.encode(decoded).contentEquals(encoded))
            val restored = ReviewController.restore(items, decoded.checkpoint)
            check(restored.response().result == ReviewController.Result.UNANSWERED)
            check(!restored.canConsult() && restored.revealSolution() == null && restored.feedback() == null)
            check(!restored.draft("Changed") && !restored.submit() && !restored.retry())
            check(restored.checkpoint() == next.checkpoint)
            check(runCatching { B.bind(decoded, decoded.publicationRevision, items,
                item.id(), 1, UUID(0, 4)) }.isFailure)
            for (bad in listOf(response.copy(draft = "Changed"),
                response.copy(solutionSeen = true), response.copy(result = ReviewController.Result.CORRECT))) {
                check(runCatching { ReviewCheckpointCodec.encode(next.copy(
                    checkpoint = next.checkpoint.copy(responses = listOf(bad)))) }.isFailure)
            }
            check(runCatching { ReviewCheckpointCodec.decode(encoded.copyOf(encoded.size - 1)) }.isFailure)
        }
        println("ASSESSMENT_EVIDENCE_OK")
    }
}
