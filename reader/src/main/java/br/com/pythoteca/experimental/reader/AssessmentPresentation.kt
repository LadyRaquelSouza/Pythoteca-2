package br.com.pythoteca.experimental.reader

/** H2d.1: narrow, neutral presentation boundary for experimental assessment.
 * Does not expose identities, rubrics, digests, provider output, verdicts,
 * response text, references or academic authority. Not a complete UI view.
 */
internal object AssessmentPresentation {
    enum class Question {
        NO_SESSION, OBJECTIVE, NO_RESPONSE, UNCONFIRMED, WAITING,
        EXPERIMENTAL_RECORDED, LEGACY_UNCONFIRMED, UNSENT, INTERRUPTED, UNAVAILABLE
    }
    enum class Notice {
        NONE, EXPERIMENTAL_RECORDED, CANCELLED, TIMEOUT, TECHNICAL_PENDING,
        RECOVERY_REQUIRED, UNSENT, INTERRUPTED, RELOAD_REQUIRED
    }
    data class View(
        val question: Question = Question.NO_SESSION,
        val waitingElsewhere: Boolean = false,
        val notice: Notice = Notice.NONE,
        val busy: Boolean = false,
        val canRevealReference: Boolean = false
    )

    /** Session-wide notices describe the last operation, not the selected
     * question. A waiting flag must already be scoped by the serialized owner.
     * Only presence of experimental evidence is considered; its verdict is ignored.
     */
    fun project(view: ReviewCoordinator.View?, waitingForCurrent: Boolean,
                waitingElsewhere: Boolean, status: ReviewWorker.AssessmentProbeStatus?,
                error: Boolean, recoveryForCurrent: Boolean = false): View {
        if (error || view?.requiresReload == true ||
            status == ReviewWorker.AssessmentProbeStatus.RELOAD_REQUIRED)
            return View(Question.UNAVAILABLE, notice = Notice.RELOAD_REQUIRED)
        if (view == null) return View(notice = if (status == ReviewWorker.AssessmentProbeStatus.RECOVERY_REQUIRED)
            Notice.RECOVERY_REQUIRED else Notice.NONE)
        val response = view.response
        val question = when {
            response.assessmentEvidence != null -> Question.EXPERIMENTAL_RECORDED
            response.result == ReviewController.Result.SELF_REVIEWED -> Question.LEGACY_UNCONFIRMED
            view.question.format == "quiz" -> Question.OBJECTIVE
            waitingForCurrent -> Question.WAITING
            recoveryForCurrent && status == ReviewWorker.AssessmentProbeStatus.UNSENT -> Question.UNSENT
            recoveryForCurrent && status == ReviewWorker.AssessmentProbeStatus.INTERRUPTED -> Question.INTERRUPTED
            response.draft.isBlank() -> Question.NO_RESPONSE
            else -> Question.UNCONFIRMED
        }
        val notice = when (status) {
            ReviewWorker.AssessmentProbeStatus.COMPLETED -> Notice.EXPERIMENTAL_RECORDED
            ReviewWorker.AssessmentProbeStatus.RECOVERY_REQUIRED -> Notice.RECOVERY_REQUIRED
            ReviewWorker.AssessmentProbeStatus.UNSENT -> Notice.UNSENT
            ReviewWorker.AssessmentProbeStatus.INTERRUPTED -> Notice.INTERRUPTED
            ReviewWorker.AssessmentProbeStatus.CANCELLED -> Notice.CANCELLED
            ReviewWorker.AssessmentProbeStatus.TIMED_OUT -> Notice.TIMEOUT
            ReviewWorker.AssessmentProbeStatus.TECHNICAL_PENDING -> Notice.TECHNICAL_PENDING
            else -> Notice.NONE
        }
        // Only the existing confirmed objective result permits consultation;
        // experimental and historical self-reviewed evidence never grants it.
        val canReveal = !view.finished && view.question.format == "quiz" &&
            response.result == ReviewController.Result.CORRECT &&
            response.assessmentEvidence == null && notice !in setOf(Notice.RECOVERY_REQUIRED,
                Notice.UNSENT, Notice.INTERRUPTED)
        return View(question, waitingElsewhere, notice, canRevealReference = canReveal)
    }
}
