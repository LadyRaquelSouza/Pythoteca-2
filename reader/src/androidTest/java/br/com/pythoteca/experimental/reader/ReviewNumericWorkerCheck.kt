package br.com.pythoteca.experimental.reader

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal object ReviewNumericWorkerCheck {
    fun run(context: Context) {
        val name = "numeric-worker-"+UUID.randomUUID()
        val base = File(context.noBackupFilesDir,name)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val block = AtomicBoolean(true)
        val fail = AtomicBoolean(false)
        val store = ReviewNumericStore(context,name)
        val worker = ReviewNumericWorker.isolated(store) {
            if (block.getAndSet(false)) {
                entered.countDown()
                check(release.await(10,TimeUnit.SECONDS))
            }
            check(!fail.getAndSet(false))
        }
        val other = ReviewNumericWorker.isolated(store)
        fun idle(w: ReviewNumericWorker = worker): ReviewNumericWorker.State {
            val deadline = SystemClock.elapsedRealtime()+20000
            while (w.state.value.busy && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(10)
            return w.state.value.also { check(!it.busy) }
        }
        fun act(action: ReviewNumericCoordinator.Action): ReviewNumericWorker.State {
            check(worker.apply(idle(),action))
            return idle().also { check(it.outcome == ReviewNumericCoordinator.Outcome.SAVED && !it.error) }
        }
        try {
            val initial = worker.state.value
            check(!worker.apply(initial,ReviewNumericCoordinator.Action.Next))
            check(worker.reload(initial))
            check(entered.await(10,TimeUnit.SECONDS))
            check(worker.state.value.busy)
            check(!worker.reload(worker.state.value) && !worker.reload(initial))
            release.countDown()
            val ready = idle()
            check(ready.generation == 1L && !ready.error && ready.view?.requiresReload == false)
            check(!other.reload(ready))
            check(!worker.reload(initial))
            val family = ReviewNumeric.Family(10,2)
            check(worker.recommend(ready,0L,setOf(family)))
            val recommendation = requireNotNull(idle().recommendation)
            check(recommendation.request.family == family)
            act(ReviewNumericCoordinator.Action.Begin(ReviewNumericRounds.Request(family,1,0L,ReviewNumericRounds.Mode.FRESH)))
            val exercise = act(ReviewNumericCoordinator.Action.Next)
            check(exercise.recommendation == null)
            check(exercise.view?.exercise?.reference == null)
            val draft = act(ReviewNumericCoordinator.Action.Notes("rascunho 🐍"))
            check(!worker.apply(exercise,ReviewNumericCoordinator.Action.Answer("1")))
            fail.set(true)
            check(worker.apply(draft,ReviewNumericCoordinator.Action.Answer("1")))
            val failed = idle()
            check(failed.error && failed.view?.requiresReload == true)
            check(!worker.apply(failed,ReviewNumericCoordinator.Action.Submit))
            check(worker.reload(failed))
            val recovered = idle()
            check(!recovered.error && recovered.view?.exercise?.notes == "rascunho 🐍")
            check(recovered.view?.exercise?.answer == "")
            val value = requireNotNull(recovered.view?.exercise).source
            val both = act(ReviewNumericCoordinator.Action.Draft(value,"rascunho 🐍"))
            check(both.view?.exercise?.answer == value && both.view?.exercise?.notes == "rascunho 🐍")
            check(worker.apply(both,ReviewNumericCoordinator.Action.Draft("0","x".repeat(16385))))
            val rejected = idle()
            check(rejected.outcome == ReviewNumericCoordinator.Outcome.REJECTED && rejected.view == both.view)
            val correct = act(ReviewNumericCoordinator.Action.Submit)
            check(correct.view?.exercise?.reference == value)
            val id = requireNotNull(correct.view?.exercise).sessionId
            act(ReviewNumericCoordinator.Action.Finish)
            act(ReviewNumericCoordinator.Action.Archive)
            check(worker.listSolved(idle()))
            check(idle().solvedIds == listOf(id))
            check(worker.consult(idle(),id))
            check(idle().consultation?.notes == "rascunho 🐍")
            val next = act(ReviewNumericCoordinator.Action.Next)
            check(next.consultation == null && next.solvedIds == null)
            check(other.reload(other.state.value))
            check(idle(other).view == next.view)
            check(!other.apply(next,ReviewNumericCoordinator.Action.Finish))
        } finally {
            release.countDown()
            idle()
            idle(other)
            worker.closeIsolated()
            other.closeIsolated()
            AtomicFile(base).delete()
            AtomicFile(File(base.path+"-round")).delete()
            File(base.path+"-archive").deleteRecursively()
        }
        android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_WORKER_OK")
    }
}
