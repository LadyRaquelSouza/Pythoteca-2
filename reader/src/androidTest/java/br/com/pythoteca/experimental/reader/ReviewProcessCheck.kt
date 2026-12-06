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
        val numericFile = AtomicFile(File(context.noBackupFilesDir,"numeric-process-probe-v1"))
        val numericArchive = File(context.noBackupFilesDir,"numeric-process-probe-v1-archive")
        val numeric = ReviewNumericStore(context,"numeric-process-probe-v1")
        val numericSpec = ReviewNumeric.Spec(1,ReviewNumeric.Family(10,2),42)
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
                numericFile.delete()
                check(numericArchive.deleteRecursively())
                check(prefs.edit().clear().commit())
                var n = requireNotNull(numeric.start(numericSpec))
                fun update(action: ReviewNumericStore.Action) {
                    n = requireNotNull(numeric.apply(n,action)).saved
                }
                update(ReviewNumericStore.Action.Notes("42 ÷ 2\nresto 0 🐍"))
                update(ReviewNumericStore.Action.Answer("101011"))
                update(ReviewNumericStore.Action.Submit)
                update(ReviewNumericStore.Action.Retry)
                update(ReviewNumericStore.Action.Notes("Revisão: 32 + 8 + 2"))
                update(ReviewNumericStore.Action.Answer("00101010"))
                check(prefs.edit().putString("numericSession",n.sessionId).putLong("numericGeneration",n.generation).commit())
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
            val n = requireNotNull(numeric.load())
            check(n.sessionId == prefs.getString("numericSession",null))
            check(n.generation == prefs.getLong("numericGeneration",-1))
            check(n.attempt.spec == numericSpec && !n.attempt.finished)
            check(n.attempt.status == ReviewNumericAttempt.Status.EDITING)
            check(n.attempt.answer == "00101010" && n.attempt.notes == "Revisão: 32 + 8 + 2")
            check(n.attempt.priorErrors == listOf(ReviewNumericAttempt.Failed("101011","42 ÷ 2\nresto 0 🐍")))
            check(ReviewNumericAttempt.restore(n.attempt).solved() == null)
            val confirmed = requireNotNull(numeric.apply(n,ReviewNumericStore.Action.Submit))
            check(confirmed.submission == ReviewNumericAttempt.Submission.CORRECT)
            val finished = requireNotNull(numeric.apply(confirmed.saved,ReviewNumericStore.Action.Finish)).saved
            check(numeric.archive(finished) == ReviewNumericStore.ArchiveOutcome.SAVED)
            check(numeric.load() == null && numeric.solvedIds() == listOf(n.sessionId))
            val solution = requireNotNull(numeric.consult(n.sessionId)).resolution
            check(solution.notes == "Revisão: 32 + 8 + 2" && solution.submittedAnswer == "00101010")
            check(solution.reference == "101010" && solution.attemptNumber == 2)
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
                numericFile.delete()
                check(numericArchive.deleteRecursively())
                file.delete()
                check(prefs.edit().clear().commit())
            }
        }
    }
}
