package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.assessment.AssessmentAcademicCommit as C
import br.com.pythoteca.experimental.reader.assessment.AssessmentBinding as B
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentEvidenceWriter as W
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore as S
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingCoordinator
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

internal object AssessmentEvidenceWriterCheck {
    fun run(context: Context) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "evidence-writer-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        try {
            val items = listOf(ReviewBank.Activity("rev-0001", "Synthetic", listOf("aula01"),
                listOf("java"), "java", listOf("objective"), "family", 1, "text",
                "Prompt", listOf("Hint"), "Solution", "Explanation", 5, emptyList(), null))
            val revision = "a".repeat(40)
            val store = ReviewCheckpointStore(isolated)
            val review = ReviewCoordinator.start(store, revision, items, ReviewSession.Purpose.RECOVERY)
            check(review.apply(ReviewCoordinator.Action.Draft("Resposta")) == ReviewCoordinator.Outcome.SAVED) { "ASSESSMENT_EVIDENCE_WRITER: check 1" }
            val before = store.load()!!
            val pending = S(isolated)
            val key = B.bind(before, revision, items, "rev-0001", 1, UUID(0, 1))
            val p = pending.create(key)!!
            val id = key.identity(UUID(0, 2), 1)
            val flight = pending.issue(p, id)!!
            val candidate = C.prepare(flight, id, A.Result.Academic(A.Verdict.CORRECT),
                before, revision, items, 1)!!
            val technical = C.prepare(flight, id, A.Result.Technical(A.Failure.TIMEOUT),
                before, revision, items, 1)!!
            val writer = W(store, pending)
            check(writer.commit(technical, revision, items, 1) == W.Outcome.REJECTED) { "ASSESSMENT_EVIDENCE_WRITER: check 2" }
            check(writer.commit(candidate, revision, items, 2) == W.Outcome.REJECTED) { "ASSESSMENT_EVIDENCE_WRITER: check 3" }
            check(store.load() == before) { "ASSESSMENT_EVIDENCE_WRITER: check 4" }
            check(writer.commit(candidate, revision, items, 1) == W.Outcome.SAVED) { "ASSESSMENT_EVIDENCE_WRITER: check 5" }
            val saved = store.load()!!
            check(saved.checkpoint.responses.single().assessmentEvidence?.verdict == A.Verdict.CORRECT) { "ASSESSMENT_EVIDENCE_WRITER: check 6" }
            check(pending.load() == flight) { "ASSESSMENT_EVIDENCE_WRITER: check 7" }
            check(writer.commit(candidate, revision, items, 1) == W.Outcome.ALREADY_SAVED) { "ASSESSMENT_EVIDENCE_WRITER: check 8" }
            val conflict = candidate.copy(decision = C.Decision.INCORRECT)
            check(writer.commit(conflict, revision, items, 1) == W.Outcome.CONFLICT) { "ASSESSMENT_EVIDENCE_WRITER: check 9" }
            // Simulated interruption between checkpoint write and pending cleanup.
            check(S(isolated).recover()?.phase == S.Phase.INTERRUPTED) { "ASSESSMENT_EVIDENCE_WRITER: check 10" }
            val reopened = W(ReviewCheckpointStore(isolated), S(isolated))
            check(reopened.commit(candidate, revision, items, 1) == W.Outcome.ALREADY_SAVED) { "ASSESSMENT_EVIDENCE_WRITER: check 11" }
            check(store.load() == saved) { "ASSESSMENT_EVIDENCE_WRITER: check 12" }
            // Recover the exact committed evidence before considering any new issuance.
            val owner = AssessmentPendingCoordinator(ReviewCheckpointStore(isolated), S(isolated))
            val completion = owner.recover(revision, items, 1)
            check(completion.status == AssessmentPendingCoordinator.Status.COMPLETED)
            val completed = requireNotNull(completion.record)
            check(completed.phase == S.Phase.COMPLETED && !completed.accepts(id))
            check(pending.cancel(completed) == null)
            check(pending.issue(completed, key.identity(UUID(0, 8), 2)) == null)
            check(S.Codec.decode(S.Codec.encode(completed)) == completed)
            check(owner.inspect(revision, items, 1).record == completed)
            check(owner.inspectCallback(id, revision, items, 1).status ==
                AssessmentPendingCoordinator.Status.REJECTED)
            check(AssessmentPendingCoordinator(ReviewCheckpointStore(isolated), S(isolated))
                .recover(revision, items, 1).record == completed)
            check(store.load() == saved)
            val restored = ReviewController.restore(items, saved.checkpoint)
            check(!restored.canConsult() && restored.revealSolution() == null) { "ASSESSMENT_EVIDENCE_WRITER: check 13" }
            val backup = ByteArrayOutputStream()
            val receipt = ReviewHistoryBackup.write(backup, 0, saved) { error("no archive") }
            var imported: ReviewCheckpointCodec.Saved? = null
            var activeRecords = 0
            check(ReviewHistoryBackup.parse(ByteArrayInputStream(backup.toByteArray())) { record, active ->
                check(active) { "ASSESSMENT_EVIDENCE_WRITER: expected active backup record" }
                activeRecords++
                imported = record
            } == receipt) { "ASSESSMENT_EVIDENCE_WRITER: active backup receipt mismatch" }
            check(activeRecords == 1 && imported == saved) { "ASSESSMENT_EVIDENCE_WRITER: active record mismatch" }
            // Negative control: the same envelope distinguishes archived from active.
            val finished = saved.copy(checkpoint = saved.checkpoint.copy(finished = true))
            val archive = ByteArrayOutputStream()
            val archiveReceipt = ReviewHistoryBackup.write(archive, 1, null) { finished }
            var archivedRecords = 0
            check(ReviewHistoryBackup.parse(ByteArrayInputStream(archive.toByteArray())) { record, active ->
                check(!active && record == finished) { "ASSESSMENT_EVIDENCE_WRITER: archived record mismatch" }
                archivedRecords++
            } == archiveReceipt) { "ASSESSMENT_EVIDENCE_WRITER: archived receipt mismatch" }
            check(archivedRecords == 1) { "ASSESSMENT_EVIDENCE_WRITER: archived record count" }
            // Corrupt the checkpoint: do not overwrite or issue a judgment.
            // Missing evidence under a completed slot is a conflict, never permission
            // to resend. Simulate a stale restored snapshot without changing live APIs.
            val checkpointFile = File(dir, "review-active-v1")
            checkpointFile.writeBytes(ReviewCheckpointCodec.encode(before))
            check(AssessmentPendingCoordinator(ReviewCheckpointStore(isolated), S(isolated))
                .recover(revision, items, 1).status == AssessmentPendingCoordinator.Status.CONFLICT)
            check(pending.load() == completed && store.load() == before)
            checkpointFile.writeBytes(byteArrayOf(1))
            check(reopened.commit(candidate, revision, items, 1) == W.Outcome.RELOAD_REQUIRED) { "ASSESSMENT_EVIDENCE_WRITER: check 14" }
            check(reopened.commit(candidate, revision, items, 1) == W.Outcome.RELOAD_REQUIRED) { "ASSESSMENT_EVIDENCE_WRITER: check 15" }
            println("ASSESSMENT_EVIDENCE_WRITER_OK")
        } finally {
            check(dir.deleteRecursively()) { "ASSESSMENT_EVIDENCE_WRITER: check 16" }
        }
    }
}
