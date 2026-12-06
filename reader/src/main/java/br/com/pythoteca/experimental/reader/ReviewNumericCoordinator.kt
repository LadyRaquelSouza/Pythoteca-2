package br.com.pythoteca.experimental.reader

/** Synchronous coordinator for a future serialized worker. No persistence
 * snapshots, prior wrong drafts, or unconfirmed reference escape into its view.
 */
internal class ReviewNumericCoordinator(private val store: ReviewNumericStore) {
    data class Round(val id: String,val family: ReviewNumeric.Family,val bits: Int,
                     val mode: ReviewNumericRounds.Mode,val selected: Int,val exhausted: Boolean,
                     val hasReservation: Boolean)
    data class Exercise(val sessionId: String,val generation: Long,
                        val source: String,val sourceBase: Int,val targetBase: Int,
                        val answer: String,val notes: String,val status: ReviewNumericAttempt.Status,
                        val attemptNumber: Int,val finished: Boolean,val canRetry: Boolean,
                        val reference: String?)
    data class View(val round: Round?,val exercise: Exercise?,val requiresReload: Boolean)
    data class Consultation(val sessionId: String,val source: String,val sourceBase: Int,
                            val targetBase: Int,val answer: String,val notes: String,
                            val reference: String,val attemptNumber: Int)
    enum class Outcome { SAVED, REJECTED, RELOAD_REQUIRED, OCCUPIED, EXHAUSTED, FULL, INVALID }
    sealed interface Action {
        data class Begin(val request: ReviewNumericRounds.Request): Action
        data object Next: Action
        data class Answer(val value: String): Action
        data class Notes(val value: String): Action
        data class Draft(val answer: String,val notes: String): Action
        data object Submit: Action
        data object Retry: Action
        data object Finish: Action
        data object Archive: Action
        data object CloseRound: Action
    }

    private var saved: ReviewNumericCodec.Saved? = null
    private var round: ReviewNumericRoundState.State? = null
    private var uncertain = true

    fun view(): View {
        val r = round?.let { Round(it.id,it.request.family,it.request.bits,it.request.mode,
            it.used.size,it.exhausted,it.pending != null) }
        val exercise = saved?.let {
            val attempt = ReviewNumericAttempt.restore(it.attempt)
            val v = attempt.view()
            Exercise(it.sessionId,it.generation,v.question.source,v.question.sourceBase,
                v.question.targetBase,v.answer,v.notes,v.status,v.attemptNumber,v.finished,
                v.canRetry,attempt.solved()?.reference)
        }
        return View(r,exercise,uncertain)
    }

    private fun readState() {
        val nextRound = store.roundState()
        val nextSaved = store.load()
        if (nextRound != null && nextSaved != null) {
            val pending = requireNotNull(nextRound.pending)
            require(nextSaved.sessionId == pending.sessionId &&
                nextSaved.attempt.spec == ReviewNumeric.Spec(ReviewNumeric.VERSION,
                    nextRound.request.family,pending.value))
        }
        round = nextRound
        saved = nextSaved
    }

    fun reload(): Outcome = synchronized(ReviewIntegratedBackup.storageLock) {
        try {
            readState()
            uncertain = false
            Outcome.SAVED
        } catch (_: Exception) {
            uncertain = true
            Outcome.RELOAD_REQUIRED
        }
    }

    /** Compare full private state, not only the displayed generation. */
    fun apply(expected: View,action: Action): Outcome = synchronized(ReviewIntegratedBackup.storageLock) {
        if (uncertain) return@synchronized Outcome.RELOAD_REQUIRED
        if (expected != view()) return@synchronized Outcome.REJECTED
        try {
            if (store.roundState() != round || store.load() != saved) {
                uncertain = true
                return@synchronized Outcome.RELOAD_REQUIRED
            }
            val outcome = when (action) {
                is Action.Begin -> if (store.beginRound(action.request) != null) Outcome.SAVED else Outcome.OCCUPIED
                Action.Next -> {
                    val id = round?.id ?: return@synchronized Outcome.REJECTED
                    when (store.nextInRound(id).status) {
                        ReviewNumericStore.StartStatus.STARTED -> Outcome.SAVED
                        ReviewNumericStore.StartStatus.OCCUPIED -> Outcome.OCCUPIED
                        ReviewNumericStore.StartStatus.EXHAUSTED -> Outcome.EXHAUSTED
                        ReviewNumericStore.StartStatus.FULL -> Outcome.FULL
                        ReviewNumericStore.StartStatus.NO_ROUND -> Outcome.REJECTED
                    }
                }
                Action.CloseRound -> if (round?.let { store.closeRound(it.id) } == true)
                    Outcome.SAVED else Outcome.REJECTED
                Action.Archive -> {
                    val current = saved ?: return@synchronized Outcome.REJECTED
                    if (!current.attempt.finished) return@synchronized Outcome.REJECTED
                    when (store.archive(current)) {
                        ReviewNumericStore.ArchiveOutcome.SAVED -> Outcome.SAVED
                        ReviewNumericStore.ArchiveOutcome.FULL -> Outcome.FULL
                        ReviewNumericStore.ArchiveOutcome.REJECTED -> Outcome.REJECTED
                    }
                }
                else -> {
                    val current = saved ?: return@synchronized Outcome.REJECTED
                    val operation = when (action) {
                        is Action.Answer -> ReviewNumericStore.Action.Answer(action.value)
                        is Action.Notes -> ReviewNumericStore.Action.Notes(action.value)
                        is Action.Draft -> ReviewNumericStore.Action.Draft(action.answer,action.notes)
                        Action.Submit -> ReviewNumericStore.Action.Submit
                        Action.Retry -> ReviewNumericStore.Action.Retry
                        Action.Finish -> ReviewNumericStore.Action.Finish
                        else -> error("Unsupported action")
                    }
                    val result = store.apply(current,operation)
                    when {
                        result == null -> Outcome.REJECTED
                        result.submission == ReviewNumericAttempt.Submission.INVALID -> Outcome.INVALID
                        else -> Outcome.SAVED
                    }
                }
            }
            readState()
            outcome
        } catch (_: Exception) {
            uncertain = true
            Outcome.RELOAD_REQUIRED
        }
    }

    fun recommend(seed: Long,allowed: Set<ReviewNumeric.Family>): ReviewNumericAdaptive.Recommendation? =
        synchronized(ReviewIntegratedBackup.storageLock) {
            check(!uncertain)
            store.recommendRound(seed,allowed)
        }

    fun solvedIds(): List<String> = synchronized(ReviewIntegratedBackup.storageLock) {
        check(!uncertain)
        store.solvedIds()
    }

    fun consult(id: String): Consultation? = synchronized(ReviewIntegratedBackup.storageLock) {
        check(!uncertain)
        store.consult(id)?.let {
            val s = it.resolution
            Consultation(it.sessionId,s.question.source,s.question.sourceBase,s.question.targetBase,
                s.submittedAnswer,s.notes,s.reference,s.attemptNumber)
        }
    }
}
