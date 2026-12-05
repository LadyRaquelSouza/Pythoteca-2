package br.com.pythoteca.experimental.reader

/** In-memory numeric resolution contract, confined to a single caller.
 * Snapshot is private persistence input, not the public consultation view.
 * No disk persistence or UI integration in this increment.
 */
internal class ReviewNumericAttempt private constructor(
    private val spec: ReviewNumeric.Spec,
    initial: Snapshot
) {
    enum class Status { EDITING, INCORRECT, CORRECT }
    enum class Submission { INVALID, INCORRECT, CORRECT, REJECTED }
    data class Failed(val answer: String, val notes: String)
    data class Snapshot(
        val version: Int = 1,
        val spec: ReviewNumeric.Spec,
        val answer: String = "",
        val notes: String = "",
        val status: Status = Status.EDITING,
        val priorErrors: List<Failed> = emptyList(),
        val finished: Boolean = false
    )
    data class View(
        val question: ReviewNumeric.Question,
        val answer: String,
        val notes: String,
        val status: Status,
        val attemptNumber: Int,
        val finished: Boolean,
        val canRetry: Boolean
    )
    data class Solved(val question: ReviewNumeric.Question, val submittedAnswer: String,
                      val notes: String, val reference: String, val attemptNumber: Int)

    private var state = initial.copy(priorErrors=java.util.List.copyOf(initial.priorErrors))
    constructor(spec: ReviewNumeric.Spec) : this(spec,Snapshot(spec=spec))

    fun view(): View = View(ReviewNumeric.question(spec),state.answer,state.notes,state.status,
        state.priorErrors.size+1,state.finished,
        !state.finished && state.status == Status.INCORRECT && state.priorErrors.size < MAX_PRIOR_ERRORS)

    private fun editable() = !state.finished && state.status == Status.EDITING

    fun answer(value: String): Boolean {
        if (!editable() || value.length > MAX_ANSWER || !validUnicode(value)) return false
        state = state.copy(answer=value)
        return true
    }

    fun notes(value: String): Boolean {
        if (!editable() || value.length > MAX_NOTES || !validUnicode(value)) return false
        state = state.copy(notes=value)
        return true
    }

    /** Invalid syntax does not count as a mathematical error or freeze the draft. */
    fun submit(): Submission {
        if (!editable()) return Submission.REJECTED
        return when (ReviewNumeric.verify(spec,state.answer)) {
            ReviewNumeric.Verdict.INVALID -> Submission.INVALID
            ReviewNumeric.Verdict.INCORRECT -> {
                state = state.copy(status=Status.INCORRECT)
                Submission.INCORRECT
            }
            ReviewNumeric.Verdict.CORRECT -> {
                state = state.copy(status=Status.CORRECT)
                Submission.CORRECT
            }
        }
    }

    /** Preserve previous answer and notes; carry working notes forward, clear answer. */
    fun retry(): Boolean {
        if (!view().canRetry) return false
        state = state.copy(answer="",status=Status.EDITING,
            priorErrors=java.util.List.copyOf(state.priorErrors+Failed(state.answer,state.notes)))
        return true
    }

    fun finish() { state = state.copy(finished=true) }

    fun solved(): Solved? {
        if (state.status != Status.CORRECT) return null
        val reference = requireNotNull(ReviewNumeric.reference(spec,state.answer))
        return Solved(ReviewNumeric.question(spec),state.answer,state.notes,reference,state.priorErrors.size+1)
    }

    fun snapshot(): Snapshot = state

    companion object {
        const val MAX_ANSWER = 128
        const val MAX_NOTES = 16384
        const val MAX_PRIOR_ERRORS = 31

        private fun validUnicode(value: String): Boolean =
            Charsets.UTF_8.newEncoder().canEncode(value)

        /** Revalidate verdicts against the exact versioned spec on restore.
         * A structurally valid snapshot is not proof of authenticity.
         */
        fun restore(saved: Snapshot): ReviewNumericAttempt {
            require(saved.version == 1)
            require(saved.answer.length <= MAX_ANSWER && validUnicode(saved.answer))
            require(saved.notes.length <= MAX_NOTES && validUnicode(saved.notes))
            require(saved.priorErrors.size <= MAX_PRIOR_ERRORS)
            require(saved.priorErrors.all {
                it.answer.length <= MAX_ANSWER && validUnicode(it.answer) &&
                    it.notes.length <= MAX_NOTES && validUnicode(it.notes) &&
                    ReviewNumeric.verify(saved.spec,it.answer) == ReviewNumeric.Verdict.INCORRECT
            })
            require(when (saved.status) {
                Status.EDITING -> true
                Status.INCORRECT -> ReviewNumeric.verify(saved.spec,saved.answer) == ReviewNumeric.Verdict.INCORRECT
                Status.CORRECT -> ReviewNumeric.verify(saved.spec,saved.answer) == ReviewNumeric.Verdict.CORRECT
            })
            return ReviewNumericAttempt(saved.spec,saved)
        }
    }
}
