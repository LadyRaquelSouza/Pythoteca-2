package br.com.pythoteca.experimental.reader

import java.util.UUID
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage as U
import br.com.pythoteca.experimental.reader.assessment.AssessmentRoute as R

internal object AssessmentRouteCheck {
    fun run() {
        val scope = A.Scope("java", A.Mode.CONTEXTUAL)
        val quota = U.QuotaScope("synthetic", UUID(0, 1), "shared")
        val first = R.Candidate(A.Model("a", "synthetic", "v1", scope, true, true, true,
            A.Price.VERIFIED_FREE, A.Availability.AVAILABLE), quota)
        val shared = first.copy(model = first.model.copy(id = "b"))
        val alternate = first.copy(model = first.model.copy(id = "c", provider = "other"),
            quota = quota.copy(providerId = "other"))
        val choices = listOf(first, shared, alternate)
        fun route(max: Int = 3, fallback: Boolean = true) =
            R(UUID(0, 9), "a".repeat(64), 1, U.Purpose.RECOVERY, scope, max, fallback)
        fun id(n: Long) = UUID(0, n)
        val exhausted = A.Result.Technical(A.Failure.QUOTA_EXHAUSTED)
        val correct = A.Result.Academic(A.Verdict.CORRECT)
        val r = route()
        val a = r.next(choices, id(10))!!
        check(a.candidate == first && a.identity.generation == 1L)
        check(r.next(choices, id(11)) == null)
        check(!r.complete(a.copy(identity = a.identity.copy(requestId = id(99))), correct))
        check(r.complete(a, exhausted) && r.view().status == R.Status.READY)
        check(!r.complete(a, correct))
        check(runCatching { r.next(choices, id(10)) }.isFailure)
        val b = r.next(choices, id(11))!!
        check(b.candidate == alternate && b.identity.attemptId == a.identity.attemptId &&
            b.identity.generation == 2L && b.identity.requestId != a.identity.requestId)
        check(!r.complete(a, correct) && r.complete(b, correct))
        check(r.view().status == R.Status.ACADEMIC && r.view().result == correct)
        check(r.next(choices, id(12)) == null && !r.cancel() && !r.complete(b, correct))
        val revoked = route()
        check(revoked.complete(revoked.next(choices, id(20))!!, exhausted))
        check(revoked.next(listOf(shared, alternate.copy(model = alternate.model.copy(consented = false))), id(21)) == null)
        check(revoked.view().status == R.Status.PENDING)
        for (failure in A.Failure.entries) {
            val f = route()
            check(f.complete(f.next(choices, id(30))!!, A.Result.Technical(failure)))
            check(f.view().status == if (failure in setOf(A.Failure.QUOTA_EXHAUSTED, A.Failure.UNAVAILABLE))
                R.Status.READY else R.Status.PENDING)
        }
        for (verdict in A.Verdict.entries) {
            val f = route()
            check(f.complete(f.next(choices, id(40))!!, A.Result.Academic(verdict)))
            check(f.view().status == R.Status.ACADEMIC && f.next(choices, id(41)) == null)
        }
        for (f in listOf(route(max = 1), route(fallback = false))) {
            check(f.complete(f.next(choices, id(50))!!, exhausted))
            check(f.view().status == R.Status.PENDING)
        }
        val cancelled = route()
        val t = cancelled.next(choices, id(60))!!
        check(cancelled.cancel() && !cancelled.complete(t, correct))
        check(cancelled.view().status == R.Status.CANCELLED && cancelled.next(choices, id(61)) == null)
        check(route().next(emptyList(), id(70)) == null)
        check(runCatching { route().next(listOf(first, first), id(71)) }.isFailure)
        println("ASSESSMENT_ROUTE_OK")
    }
}
