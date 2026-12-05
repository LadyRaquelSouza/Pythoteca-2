package br.com.pythoteca.experimental.reader.assessment

import java.util.UUID

/** H2a.2: local metadata only; no payload, credential, IO or quota authority. */
internal object AssessmentUsage {
    enum class Purpose { RECOVERY, DIAGNOSTIC, MASTERY, REASSESSMENT, EXPERIMENT }
    enum class Origin { REPORTED, ESTIMATED }
    enum class Disposition { ACCEPTED, REJECTED, UNKNOWN }

    private fun identifier(value: String) =
        value.matches(Regex("[A-Za-z0-9._:-]{1,128}"))

    /** Logical identity candidate; mapping to existing review storage is deferred. */
    data class EvaluationIdentity(
        val attemptId: UUID, val requestId: UUID, val generation: Long,
        val activityDigest: String, val rubricRevision: Int, val purpose: Purpose
    ) {
        init {
            require(generation > 0 && rubricRevision > 0)
            require(activityDigest.matches(Regex("[0-9a-f]{64}")))
        }
    }

    /** An explicitly configured shared quota bucket, not inferred from model name.
     * accountId is an opaque local ID, never an account credential or email.
     */
    data class QuotaScope(val providerId: String, val accountId: UUID, val bucketId: String) {
        init { require(identifier(providerId) && identifier(bucketId)) }
    }

    data class Count(val value: Long, val origin: Origin, val estimatorVersion: String? = null) {
        init {
            require(value in 0L..100_000_000L)
            require(if (origin == Origin.ESTIMATED)
                estimatorVersion != null && identifier(estimatorVersion)
            else estimatorVersion == null)
        }
    }

    /** Null token counts mean unknown, not zero. One terminal observation per request. */
    data class Observation(
        val identity: EvaluationIdentity, val scope: QuotaScope,
        val modelId: String, val configurationId: String, val observedAtMillis: Long,
        val disposition: Disposition, val failure: AssessmentContract.Failure? = null,
        val input: Count? = null, val output: Count? = null
    ) {
        init {
            require(identifier(modelId) && identifier(configurationId))
            require(observedAtMillis > 0)
            require(failure != null || disposition == Disposition.ACCEPTED)
        }
    }

    data class TokenTotals(
        val reported: Long = 0, val estimated: Long = 0,
        val reportedObservations: Int = 0, val estimatedObservations: Int = 0,
        val unknownObservations: Int = 0
    ) {
        fun add(count: Count?): TokenTotals = when (count?.origin) {
            Origin.REPORTED -> copy(reported = reported + count.value,
                reportedObservations = reportedObservations + 1)
            Origin.ESTIMATED -> copy(estimated = estimated + count.value,
                estimatedObservations = estimatedObservations + 1)
            null -> copy(unknownObservations = unknownObservations + 1)
        }
    }

    data class Summary(
        val requests: Int = 0, val accepted: Int = 0, val rejected: Int = 0,
        val unknownDisposition: Int = 0, val quotaExhaustions: Int = 0,
        val lastQuotaExhaustionAt: Long? = null, val lastSuccessAt: Long? = null,
        val input: TokenTotals = TokenTotals(), val output: TokenTotals = TokenTotals()
    )

    /** Bounded, deterministic fold of synthetic observations. Exact duplicate callbacks
     * count once; conflicting observations for the same request fail closed.
     * No estimate of remaining quota or exact reset time is produced here.
     */
    fun summarize(observations: List<Observation>, scope: QuotaScope): Summary {
        require(observations.size <= 4096)
        val unique = LinkedHashMap<UUID, Observation>()
        for (observation in observations) {
            val previous = unique.putIfAbsent(observation.identity.requestId, observation)
            require(previous == null || previous == observation) { "Conflicting request observation" }
        }
        var summary = Summary()
        for (o in unique.values) {
            if (o.scope != scope) continue
            val exhausted = o.failure == AssessmentContract.Failure.QUOTA_EXHAUSTED
            summary = summary.copy(
                requests = summary.requests + 1,
                accepted = summary.accepted + if (o.disposition == Disposition.ACCEPTED) 1 else 0,
                rejected = summary.rejected + if (o.disposition == Disposition.REJECTED) 1 else 0,
                unknownDisposition = summary.unknownDisposition + if (o.disposition == Disposition.UNKNOWN) 1 else 0,
                quotaExhaustions = summary.quotaExhaustions + if (exhausted) 1 else 0,
                lastQuotaExhaustionAt = if (exhausted)
                    maxOf(summary.lastQuotaExhaustionAt ?: 0L, o.observedAtMillis)
                    else summary.lastQuotaExhaustionAt,
                lastSuccessAt = if (o.failure == null)
                    maxOf(summary.lastSuccessAt ?: 0L, o.observedAtMillis)
                    else summary.lastSuccessAt,
                input = summary.input.add(o.input), output = summary.output.add(o.output)
            )
        }
        return summary
    }
}
