package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.assessment.AssessmentAcademicCommit as C
import br.com.pythoteca.experimental.reader.assessment.AssessmentBinding as B
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentEvidenceWriter as W
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore as S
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
            check(review.apply(ReviewCoordinator.Action.Draft("Resposta")) == ReviewCoordinator.Outcome.SAVED)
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
            check(writer.commit(technical, revision, items, 1) == W.Outcome.REJECTED)
            check(writer.commit(candidate, revision, items, 2) == W.Outcome.REJECTED)
            check(store.load() == before)
            check(writer.commit(candidate, revision, items, 1) == W.Outcome.SAVED)
            val saved = store.load()!!
            check(saved.checkpoint.responses.single().assessmentEvidence?.verdict == A.Verdict.CORRECT)
            check(pending.load() == flight)
            check(writer.commit(candidate, revision, items, 1) == W.Outcome.ALREADY_SAVED)
            val conflict = candidate.copy(decision = C.Decision.INCORRECT)
            check(writer.commit(conflict, revision, items, 1) == W.Outcome.CONFLICT)
            // Simulated interruption between checkpoint write and pending cleanup.
            check(S(isolated).recover()?.phase == S.Phase.INTERRUPTED)
            val reopened = W(ReviewCheckpointStore(isolated), S(isolated))
            check(reopened.commit(candidate, revision, items, 1) == W.Outcome.ALREADY_SAVED)
            check(store.load() == saved)
            val restored = ReviewController.restore(items, saved.checkpoint)
            check(!restored.canConsult() && restored.revealSolution() == null)
            val backup = ByteArrayOutputStream()
            val receipt = ReviewHistoryBackup.write(backup, 0, saved) { error("no archive") }
            var imported: ReviewCheckpointCodec.Saved? = null
            check(ReviewHistoryBackup.parse(ByteArrayInputStream(backup.toByteArray())) { record, archived ->
                check(!archived)
                imported = record
            } == receipt)
            check(imported == saved)
            // Corrupt the checkpoint: do not overwrite or issue a judgment.
            File(dir, "review-active-v1").writeBytes(byteArrayOf(1))
            check(reopened.commit(candidate, revision, items, 1) == W.Outcome.RELOAD_REQUIRED)
            check(reopened.commit(candidate, revision, items, 1) == W.Outcome.RELOAD_REQUIRED)
            println("ASSESSMENT_EVIDENCE_WRITER_OK")
        } finally {
            check(dir.deleteRecursively())
        }
    }
}
