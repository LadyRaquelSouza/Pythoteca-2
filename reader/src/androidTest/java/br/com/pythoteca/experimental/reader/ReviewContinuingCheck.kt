package br.com.pythoteca.experimental.reader

internal object ReviewContinuingCheck {
    fun run() {
        val revision = "a".repeat(40)
        val purpose = ReviewSession.Purpose.RECOVERY
        val modules = setOf("aula101","aula201")
        fun item(n: Int, family: String = "family-$n", discipline: String = "arquitetura") =
            ReviewSession.Activity("rev-" + n.toString().padStart(4,'0'),
                setOf(if (discipline == "arquitetura") "aula101" else "aula201"),
                setOf(discipline),discipline,family,1,ReviewSession.Format.SINGLE_CHOICE)
        val a = item(1)
        val b = item(2,"family-1")
        val c = item(3,"family-1")
        val d = item(4,"family-4","logica")
        val e = item(5)
        val blocked = item(6).copy(modules=setOf("aula999"))
        val bank = listOf(a,b,c,d,e,blocked)
        val evidence = ReviewEvidence.Snapshot(revision,mapOf(
            ReviewEvidence.Key(a.id,purpose) to ReviewEvidence.Profile(presented=1,independentCorrect=1,lastAnsweredAt=10),
            ReviewEvidence.Key(d.id,purpose) to ReviewEvidence.Profile(presented=1,independentIncorrect=1,lastAnsweredAt=20),
            ReviewEvidence.Key(e.id,purpose) to ReviewEvidence.Profile(presented=1,unanswered=1),
            ReviewEvidence.Key(b.id,ReviewSession.Purpose.DIAGNOSTIC) to ReviewEvidence.Profile(presented=1,independentCorrect=1)
        ))
        fun choose(items: List<ReviewSession.Activity> = bank, seed: Long = 42,
                   round: ReviewSession.Round = ReviewSession.Round.FRESH, limit: Int = 5,
                   known: Set<String> = modules) =
            ReviewSession.continuing(items,modules,known,ReviewSession.Request(limit=limit),
                revision,evidence,seed,round)
        val fresh = choose()
        check(fresh.eligibleCount == 5 && fresh.unansweredCount == 3 && fresh.exhausted)
        check(fresh.recommendations.map { it.activity }.toSet() == setOf(b,c,e))
        check(fresh.recommendations.take(2).map { it.activity.family }.toSet().size == 2)
        check(choose(bank.reversed()) == fresh)
        check((0L..63L).map { choose(seed=it).recommendations.map { r -> r.activity.id } }.toSet().size > 1)
        check(choose(round=ReviewSession.Round.REPEAT).recommendations.map { it.activity }.toSet() == setOf(a,d))
        check(choose(round=ReviewSession.Round.RETRY_ERRORS).recommendations.single().activity == d)
        check(choose(listOf(a,d)).recommendations.isEmpty())
        check(choose(known=emptySet()).eligibleCount == 0)
        check(choose(limit=2).recommendations.size == 2 && !choose(limit=2).exhausted)
        check(runCatching { choose(bank+a) }.isFailure)
        android.util.Log.i("PythotecaProbe","REVIEW_CONTINUING_OK")
    }
}
