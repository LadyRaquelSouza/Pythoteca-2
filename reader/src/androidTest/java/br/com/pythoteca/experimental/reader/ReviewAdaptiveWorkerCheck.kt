package br.com.pythoteca.experimental.reader

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.File
import java.util.UUID

internal object ReviewAdaptiveWorkerCheck {
    fun run(context: Context) {
        val name = "review-adaptive-" + UUID.randomUUID()
        val store = ReviewCheckpointStore(context,name)
        val worker = ReviewWorker.isolated(store)
        val revision = "a".repeat(40)
        val purpose = ReviewSession.Purpose.RECOVERY
        val modules = setOf("aula101")
        val request = ReviewSession.Request(limit=1)
        fun item(n: Int) = ReviewBank.Activity("rev-000"+n,"Sintética "+n,listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"family-"+n,1,
            "quiz","Escolha",listOf("Pista"),"Referência","Explicação",2,
            listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),"b")
        val first = item(1)
        val second = item(2)
        val bank = listOf(first,second)
        fun idle(): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime()+20000
            while (worker.state.value.busy && SystemClock.elapsedRealtime()<deadline) SystemClock.sleep(10)
            return worker.state.value.also { check(!it.busy && !it.error) }
        }
        fun apply(action: ReviewCoordinator.Action) {
            check(worker.apply(idle(),action))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED)
        }
        fun recommend(known: Set<String> = modules, rev: String = revision) {
            check(worker.startRecommended(idle(),rev,bank,modules,known,request))
        }
        val directory = File(context.noBackupFilesDir,"$name-archive")
        try {
            recommend(emptySet())
            check(idle().recommendationStatus == ReviewWorker.RecommendationStatus.NO_ELIGIBLE)
            check(store.load() == null)
            check(worker.start(revision,listOf(first),purpose))
            idle()
            recommend()
            check(idle().recommendationStatus == ReviewWorker.RecommendationStatus.SLOT_OCCUPIED)
            check(store.load()?.activityIds == listOf(first.id()))
            apply(ReviewCoordinator.Action.Draft("b"))
            apply(ReviewCoordinator.Action.Submit)
            apply(ReviewCoordinator.Action.Finish)
            val completed = requireNotNull(store.load())
            check(worker.archive(idle()))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED)
            val empty = idle()
            recommend()
            val started = idle()
            check(started.recommendationStatus == ReviewWorker.RecommendationStatus.STARTED)
            check(started.recommendations.single().activity.id == second.id())
            check(started.recommendations.single().reason == ReviewSession.RecommendationReason.NO_CONFIRMED_ANSWER)
            check(store.load()?.activityIds == listOf(second.id()))
            check(!worker.startRecommended(empty,revision,bank,modules,modules,request))
            apply(ReviewCoordinator.Action.Finish)
            check(worker.archive(idle()))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED)
            check(worker.startRecommended(idle(),revision,bank,modules,modules,request.copy(limit=2),seed=17))
            val short = idle()
            check(short.recommendationStatus == ReviewWorker.RecommendationStatus.SHORT_ROUND)
            check(short.selection?.unansweredCount == 1 && store.load() == null)
            check(worker.startRecommended(short,revision,bank,modules,modules,request.copy(limit=2),acceptShort=true,seed=17))
            check(idle().recommendationStatus == ReviewWorker.RecommendationStatus.STARTED)
            check(store.load()?.activityIds == listOf(second.id()))
            apply(ReviewCoordinator.Action.Draft("b"))
            apply(ReviewCoordinator.Action.Submit)
            apply(ReviewCoordinator.Action.Finish)
            check(worker.archive(idle()))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED)
            recommend()
            check(idle().recommendationStatus == ReviewWorker.RecommendationStatus.ROUND_EXHAUSTED)
            check(store.load() == null)
            check(worker.startRecommended(idle(),revision,bank,modules,modules,request,round=ReviewSession.Round.REPEAT,seed=17))
            check(idle().recommendationStatus == ReviewWorker.RecommendationStatus.STARTED)
            apply(ReviewCoordinator.Action.Finish)
            check(worker.archive(idle()))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED)
            val damaged = File(directory,completed.sessionId)
            damaged.writeBytes(byteArrayOf(1,2,3))
            recommend()
            check(idle().recommendationStatus == ReviewWorker.RecommendationStatus.HISTORY_UNAVAILABLE)
            check(store.load() == null && damaged.readBytes().contentEquals(byteArrayOf(1,2,3)))
            // Manual study remains possible without silently claiming adaptive selection.
            check(worker.start(revision,listOf(first),purpose))
            check(idle().recommendationStatus == null)
            check(store.load()?.activityIds == listOf(first.id()))
            android.util.Log.i("PythotecaProbe","REVIEW_ADAPTIVE_WORKER_OK")
        } finally {
            if (!worker.state.value.busy) worker.closeIsolated()
            AtomicFile(File(context.noBackupFilesDir,name)).delete()
            directory.deleteRecursively()
        }
    }
}
