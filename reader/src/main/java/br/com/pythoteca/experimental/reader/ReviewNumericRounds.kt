package br.com.pythoteca.experimental.reader

/** Pure selection policy. A round exclusion set is supplied by the caller;
 * durable round membership is a separate contract from historical evidence.
 */
internal object ReviewNumericRounds {
    enum class Mode { FRESH, REPEAT, RECOVERY }
    data class Request(val family: ReviewNumeric.Family,val bits: Int,val seed: Long,
                       val mode: Mode,val count: Int = 1) {
        init {
            require(bits in 1..16 && count in 1..50)
            require((family.sourceBase == 2 && family.targetBase == 10) ||
                (family.sourceBase == 10 && family.targetBase == 2))
        }
    }
    data class Selection(val specs: List<ReviewNumeric.Spec>,val eligible: Int,val remaining: Int,
                         val requested: Int) {
        val exhausted: Boolean get() = remaining == 0
        val short: Boolean get() = specs.size < requested
    }
    private data class Profile(val correct: Int = 0,val errors: Int = 0)

    fun select(request: Request,history: List<ReviewNumericStore.Evidence>,
               usedInRound: Set<String> = emptySet()): Selection {
        require(history.size <= 1000 && usedInRound.size <= 65536)
        require(history.map { it.sessionId }.toSet().size == history.size)
        val profiles = HashMap<String,Profile>()
        for (entry in history) {
            require(entry.confirmedErrors in 0..32)
            require(entry.status != ReviewNumericAttempt.Status.INCORRECT || entry.confirmedErrors > 0)
            val prior = profiles[entry.questionId] ?: Profile()
            profiles[entry.questionId] = Profile(
                prior.correct + if (entry.status == ReviewNumericAttempt.Status.CORRECT) 1 else 0,
                prior.errors + entry.confirmedErrors)
        }
        val family = request.family
        val size = 1 shl request.bits
        val start = Math.floorMod(request.seed,size.toLong()).toInt()
        val stride = Math.floorMod(request.seed xor (request.seed ushr 32),size.toLong()).toInt() or 1
        var eligible = 0
        var remaining = 0
        val selected = ArrayList<ReviewNumeric.Spec>()
        // Same permutation as generator v1, but filter by evidence before taking.
        for (i in 0 until size) {
            val value = ((start.toLong()+i.toLong()*stride)%size).toInt()
            if (family.width != 0 && ReviewNumeric.format(value,family.sourceBase).length > family.width) continue
            val spec = ReviewNumeric.Spec(ReviewNumeric.VERSION,family,value)
            val profile = profiles[spec.id] ?: Profile()
            val matches = when (request.mode) {
                Mode.FRESH -> profile.correct == 0 && profile.errors == 0
                Mode.REPEAT -> profile.correct > 0 || profile.errors > 0
                Mode.RECOVERY -> profile.errors > 0 && profile.correct == 0
            }
            if (!matches) continue
            eligible++
            if (spec.id in usedInRound) continue
            remaining++
            if (selected.size < request.count) selected.add(spec)
        }
        return Selection(java.util.List.copyOf(selected),eligible,remaining,request.count)
    }
}
