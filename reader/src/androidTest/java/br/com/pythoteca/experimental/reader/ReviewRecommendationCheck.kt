package br.com.pythoteca.experimental.reader

internal object ReviewRecommendationCheck {
    fun run() {
        val recovery = ReviewSession.Purpose.RECOVERY
        val diagnostic = ReviewSession.Purpose.DIAGNOSTIC
        val correct = ReviewController.Result.CORRECT
        val incorrect = ReviewController.Result.INCORRECT
        val omitted = ReviewController.Result.UNANSWERED
        val revision = "a".repeat(40)
        val other = "b".repeat(40)
        val request = ReviewSession.Request()
        val module = setOf("aula101")
        fun activity(n: Int, family: String = "family-$n") = ReviewSession.Activity(
            "rev-" + n.toString().padStart(4, '0'), module, setOf("arquitetura"),
            "arquitetura", family, 2, ReviewSession.Format.TEXT
        )
        val recent = activity(1)
        val older = activity(2)
        val unknown = activity(3)
        val unseen = activity(4)
        val tieWithError = activity(5)
        val blocked = activity(6).copy(modules = setOf("aula999"))
        val code = activity(7).copy(format = ReviewSession.Format.CODE,
            capability = ReviewSession.Capability.JAVA8)
        val bank = listOf(recent, older, unknown, unseen, tieWithError, blocked, code)
        fun entry(n: Int, item: ReviewSession.Activity, result: ReviewController.Result, time: Long,
                  purpose: ReviewSession.Purpose = recovery, rev: String = revision) =
            ReviewHistory.Entry(java.util.UUID(0, n.toLong()).toString(), rev, "c".repeat(64),
                purpose, if (time > 0) time - 1 else 0, time, listOf(
                    ReviewHistory.Observation(item.id, result, 0, false)
                ))
        val history = listOf(
            entry(1, recent, correct, 400),
            entry(2, older, correct, 100),
            entry(3, older, omitted, 600),
            entry(4, tieWithError, incorrect, 100),
            entry(5, unknown, correct, 0),
            entry(6, unseen, correct, 300, diagnostic),
            entry(7, unseen, correct, 200, rev = other)
        )
        val evidence = ReviewEvidence.consolidate(history, revision)
        fun recommend(items: List<ReviewSession.Activity> = bank, options: ReviewSession.Request = request,
                      known: Set<String> = module, snapshot: ReviewEvidence.Snapshot = evidence) =
            ReviewSession.recommend(items, module, known, options, revision, snapshot)
        val ranked = recommend()
        check(ranked.map { it.activity } == listOf(unseen, tieWithError, older, recent, unknown))
        check(ranked.map { it.reason } == listOf(
            ReviewSession.RecommendationReason.NO_CONFIRMED_ANSWER,
            ReviewSession.RecommendationReason.HISTORICAL_ERRORS,
            ReviewSession.RecommendationReason.KNOWN_CONFIRMED_ANSWER_DATE,
            ReviewSession.RecommendationReason.KNOWN_CONFIRMED_ANSWER_DATE,
            ReviewSession.RecommendationReason.NO_KNOWN_ANSWER_DATE
        ))
        check(recommend(bank.reversed()) == ranked)
        check(recommend(snapshot = ReviewEvidence.consolidate(history.reversed(), revision)) == ranked)
        check(recommend(options = request.copy(limit = 2)) == ranked.take(2))
        check(recommend(known = emptySet()).isEmpty())
        check(recommend(options = request.copy(discipline = "python")).isEmpty())
        check(recommend(options = request.copy(formats = setOf(ReviewSession.Format.SINGLE_CHOICE))).isEmpty())
        check(runCatching { recommend(snapshot = ReviewEvidence.consolidate(history, other)) }.isFailure)
        check(runCatching { recommend(bank + recent) }.isFailure)
        val empty = ReviewEvidence.consolidate(emptyList(), revision)
        check(recommend(snapshot = empty).map { it.activity } == ReviewSession.select(bank, module, module, request))
        val diagnosticRequest = request.copy(purpose = diagnostic)
        val baseline = recommend(options = diagnosticRequest, known = emptySet())
        check(baseline.map { it.activity } == ReviewSession.select(bank, module, emptySet(), diagnosticRequest))
        check(baseline.all { it.reason == ReviewSession.RecommendationReason.DIAGNOSTIC_BASELINE })
        val duplicateFamily = activity(8, unseen.family)
        check(recommend(listOf(duplicateFamily, unseen, older), request.copy(limit = 2))
            .map { it.activity } == listOf(unseen, older))
        val quiz = recent.copy(format = ReviewSession.Format.SINGLE_CHOICE)
        check(recommend(listOf(quiz, older, unseen), request.copy(limit = 2))
            .map { it.activity } == listOf(unseen, quiz))
        android.util.Log.i("PythotecaProbe", "REVIEW_RECOMMENDATION_OK")
    }
}
