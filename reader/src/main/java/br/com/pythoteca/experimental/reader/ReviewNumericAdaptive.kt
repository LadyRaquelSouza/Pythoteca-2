package br.com.pythoteca.experimental.reader

/** Formative recommendation, not a mastery judgment. No chronology assumed.
 * Bands are cumulative numeric domains, not disjoint difficulty classes.
 */
internal object ReviewNumericAdaptive {
    private val bands = listOf(4,8,12,16)
    private val families = listOf(ReviewNumeric.Family(10,2),ReviewNumeric.Family(2,10))
    enum class Reason { UNRESOLVED_ERRORS, PRACTICE, EXPAND_DOMAIN, REVIEW }
    data class Recommendation(val request: ReviewNumericRounds.Request,val reason: Reason,
                              val distinctCorrect: Int,val unresolved: Int,val eligible: Int)
    private data class Profile(val correct: Boolean = false,val errors: Boolean = false,
                               val clean: Boolean = false)
    fun recommend(history: List<ReviewNumericStore.Evidence>,seed: Long,
                  allowed: Set<ReviewNumeric.Family> = families.toSet()): Recommendation? {
        require(history.size <= 1000 && history.map { it.sessionId }.toSet().size == history.size)
        require(allowed.isNotEmpty() && allowed.all { it in families })
        val profiles = HashMap<String,Profile>()
        for (entry in history) {
            require(entry.confirmedErrors in 0..32)
            require(entry.status != ReviewNumericAttempt.Status.INCORRECT || entry.confirmedErrors > 0)
            val old = profiles[entry.questionId] ?: Profile()
            val correct = entry.status == ReviewNumericAttempt.Status.CORRECT
            profiles[entry.questionId] = Profile(old.correct || correct,
                old.errors || entry.confirmedErrors > 0,
                old.clean || (correct && entry.confirmedErrors == 0))
        }
        val candidates = ArrayList<Recommendation>()
        for (family in families.filter { it in allowed }) {
            fun profile(value: Int) = profiles[ReviewNumeric.Spec(ReviewNumeric.VERSION,family,value).id] ?: Profile()
            var chosen = bands.first()
            for (bits in bands.dropLast(1)) {
                val lower = if (bits == bands.first()) 0 else 1 shl (bits-4)
                val range = lower until (1 shl bits)
                val clean = range.count { profile(it).clean }
                val unresolved = range.count { profile(it).let { p -> p.errors && !p.correct } }
                if (clean < 4 || unresolved > 0) break
                chosen = bits+4
            }
            // Any unresolved question even above the recommended practice band
            // remains eligible for targeted recovery at its smallest enclosing band.
            val recoveryBand = bands.firstOrNull { bits ->
                (0 until (1 shl bits)).any { profile(it).let { p -> p.errors && !p.correct } }
            }
            val bits = recoveryBand ?: chosen
            val range = 0 until (1 shl bits)
            val correct = range.count { profile(it).correct }
            val unresolved = range.count { profile(it).let { p -> p.errors && !p.correct } }
            val fresh = range.count { profile(it).let { p -> !p.correct && !p.errors } }
            val mode = when {
                unresolved > 0 -> ReviewNumericRounds.Mode.RECOVERY
                fresh > 0 -> ReviewNumericRounds.Mode.FRESH
                else -> ReviewNumericRounds.Mode.REPEAT
            }
            val reason = when {
                unresolved > 0 -> Reason.UNRESOLVED_ERRORS
                fresh == 0 -> Reason.REVIEW
                chosen > bands.first() -> Reason.EXPAND_DOMAIN
                else -> Reason.PRACTICE
            }
            val eligible = when (mode) {
                ReviewNumericRounds.Mode.RECOVERY -> unresolved
                ReviewNumericRounds.Mode.FRESH -> fresh
                ReviewNumericRounds.Mode.REPEAT -> range.count { profile(it).let { p -> p.correct || p.errors } }
            }
            if (eligible > 0) candidates.add(Recommendation(
                ReviewNumericRounds.Request(family,bits,seed,mode),reason,correct,unresolved,eligible))
        }
        return candidates.sortedWith(compareByDescending<Recommendation> { it.unresolved > 0 }
            .thenByDescending { it.unresolved }
            .thenBy { it.reason == Reason.REVIEW }
            .thenBy { it.distinctCorrect }
            .thenBy { Math.floorMod(it.request.family.sourceBase.toLong()+seed,11L) }
            .thenBy { it.request.family.sourceBase }).firstOrNull()
    }
}
