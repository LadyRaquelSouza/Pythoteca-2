package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingCoordinator as C
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore as S
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.File
import java.util.UUID

internal object AssessmentPendingCoordinatorCheck {
    fun run(context: Context) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "pending-owner-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        try {
            val items = listOf(ReviewBank.Activity("rev-0001", "Synthetic", listOf("aula01"),
                listOf("java"), "java", listOf("objective"), "family", 1, "text",
                "Prompt", listOf("Hint"), "Solution", "Explanation", 5, emptyList(), null))
            val revision = "a".repeat(40)
            val academic = ReviewCheckpointStore(isolated)
            val review = ReviewCoordinator.start(academic, revision, items, ReviewSession.Purpose.RECOVERY)
            check(review.apply(ReviewCoordinator.Action.Draft("Resposta")) == ReviewCoordinator.Outcome.SAVED)
            val original = academic.load()
            val store = S(isolated)
            val owner = C(academic, store)
            check(owner.create(revision, items, "rev-0001", 1, UUID(0, 1)).status == C.Status.REJECTED)
            check(owner.recover(revision, items, 1).status == C.Status.EMPTY)
            val first = owner.create(revision, items, "rev-0001", 1, UUID(0, 1)).record!!
            val identity = first.key.identity(UUID(0, 2), 1)
            check(owner.issue(first, identity, revision, items, 1, false).status == C.Status.REJECTED)
            check(store.load() == first && academic.load() == original)
            val flight = owner.issue(first, identity, revision, items, 1, true).record!!
            check(flight.accepts(identity))
            check(owner.inspectCallback(identity, revision, items, 1).status == C.Status.CURRENT)
            check(owner.inspectCallback(identity.copy(requestId = UUID(0, 3)), revision, items, 1).status == C.Status.REJECTED)
            // Simulated restart: old owner is abandoned, no network callback or resend.
            val reopened = C(academic, S(isolated))
            val recovered = reopened.recover(revision, items, 1)
            check(recovered.status == C.Status.INTERRUPTED)
            check(reopened.recover(revision, items, 1).status == C.Status.REJECTED)
            check(reopened.inspectCallback(identity, revision, items, 1).status == C.Status.REJECTED)
            val interrupted = recovered.record!!
            val nextId = interrupted.key.identity(UUID(0, 4), 2)
            val second = reopened.issue(interrupted, nextId, revision, items, 1, true).record!!
            check(second.accepts(nextId))
            check(review.apply(ReviewCoordinator.Action.Draft("Outra resposta")) == ReviewCoordinator.Outcome.SAVED)
            val changed = academic.load()
            check(reopened.inspectCallback(nextId, revision, items, 1).status == C.Status.INVALIDATED)
            check(store.load()?.phase == S.Phase.CANCELLED && academic.load() == changed)
            check(reopened.inspectCallback(nextId, revision, items, 1).status == C.Status.REJECTED)
            check(reopened.create(revision, items, "rev-0001", 1, UUID(0, 5)).status == C.Status.REJECTED)
            val cancelled = requireNotNull(store.load())
            check(reopened.replaceTerminal(cancelled, revision, items, "rev-0001", 1,
                UUID(0, 5), false).status == C.Status.REJECTED)
            check(reopened.replaceTerminal(cancelled, revision, items, "rev-0001", 1,
                cancelled.key.attemptId, true).status == C.Status.REJECTED)
            check(reopened.replaceTerminal(cancelled, "b".repeat(40), items, "rev-0001", 1,
                UUID(0, 5), true).status == C.Status.CONFLICT)
            check(store.load() == cancelled && academic.load() == changed)
            val replacement = requireNotNull(reopened.replaceTerminal(cancelled, revision, items,
                "rev-0001", 1, UUID(0, 5), true).record)
            check(replacement.phase == S.Phase.PENDING && replacement.version == cancelled.version + 1)
            check(replacement.generation == 0L && replacement.requestId == null)
            check(replacement.key.responseDigest != cancelled.key.responseDigest)
            check(reopened.replaceTerminal(cancelled, revision, items, "rev-0001", 1,
                UUID(0, 6), true).status == C.Status.REJECTED)
            check(reopened.replaceTerminal(replacement, revision, items, "rev-0001", 1,
                UUID(0, 6), true).status == C.Status.REJECTED)
            val restarted = C(academic, S(isolated))
            check(restarted.recover(revision, items, 1).record == replacement)
            val newId = replacement.key.identity(UUID(0, 7), 1)
            val newFlight = requireNotNull(restarted.issue(replacement, newId, revision, items, 1, true).record)
            check(newFlight.accepts(newId) && !newFlight.accepts(identity) && !newFlight.accepts(nextId))
            check(restarted.inspectCallback(identity, revision, items, 1).status == C.Status.REJECTED)
            check(restarted.inspectCallback(newId, revision, items, 1).status == C.Status.CURRENT)
            check(restarted.replaceTerminal(newFlight, revision, items, "rev-0001", 1,
                UUID(0, 8), true).status == C.Status.REJECTED)
            check(academic.load() == changed)
            val file = File(dir, "assessment-pending-v1")
            file.writeBytes(byteArrayOf(1))
            check(restarted.inspect(revision, items, 1).status == C.Status.RELOAD_REQUIRED)
            check(restarted.inspect(revision, items, 1).status == C.Status.RELOAD_REQUIRED)
            check(academic.load() == changed)
            AssessmentAcademicCommitCheck.run()
            AssessmentEvidenceWriterCheck.run(context)
            println("ASSESSMENT_PENDING_COORDINATOR_OK")
        } finally {
            check(dir.deleteRecursively())
        }
    }
}
