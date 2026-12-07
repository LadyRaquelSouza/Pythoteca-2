package br.com.pythoteca.experimental.reader

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.File
import java.util.UUID

internal object ReviewWorkerCheck {
    fun run(context: Context) {
        val name = "review-worker-" + UUID.randomUUID()
        val store = ReviewCheckpointStore(context,name)
        val revision = "a".repeat(40)
        val item = ReviewBank.Activity("rev-0001","Sintética",listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"teste",1,
            "quiz","Escolha",listOf("Pista"),"Referência","Explicação",2,
            listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),"b")
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val worker = ReviewWorker.isolated(store) {
            entered.countDown()
            check(release.await(20, java.util.concurrent.TimeUnit.SECONDS))
        }
        fun idle(w: ReviewWorker): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (w.state.value.busy && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(10)
            return w.state.value.also { check(!it.busy) }
        }
        try {
            check(ReviewWorker.get(context) === ReviewWorker.get(context.applicationContext))
            check(worker.start(revision,listOf(item),ReviewSession.Purpose.RECOVERY))
            check(entered.await(10, java.util.concurrent.TimeUnit.SECONDS))
            check(worker.state.value.busy)
            check(!worker.resume(revision,listOf(item)))
            check(!worker.start(revision,listOf(item),ReviewSession.Purpose.RECOVERY))
            release.countDown()
            val initial = idle(worker)
            check(initial.view != null)
            check(worker.apply(initial,ReviewCoordinator.Action.Draft("b")))
            val drafted = idle(worker)
            check(drafted.outcome == ReviewCoordinator.Outcome.SAVED)
            val view = requireNotNull(drafted.view)
            check(view.response.draft == "b")
            check(!worker.apply(initial,ReviewCoordinator.Action.Submit))
            check(worker.state.value.view == view)
            check(worker.apply(drafted,ReviewCoordinator.Action.Draft("")))
            val returned = idle(worker)
            check(returned.view == initial.view && returned.generation > initial.generation)
            check(!worker.apply(initial,ReviewCoordinator.Action.Draft("a")))
            check(worker.apply(returned,ReviewCoordinator.Action.Draft("b")))
            val redrafted = idle(worker)
            check(redrafted.view == view && redrafted.generation > drafted.generation)
            check(!worker.apply(drafted,ReviewCoordinator.Action.Submit))
            check(worker.apply(redrafted,ReviewCoordinator.Action.Submit))
            val submitted = idle(worker)
            check(submitted.outcome == ReviewCoordinator.Outcome.SAVED)
            check(submitted.view?.response?.result == ReviewController.Result.CORRECT)
            val fresh = ReviewWorker.isolated(ReviewCheckpointStore(context,name))
            try {
                check(fresh.resume(revision,listOf(item)))
                check(idle(fresh).view == submitted.view)
                check(!fresh.apply(submitted,ReviewCoordinator.Action.Finish))
                check(fresh.apply(fresh.state.value,ReviewCoordinator.Action.Finish))
                check(idle(fresh).view?.finished == true)
                check(worker.apply(submitted,ReviewCoordinator.Action.Hint))
                check(idle(worker).outcome == ReviewCoordinator.Outcome.RELOAD_REQUIRED)
                check(worker.resume(revision,listOf(item)))
                check(idle(worker).view?.finished == true)
                check(worker.resume("b".repeat(40),listOf(item)))
                check(idle(worker).error)
                check(worker.resume(revision,listOf(item)))
                check(idle(worker).view?.finished == true)
            } finally { idle(fresh); fresh.closeIsolated() }
            checkAssessmentProbe(context)
            android.util.Log.i("PythotecaProbe","REVIEW_WORKER_OK")
        } finally {
            release.countDown()
            idle(worker)
            worker.closeIsolated()
            check(!worker.resume(revision,listOf(item)))
            AtomicFile(File(context.noBackupFilesDir,name)).delete()
        }
    }

    private fun checkAssessmentProbe(context: Context) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),
            "review-worker-assessment-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        val store = ReviewCheckpointStore(isolated)
        val pending = br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore(isolated)
        val revision = "d".repeat(40)
        val items = (1..2).map { n ->
            ReviewBank.Activity("rev-000" + n, "Synthetic " + n, listOf("aula101"),
                listOf("java"), "java", listOf("objective"), "family", 1,
                "text", "Prompt", listOf("Hint"), "Reference", "Explanation", 2,
                emptyList(), null)
        }
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val pause = java.util.concurrent.atomic.AtomicBoolean(false)
        val worker = ReviewWorker.isolatedAssessmentProbe(store, pending) {
            if (pause.compareAndSet(true, false)) {
                entered.countDown()
                check(release.await(20, java.util.concurrent.TimeUnit.SECONDS))
            }
        }
        fun idle(w: ReviewWorker): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (w.state.value.busy && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(10)
            return w.state.value.also { check(!it.busy) }
        }
        try {
            check(!ReviewWorker.get(context).runAssessmentProbe(
                ReviewWorker.get(context).state.value, revision, items, 1))
            check(worker.start(revision, items, ReviewSession.Purpose.RECOVERY))
            val initial = idle(worker)
            check(worker.runAssessmentProbe(initial, revision, items, 1))
            val blank = idle(worker)
            check(blank.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(pending.load() == null)
            check(worker.apply(blank, ReviewCoordinator.Action.Draft("Synthetic first")))
            val drafted = idle(worker)
            val before = requireNotNull(store.load())
            pause.set(true)
            check(worker.runAssessmentProbe(drafted, revision, items, 1))
            check(entered.await(10, java.util.concurrent.TimeUnit.SECONDS))
            check(!worker.apply(drafted, ReviewCoordinator.Action.Draft("Late edit")))
            check(!worker.archive(drafted))
            check(!worker.runAssessmentProbe(drafted, revision, items, 1))
            release.countDown()
            val first = idle(worker)
            check(first.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.COMPLETED)
            check(!first.error && first.view?.response?.result == ReviewController.Result.UNANSWERED)
            check(first.view?.response?.assessmentEvidence != null)
            check(first.view?.solution == null && first.view?.hints?.isEmpty() == true)
            val firstSaved = requireNotNull(store.load())
            val terminal = requireNotNull(pending.load())
            check(terminal.phase == br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore.Phase.COMPLETED)
            check(firstSaved.checkpoint.responses[0].draft == before.checkpoint.responses[0].draft)
            check(firstSaved.checkpoint.responses[1] == before.checkpoint.responses[1])
            check(!worker.apply(drafted, ReviewCoordinator.Action.Move(1)))
            check(worker.apply(first, ReviewCoordinator.Action.Draft("Overwrite")))
            val frozen = idle(worker)
            check(frozen.outcome == ReviewCoordinator.Outcome.REJECTED)
            check(store.load() == firstSaved)
            check(worker.apply(frozen, ReviewCoordinator.Action.Solution))
            val protected = idle(worker)
            check(protected.outcome == ReviewCoordinator.Outcome.REJECTED)
            check(worker.apply(protected, ReviewCoordinator.Action.Move(1)))
            val moved = idle(worker)
            check(moved.outcome == ReviewCoordinator.Outcome.SAVED && moved.view?.position == 1)
            check(worker.apply(moved, ReviewCoordinator.Action.Draft("Synthetic second")))
            val secondDraft = idle(worker)
            check(worker.runAssessmentProbe(secondDraft, revision, items, 1))
            val second = idle(worker)
            check(second.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.COMPLETED)
            val secondSaved = requireNotNull(store.load())
            check(secondSaved.checkpoint.responses[0] == firstSaved.checkpoint.responses[0])
            check(secondSaved.checkpoint.responses[1].assessmentEvidence != null)
            val nextTerminal = requireNotNull(pending.load())
            check(nextTerminal.key.attemptId != terminal.key.attemptId && nextTerminal.version > terminal.version)
            check(second.view?.response?.result == ReviewController.Result.UNANSWERED && second.view?.solution == null)
            check(worker.runAssessmentProbe(second, revision, items, 1))
            check(idle(worker).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(store.load() == secondSaved && pending.load() == nextTerminal)
            android.util.Log.i("PythotecaProbe", "REVIEW_ASSESSMENT_WORKER_OK")
        } finally {
            release.countDown()
            idle(worker)
            worker.closeIsolated()
            check(dir.deleteRecursively())
        }
    }
}
