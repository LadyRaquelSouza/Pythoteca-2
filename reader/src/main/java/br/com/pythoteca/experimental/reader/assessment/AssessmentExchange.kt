package br.com.pythoteca.experimental.reader.assessment

import java.util.UUID

/** H2b.2: deterministic local exchange guard. All calls must be serialized by
 * the same owner; time is supplied by a monotonic clock in a future integration.
 * No real transport, timer, thread, credentials or progress mutation.
 */
internal class AssessmentExchange(
    private val route: AssessmentRoute,
    private val timeoutMillis: Long
) {
    init {
        require(timeoutMillis in 1L..120_000L)
        require(route.view().status == AssessmentRoute.Status.READY &&
            route.view().issued == 0)
    }
    enum class Event { ACCEPTED, STALE, TIMED_OUT, REJECTED }
    data class Pending(val ticket: AssessmentRoute.Ticket, val deadlineMillis: Long)
    private var pending: Pending? = null
    private var lastTime: Long? = null

    private fun observeTime(now: Long) {
        require(now >= 0 && now <= Long.MAX_VALUE - timeoutMillis)
        require(lastTime == null || now >= lastTime!!) { "Non-monotonic clock" }
        lastTime = now
    }

    fun view(): AssessmentRoute.View = route.view()
    fun waiting(): Pending? = pending

    fun issue(candidates: List<AssessmentRoute.Candidate>, id: UUID,
              now: Long): Pending? {
        observeTime(now)
        if (pending != null) return null
        val ticket = route.next(candidates, id) ?: return null
        return Pending(ticket, now + timeoutMillis).also { pending = it }
    }

    /** Deadline is exclusive: a return at the deadline is already too late.
     * Expiration only settles the active request, never starts another.
     */
    fun expire(now: Long): Boolean {
        observeTime(now)
        val active = pending ?: return false
        if (now < active.deadlineMillis) return false
        check(route.complete(active.ticket, AssessmentContract.Result.Technical(
            AssessmentContract.Failure.TIMEOUT)))
        pending = null
        return true
    }

    private fun accept(ticket: AssessmentRoute.Ticket, now: Long,
                       outcome: () -> AssessmentContract.Result): Event {
        observeTime(now)
        val active = pending ?: return Event.STALE
        if (active.ticket != ticket) return Event.STALE
        if (now >= active.deadlineMillis) {
            check(expire(now))
            return Event.TIMED_OUT
        }
        check(route.complete(ticket, outcome()))
        pending = null
        return Event.ACCEPTED
    }

    /** Model bytes can only produce academic results or INVALID_RESPONSE. */
    fun response(ticket: AssessmentRoute.Ticket, now: Long, bytes: ByteArray): Event =
        accept(ticket, now) { AssessmentWire.decodeResponse(bytes) }

    /** Body reading happens outside this serialized owner. Completion time is
     * supplied after the bounded read; stale and late bodies are never decoded.
     */
    fun received(ticket: AssessmentRoute.Ticket, now: Long,
                 body: AssessmentBody.ReadResult): Event =
        accept(ticket, now) { AssessmentBody.result(body) }

    /** Only for the offline fixture boundary. Unlike [transportFailure], a
     * validated fixture status can classify an HTTP timeout before our own
     * deadline. An aborted read never settles the route: the owner decides
     * cancellation or expiry first and then dispatches physical abort.
     */
    fun receivedOffline(ticket: AssessmentRoute.Ticket, now: Long,
                        outcome: AssessmentOfflineTransport.Completion): Event = when (outcome) {
        is AssessmentOfflineTransport.Completion.Body -> received(ticket, now, outcome.read)
        is AssessmentOfflineTransport.Completion.Rejected -> accept(ticket, now) {
            AssessmentContract.Result.Technical(outcome.failure)
        }
        AssessmentOfflineTransport.Completion.Aborted -> Event.STALE
    }

    /** Technical failure must come from trusted local transport classification,
     * never from free text or a model's verdict. Cancellation and timeout have
     * their own transitions. SECURITY_REJECTED cannot trigger fallback.
     */
    fun transportFailure(ticket: AssessmentRoute.Ticket, now: Long,
                         failure: AssessmentContract.Failure): Event {
        if (failure == AssessmentContract.Failure.CANCELLED ||
            failure == AssessmentContract.Failure.TIMEOUT) return Event.REJECTED
        return accept(ticket, now) { AssessmentContract.Result.Technical(failure) }
    }

    fun cancel(now: Long): Boolean {
        observeTime(now)
        if (expire(now)) return false
        val cancelled = route.cancel()
        if (cancelled) pending = null
        return cancelled
    }
}
