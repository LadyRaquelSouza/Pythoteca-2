package br.com.pythoteca.experimental.reader

import android.content.Context
import android.util.AtomicFile
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.File
import java.util.UUID

internal object ReviewCoordinatorCheck {
    fun run(context: Context) {
        val name = "review-coord-" + UUID.randomUUID()
        val file = File(context.noBackupFilesDir, name)
        val store = ReviewCheckpointStore(context, name)
        val revision = "a".repeat(40)
        val item = ReviewBank.Activity("rev-0001","Sintética",listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"teste",1,
            "quiz","Escolha",listOf("Pista"),"Referência","Explicação",2,
            listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),"b")
        val items = listOf(item)
        try {
            check(ReviewCoordinator.resume(store,revision,items) == null)
            val first = ReviewCoordinator.start(store,revision,items,ReviewSession.Purpose.RECOVERY)
            check(runCatching { ReviewCoordinator.start(store,revision,items,ReviewSession.Purpose.RECOVERY) }.isFailure)
            val initial = first.view()
            check(first.apply(ReviewCoordinator.Action.Submit) == ReviewCoordinator.Outcome.REJECTED)
            check(first.view() == initial)
            check(first.apply(ReviewCoordinator.Action.Draft("b")) == ReviewCoordinator.Outcome.SAVED)
            val resumed = requireNotNull(ReviewCoordinator.resume(ReviewCheckpointStore(context,name),revision,items))
            check(resumed.view() == first.view())
            check(resumed.apply(ReviewCoordinator.Action.Hint) == ReviewCoordinator.Outcome.REJECTED)
            check(resumed.apply(ReviewCoordinator.Action.Solution) == ReviewCoordinator.Outcome.REJECTED)
            check(resumed.view().hints.isEmpty() && resumed.view().solution == null)
            check(resumed.apply(ReviewCoordinator.Action.Submit) == ReviewCoordinator.Outcome.SAVED)
            check(resumed.apply(ReviewCoordinator.Action.Hint) == ReviewCoordinator.Outcome.SAVED)
            check(first.apply(ReviewCoordinator.Action.Submit) == ReviewCoordinator.Outcome.RELOAD_REQUIRED)
            check(first.view().requiresReload && first.view().response.result == ReviewController.Result.UNANSWERED)
            check(first.apply(ReviewCoordinator.Action.Draft("a")) == ReviewCoordinator.Outcome.RELOAD_REQUIRED)
            check(resumed.view().response.result == ReviewController.Result.CORRECT)
            check(resumed.apply(ReviewCoordinator.Action.Finish) == ReviewCoordinator.Outcome.SAVED)
            val terminal = requireNotNull(ReviewCoordinator.resume(store,revision,items))
            check(terminal.view().finished && terminal.view().summary.correct == 1)
            check(terminal.view().summary.assisted == 1)
            check(terminal.apply(ReviewCoordinator.Action.Draft("a")) == ReviewCoordinator.Outcome.REJECTED)
            check(runCatching { ReviewCoordinator.resume(store,"b".repeat(40),items) }.isFailure)
            val changed = ReviewBank.Activity(item.id(),item.title(),item.modules(),item.disciplines(),
                item.primaryDiscipline(),item.objectives(),item.family(),item.difficulty(),item.format(),
                item.prompt(),item.hints(),item.solution(),item.explanation(),item.estimatedMinutes(),item.options(),"a")
            check(runCatching { ReviewCoordinator.resume(store,revision,listOf(changed)) }.isFailure)
            file.writeBytes(byteArrayOf(1,2,3))
            check(runCatching { ReviewCoordinator.resume(store,revision,items) }.isFailure)
            check(runCatching { ReviewCoordinator.start(store,revision,items,ReviewSession.Purpose.RECOVERY) }.isFailure)
            check(file.readBytes().contentEquals(byteArrayOf(1,2,3)))
            android.util.Log.i("PythotecaProbe","REVIEW_COORDINATOR_OK")
        } finally { AtomicFile(file).delete() }
    }
}
