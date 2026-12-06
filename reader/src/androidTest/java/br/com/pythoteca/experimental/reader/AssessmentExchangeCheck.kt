package br.com.pythoteca.experimental.reader

import java.util.UUID
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage as U
import br.com.pythoteca.experimental.reader.assessment.AssessmentRoute as R
import br.com.pythoteca.experimental.reader.assessment.AssessmentExchange as E

internal object AssessmentExchangeCheck {
    fun run() {
        val scope = A.Scope("java", A.Mode.CONTEXTUAL)
        val first = R.Candidate(A.Model("a", "synthetic", "v1", scope, true, true, true,
            A.Price.VERIFIED_FREE, A.Availability.AVAILABLE),
            U.QuotaScope("synthetic", UUID(0, 1), "a"))
        val second = first.copy(model = first.model.copy(id = "b"), quota = first.quota.copy(bucketId = "b"))
        val choices = listOf(first, second)
        fun id(n: Long) = UUID(0, n)
        fun exchange(timeout: Long = 100) = E(
            R(id(99), "a".repeat(64), 1, U.Purpose.RECOVERY, scope, 2, true), timeout)
        val valid = """{"result":"correta"}""".toByteArray(Charsets.UTF_8)
        val invalid = """{"result":"QUOTA_EXHAUSTED"}""".toByteArray(Charsets.UTF_8)
        val correct = A.Result.Academic(A.Verdict.CORRECT)
        val timeout = A.Result.Technical(A.Failure.TIMEOUT)

        val e = exchange()
        val a = e.issue(choices, id(10), 1000)!!
        check(a.deadlineMillis == 1100L && e.waiting() == a)
        check(e.issue(choices, id(11), 1001) == null)
        check(e.response(a.ticket.copy(identity = a.ticket.identity.copy(requestId = id(50))), 1002, valid) == E.Event.STALE)
        check(!e.expire(1099))
        check(e.response(a.ticket, 1099, valid) == E.Event.ACCEPTED)
        check(e.view().status == R.Status.ACADEMIC && e.view().result == correct)
        check(e.response(a.ticket, 1100, valid) == E.Event.STALE && !e.cancel(1101))

        val late = exchange()
        val t = late.issue(choices, id(20), 0)!!
        check(late.response(t.ticket, 100, valid) == E.Event.TIMED_OUT)
        check(late.view().status == R.Status.PENDING && late.view().result == timeout)
        check(late.response(t.ticket, 101, valid) == E.Event.STALE && !late.expire(102))
        check(late.issue(choices, id(21), 103) == null)

        val expiring = exchange()
        val ex = expiring.issue(choices, id(30), 20)!!
        check(!expiring.expire(119) && expiring.expire(120))
        check(expiring.response(ex.ticket, 121, valid) == E.Event.STALE)

        val cancelled = exchange()
        val c = cancelled.issue(choices, id(40), 10)!!
        check(cancelled.cancel(20) && cancelled.waiting() == null)
        check(cancelled.response(c.ticket, 30, valid) == E.Event.STALE)
        check(cancelled.view().status == R.Status.CANCELLED)

        val deadlineCancel = exchange()
        deadlineCancel.issue(choices, id(41), 0)
        check(!deadlineCancel.cancel(100) && deadlineCancel.view().result == timeout)

        val fallback = exchange()
        val f = fallback.issue(choices, id(60), 100)!!
        check(fallback.transportFailure(f.ticket, 110, A.Failure.QUOTA_EXHAUSTED) == E.Event.ACCEPTED)
        val b = fallback.issue(choices, id(61), 111)!!
        check(b.ticket.candidate == second && b.deadlineMillis == 211L)
        check(fallback.response(f.ticket, 112, valid) == E.Event.STALE)
        check(fallback.response(b.ticket, 113, invalid) == E.Event.ACCEPTED)
        check(fallback.view().status == R.Status.PENDING &&
            fallback.view().result == A.Result.Technical(A.Failure.INVALID_RESPONSE))

        val rejected = exchange()
        val rt = rejected.issue(choices, id(70), 0)!!
        check(rejected.transportFailure(rt.ticket, 1, A.Failure.CANCELLED) == E.Event.REJECTED)
        check(rejected.transportFailure(rt.ticket, 1, A.Failure.TIMEOUT) == E.Event.REJECTED)
        check(rejected.waiting() == rt)
        check(rejected.transportFailure(rt.ticket, 2, A.Failure.SECURITY_REJECTED) == E.Event.ACCEPTED)
        check(rejected.view().status == R.Status.PENDING)

        val clock = exchange()
        clock.issue(choices, id(80), 100)
        check(runCatching { clock.expire(99) }.isFailure)
        check(runCatching { clock.expire(Long.MAX_VALUE) }.isFailure)
        check(runCatching { exchange(0) }.isFailure)
        check(runCatching { exchange(120001) }.isFailure)
        check(clock.waiting() != null && clock.expire(200))
        println("ASSESSMENT_EXCHANGE_OK")
    }
}
