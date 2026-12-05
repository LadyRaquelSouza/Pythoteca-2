package br.com.pythoteca.experimental.reader

import java.util.UUID
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage as U
import br.com.pythoteca.experimental.reader.assessment.AssessmentQuotaWindows as W

internal object AssessmentQuotaWindowsCheck {
    fun run() {
        val scope = U.QuotaScope("synthetic", UUID(0, 1), "shared")
        val other = scope.copy(accountId = UUID(0, 2))
        fun event(id: Long, time: Long, failure: A.Failure? = null,
                  tokens: Long? = 10, origin: U.Origin = U.Origin.REPORTED,
                  version: String? = null): U.Observation {
            val identity = U.EvaluationIdentity(UUID(0, 3), UUID(0, id), id,
                "b".repeat(64), 1, U.Purpose.EXPERIMENT)
            val count = tokens?.let { U.Count(it, origin, version) }
            return U.Observation(identity, scope, "model", "v1", time,
                if (failure == null) U.Disposition.ACCEPTED else U.Disposition.REJECTED,
                failure, count, count)
        }
        val leading = event(1, 10)
        val exhausted = event(2, 20, A.Failure.QUOTA_EXHAUSTED, null)
        val repeated = event(3, 30, A.Failure.QUOTA_EXHAUSTED, null)
        val rate = event(4, 40, A.Failure.RATE_LIMITED, null)
        val first = event(5, 50, tokens = 10)
        val second = event(6, 60, tokens = 20)
        val end = event(7, 70, A.Failure.QUOTA_EXHAUSTED, null)
        val estimated = event(8, 80, tokens = 25, origin = U.Origin.ESTIMATED, version = "v1")
        val end2 = event(9, 90, A.Failure.QUOTA_EXHAUSTED, null)
        val tail = event(10, 100)
        val foreign = event(11, 50).copy(scope = other)
        val source = listOf(leading, exhausted, repeated, rate, first, second, end, estimated,
            end2, tail, foreign, first)
        val report = W.analyze(source, scope)
        check(!report.ambiguousTimestamp && report.windows.size == 2)
        check(report.leadingObservations == 1 && report.unavailableObservations == 5 &&
            report.openObservations == 1)
        check(report.windows[0].priorExhaustionAt == 30L &&
            report.windows[0].recoveredAt == 50L && report.windows[0].exhaustedAgainAt == 70L)
        check(report.windows[0].usage.requests == 2 && report.windows[0].completeTokenObservation)
        check(W.analyze(source.reversed(), scope) == report)
        check(W.requestStats(report.windows) == W.SampleStats(2, 1.5, 1, 2, kotlin.math.sqrt(0.5)))
        check(W.tokenStats(report.windows, U.Origin.REPORTED) == W.SampleStats(1, 60.0, 60, 60, null))
        check(W.tokenStats(report.windows, U.Origin.ESTIMATED, "v1") ==
            W.SampleStats(1, 50.0, 50, 50, null))
        check(W.tokenStats(report.windows, U.Origin.ESTIMATED, "v2") == null)
        val incomplete = W.analyze(listOf(exhausted, first,
            second.copy(input = null), end), scope).windows
        check(!incomplete.single().completeTokenObservation)
        check(W.tokenStats(incomplete, U.Origin.REPORTED) == null)
        val mixed = W.analyze(listOf(exhausted, first,
            second.copy(output = U.Count(20, U.Origin.ESTIMATED, "v1")), end), scope).windows
        check(W.tokenStats(mixed, U.Origin.REPORTED) == null)
        check(W.tokenStats(mixed, U.Origin.ESTIMATED, "v1") == null)
        check(W.analyze(listOf(first, first.copy(identity = event(12, 50).identity)), scope)
            .ambiguousTimestamp)
        check(runCatching { W.analyze(listOf(first, first.copy(scope = other)), scope) }.isFailure)
        check(W.analyze(listOf(exhausted, first), scope).windows.isEmpty())
        check(W.requestStats(emptyList()) == null)
        check(W.analyze(emptyList(), scope) == W.Report(emptyList(), 0, 0, 0, false))
        println("ASSESSMENT_QUOTA_WINDOWS_OK")
    }
}
