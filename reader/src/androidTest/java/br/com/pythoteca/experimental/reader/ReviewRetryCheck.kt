package br.com.pythoteca.experimental.reader

import android.content.Context
import android.util.AtomicFile
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.File
import java.util.UUID

internal object ReviewRetryCheck {
    fun run(context: Context) {
        val name = "review-retry-" + UUID.randomUUID()
        val store = ReviewCheckpointStore(context,name)
        val revision = "a".repeat(40)
        val item = ReviewBank.Activity("rev-0001","Sintética",listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"teste",1,
            "quiz","Escolha",listOf("Pista"),"Referência","Explicação",2,
            listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),"b")
        val items = listOf(item)
        val purpose = ReviewSession.Purpose.RECOVERY
        val directory = File(context.noBackupFilesDir,"$name-archive")
        try {
            var c = ReviewCoordinator.start(store,revision,items,purpose)
            fun apply(action: ReviewCoordinator.Action) {
                check(c.apply(action) == ReviewCoordinator.Outcome.SAVED)
            }
            check(c.apply(ReviewCoordinator.Action.Retry) == ReviewCoordinator.Outcome.REJECTED)
            apply(ReviewCoordinator.Action.Draft("a"))
            apply(ReviewCoordinator.Action.Submit)
            val first = requireNotNull(store.load())
            check(c.view().solution == null && c.view().feedback == null)
            val erased = first.copy(checkpoint=first.checkpoint.copy(responses=listOf(ReviewController.Response())))
            check(runCatching { store.save(first,erased) }.isFailure)
            apply(ReviewCoordinator.Action.Retry)
            val pending = requireNotNull(store.load())
            check(pending.checkpoint.responses.single().priorErrors ==
                listOf(ReviewController.FailedAttempt("a",0,false)))
            check(pending.checkpoint.responses.single().draft.isEmpty())
            check(ReviewCheckpointCodec.encode(pending)[11].toInt() == 4)
            val v3 = pending.copy(checkpoint=pending.checkpoint.copy(activityDigests=emptyList()))
            check(ReviewCheckpointCodec.encode(v3)[11].toInt() == 3)
            check(ReviewCheckpointCodec.decode(ReviewCheckpointCodec.encode(v3)) == v3)
            check(ReviewCheckpointCodec.decode(ReviewCheckpointCodec.encode(pending)) == pending)
            check(ReviewCheckpointCodec.encode(first)[11].toInt() == 4)
            check(runCatching { store.save(pending,erased) }.isFailure)
            c = requireNotNull(ReviewCoordinator.resume(store,revision,items))
            check(c.view().response.result == ReviewController.Result.UNANSWERED)
            check(c.view().solution == null && c.view().feedback == null)
            check(c.apply(ReviewCoordinator.Action.Solution) == ReviewCoordinator.Outcome.REJECTED)
            apply(ReviewCoordinator.Action.Draft("b"))
            apply(ReviewCoordinator.Action.Submit)
            check(c.view().response.result == ReviewController.Result.CORRECT)
            check(c.view().response.priorErrors.size == 1)
            check(c.apply(ReviewCoordinator.Action.Retry) == ReviewCoordinator.Outcome.REJECTED)
            apply(ReviewCoordinator.Action.Solution)
            check(c.view().solution == "Referência")
            apply(ReviewCoordinator.Action.Finish)
            check(c.archive() == ReviewCoordinator.Outcome.SAVED)
            val evidence = ReviewEvidence.consolidate(store.history(),revision).profile(item.id(),purpose)
            check(evidence.correct == 1 && evidence.priorErrors == 1 && evidence.confirmedAttempts == 2)
            check(evidence.historicalErrors == 1)
            val bounded = ReviewController(items,purpose)
            repeat(ReviewController.MAX_PRIOR_ERRORS) {
                check(bounded.draft("a") && bounded.submit() && bounded.retry())
            }
            check(bounded.draft("a") && bounded.submit() && !bounded.retry())
            val bad = bounded.checkpoint().copy(responses=listOf(bounded.response().copy(
                priorErrors=listOf(ReviewController.FailedAttempt("b",0,false)))))
            check(runCatching { ReviewController.restore(items,bad) }.isFailure)
            android.util.Log.i("PythotecaProbe","REVIEW_RETRY_OK")
        } finally {
            AtomicFile(File(context.noBackupFilesDir,name)).delete()
            directory.deleteRecursively()
        }
    }
}
