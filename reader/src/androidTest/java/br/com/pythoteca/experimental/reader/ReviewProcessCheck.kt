package br.com.pythoteca.experimental.reader

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.AtomicFile
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.File

/** Only synthetic data in a dedicated test slot. */
object ReviewProcessCheck {
    private const val NAME = "review-process-probe-v1"
    private const val PREFS = "review-process-probe-meta-v1"

    @JvmStatic fun run(context: Context, mode: String): String {
        val file = AtomicFile(File(context.noBackupFilesDir, NAME))
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val store = ReviewCheckpointStore(context, NAME)
        val revision = "a".repeat(40)
        val quiz = ReviewBank.Activity("rev-0001","Sintética",listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"teste",1,
            "quiz","Escolha",listOf("Pista"),"Referência","Explicação",2,
            listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),"b")
        val text = ReviewBank.Activity("rev-0002","Discursiva",listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"teste",2,
            "text","Explique",listOf("Pista textual"),"Referência textual","Explicação textual",
            3,emptyList(),null)
        val items = listOf(quiz,text)
        val worker = ReviewWorker.isolated(store)
        fun idle(): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (worker.state.value.busy && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(10)
            return worker.state.value.also { check(!it.busy && !it.error) }
        }
        fun apply(action: ReviewCoordinator.Action): ReviewCoordinator.View {
            check(worker.apply(idle(),action))
            val state = idle()
            check(state.outcome == ReviewCoordinator.Outcome.SAVED)
            return requireNotNull(state.view)
        }
        try {
            if (mode == "review-seed") {
                file.delete()
                check(prefs.edit().clear().commit())
                check(worker.start(revision,items,ReviewSession.Purpose.DIAGNOSTIC))
                val initial = requireNotNull(idle().view)
                apply(ReviewCoordinator.Action.Draft("a"))
                apply(ReviewCoordinator.Action.Submit)
                apply(ReviewCoordinator.Action.Retry)
                apply(ReviewCoordinator.Action.Draft("b"))
                apply(ReviewCoordinator.Action.Submit)
                apply(ReviewCoordinator.Action.Hint)
                apply(ReviewCoordinator.Action.Move(1))
                apply(ReviewCoordinator.Action.Draft("Rascunho: ação e memória 🐍"))
                check(worker.apply(idle(),ReviewCoordinator.Action.Solution))
                val rejected = idle()
                check(rejected.outcome == ReviewCoordinator.Outcome.REJECTED)
                val view = requireNotNull(rejected.view)
                check(view.position == 1 && view.summary.correct == 1 && view.summary.assisted == 1)
                check(prefs.edit().putInt("pid",Process.myPid()).putString("session",initial.sessionId).commit())
                return "REVIEW_PROCESS_SEED_OK"
            }
            check(mode == "review-verify")
            val oldPid = prefs.getInt("pid",-1)
            check(oldPid > 0 && oldPid != Process.myPid()) { "Expected distinct reader processes" }
            check(worker.resume(revision,items))
            val view = requireNotNull(idle().view)
            check(view.sessionId == prefs.getString("session",null))
            check(view.purpose == ReviewSession.Purpose.DIAGNOSTIC && view.position == 1 && !view.finished)
            check(view.response.draft == "Rascunho: ação e memória 🐍")
            check(view.response.result == ReviewController.Result.UNANSWERED)
            check(view.solution == null && !view.response.solutionSeen && view.feedback == null)
            check(view.summary == ReviewController.Summary(2,1,1,0,0,1))
            val previous = apply(ReviewCoordinator.Action.Move(0))
            check(previous.response.draft == "b" && previous.response.result == ReviewController.Result.CORRECT)
            check(previous.hints == listOf("Pista"))
            check(previous.response.priorErrors == listOf(ReviewController.FailedAttempt("a",0,false)))
            apply(ReviewCoordinator.Action.Move(1))
            check(worker.apply(idle(),ReviewCoordinator.Action.SelfReview))
            check(idle().outcome == ReviewCoordinator.Outcome.REJECTED)
            val terminal = apply(ReviewCoordinator.Action.Finish)
            check(terminal.finished && terminal.summary == ReviewController.Summary(2,1,1,0,0,1))
            return "REVIEW_PROCESS_RECOVERY_OK"
        } finally {
            if (!worker.state.value.busy) worker.closeIsolated()
            if (mode == "review-verify") {
                file.delete()
                check(prefs.edit().clear().commit())
            }
        }
    }
}
