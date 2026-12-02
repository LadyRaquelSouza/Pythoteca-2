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
            android.util.Log.i("PythotecaProbe","REVIEW_WORKER_OK")
        } finally {
            release.countDown()
            idle(worker)
            worker.closeIsolated()
            check(!worker.resume(revision,listOf(item)))
            AtomicFile(File(context.noBackupFilesDir,name)).delete()
        }
    }
}
