package br.com.pythoteca.experimental.reader.assessment

import java.util.UUID

/** H2a.4: single-owner simulated routing state. No network, adapter execution,
 * persistence, timeouts or progress authority. Caller must serialize all actions.
 */
internal class AssessmentRoute(
    private val attemptId: UUID,
    private val activityDigest: String,
    private val rubricRevision: Int,
    private val purpose: AssessmentUsage.Purpose,
    private val scope: AssessmentContract.Scope,
    private val maxRequests: Int,
    private val allowFallback: Boolean
) {
    init {
        require(maxRequests in 1..8 && rubricRevision > 0)
        require(activityDigest.matches(Regex("[0-9a-f]{64}")))
    }
    data class Candidate(val model: AssessmentContract.Model, val quota: AssessmentUsage.QuotaScope) {
        init { require(model.provider == quota.providerId) }
    }
    data class Ticket(val identity: AssessmentUsage.EvaluationIdentity, val candidate: Candidate)
    enum class Status { READY, WAITING, ACADEMIC, PENDING, CANCELLED }
    data class View(val status: Status, val active: Ticket?, val issued: Int,
                    val result: AssessmentContract.Result?, val exhaustedScopes: Int)
    private var status = Status.READY
    private var active: Ticket? = null
    private var result: AssessmentContract.Result? = null
    private val attemptedModels = HashSet<String>()
    private val requestIds = HashSet<UUID>()
    private val exhausted = HashSet<AssessmentUsage.QuotaScope>()
    fun view() = View(status, active, requestIds.size, result, exhausted.size)

    /** Fresh authorization snapshot required at each issuance. A quota bucket
     * explicitly exhausted within this route cannot be selected again.
     * The caller supplies a fresh globally unique request ID.
     */
    fun next(candidates: List<Candidate>, requestId: UUID): Ticket? {
        if (status != Status.READY) return null
        require(candidates.size <= 64 && candidates.map { it.model.id }.toSet().size == candidates.size)
        require(requestId !in requestIds)
        val selected = if (requestIds.size < maxRequests)
            AssessmentContract.select(candidates.filter { it.quota !in exhausted }.map { it.model },
                scope, attemptedModels) else null
        if (selected == null) {
            status = Status.PENDING
            return null
        }
        val candidate = candidates.single { it.model.id == selected.id }
        val ticket = Ticket(AssessmentUsage.EvaluationIdentity(attemptId, requestId,
            requestIds.size.toLong() + 1, activityDigest, rubricRevision, purpose), candidate)
        requestIds.add(requestId)
        attemptedModels.add(selected.id)
        active = ticket
        status = Status.WAITING
        return ticket
    }

    /** Returns false for stale, duplicate, foreign or cancelled callbacks.
     * An academic verdict, even inconclusive, is terminal for this route.
     */
    fun complete(ticket: Ticket, outcome: AssessmentContract.Result): Boolean {
        if (status != Status.WAITING || active != ticket) return false
        active = null
        result = outcome
        if (outcome is AssessmentContract.Result.Academic) {
            status = Status.ACADEMIC
        } else {
            val failure = (outcome as AssessmentContract.Result.Technical).failure
            if (failure == AssessmentContract.Failure.QUOTA_EXHAUSTED) exhausted.add(ticket.candidate.quota)
            status = if (allowFallback && requestIds.size < maxRequests &&
                AssessmentContract.mayAlternate(outcome)) Status.READY else Status.PENDING
        }
        return true
    }

    fun cancel(): Boolean {
        if (status != Status.READY && status != Status.WAITING) return false
        active = null
        result = AssessmentContract.Result.Technical(AssessmentContract.Failure.CANCELLED)
        status = Status.CANCELLED
        return true
    }
}
