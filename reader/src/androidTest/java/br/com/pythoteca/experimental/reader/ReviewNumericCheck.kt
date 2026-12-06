package br.com.pythoteca.experimental.reader

internal object ReviewNumericCheck {
    fun run() {
        val binary = ReviewNumeric.Family(10,2)
        val decimal = ReviewNumeric.Family(2,10,8)
        val spec = ReviewNumeric.Spec(1,binary,42)
        check(ReviewNumeric.question(spec).source == "42")
        check(ReviewNumeric.reference(spec,"") == null)
        check(ReviewNumeric.reference(spec,"101011") == null)
        check(ReviewNumeric.verify(spec,"102010") == ReviewNumeric.Verdict.INVALID)
        check(ReviewNumeric.verify(spec,"101011") == ReviewNumeric.Verdict.INCORRECT)
        check(ReviewNumeric.reference(spec,"00101010") == "101010")
        check(ReviewNumeric.question(ReviewNumeric.Spec(1,decimal,42)).source == "00101010")
        for (base in 2..36) {
            for (value in listOf(0,1,base-1,base,42,255,256,65535)) {
                val oracle = Integer.toString(value,base)
                check(ReviewNumeric.format(value,base).equals(oracle,ignoreCase=true))
                check(ReviewNumeric.parse(oracle,base) == value)
                check(ReviewNumeric.parse("00"+oracle,base) == value)
            }
            check(ReviewNumeric.parse(Integer.toString(65536,base),base) == null)
        }
        for (bad in listOf("-1","+1","0b1","1 0","１","1".repeat(129))) {
            check(ReviewNumeric.parse(bad,2) == null)
        }
        val hex = ReviewNumeric.Spec(1,ReviewNumeric.Family(16,10),255)
        check(ReviewNumeric.question(hex).source == "FF")
        check(ReviewNumeric.verify(hex,"255") == ReviewNumeric.Verdict.CORRECT)
        check(runCatching { ReviewNumeric.generate(hex.family,8,1L,emptySet(),4) }.isFailure)
        val all = ReviewNumeric.generate(binary,5,17L,emptySet(),50)
        check(all.size == 32 && all.map { it.value }.toSet() == (0..31).toSet())
        check(all == ReviewNumeric.generate(binary,5,17L,emptySet(),50))
        val used = all.take(12).map { it.id }.toSet()
        check(ReviewNumeric.generate(binary,5,17L,used,50) == all.drop(12))
        check(ReviewNumeric.generate(binary,5,17L,all.map { it.id }.toSet(),50).isEmpty())
        check(ReviewNumeric.generate(ReviewNumeric.Family(2,10,3),5,Long.MIN_VALUE,emptySet(),50)
            .map { it.value }.toSet() == (0..7).toSet())
        val attempt = ReviewNumericAttempt(spec)
        check(attempt.solved() == null && attempt.notes("42 ÷ 2\nresto 0"))
        check(attempt.answer("102") && attempt.submit() == ReviewNumericAttempt.Submission.INVALID)
        check(attempt.view().attemptNumber == 1 && attempt.solved() == null)
        check(attempt.answer("101011") && attempt.submit() == ReviewNumericAttempt.Submission.INCORRECT)
        check(attempt.solved() == null && !attempt.notes("alteração") && !attempt.answer("101010"))
        check(attempt.retry() && attempt.view().answer.isEmpty())
        check(attempt.view().notes == "42 ÷ 2\nresto 0" && attempt.view().attemptNumber == 2)
        val resumed = ReviewNumericAttempt.restore(attempt.snapshot())
        check(resumed.notes("42 ÷ 2\nRevisão: 32 + 8 + 2 = 42"))
        check(resumed.answer("00101010") && resumed.submit() == ReviewNumericAttempt.Submission.CORRECT)
        val solved = requireNotNull(resumed.solved())
        check(solved.submittedAnswer == "00101010" && solved.reference == "101010")
        check(solved.notes == resumed.view().notes && solved.attemptNumber == 2)
        check(!resumed.notes("alteração posterior") && !resumed.retry() && !resumed.answer("0"))
        check(resumed.snapshot().priorErrors.single().notes == "42 ÷ 2\nresto 0")
        resumed.finish()
        check(ReviewNumericAttempt.restore(resumed.snapshot()).solved() == solved)
        check(runCatching { ReviewNumericAttempt.restore(resumed.snapshot().copy(answer="0")) }.isFailure)
        check(runCatching { ReviewNumericAttempt.restore(resumed.snapshot().copy(
            priorErrors=listOf(ReviewNumericAttempt.Failed("101010","")))) }.isFailure)
        val omitted = ReviewNumericAttempt(spec)
        check(omitted.notes("rascunho incompleto"))
        check(!omitted.notes("x".repeat(ReviewNumericAttempt.MAX_NOTES+1)))
        check(!omitted.notes("\uD800"))
        omitted.finish()
        check(omitted.solved() == null && !omitted.answer("101010"))
        val bounded = ReviewNumericAttempt(spec)
        repeat(ReviewNumericAttempt.MAX_PRIOR_ERRORS) {
            check(bounded.answer("0") && bounded.submit() == ReviewNumericAttempt.Submission.INCORRECT)
            check(bounded.retry())
        }
        check(bounded.answer("0") && bounded.submit() == ReviewNumericAttempt.Submission.INCORRECT)
        check(!bounded.retry() && bounded.solved() == null)
        android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_ATTEMPT_OK")
        val roundFamily = ReviewNumeric.Family(10,2)
        fun id(value: Int) = ReviewNumeric.Spec(1,roundFamily,value).id
        fun evidence(value: Int,status: ReviewNumericAttempt.Status,errors: Int) =
            ReviewNumericStore.Evidence(java.util.UUID.randomUUID().toString(),id(value),status,errors)
        val history = listOf(evidence(0,ReviewNumericAttempt.Status.CORRECT,1),
            evidence(1,ReviewNumericAttempt.Status.INCORRECT,1),
            evidence(2,ReviewNumericAttempt.Status.EDITING,0),
            evidence(3,ReviewNumericAttempt.Status.EDITING,2),
            evidence(3,ReviewNumericAttempt.Status.CORRECT,0))
        fun select(mode: ReviewNumericRounds.Mode, used: Set<String> = emptySet(),count: Int = 50) =
            ReviewNumericRounds.select(ReviewNumericRounds.Request(roundFamily,2,17L,mode,count),history,used)
        val fresh = select(ReviewNumericRounds.Mode.FRESH)
        check(fresh.specs.map { it.value } == listOf(2) && fresh.eligible == 1 && fresh.short)
        val repeat = select(ReviewNumericRounds.Mode.REPEAT)
        check(repeat.specs.map { it.value }.toSet() == setOf(0,1,3))
        val recovery = select(ReviewNumericRounds.Mode.RECOVERY)
        check(recovery.specs.map { it.value } == listOf(1))
        check(select(ReviewNumericRounds.Mode.RECOVERY,setOf(id(1))).exhausted)
        val partial = select(ReviewNumericRounds.Mode.REPEAT,setOf(id(0)),1)
        check(partial.remaining == 2 && partial.specs.size == 1 && !partial.short)
        check(partial == select(ReviewNumericRounds.Mode.REPEAT,setOf(id(0)),1))
        check(runCatching { ReviewNumericRounds.select(
            ReviewNumericRounds.Request(roundFamily,2,17L,ReviewNumericRounds.Mode.FRESH),
            history+history.first()) }.isFailure)
        android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_ROUNDS_OK")
        val allowed = setOf(roundFamily)
        fun recommend(entries: List<ReviewNumericStore.Evidence>) =
            requireNotNull(ReviewNumericAdaptive.recommend(entries,17L,allowed))
        check(recommend(emptyList()).request.bits == 4)
        val clean = (0..3).map { evidence(it,ReviewNumericAttempt.Status.CORRECT,0) }
        check(recommend(clean.take(3)).request.bits == 4)
        check(recommend(clean).request.bits == 8)
        check(recommend(List(4) { evidence(0,ReviewNumericAttempt.Status.CORRECT,0) }).request.bits == 4)
        val unresolvedHigh = evidence(256,ReviewNumericAttempt.Status.INCORRECT,1)
        val recovering = recommend(clean+unresolvedHigh)
        check(recovering.request.bits == 12 && recovering.request.mode == ReviewNumericRounds.Mode.RECOVERY)
        check(recovering.eligible == 1)
        check(recommend(clean+unresolvedHigh+evidence(256,ReviewNumericAttempt.Status.CORRECT,1)).request.bits == 8)
        val blocked = recommend(clean+evidence(4,ReviewNumericAttempt.Status.EDITING,1))
        check(blocked.request.bits == 4 && blocked.reason == ReviewNumericAdaptive.Reason.UNRESOLVED_ERRORS)
        check(recommend(clean) == recommend(clean.reversed()))
        check(recommend(clean).eligible == ReviewNumericRounds.select(recommend(clean).request,clean).eligible)
        android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_ADAPTIVE_OK")
        android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_OK")
    }
}
