package br.com.pythoteca.experimental.reader

internal object ReviewEvidenceCheck {
    fun run() {
        val revision = "a".repeat(40)
        val other = "b".repeat(40)
        val recovery = ReviewSession.Purpose.RECOVERY
        val diagnostic = ReviewSession.Purpose.DIAGNOSTIC
        val id = "rev-0001"
        val result = ReviewController.Result.CORRECT
        fun entry(n: Int, kind: ReviewController.Result, date: Long,
                  hints: Int = 0, solution: Boolean = false,
                  purpose: ReviewSession.Purpose = recovery, rev: String = revision,
                  activity: String = id) =
            ReviewHistory.Entry(java.util.UUID(0,n.toLong()).toString(),rev,"c".repeat(64),
                purpose,if (date > 0) date-1 else 0,date,
                listOf(ReviewHistory.Observation(activity,kind,hints,solution)))
        val history = listOf(
            entry(1,result,100),
            entry(2,result,200,hints=1),
            entry(3,ReviewController.Result.INCORRECT,300),
            entry(4,ReviewController.Result.INCORRECT,400,solution=true),
            entry(5,ReviewController.Result.SELF_REVIEWED,500,solution=true,activity="rev-0002"),
            entry(6,ReviewController.Result.UNANSWERED,600,hints=1),
            entry(7,result,0),
            entry(8,result,700,purpose=diagnostic),
            entry(9,ReviewController.Result.INCORRECT,800,rev=other))
        val snapshot = ReviewEvidence.consolidate(history,revision)
        val p = snapshot.profile(id,recovery)
        check(p.presented == 6 && p.answered == 5 && p.unanswered == 1)
        check(p.independentCorrect == 2 && p.assistedCorrect == 1)
        check(p.independentIncorrect == 1 && p.assistedIncorrect == 1)
        check(p.assisted == 3 && p.correct == 3 && p.incorrect == 2)
        check(p.lastPresentedAt == 600L && p.lastAnsweredAt == 400L && p.unknownDateCount == 1)
        val text = snapshot.profile("rev-0002",recovery)
        check(text.selfReviewed == 1 && text.answered == 1 && text.correct == 0 && text.assisted == 1)
        check(snapshot.profile(id,diagnostic).independentCorrect == 1)
        check(snapshot.profile("rev-9999",recovery) == ReviewEvidence.Profile())
        check(ReviewEvidence.consolidate(history.reversed(),revision) == snapshot)
        check(ReviewEvidence.consolidate(history,other).profile(id,recovery).incorrect == 1)
        check(ReviewEvidence.consolidate(emptyList(),revision).profiles.isEmpty())
        check(runCatching { ReviewEvidence.consolidate(history + history.first(),revision) }.isFailure)
        val duplicated = history.first().copy(observations = history.first().observations + history.first().observations)
        check(runCatching { ReviewEvidence.consolidate(listOf(duplicated),revision) }.isFailure)
        check(runCatching { ReviewEvidence.consolidate(history,"invalid") }.isFailure)
        android.util.Log.i("PythotecaProbe","REVIEW_EVIDENCE_OK")
    }
}
