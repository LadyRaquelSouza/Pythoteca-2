package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.catalog.ReviewBank

internal object ReviewControllerCheck {
    fun run() {
        fun item(id: String, quiz: Boolean) = ReviewBank.Activity(
            id, "Sintética", listOf("aula101"), listOf("arquitetura"), "arquitetura",
            listOf("Objetivo"), "teste", 1, if (quiz) "quiz" else "text",
            "Enunciado", listOf("Pista 1", "Pista 2"), "Referência", "Explicação", 3,
            if (quiz) listOf(ReviewBank.Option("a","A"), ReviewBank.Option("b","B")) else emptyList(),
            if (quiz) "b" else null
        )
        val a = item("rev-0001", true)
        val b = item("rev-0002", false)
        val c = item("rev-0003", true)
        val d = item("rev-0004", false)
        val input = mutableListOf(a,b,c,d)
        val session = ReviewController(input, ReviewSession.Purpose.RECOVERY)
        input.clear()
        check(session.size == 4 && session.position == 0 && !session.finished)
        check(session.question().id == a.id() && session.feedback() == null)
        check(session.revealedSolution() == null && session.revealedHints().isEmpty())
        check(!session.move(-1) && !session.move(4))
        check(!session.submit() && !session.draft("invalid") && !session.selfReview())
        check(session.draft("a"))
        check(session.nextHint() == "Pista 1")
        check(session.move(1) && session.draft("Resposta autoral"))
        check(!session.submit() && !session.selfReview())
        check(session.revealSolution() == "Referência")
        check(session.selfReview() && session.response().result == ReviewController.Result.SELF_REVIEWED)
        check(!session.draft("alteração") && !session.selfReview())
        check(session.feedback() == "Explicação")
        check(session.move(0) && session.response().draft == "a")
        check(session.revealedHints() == listOf("Pista 1"))
        check(session.nextHint() == "Pista 2" && session.nextHint() == null)
        check(session.submit() && session.response().result == ReviewController.Result.INCORRECT)
        check(!session.submit() && !session.draft("b"))
        check(session.move(2) && session.draft("b") && session.submit())
        check(session.response().result == ReviewController.Result.CORRECT)
        check(session.move(3) && !session.draft("x".repeat(65537)))
        check(session.draft("   ") && !session.selfReview())
        check(session.summary() == ReviewController.Summary(4,1,1,1,1,2))
        val checkpoint = session.checkpoint()
        val resumed = ReviewController.restore(listOf(a,b,c,d), checkpoint)
        check(resumed.checkpoint() == checkpoint && resumed.summary() == session.summary())
        check(resumed.move(0) && resumed.response().result == ReviewController.Result.INCORRECT)
        check(resumed.revealedHints() == listOf("Pista 1","Pista 2") && !resumed.draft("b"))
        check(resumed.move(1) && resumed.revealedSolution() == "Referência")
        check(resumed.response().result == ReviewController.Result.SELF_REVIEWED)
        check(resumed.move(3) && resumed.response().draft == "   ")
        check(runCatching { ReviewController.restore(listOf(a,b,c,d), checkpoint.copy(version=2)) }.isFailure)
        check(runCatching { ReviewController.restore(listOf(b,a,c,d), checkpoint) }.isFailure)
        check(runCatching { ReviewController.restore(listOf(a,b,c,d), checkpoint.copy(position=4)) }.isFailure)
        check(runCatching { ReviewController.restore(listOf(a,b,c,d), checkpoint.copy(responses=emptyList())) }.isFailure)
        val changed = ReviewBank.Activity(a.id(),a.title(),a.modules(),a.disciplines(),a.primaryDiscipline(),
            a.objectives(),a.family(),a.difficulty(),a.format(),a.prompt(),a.hints(),a.solution(),
            a.explanation(),a.estimatedMinutes(),a.options(),"a")
        check(runCatching { ReviewController.restore(listOf(changed,b,c,d), checkpoint) }.isFailure)
        val invalid = checkpoint.responses.toMutableList()
        invalid[0] = invalid[0].copy(result=ReviewController.Result.CORRECT)
        check(runCatching { ReviewController.restore(listOf(a,b,c,d), checkpoint.copy(responses=invalid)) }.isFailure)
        invalid[0] = checkpoint.responses[0].copy(hintsShown=3)
        check(runCatching { ReviewController.restore(listOf(a,b,c,d), checkpoint.copy(responses=invalid)) }.isFailure)
        invalid[0] = checkpoint.responses[0]
        invalid[1] = invalid[1].copy(solutionSeen=false)
        check(runCatching { ReviewController.restore(listOf(a,b,c,d), checkpoint.copy(responses=invalid)) }.isFailure)
        val result = session.finish()
        val terminal = ReviewController.restore(listOf(a,b,c,d), session.checkpoint())
        check(terminal.finished && terminal.summary() == result && !terminal.move(0) && !terminal.draft("novo"))
        android.util.Log.i("PythotecaProbe", "REVIEW_CHECKPOINT_OK")
        check(session.finished && !session.move(0) && !session.draft("novo"))
        check(!session.submit() && !session.selfReview() && session.nextHint() == null && session.revealSolution() == null)
        check(session.finish() == result)
        check(runCatching { ReviewController(emptyList(), ReviewSession.Purpose.RECOVERY) }.isFailure)
        check(runCatching { ReviewController(listOf(a,a), ReviewSession.Purpose.RECOVERY) }.isFailure)
        val diagnostic = ReviewController(listOf(a), ReviewSession.Purpose.DIAGNOSTIC)
        check(diagnostic.purpose == ReviewSession.Purpose.DIAGNOSTIC)
        check(diagnostic.revealSolution() != null && diagnostic.draft("b") && diagnostic.submit())
        check(diagnostic.finish() == ReviewController.Summary(1,0,1,0,0,1))
        android.util.Log.i("PythotecaProbe", "REVIEW_CONTROLLER_OK")
    }
}
