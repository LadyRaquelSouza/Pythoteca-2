package br.com.pythoteca.experimental.reader

import java.util.UUID
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage as U

internal object AssessmentUsageCheck {
    fun run() {
        val scope = U.QuotaScope("synthetic", UUID(0, 1), "shared")
        val other = scope.copy(accountId = UUID(0, 2))
        fun identity(id: Long) = U.EvaluationIdentity(UUID(0, 3), UUID(0, id), id,
            "a".repeat(64), 1, U.Purpose.EXPERIMENT)
        val reported = U.Count(120, U.Origin.REPORTED)
        val estimated = U.Count(30, U.Origin.ESTIMATED, "heuristic-v1")
        val success = U.Observation(identity(10), scope, "model-a", "v1", 100,
            U.Disposition.ACCEPTED, input = reported, output = estimated)
        val exhausted = U.Observation(identity(11), scope, "model-b", "v1", 200,
            U.Disposition.REJECTED, A.Failure.QUOTA_EXHAUSTED)
        val timeout = U.Observation(identity(12), scope, "model-a", "v1", 300,
            U.Disposition.UNKNOWN, A.Failure.TIMEOUT, input = estimated)
        val recovered = U.Observation(identity(13), scope, "model-b", "v1", 400,
            U.Disposition.ACCEPTED, input = U.Count(0, U.Origin.REPORTED))
        val rate = U.Observation(identity(14), scope, "model-b", "v1", 500,
            U.Disposition.REJECTED, A.Failure.RATE_LIMITED)
        val foreign = success.copy(identity = identity(15), scope = other)
        val observations = listOf(success, exhausted, timeout, recovered, rate, foreign, success)
        val s = U.summarize(observations, scope)
        check(s.requests == 5 && s.accepted == 2 && s.rejected == 2 && s.unknownDisposition == 1)
        check(s.quotaExhaustions == 1 && s.lastQuotaExhaustionAt == 200L && s.lastSuccessAt == 400L)
        check(s.input == U.TokenTotals(120, 30, 2, 1, 2))
        check(s.output == U.TokenTotals(0, 30, 0, 1, 4))
        check(U.summarize(observations.reversed(), scope) == s)
        check(U.summarize(observations, other).requests == 1)
        check(U.summarize(emptyList(), scope) == U.Summary())
        check(runCatching { U.summarize(listOf(success, success.copy(output = null)), scope) }.isFailure)
        check(runCatching { U.summarize(listOf(success, success.copy(scope = other)), scope) }.isFailure)
        check(runCatching { U.summarize(List(4097) { success }, scope) }.isFailure)
        check(runCatching { U.Count(-1, U.Origin.REPORTED) }.isFailure)
        check(runCatching { U.Count(1, U.Origin.ESTIMATED) }.isFailure)
        check(runCatching { U.Count(1, U.Origin.REPORTED, "v1") }.isFailure)
        check(runCatching { identity(10).copy(generation = 0) }.isFailure)
        check(runCatching { identity(10).copy(activityDigest = "bad") }.isFailure)
        check(runCatching { success.copy(disposition = U.Disposition.UNKNOWN) }.isFailure)
        AssessmentQuotaWindowsCheck.run()
        println("ASSESSMENT_USAGE_OK")
    }
}
