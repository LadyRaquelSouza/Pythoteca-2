package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentBinding as B
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage as U
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.util.UUID

internal object AssessmentBindingCheck {
    fun run() {
        fun activity(id: String, format: String = "text") = ReviewBank.Activity(
            id, "Synthetic", listOf("aula01"), listOf("java"), "java",
            listOf("objective"), "family", 1, format, "Prompt", listOf("Hint"),
            "Solution", "Explanation", 5,
            if (format == "quiz") listOf(ReviewBank.Option("a", "A"), ReviewBank.Option("b", "B"))
            else emptyList(), if (format == "quiz") "a" else null)
        val items = listOf(activity("rev-0001"), activity("rev-0002", "quiz"))
        val revision = "a".repeat(40)
        val session = UUID(0, 1)
        val attempt = UUID(0, 2)
        val controller = ReviewController(items, ReviewSession.Purpose.RECOVERY)
        check(controller.draft("Resposta sintética 😀"))
        val saved = ReviewCheckpointCodec.Saved(session.toString(), revision,
            items.map { it.id() }, controller.checkpoint())
        val key = B.bind(saved, revision, items, "rev-0001", 1, attempt)
        check(key.attemptId == attempt && key.sessionId == session &&
            key.activityDigest == saved.checkpoint.activityDigests[0] &&
            key.purpose == U.Purpose.RECOVERY)
        check(key.toString() == "AssessmentBinding.Key(redacted)")
        val identity = key.identity(UUID(0, 3), 1)
        check(key.accepts(identity))
        check(!key.accepts(identity.copy(attemptId = UUID(0, 4))))
        check(!key.accepts(identity.copy(rubricRevision = 2)))
        check(!key.accepts(identity.copy(purpose = U.Purpose.DIAGNOSTIC)))
        check(B.matches(key, saved, revision, items, 1))
        check(controller.move(1))
        val moved = saved.copy(checkpoint = controller.checkpoint())
        check(B.matches(key, moved, revision, items, 1))
        check(!B.matches(key, moved, revision, items, 2))
        check(!B.matches(key, moved.copy(sessionId = UUID(0, 9).toString()), revision, items, 1))
        check(!B.matches(key, moved, "b".repeat(40), items, 1))
        check(!B.matches(key, moved, revision, items.reversed(), 1))
        check(runCatching { B.bind(moved, revision, items, "rev-0002", 1, attempt) }.isFailure)
        check(!B.matches(key, moved.copy(checkpoint = moved.checkpoint.copy(activityDigests = emptyList())),
            revision, items, 1))
        check(controller.move(0) && controller.draft("Outra resposta"))
        check(!B.matches(key, saved.copy(checkpoint = controller.checkpoint()), revision, items, 1))
        check(controller.draft("x".repeat(16385)))
        check(runCatching { B.bind(saved.copy(checkpoint = controller.checkpoint()), revision,
            items, "rev-0001", 1, attempt) }.isFailure)
        check(controller.draft("Resposta sintética 😀"))
        controller.finish()
        check(!B.matches(key, saved.copy(checkpoint = controller.checkpoint()), revision, items, 1))
        println("ASSESSMENT_BINDING_OK")
    }
}
